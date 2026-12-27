package com.example.data.browser

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface

/**
 * Draws numbered Set-of-Mark (SoM) bounding-box overlays onto a WebView viewport screenshot
 * aligned to the exact element rectangles from [AutoDomSnapshot].
 */
object BrowserSetOfMarkRenderer {
    private val BOX_COLORS = intArrayOf(
        Color.rgb(37, 99, 235),   // Blue
        Color.rgb(16, 185, 129),  // Emerald
        Color.rgb(234, 88, 12),   // Orange
        Color.rgb(147, 51, 234),  // Purple
        Color.rgb(220, 38, 38),   // Red
        Color.rgb(13, 148, 136),  // Teal
    )

    fun renderAnnotatedBitmap(
        source: Bitmap,
        snapshot: AutoDomSnapshot,
        maxMarks: Int = 80,
    ): Bitmap {
        val out = source.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(out)
        val scaleX = out.width.toFloat() / snapshot.viewportWidthCss.coerceAtLeast(1.0).toFloat()
        val scaleY = out.height.toFloat() / snapshot.viewportHeightCss.coerceAtLeast(1.0).toFloat()

        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = (out.width / 420f).coerceIn(2f, 4.5f)
        }
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
        val badgeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            typeface = Typeface.MONOSPACE
            isFakeBoldText = true
            textSize = (out.width / 46f).coerceIn(14f, 24f)
        }

        val visibleElements = snapshot.elements.filter { it.isInViewport }.take(maxMarks)
        visibleElements.forEachIndexed { idx, el ->
            val color = BOX_COLORS[idx % BOX_COLORS.size]
            val left = (el.leftCss.toFloat() * scaleX).coerceIn(0f, out.width - 2f)
            val top = (el.topCss.toFloat() * scaleY).coerceIn(0f, out.height - 2f)
            val right = ((el.leftCss + el.widthCss).toFloat() * scaleX).coerceIn(left + 4f, out.width.toFloat())
            val bottom = ((el.topCss + el.heightCss).toFloat() * scaleY).coerceIn(top + 4f, out.height.toFloat())
            val rect = RectF(left, top, right, bottom)

            fillPaint.color = Color.argb(26, Color.red(color), Color.green(color), Color.blue(color))
            canvas.drawRoundRect(rect, 4f, 4f, fillPaint)

            strokePaint.color = color
            canvas.drawRoundRect(rect, 4f, 4f, strokePaint)

            val label = el.refId
            val textW = textPaint.measureText(label)
            val padX = 7f
            val badgeH = textPaint.textSize + 8f
            val badgeW = textW + padX * 2f
            val badgeTop = if (top >= badgeH + 2f) top - badgeH else top
            val badgeLeft = left.coerceIn(0f, (out.width - badgeW).coerceAtLeast(0f))
            val badgeRect = RectF(badgeLeft, badgeTop, badgeLeft + badgeW, badgeTop + badgeH)

            badgeBgPaint.color = color
            canvas.drawRoundRect(badgeRect, 5f, 5f, badgeBgPaint)
            canvas.drawText(
                label,
                badgeLeft + padX,
                badgeTop + textPaint.textSize + 1f,
                textPaint,
            )
        }
        return out
    }
}
