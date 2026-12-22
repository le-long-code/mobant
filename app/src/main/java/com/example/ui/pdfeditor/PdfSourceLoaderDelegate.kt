package com.example.ui.pdfeditor

import android.app.Application
import android.content.Intent
import android.net.Uri
import com.example.data.export.PdfRepoCodec
import com.example.data.local.PdfEditRecipeEntity
import com.example.data.local.WorkspaceArtifactEntity
import com.example.data.pdf.PdfRenderPool
import com.example.data.repository.MobantRepository
import com.example.data.storage.ContentUriUtils
import com.example.ui.viewmodel.UiMessage
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Delegate responsible for opening, resuming, deleting, and merging PDF sources
 * into [PdfEditorController].
 */
internal class PdfSourceLoaderDelegate(
    private val application: Application,
    private val repository: MobantRepository,
    private val renderPool: PdfRenderPool,
    private val scope: CoroutineScope,
    private val stateFlow: MutableStateFlow<PdfEditorUiState>,
    private val mutateDraft: (PdfDraftRecipe, (PdfDraftRecipe) -> PdfDraftRecipe) -> Unit,
    private val suggestExportName: (String) -> String,
    private val onClearDebugFrames: () -> Unit,
    private val onRunInspection: () -> Unit,
    private val onRunFormatAudit: (Boolean) -> Unit,
    private val emitMessage: (UiMessage) -> Unit,
) {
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
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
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
            stateFlow.update { it.copy(errorMessage = "Could not restore saved draft '${entity.displayName}'.") }
            return
        }
        onClearDebugFrames()
        stateFlow.update {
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
            stateFlow.update {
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
            onClearDebugFrames()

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
                stateFlow.update {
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
                    onRunInspection()
                } else if (initialMode == PdfWorkspaceMode.FORMAT_LAB) {
                    onRunFormatAudit(false)
                }
            }.onFailure { err ->
                stateFlow.update {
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
        val current = stateFlow.value.draft ?: run {
            openSafUri(uri, fromMiniApp = "Merge PDF")
            return
        }
        val name = resolveUriDisplayName(uri) ?: "merged.pdf"
        val size = resolveUriSize(uri)
        runCatching {
            application.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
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
        val current = stateFlow.value.draft ?: run {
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
            stateFlow.update { it.copy(isLoading = true, statusText = "Merging $displayName…") }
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
                stateFlow.update { it.copy(isLoading = false, statusText = "") }
                emitMessage(UiMessage.Snackbar("Merged $count page(s) from $displayName"))
            }.onFailure { err ->
                stateFlow.update {
                    it.copy(
                        isLoading = false,
                        statusText = "",
                        errorMessage = "Merge failed: ${err.message}",
                    )
                }
            }
        }
    }

    fun resolveUriDisplayName(uri: Uri): String? =
        ContentUriUtils.queryDisplayName(application, uri)

    fun resolveUriSize(uri: Uri): Long =
        ContentUriUtils.queryFileSize(application, uri)
}
