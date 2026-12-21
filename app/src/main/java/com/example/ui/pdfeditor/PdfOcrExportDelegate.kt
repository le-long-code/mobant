package com.example.ui.pdfeditor

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import com.example.capture.OcrAndRedactionEngine
import com.example.capture.RedactionStyle
import com.example.core.miniapp.ArtifactKind
import com.example.data.pdf.PdfExportEngine
import com.example.data.pdf.PdfRenderPool
import com.example.data.repository.MobantRepository
import com.example.data.storage.WorkspaceStorageEngine
import com.example.ui.viewmodel.UiMessage
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Focused delegate owning OCR PII scanning, PDF copy/split export, and
 * image-editor handoff rendering for [PdfEditorController].
 */
internal class PdfOcrExportDelegate(
    private val application: Application,
    private val repository: MobantRepository,
    private val renderPool: PdfRenderPool,
    private val exportEngine: PdfExportEngine,
    private val scope: CoroutineScope,
    private val stateFlow: MutableStateFlow<PdfEditorUiState>,
    private val mutateDraft: (PdfDraftRecipe, (PdfDraftRecipe) -> PdfDraftRecipe) -> Unit,
    private val suggestExportName: (String) -> String,
    private val emitMessage: (UiMessage) -> Unit,
    private val onSendBitmapToImageEditor: (Bitmap, String, String) -> Unit,
) {
    private var exportJob: Job? = null

    fun scanSelectedPageForPii() {
        val st = stateFlow.value
        val draft = st.draft ?: return
        val page = draft.pages.getOrNull(st.selectedPageIndex) ?: return
        val src = draft.sources.firstOrNull { it.sourceId == page.sourceId }
        scope.launch {
            stateFlow.update { it.copy(isScanningOcr = true, statusText = "Scanning page ${st.selectedPageIndex + 1} for PII…") }
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val bmp = renderPool.renderActivePage(src, page.copy(rotationQuarterTurns = 0), maxLongEdgePx = 1600)
                        ?: error("Could not render page for OCR scan.")
                    try {
                        val ocr = OcrAndRedactionEngine.recognizeBitmap(bmp)
                        OcrAndRedactionEngine.detectSensitiveRegions(ocr.lines)
                    } finally {
                        if (!bmp.isRecycled) bmp.recycle()
                    }
                }
            }
            result.onSuccess { matches ->
                val candidates = matches.map { m ->
                    OcrCandidateRedaction(
                        pageIndex = st.selectedPageIndex,
                        rect = PdfNormRect(m.rect.left, m.rect.top, m.rect.right, m.rect.bottom).normalized(),
                        kind = m.kind,
                        matchedText = m.text,
                        selected = true,
                    )
                }
                stateFlow.update { it.copy(isScanningOcr = false, statusText = "", ocrCandidates = candidates) }
                if (candidates.isEmpty()) {
                    emitMessage(UiMessage.Snackbar("No emails, keys, cards, phones, or IPs detected on this page."))
                }
            }.onFailure { err ->
                stateFlow.update { it.copy(isScanningOcr = false, statusText = "", errorMessage = "OCR scan failed: ${err.message}") }
            }
        }
    }

    fun toggleOcrCandidate(id: String) {
        stateFlow.update { st ->
            st.copy(
                ocrCandidates = st.ocrCandidates.map { c ->
                    if (c.id == id) c.copy(selected = !c.selected) else c
                },
            )
        }
    }

    fun dismissOcrCandidates() = stateFlow.update { it.copy(ocrCandidates = emptyList()) }

    fun applySelectedOcrRedactions(style: RedactionStyle = RedactionStyle.SOLID_BAR) {
        val st = stateFlow.value
        val draft = st.draft ?: return
        val chosen = st.ocrCandidates.filter { it.selected }
        if (chosen.isEmpty()) {
            dismissOcrCandidates()
            return
        }
        mutateDraft(draft) { d ->
            val grouped = chosen.groupBy { it.pageIndex }
            d.copy(
                pages = d.pages.mapIndexed { idx, p ->
                    val add = grouped[idx].orEmpty().map { c ->
                        PdfRedactionBox(
                            rect = c.rect,
                            style = style,
                            origin = PdfRedactionOrigin.OCR_AUTO,
                            sensitiveKind = c.kind,
                            previewLabel = c.matchedText.take(24),
                        )
                    }
                    if (add.isNotEmpty()) p.copy(redactions = p.redactions + add) else p
                },
            )
        }
        stateFlow.update { it.copy(ocrCandidates = emptyList()) }
        emitMessage(UiMessage.Snackbar("Added ${chosen.size} redaction box(es). Export Copy to burn permanently."))
    }

    fun exportCopy(
        externalSafDestination: Uri? = null,
        splitSelectedOnly: Boolean = false,
    ) {
        val st = stateFlow.value
        val draft = st.draft ?: return
        if (exportJob?.isActive == true) return
        val pagesToExport = if (splitSelectedOnly && st.multiSelectedPageUids.isNotEmpty()) {
            exportEngine.splitSelectedPages(draft, st.multiSelectedPageUids)
        } else {
            draft.pages
        }
        if (pagesToExport.isEmpty()) {
            emitMessage(UiMessage.Snackbar("No pages selected for export."))
            return
        }

        val rawName = st.exportOptions.outputName.ifBlank { suggestExportName(draft.displayName) }
        val safeFileName = repository.storageEngine.sanitizeFileName(
            if (rawName.endsWith(".pdf", true)) rawName else "$rawName.pdf",
        )

        exportJob = scope.launch {
            stateFlow.update { it.copy(exportProgress = 0.05f, statusText = "Preparing export…", errorMessage = null) }
            val result = runCatching {
                val targetFile = if (externalSafDestination != null) {
                    File.createTempFile("mobant_pdf_exp_", ".pdf", application.cacheDir)
                } else {
                    repository.storageEngine.createTargetFile(WorkspaceStorageEngine.FOLDER_TUTORIALS, safeFileName)
                }

                val exported = exportEngine.exportDraft(
                    recipe = draft,
                    pagesSubset = pagesToExport,
                    outputFile = targetFile,
                    options = st.exportOptions,
                ) { prog, label ->
                    stateFlow.update { it.copy(exportProgress = prog, statusText = label) }
                }

                if (externalSafDestination != null) {
                    withContext(Dispatchers.IO) {
                        application.contentResolver.openOutputStream(externalSafDestination)?.use { out ->
                            targetFile.inputStream().use { inp -> inp.copyTo(out) }
                        } ?: error("Cannot write to chosen SAF destination.")
                        runCatching { targetFile.delete() }
                    }
                    exported to null
                } else {
                    val artifact = repository.registerExistingWorkspaceFile(
                        file = exported.outputFile,
                        folderName = "tutorials",
                        kind = ArtifactKind.DOCUMENT,
                        mimeType = "application/pdf",
                        sourceMiniApp = "PDF_STUDIO",
                        metadataSummary = "${exported.pageCount} pages (${exported.vectorPageCount} vector, ${exported.rasterizedPageCount} raster, ${exported.redactionsApplied} redactions)",
                        tags = "pdf,edited",
                    )
                    repository.recordHandoff(
                        fromMiniApp = "PDF Studio",
                        toMiniApp = "File Manager",
                        actionLabel = if (splitSelectedOnly) "Split PDF (${exported.pageCount}p)" else "Export PDF Copy (${exported.pageCount}p)",
                        artifactName = exported.outputFile.name,
                    )
                    exported to artifact
                }
            }

            result.onSuccess { (exported, artifact) ->
                stateFlow.update { it.copy(exportProgress = null, statusText = "", isDirty = false) }
                if (artifact != null) {
                    emitMessage(
                        UiMessage.Snackbar(
                            text = "Saved ${artifact.name} (${exported.redactionsApplied} redactions burned)",
                            actionLabel = "View",
                            targetArtifactId = artifact.id,
                            targetFolder = artifact.folderName,
                        ),
                    )
                } else {
                    emitMessage(UiMessage.Snackbar("Saved PDF copy to tablet storage (${exported.pageCount} pages)"))
                }
            }.onFailure { err ->
                stateFlow.update {
                    it.copy(
                        exportProgress = null,
                        statusText = "",
                        errorMessage = "Export failed: ${err.message}",
                    )
                }
            }
        }
    }

    fun sendSelectedPageToImageEditor() {
        val st = stateFlow.value
        val draft = st.draft ?: return
        val page = draft.pages.getOrNull(st.selectedPageIndex) ?: return
        val src = draft.sources.firstOrNull { it.sourceId == page.sourceId }
        scope.launch {
            val bmp = renderPool.renderActivePage(src, page, maxLongEdgePx = 2000)
            if (bmp != null) {
                onSendBitmapToImageEditor(bmp, "${draft.displayName}_p${st.selectedPageIndex + 1}.png", "PDF Studio")
            } else {
                emitMessage(UiMessage.Snackbar("Could not render page image for Image Editor."))
            }
        }
    }
}
