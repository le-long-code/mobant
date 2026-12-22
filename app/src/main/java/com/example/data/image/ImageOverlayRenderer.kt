package com.example.data.image

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

internal object ImageOverlayRenderer {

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
}
