package com.example.ui.pdfeditor

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import android.provider.OpenableColumns
import com.example.capture.RedactionStyle
import com.example.data.export.PdfRepoCodec
import com.example.data.local.PdfEditRecipeEntity
import com.example.data.local.WorkspaceArtifactEntity
import com.example.data.pdf.PatchVisualDebugFrames
import com.example.data.pdf.PdfExportEngine
import com.example.data.pdf.PdfRenderPool
import com.example.data.repository.MobantRepository
import com.example.ui.viewmodel.UiMessage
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

/**
 * State holder & controller for PDF Studio. Owns source loading/merging, page organization,
 * markup annotations, undo/redo, and autosaved draft recipes. Inspection/Format-Lab auditing
 * and OCR/export workflows live in [PdfInspectAuditDelegate] and [PdfOcrExportDelegate].
 */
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

    private val inspectAuditDelegate = PdfInspectAuditDelegate(
        application = application,
        repository = repository,
        renderPool = renderPool,
        scope = scope,
        stateFlow = _stateFlow,
        resolveUriDisplayName = ::resolveUriDisplayName,
        emitMessage = emitMessage,
    )

    private val ocrExportDelegate = PdfOcrExportDelegate(
        application = application,
        repository = repository,
        renderPool = renderPool,
        exportEngine = exportEngine,
        scope = scope,
        stateFlow = _stateFlow,
        mutateDraft = ::mutateDraft,
        suggestExportName = ::suggestExportName,
        emitMessage = emitMessage,
        onSendBitmapToImageEditor = onSendBitmapToImageEditor,
    )

    val activeDebugFrames: StateFlow<PatchVisualDebugFrames?> get() = inspectAuditDelegate.activeDebugFrames

    private var saveDraftJob: Job? = null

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
        if (_stateFlow.value.draft == null) return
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
        inspectAuditDelegate.cancelAudit()
        inspectAuditDelegate.clearDebugFrames()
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
        inspectAuditDelegate.clearDebugFrames()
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
            inspectAuditDelegate.clearDebugFrames()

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
        mergeSourceRef(
            current = current,
            origin = PdfSourceOrigin.SAF,
            location = uri.toString(),
            displayName = name,
            sizeBytes = size,
        )
    }

    fun mergeWorkspacePdf(artifact: WorkspaceArtifactEntity) {
        val current = _stateFlow.value.draft ?: run {
            openWorkspaceArtifact(artifact, fromMiniApp = "Merge PDF")
            return
        }
        val file = repository.storageEngine.resolveFile(artifact.relativePath)
        mergeSourceRef(
            current = current,
            origin = PdfSourceOrigin.WORKSPACE,
            location = file.absolutePath,
            displayName = artifact.name,
            sizeBytes = file.length(),
        )
    }

    private fun mergeSourceRef(
        current: PdfDraftRecipe,
        origin: PdfSourceOrigin,
        location: String,
        displayName: String,
        sizeBytes: Long,
    ) {
        scope.launch {
            _stateFlow.update { it.copy(isLoading = true, statusText = "Merging $displayName…") }
            val ref = PdfSourceRef(
                sourceId = "src_${UUID.randomUUID().toString().take(8)}",
                origin = origin,
                location = location,
                displayName = displayName,
                pageCount = 0,
                sizeBytes = sizeBytes,
            )
            renderPool.openPageCount(ref).onSuccess { count ->
                val resolved = ref.copy(pageCount = count)
                val addedPages = (0 until count).map { PdfPageEntry(sourceId = resolved.sourceId, sourcePageIndex = it) }
                mutateDraft(current) { it.copy(sources = it.sources + resolved, pages = it.pages + addedPages) }
                _stateFlow.update { it.copy(isLoading = false, statusText = "") }
                emitMessage(UiMessage.Snackbar("Merged $count page(s) from $displayName"))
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

    // OCR PII scanner & export delegations
    fun scanSelectedPageForPii() = ocrExportDelegate.scanSelectedPageForPii()
    fun toggleOcrCandidate(id: String) = ocrExportDelegate.toggleOcrCandidate(id)
    fun dismissOcrCandidates() = ocrExportDelegate.dismissOcrCandidates()
    fun applySelectedOcrRedactions(style: RedactionStyle = RedactionStyle.SOLID_BAR) =
        ocrExportDelegate.applySelectedOcrRedactions(style)
    fun exportCopy(externalSafDestination: Uri? = null, splitSelectedOnly: Boolean = false) =
        ocrExportDelegate.exportCopy(externalSafDestination, splitSelectedOnly)
    fun sendSelectedPageToImageEditor() = ocrExportDelegate.sendSelectedPageToImageEditor()

    // Deep inspection, format lab & diff delegations
    fun runInspection() = inspectAuditDelegate.runInspection()
    fun runFormatAudit(verifyChecksums: Boolean) = inspectAuditDelegate.runFormatAudit(verifyChecksums)
    fun selectPatchStep(stepUid: String) = inspectAuditDelegate.selectPatchStep(stepUid)
    fun diffWithWorkspacePdf(other: WorkspaceArtifactEntity) = inspectAuditDelegate.diffWithWorkspacePdf(other)
    fun diffWithSafPdf(uri: Uri) = inspectAuditDelegate.diffWithSafPdf(uri)
    fun exportInspectionReport(asJson: Boolean) = inspectAuditDelegate.exportInspectionReport(asJson)

    fun close() {
        scope.launch { renderPool.closeAll() }
    }

    private fun suggestExportName(orig: String): String {
        val stem = orig.removeSuffix(".pdf").removeSuffix(".PDF")
        return "${stem}_edited.pdf"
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
