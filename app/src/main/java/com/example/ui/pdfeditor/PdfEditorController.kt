package com.example.ui.pdfeditor

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import android.provider.OpenableColumns
import com.example.capture.OcrAndRedactionEngine
import com.example.capture.RedactionStyle
import com.example.core.miniapp.ArtifactKind
import com.example.core.miniapp.MiniAppId
import com.example.data.export.PdfRepoCodec
import com.example.data.local.PdfEditRecipeEntity
import com.example.data.local.WorkspaceArtifactEntity
import com.example.data.pdf.PatchVisualDebugFrames
import com.example.data.pdf.PdfExportEngine
import com.example.data.pdf.PdfFormatAuditEngine
import com.example.data.pdf.PdfInspectionEngine
import com.example.data.pdf.PdfRenderPool
import com.example.data.repository.MobantRepository
import com.example.data.storage.WorkspaceStorageEngine
import com.example.ui.viewmodel.UiMessage
import com.tom_roush.pdfbox.pdmodel.PDDocument
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class PdfEditorController(
    private val application: Application,
    private val repository: MobantRepository,
    private val scope: CoroutineScope,
    private val emitMessage: (UiMessage) -> Unit,
    private val onSendBitmapToImageEditor: (Bitmap, String, String) -> Unit = { _, _, _ -> },
) : com.example.core.miniapp.MiniAppController<PdfEditorUiState> {
    val renderPool = PdfRenderPool(application.applicationContext)
    private val exportEngine = PdfExportEngine(application.applicationContext, renderPool)

    private val _stateFlow = MutableStateFlow(PdfEditorUiState())
    val stateFlow: StateFlow<PdfEditorUiState> = _stateFlow.asStateFlow()
    override val uiState: StateFlow<PdfEditorUiState> get() = stateFlow

    private val _activeDebugFrames = MutableStateFlow<PatchVisualDebugFrames?>(null)
    val activeDebugFrames: StateFlow<PatchVisualDebugFrames?> = _activeDebugFrames.asStateFlow()

    private var saveDraftJob: Job? = null
    private var auditJob: Job? = null
    private var exportJob: Job? = null

    fun syncWorkspacePdfs(artifacts: List<WorkspaceArtifactEntity>, recipes: List<PdfEditRecipeEntity>) {
        val pdfs = artifacts.filter { isPdfFile(it.mimeType, it.name) }
        _stateFlow.update {
            it.copy(
                workspacePdfArtifacts = pdfs,
                savedRecipes = recipes,
            )
        }
    }

    fun setWorkspaceMode(mode: PdfWorkspaceMode) {
        _stateFlow.update { it.copy(workspaceMode = mode) }
        val draft = _stateFlow.value.draft ?: return
        if (mode == PdfWorkspaceMode.INSPECT && _stateFlow.value.inspectionReport == null && !_stateFlow.value.isInspecting) {
            runInspection()
        } else if (mode == PdfWorkspaceMode.FORMAT_LAB && _stateFlow.value.formatAudit == null && !_stateFlow.value.isAuditingFormat) {
            runFormatAudit(verifyChecksums = false)
        }
    }

    fun setEditToolTab(tab: PdfEditToolTab) = _stateFlow.update { it.copy(activeEditTab = tab) }
    fun setInspectSection(section: PdfInspectSection) = _stateFlow.update { it.copy(activeInspectSection = section) }
    fun setMarkupTool(tool: PdfMarkupTool) = _stateFlow.update { it.copy(activeMarkupTool = tool) }
    fun setMarkupColor(colorArgb: Int) = _stateFlow.update { it.copy(activeMarkupColorArgb = colorArgb) }
    fun setStrokeWidth(fraction: Float) = _stateFlow.update { it.copy(activeStrokeWidthFraction = fraction.coerceIn(0.002f, 0.03f)) }
    fun setZoomScale(scale: Float) = _stateFlow.update { it.copy(zoomScale = scale.coerceIn(0.75f, 3.5f)) }
    fun selectPage(index: Int) = _stateFlow.update { st ->
        val maxIdx = ((st.draft?.pages?.size ?: 1) - 1).coerceAtLeast(0)
        st.copy(selectedPageIndex = index.coerceIn(0, maxIdx))
    }
    fun selectXRayLayer(index: Int) = _stateFlow.update { it.copy(selectedXRayLayer = index.coerceIn(0, 2)) }
    fun setPatchVisualMode(mode: PatchVisualMode) = _stateFlow.update { it.copy(patchVisualMode = mode) }
    fun dismissManifestWarning() = _stateFlow.update { it.copy(manifestWarningDismissed = true) }
    fun updateExportOptions(transform: (PdfExportOptions) -> PdfExportOptions) =
        _stateFlow.update { it.copy(exportOptions = transform(it.exportOptions)) }
    fun clearError() = _stateFlow.update { it.copy(errorMessage = null) }
    fun requestCloseDocument() {
        if (_stateFlow.value.isDirty) {
            _stateFlow.update { it.copy(showDiscardDialog = true) }
        } else {
            closeDocument()
        }
    }
    fun dismissDiscardDialog() = _stateFlow.update { it.copy(showDiscardDialog = false) }

    fun closeDocument() {
        saveDraftJob?.cancel()
        auditJob?.cancel()
        _activeDebugFrames.value = null
        _stateFlow.update {
            it.copy(
                draft = null,
                undoStack = emptyList(),
                redoStack = emptyList(),
                selectedPageIndex = 0,
                multiSelectedPageUids = emptySet(),
                inspectionReport = null,
                formatAudit = null,
                diffResult = null,
                ocrCandidates = emptyList(),
                selectedPatchStepUid = null,
                manifestWarningDismissed = false,
                showDiscardDialog = false,
                isDirty = false,
                errorMessage = null,
            )
        }
    }

    fun openWorkspaceArtifact(
        artifact: WorkspaceArtifactEntity,
        fromMiniApp: String,
        initialMode: PdfWorkspaceMode = PdfWorkspaceMode.EDIT,
    ) {
        val file = repository.storageEngine.resolveFile(artifact.relativePath)
        openSourceInternal(
            origin = PdfSourceOrigin.WORKSPACE,
            location = file.absolutePath,
            displayName = artifact.name,
            sourceKey = "ws:${artifact.relativePath}",
            sizeBytes = file.length(),
            fromMiniApp = fromMiniApp,
            initialMode = initialMode,
        )
    }

    fun openSafUri(
        uri: Uri,
        fromMiniApp: String = "Tablet Storage (SAF)",
        initialMode: PdfWorkspaceMode = PdfWorkspaceMode.EDIT,
    ) {
        val name = resolveUriDisplayName(uri) ?: "document.pdf"
        val size = resolveUriSize(uri)
        runCatching {
            application.contentResolver.takePersistableUriPermission(
                uri,
                android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        }
        openSourceInternal(
            origin = PdfSourceOrigin.SAF,
            location = uri.toString(),
            displayName = name,
            sourceKey = "saf:${uri.toString().hashCode()}:$name",
            sizeBytes = size,
            fromMiniApp = fromMiniApp,
            initialMode = initialMode,
        )
    }

    fun resumeSavedRecipe(entity: PdfEditRecipeEntity) {
        val decoded = PdfRecipeCodec.decode(entity.recipeJson) ?: run {
            _stateFlow.update { it.copy(errorMessage = "Could not restore saved draft '${entity.displayName}'.") }
            return
        }
        _activeDebugFrames.value = null
        _stateFlow.update {
            it.copy(
                draft = decoded,
                undoStack = emptyList(),
                redoStack = emptyList(),
                selectedPageIndex = 0,
                inspectionReport = null,
                formatAudit = null,
                diffResult = null,
                workspaceMode = PdfWorkspaceMode.EDIT,
                exportOptions = it.exportOptions.copy(
                    outputName = suggestExportName(decoded.displayName),
                ),
                isDirty = true,
                cacheBustToken = System.currentTimeMillis(),
            )
        }
    }

    fun deleteSavedRecipe(sourceKey: String) {
        scope.launch {
            repository.deletePdfEditRecipe(sourceKey)
            emitMessage(UiMessage.Snackbar("Removed saved PDF draft"))
        }
    }

    private fun openSourceInternal(
        origin: PdfSourceOrigin,
        location: String,
        displayName: String,
        sourceKey: String,
        sizeBytes: Long,
        fromMiniApp: String,
        initialMode: PdfWorkspaceMode,
    ) {
        scope.launch {
            _stateFlow.update {
                it.copy(
                    isLoading = true,
                    statusText = "Opening $displayName…",
                    errorMessage = null,
                    inspectionReport = null,
                    formatAudit = null,
                    diffResult = null,
                    selectedPatchStepUid = null,
                    manifestWarningDismissed = false,
                )
            }
            _activeDebugFrames.value = null

            val tempSource = PdfSourceRef(
                sourceId = "src_${UUID.randomUUID().toString().take(8)}",
                origin = origin,
                location = location,
                displayName = displayName,
                pageCount = 0,
                sizeBytes = sizeBytes,
            )

            val result = withContext(Dispatchers.IO) {
                runCatching {
                    PdfRepoCodec.ensurePdfBoxInit(application.applicationContext)
                    val pageCount = renderPool.openPageCount(tempSource).getOrThrow()
                    val (file, isTemp) = renderPool.copySourceToTempFileIfNeeded(tempSource)
                    val hasManifest = try {
                        PdfRepoCodec.peekHeader(application.applicationContext, file) != null
                    } finally {
                        if (isTemp) runCatching { file.delete() }
                    }
                    val existingEntity = repository.getPdfEditRecipe(sourceKey)
                    Triple(pageCount, hasManifest, existingEntity)
                }
            }

            result.onSuccess { (pageCount, hasManifest, savedEntity) ->
                val resolvedSource = tempSource.copy(pageCount = pageCount, hasManifest = hasManifest)
                val restored = savedEntity?.let { PdfRecipeCodec.decode(it.recipeJson) }
                    ?.takeIf { it.pages.isNotEmpty() }
                val draft = restored ?: PdfDraftRecipe(
                    primarySourceKey = sourceKey,
                    displayName = displayName,
                    sources = listOf(resolvedSource),
                    pages = (0 until pageCount).map { idx ->
                        PdfPageEntry(sourceId = resolvedSource.sourceId, sourcePageIndex = idx)
                    },
                )
                repository.recordHandoff(
                    fromMiniApp = fromMiniApp,
                    toMiniApp = "PDF Studio",
                    actionLabel = if (initialMode == PdfWorkspaceMode.EDIT) "Edit PDF" else "Inspect PDF (${initialMode.label})",
                    artifactName = displayName,
                )
                _stateFlow.update {
                    it.copy(
                        draft = draft,
                        undoStack = emptyList(),
                        redoStack = emptyList(),
                        selectedPageIndex = 0,
                        multiSelectedPageUids = emptySet(),
                        workspaceMode = initialMode,
                        exportOptions = it.exportOptions.copy(outputName = suggestExportName(displayName)),
                        isLoading = false,
                        statusText = "",
                        isDirty = restored != null,
                        cacheBustToken = System.currentTimeMillis(),
                    )
                }
                if (restored != null) {
                    emitMessage(UiMessage.Snackbar("Resumed saved draft for $displayName"))
                }
                if (initialMode == PdfWorkspaceMode.INSPECT) {
                    runInspection()
                } else if (initialMode == PdfWorkspaceMode.FORMAT_LAB) {
                    runFormatAudit(verifyChecksums = false)
                }
            }.onFailure { err ->
                _stateFlow.update {
                    it.copy(
                        isLoading = false,
                        statusText = "",
                        errorMessage = err.message ?: "Unable to open PDF file.",
                    )
                }
            }
        }
    }

    fun mergePdfFromSaf(uri: Uri) {
        val current = _stateFlow.value.draft ?: run {
            openSafUri(uri, fromMiniApp = "Merge PDF")
            return
        }
        val name = resolveUriDisplayName(uri) ?: "merged.pdf"
        val size = resolveUriSize(uri)
        runCatching {
            application.contentResolver.takePersistableUriPermission(
                uri,
                android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        }
        scope.launch {
            _stateFlow.update { it.copy(isLoading = true, statusText = "Merging $name…") }
            val ref = PdfSourceRef(
                sourceId = "src_${UUID.randomUUID().toString().take(8)}",
                origin = PdfSourceOrigin.SAF,
                location = uri.toString(),
                displayName = name,
                pageCount = 0,
                sizeBytes = size,
            )
            renderPool.openPageCount(ref).onSuccess { count ->
                val resolved = ref.copy(pageCount = count)
                val addedPages = (0 until count).map { PdfPageEntry(sourceId = resolved.sourceId, sourcePageIndex = it) }
                mutateDraft(current) {
                    it.copy(
                        sources = it.sources + resolved,
                        pages = it.pages + addedPages,
                    )
                }
                _stateFlow.update { it.copy(isLoading = false, statusText = "") }
                emitMessage(UiMessage.Snackbar("Merged $count page(s) from $name"))
            }.onFailure { err ->
                _stateFlow.update {
                    it.copy(
                        isLoading = false,
                        statusText = "",
                        errorMessage = "Merge failed: ${err.message}",
                    )
                }
            }
        }
    }

    fun mergeWorkspacePdf(artifact: WorkspaceArtifactEntity) {
        val current = _stateFlow.value.draft ?: run {
            openWorkspaceArtifact(artifact, fromMiniApp = "Merge PDF")
            return
        }
        val file = repository.storageEngine.resolveFile(artifact.relativePath)
        scope.launch {
            _stateFlow.update { it.copy(isLoading = true, statusText = "Merging ${artifact.name}…") }
            val ref = PdfSourceRef(
                sourceId = "src_${UUID.randomUUID().toString().take(8)}",
                origin = PdfSourceOrigin.WORKSPACE,
                location = file.absolutePath,
                displayName = artifact.name,
                pageCount = 0,
                sizeBytes = file.length(),
            )
            renderPool.openPageCount(ref).onSuccess { count ->
                val resolved = ref.copy(pageCount = count)
                val added = (0 until count).map { PdfPageEntry(sourceId = resolved.sourceId, sourcePageIndex = it) }
                mutateDraft(current) { it.copy(sources = it.sources + resolved, pages = it.pages + added) }
                _stateFlow.update { it.copy(isLoading = false, statusText = "") }
                emitMessage(UiMessage.Snackbar("Merged $count page(s) from ${artifact.name}"))
            }.onFailure { err ->
                _stateFlow.update {
                    it.copy(
                        isLoading = false,
                        statusText = "",
                        errorMessage = "Merge failed: ${err.message}",
                    )
                }
            }
        }
    }

    // --- Page Organization & Undo/Redo ---

    fun movePage(fromIndex: Int, toIndex: Int) {
        val draft = _stateFlow.value.draft ?: return
        val nextPages = PdfPageOps.movePage(draft.pages, fromIndex, toIndex)
        if (nextPages === draft.pages) return
        mutateDraft(draft) { it.copy(pages = nextPages) }
        selectPage(toIndex)
    }

    fun rotateSelectedPage(deltaTurns: Int = 1) {
        val st = _stateFlow.value
        val draft = st.draft ?: return
        mutateDraft(draft) { it.copy(pages = PdfPageOps.rotatePage(it.pages, st.selectedPageIndex, deltaTurns)) }
    }

    fun duplicateSelectedPage() {
        val st = _stateFlow.value
        val draft = st.draft ?: return
        mutateDraft(draft) { it.copy(pages = PdfPageOps.duplicatePage(it.pages, st.selectedPageIndex)) }
        selectPage(st.selectedPageIndex + 1)
    }

    fun deleteSelectedPage() {
        val st = _stateFlow.value
        val draft = st.draft ?: return
        if (draft.pages.size <= 1) {
            emitMessage(UiMessage.Snackbar("Cannot delete the last remaining page."))
            return
        }
        mutateDraft(draft) { it.copy(pages = PdfPageOps.deletePage(it.pages, st.selectedPageIndex)) }
        selectPage(st.selectedPageIndex.coerceAtMost(draft.pages.size - 2))
        emitMessage(UiMessage.Snackbar("Page removed", actionLabel = "Undo", onAction = ::undo))
    }

    fun insertBlankPage() {
        val st = _stateFlow.value
        val draft = st.draft ?: return
        mutateDraft(draft) { it.copy(pages = PdfPageOps.insertBlankPage(it.pages, st.selectedPageIndex)) }
        selectPage(st.selectedPageIndex + 1)
    }

    fun toggleMultiSelectPage(pageUid: String) {
        _stateFlow.update { st ->
            val next = if (pageUid in st.multiSelectedPageUids) {
                st.multiSelectedPageUids - pageUid
            } else {
                st.multiSelectedPageUids + pageUid
            }
            st.copy(multiSelectedPageUids = next)
        }
    }

    fun addAnnotationToSelectedPage(annotation: PdfAnnotation) {
        val st = _stateFlow.value
        val draft = st.draft ?: return
        val idx = st.selectedPageIndex
        if (idx !in draft.pages.indices) return
        mutateDraft(draft) { d ->
            d.copy(
                pages = d.pages.mapIndexed { i, p ->
                    if (i == idx) p.copy(annotations = p.annotations + annotation) else p
                },
            )
        }
    }

    fun addRedactionToSelectedPage(box: PdfRedactionBox) {
        val st = _stateFlow.value
        val draft = st.draft ?: return
        val idx = st.selectedPageIndex
        if (idx !in draft.pages.indices) return
        mutateDraft(draft) { d ->
            d.copy(
                pages = d.pages.mapIndexed { i, p ->
                    if (i == idx) p.copy(redactions = p.redactions + box) else p
                },
            )
        }
    }

    fun removeRedaction(pageIndex: Int, redactionId: String) {
        val draft = _stateFlow.value.draft ?: return
        mutateDraft(draft) { d ->
            d.copy(
                pages = d.pages.mapIndexed { i, p ->
                    if (i == pageIndex) p.copy(redactions = p.redactions.filterNot { it.id == redactionId }) else p
                },
            )
        }
    }

    fun clearAnnotationsOnSelectedPage() {
        val st = _stateFlow.value
        val draft = st.draft ?: return
        val idx = st.selectedPageIndex
        mutateDraft(draft) { d ->
            d.copy(
                pages = d.pages.mapIndexed { i, p ->
                    if (i == idx) p.copy(annotations = emptyList()) else p
                },
            )
        }
    }

    fun undo() {
        _stateFlow.update { st ->
            val prev = st.undoStack.lastOrNull() ?: return@update st
            val curr = st.draft ?: return@update st
            scheduleDraftSave(prev)
            st.copy(
                draft = prev,
                undoStack = st.undoStack.dropLast(1),
                redoStack = st.redoStack + curr,
                selectedPageIndex = st.selectedPageIndex.coerceIn(0, (prev.pages.size - 1).coerceAtLeast(0)),
                isDirty = true,
            )
        }
    }

    fun redo() {
        _stateFlow.update { st ->
            val next = st.redoStack.lastOrNull() ?: return@update st
            val curr = st.draft ?: return@update st
            scheduleDraftSave(next)
            st.copy(
                draft = next,
                redoStack = st.redoStack.dropLast(1),
                undoStack = PdfPageOps.pushUndo(st.undoStack, curr),
                selectedPageIndex = st.selectedPageIndex.coerceIn(0, (next.pages.size - 1).coerceAtLeast(0)),
                isDirty = true,
            )
        }
    }

    private fun mutateDraft(current: PdfDraftRecipe, transform: (PdfDraftRecipe) -> PdfDraftRecipe) {
        val updated = transform(current).copy(updatedAtEpochMs = System.currentTimeMillis())
        _stateFlow.update { st ->
            st.copy(
                draft = updated,
                undoStack = PdfPageOps.pushUndo(st.undoStack, current),
                redoStack = emptyList(),
                isDirty = true,
                cacheBustToken = System.currentTimeMillis(),
            )
        }
        scheduleDraftSave(updated)
    }

    private fun scheduleDraftSave(draft: PdfDraftRecipe) {
        saveDraftJob?.cancel()
        saveDraftJob = scope.launch {
            delay(650L)
            val entity = PdfEditRecipeEntity(
                sourceKey = draft.primarySourceKey,
                displayName = draft.displayName,
                recipeJson = PdfRecipeCodec.encode(draft),
                exportPreset = _stateFlow.value.exportOptions.flattenMode.name,
                hasEmbeddedManifest = draft.sources.any { it.hasManifest },
                pageCount = draft.pages.size,
                updatedAtEpochMs = draft.updatedAtEpochMs,
            )
            repository.savePdfEditRecipe(entity)
        }
    }

    // --- OCR PII Scanner ---

    fun scanSelectedPageForPii() {
        val st = _stateFlow.value
        val draft = st.draft ?: return
        val page = draft.pages.getOrNull(st.selectedPageIndex) ?: return
        val src = draft.sources.firstOrNull { it.sourceId == page.sourceId }
        scope.launch {
            _stateFlow.update { it.copy(isScanningOcr = true, statusText = "Scanning page ${st.selectedPageIndex + 1} for PII…") }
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
                _stateFlow.update { it.copy(isScanningOcr = false, statusText = "", ocrCandidates = candidates) }
                if (candidates.isEmpty()) {
                    emitMessage(UiMessage.Snackbar("No emails, keys, cards, phones, or IPs detected on this page."))
                }
            }.onFailure { err ->
                _stateFlow.update { it.copy(isScanningOcr = false, statusText = "", errorMessage = "OCR scan failed: ${err.message}") }
            }
        }
    }

    fun toggleOcrCandidate(id: String) {
        _stateFlow.update { st ->
            st.copy(
                ocrCandidates = st.ocrCandidates.map { c ->
                    if (c.id == id) c.copy(selected = !c.selected) else c
                },
            )
        }
    }

    fun dismissOcrCandidates() = _stateFlow.update { it.copy(ocrCandidates = emptyList()) }

    fun applySelectedOcrRedactions(style: RedactionStyle = RedactionStyle.SOLID_BAR) {
        val st = _stateFlow.value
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
        _stateFlow.update { it.copy(ocrCandidates = emptyList()) }
        emitMessage(UiMessage.Snackbar("Added ${chosen.size} redaction box(es). Export Copy to burn permanently."))
    }

    // --- Export Copy & Split Selection ---

    fun exportCopy(
        externalSafDestination: Uri? = null,
        splitSelectedOnly: Boolean = false,
    ) {
        val st = _stateFlow.value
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
            _stateFlow.update { it.copy(exportProgress = 0.05f, statusText = "Preparing export…", errorMessage = null) }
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
                    _stateFlow.update { it.copy(exportProgress = prog, statusText = label) }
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
                _stateFlow.update { it.copy(exportProgress = null, statusText = "", isDirty = false) }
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
                _stateFlow.update {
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
        val st = _stateFlow.value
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

    // --- Deep Inspection & Format Lab ---

    fun runInspection() {
        val draft = _stateFlow.value.draft ?: return
        val primary = draft.sources.firstOrNull() ?: return
        scope.launch {
            _stateFlow.update { it.copy(isInspecting = true, statusText = "Inspecting PDF internals…", errorMessage = null) }
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val (file, isTemp) = renderPool.copySourceToTempFileIfNeeded(primary)
                    try {
                        PdfInspectionEngine.inspectPdf(application.applicationContext, file, primary.displayName)
                    } finally {
                        if (isTemp) runCatching { file.delete() }
                    }
                }
            }
            result.onSuccess { report ->
                _stateFlow.update { it.copy(isInspecting = false, statusText = "", inspectionReport = report) }
            }.onFailure { err ->
                _stateFlow.update { it.copy(isInspecting = false, statusText = "", errorMessage = "Inspect failed: ${err.message}") }
            }
        }
    }

    fun runFormatAudit(verifyChecksums: Boolean) {
        val draft = _stateFlow.value.draft ?: return
        val primary = draft.sources.firstOrNull() ?: return
        auditJob?.cancel()
        auditJob = scope.launch {
            _stateFlow.update { it.copy(isAuditingFormat = true, statusText = "Auditing PDF format…", errorMessage = null) }
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val (file, isTemp) = renderPool.copySourceToTempFileIfNeeded(primary)
                    try {
                        val report = _stateFlow.value.inspectionReport
                            ?: PdfInspectionEngine.inspectPdf(application.applicationContext, file, primary.displayName)
                        val audit = PdfFormatAuditEngine.auditPdfFormat(
                            context = application.applicationContext,
                            pdfFile = file,
                            report = report,
                            verifyChecksums = verifyChecksums,
                        ) { msg -> _stateFlow.update { it.copy(statusText = msg) } }
                        report to audit
                    } finally {
                        if (isTemp) runCatching { file.delete() }
                    }
                }
            }
            result.onSuccess { (report, audit) ->
                _stateFlow.update {
                    it.copy(
                        isAuditingFormat = false,
                        statusText = "",
                        inspectionReport = report,
                        formatAudit = audit,
                        selectedPatchStepUid = it.selectedPatchStepUid
                            ?: audit.stepAudits.firstOrNull { s -> !s.isKeyframe }?.stepUid
                            ?: audit.stepAudits.firstOrNull()?.stepUid,
                    )
                }
                _stateFlow.value.selectedPatchStepUid?.let { uid -> loadPatchDebugFrames(uid) }
            }.onFailure { err ->
                _stateFlow.update { it.copy(isAuditingFormat = false, statusText = "", errorMessage = "Audit failed: ${err.message}") }
            }
        }
    }

    fun selectPatchStep(stepUid: String) {
        _stateFlow.update { it.copy(selectedPatchStepUid = stepUid) }
        loadPatchDebugFrames(stepUid)
    }

    private fun loadPatchDebugFrames(stepUid: String) {
        val draft = _stateFlow.value.draft ?: return
        val primary = draft.sources.firstOrNull() ?: return
        scope.launch {
            val frames = withContext(Dispatchers.IO) {
                runCatching {
                    val (file, isTemp) = renderPool.copySourceToTempFileIfNeeded(primary)
                    try {
                        PdfFormatAuditEngine.decodePatchDebugFrames(application.applicationContext, file, stepUid)
                    } finally {
                        if (isTemp) runCatching { file.delete() }
                    }
                }.getOrNull()
            }
            _activeDebugFrames.value = frames
        }
    }

    fun diffWithWorkspacePdf(other: WorkspaceArtifactEntity) {
        val file = repository.storageEngine.resolveFile(other.relativePath)
        diffWithLocalFile(file, other.name)
    }

    fun diffWithSafPdf(uri: Uri) {
        val name = resolveUriDisplayName(uri) ?: "compare.pdf"
        scope.launch {
            val temp = withContext(Dispatchers.IO) {
                runCatching {
                    val t = File.createTempFile("mobant_pdf_diff_", ".pdf", application.cacheDir)
                    application.contentResolver.openInputStream(uri)?.use { inp ->
                        t.outputStream().use { out -> inp.copyTo(out) }
                    } ?: error("Cannot open compare PDF.")
                    t
                }.getOrNull()
            }
            if (temp != null) {
                try {
                    diffWithLocalFile(temp, name)
                } finally {
                    runCatching { temp.delete() }
                }
            }
        }
    }

    private fun diffWithLocalFile(otherFile: File, otherName: String) {
        val draft = _stateFlow.value.draft ?: return
        val primary = draft.sources.firstOrNull() ?: return
        scope.launch {
            _stateFlow.update { it.copy(isDiffing = true, statusText = "Comparing PDFs…") }
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val (leftFile, isTemp) = renderPool.copySourceToTempFileIfNeeded(primary)
                    try {
                        val leftRep = _stateFlow.value.inspectionReport
                            ?: PdfInspectionEngine.inspectPdf(application.applicationContext, leftFile, primary.displayName)
                        val rightRep = PdfInspectionEngine.inspectPdf(application.applicationContext, otherFile, otherName)
                        val leftMan = PDDocument.load(leftFile).use { PdfRepoCodec.readManifestFromDoc(it) }
                        val rightMan = PDDocument.load(otherFile).use { PdfRepoCodec.readManifestFromDoc(it) }
                        leftRep to PdfFormatAuditEngine.diffReports(leftRep, rightRep, leftMan, rightMan)
                    } finally {
                        if (isTemp) runCatching { leftFile.delete() }
                    }
                }
            }
            result.onSuccess { (leftRep, diff) ->
                _stateFlow.update {
                    it.copy(
                        isDiffing = false,
                        statusText = "",
                        inspectionReport = leftRep,
                        diffResult = diff,
                        activeInspectSection = PdfInspectSection.DIFF,
                    )
                }
            }.onFailure { err ->
                _stateFlow.update { it.copy(isDiffing = false, statusText = "", errorMessage = "Diff failed: ${err.message}") }
            }
        }
    }

    fun exportInspectionReport(asJson: Boolean) {
        val st = _stateFlow.value
        val report = st.inspectionReport ?: run {
            emitMessage(UiMessage.Snackbar("Run Inspect first before exporting a report."))
            return
        }
        scope.launch {
            val content = if (asJson) {
                PdfFormatAuditEngine.formatJsonReport(report, st.formatAudit)
            } else {
                PdfFormatAuditEngine.formatMarkdownReport(report, st.formatAudit)
            }
            val ext = if (asJson) "json" else "md"
            val base = report.fileName.removeSuffix(".pdf").replace(Regex("[^A-Za-z0-9._-]"), "_")
            val fileName = "${base}_inspect_report.$ext"
            val artifact = repository.createTextArtifact(
                folderName = WorkspaceStorageEngine.FOLDER_NOTES,
                fileName = fileName,
                content = content,
            )
            repository.recordHandoff(
                fromMiniApp = "PDF Studio",
                toMiniApp = "File Manager",
                actionLabel = "Export Inspect Report (${ext.uppercase()})",
                artifactName = artifact.name,
            )
            emitMessage(
                UiMessage.Snackbar(
                    text = "Saved report ${artifact.name}",
                    actionLabel = "View",
                    targetArtifactId = artifact.id,
                    targetFolder = artifact.folderName,
                ),
            )
        }
    }

    fun close() {
        scope.launch { renderPool.closeAll() }
    }

    private fun suggestExportName(orig: String): String {
        val stem = orig.removeSuffix(".pdf").removeSuffix(".PDF")
        return "${stem}_edited.pdf"
    }

    private fun uniqueFile(dir: File, name: String): File {
        dir.mkdirs()
        var candidate = File(dir, name)
        if (!candidate.exists()) return candidate
        val stem = name.removeSuffix(".pdf")
        var n = 2
        while (candidate.exists()) {
            candidate = File(dir, "${stem}_$n.pdf")
            n++
        }
        return candidate
    }

    private fun resolveUriDisplayName(uri: Uri): String? = runCatching {
        application.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()

    private fun resolveUriSize(uri: Uri): Long = runCatching {
        application.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getLong(0) else 0L
        } ?: 0L
    }.getOrDefault(0L)
}
