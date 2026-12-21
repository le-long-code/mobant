package com.example.ui.tutorials

import android.net.Uri
import com.example.data.export.PdfExtractionMode
import com.example.data.export.PdfImportConflictResolution
import com.example.data.export.PdfImportInspection
import com.example.data.export.PdfRepoEntry
import com.example.data.export.TutorialPdfImporter
import com.example.data.local.PinnedFolderEntity
import com.example.data.local.WorkspaceArtifactEntity
import com.example.data.repository.TutorialRepository
import com.example.ui.viewmodel.UiMessage
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

internal data class PdfImportMeta(
    val isInspecting: Boolean,
    val progressText: String,
    val inspection: PdfImportInspection?,
    val isCommitting: Boolean,
)

internal data class PdfRepoMeta(
    val entries: List<PdfRepoEntry>,
    val isScanning: Boolean,
    val scanError: String?,
    val folderFilterUri: String?,
    val isInspecting: Boolean,
    val progressText: String,
    val inspection: PdfImportInspection?,
    val isCommitting: Boolean,
)

/**
 * Focused delegate owning PDF repository scanning, PDF inspection/re-extraction,
 * and round-trip/hybrid import commits for [TutorialsController].
 */
internal class TutorialPdfRepoDelegate(
    private val scope: CoroutineScope,
    private val tutorialRepository: TutorialRepository,
    private val artifactsProvider: () -> List<WorkspaceArtifactEntity>,
    private val pinnedFoldersProvider: () -> List<PinnedFolderEntity>,
    private val onNavigateToTutorials: () -> Unit,
    private val onProjectAndStepSelected: (Long, Long?) -> Unit,
    private val emitMessage: (UiMessage) -> Unit,
) {
    private val _repoEntries = MutableStateFlow<List<PdfRepoEntry>>(emptyList())
    private val _isScanningRepo = MutableStateFlow(false)
    private val _repoScanError = MutableStateFlow<String?>(null)
    private val _repoFolderFilterUri = MutableStateFlow<String?>(null)
    private val _isInspectingPdf = MutableStateFlow(false)
    private val _pdfImportProgressText = MutableStateFlow("")
    private val _pdfImportInspection = MutableStateFlow<PdfImportInspection?>(null)
    private val _isCommittingPdfImport = MutableStateFlow(false)

    val stateFlow: Flow<PdfRepoMeta> = combine(
        _repoEntries,
        _isScanningRepo,
        _repoScanError,
        _repoFolderFilterUri,
        combine(
            _isInspectingPdf,
            _pdfImportProgressText,
            _pdfImportInspection,
            _isCommittingPdfImport,
        ) { inspecting, progressText, inspection, committing ->
            PdfImportMeta(inspecting, progressText, inspection, committing)
        },
    ) { entries, scanning, error, folderUri, importMeta ->
        PdfRepoMeta(
            entries = entries,
            isScanning = scanning,
            scanError = error,
            folderFilterUri = folderUri,
            isInspecting = importMeta.isInspecting,
            progressText = importMeta.progressText,
            inspection = importMeta.inspection,
            isCommitting = importMeta.isCommitting,
        )
    }

    fun scanPdfRepo(folderFilterUri: String? = _repoFolderFilterUri.value) {
        _repoFolderFilterUri.value = folderFilterUri
        if (_isScanningRepo.value) return
        scope.launch {
            _isScanningRepo.value = true
            _repoScanError.value = null
            val outcome = runCatching {
                if (folderFilterUri == null) {
                    tutorialRepository.scanWorkspacePdfRepo(artifactsProvider())
                } else {
                    val folder = pinnedFoldersProvider().firstOrNull { it.treeUri == folderFilterUri }
                    val label = folder?.displayName ?: "Linked Folder"
                    tutorialRepository.scanSafPdfRepo(folderFilterUri, label)
                }
            }
            _isScanningRepo.value = false
            outcome.onSuccess { entries ->
                _repoEntries.value = entries
            }.onFailure { err ->
                _repoEntries.value = emptyList()
                _repoScanError.value = err.message ?: "Failed to scan PDF repository folder."
            }
        }
    }

    fun inspectFromUri(
        uri: Uri,
        mode: PdfExtractionMode = PdfExtractionMode.SMART_HYBRID,
        navigateToTutorials: Boolean = false,
    ) {
        if (_isInspectingPdf.value) return
        if (navigateToTutorials) {
            onNavigateToTutorials()
        }
        scope.launch {
            _isInspectingPdf.value = true
            _pdfImportProgressText.value = "Copying PDF to secure workspace cache…"
            val outcome = runCatching {
                val (tempPdf, displayName) = tutorialRepository.pdfImporter.copyUriToTempPdf(uri)
                tutorialRepository.pdfImporter.inspectPdfFile(
                    pdfFile = tempPdf,
                    sourceDisplayName = displayName,
                    sourceRelativePath = null,
                    sourceUriString = uri.toString(),
                    extractionMode = mode,
                    existingTempWorkDir = tempPdf.parentFile,
                    findProjectByUid = tutorialRepository::getProjectByUid,
                    getStepsForProject = tutorialRepository::getStepsForProjectSync,
                    resolveWorkspaceFile = { rel ->
                        runCatching { tutorialRepository.storageEngine.resolveFile(rel) }.getOrNull()
                    },
                    onProgress = { msg -> _pdfImportProgressText.value = msg },
                )
            }
            _isInspectingPdf.value = false
            _pdfImportProgressText.value = ""
            outcome.onSuccess { inspection ->
                _pdfImportInspection.value = inspection
            }.onFailure { err ->
                emitMessage(
                    UiMessage.Snackbar("PDF inspect failed: ${err.message ?: "unreadable PDF"}"),
                )
            }
        }
    }

    fun inspectFromWorkspaceArtifact(
        artifact: WorkspaceArtifactEntity,
        mode: PdfExtractionMode = PdfExtractionMode.SMART_HYBRID,
        navigateToTutorials: Boolean = true,
    ) {
        if (_isInspectingPdf.value) return
        if (navigateToTutorials) {
            onNavigateToTutorials()
        }
        scope.launch {
            _isInspectingPdf.value = true
            _pdfImportProgressText.value = "Opening ${artifact.name}…"
            val outcome = runCatching {
                val file = tutorialRepository.storageEngine.resolveFile(artifact.relativePath)
                tutorialRepository.pdfImporter.inspectPdfFile(
                    pdfFile = file,
                    sourceDisplayName = artifact.name,
                    sourceRelativePath = artifact.relativePath,
                    sourceUriString = null,
                    extractionMode = mode,
                    findProjectByUid = tutorialRepository::getProjectByUid,
                    getStepsForProject = tutorialRepository::getStepsForProjectSync,
                    resolveWorkspaceFile = { rel ->
                        runCatching { tutorialRepository.storageEngine.resolveFile(rel) }.getOrNull()
                    },
                    onProgress = { msg -> _pdfImportProgressText.value = msg },
                )
            }
            _isInspectingPdf.value = false
            _pdfImportProgressText.value = ""
            outcome.onSuccess { inspection ->
                _pdfImportInspection.value = inspection
            }.onFailure { err ->
                emitMessage(
                    UiMessage.Snackbar("PDF inspect failed: ${err.message ?: "unreadable PDF"}"),
                )
            }
        }
    }

    fun inspectFromRepoEntry(entry: PdfRepoEntry) {
        when {
            entry.relativePath != null -> {
                val artifact = artifactsProvider().firstOrNull { it.relativePath == entry.relativePath }
                if (artifact != null) {
                    inspectFromWorkspaceArtifact(artifact, navigateToTutorials = false)
                } else {
                    val file = runCatching {
                        tutorialRepository.storageEngine.resolveFile(entry.relativePath)
                    }.getOrNull()
                    if (file != null && file.exists()) {
                        inspectFromUri(Uri.fromFile(file), navigateToTutorials = false)
                    } else {
                        emitMessage(UiMessage.Snackbar("PDF file not found on disk"))
                    }
                }
            }
            entry.uriString != null -> {
                inspectFromUri(Uri.parse(entry.uriString), navigateToTutorials = false)
            }
        }
    }

    fun reextractWithMode(newMode: PdfExtractionMode) {
        val current = _pdfImportInspection.value ?: return
        if (current.isMobantRepoPdf || _isInspectingPdf.value) return
        scope.launch {
            _isInspectingPdf.value = true
            _pdfImportProgressText.value = "Re-extracting with ${newMode.label}…"
            val outcome = runCatching {
                val pdfFile = File(current.sourcePdfFilePath)
                tutorialRepository.pdfImporter.inspectPdfFile(
                    pdfFile = pdfFile,
                    sourceDisplayName = current.sourceDisplayName,
                    sourceRelativePath = current.sourceRelativePath,
                    sourceUriString = current.sourceUriString,
                    extractionMode = newMode,
                    existingTempWorkDir = File(current.tempWorkDirPath),
                    findProjectByUid = tutorialRepository::getProjectByUid,
                    getStepsForProject = tutorialRepository::getStepsForProjectSync,
                    resolveWorkspaceFile = { rel ->
                        runCatching { tutorialRepository.storageEngine.resolveFile(rel) }.getOrNull()
                    },
                    onProgress = { msg -> _pdfImportProgressText.value = msg },
                )
            }
            _isInspectingPdf.value = false
            _pdfImportProgressText.value = ""
            outcome.onSuccess { updated ->
                _pdfImportInspection.value = updated
            }.onFailure { err ->
                emitMessage(UiMessage.Snackbar("Re-extraction failed: ${err.message ?: "error"}"))
            }
        }
    }

    fun commitImport(
        inspection: PdfImportInspection,
        selectedItemIds: Set<String>,
        targetTitle: String,
        targetAppName: String,
        resolution: PdfImportConflictResolution,
    ) {
        if (_isCommittingPdfImport.value) return
        scope.launch {
            _isCommittingPdfImport.value = true
            val outcome = runCatching {
                tutorialRepository.commitPdfImport(
                    inspection = inspection,
                    selectedItemIds = selectedItemIds,
                    targetTitle = targetTitle,
                    targetAppName = targetAppName,
                    resolution = resolution,
                )
            }
            _isCommittingPdfImport.value = false
            outcome.onSuccess { res ->
                TutorialPdfImporter.cleanupTempDir(inspection.tempWorkDirPath)
                _pdfImportInspection.value = null
                onProjectAndStepSelected(res.project.id, res.firstStepId)
                scanPdfRepo(_repoFolderFilterUri.value)
                val msg = when {
                    res.resolutionApplied == PdfImportConflictResolution.REPLACE && res.wasRoundTripRepo ->
                        "Synced \"${res.project.title}\" (${res.importedStepCount} lossless slides)"
                    res.resolutionApplied == PdfImportConflictResolution.MERGE ->
                        "Merged ${res.importedStepCount} slide(s) into \"${res.project.title}\""
                    res.wasRoundTripRepo ->
                        "Imported round-trip tutorial \"${res.project.title}\" (${res.importedStepCount} slides)"
                    else ->
                        "Extracted ${res.importedStepCount} slide(s) into \"${res.project.title}\""
                }
                emitMessage(UiMessage.Snackbar(msg))
            }.onFailure { err ->
                emitMessage(
                    UiMessage.Snackbar("Import failed: ${err.message ?: "unexpected error"}"),
                )
            }
        }
    }

    fun dismissInspection() {
        val current = _pdfImportInspection.value
        _pdfImportInspection.value = null
        if (current != null) {
            TutorialPdfImporter.cleanupTempDir(current.tempWorkDirPath)
        }
    }
}
