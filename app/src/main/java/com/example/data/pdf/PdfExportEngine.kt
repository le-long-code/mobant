package com.example.data.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import com.example.capture.NormalizedRect
import com.example.capture.OcrAndRedactionEngine
import com.example.data.export.PdfRepoCodec
import com.example.ui.pdfeditor.PdfDraftRecipe
import com.example.ui.pdfeditor.PdfExportFlattenMode
import com.example.ui.pdfeditor.PdfExportOptions
import com.example.ui.pdfeditor.PdfPageEntry
import com.example.ui.pdfeditor.PdfRedactionBox
import com.example.ui.pdfeditor.PdfSourceRef
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDDocumentInformation
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import java.io.File
import java.util.Calendar
import kotlin.math.max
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
                                PdfExportAnnotationRenderer.drawPageNumber(cs, box.width, idx + 1, pagesSubset.size)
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
                                PdfExportAnnotationRenderer.drawVectorAnnotationsOnPdfPage(
                                    cs = cs,
                                    mediaBox = mb,
                                    annotations = entry.annotations,
                                )
                            }
                            if (options.addPageNumbers) {
                                PdfExportAnnotationRenderer.drawPageNumber(cs, mb.width, idx + 1, pagesSubset.size)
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
            PdfExportAnnotationRenderer.drawAnnotationsOnBitmap(mutable, entry.annotations)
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

    fun splitSelectedPages(
        recipe: PdfDraftRecipe,
        selectedUids: Set<String>,
    ): List<PdfPageEntry> = recipe.pages.filter { it.pageUid in selectedUids }
}
