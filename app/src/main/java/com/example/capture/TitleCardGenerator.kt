package com.example.capture

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint

enum class TitleCardStyle(val label: String) {
    STUDIO_DARK("Studio Dark"),
    BLUEPRINT_TEAL("Blueprint Teal"),
    WARM_LIGHT("Clean Light"),
}

object TitleCardGenerator {

    const val DEFAULT_WIDTH = 1280
    const val DEFAULT_HEIGHT = 720

    fun render(
        headline: String,
        body: String,
        badgeLabel: String = "GUIDE",
        style: TitleCardStyle = TitleCardStyle.STUDIO_DARK,
        width: Int = DEFAULT_WIDTH,
        height: Int = DEFAULT_HEIGHT,
    ): Bitmap {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val (bgStart, bgEnd, accent, textPrimary, textSecondary, cardSurface) = when (style) {
            TitleCardStyle.STUDIO_DARK -> CardPalette(
                bgStart = Color.rgb(15, 23, 36),
                bgEnd = Color.rgb(24, 38, 56),
                accent = Color.rgb(56, 189, 248),
                textPrimary = Color.rgb(241, 245, 249),
                textSecondary = Color.rgb(186, 202, 220),
                cardSurface = Color.argb(42, 255, 255, 255),
            )
            TitleCardStyle.BLUEPRINT_TEAL -> CardPalette(
                bgStart = Color.rgb(10, 46, 54),
                bgEnd = Color.rgb(16, 79, 85),
                accent = Color.rgb(94, 234, 212),
                textPrimary = Color.rgb(240, 253, 250),
                textSecondary = Color.rgb(181, 230, 226),
                cardSurface = Color.argb(48, 255, 255, 255),
            )
            TitleCardStyle.WARM_LIGHT -> CardPalette(
                bgStart = Color.rgb(248, 250, 252),
                bgEnd = Color.rgb(226, 232, 240),
                accent = Color.rgb(2, 132, 199),
                textPrimary = Color.rgb(15, 23, 42),
                textSecondary = Color.rgb(71, 85, 105),
                cardSurface = Color.argb(180, 255, 255, 255),
            )
        }

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f,
                0f,
                width.toFloat(),
                height.toFloat(),
                bgStart,
                bgEnd,
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)

        // Subtle architectural grid lines
        val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(if (style == TitleCardStyle.WARM_LIGHT) 22 else 18, 128, 160, 192)
            strokeWidth = 1.5f
        }
        val gridStep = 64f
        var x = gridStep
        while (x < width) {
            canvas.drawLine(x, 0f, x, height.toFloat(), gridPaint)
            x += gridStep
        }
        var y = gridStep
        while (y < height) {
            canvas.drawLine(0f, y, width.toFloat(), y, gridPaint)
            y += gridStep
        }

        // Inner framed panel
        val outerMargin = 64f
        val panelRect = RectF(outerMargin, outerMargin, width - outerMargin, height - outerMargin)
        val panelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = cardSurface }
        canvas.drawRoundRect(panelRect, 32f, 32f, panelPaint)

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accent
            this.style = Paint.Style.STROKE
            strokeWidth = 3f
            alpha = 140
        }
        canvas.drawRoundRect(panelRect, 32f, 32f, borderPaint)

        // Accent bar
        val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent }
        canvas.drawRoundRect(RectF(112f, 128f, 200f, 138f), 5f, 5f, barPaint)

        // Badge pill
        val cleanBadge = badgeLabel.trim().uppercase().ifEmpty { "STEP" }.take(18)
        val badgePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accent
            textSize = 26f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            letterSpacing = 0.14f
        }
        canvas.drawText(cleanBadge, 220f, 142f, badgePaint)

        // Headline
        val contentWidth = (width - 224f).toInt().coerceAtLeast(200)
        val cleanHeadline = headline.trim().ifEmpty { "Tutorial Overview" }
        val headlinePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = textPrimary
            textSize = 62f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val headlineLayout = StaticLayout.Builder.obtain(
            cleanHeadline,
            0,
            cleanHeadline.length,
            headlinePaint,
            contentWidth,
        )
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setMaxLines(3)
            .build()

        canvas.save()
        canvas.translate(112f, 188f)
        headlineLayout.draw(canvas)
        canvas.restore()

        // Optional body / checklist
        val cleanBody = body.trim()
        if (cleanBody.isNotEmpty()) {
            val bodyTop = (188f + headlineLayout.height + 34f).coerceAtMost(height - 180f)
            val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = textSecondary
                textSize = 32f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
            }
            val bodyLayout = StaticLayout.Builder.obtain(
                cleanBody,
                0,
                cleanBody.length,
                bodyPaint,
                contentWidth,
            )
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(8f, 1.15f)
                .setMaxLines(6)
                .build()

            canvas.save()
            canvas.translate(112f, bodyTop)
            bodyLayout.draw(canvas)
            canvas.restore()
        }

        return bitmap
    }

    private data class CardPalette(
        val bgStart: Int,
        val bgEnd: Int,
        val accent: Int,
        val textPrimary: Int,
        val textSecondary: Int,
        val cardSurface: Int,
    )
}
