package com.example.data.image

import android.graphics.Bitmap
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Pure Android multi-layer non-destructive compositor for the Image Editor mini-app.
 * Renders bottom-to-top [EditorLayer] stacks with per-layer visibility, opacity, blend modes,
 * spatial 2D transforms (offset/scale/rotate/flip), alpha cutout masks, gradients, text, and markup.
 */
object ImageLayerCompositor {

    /**
     * Composites [recipe] layers onto an `ARGB_8888` canvas matching [gradedBase] dimensions.
     *
     * @param gradedBase The base image bitmap after transform, crop, and color grading/filters.
     * @param recipe Edit recipe containing the ordered bottom-to-top layer stack.
     * @param resolveLayerBitmap Lookup for extra image layers (`layer.sourceRelativePath`).
     * @param resolveMaskBitmap Lookup for cutout alpha masks (`layer.maskRelativePath`).
     * @param isolateLayerId Optional layer ID to render alone with transparent background (for cutout export).
     * @param includeMarkup Whether to include legacy/MARKUP layer strokes when compositing.
     */
    fun composite(
        gradedBase: Bitmap,
        recipe: ImageEditRecipe,
        resolveLayerBitmap: (String) -> Bitmap? = { null },
        resolveMaskBitmap: (String) -> Bitmap? = { null },
        isolateLayerId: String? = null,
        includeMarkup: Boolean = true,
    ): Bitmap {
        val w = gradedBase.width.coerceAtLeast(1)
        val h = gradedBase.height.coerceAtLeast(1)
        val output = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val layers = recipe.layers

        if (layers.isEmpty()) {
            canvas.drawBitmap(gradedBase, 0f, 0f, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
            if (includeMarkup && (recipe.strokes.isNotEmpty() || recipe.textOverlays.isNotEmpty())) {
                ImageOverlayRenderer.drawOverlays(output, recipe.strokes, recipe.textOverlays)
            }
            return output
        }

        val targetLayers = if (isolateLayerId != null) {
            layers.filter { it.id == isolateLayerId }
        } else {
            layers.filter { it.visible && it.opacity > 0.001f }
        }

        for (layer in targetLayers) {
            if (!includeMarkup && layer.type == EditorLayerType.MARKUP) continue
            val effectiveOpacity = if (isolateLayerId != null) 1f else layer.opacity.coerceIn(0f, 1f)
            val paint = createBlendPaint(
                blendMode = if (isolateLayerId != null) LayerBlendMode.NORMAL else layer.blendMode,
                opacity = effectiveOpacity,
            )

            when (layer.type) {
                EditorLayerType.SOLID_COLOR -> {
                    val colorPaint = createBlendPaint(layer.blendMode, effectiveOpacity).apply {
                        color = layer.solidColorArgb
                        style = Paint.Style.FILL
                    }
                    canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), colorPaint)
                }

                EditorLayerType.GRADIENT -> {
                    val rad = layer.gradientAngleDeg * (PI / 180.0)
                    val cx = w * 0.5f
                    val cy = h * 0.5f
                    val halfSpan = kotlin.math.hypot(w.toDouble(), h.toDouble()).toFloat() * 0.5f
                    val dx = (cos(rad) * halfSpan).toFloat()
                    val dy = (sin(rad) * halfSpan).toFloat()
                    val shader = LinearGradient(
                        cx - dx, cy - dy,
                        cx + dx, cy + dy,
                        layer.solidColorArgb,
                        layer.gradientEndColorArgb,
                        Shader.TileMode.CLAMP,
                    )
                    val gradPaint = createBlendPaint(layer.blendMode, effectiveOpacity).apply {
                        this.shader = shader
                        style = Paint.Style.FILL
                    }
                    canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), gradPaint)
                }

                EditorLayerType.IMAGE -> {
                    val rawBmp = when {
                        layer.isBaseImage -> gradedBase
                        !layer.sourceRelativePath.isNullOrBlank() -> resolveLayerBitmap(layer.sourceRelativePath)
                        else -> null
                    } ?: continue

                    val maskBmp = if (layer.hasCutoutMask && !layer.maskRelativePath.isNullOrBlank()) {
                        resolveMaskBitmap(layer.maskRelativePath)
                    } else {
                        null
                    }

                    val prepared = if (maskBmp != null) {
                        ImageCutoutEngine.applyMaskToBitmap(rawBmp, maskBmp, invert = layer.maskInverted)
                    } else {
                        rawBmp
                    }

                    drawTransformedBitmapLayer(
                        canvas = canvas,
                        bitmap = prepared,
                        layer = layer,
                        canvasW = w,
                        canvasH = h,
                        paint = paint,
                    )

                    if (prepared !== rawBmp && !prepared.isRecycled) {
                        prepared.recycle()
                    }
                }

                EditorLayerType.TEXT -> {
                    if (layer.textContent.isNotBlank()) {
                        drawTextLayer(
                            canvas = canvas,
                            layer = layer,
                            canvasW = w,
                            canvasH = h,
                            opacity = effectiveOpacity,
                            blendMode = if (isolateLayerId != null) LayerBlendMode.NORMAL else layer.blendMode,
                        )
                    }
                }

                EditorLayerType.MARKUP -> {
                    if (recipe.strokes.isNotEmpty() || recipe.textOverlays.isNotEmpty()) {
                        val markupBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        ImageOverlayRenderer.drawOverlays(markupBmp, recipe.strokes, recipe.textOverlays)
                        canvas.drawBitmap(markupBmp, 0f, 0f, paint)
                        if (!markupBmp.isRecycled) markupBmp.recycle()
                    }
                }
            }
        }

        return output
    }

    /**
     * Generates a compact preview thumbnail for one [EditorLayer] to show inside the Layers panel.
     */
    fun renderLayerThumbnail(
        layer: EditorLayer,
        gradedBase: Bitmap?,
        resolveLayerBitmap: (String) -> Bitmap? = { null },
        resolveMaskBitmap: (String) -> Bitmap? = { null },
        sizePx: Int = 96,
    ): Bitmap {
        val side = sizePx.coerceIn(48, 160)
        val thumb = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(thumb)
        when (layer.type) {
            EditorLayerType.SOLID_COLOR -> canvas.drawColor(layer.solidColorArgb)
            EditorLayerType.GRADIENT -> {
                val shader = LinearGradient(
                    0f, 0f, side.toFloat(), side.toFloat(),
                    layer.solidColorArgb, layer.gradientEndColorArgb,
                    Shader.TileMode.CLAMP,
                )
                canvas.drawRect(0f, 0f, side.toFloat(), side.toFloat(), Paint().apply { this.shader = shader })
            }
            EditorLayerType.IMAGE -> {
                val src = when {
                    layer.isBaseImage -> gradedBase
                    !layer.sourceRelativePath.isNullOrBlank() -> resolveLayerBitmap(layer.sourceRelativePath)
                    else -> null
                } ?: return thumb
                val mask = if (layer.hasCutoutMask && !layer.maskRelativePath.isNullOrBlank()) {
                    resolveMaskBitmap(layer.maskRelativePath)
                } else null
                val prepared = if (mask != null) {
                    ImageCutoutEngine.applyMaskToBitmap(src, mask, invert = layer.maskInverted)
                } else {
                    src
                }
                val ratio = min(side.toFloat() / prepared.width.coerceAtLeast(1), side.toFloat() / prepared.height.coerceAtLeast(1))
                val dw = prepared.width * ratio
                val dh = prepared.height * ratio
                val dst = RectF((side - dw) * 0.5f, (side - dh) * 0.5f, (side + dw) * 0.5f, (side + dh) * 0.5f)
                canvas.drawBitmap(prepared, null, dst, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
                if (prepared !== src && !prepared.isRecycled) prepared.recycle()
            }
            EditorLayerType.TEXT -> {
                val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = layer.textColorArgb
                    textSize = side * 0.48f
                    isFakeBoldText = true
                    textAlign = Paint.Align.CENTER
                }
                canvas.drawText("T", side * 0.5f, side * 0.66f, p)
            }
            EditorLayerType.MARKUP -> {
                val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.rgb(77, 208, 225)
                    style = Paint.Style.STROKE
                    strokeWidth = 6f
                    strokeCap = Paint.Cap.ROUND
                }
                canvas.drawLine(side * 0.22f, side * 0.72f, side * 0.78f, side * 0.28f, p)
            }
        }
        return thumb
    }

    /**
     * Builds the default initial layer stack when a user opens Cutout or Layers on an older recipe.
     */
    fun buildDefaultLayers(
        baseName: String,
        hasMarkup: Boolean,
        legacyTextOverlays: List<TextOverlayItem>,
    ): List<EditorLayer> {
        val list = mutableListOf<EditorLayer>()
        list.add(
            EditorLayer(
                id = "base_image",
                name = baseName.substringBeforeLast('.', baseName).take(24).ifBlank { "Background Image" },
                type = EditorLayerType.IMAGE,
                isBaseImage = true,
            ),
        )
        if (hasMarkup) {
            list.add(
                EditorLayer(
                    id = "markup_layer",
                    name = "Markup & Ink",
                    type = EditorLayerType.MARKUP,
                ),
            )
        }
        legacyTextOverlays.forEachIndexed { idx, item ->
            list.add(
                EditorLayer(
                    id = "text_${item.id}",
                    name = item.text.take(18).ifBlank { "Text ${idx + 1}" },
                    type = EditorLayerType.TEXT,
                    offsetX = (item.x - 0.5f),
                    offsetY = (item.y - 0.5f),
                    textContent = item.text,
                    textColorArgb = item.colorArgb,
                    textSizeFraction = item.sizeFraction,
                    textWithBackground = item.withBackground,
                ),
            )
        }
        return list
    }

    private fun drawTransformedBitmapLayer(
        canvas: Canvas,
        bitmap: Bitmap,
        layer: EditorLayer,
        canvasW: Int,
        canvasH: Int,
        paint: Paint,
    ) {
        val bw = bitmap.width.toFloat().coerceAtLeast(1f)
        val bh = bitmap.height.toFloat().coerceAtLeast(1f)
        // Base fit: if it's the base image, fill canvas exactly; if extra overlay, fit inside canvas centered
        val fitScale = if (layer.isBaseImage) {
            min(canvasW / bw, canvasH / bh)
        } else {
            min(canvasW / bw, canvasH / bh) * 0.85f
        }
        val finalScale = fitScale * layer.scale.coerceIn(0.1f, 4f)
        val cx = canvasW * (0.5f + layer.offsetX)
        val cy = canvasH * (0.5f + layer.offsetY)

        val matrix = Matrix().apply {
            postTranslate(-bw * 0.5f, -bh * 0.5f)
            postScale(
                if (layer.flipHorizontal) -finalScale else finalScale,
                finalScale,
            )
            if (kotlin.math.abs(layer.rotationDegrees) > 0.05f) {
                postRotate(layer.rotationDegrees)
            }
            postTranslate(cx, cy)
        }
        canvas.drawBitmap(bitmap, matrix, paint)
    }

    private fun drawTextLayer(
        canvas: Canvas,
        layer: EditorLayer,
        canvasW: Int,
        canvasH: Int,
        opacity: Float,
        blendMode: LayerBlendMode,
    ) {
        val minDim = min(canvasW, canvasH).toFloat().coerceAtLeast(1f)
        val textSizePx = (layer.textSizeFraction * minDim * layer.scale.coerceIn(0.25f, 4f)).coerceAtLeast(16f)
        val cx = canvasW * (0.5f + layer.offsetX)
        val cy = canvasH * (0.5f + layer.offsetY)
        val alphaInt = (opacity * Color.alpha(layer.textColorArgb)).roundToInt().coerceIn(0, 255)

        val textPaint = createBlendPaint(blendMode, 1f).apply {
            color = Color.argb(alphaInt, Color.red(layer.textColorArgb), Color.green(layer.textColorArgb), Color.blue(layer.textColorArgb))
            textSize = textSizePx
            isFakeBoldText = true
            textAlign = Paint.Align.CENTER
        }
        val bounds = Rect()
        textPaint.getTextBounds(layer.textContent, 0, layer.textContent.length, bounds)

        canvas.save()
        if (kotlin.math.abs(layer.rotationDegrees) > 0.05f) {
            canvas.rotate(layer.rotationDegrees, cx, cy)
        }
        if (layer.textWithBackground) {
            val padH = textSizePx * 0.45f
            val padV = textSizePx * 0.25f
            val pillRect = RectF(
                cx - bounds.width() / 2f - padH,
                cy - bounds.height() / 2f - padV,
                cx + bounds.width() / 2f + padH,
                cy + bounds.height() / 2f + padV,
            )
            val luma = Color.red(layer.textColorArgb) * 0.299f +
                Color.green(layer.textColorArgb) * 0.587f +
                Color.blue(layer.textColorArgb) * 0.114f
            val bgAlpha = (opacity * if (luma > 140f) 205f else 220f).roundToInt().coerceIn(0, 255)
            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (luma > 140f) Color.argb(bgAlpha, 12, 18, 26) else Color.argb(bgAlpha, 245, 247, 250)
                style = Paint.Style.FILL
            }
            canvas.drawRoundRect(pillRect, textSizePx * 0.35f, textSizePx * 0.35f, bgPaint)
        }
        val baseline = cy - bounds.exactCenterY()
        canvas.drawText(layer.textContent, cx, baseline, textPaint)
        canvas.restore()
    }

    private fun createBlendPaint(blendMode: LayerBlendMode, opacity: Float): Paint {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        paint.alpha = (opacity.coerceIn(0f, 1f) * 255f).roundToInt()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            paint.blendMode = when (blendMode) {
                LayerBlendMode.NORMAL -> BlendMode.SRC_OVER
                LayerBlendMode.MULTIPLY -> BlendMode.MULTIPLY
                LayerBlendMode.SCREEN -> BlendMode.SCREEN
                LayerBlendMode.OVERLAY -> BlendMode.OVERLAY
                LayerBlendMode.DARKEN -> BlendMode.DARKEN
                LayerBlendMode.LIGHTEN -> BlendMode.LIGHTEN
                LayerBlendMode.SOFT_LIGHT -> BlendMode.SOFT_LIGHT
            }
        } else {
            paint.xfermode = when (blendMode) {
                LayerBlendMode.NORMAL -> null
                LayerBlendMode.MULTIPLY -> PorterDuffXfermode(PorterDuff.Mode.MULTIPLY)
                LayerBlendMode.SCREEN -> PorterDuffXfermode(PorterDuff.Mode.SCREEN)
                LayerBlendMode.OVERLAY -> PorterDuffXfermode(PorterDuff.Mode.OVERLAY)
                LayerBlendMode.DARKEN -> PorterDuffXfermode(PorterDuff.Mode.DARKEN)
                LayerBlendMode.LIGHTEN -> PorterDuffXfermode(PorterDuff.Mode.LIGHTEN)
                LayerBlendMode.SOFT_LIGHT -> PorterDuffXfermode(PorterDuff.Mode.OVERLAY)
            }
        }
        return paint
    }
}
