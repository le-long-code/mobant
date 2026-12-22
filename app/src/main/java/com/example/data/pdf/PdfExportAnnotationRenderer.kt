package com.example.data.pdf

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import com.example.ui.pdfeditor.PdfAnnotation
import com.example.ui.pdfeditor.PdfMarkupTool
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState
import com.tom_roush.pdfbox.util.Matrix
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

internal object PdfExportAnnotationRenderer {

    fun drawAnnotationsOnBitmap(bitmap: Bitmap, annotations: List<PdfAnnotation>) {
        val canvas = Canvas(bitmap)
        val w = bitmap.width.toFloat()
        val h = bitmap.height.toFloat()
        val minDim = min(w, h)
        annotations.forEach { ann ->
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = ann.colorArgb
                strokeWidth = (ann.strokeWidthFraction * minDim).coerceAtLeast(2f)
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
                style = Paint.Style.STROKE
            }
            when (ann.tool) {
                PdfMarkupTool.PEN -> drawPolyline(canvas, ann, w, h, paint)
                PdfMarkupTool.HIGHLIGHTER -> {
                    paint.alpha = 95
                    paint.strokeWidth = (ann.strokeWidthFraction * minDim * 2.4f).coerceAtLeast(8f)
                    drawPolyline(canvas, ann, w, h, paint)
                }
                PdfMarkupTool.ARROW -> {
                    if (ann.points.size >= 2) {
                        val s = ann.points.first()
                        val e = ann.points.last()
                        val x1 = s.x * w
                        val y1 = s.y * h
                        val x2 = e.x * w
                        val y2 = e.y * h
                        canvas.drawLine(x1, y1, x2, y2, paint)
                        val angle = atan2((y2 - y1).toDouble(), (x2 - x1).toDouble())
                        val head = paint.strokeWidth * 4.5f
                        canvas.drawLine(
                            x2, y2,
                            (x2 - head * cos(angle - 0.5)).toFloat(),
                            (y2 - head * sin(angle - 0.5)).toFloat(),
                            paint,
                        )
                        canvas.drawLine(
                            x2, y2,
                            (x2 - head * cos(angle + 0.5)).toFloat(),
                            (y2 - head * sin(angle + 0.5)).toFloat(),
                            paint,
                        )
                    }
                }
                PdfMarkupTool.RECT -> {
                    if (ann.points.size >= 2) {
                        val s = ann.points.first()
                        val e = ann.points.last()
                        canvas.drawRect(
                            min(s.x, e.x) * w, min(s.y, e.y) * h,
                            max(s.x, e.x) * w, max(s.y, e.y) * h,
                            paint,
                        )
                    }
                }
                PdfMarkupTool.OVAL -> {
                    if (ann.points.size >= 2) {
                        val s = ann.points.first()
                        val e = ann.points.last()
                        canvas.drawOval(
                            RectF(
                                min(s.x, e.x) * w, min(s.y, e.y) * h,
                                max(s.x, e.x) * w, max(s.y, e.y) * h,
                            ),
                            paint,
                        )
                    }
                }
                PdfMarkupTool.TEXT -> {
                    val p = ann.points.firstOrNull() ?: return@forEach
                    if (ann.text.isBlank()) return@forEach
                    val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = ann.colorArgb
                        textSize = (ann.textSizeFraction * minDim).coerceAtLeast(16f)
                        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                    }
                    canvas.drawText(ann.text, p.x * w, p.y * h, textPaint)
                }
                PdfMarkupTool.PAN, PdfMarkupTool.REDACT -> Unit
            }
        }
    }

    private fun drawPolyline(canvas: Canvas, ann: PdfAnnotation, w: Float, h: Float, paint: Paint) {
        if (ann.points.size < 2) return
        val path = Path()
        ann.points.forEachIndexed { idx, pt ->
            if (idx == 0) path.moveTo(pt.x * w, pt.y * h) else path.lineTo(pt.x * w, pt.y * h)
        }
        canvas.drawPath(path, paint)
    }

    fun drawVectorAnnotationsOnPdfPage(
        cs: PDPageContentStream,
        mediaBox: PDRectangle,
        annotations: List<PdfAnnotation>,
    ) {
        val w = mediaBox.width
        val h = mediaBox.height
        val minDim = min(w, h)
        val x0 = mediaBox.lowerLeftX
        val y0 = mediaBox.lowerLeftY

        annotations.forEach { ann ->
            val r = Color.red(ann.colorArgb)
            val g = Color.green(ann.colorArgb)
            val b = Color.blue(ann.colorArgb)
            val strokeW = (ann.strokeWidthFraction * minDim).coerceAtLeast(1.2f)
            cs.saveGraphicsState()
            cs.setStrokingColor(r, g, b)
            cs.setNonStrokingColor(r, g, b)
            cs.setLineWidth(strokeW)
            cs.setLineCapStyle(1)
            cs.setLineJoinStyle(1)

            when (ann.tool) {
                PdfMarkupTool.HIGHLIGHTER -> {
                    val gs = PDExtendedGraphicsState().apply { strokingAlphaConstant = 0.35f }
                    cs.setGraphicsStateParameters(gs)
                    cs.setLineWidth(strokeW * 2.5f)
                    strokePolylinePdf(cs, ann, x0, y0, w, h)
                }
                PdfMarkupTool.PEN -> strokePolylinePdf(cs, ann, x0, y0, w, h)
                PdfMarkupTool.RECT -> if (ann.points.size >= 2) {
                    val s = ann.points.first()
                    val e = ann.points.last()
                    val left = x0 + min(s.x, e.x) * w
                    val bottom = y0 + (1f - max(s.y, e.y)) * h
                    val rw = abs(e.x - s.x) * w
                    val rh = abs(e.y - s.y) * h
                    cs.addRect(left, bottom, rw, rh)
                    cs.stroke()
                }
                PdfMarkupTool.OVAL -> if (ann.points.size >= 2) {
                    val s = ann.points.first()
                    val e = ann.points.last()
                    val cx = x0 + (s.x + e.x) * 0.5f * w
                    val cy = y0 + (1f - (s.y + e.y) * 0.5f) * h
                    val rx = abs(e.x - s.x) * 0.5f * w
                    val ry = abs(e.y - s.y) * 0.5f * h
                    drawEllipseBezier(cs, cx, cy, rx, ry)
                    cs.stroke()
                }
                PdfMarkupTool.ARROW -> if (ann.points.size >= 2) {
                    val s = ann.points.first()
                    val e = ann.points.last()
                    val x1 = x0 + s.x * w
                    val y1 = y0 + (1f - s.y) * h
                    val x2 = x0 + e.x * w
                    val y2 = y0 + (1f - e.y) * h
                    cs.moveTo(x1, y1)
                    cs.lineTo(x2, y2)
                    val angle = atan2((y2 - y1).toDouble(), (x2 - x1).toDouble())
                    val head = strokeW * 4.5f
                    cs.moveTo(x2, y2)
                    cs.lineTo((x2 - head * cos(angle - 0.5)).toFloat(), (y2 - head * sin(angle - 0.5)).toFloat())
                    cs.moveTo(x2, y2)
                    cs.lineTo((x2 - head * cos(angle + 0.5)).toFloat(), (y2 - head * sin(angle + 0.5)).toFloat())
                    cs.stroke()
                }
                PdfMarkupTool.TEXT -> {
                    val p = ann.points.firstOrNull()
                    if (p != null && ann.text.isNotBlank()) {
                        val fontSize = (ann.textSizeFraction * minDim).coerceAtLeast(10f)
                        cs.beginText()
                        cs.setFont(PDType1Font.HELVETICA_BOLD, fontSize)
                        cs.setTextMatrix(Matrix.getTranslateInstance(x0 + p.x * w, y0 + (1f - p.y) * h))
                        cs.showText(sanitizeWinAnsi(ann.text))
                        cs.endText()
                    }
                }
                PdfMarkupTool.PAN, PdfMarkupTool.REDACT -> Unit
            }
            cs.restoreGraphicsState()
        }
    }

    private fun strokePolylinePdf(
        cs: PDPageContentStream,
        ann: PdfAnnotation,
        x0: Float,
        y0: Float,
        w: Float,
        h: Float,
    ) {
        if (ann.points.size < 2) return
        ann.points.forEachIndexed { idx, pt ->
            val px = x0 + pt.x * w
            val py = y0 + (1f - pt.y) * h
            if (idx == 0) cs.moveTo(px, py) else cs.lineTo(px, py)
        }
        cs.stroke()
    }

    private fun drawEllipseBezier(cs: PDPageContentStream, cx: Float, cy: Float, rx: Float, ry: Float) {
        val k = 0.5522848f
        val ox = rx * k
        val oy = ry * k
        cs.moveTo(cx - rx, cy)
        cs.curveTo(cx - rx, cy + oy, cx - ox, cy + ry, cx, cy + ry)
        cs.curveTo(cx + ox, cy + ry, cx + rx, cy + oy, cx + rx, cy)
        cs.curveTo(cx + rx, cy - oy, cx + ox, cy - ry, cx, cy - ry)
        cs.curveTo(cx - ox, cy - ry, cx - rx, cy - oy, cx - rx, cy)
    }

    fun drawPageNumber(cs: PDPageContentStream, width: Float, pageNum: Int, total: Int) {
        val label = "$pageNum / $total"
        cs.saveGraphicsState()
        cs.setNonStrokingColor(90, 105, 120)
        cs.beginText()
        cs.setFont(PDType1Font.HELVETICA, 9f)
        cs.setTextMatrix(Matrix.getTranslateInstance((width - label.length * 4.5f).coerceAtLeast(16f), 14f))
        cs.showText(label)
        cs.endText()
        cs.restoreGraphicsState()
    }

    private fun sanitizeWinAnsi(raw: String): String =
        raw.map { ch -> if (ch.code in 32..126) ch else '?' }.joinToString("")
}
