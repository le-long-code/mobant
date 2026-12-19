package com.example.data.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import com.example.capture.NormalizedRect
import com.example.capture.OcrAndRedactionEngine
import com.example.capture.RedactionStyle
import com.example.data.export.PdfRepoCodec
import com.example.ui.pdfeditor.PdfAnnotation
import com.example.ui.pdfeditor.PdfDraftRecipe
import com.example.ui.pdfeditor.PdfExportFlattenMode
import com.example.ui.pdfeditor.PdfExportOptions
import com.example.ui.pdfeditor.PdfMarkupTool
import com.example.ui.pdfeditor.PdfPageEntry
import com.example.ui.pdfeditor.PdfPageOps
import com.example.ui.pdfeditor.PdfRedactionBox
import com.example.ui.pdfeditor.PdfSourceRef
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDDocumentInformation
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState
import com.tom_roush.pdfbox.util.Matrix
import java.io.File
import java.util.Calendar
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

data class PdfExportResult(
    val outputFile: File,
    val pageCount: Int,
    val rasterizedPageCount: Int,
    val vectorPageCount: Int,
    val redactionsApplied: Int,
    val strippedManifest: Boolean,
)

/**
 * Exports a [PdfDraftRecipe] safely via an atomic `.tmp` -> verify -> rename workflow.
 * Pages containing redactions (or when [PdfExportFlattenMode.FULL_FLATTEN] is selected)
 * are physically rasterized with opaque/mosaic pixel destruction and zero inherited text stream.
 */
class PdfExportEngine(
    private val context: Context,
    private val renderPool: PdfRenderPool,
) {

    suspend fun exportDraft(
        recipe: PdfDraftRecipe,
        pagesSubset: List<PdfPageEntry> = recipe.pages,
        outputFile: File,
        options: PdfExportOptions,
        onProgress: (Float, String) -> Unit = { _, _ -> },
    ): PdfExportResult = withContext(Dispatchers.IO) {
        PdfRepoCodec.ensurePdfBoxInit(context)
        require(pagesSubset.isNotEmpty()) { "Cannot export a PDF with zero pages." }

        val tempOut = File(outputFile.parentFile ?: context.cacheDir, "${outputFile.name}.tmp")
        outputFile.parentFile?.mkdirs()

        val sourceById = recipe.sources.associateBy { it.sourceId }
        val loadedDocs = LinkedHashMap<String, Pair<PDDocument, File?>>()
        var rasterizedCount = 0
        var vectorCount = 0
        var redactionsApplied = 0
        var strippedManifest = false

        val outDoc = PDDocument()
        try {
            pagesSubset.forEachIndexed { idx, entry ->
                coroutineContext.ensureActive()
                onProgress(
                    idx.toFloat() / pagesSubset.size.toFloat(),
                    "Exporting page ${idx + 1} of ${pagesSubset.size}…",
                )
                val source = sourceById[entry.sourceId]
                val shouldRasterize = entry.hasRedactions ||
                    entry.isBlankPage ||
                    !entry.insertedImagePath.isNullOrBlank() ||
                    options.flattenMode == PdfExportFlattenMode.FULL_FLATTEN

                if (shouldRasterize) {
                    val pageBmp = buildRasterizedPageBitmap(
                        source = source,
                        entry = entry,
                        dpi = options.redactDpi,
                    )
                    redactionsApplied += entry.redactions.size
                    try {
                        val box = if (source != null && !entry.isBlankPage && entry.insertedImagePath.isNullOrBlank()) {
                            val srcDoc = getOrLoadDoc(source, loadedDocs)
                            val origPage = srcDoc.getPage(entry.sourcePageIndex)
                            val totalRot = ((origPage.rotation + entry.rotationQuarterTurns * 90) % 360 + 360) % 360
                            val mb = origPage.mediaBox ?: PDRectangle.A4
                            if (totalRot == 90 || totalRot == 270) {
                                PDRectangle(mb.height, mb.width)
                            } else {
                                PDRectangle(mb.width, mb.height)
                            }
                        } else {
                            // Preserve image/blank aspect ratio around A4 long edge
                            val maxPt = 842f
                            val w = pageBmp.width.toFloat()
                            val h = pageBmp.height.toFloat()
                            val s = maxPt / max(w, h)
                            PDRectangle(w * s, h * s)
                        }

                        val newPage = PDPage(box)
                        outDoc.addPage(newPage)
                        val pdImage = if (entry.hasRedactions) {
                            LosslessFactory.createFromImage(outDoc, pageBmp)
                        } else {
                            JPEGFactory.createFromImage(outDoc, pageBmp, 0.90f)
                        }
                        PDPageContentStream(outDoc, newPage).use { cs ->
                            cs.drawImage(pdImage, 0f, 0f, box.width, box.height)
                            if (options.addPageNumbers) {
                                drawPageNumber(cs, box.width, idx + 1, pagesSubset.size)
                            }
                        }
                        rasterizedCount++
                    } finally {
                        if (!pageBmp.isRecycled) pageBmp.recycle()
                    }
                } else {
                    val safeSource = requireNotNull(source) { "Missing source PDF for page ${idx + 1}" }
                    val srcDoc = getOrLoadDoc(safeSource, loadedDocs)
                    if (safeSource.hasManifest) strippedManifest = true
                    val srcPage = srcDoc.getPage(entry.sourcePageIndex)
                    val imported = outDoc.importPage(srcPage)
                    val totalRot = ((srcPage.rotation + entry.rotationQuarterTurns * 90) % 360 + 360) % 360
                    imported.rotation = totalRot

                    if (entry.hasAnnotations || options.addPageNumbers) {
                        val mb = imported.mediaBox ?: PDRectangle.A4
                        PDPageContentStream(
                            outDoc,
                            imported,
                            PDPageContentStream.AppendMode.APPEND,
                            true,
                            true,
                        ).use { cs ->
                            if (entry.hasAnnotations) {
                                drawVectorAnnotationsOnPdfPage(
                                    cs = cs,
                                    mediaBox = mb,
                                    annotations = entry.annotations,
                                )
                            }
                            if (options.addPageNumbers) {
                                drawPageNumber(cs, mb.width, idx + 1, pagesSubset.size)
                            }
                        }
                    }
                    vectorCount++
                }
            }

            // Metadata hygiene: sanitize Info dictionary if redacted pages exist
            val info = PDDocumentInformation()
            if (options.stripMetadataOnRedact && redactionsApplied > 0) {
                info.title = outputFile.nameWithoutExtension
                info.producer = "MOBANT PDF Studio (Redacted Copy)"
                info.creationDate = Calendar.getInstance()
                info.modificationDate = Calendar.getInstance()
            } else {
                info.title = recipe.displayName.removeSuffix(".pdf")
                info.producer = "MOBANT PDF Studio"
                info.modificationDate = Calendar.getInstance()
            }
            outDoc.documentInformation = info

            onProgress(0.95f, "Writing & verifying PDF…")
            outDoc.save(tempOut)
        } catch (t: Throwable) {
            runCatching { tempOut.delete() }
            throw t
        } finally {
            runCatching { outDoc.close() }
            loadedDocs.values.forEach { (doc, tempCopy) ->
                runCatching { doc.close() }
                tempCopy?.let { runCatching { it.delete() } }
            }
        }

        // Verify readability & non-zero page count before atomic rename
        if (!tempOut.exists() || tempOut.length() == 0L) {
            throw IllegalStateException("Exported PDF temp file is empty.")
        }
        val verifiedCount = PDDocument.load(tempOut).use { it.numberOfPages }
        if (verifiedCount != pagesSubset.size) {
            runCatching { tempOut.delete() }
            throw IllegalStateException("PDF verification mismatch: expected ${pagesSubset.size} pages, got $verifiedCount.")
        }
        if (outputFile.exists()) outputFile.delete()
        if (!tempOut.renameTo(outputFile)) {
            tempOut.copyTo(outputFile, overwrite = true)
            tempOut.delete()
        }

        onProgress(1f, "Export complete")
        PdfExportResult(
            outputFile = outputFile,
            pageCount = verifiedCount,
            rasterizedPageCount = rasterizedCount,
            vectorPageCount = vectorCount,
            redactionsApplied = redactionsApplied,
            strippedManifest = strippedManifest,
        )
    }

    private suspend fun getOrLoadDoc(
        source: PdfSourceRef,
        cache: MutableMap<String, Pair<PDDocument, File?>>,
    ): PDDocument {
        cache[source.sourceId]?.let { return it.first }
        val (file, isTemp) = renderPool.copySourceToTempFileIfNeeded(source)
        val doc = try {
            PDDocument.load(file)
        } catch (t: Throwable) {
            if (isTemp) runCatching { file.delete() }
            throw t
        }
        cache[source.sourceId] = doc to (if (isTemp) file else null)
        return doc
    }

    private suspend fun buildRasterizedPageBitmap(
        source: PdfSourceRef?,
        entry: PdfPageEntry,
        dpi: Int,
    ): Bitmap {
        val baseUnrotated: Bitmap = when {
            entry.isBlankPage -> {
                Bitmap.createBitmap(1240, 1754, Bitmap.Config.ARGB_8888).apply {
                    Canvas(this).drawColor(Color.WHITE)
                }
            }
            !entry.insertedImagePath.isNullOrBlank() -> {
                val f = File(entry.insertedImagePath)
                BitmapFactory.decodeFile(f.absolutePath)
                    ?.copy(Bitmap.Config.ARGB_8888, true)
                    ?: error("Inserted image missing: ${f.name}")
            }
            source != null -> {
                renderPool.renderRawPdfPageForExport(source, entry.sourcePageIndex, dpi)
                    ?: error("Unable to render page ${entry.sourcePageIndex + 1} of ${source.displayName}")
            }
            else -> Bitmap.createBitmap(1240, 1754, Bitmap.Config.ARGB_8888).apply {
                Canvas(this).drawColor(Color.WHITE)
            }
        }

        // Apply redactions in canonical unrotated coordinate space FIRST
        val afterRedaction = if (entry.redactions.isNotEmpty()) {
            applyRedactionsToBitmap(baseUnrotated, entry.redactions)
        } else {
            baseUnrotated
        }

        // Draw annotations in canonical unrotated coordinate space
        val mutable = if (afterRedaction.isMutable) {
            afterRedaction
        } else {
            afterRedaction.copy(Bitmap.Config.ARGB_8888, true).also {
                if (afterRedaction !== baseUnrotated && !afterRedaction.isRecycled) afterRedaction.recycle()
            }
        }
        if (entry.annotations.isNotEmpty()) {
            drawAnnotationsOnBitmap(mutable, entry.annotations)
        }

        // Finally apply user's added rotation
        return PdfRenderPool.rotateBitmapIfNeeded(mutable, entry.rotationQuarterTurns)
    }

    private fun applyRedactionsToBitmap(
        source: Bitmap,
        redactions: List<PdfRedactionBox>,
    ): Bitmap {
        var current = source
        val grouped = redactions.groupBy { it.style }
        grouped.forEach { (style, boxes) ->
            val rects = boxes.map { b ->
                val n = b.rect.normalized()
                NormalizedRect(n.left, n.top, n.right, n.bottom)
            }
            val next = OcrAndRedactionEngine.applyRedactionBoxes(
                source = current,
                rects = rects,
                style = style,
            )
            if (next !== current && !current.isRecycled) current.recycle()
            current = next
        }
        return current
    }

    private fun drawAnnotationsOnBitmap(bitmap: Bitmap, annotations: List<PdfAnnotation>) {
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

    private fun drawVectorAnnotationsOnPdfPage(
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
                    val rw = kotlin.math.abs(e.x - s.x) * w
                    val rh = kotlin.math.abs(e.y - s.y) * h
                    cs.addRect(left, bottom, rw, rh)
                    cs.stroke()
                }
                PdfMarkupTool.OVAL -> if (ann.points.size >= 2) {
                    val s = ann.points.first()
                    val e = ann.points.last()
                    val cx = x0 + (s.x + e.x) * 0.5f * w
                    val cy = y0 + (1f - (s.y + e.y) * 0.5f) * h
                    val rx = kotlin.math.abs(e.x - s.x) * 0.5f * w
                    val ry = kotlin.math.abs(e.y - s.y) * 0.5f * h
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

    private fun drawPageNumber(cs: PDPageContentStream, width: Float, pageNum: Int, total: Int) {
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

    fun splitSelectedPages(
        recipe: PdfDraftRecipe,
        selectedUids: Set<String>,
    ): List<PdfPageEntry> = recipe.pages.filter { it.pageUid in selectedUids }
}
