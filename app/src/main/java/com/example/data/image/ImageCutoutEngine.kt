package com.example.data.image

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import com.example.capture.SubjectCutoutGeometry
import com.example.capture.SubjectSegmentationEngine
import com.google.mlkit.common.MlKitException
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentationResult
import java.io.File
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/**
 * In-memory raw ML Kit mask for one detected subject inside the Image Editor.
 */
data class EditorRawSubjectMask(
    val rawIndex: Int,
    val startX: Int,
    val startY: Int,
    val width: Int,
    val height: Int,
    val confidences: FloatArray,
    val areaFraction: Float,
    val meanConfidence: Float,
)

data class EditorCachedSegmentation(
    val sourceWidth: Int,
    val sourceHeight: Int,
    val subjects: List<EditorRawSubjectMask>,
)

data class EditorAutoCutoutResult(
    val status: CutoutEngineStatus,
    val maskBitmap: Bitmap? = null,
    val segmentation: EditorCachedSegmentation? = null,
    val candidates: List<CutoutSubjectCandidate> = emptyList(),
    val errorMessage: String? = null,
)

/**
 * Self-contained cutout & alpha-mask engine for the Image Editor mini-app.
 * Supports:
 * - On-device Google ML Kit Subject Segmentation (multi-subject + instant re-thresholding)
 * - Soft Keep / Erase brush mask painting
 * - Magic Wand color removal (flood-fill or global chroma with tolerance & feather)
 * - Morphological despeckle/hole-fill, edge choke/erode, invert, and tight alpha trimming
 * - Local persistence under `filesDir/editor_cutouts/`
 */
object ImageCutoutEngine {

    private const val CUTOUT_DIR_NAME = "editor_cutouts"
    private const val LAYER_IMAGE_DIR_NAME = "editor_layers"

    fun cutoutsDir(context: Context): File = File(context.filesDir, CUTOUT_DIR_NAME).apply { mkdirs() }

    fun layerImagesDir(context: Context): File = File(context.filesDir, LAYER_IMAGE_DIR_NAME).apply { mkdirs() }

    fun resolveMaskFile(context: Context, relativePath: String): File = File(cutoutsDir(context), relativePath)

    fun resolveLayerImageFile(context: Context, relativePath: String): File = File(layerImagesDir(context), relativePath)

    suspend fun saveMaskBitmap(context: Context, mask: Bitmap, prefix: String = "mask"): String =
        withContext(Dispatchers.IO) {
            val fileName = "${prefix}_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}.png"
            val file = File(cutoutsDir(context), fileName)
            file.outputStream().use { out ->
                mask.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            fileName
        }

    suspend fun saveLayerImageBitmap(context: Context, bitmap: Bitmap, prefix: String = "layer"): String =
        withContext(Dispatchers.IO) {
            val fileName = "${prefix}_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}.png"
            val file = File(layerImagesDir(context), fileName)
            file.outputStream().use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            fileName
        }

    fun loadMaskBitmap(context: Context, relativePath: String?): Bitmap? {
        if (relativePath.isNullOrBlank()) return null
        val file = resolveMaskFile(context, relativePath)
        if (!file.exists()) return null
        return runCatching {
            BitmapFactory.decodeFile(
                file.absolutePath,
                BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 },
            )
        }.getOrNull()
    }

    fun loadLayerImageBitmap(context: Context, relativePath: String?): Bitmap? {
        if (relativePath.isNullOrBlank()) return null
        val file = resolveLayerImageFile(context, relativePath)
        if (!file.exists()) return null
        return runCatching {
            BitmapFactory.decodeFile(
                file.absolutePath,
                BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 },
            )
        }.getOrNull()
    }

    /**
     * Runs on-device ML Kit multi-subject segmentation on [source].
     * Returns an alpha-channel mask bitmap matching [source]'s dimensions plus cached raw masks
     * so users can tweak threshold, feather, choke, despeckle, or subject selection instantaneously.
     */
    suspend fun runAutoSubjectCutout(
        source: Bitmap,
        refineConfig: CutoutRefineConfig = CutoutRefineConfig(),
    ): EditorAutoCutoutResult = withContext(Dispatchers.Default) {
        val segmenter = runCatching { SubjectSegmentationEngine.createClient() }.getOrElse { err ->
            return@withContext classifyMlKitFailure(err)
        }
        try {
            val input = InputImage.fromBitmap(source, 0)
            val result: SubjectSegmentationResult = suspendCancellableCoroutine { cont ->
                segmenter.process(input)
                    .addOnSuccessListener { if (cont.isActive) cont.resume(it) }
                    .addOnFailureListener { if (cont.isActive) cont.resumeWith(Result.failure(it)) }
                    .addOnCanceledListener { if (cont.isActive) cont.cancel() }
            }

            val totalPx = (source.width.toLong() * source.height.toLong()).coerceAtLeast(1L)
            val rawSubjects = result.subjects.mapIndexedNotNull { idx, subj ->
                val buf = subj.confidenceMask ?: return@mapIndexedNotNull null
                val mw = subj.width
                val mh = subj.height
                val count = mw * mh
                if (mw <= 0 || mh <= 0) return@mapIndexedNotNull null
                val dup = buf.duplicate()
                dup.rewind()
                if (dup.remaining() < count) return@mapIndexedNotNull null
                val floats = FloatArray(count)
                dup.get(floats)
                var fgCount = 0
                var sum = 0.0
                for (i in 0 until count) {
                    val c = floats[i].coerceIn(0f, 1f)
                    if (c >= refineConfig.threshold) {
                        fgCount++
                        sum += c
                    }
                }
                val area = (fgCount.toDouble() / totalPx.toDouble()).toFloat().coerceIn(0f, 1f)
                if (fgCount == 0 || area < 0.002f) return@mapIndexedNotNull null
                EditorRawSubjectMask(
                    rawIndex = idx,
                    startX = subj.startX,
                    startY = subj.startY,
                    width = mw,
                    height = mh,
                    confidences = floats,
                    areaFraction = area,
                    meanConfidence = (sum / fgCount.toDouble()).toFloat().coerceIn(0f, 1f),
                )
            }

            if (rawSubjects.isEmpty()) {
                return@withContext EditorAutoCutoutResult(
                    status = CutoutEngineStatus.EMPTY,
                    errorMessage = "No clear subject detected. Try the Color Wand or Keep/Erase Brush.",
                )
            }

            val sorted = rawSubjects.sortedByDescending { it.areaFraction }
            val seg = EditorCachedSegmentation(
                sourceWidth = source.width,
                sourceHeight = source.height,
                subjects = sorted,
            )
            val allSelected = sorted.map { it.rawIndex }.toSet()
            val mask = buildMaskFromSegmentation(seg, allSelected, refineConfig)
            val candidates = sorted.mapIndexed { order, item ->
                CutoutSubjectCandidate(
                    rawIndex = item.rawIndex,
                    label = "Subject ${order + 1}",
                    areaFraction = item.areaFraction,
                    meanConfidence = item.meanConfidence,
                    selected = item.rawIndex in allSelected,
                )
            }
            EditorAutoCutoutResult(
                status = CutoutEngineStatus.READY,
                maskBitmap = mask,
                segmentation = seg,
                candidates = candidates,
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            classifyMlKitFailure(t)
        } finally {
            runCatching { segmenter.close() }
        }
    }

    /**
     * Rebuilds a full-frame ARGB_8888 alpha mask bitmap from cached raw ML Kit masks without
     * invoking ML Kit again. Stored pixels use pure white RGB with alpha `0..255`.
     */
    fun buildMaskFromSegmentation(
        seg: EditorCachedSegmentation,
        selectedIndices: Set<Int>,
        refineConfig: CutoutRefineConfig,
    ): Bitmap {
        val cfg = refineConfig.clamped()
        val w = seg.sourceWidth.coerceAtLeast(1)
        val h = seg.sourceHeight.coerceAtLeast(1)
        val total = w * h
        val maxConf = FloatArray(total)

        for (subj in seg.subjects) {
            if (subj.rawIndex !in selectedIndices) continue
            for (sy in 0 until subj.height) {
                val dy = subj.startY + sy
                if (dy !in 0 until h) continue
                val srcRow = sy * subj.width
                val dstRow = dy * w
                for (sx in 0 until subj.width) {
                    val dx = subj.startX + sx
                    if (dx !in 0 until w) continue
                    val c = subj.confidences[srcRow + sx].coerceIn(0f, 1f)
                    if (c > maxConf[dstRow + dx]) {
                        maxConf[dstRow + dx] = c
                    }
                }
            }
        }

        val threshold = cfg.threshold
        val fgMask = BooleanArray(total) { maxConf[it] >= threshold }

        if (cfg.despeckle && total >= 64) {
            val minIsland = (total * 0.0005f).roundToInt().coerceIn(4, 220)
            val maxHole = (total * 0.0004f).roundToInt().coerceIn(3, 140)
            SubjectCutoutGeometry.despeckleAndFillHoles(fgMask, w, h, minIsland, maxHole)
        }

        val eroded = if (cfg.erodeIterations > 0) {
            SubjectCutoutGeometry.erodeMask(fgMask, w, h, cfg.erodeIterations)
        } else {
            fgMask
        }

        val feather = cfg.feather
        val pixels = IntArray(total)
        for (i in 0 until total) {
            if (!eroded[i]) {
                pixels[i] = Color.TRANSPARENT
            } else {
                val c = maxConf[i]
                val alpha = when {
                    feather <= 0.001f -> 255
                    c >= threshold + feather -> 255
                    c <= threshold -> 180
                    else -> {
                        val t = ((c - threshold) / feather).coerceIn(0f, 1f)
                        (t * 255f).roundToInt().coerceIn(0, 255)
                    }
                }
                pixels[i] = Color.argb(alpha, 255, 255, 255)
            }
        }

        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
            setPixels(pixels, 0, w, 0, 0, w, h)
        }
    }

    /**
     * Creates a full-opacity solid white mask bitmap matching [width] x [height].
     */
    fun createOpaqueMask(width: Int, height: Int): Bitmap {
        return Bitmap.createBitmap(width.coerceAtLeast(1), height.coerceAtLeast(1), Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.WHITE)
        }
    }

    /**
     * Stamps a soft circular Keep (opaque white) or Erase (transparent) stroke onto [existingMask]
     * and returns a new mask bitmap (does not mutate [existingMask]).
     */
    fun applyBrushStrokeToMask(
        existingMask: Bitmap,
        points: List<NormalizedPoint>,
        brush: CutoutBrushConfig,
        isErase: Boolean,
    ): Bitmap {
        val cfg = brush.clamped()
        val w = existingMask.width.coerceAtLeast(1)
        val h = existingMask.height.coerceAtLeast(1)
        val out = existingMask.copy(Bitmap.Config.ARGB_8888, true)
        if (points.isEmpty()) return out

        val pixels = IntArray(w * h)
        out.getPixels(pixels, 0, w, 0, 0, w, h)

        val radiusPx = (cfg.radiusFraction * max(w, h)).coerceAtLeast(4f)
        val innerRatio = (cfg.hardness * 0.85f).coerceIn(0.1f, 0.92f)
        val innerSq = (radiusPx * innerRatio) * (radiusPx * innerRatio)
        val outerSq = radiusPx * radiusPx

        val stamp: (Float, Float) -> Unit = { nx, ny ->
            val cx = nx * w
            val cy = ny * h
            val x0 = max(0, (cx - radiusPx).toInt())
            val x1 = min(w - 1, (cx + radiusPx).toInt())
            val y0 = max(0, (cy - radiusPx).toInt())
            val y1 = min(h - 1, (cy + radiusPx).toInt())
            for (y in y0..y1) {
                val dy = y - cy
                val row = y * w
                for (x in x0..x1) {
                    val dx = x - cx
                    val dSq = dx * dx + dy * dy
                    if (dSq > outerSq) continue
                    val strength = if (dSq <= innerSq) {
                        1f
                    } else {
                        val d = sqrt(dSq.toDouble()).toFloat()
                        ((radiusPx - d) / (radiusPx * (1f - innerRatio)).coerceAtLeast(1f)).coerceIn(0f, 1f)
                    }
                    val curAlpha = (pixels[row + x] ushr 24) and 0xFF
                    val nextAlpha = if (isErase) {
                        (curAlpha * (1f - strength)).roundToInt().coerceIn(0, 255)
                    } else {
                        max(curAlpha, (strength * 255f).roundToInt().coerceIn(0, 255))
                    }
                    pixels[row + x] = if (nextAlpha == 0) Color.TRANSPARENT else Color.argb(nextAlpha, 255, 255, 255)
                }
            }
        }

        for (i in points.indices) {
            val p0 = points[i]
            stamp(p0.x.coerceIn(0f, 1f), p0.y.coerceIn(0f, 1f))
            if (i + 1 < points.size) {
                val p1 = points[i + 1]
                val distPx = hypot(((p1.x - p0.x) * w).toDouble(), ((p1.y - p0.y) * h).toDouble()).toFloat()
                val steps = max(1, (distPx / max(2f, radiusPx * 0.35f)).toInt())
                for (s in 1 until steps) {
                    val t = s.toFloat() / steps.toFloat()
                    stamp(
                        (p0.x + (p1.x - p0.x) * t).coerceIn(0f, 1f),
                        (p0.y + (p1.y - p0.y) * t).coerceIn(0f, 1f),
                    )
                }
            }
        }

        out.setPixels(pixels, 0, w, 0, 0, w, h)
        return out
    }

    /**
     * Magic Wand color removal: removes pixels matching the color sampled at ([normX], [normY])
     * from [existingMask] using either 4-connected flood-fill ([CutoutWandConfig.contiguous] = true)
     * or global color-key chroma matching. Works completely offline with zero ML model dependency!
     */
    fun applyMagicWandToMask(
        source: Bitmap,
        existingMask: Bitmap?,
        normX: Float,
        normY: Float,
        config: CutoutWandConfig,
    ): Bitmap {
        val cfg = config.clamped()
        val w = source.width.coerceAtLeast(1)
        val h = source.height.coerceAtLeast(1)
        val baseMask = if (existingMask != null && existingMask.width == w && existingMask.height == h) {
            existingMask.copy(Bitmap.Config.ARGB_8888, true)
        } else if (existingMask != null) {
            Bitmap.createScaledBitmap(existingMask, w, h, true)
        } else {
            createOpaqueMask(w, h)
        }

        val total = w * h
        val srcPixels = IntArray(total)
        val maskPixels = IntArray(total)
        source.getPixels(srcPixels, 0, w, 0, 0, w, h)
        baseMask.getPixels(maskPixels, 0, w, 0, 0, w, h)

        val sx = (normX.coerceIn(0f, 1f) * (w - 1)).roundToInt().coerceIn(0, w - 1)
        val sy = (normY.coerceIn(0f, 1f) * (h - 1)).roundToInt().coerceIn(0, h - 1)
        val seedPx = srcPixels[sy * w + sx]
        val seedR = (seedPx shr 16) and 0xFF
        val seedG = (seedPx shr 8) and 0xFF
        val seedB = seedPx and 0xFF

        // Max Euclidean RGB distance is sqrt(3 * 255^2) ≈ 441.67
        val maxDist = 441.67f
        val tolDist = cfg.tolerance * maxDist
        val softDist = tolDist + cfg.feather * maxDist * 0.6f

        fun colorDist(px: Int): Float {
            val dr = ((px shr 16) and 0xFF) - seedR
            val dg = ((px shr 8) and 0xFF) - seedG
            val db = (px and 0xFF) - seedB
            return sqrt((dr * dr + dg * dg + db * db).toDouble()).toFloat()
        }

        if (cfg.contiguous) {
            val visited = BooleanArray(total)
            val queue = IntArray(total)
            var head = 0
            var tail = 0
            val startIdx = sy * w + sx
            queue[tail++] = startIdx
            visited[startIdx] = true

            while (head < tail) {
                val idx = queue[head++]
                val dist = colorDist(srcPixels[idx])
                if (dist > softDist) continue

                val curAlpha = (maskPixels[idx] ushr 24) and 0xFF
                val nextAlpha = if (dist <= tolDist) {
                    0
                } else {
                    val t = ((dist - tolDist) / (softDist - tolDist).coerceAtLeast(1f)).coerceIn(0f, 1f)
                    min(curAlpha, (t * 255f).roundToInt())
                }
                maskPixels[idx] = if (nextAlpha == 0) Color.TRANSPARENT else Color.argb(nextAlpha, 255, 255, 255)

                if (dist <= tolDist) {
                    val x = idx % w
                    val y = idx / w
                    if (x > 0 && !visited[idx - 1]) {
                        visited[idx - 1] = true
                        queue[tail++] = idx - 1
                    }
                    if (x + 1 < w && !visited[idx + 1]) {
                        visited[idx + 1] = true
                        queue[tail++] = idx + 1
                    }
                    if (y > 0 && !visited[idx - w]) {
                        visited[idx - w] = true
                        queue[tail++] = idx - w
                    }
                    if (y + 1 < h && !visited[idx + w]) {
                        visited[idx + w] = true
                        queue[tail++] = idx + w
                    }
                }
            }
        } else {
            for (i in 0 until total) {
                val dist = colorDist(srcPixels[i])
                if (dist > softDist) continue
                val curAlpha = (maskPixels[i] ushr 24) and 0xFF
                val nextAlpha = if (dist <= tolDist) {
                    0
                } else {
                    val t = ((dist - tolDist) / (softDist - tolDist).coerceAtLeast(1f)).coerceIn(0f, 1f)
                    min(curAlpha, (t * 255f).roundToInt())
                }
                maskPixels[i] = if (nextAlpha == 0) Color.TRANSPARENT else Color.argb(nextAlpha, 255, 255, 255)
            }
        }

        baseMask.setPixels(maskPixels, 0, w, 0, 0, w, h)
        return baseMask
    }

    /**
     * Applies [mask] alpha channel onto [source] to produce a transparent ARGB_8888 bitmap.
     */
    fun applyMaskToBitmap(
        source: Bitmap,
        mask: Bitmap,
        invert: Boolean = false,
    ): Bitmap {
        val w = source.width.coerceAtLeast(1)
        val h = source.height.coerceAtLeast(1)
        val scaledMask = if (mask.width != w || mask.height != h) {
            Bitmap.createScaledBitmap(mask, w, h, true)
        } else {
            mask
        }
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val srcPixels = IntArray(w * h)
        val maskPixels = IntArray(w * h)
        source.getPixels(srcPixels, 0, w, 0, 0, w, h)
        scaledMask.getPixels(maskPixels, 0, w, 0, 0, w, h)

        for (i in srcPixels.indices) {
            val srcPx = srcPixels[i]
            val srcA = (srcPx ushr 24) and 0xFF
            var maskA = (maskPixels[i] ushr 24) and 0xFF
            if (invert) maskA = 255 - maskA
            val finalA = (srcA * maskA) / 255
            srcPixels[i] = if (finalA == 0) Color.TRANSPARENT else (finalA shl 24) or (srcPx and 0x00FFFFFF)
        }
        out.setPixels(srcPixels, 0, w, 0, 0, w, h)
        if (scaledMask !== mask && !scaledMask.isRecycled) scaledMask.recycle()
        return out
    }

    /**
     * Inverts an alpha mask bitmap (opaque becomes transparent and vice versa).
     */
    fun invertMask(mask: Bitmap): Bitmap {
        val w = mask.width.coerceAtLeast(1)
        val h = mask.height.coerceAtLeast(1)
        val pixels = IntArray(w * h)
        mask.getPixels(pixels, 0, w, 0, 0, w, h)
        for (i in pixels.indices) {
            val a = 255 - ((pixels[i] ushr 24) and 0xFF)
            pixels[i] = if (a == 0) Color.TRANSPARENT else Color.argb(a, 255, 255, 255)
        }
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
            setPixels(pixels, 0, w, 0, 0, w, h)
        }
    }

    /**
     * Trims empty transparent borders around a cutout bitmap with optional [paddingPx].
     */
    fun trimTransparentBounds(bitmap: Bitmap, paddingPx: Int = 0): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        var minX = w
        var minY = h
        var maxX = -1
        var maxY = -1
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                if (((pixels[row + x] ushr 24) and 0xFF) > 4) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }
        if (maxX < minX || maxY < minY) return bitmap
        val pad = paddingPx.coerceIn(0, 128)
        val left = (minX - pad).coerceIn(0, w - 1)
        val top = (minY - pad).coerceIn(0, h - 1)
        val right = (maxX + 1 + pad).coerceIn(left + 1, w)
        val bottom = (maxY + 1 + pad).coerceIn(top + 1, h)
        if (left == 0 && top == 0 && right == w && bottom == h) return bitmap
        return Bitmap.createBitmap(bitmap, left, top, right - left, bottom - top)
    }

    /**
     * Composites a transparent bitmap onto a solid matte color (e.g., for JPEG export).
     */
    fun flattenOntoColor(bitmap: Bitmap, matteColorArgb: Int): Bitmap {
        val out = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(matteColorArgb)
        canvas.drawBitmap(bitmap, 0f, 0f, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        return out
    }

    /**
     * Creates a tinted ruby-red/cyan quick preview mask overlay drawn over the source image
     * when inspecting a cutout mask.
     */
    fun buildCutoutPreviewWithBackdrop(
        maskedBitmap: Bitmap,
        backdrop: CutoutBackdropPreview,
    ): Bitmap {
        if (backdrop == CutoutBackdropPreview.CHECKER) return maskedBitmap
        val color = when (backdrop) {
            CutoutBackdropPreview.WHITE -> Color.WHITE
            CutoutBackdropPreview.DARK -> Color.rgb(12, 18, 26)
            CutoutBackdropPreview.TEAL -> Color.rgb(0, 104, 118)
            CutoutBackdropPreview.CHECKER -> Color.TRANSPARENT
        }
        return flattenOntoColor(maskedBitmap, color)
    }

    private fun classifyMlKitFailure(err: Throwable): EditorAutoCutoutResult {
        val msg = err.message.orEmpty()
        val isPending = (err is MlKitException && err.errorCode == MlKitException.UNAVAILABLE) ||
            msg.contains("optional module", ignoreCase = true) ||
            msg.contains("waiting for", ignoreCase = true) ||
            msg.contains("download", ignoreCase = true)
        return if (isPending) {
            EditorAutoCutoutResult(
                status = CutoutEngineStatus.MODEL_PENDING,
                errorMessage = "ML Kit model is downloading via Play Services. Meanwhile, use Color Wand or Keep/Erase Brush!",
            )
        } else {
            EditorAutoCutoutResult(
                status = CutoutEngineStatus.ERROR,
                errorMessage = msg.ifBlank { "Auto Subject detection unavailable. Use Color Wand or Keep/Erase Brush." },
            )
        }
    }

    /**
     * Cleanly applies PorterDuff DST_IN alpha compositing when drawing a masked layer.
     */
    internal fun applyDstInMask(canvas: Canvas, mask: Bitmap, width: Float, height: Float) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
        }
        canvas.drawBitmap(mask, null, android.graphics.RectF(0f, 0f, width, height), paint)
    }
}
