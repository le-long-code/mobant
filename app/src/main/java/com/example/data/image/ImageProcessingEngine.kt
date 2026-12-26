package com.example.data.image

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ColorMatrix
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.InputStream
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Pure local Android image manipulation engine.
 * Supports non-destructive transform, crop, ColorMatrix presets & grading,
 * highlights/shadows/vibrance/vignette/grain, sharpen/blur convolution,
 * markup strokes/redaction/text overlays, and 64-bin RGB/Luma histograms.
 */
object ImageProcessingEngine {

    const val PREVIEW_MAX_EDGE = 1280
    const val EXPORT_MAX_EDGE = 4096

    private fun openSourceStream(context: Context, source: ImageEditorSource): InputStream? {
        return runCatching {
            when (source) {
                is ImageEditorSource.WorkspaceArtifact -> source.file.takeIf { it.exists() }?.inputStream()
                is ImageEditorSource.TutorialStep -> source.file.takeIf { it.exists() }?.inputStream()
                is ImageEditorSource.LocalFile -> source.file.takeIf { it.exists() }?.inputStream()
                is ImageEditorSource.SafImage -> context.contentResolver.openInputStream(Uri.parse(source.entry.uriString))
                is ImageEditorSource.ExternalUri -> context.contentResolver.openInputStream(source.uri)
            }
        }.getOrNull()
    }

    fun loadBitmap(
        context: Context,
        source: ImageEditorSource,
        maxEdge: Int = PREVIEW_MAX_EDGE,
    ): Bitmap? {
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        val boundsStream = openSourceStream(context, source) ?: return null
        // BitmapFactory.decodeStream always returns null when inJustDecodeBounds = true;
        // inspect outWidth / outHeight instead of treating the null return as failure.
        runCatching {
            boundsStream.use { BitmapFactory.decodeStream(it, null, boundsOpts) }
        }.onFailure { return null }
        if (boundsOpts.outWidth <= 0 || boundsOpts.outHeight <= 0) return null

        val sampleSize = computeInSampleSize(boundsOpts.outWidth, boundsOpts.outHeight, maxEdge)
        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = runCatching {
            openSourceStream(context, source)?.use { BitmapFactory.decodeStream(it, null, decodeOpts) }
        }.getOrNull() ?: return null

        val exifOrientation = runCatching {
            openSourceStream(context, source)?.use {
                ExifInterface(it).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL,
                )
            } ?: ExifInterface.ORIENTATION_NORMAL
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        val oriented = applyExifOrientation(decoded, exifOrientation)
        val scaled = scaleDownIfNeeded(oriented, maxEdge)
        if (scaled !== oriented && !oriented.isRecycled) {
            oriented.recycle()
        }
        return scaled
    }

    fun readOriginalDimensions(context: Context, source: ImageEditorSource): Pair<Int, Int> {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        runCatching {
            openSourceStream(context, source)?.use { BitmapFactory.decodeStream(it, null, opts) }
        }
        val orientation = runCatching {
            openSourceStream(context, source)?.use {
                ExifInterface(it).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL,
                )
            } ?: ExifInterface.ORIENTATION_NORMAL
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
     * Full non-destructive render pipeline:
     * transform -> crop -> color/filter -> effects -> layers (with cutout masks & blend modes) -> markup/text.
     */
    fun renderFullPipeline(
        source: Bitmap,
        recipe: ImageEditRecipe,
        includeOverlays: Boolean = true,
        resolveLayerBitmap: (String) -> Bitmap? = { null },
        resolveMaskBitmap: (String) -> Bitmap? = { null },
        isolateLayerId: String? = null,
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

        if (recipe.layers.isNotEmpty()) {
            val composited = ImageLayerCompositor.composite(
                gradedBase = graded,
                recipe = recipe,
                resolveLayerBitmap = resolveLayerBitmap,
                resolveMaskBitmap = resolveMaskBitmap,
                isolateLayerId = isolateLayerId,
                includeMarkup = includeOverlays,
            )
            if (graded !== source && !graded.isRecycled) {
                graded.recycle()
            }
            return composited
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
    ): Bitmap = ImageColorEffects.applyColorAndEffects(source, adjustments, preset, presetIntensity)

    fun buildCompositeColorMatrix(
        adj: ImageAdjustments,
        preset: ImageFilterPreset,
        presetIntensity: Float,
    ): ColorMatrix = ImageColorEffects.buildCompositeColorMatrix(adj, preset, presetIntensity)

    fun drawOverlays(
        target: Bitmap,
        strokes: List<MarkupStroke>,
        textOverlays: List<TextOverlayItem>,
    ) = ImageOverlayRenderer.drawOverlays(target, strokes, textOverlays)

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
