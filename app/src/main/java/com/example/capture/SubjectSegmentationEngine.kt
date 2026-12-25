package com.example.capture

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.media.ExifInterface
import android.os.Build
import com.google.mlkit.common.MlKitException
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.subject.Subject
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentation
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentationResult
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenter
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.coroutines.resume
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/**
 * Compact in-memory representation of one ML Kit subject confidence mask, enabling instant
 * re-thresholding, padding/feather/choke tweaks, and 1-tap restore without re-running ML Kit.
 */
data class CachedSubjectMask(
    val rawIndex: Int,
    val startX: Int,
    val startY: Int,
    val maskWidth: Int,
    val maskHeight: Int,
    val confidences: FloatArray,
)

/**
 * Cached raw segmentation payload for a single tutorial step.
 */
data class CachedStepMaskData(
    val stepId: Long,
    val sourceFilePath: String,
    val sourceWidth: Int,
    val sourceHeight: Int,
    val originalWidth: Int,
    val originalHeight: Int,
    val scaleToOriginal: Float,
    val rawMasks: List<CachedSubjectMask>,
    val ocrWordRects: List<NormalizedRect>,
)

/**
 * Result of segmenting one slide image into transparent lossless WebP cutout masters and contours.
 */
data class SlideCutoutExtractionResult(
    val status: String,
    val cutouts: List<SubjectCutoutRecord>,
    val rejectedCandidates: List<RejectedCutoutCandidate> = emptyList(),
    val droppedStrayCount: Int = 0,
    val cachedMasks: CachedStepMaskData? = null,
    val ocrTextToPersist: String? = null,
    val ocrStatusToPersist: String? = null,
    val errorMessage: String? = null,
)

private data class DecodedSlideBitmap(
    val bitmap: Bitmap,
    val originalWidth: Int,
    val originalHeight: Int,
    val scaleToOriginal: Float,
)

/**
 * On-device, free, offline Google ML Kit multi-subject segmentation engine.
 *
 * Always persists canonical working cutouts as **lossless transparent WebP** masters so
 * downstream exports never silently serve lossy bytes when `LOSSLESS` mode is requested.
 */
object SubjectSegmentationEngine {

    private const val MAX_SEGMENTATION_EDGE_PX = 1600

    fun createClient(): SubjectSegmenter {
        val subjectResultOptions = SubjectSegmenterOptions.SubjectResultOptions.Builder()
            .enableConfidenceMask()
            .build()
        val options = SubjectSegmenterOptions.Builder()
            .enableMultipleSubjects(subjectResultOptions)
            .build()
        return SubjectSegmentation.getClient(options)
    }

    /**
     * Encodes an `ARGB_8888` bitmap with alpha channel into WebP bytes cleanly across API 24–37+.
     */
    fun encodeTransparentWebp(bitmap: Bitmap, mode: CutoutWebpMode): ByteArray? {
        val format = webpCompressFormat(mode)
        return ByteArrayOutputStream().use { out ->
            if (bitmap.compress(format, mode.quality, out)) out.toByteArray() else null
        }
    }

    private fun webpCompressFormat(mode: CutoutWebpMode): Bitmap.CompressFormat {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (mode.isLossless) Bitmap.CompressFormat.WEBP_LOSSLESS else Bitmap.CompressFormat.WEBP_LOSSY
        } else {
            @Suppress("DEPRECATION")
            Bitmap.CompressFormat.WEBP
        }
    }

    /**
     * Runs multi-subject segmentation on [sourceFile], optionally running offline OCR first to
     * prune stray text fragments, and persists each accepted cutout as a lossless WebP master.
     */
    suspend fun extractCutoutsFromFile(
        sourceFile: File,
        stepId: Long,
        config: SubjectCutoutConfig,
        existingSegmenter: SubjectSegmenter? = null,
        saveCutoutWebp: suspend (fileName: String, bytes: ByteArray) -> String?,
    ): SlideCutoutExtractionResult = withContext(Dispatchers.Default) {
        val normalizedCfg = config.normalized()
        if (!sourceFile.exists() || !sourceFile.isFile) {
            return@withContext SlideCutoutExtractionResult(
                status = SubjectCutoutStatus.FAILED,
                cutouts = emptyList(),
                errorMessage = "Slide image file is missing.",
            )
        }

        val decoded = withContext(Dispatchers.IO) {
            decodeOrientedSampledBitmap(sourceFile, MAX_SEGMENTATION_EDGE_PX)
        } ?: return@withContext SlideCutoutExtractionResult(
            status = SubjectCutoutStatus.FAILED,
            cutouts = emptyList(),
            errorMessage = "Unable to decode slide image.",
        )
        val bitmap = decoded.bitmap

        val ownedSegmenter = if (existingSegmenter == null) {
            runCatching { createClient() }.getOrElse { err ->
                if (!bitmap.isRecycled) bitmap.recycle()
                return@withContext classifyFailure(err)
            }
        } else {
            null
        }
        val activeSegmenter = existingSegmenter ?: ownedSegmenter!!

        try {
            coroutineContext.ensureActive()

            var ocrWordRects: List<NormalizedRect> = emptyList()
            var ocrFullText: String? = null
            var ocrStatus: String? = null
            if (normalizedCfg.pruneOcrTextOverlap) {
                val ocr = OcrAndRedactionEngine.recognizeBitmap(bitmap)
                if (ocr.succeeded) {
                    ocrWordRects = ocr.words.map { it.rect }
                    ocrFullText = ocr.fullText
                    ocrStatus = if (ocr.fullText.isBlank()) "EMPTY" else "DONE"
                }
            }

            coroutineContext.ensureActive()

            val inputImage = InputImage.fromBitmap(bitmap, 0)
            val result: SubjectSegmentationResult = awaitSegmentation(activeSegmenter, inputImage)

            coroutineContext.ensureActive()

            val rawSubjects: List<Subject> = result.subjects
            val rawMasks = mutableListOf<CachedSubjectMask>()
            rawSubjects.forEachIndexed { rawIdx, subject ->
                coroutineContext.ensureActive()
                val maskBuffer = subject.confidenceMask ?: return@forEachIndexed
                val maskW = subject.width
                val maskH = subject.height
                val pixelCount = maskW * maskH
                if (maskW <= 0 || maskH <= 0) return@forEachIndexed
                val floats = FloatArray(pixelCount)
                val dup = maskBuffer.duplicate()
                dup.rewind()
                if (dup.remaining() < pixelCount) return@forEachIndexed
                dup.get(floats)
                rawMasks.add(
                    CachedSubjectMask(
                        rawIndex = rawIdx,
                        startX = subject.startX,
                        startY = subject.startY,
                        maskWidth = maskW,
                        maskHeight = maskH,
                        confidences = floats,
                    ),
                )
            }

            val cache = CachedStepMaskData(
                stepId = stepId,
                sourceFilePath = sourceFile.absolutePath,
                sourceWidth = bitmap.width,
                sourceHeight = bitmap.height,
                originalWidth = decoded.originalWidth,
                originalHeight = decoded.originalHeight,
                scaleToOriginal = decoded.scaleToOriginal,
                rawMasks = rawMasks,
                ocrWordRects = ocrWordRects,
            )

            evaluateCachedMasksWithBitmap(
                bitmap = bitmap,
                cache = cache,
                config = normalizedCfg,
                forcedRawIndices = emptySet(),
                existingLabelsByRawIndex = emptyMap(),
                ocrTextToPersist = ocrFullText,
                ocrStatusToPersist = ocrStatus,
                saveCutoutWebp = saveCutoutWebp,
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            classifyFailure(t)
        } finally {
            if (ownedSegmenter != null) {
                runCatching { ownedSegmenter.close() }
            }
            if (!bitmap.isRecycled) {
                bitmap.recycle()
            }
        }
    }

    /**
     * Re-evaluates cached raw ML Kit masks against an updated [SubjectCutoutConfig] (and any
     * user-restored raw indices) without invoking ML Kit again.
     */
    suspend fun reevaluateCachedMasks(
        cache: CachedStepMaskData,
        config: SubjectCutoutConfig,
        forcedRawIndices: Set<Int> = emptySet(),
        existingLabelsByRawIndex: Map<Int, String> = emptyMap(),
        saveCutoutWebp: suspend (fileName: String, bytes: ByteArray) -> String?,
    ): SlideCutoutExtractionResult = withContext(Dispatchers.Default) {
        val file = File(cache.sourceFilePath)
        if (!file.exists()) {
            return@withContext SlideCutoutExtractionResult(
                status = SubjectCutoutStatus.FAILED,
                cutouts = emptyList(),
                errorMessage = "Source slide image is missing.",
            )
        }
        val decoded = withContext(Dispatchers.IO) {
            decodeOrientedSampledBitmap(file, MAX_SEGMENTATION_EDGE_PX)
        } ?: return@withContext SlideCutoutExtractionResult(
            status = SubjectCutoutStatus.FAILED,
            cutouts = emptyList(),
            errorMessage = "Unable to decode source slide image.",
        )
        try {
            evaluateCachedMasksWithBitmap(
                bitmap = decoded.bitmap,
                cache = cache,
                config = config.normalized(),
                forcedRawIndices = forcedRawIndices,
                existingLabelsByRawIndex = existingLabelsByRawIndex,
                ocrTextToPersist = null,
                ocrStatusToPersist = null,
                saveCutoutWebp = saveCutoutWebp,
            )
        } finally {
            if (!decoded.bitmap.isRecycled) decoded.bitmap.recycle()
        }
    }

    private suspend fun evaluateCachedMasksWithBitmap(
        bitmap: Bitmap,
        cache: CachedStepMaskData,
        config: SubjectCutoutConfig,
        forcedRawIndices: Set<Int>,
        existingLabelsByRawIndex: Map<Int, String>,
        ocrTextToPersist: String?,
        ocrStatusToPersist: String?,
        saveCutoutWebp: suspend (fileName: String, bytes: ByteArray) -> String?,
    ): SlideCutoutExtractionResult {
        val srcW = bitmap.width
        val srcH = bitmap.height
        val savedRecords = mutableListOf<SubjectCutoutRecord>()
        val rejected = mutableListOf<RejectedCutoutCandidate>()
        var droppedStrayCount = 0
        val runToken = System.currentTimeMillis().toString().takeLast(6)

        for (raw in cache.rawMasks) {
            val isForced = raw.rawIndex in forcedRawIndices
            val eval = SubjectCutoutMath.evaluateMask(
                confidences = raw.confidences,
                maskWidth = raw.maskWidth,
                maskHeight = raw.maskHeight,
                startX = raw.startX,
                startY = raw.startY,
                sourceWidth = srcW,
                sourceHeight = srcH,
                config = config,
                ocrWordRects = cache.ocrWordRects,
                ignoreFilters = isForced,
            )
            if (!eval.accepted || eval.cropRectPx == null || eval.normBounds == null || eval.alphaBytes == null) {
                droppedStrayCount++
                val reason = eval.rejectReason ?: "filtered"
                if (eval.normBounds != null && reason != "invalid_mask" && reason != "below_threshold") {
                    rejected.add(
                        RejectedCutoutCandidate(
                            id = "rej_${cache.stepId}_${raw.rawIndex}",
                            rawIndex = raw.rawIndex,
                            rejectReason = reason,
                            normBounds = eval.normBounds,
                            areaFraction = eval.areaFraction,
                            meanConfidence = eval.meanConfidence,
                            peakConfidence = eval.peakConfidence,
                            contourPoints = eval.contourPoints,
                        ),
                    )
                }
                continue
            }

            val cutoutBitmap = buildTransparentCutoutBitmap(
                source = bitmap,
                cropRect = eval.cropRectPx,
                alphaBytes = eval.alphaBytes,
            )
            try {
                // Canonical working masters are always saved as lossless WebP.
                val webpBytes = encodeTransparentWebp(cutoutBitmap, CutoutWebpMode.LOSSLESS)
                if (webpBytes == null || webpBytes.isEmpty()) {
                    droppedStrayCount++
                    continue
                }
                val subjectNumber = savedRecords.size + 1
                val fileName = "cutout_${cache.stepId}_s${subjectNumber}_$runToken.webp"
                val relPath = saveCutoutWebp(fileName, webpBytes)
                if (relPath == null) {
                    droppedStrayCount++
                    continue
                }
                savedRecords.add(
                    SubjectCutoutRecord(
                        id = "${cache.stepId}_${subjectNumber}_${raw.rawIndex}_$runToken",
                        subjectIndex = subjectNumber,
                        imageRelativePath = relPath,
                        normBounds = eval.normBounds,
                        cropRectPx = eval.cropRectPx,
                        sourceWidth = srcW,
                        sourceHeight = srcH,
                        areaFraction = eval.areaFraction,
                        meanConfidence = eval.meanConfidence,
                        peakConfidence = eval.peakConfidence,
                        thresholdUsed = config.confidenceThreshold,
                        contourPoints = eval.contourPoints,
                        label = existingLabelsByRawIndex[raw.rawIndex].orEmpty(),
                        scaleToOriginal = cache.scaleToOriginal,
                        originalWidth = cache.originalWidth,
                        originalHeight = cache.originalHeight,
                        cropPaddingPx = eval.cropPaddingPx,
                    ),
                )
            } finally {
                if (!cutoutBitmap.isRecycled) cutoutBitmap.recycle()
            }
        }

        return SlideCutoutExtractionResult(
            status = if (savedRecords.isNotEmpty()) SubjectCutoutStatus.DONE else SubjectCutoutStatus.EMPTY,
            cutouts = savedRecords,
            rejectedCandidates = rejected,
            droppedStrayCount = droppedStrayCount,
            cachedMasks = cache,
            ocrTextToPersist = ocrTextToPersist,
            ocrStatusToPersist = ocrStatusToPersist,
        )
    }

    /**
     * Applies a normalized Keep or Erase brush stroke directly to an existing cutout's alpha
     * channel (sampled from the original source slide so Keep restores true RGB pixels),
     * recomputes tight/padded crop + contour, and saves a fresh lossless WebP master.
     */
    suspend fun applyBrushStrokeToCutout(
        sourceFile: File,
        existingCutoutFile: File,
        record: SubjectCutoutRecord,
        strokePoints: List<CutoutPoint>,
        brushRadiusNorm: Float,
        isErase: Boolean,
        cropPaddingPx: Int = record.cropPaddingPx,
        saveCutoutWebp: suspend (fileName: String, bytes: ByteArray) -> String?,
    ): SubjectCutoutRecord? = withContext(Dispatchers.Default) {
        if (strokePoints.isEmpty() || !sourceFile.exists()) return@withContext null
        val decoded = withContext(Dispatchers.IO) {
            decodeOrientedSampledBitmap(sourceFile, MAX_SEGMENTATION_EDGE_PX)
        } ?: return@withContext null
        val sourceBmp = decoded.bitmap
        val oldBmp = if (existingCutoutFile.exists()) {
            withContext(Dispatchers.IO) {
                runCatching { BitmapFactory.decodeFile(existingCutoutFile.absolutePath) }.getOrNull()
            }
        } else {
            null
        }
        try {
            val srcW = sourceBmp.width
            val srcH = sourceBmp.height
            val fullAlpha = ByteArray(srcW * srcH)
            if (oldBmp != null) {
                val cw = oldBmp.width
                val ch = oldBmp.height
                val oldPixels = IntArray(cw * ch)
                oldBmp.getPixels(oldPixels, 0, cw, 0, 0, cw, ch)
                val offX = record.cropRectPx.left.coerceIn(0, srcW - 1)
                val offY = record.cropRectPx.top.coerceIn(0, srcH - 1)
                for (y in 0 until ch) {
                    val dstY = offY + y
                    if (dstY !in 0 until srcH) continue
                    val srcRow = y * cw
                    val dstRow = dstY * srcW
                    for (x in 0 until cw) {
                        val dstX = offX + x
                        if (dstX !in 0 until srcW) continue
                        val a = (oldPixels[srcRow + x] ushr 24) and 0xFF
                        if (a > 0) fullAlpha[dstRow + dstX] = a.toByte()
                    }
                }
            }

            val radiusPx = (brushRadiusNorm.coerceIn(0.01f, 0.20f) * max(srcW, srcH)).coerceAtLeast(3f)
            val innerSq = (radiusPx * 0.72f) * (radiusPx * 0.72f)
            val outerSq = radiusPx * radiusPx

            // Stamp soft circular brush dab along interpolated segments between stroke vertices.
            val stampPoint: (Float, Float) -> Unit = { nx, ny ->
                val cx = (nx * srcW)
                val cy = (ny * srcH)
                val x0 = max(0, (cx - radiusPx).toInt())
                val x1 = min(srcW - 1, (cx + radiusPx).toInt())
                val y0 = max(0, (cy - radiusPx).toInt())
                val y1 = min(srcH - 1, (cy + radiusPx).toInt())
                for (y in y0..y1) {
                    val dy = y - cy
                    val row = y * srcW
                    for (x in x0..x1) {
                        val dx = x - cx
                        val dSq = dx * dx + dy * dy
                        if (dSq > outerSq) continue
                        val strength = if (dSq <= innerSq) {
                            1f
                        } else {
                            val d = hypot(dx.toDouble(), dy.toDouble()).toFloat()
                            ((radiusPx - d) / (radiusPx * 0.28f)).coerceIn(0f, 1f)
                        }
                        val cur = fullAlpha[row + x].toInt() and 0xFF
                        val next = if (isErase) {
                            (cur * (1f - strength)).roundToInt().coerceIn(0, 255)
                        } else {
                            max(cur, (strength * 255f).roundToInt().coerceIn(0, 255))
                        }
                        fullAlpha[row + x] = next.toByte()
                    }
                }
            }

            for (i in strokePoints.indices) {
                val p0 = strokePoints[i]
                stampPoint(p0.x, p0.y)
                if (i + 1 < strokePoints.size) {
                    val p1 = strokePoints[i + 1]
                    val distPx = hypot(((p1.x - p0.x) * srcW).toDouble(), ((p1.y - p0.y) * srcH).toDouble()).toFloat()
                    val steps = max(1, (distPx / max(2f, radiusPx * 0.35f)).toInt())
                    for (s in 1 until steps) {
                        val t = s.toFloat() / steps.toFloat()
                        stampPoint(p0.x + (p1.x - p0.x) * t, p0.y + (p1.y - p0.y) * t)
                    }
                }
            }

            var minX = srcW
            var minY = srcH
            var maxX = -1
            var maxY = -1
            var fgCount = 0
            for (y in 0 until srcH) {
                val row = y * srcW
                for (x in 0 until srcW) {
                    if ((fullAlpha[row + x].toInt() and 0xFF) > 0) {
                        fgCount++
                        if (x < minX) minX = x
                        if (x > maxX) maxX = x
                        if (y < minY) minY = y
                        if (y > maxY) maxY = y
                    }
                }
            }
            if (fgCount == 0 || maxX < minX || maxY < minY) return@withContext null

            val pad = cropPaddingPx.coerceIn(0, SubjectCutoutConfig.MAX_CROP_PADDING_PX)
            val absL = (minX - pad).coerceIn(0, srcW - 1)
            val absT = (minY - pad).coerceIn(0, srcH - 1)
            val absR = (maxX + 1 + pad).coerceIn(absL + 1, srcW)
            val absB = (maxY + 1 + pad).coerceIn(absT + 1, srcH)
            val cropW = (absR - absL).coerceAtLeast(1)
            val cropH = (absB - absT).coerceAtLeast(1)
            val croppedAlpha = ByteArray(cropW * cropH)
            for (cy in 0 until cropH) {
                val srcRow = (absT + cy) * srcW + absL
                System.arraycopy(fullAlpha, srcRow, croppedAlpha, cy * cropW, cropW)
            }
            val cropRect = PixelCropRect(absL, absT, cropW, cropH)
            val outBmp = buildTransparentCutoutBitmap(sourceBmp, cropRect, croppedAlpha)
            try {
                val bytes = encodeTransparentWebp(outBmp, CutoutWebpMode.LOSSLESS) ?: return@withContext null
                val runToken = System.currentTimeMillis().toString().takeLast(6)
                val fileName = "cutout_edit_${record.subjectIndex}_$runToken.webp"
                val relPath = saveCutoutWebp(fileName, bytes) ?: return@withContext null
                val contour = SubjectCutoutMath.extractSimplifiedContour(
                    alphaBytes = croppedAlpha,
                    cropWidth = cropW,
                    cropHeight = cropH,
                    offsetLeft = absL,
                    offsetTop = absT,
                    sourceWidth = srcW,
                    sourceHeight = srcH,
                )
                val totalPx = (srcW.toLong() * srcH.toLong()).coerceAtLeast(1L)
                record.copy(
                    imageRelativePath = relPath,
                    normBounds = NormalizedRect(
                        left = (absL.toFloat() / srcW).coerceIn(0f, 1f),
                        top = (absT.toFloat() / srcH).coerceIn(0f, 1f),
                        right = (absR.toFloat() / srcW).coerceIn(0f, 1f),
                        bottom = (absB.toFloat() / srcH).coerceIn(0f, 1f),
                    ),
                    cropRectPx = cropRect,
                    sourceWidth = srcW,
                    sourceHeight = srcH,
                    areaFraction = (fgCount.toDouble() / totalPx.toDouble()).toFloat().coerceIn(0f, 1f),
                    contourPoints = contour,
                    scaleToOriginal = decoded.scaleToOriginal,
                    originalWidth = decoded.originalWidth,
                    originalHeight = decoded.originalHeight,
                    cropPaddingPx = pad,
                )
            } finally {
                if (!outBmp.isRecycled) outBmp.recycle()
            }
        } finally {
            if (oldBmp != null && !oldBmp.isRecycled) oldBmp.recycle()
            if (!sourceBmp.isRecycled) sourceBmp.recycle()
        }
    }

    private fun buildTransparentCutoutBitmap(
        source: Bitmap,
        cropRect: PixelCropRect,
        alphaBytes: ByteArray,
    ): Bitmap {
        val w = cropRect.width.coerceAtLeast(1)
        val h = cropRect.height.coerceAtLeast(1)
        val pixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, cropRect.left, cropRect.top, w, h)
        for (i in pixels.indices) {
            val alpha = alphaBytes[i].toInt() and 0xFF
            if (alpha == 0) {
                pixels[i] = Color.TRANSPARENT
            } else {
                val rgb = pixels[i] and 0x00FFFFFF
                pixels[i] = (alpha shl 24) or rgb
            }
        }
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(pixels, 0, w, 0, 0, w, h)
        return out
    }

    private suspend fun awaitSegmentation(
        segmenter: SubjectSegmenter,
        image: InputImage,
    ): SubjectSegmentationResult = suspendCancellableCoroutine { cont ->
        segmenter.process(image)
            .addOnSuccessListener { result ->
                if (cont.isActive) cont.resume(result)
            }
            .addOnFailureListener { exc ->
                if (cont.isActive) cont.resumeWith(Result.failure(exc))
            }
            .addOnCanceledListener {
                if (cont.isActive) cont.cancel()
            }
    }

    private fun classifyFailure(err: Throwable): SlideCutoutExtractionResult {
        val msg = err.message.orEmpty()
        val isModelPending =
            (err is MlKitException && err.errorCode == MlKitException.UNAVAILABLE) ||
                msg.contains("optional module", ignoreCase = true) ||
                msg.contains("waiting for", ignoreCase = true) ||
                msg.contains("download", ignoreCase = true) ||
                msg.contains("model", ignoreCase = true) && msg.contains("unavailable", ignoreCase = true)

        return if (isModelPending) {
            SlideCutoutExtractionResult(
                status = SubjectCutoutStatus.MODEL_PENDING,
                cutouts = emptyList(),
                errorMessage = "ML Kit Subject Segmentation model is still downloading via Google Play Services. Connect once to cache it for offline use.",
            )
        } else {
            SlideCutoutExtractionResult(
                status = SubjectCutoutStatus.FAILED,
                cutouts = emptyList(),
                errorMessage = msg.ifBlank { "Offline Subject Segmentation is unavailable on this device." },
            )
        }
    }

    private fun decodeOrientedSampledBitmap(file: File, maxEdge: Int): DecodedSlideBitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        val orientation = runCatching {
            ExifInterface(file.absolutePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL,
            )
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        val swapsAxes = orientation == ExifInterface.ORIENTATION_ROTATE_90 ||
            orientation == ExifInterface.ORIENTATION_ROTATE_270 ||
            orientation == ExifInterface.ORIENTATION_TRANSPOSE ||
            orientation == ExifInterface.ORIENTATION_TRANSVERSE
        val orientedOrigW = if (swapsAxes) bounds.outHeight else bounds.outWidth
        val orientedOrigH = if (swapsAxes) bounds.outWidth else bounds.outHeight

        var sampleSize = 1
        val longEdge = maxOf(bounds.outWidth, bounds.outHeight)
        while (longEdge / sampleSize > maxEdge) {
            sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val raw = runCatching { BitmapFactory.decodeFile(file.absolutePath, decodeOpts) }.getOrNull() ?: return null

        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.preScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.preScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.preScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.preScale(-1f, 1f)
            }
            else -> {
                val bmp = ensureArgb8888(raw)
                val scale = if (bmp.width > 0) orientedOrigW.toFloat() / bmp.width.toFloat() else 1f
                return DecodedSlideBitmap(bmp, orientedOrigW, orientedOrigH, scale)
            }
        }

        val rotatedBmp = try {
            val rotated = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
            if (rotated !== raw && !raw.isRecycled) raw.recycle()
            ensureArgb8888(rotated)
        } catch (_: Throwable) {
            ensureArgb8888(raw)
        }
        val scale = if (rotatedBmp.width > 0) orientedOrigW.toFloat() / rotatedBmp.width.toFloat() else 1f
        return DecodedSlideBitmap(rotatedBmp, orientedOrigW, orientedOrigH, scale)
    }

    private fun ensureArgb8888(bmp: Bitmap): Bitmap {
        if (bmp.config == Bitmap.Config.ARGB_8888) return bmp
        val copy = bmp.copy(Bitmap.Config.ARGB_8888, false)
        if (copy != null && copy !== bmp && !bmp.isRecycled) {
            bmp.recycle()
            return copy
        }
        return bmp
    }
}
