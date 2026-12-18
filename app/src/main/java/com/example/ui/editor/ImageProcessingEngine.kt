package com.example.ui.editor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.media.ExifInterface
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Pure local Android image manipulation engine.
 * Supports non-destructive transform, crop, ColorMatrix presets & grading,
 * highlights/shadows/vibrance/vignette/grain, sharpen/blur convolution,
 * markup strokes/redaction/text overlays, and 64-bin RGB/Luma histograms.
 */
object ImageProcessingEngine {

    const val PREVIEW_MAX_EDGE = 1280
    const val EXPORT_MAX_EDGE = 4096

    fun loadBitmap(
        context: Context,
        source: ImageEditorSource,
        maxEdge: Int = PREVIEW_MAX_EDGE,
    ): Bitmap? {
        val openStream: () -> InputStream? = when (source) {
            is ImageEditorSource.WorkspaceArtifact -> { -> source.file.takeIf { it.exists() }?.inputStream() }
            is ImageEditorSource.TutorialStep -> { -> source.file.takeIf { it.exists() }?.inputStream() }
            is ImageEditorSource.LocalFile -> { -> source.file.takeIf { it.exists() }?.inputStream() }
            is ImageEditorSource.SafImage -> { ->
                runCatching { context.contentResolver.openInputStream(Uri.parse(source.entry.uriString)) }.getOrNull()
            }
            is ImageEditorSource.ExternalUri -> { ->
                runCatching { context.contentResolver.openInputStream(source.uri) }.getOrNull()
            }
        }

        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        openStream()?.use { BitmapFactory.decodeStream(it, null, boundsOpts) } ?: return null
        if (boundsOpts.outWidth <= 0 || boundsOpts.outHeight <= 0) return null

        val sampleSize = computeInSampleSize(boundsOpts.outWidth, boundsOpts.outHeight, maxEdge)
        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = openStream()?.use { BitmapFactory.decodeStream(it, null, decodeOpts) } ?: return null

        val exifOrientation = runCatching {
            openStream()?.use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }
                ?: ExifInterface.ORIENTATION_NORMAL
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        val oriented = applyExifOrientation(decoded, exifOrientation)
        return scaleDownIfNeeded(oriented, maxEdge)
    }

    fun readOriginalDimensions(context: Context, source: ImageEditorSource): Pair<Int, Int> {
        val openStream: () -> InputStream? = when (source) {
            is ImageEditorSource.WorkspaceArtifact -> { -> source.file.takeIf { it.exists() }?.inputStream() }
            is ImageEditorSource.TutorialStep -> { -> source.file.takeIf { it.exists() }?.inputStream() }
            is ImageEditorSource.LocalFile -> { -> source.file.takeIf { it.exists() }?.inputStream() }
            is ImageEditorSource.SafImage -> { ->
                runCatching { context.contentResolver.openInputStream(Uri.parse(source.entry.uriString)) }.getOrNull()
            }
            is ImageEditorSource.ExternalUri -> { ->
                runCatching { context.contentResolver.openInputStream(source.uri) }.getOrNull()
            }
        }
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        openStream()?.use { BitmapFactory.decodeStream(it, null, opts) }
        val orientation = runCatching {
            openStream()?.use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }
                ?: ExifInterface.ORIENTATION_NORMAL
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        val swap = orientation == ExifInterface.ORIENTATION_ROTATE_90 ||
            orientation == ExifInterface.ORIENTATION_ROTATE_270 ||
            orientation == ExifInterface.ORIENTATION_TRANSPOSE ||
            orientation == ExifInterface.ORIENTATION_TRANSVERSE
        val w = opts.outWidth.coerceAtLeast(0)
        val h = opts.outHeight.coerceAtLeast(0)
        return if (swap) h to w else w to h
    }

    /**
     * Renders transformed base bitmap (before crop/overlays) so the Crop tool UI
     * can display the full rotated frame with interactive handles.
     */
    fun renderPreCropPreview(
        source: Bitmap,
        recipe: ImageEditRecipe,
    ): Bitmap {
        val transformed = applyTransform(source, recipe.transform)
        val graded = applyColorAndEffects(transformed, recipe.adjustments, recipe.filterPreset, recipe.filterIntensity)
        if (graded !== transformed && transformed !== source && !transformed.isRecycled) {
            transformed.recycle()
        }
        return graded
    }

    /**
     * Full non-destructive render pipeline: transform -> color/filter -> effects -> crop -> markup/text.
     */
    fun renderFullPipeline(
        source: Bitmap,
        recipe: ImageEditRecipe,
        includeOverlays: Boolean = true,
    ): Bitmap {
        val transformed = applyTransform(source, recipe.transform)
        val cropped = applyCrop(transformed, recipe.cropRect)
        if (cropped !== transformed && transformed !== source && !transformed.isRecycled) {
            transformed.recycle()
        }
        val graded = applyColorAndEffects(cropped, recipe.adjustments, recipe.filterPreset, recipe.filterIntensity)
        if (graded !== cropped && cropped !== source && !cropped.isRecycled) {
            cropped.recycle()
        }
        if (!includeOverlays || (recipe.strokes.isEmpty() && recipe.textOverlays.isEmpty())) {
            return graded
        }
        val withOverlays = graded.copy(Bitmap.Config.ARGB_8888, true)
        drawOverlays(withOverlays, recipe.strokes, recipe.textOverlays)
        if (graded !== source && !graded.isRecycled) {
            graded.recycle()
        }
        return withOverlays
    }

    fun applyTransform(source: Bitmap, transform: ImageTransformState): Bitmap {
        if (transform.isDefault) return source
        val matrix = Matrix()
        val sx = if (transform.flipHorizontal) -1f else 1f
        val sy = if (transform.flipVertical) -1f else 1f
        if (sx != 1f || sy != 1f) {
            matrix.postScale(sx, sy, source.width / 2f, source.height / 2f)
        }
        val totalAngle = (transform.rotationQuarterTurns % 4) * 90f + transform.straightenDegrees
        if (abs(totalAngle) > 0.01f) {
            matrix.postRotate(totalAngle)
        }
        return Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
    }

    fun applyCrop(source: Bitmap, cropRect: NormalizedCropRect): Bitmap {
        if (cropRect.isFullFrame) return source
        val clamped = cropRect.clamped(minSize = 0.05f)
        val x = (clamped.left * source.width).roundToInt().coerceIn(0, source.width - 1)
        val y = (clamped.top * source.height).roundToInt().coerceIn(0, source.height - 1)
        val w = (clamped.width * source.width).roundToInt().coerceIn(1, source.width - x)
        val h = (clamped.height * source.height).roundToInt().coerceIn(1, source.height - y)
        return Bitmap.createBitmap(source, x, y, w, h)
    }

    fun applyColorAndEffects(
        source: Bitmap,
        adjustments: ImageAdjustments,
        preset: ImageFilterPreset,
        presetIntensity: Float,
    ): Bitmap {
        val hasPreset = preset != ImageFilterPreset.ORIGINAL && presetIntensity > 0.001f
        val hasMatrixAdj = adjustments.exposure != 0f ||
            adjustments.brightness != 0f ||
            adjustments.contrast != 0f ||
            adjustments.saturation != 0f ||
            adjustments.warmth != 0f ||
            adjustments.tint != 0f ||
            adjustments.fade > 0f

        var current: Bitmap = if (hasMatrixAdj || hasPreset) {
            val matrix = buildCompositeColorMatrix(adjustments, preset, presetIntensity)
            val result = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(result)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                colorFilter = ColorMatrixColorFilter(matrix)
            }
            canvas.drawBitmap(source, 0f, 0f, paint)
            result
        } else {
            source
        }

        if (adjustments.needsPixelPass) {
            val next = applyPixelAdjustments(current, adjustments)
            if (current !== source && !current.isRecycled) current.recycle()
            current = next
        }

        if (adjustments.blur > 0.5f) {
            val radius = ((adjustments.blur / 100f) * 14f).roundToInt().coerceIn(1, 14)
            val next = applyBoxBlur(current, radius)
            if (current !== source && !current.isRecycled) current.recycle()
            current = next
        }

        if (adjustments.sharpen > 0.5f) {
            val amount = (adjustments.sharpen / 100f) * 1.4f
            val next = applySharpen(current, amount)
            if (current !== source && !current.isRecycled) current.recycle()
            current = next
        }

        return current
    }

    fun buildCompositeColorMatrix(
        adj: ImageAdjustments,
        preset: ImageFilterPreset,
        presetIntensity: Float,
    ): ColorMatrix {
        val matrix = ColorMatrix()

        // Exposure (multiplier)
        if (adj.exposure != 0f) {
            val factor = Math.pow(2.0, (adj.exposure / 65.0)).toFloat()
            matrix.postConcat(
                ColorMatrix(
                    floatArrayOf(
                        factor, 0f, 0f, 0f, 0f,
                        0f, factor, 0f, 0f, 0f,
                        0f, 0f, factor, 0f, 0f,
                        0f, 0f, 0f, 1f, 0f,
                    ),
                ),
            )
        }

        // Contrast & Brightness
        if (adj.contrast != 0f || adj.brightness != 0f) {
            val c = (1f + adj.contrast / 100f).coerceIn(0.2f, 2.2f)
            val b = adj.brightness * 1.15f
            val translate = (-0.5f * c + 0.5f) * 255f + b
            matrix.postConcat(
                ColorMatrix(
                    floatArrayOf(
                        c, 0f, 0f, 0f, translate,
                        0f, c, 0f, 0f, translate,
                        0f, 0f, c, 0f, translate,
                        0f, 0f, 0f, 1f, 0f,
                    ),
                ),
            )
        }

        // Saturation
        if (adj.saturation != 0f) {
            val sat = (1f + adj.saturation / 100f).coerceIn(0f, 2.4f)
            val satMatrix = ColorMatrix().apply { setSaturation(sat) }
            matrix.postConcat(satMatrix)
        }

        // Warmth (temperature) & Tint
        if (adj.warmth != 0f || adj.tint != 0f) {
            val w = adj.warmth / 100f
            val t = adj.tint / 100f
            val rScale = (1f + w * 0.22f + t * 0.08f).coerceIn(0.6f, 1.5f)
            val gScale = (1f - t * 0.14f).coerceIn(0.6f, 1.4f)
            val bScale = (1f - w * 0.24f + t * 0.08f).coerceIn(0.6f, 1.5f)
            matrix.postConcat(
                ColorMatrix(
                    floatArrayOf(
                        rScale, 0f, 0f, 0f, w * 14f,
                        0f, gScale, 0f, 0f, -t * 10f,
                        0f, 0f, bScale, 0f, -w * 14f,
                        0f, 0f, 0f, 1f, 0f,
                    ),
                ),
            )
        }

        // Fade (lifted blacks)
        if (adj.fade > 0f) {
            val f = (adj.fade / 100f).coerceIn(0f, 1f)
            val scale = 1f - f * 0.28f
            val offset = f * 48f
            matrix.postConcat(
                ColorMatrix(
                    floatArrayOf(
                        scale, 0f, 0f, 0f, offset,
                        0f, scale, 0f, 0f, offset,
                        0f, 0f, scale, 0f, offset,
                        0f, 0f, 0f, 1f, 0f,
                    ),
                ),
            )
        }

        // Preset filter matrix blended by intensity
        if (preset != ImageFilterPreset.ORIGINAL && presetIntensity > 0.001f) {
            val presetMat = presetMatrix(preset).array
            val identity = ColorMatrix().array
            val t = presetIntensity.coerceIn(0f, 1f)
            val blended = FloatArray(20) { i ->
                identity[i] + (presetMat[i] - identity[i]) * t
            }
            matrix.postConcat(ColorMatrix(blended))
        }

        return matrix
    }

    private fun presetMatrix(preset: ImageFilterPreset): ColorMatrix {
        return when (preset) {
            ImageFilterPreset.ORIGINAL -> ColorMatrix()
            ImageFilterPreset.VIVID -> ColorMatrix().apply {
                setSaturation(1.42f)
                postConcat(
                    ColorMatrix(
                        floatArrayOf(
                            1.10f, 0f, 0f, 0f, -8f,
                            0f, 1.10f, 0f, 0f, -8f,
                            0f, 0f, 1.12f, 0f, -6f,
                            0f, 0f, 0f, 1f, 0f,
                        ),
                    ),
                )
            }
            ImageFilterPreset.NOIR -> ColorMatrix().apply {
                setSaturation(0f)
                postConcat(
                    ColorMatrix(
                        floatArrayOf(
                            1.38f, 0f, 0f, 0f, -40f,
                            0f, 1.38f, 0f, 0f, -40f,
                            0f, 0f, 1.38f, 0f, -40f,
                            0f, 0f, 0f, 1f, 0f,
                        ),
                    ),
                )
            }
            ImageFilterPreset.WARM_FILM -> ColorMatrix(
                floatArrayOf(
                    1.12f, 0.04f, 0f, 0f, 10f,
                    0.02f, 1.04f, 0.02f, 0f, 4f,
                    0f, 0f, 0.88f, 0f, -8f,
                    0f, 0f, 0f, 1f, 0f,
                ),
            )
            ImageFilterPreset.COOL_CYBER -> ColorMatrix(
                floatArrayOf(
                    0.88f, 0.0f, 0.08f, 0f, -8f,
                    0.0f, 1.06f, 0.08f, 0f, 4f,
                    0.04f, 0.10f, 1.20f, 0f, 12f,
                    0f, 0f, 0f, 1f, 0f,
                ),
            )
            ImageFilterPreset.CRISP_BW -> ColorMatrix().apply {
                setSaturation(0f)
                postConcat(
                    ColorMatrix(
                        floatArrayOf(
                            1.18f, 0f, 0f, 0f, -14f,
                            0f, 1.18f, 0f, 0f, -14f,
                            0f, 0f, 1.18f, 0f, -14f,
                            0f, 0f, 0f, 1f, 0f,
                        ),
                    ),
                )
            }
            ImageFilterPreset.CINEMA -> ColorMatrix(
                floatArrayOf(
                    1.10f, 0.02f, 0f, 0f, -4f,
                    0f, 1.02f, 0.03f, 0f, -2f,
                    0.02f, 0.08f, 1.08f, 0f, 6f,
                    0f, 0f, 0f, 1f, 0f,
                ),
            )
            ImageFilterPreset.FADED -> ColorMatrix(
                floatArrayOf(
                    0.86f, 0.02f, 0.02f, 0f, 22f,
                    0.02f, 0.86f, 0.02f, 0f, 22f,
                    0.02f, 0.02f, 0.88f, 0f, 26f,
                    0f, 0f, 0f, 1f, 0f,
                ),
            )
            ImageFilterPreset.GOLDEN -> ColorMatrix(
                floatArrayOf(
                    1.22f, 0.06f, 0f, 0f, 12f,
                    0.04f, 1.08f, 0f, 0f, 4f,
                    0f, 0f, 0.80f, 0f, -16f,
                    0f, 0f, 0f, 1f, 0f,
                ),
            )
            ImageFilterPreset.SLATE -> ColorMatrix().apply {
                setSaturation(0.62f)
                postConcat(
                    ColorMatrix(
                        floatArrayOf(
                            0.94f, 0f, 0.06f, 0f, -4f,
                            0f, 1.00f, 0.05f, 0f, 0f,
                            0.02f, 0.06f, 1.12f, 0f, 8f,
                            0f, 0f, 0f, 1f, 0f,
                        ),
                    ),
                )
            }
        }
    }

    private fun applyPixelAdjustments(source: Bitmap, adj: ImageAdjustments): Bitmap {
        val w = source.width
        val h = source.height
        val pixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)

        val vib = adj.vibrance / 100f
        val hi = adj.highlights / 100f
        val sh = adj.shadows / 100f
        val vig = (adj.vignette / 100f).coerceIn(0f, 1f)
        val grainAmount = (adj.grain / 100f) * 38f
        val rng = if (grainAmount > 0.1f) Random(42) else null

        val cx = w * 0.5f
        val cy = h * 0.5f
        val maxDistSq = cx * cx + cy * cy

        for (y in 0 until h) {
            val dy = y - cy
            val dySq = dy * dy
            val rowOffset = y * w
            for (x in 0 until w) {
                val idx = rowOffset + x
                val px = pixels[idx]
                val a = px and 0xFF000000.toInt()
                var r = ((px shr 16) and 0xFF).toFloat()
                var g = ((px shr 8) and 0xFF).toFloat()
                var b = (px and 0xFF).toFloat()

                val luma = (0.299f * r + 0.587f * g + 0.114f * b) / 255f

                // Shadows & Highlights recovery
                if (sh != 0f && luma < 0.6f) {
                    val weight = (1f - luma / 0.6f) * (1f - luma / 0.6f)
                    val delta = sh * 72f * weight
                    r += delta
                    g += delta
                    b += delta
                }
                if (hi != 0f && luma > 0.4f) {
                    val weight = ((luma - 0.4f) / 0.6f) * ((luma - 0.4f) / 0.6f)
                    val delta = hi * 72f * weight
                    r += delta
                    g += delta
                    b += delta
                }

                // Smart vibrance (boosts muted colors more than already saturated colors)
                if (vib != 0f) {
                    val maxCh = max(r, max(g, b))
                    val avg = (r + g + b) / 3f
                    val amt = ((maxCh - avg) / 255f)
                    val scale = vib * (1f - abs(amt)) * 1.4f
                    r += (r - avg) * scale
                    g += (g - avg) * scale
                    b += (b - avg) * scale
                }

                // Radial vignette
                if (vig > 0.001f) {
                    val dx = x - cx
                    val normDistSq = (dx * dx + dySq) / maxDistSq
                    val falloff = 1f - vig * 0.78f * (normDistSq * normDistSq).coerceIn(0f, 1.2f)
                    r *= falloff
                    g *= falloff
                    b *= falloff
                }

                // Film grain
                if (rng != null) {
                    val noise = (rng.nextFloat() - 0.5f) * 2f * grainAmount
                    r += noise
                    g += noise
                    b += noise
                }

                val ri = r.toInt().coerceIn(0, 255)
                val gi = g.toInt().coerceIn(0, 255)
                val bi = b.toInt().coerceIn(0, 255)
                pixels[idx] = a or (ri shl 16) or (gi shl 8) or bi
            }
        }

        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(pixels, 0, w, 0, 0, w, h)
        return out
    }

    private fun applyBoxBlur(source: Bitmap, radius: Int): Bitmap {
        val w = source.width
        val h = source.height
        val src = IntArray(w * h)
        val tmp = IntArray(w * h)
        val dst = IntArray(w * h)
        source.getPixels(src, 0, w, 0, 0, w, h)

        val r = radius.coerceIn(1, 14)
        // Horizontal pass
        for (y in 0 until h) {
            val row = y * w
            var rSum = 0
            var gSum = 0
            var bSum = 0
            var count = 0
            for (i in 0..min(r, w - 1)) {
                val p = src[row + i]
                rSum += (p shr 16) and 0xFF
                gSum += (p shr 8) and 0xFF
                bSum += p and 0xFF
                count++
            }
            for (x in 0 until w) {
                val a = src[row + x] and 0xFF000000.toInt()
                tmp[row + x] = a or ((rSum / count) shl 16) or ((gSum / count) shl 8) or (bSum / count)
                val removeIdx = x - r
                if (removeIdx >= 0) {
                    val p = src[row + removeIdx]
                    rSum -= (p shr 16) and 0xFF
                    gSum -= (p shr 8) and 0xFF
                    bSum -= p and 0xFF
                    count--
                }
                val addIdx = x + r + 1
                if (addIdx < w) {
                    val p = src[row + addIdx]
                    rSum += (p shr 16) and 0xFF
                    gSum += (p shr 8) and 0xFF
                    bSum += p and 0xFF
                    count++
                }
            }
        }
        // Vertical pass
        for (x in 0 until w) {
            var rSum = 0
            var gSum = 0
            var bSum = 0
            var count = 0
            for (i in 0..min(r, h - 1)) {
                val p = tmp[i * w + x]
                rSum += (p shr 16) and 0xFF
                gSum += (p shr 8) and 0xFF
                bSum += p and 0xFF
                count++
            }
            for (y in 0 until h) {
                val a = tmp[y * w + x] and 0xFF000000.toInt()
                dst[y * w + x] = a or ((rSum / count) shl 16) or ((gSum / count) shl 8) or (bSum / count)
                val removeY = y - r
                if (removeY >= 0) {
                    val p = tmp[removeY * w + x]
                    rSum -= (p shr 16) and 0xFF
                    gSum -= (p shr 8) and 0xFF
                    bSum -= p and 0xFF
                    count--
                }
                val addY = y + r + 1
                if (addY < h) {
                    val p = tmp[addY * w + x]
                    rSum += (p shr 16) and 0xFF
                    gSum += (p shr 8) and 0xFF
                    bSum += p and 0xFF
                    count++
                }
            }
        }
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(dst, 0, w, 0, 0, w, h)
        return out
    }

    private fun applySharpen(source: Bitmap, amount: Float): Bitmap {
        val w = source.width
        val h = source.height
        val src = IntArray(w * h)
        val dst = IntArray(w * h)
        source.getPixels(src, 0, w, 0, 0, w, h)
        src.copyInto(dst)

        val centerWeight = 1f + 4f * amount
        val edgeWeight = -amount

        for (y in 1 until h - 1) {
            val row = y * w
            for (x in 1 until w - 1) {
                val c = src[row + x]
                val t = src[row - w + x]
                val b = src[row + w + x]
                val l = src[row + x - 1]
                val r = src[row + x + 1]

                val cr = ((c shr 16) and 0xFF) * centerWeight +
                    (((t shr 16) and 0xFF) + ((b shr 16) and 0xFF) + ((l shr 16) and 0xFF) + ((r shr 16) and 0xFF)) * edgeWeight
                val cg = ((c shr 8) and 0xFF) * centerWeight +
                    (((t shr 8) and 0xFF) + ((b shr 8) and 0xFF) + ((l shr 8) and 0xFF) + ((r shr 8) and 0xFF)) * edgeWeight
                val cb = (c and 0xFF) * centerWeight +
                    ((t and 0xFF) + (b and 0xFF) + (l and 0xFF) + (r and 0xFF)) * edgeWeight

                val a = c and 0xFF000000.toInt()
                dst[row + x] = a or
                    (cr.toInt().coerceIn(0, 255) shl 16) or
                    (cg.toInt().coerceIn(0, 255) shl 8) or
                    cb.toInt().coerceIn(0, 255)
            }
        }
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(dst, 0, w, 0, 0, w, h)
        return out
    }

    fun drawOverlays(
        target: Bitmap,
        strokes: List<MarkupStroke>,
        textOverlays: List<TextOverlayItem>,
    ) {
        val canvas = Canvas(target)
        val w = target.width.toFloat()
        val h = target.height.toFloat()
        val minDim = min(w, h).coerceAtLeast(1f)

        for (stroke in strokes) {
            if (stroke.points.isEmpty()) continue
            val strokePx = (stroke.strokeWidthFraction * minDim).coerceAtLeast(2f)
            when (stroke.tool) {
                MarkupTool.PEN, MarkupTool.HIGHLIGHTER -> {
                    val path = Path()
                    val first = stroke.points.first()
                    path.moveTo(first.x * w, first.y * h)
                    for (i in 1 until stroke.points.size) {
                        val pt = stroke.points[i]
                        path.lineTo(pt.x * w, pt.y * h)
                    }
                    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = if (stroke.tool == MarkupTool.HIGHLIGHTER) {
                            Color.argb(
                                105,
                                Color.red(stroke.colorArgb),
                                Color.green(stroke.colorArgb),
                                Color.blue(stroke.colorArgb),
                            )
                        } else {
                            stroke.colorArgb
                        }
                        style = Paint.Style.STROKE
                        strokeWidth = if (stroke.tool == MarkupTool.HIGHLIGHTER) strokePx * 2.4f else strokePx
                        strokeCap = if (stroke.tool == MarkupTool.HIGHLIGHTER) Paint.Cap.SQUARE else Paint.Cap.ROUND
                        strokeJoin = Paint.Join.ROUND
                    }
                    if (stroke.points.size == 1) {
                        canvas.drawPoint(first.x * w, first.y * h, paint)
                    } else {
                        canvas.drawPath(path, paint)
                    }
                }
                MarkupTool.ARROW -> {
                    val start = stroke.points.first()
                    val end = stroke.points.last()
                    val sx = start.x * w
                    val sy = start.y * h
                    val ex = end.x * w
                    val ey = end.y * h
                    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = stroke.colorArgb
                        style = Paint.Style.STROKE
                        strokeWidth = strokePx
                        strokeCap = Paint.Cap.ROUND
                    }
                    canvas.drawLine(sx, sy, ex, ey, paint)
                    val angle = atan2((ey - sy).toDouble(), (ex - sx).toDouble())
                    val headLen = (strokePx * 4.2f).coerceAtLeast(16f)
                    val spread = PI / 6.5
                    val x1 = ex - (headLen * cos(angle - spread)).toFloat()
                    val y1 = ey - (headLen * sin(angle - spread)).toFloat()
                    val x2 = ex - (headLen * cos(angle + spread)).toFloat()
                    val y2 = ey - (headLen * sin(angle + spread)).toFloat()
                    val headPath = Path().apply {
                        moveTo(ex, ey)
                        lineTo(x1, y1)
                        lineTo(x2, y2)
                        close()
                    }
                    val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = stroke.colorArgb
                        style = Paint.Style.FILL
                    }
                    canvas.drawPath(headPath, fillPaint)
                }
                MarkupTool.RECT -> {
                    val start = stroke.points.first()
                    val end = stroke.points.last()
                    val rect = RectF(
                        min(start.x, end.x) * w,
                        min(start.y, end.y) * h,
                        max(start.x, end.x) * w,
                        max(start.y, end.y) * h,
                    )
                    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = stroke.colorArgb
                        style = Paint.Style.STROKE
                        strokeWidth = strokePx
                    }
                    canvas.drawRoundRect(rect, strokePx * 1.2f, strokePx * 1.2f, paint)
                }
                MarkupTool.OVAL -> {
                    val start = stroke.points.first()
                    val end = stroke.points.last()
                    val rect = RectF(
                        min(start.x, end.x) * w,
                        min(start.y, end.y) * h,
                        max(start.x, end.x) * w,
                        max(start.y, end.y) * h,
                    )
                    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = stroke.colorArgb
                        style = Paint.Style.STROKE
                        strokeWidth = strokePx
                    }
                    canvas.drawOval(rect, paint)
                }
                MarkupTool.REDACT -> {
                    val start = stroke.points.first()
                    val end = stroke.points.last()
                    val left = (min(start.x, end.x) * w).roundToInt().coerceIn(0, target.width - 1)
                    val top = (min(start.y, end.y) * h).roundToInt().coerceIn(0, target.height - 1)
                    val right = (max(start.x, end.x) * w).roundToInt().coerceIn(left + 1, target.width)
                    val bottom = (max(start.y, end.y) * h).roundToInt().coerceIn(top + 1, target.height)
                    pixelateRegion(target, canvas, Rect(left, top, right, bottom))
                }
                MarkupTool.TEXT -> Unit
            }
        }

        for (item in textOverlays) {
            if (item.text.isBlank()) continue
            val textSizePx = (item.sizeFraction * minDim).coerceAtLeast(18f)
            val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = item.colorArgb
                textSize = textSizePx
                isFakeBoldText = true
                textAlign = Paint.Align.CENTER
            }
            val bounds = Rect()
            textPaint.getTextBounds(item.text, 0, item.text.length, bounds)
            val cx = item.x * w
            val cy = item.y * h
            val baseline = cy - bounds.exactCenterY()

            if (item.withBackground) {
                val padH = textSizePx * 0.45f
                val padV = textSizePx * 0.25f
                val pillRect = RectF(
                    cx - bounds.width() / 2f - padH,
                    cy - bounds.height() / 2f - padV,
                    cx + bounds.width() / 2f + padH,
                    cy + bounds.height() / 2f + padV,
                )
                val bgLuminance = Color.red(item.colorArgb) * 0.299f +
                    Color.green(item.colorArgb) * 0.587f +
                    Color.blue(item.colorArgb) * 0.114f
                val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = if (bgLuminance > 140f) Color.argb(200, 12, 18, 26) else Color.argb(215, 245, 247, 250)
                    style = Paint.Style.FILL
                }
                canvas.drawRoundRect(pillRect, textSizePx * 0.35f, textSizePx * 0.35f, bgPaint)
            }
            canvas.drawText(item.text, cx, baseline, textPaint)
        }
    }

    private fun pixelateRegion(target: Bitmap, canvas: Canvas, rect: Rect) {
        val regionW = rect.width().coerceAtLeast(1)
        val regionH = rect.height().coerceAtLeast(1)
        val blockSize = max(10, min(regionW, regionH) / 9)
        val paint = Paint()
        var y = rect.top
        while (y < rect.bottom) {
            var x = rect.left
            while (x < rect.right) {
                val sampleX = min(x + blockSize / 2, target.width - 1)
                val sampleY = min(y + blockSize / 2, target.height - 1)
                paint.color = target.getPixel(sampleX, sampleY)
                canvas.drawRect(
                    x.toFloat(),
                    y.toFloat(),
                    min(x + blockSize, rect.right).toFloat(),
                    min(y + blockSize, rect.bottom).toFloat(),
                    paint,
                )
                x += blockSize
            }
            y += blockSize
        }
    }

    fun computeHistogram(bitmap: Bitmap, bins: Int = 64): ImageHistogram {
        val rBins = FloatArray(bins)
        val gBins = FloatArray(bins)
        val bBins = FloatArray(bins)
        val lBins = FloatArray(bins)

        val step = max(1, min(bitmap.width, bitmap.height) / 96)
        val scale = (bins - 1) / 255f
        var y = 0
        while (y < bitmap.height) {
            var x = 0
            while (x < bitmap.width) {
                val px = bitmap.getPixel(x, y)
                val r = (px shr 16) and 0xFF
                val g = (px shr 8) and 0xFF
                val b = px and 0xFF
                val l = (0.299f * r + 0.587f * g + 0.114f * b).toInt().coerceIn(0, 255)
                rBins[(r * scale).toInt()] += 1f
                gBins[(g * scale).toInt()] += 1f
                bBins[(b * scale).toInt()] += 1f
                lBins[(l * scale).toInt()] += 1f
                x += step
            }
            y += step
        }

        val maxVal = max(
            max(rBins.maxOrNull() ?: 1f, gBins.maxOrNull() ?: 1f),
            max(bBins.maxOrNull() ?: 1f, lBins.maxOrNull() ?: 1f),
        ).coerceAtLeast(1f)
        for (i in 0 until bins) {
            rBins[i] /= maxVal
            gBins[i] /= maxVal
            bBins[i] /= maxVal
            lBins[i] /= maxVal
        }
        return ImageHistogram(rBins, gBins, bBins, lBins)
    }

    fun autoEnhanceAdjustments(bitmap: Bitmap): ImageAdjustments {
        var sumLuma = 0.0
        var minLuma = 255
        var maxLuma = 0
        var count = 0
        val step = max(1, min(bitmap.width, bitmap.height) / 80)
        var y = 0
        while (y < bitmap.height) {
            var x = 0
            while (x < bitmap.width) {
                val px = bitmap.getPixel(x, y)
                val l = (0.299f * ((px shr 16) and 0xFF) + 0.587f * ((px shr 8) and 0xFF) + 0.114f * (px and 0xFF)).toInt()
                sumLuma += l
                if (l < minLuma) minLuma = l
                if (l > maxLuma) maxLuma = l
                count++
                x += step
            }
            y += step
        }
        val avg = if (count > 0) (sumLuma / count).toFloat() else 128f
        val range = (maxLuma - minLuma).coerceAtLeast(1)
        val brightnessBoost = ((126f - avg) * 0.35f).coerceIn(-18f, 22f)
        val contrastBoost = if (range < 210) ((210 - range) * 0.18f).coerceIn(4f, 28f) else 6f
        return ImageAdjustments(
            brightness = brightnessBoost,
            contrast = contrastBoost,
            vibrance = 18f,
            shadows = if (avg < 110f) 16f else 6f,
            highlights = if (maxLuma > 245) -10f else 0f,
            sharpen = 16f,
        )
    }

    fun encodeBitmap(
        bitmap: Bitmap,
        format: ImageExportFormat,
        quality: Int,
        resizePreset: ExportResizePreset,
    ): ByteArray {
        val resized = resizePreset.maxLongEdge?.let { scaleDownIfNeeded(bitmap, it) } ?: bitmap
        val out = ByteArrayOutputStream()
        resized.compress(format.toCompressFormat(), quality.coerceIn(10, 100), out)
        if (resized !== bitmap && !resized.isRecycled) resized.recycle()
        return out.toByteArray()
    }

    fun scaleDownIfNeeded(bitmap: Bitmap, maxEdge: Int): Bitmap {
        val longEdge = max(bitmap.width, bitmap.height)
        if (longEdge <= maxEdge) return bitmap
        val ratio = maxEdge.toFloat() / longEdge.toFloat()
        val w = (bitmap.width * ratio).roundToInt().coerceAtLeast(1)
        val h = (bitmap.height * ratio).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, w, h, true)
    }

    private fun computeInSampleSize(width: Int, height: Int, maxEdge: Int): Int {
        var sample = 1
        while (max(width / sample, height / sample) > maxEdge * 2) {
            sample *= 2
        }
        return sample.coerceAtLeast(1)
    }

    private fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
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
            else -> return bitmap
        }
        val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (rotated !== bitmap && !bitmap.isRecycled) {
            bitmap.recycle()
        }
        return rotated
    }
}
