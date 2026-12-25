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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/**
 * Result of segmenting one slide image into transparent WebP cutout assets and zone shapes.
 */
data class SlideCutoutExtractionResult(
    val status: String,
    val cutouts: List<SubjectCutoutRecord>,
    val droppedStrayCount: Int = 0,
    val ocrTextToPersist: String? = null,
    val ocrStatusToPersist: String? = null,
    val errorMessage: String? = null,
)

/**
 * On-device, free, offline Google ML Kit multi-subject segmentation engine.
 *
 * Uses [SubjectSegmenterOptions.Builder.enableMultipleSubjects] with per-subject confidence
 * masks, then filters every detected foreground mask via [SubjectCutoutMath] (`0.6f` default
 * threshold, stray-edge rejection, min-area check, and optional OCR text-overlap pruning)
 * before saving transparent WebP cutouts into the tutorial session directory.
 */
object SubjectSegmentationEngine {

    private const val MAX_SEGMENTATION_EDGE_PX = 1600

    /**
     * Creates a reusable ML Kit multi-subject segmenter client configured with confidence masks.
     * Callers running a coroutine batch loop should create one instance and `close()` in `finally`.
     */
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
     * prune stray text fragments hugging the frame edges, and invokes [saveCutoutWebp] for each
     * accepted subject cutout.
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

        val bitmap = withContext(Dispatchers.IO) {
            decodeOrientedSampledBitmap(sourceFile, MAX_SEGMENTATION_EDGE_PX)
        } ?: return@withContext SlideCutoutExtractionResult(
            status = SubjectCutoutStatus.FAILED,
            cutouts = emptyList(),
            errorMessage = "Unable to decode slide image.",
        )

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

            // Optional offline OCR cross-check so stray slide headings/edge captions are dropped cleanly.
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

            val srcW = bitmap.width
            val srcH = bitmap.height
            val rawSubjects: List<Subject> = result.subjects
            val savedRecords = mutableListOf<SubjectCutoutRecord>()
            var droppedStrayCount = 0
            val runToken = System.currentTimeMillis().toString().takeLast(6)

            rawSubjects.forEachIndexed { rawIdx, subject ->
                coroutineContext.ensureActive()
                val maskBuffer = subject.confidenceMask ?: run {
                    droppedStrayCount++
                    return@forEachIndexed
                }
                val maskW = subject.width
                val maskH = subject.height
                val pixelCount = maskW * maskH
                if (maskW <= 0 || maskH <= 0) {
                    droppedStrayCount++
                    return@forEachIndexed
                }
                val floats = FloatArray(pixelCount)
                val dup = maskBuffer.duplicate()
                dup.rewind()
                if (dup.remaining() < pixelCount) {
                    droppedStrayCount++
                    return@forEachIndexed
                }
                dup.get(floats)

                val eval = SubjectCutoutMath.evaluateMask(
                    confidences = floats,
                    maskWidth = maskW,
                    maskHeight = maskH,
                    startX = subject.startX,
                    startY = subject.startY,
                    sourceWidth = srcW,
                    sourceHeight = srcH,
                    config = normalizedCfg,
                    ocrWordRects = ocrWordRects,
                )
                if (!eval.accepted || eval.cropRectPx == null || eval.normBounds == null || eval.alphaBytes == null) {
                    droppedStrayCount++
                    return@forEachIndexed
                }

                val cutoutBitmap = buildTransparentCutoutBitmap(
                    source = bitmap,
                    cropRect = eval.cropRectPx,
                    alphaBytes = eval.alphaBytes,
                )
                try {
                    val webpBytes = encodeTransparentWebp(cutoutBitmap, normalizedCfg.webpMode)
                    if (webpBytes == null || webpBytes.isEmpty()) {
                        droppedStrayCount++
                        return@forEachIndexed
                    }
                    val subjectNumber = savedRecords.size + 1
                    val fileName = "cutout_${stepId}_s${subjectNumber}_$runToken.webp"
                    val relPath = saveCutoutWebp(fileName, webpBytes)
                    if (relPath == null) {
                        droppedStrayCount++
                        return@forEachIndexed
                    }
                    savedRecords.add(
                        SubjectCutoutRecord(
                            id = "${stepId}_${subjectNumber}_${rawIdx}_$runToken",
                            subjectIndex = subjectNumber,
                            imageRelativePath = relPath,
                            normBounds = eval.normBounds,
                            cropRectPx = eval.cropRectPx,
                            sourceWidth = srcW,
                            sourceHeight = srcH,
                            areaFraction = eval.areaFraction,
                            meanConfidence = eval.meanConfidence,
                            peakConfidence = eval.peakConfidence,
                            thresholdUsed = normalizedCfg.confidenceThreshold,
                            contourPoints = eval.contourPoints,
                        ),
                    )
                } finally {
                    if (!cutoutBitmap.isRecycled) cutoutBitmap.recycle()
                }
            }

            SlideCutoutExtractionResult(
                status = if (savedRecords.isNotEmpty()) SubjectCutoutStatus.DONE else SubjectCutoutStatus.EMPTY,
                cutouts = savedRecords,
                droppedStrayCount = droppedStrayCount,
                ocrTextToPersist = ocrFullText,
                ocrStatusToPersist = ocrStatus,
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

    private fun decodeOrientedSampledBitmap(file: File, maxEdge: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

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

        val orientation = runCatching {
            ExifInterface(file.absolutePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL,
            )
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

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
            else -> return ensureArgb8888(raw)
        }

        return try {
            val rotated = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
            if (rotated !== raw && !raw.isRecycled) raw.recycle()
            ensureArgb8888(rotated)
        } catch (_: Throwable) {
            ensureArgb8888(raw)
        }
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
