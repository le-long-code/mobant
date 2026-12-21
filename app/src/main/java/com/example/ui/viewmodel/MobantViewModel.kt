package com.example.ui.viewmodel

import android.app.Activity
import android.app.Application
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.R
import com.example.capture.CaptureConsentMode
import com.example.capture.OcrAndRedactionEngine
import com.example.capture.RedactionStyle
import com.example.capture.SmartCaptureConfig
import com.example.capture.TutorialCaptureController
import com.example.capture.TutorialCaptureService
import com.example.capture.TutorialCaptureTileService
import com.example.capture.TutorialSlideTriage
import com.example.capture.TutorialTriageReport
import com.example.core.miniapp.ArtifactKind
import com.example.core.miniapp.HandoffAction
import com.example.core.miniapp.HandoffRouter
import com.example.core.miniapp.MiniAppId
import com.example.core.profile.ProfileFeatureGroup
import com.example.core.profile.ProfileFeatureKey
import com.example.core.profile.UserProfileLevel
import com.example.core.profile.UserProfileState
import com.example.data.export.PdfExtractionMode
import com.example.data.export.PdfImportConflictResolution
import com.example.data.export.PdfImportInspection
import com.example.data.export.PdfRepoEntry
import com.example.data.export.TutorialExportResult
import com.example.data.export.TutorialPdfExportOptions
import com.example.data.export.TutorialPdfImporter
import com.example.data.local.HandoffEventEntity
import com.example.data.local.PinnedFolderEntity
import com.example.data.local.TutorialProjectEntity
import com.example.data.local.TutorialStepEntity
import com.example.data.local.WorkspaceArtifactEntity
import com.example.data.repository.MobantRepository
import com.example.data.repository.TutorialRepository
import com.example.data.storage.ArchivePasswordRequiredException
import com.example.data.storage.SafEntry
import com.example.data.storage.WorkspaceStorageEngine
import com.example.ui.editor.BatchEditConfig
import com.example.ui.editor.BatchEditProgress
import com.example.ui.editor.ImageBatchProcessor
import com.example.ui.editor.ImageEditorController
import com.example.ui.editor.ImageEditorSource
import com.example.ui.pdfeditor.PdfEditorController
import com.example.ui.pdfeditor.PdfWorkspaceMode
import com.example.ui.remote.RemoteServersController
import com.example.ui.remote.RemoteServersUiState
import com.example.ui.remote.SendToServerRequest
import com.example.ui.texteditor.TextEditorController
import com.example.ui.tutorials.NormalizedFocusRect
import com.example.ui.updater.GitHubReleaseItem
import com.example.ui.updater.UpdaterController
import com.example.ui.updater.UpdaterUiState
import java.io.File
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class FileSourceMode {
    WORKSPACE,
    SAF_TREE,
}

enum class ArtifactFilter(val label: String) {
    ALL("All"),
    PHOTOS("Photos"),
    VIDEOS("Videos"),
    QR("QR Scans"),
    DOCS("Docs"),
}

data class QrDetectionState(
    val rawValue: String,
    val payloadType: String,
    val detectedAtMs: Long,
)

data class MobantUiState(
    val currentMiniApp: MiniAppId = MiniAppId.HUB,
    val workspaceFolders: List<String> = WorkspaceStorageEngine.DEFAULT_FOLDERS,
    val activeTargetFolder: String = WorkspaceStorageEngine.FOLDER_CAPTURES,
    val selectedWorkspaceFolderFilter: String? = null,
    val artifactFilter: ArtifactFilter = ArtifactFilter.ALL,
    val searchQuery: String = "",
    val artifacts: List<WorkspaceArtifactEntity> = emptyList(),
    val filteredArtifacts: List<WorkspaceArtifactEntity> = emptyList(),
    val selectedArtifact: WorkspaceArtifactEntity? = null,
    val selectedArtifactText: String = "",
    val isEditingText: Boolean = false,
    val fileSourceMode: FileSourceMode = FileSourceMode.WORKSPACE,
    val pinnedFolders: List<PinnedFolderEntity> = emptyList(),
    val selectedSafTree: PinnedFolderEntity? = null,
    val safBreadcrumb: List<SafEntry> = emptyList(),
    val safEntries: List<SafEntry> = emptyList(),
    val selectedSafEntry: SafEntry? = null,
    val selectedSafText: String = "",
    val isSafLoading: Boolean = false,
    val recentHandoffs: List<HandoffEventEntity> = emptyList(),
    val lastCapturedArtifact: WorkspaceArtifactEntity? = null,
    val latestQrDetection: QrDetectionState? = null,
    val darkThemeOverride: Boolean? = null,
    val tutorials: TutorialUiState = TutorialUiState(),
    val updater: UpdaterUiState = UpdaterUiState(),
    val isUnzipping: Boolean = false,
    val unzipStatusLabel: String = "",
    val imageCacheBustToken: Long = 0L,
    val editedRecipeKeys: Set<String> = emptySet(),
    val archivePasswordRequest: ArchivePasswordRequest? = null,
    val isBatchProcessing: Boolean = false,
    val batchProgress: BatchEditProgress? = null,
    val profile: UserProfileState = UserProfileState(),
    val remoteServers: RemoteServersUiState = RemoteServersUiState(),
)

sealed interface ArchivePasswordTarget {
    data class WorkspaceToWorkspace(val artifact: WorkspaceArtifactEntity) : ArchivePasswordTarget
    data class WorkspaceToSaf(val artifact: WorkspaceArtifactEntity, val destinationTreeUri: Uri) : ArchivePasswordTarget
    data class UriToSaf(val zipUri: Uri, val archiveName: String, val destinationTreeUri: Uri) : ArchivePasswordTarget
    data class UriToWorkspace(val zipUri: Uri, val archiveName: String, val targetFolderName: String) : ArchivePasswordTarget
}

data class ArchivePasswordRequest(
    val archiveName: String,
    val target: ArchivePasswordTarget,
    val errorMessage: String? = null,
)

sealed interface UiMessage {
    data class Snackbar(
        val text: String,
        val actionLabel: String? = null,
        val targetArtifactId: Long? = null,
        val targetFolder: String? = null,
        val targetMiniApp: MiniAppId? = null,
        val onAction: (() -> Unit)? = null,
    ) : UiMessage
}

class MobantViewModel(application: Application) : AndroidViewModel(application) {

    val repository = MobantRepository(application.applicationContext)
    val tutorialRepository = TutorialRepository(application.applicationContext)

    private val _currentMiniApp = MutableStateFlow(MiniAppId.HUB)
    private val _workspaceFolders = MutableStateFlow(WorkspaceStorageEngine.DEFAULT_FOLDERS)
    private val _selectedFolderFilter = MutableStateFlow<String?>(null)
    private val _artifactFilter = MutableStateFlow(ArtifactFilter.ALL)
    private val _searchQuery = MutableStateFlow("")
    private val _selectedArtifactId = MutableStateFlow<Long?>(null)
    private val _selectedArtifactText = MutableStateFlow("")
    private val _isEditingText = MutableStateFlow(false)

    private val _fileSourceMode = MutableStateFlow(FileSourceMode.WORKSPACE)
    private val _selectedSafTree = MutableStateFlow<PinnedFolderEntity?>(null)
    private val _safBreadcrumb = MutableStateFlow<List<SafEntry>>(emptyList())
    private val _safEntries = MutableStateFlow<List<SafEntry>>(emptyList())
    private val _selectedSafEntry = MutableStateFlow<SafEntry?>(null)
    private val _selectedSafText = MutableStateFlow("")
    private val _isSafLoading = MutableStateFlow(false)
    private val _isUnzipping = MutableStateFlow(false)
    private val _unzipStatusLabel = MutableStateFlow("")
    private val _archivePasswordRequest = MutableStateFlow<ArchivePasswordRequest?>(null)
    private val _isBatchProcessing = MutableStateFlow(false)
    private val _batchProgress = MutableStateFlow<BatchEditProgress?>(null)
    private val _focusedSettingsGroup = MutableStateFlow<ProfileFeatureGroup?>(null)

    private val _lastCapturedArtifact = MutableStateFlow<WorkspaceArtifactEntity?>(null)
    private val _latestQrDetection = MutableStateFlow<QrDetectionState?>(null)

    private val _selectedTutorialId = MutableStateFlow<Long?>(null)
    private val _selectedTutorialStepId = MutableStateFlow<Long?>(null)
    private val _isImportingTutorialMedia = MutableStateFlow(false)
    private val _isSlideshowOpen = MutableStateFlow(false)
    private val _isExportingTutorial = MutableStateFlow(false)
    private val _pdfExportOptions = MutableStateFlow(TutorialPdfExportOptions())
    private val _tutorialExportResult = MutableStateFlow<TutorialExportResult?>(null)
    private val _isBenchmarkingPatch = MutableStateFlow(false)
    private val _benchmarkProgressText = MutableStateFlow("")
    private val _patchBenchmarkReport = MutableStateFlow<com.example.data.export.TutorialPatchBenchmarkReport?>(null)
    private val _isBenchmarkDialogOpen = MutableStateFlow(false)
    private val _tutorialSearchQuery = MutableStateFlow("")
    private val _isRunningTriage = MutableStateFlow(false)
    private val _triageProgressText = MutableStateFlow("")
    private val _triageReport = MutableStateFlow<TutorialTriageReport?>(null)
    private val _isIndexingOcr = MutableStateFlow(false)
    private val _ocrProgressText = MutableStateFlow("")
    private val _lastExcludedStepIdsForUndo = MutableStateFlow<List<Long>>(emptyList())
    private val _isRedactingStep = MutableStateFlow(false)
    private val _repoEntries = MutableStateFlow<List<PdfRepoEntry>>(emptyList())
    private val _isScanningRepo = MutableStateFlow(false)
    private val _repoScanError = MutableStateFlow<String?>(null)
    private val _repoFolderFilterUri = MutableStateFlow<String?>(null)
    private val _isInspectingPdf = MutableStateFlow(false)
    private val _pdfImportProgressText = MutableStateFlow("")
    private val _pdfImportInspection = MutableStateFlow<PdfImportInspection?>(null)
    private val _isCommittingPdfImport = MutableStateFlow(false)

    private val baseTutorialUiStateFlow = combine(
        tutorialRepository.projects,
        tutorialRepository.steps,
        _selectedTutorialId,
        _selectedTutorialStepId,
        _isImportingTutorialMedia,
    ) { projects, allSteps, selectedProjId, selectedStepId, isImporting ->
        val selectedProject = projects.firstOrNull { it.id == selectedProjId } ?: projects.firstOrNull()
        val projectSteps = if (selectedProject != null) {
            allSteps.filter { it.tutorialId == selectedProject.id }.sortedBy { it.orderIndex }
        } else {
            emptyList()
        }
        val selectedStep = projectSteps.firstOrNull { it.id == selectedStepId } ?: projectSteps.firstOrNull()
        TutorialUiState(
            projects = projects,
            allSteps = allSteps,
            selectedProject = selectedProject,
            selectedProjectSteps = projectSteps,
            selectedStep = selectedStep,
            isImporting = isImporting,
        )
    }

    private val benchmarkMetaFlow = combine(
        _isBenchmarkingPatch,
        _benchmarkProgressText,
        _patchBenchmarkReport,
        _isBenchmarkDialogOpen,
    ) { isBenchmarking, progressText, report, isOpen ->
        BenchmarkMetaSnapshot(
            isBenchmarking = isBenchmarking,
            progressText = progressText,
            report = report,
            isDialogOpen = isOpen,
        )
    }

    private val exportMetaFlow = combine(
        _isSlideshowOpen,
        _isExportingTutorial,
        _pdfExportOptions,
        _tutorialExportResult,
        benchmarkMetaFlow,
    ) { isSlideshowOpen, isExporting, exportOptions, exportResult, benchmarkMeta ->
        ExportMetaSnapshot(
            isSlideshowOpen = isSlideshowOpen,
            isExporting = isExporting,
            exportOptions = exportOptions,
            exportResult = exportResult,
            benchmark = benchmarkMeta,
        )
    }

    private val smartTriageFlow = combine(
        _tutorialSearchQuery,
        _isRunningTriage,
        _triageProgressText,
        _triageReport,
        combine(
            _isIndexingOcr,
            _ocrProgressText,
            _lastExcludedStepIdsForUndo,
            _isRedactingStep,
        ) { isIndexing, ocrText, undoIds, isRedacting ->
            SmartOcrUndoMeta(isIndexing, ocrText, undoIds, isRedacting)
        },
    ) { searchQuery, isRunningTriage, triageText, report, ocrUndo ->
        SmartTriageMeta(
            searchQuery = searchQuery,
            isRunningTriage = isRunningTriage,
            triageProgressText = triageText,
            triageReport = report,
            isIndexingOcr = ocrUndo.isIndexingOcr,
            ocrProgressText = ocrUndo.ocrProgressText,
            lastExcludedIds = ocrUndo.lastExcludedIds,
            isRedactingStep = ocrUndo.isRedactingStep,
        )
    }

    private val pdfRepoFlow = combine(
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

    private val tutorialUiStateFlow = combine(
        baseTutorialUiStateFlow,
        TutorialCaptureController.state,
        exportMetaFlow,
        smartTriageFlow,
        pdfRepoFlow,
    ) { base, liveCapture, exportMeta, smartMeta, repoMeta ->
        val effectiveLiveCapture = if (!liveCapture.isActive && base.selectedProject != null) {
            liveCapture.copy(intervalMs = base.selectedProject.captureIntervalMs)
        } else {
            liveCapture
        }
        base.copy(
            liveCapture = effectiveLiveCapture,
            isSlideshowOpen = exportMeta.isSlideshowOpen,
            isExporting = exportMeta.isExporting,
            exportOptions = exportMeta.exportOptions,
            exportResult = exportMeta.exportResult,
            stepSearchQuery = smartMeta.searchQuery,
            isRunningTriage = smartMeta.isRunningTriage,
            triageProgressText = smartMeta.triageProgressText,
            triageReport = smartMeta.triageReport,
            isIndexingOcr = smartMeta.isIndexingOcr,
            ocrProgressText = smartMeta.ocrProgressText,
            lastExcludedStepIdsForUndo = smartMeta.lastExcludedIds,
            isRedactingStep = smartMeta.isRedactingStep,
            repoEntries = repoMeta.entries,
            isScanningRepo = repoMeta.isScanning,
            repoScanError = repoMeta.scanError,
            repoFolderFilterUri = repoMeta.folderFilterUri,
            isInspectingPdf = repoMeta.isInspecting,
            pdfImportProgressText = repoMeta.progressText,
            pdfImportInspection = repoMeta.inspection,
            isCommittingPdfImport = repoMeta.isCommitting,
            isBenchmarking = exportMeta.benchmark.isBenchmarking,
            benchmarkProgressText = exportMeta.benchmark.progressText,
            benchmarkReport = exportMeta.benchmark.report,
            isBenchmarkDialogOpen = exportMeta.benchmark.isDialogOpen,
        )
    }

    private val _messages = MutableSharedFlow<UiMessage>(extraBufferCapacity = 8)
    val messages: SharedFlow<UiMessage> = _messages.asSharedFlow()

    private val updaterController = UpdaterController(
        application = application,
        repository = repository,
        scope = viewModelScope,
        emitMessage = { _messages.tryEmit(it) },
    )

    val imageEditorController = ImageEditorController(
        application = application,
        repository = repository,
        tutorialRepository = tutorialRepository,
        scope = viewModelScope,
        emitMessage = { _messages.tryEmit(it) },
    )

    val pdfEditorController = PdfEditorController(
        application = application,
        repository = repository,
        scope = viewModelScope,
        emitMessage = { _messages.tryEmit(it) },
        onSendBitmapToImageEditor = { bitmap, label, fromMiniApp ->
            handoffEditBitmapInEditor(bitmap = bitmap, label = label, fromMiniApp = fromMiniApp)
        },
    )

    val textEditorController = TextEditorController(
        application = application,
        mobantRepository = repository,
        scope = viewModelScope,
        emitMessage = { _messages.tryEmit(it) },
    )

    val handoffRouter = HandoffRouter(
        navigateTo = { target -> _currentMiniApp.value = target },
        logHandoff = { from, to, action, artifactName ->
            viewModelScope.launch {
                repository.recordHandoff(
                    fromMiniApp = from,
                    toMiniApp = to,
                    actionLabel = action,
                    artifactName = artifactName,
                )
            }
        },
    )

    val remoteServersController = RemoteServersController(
        context = application.applicationContext,
        scope = viewModelScope,
        mobantRepository = repository,
        onNotify = { msg -> _messages.tryEmit(UiMessage.Snackbar(msg)) },
        onHandoffLogged = { from, to, action, artifactName ->
            repository.recordHandoff(
                fromMiniApp = from,
                toMiniApp = to,
                actionLabel = action,
                artifactName = artifactName,
            )
        },
    )

    private val unzipStateFlow = combine(
        _isUnzipping,
        _unzipStatusLabel,
        _archivePasswordRequest,
    ) { busy, label, pwdReq ->
        Triple(busy, label, pwdReq)
    }

    private val batchStateFlow = combine(
        _isBatchProcessing,
        _batchProgress,
    ) { running, prog ->
        running to prog
    }

    val videoQualityPreference: StateFlow<com.example.core.camera.VideoQualityOption> =
        repository.videoQualityPreference.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = com.example.core.camera.VideoQualityOption.FHD,
        )

    val cameraStreamSettingsPreference: StateFlow<com.example.core.camera.CameraStreamSettings> =
        repository.cameraStreamSettingsPreference.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = com.example.core.camera.CameraStreamSettings(),
        )

    fun setVideoQuality(option: com.example.core.camera.VideoQualityOption) {
        viewModelScope.launch {
            repository.setVideoQuality(option)
        }
    }

    fun setCameraStreamSettings(settings: com.example.core.camera.CameraStreamSettings) {
        viewModelScope.launch {
            repository.setCameraStreamSettings(settings)
        }
    }

    val uiState: StateFlow<MobantUiState> = combine(
        _currentMiniApp,
        _workspaceFolders,
        repository.activeTargetFolder,
        _selectedFolderFilter,
        _artifactFilter,
        _searchQuery,
        repository.artifacts,
        _selectedArtifactId,
        _selectedArtifactText,
        _isEditingText,
        _fileSourceMode,
        repository.pinnedFolders,
        _selectedSafTree,
        _safBreadcrumb,
        _safEntries,
        _selectedSafEntry,
        _selectedSafText,
        _isSafLoading,
        repository.recentHandoffs,
        _lastCapturedArtifact,
        _latestQrDetection,
        repository.darkThemePreference,
        tutorialUiStateFlow,
        updaterController.stateFlow,
        unzipStateFlow,
        imageEditorController.stateFlow,
        repository.editedRecipeKeys,
        batchStateFlow,
        combine(repository.userProfileState, _focusedSettingsGroup) { profile, focusedGroup ->
            profile.copy(focusedSettingsGroup = focusedGroup)
        },
        remoteServersController.state,
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        val miniApp = values[0] as MiniAppId
        @Suppress("UNCHECKED_CAST")
        val folders = values[1] as List<String>
        val activeTarget = values[2] as String
        val folderFilter = values[3] as String?
        val filter = values[4] as ArtifactFilter
        val query = values[5] as String
        @Suppress("UNCHECKED_CAST")
        val allArtifacts = values[6] as List<WorkspaceArtifactEntity>
        val selectedId = values[7] as Long?
        val selectedText = values[8] as String
        val editing = values[9] as Boolean
        val sourceMode = values[10] as FileSourceMode
        @Suppress("UNCHECKED_CAST")
        val pinned = values[11] as List<PinnedFolderEntity>
        val safTree = values[12] as PinnedFolderEntity?
        @Suppress("UNCHECKED_CAST")
        val breadcrumb = values[13] as List<SafEntry>
        @Suppress("UNCHECKED_CAST")
        val safList = values[14] as List<SafEntry>
        val safEntry = values[15] as SafEntry?
        val safText = values[16] as String
        val safLoading = values[17] as Boolean
        @Suppress("UNCHECKED_CAST")
        val handoffs = values[18] as List<HandoffEventEntity>
        val lastCaptured = values[19] as WorkspaceArtifactEntity?
        val latestQr = values[20] as QrDetectionState?
        val darkPref = values[21] as Boolean?
        val tutorialState = values[22] as TutorialUiState
        val updaterState = values[23] as UpdaterUiState
        @Suppress("UNCHECKED_CAST")
        val unzipTriple = values[24] as Triple<Boolean, String, ArchivePasswordRequest?>
        val editorState = values[25] as com.example.ui.editor.ImageEditorUiState
        @Suppress("UNCHECKED_CAST")
        val editedKeys = values[26] as Set<String>
        @Suppress("UNCHECKED_CAST")
        val batchPair = values[27] as Pair<Boolean, BatchEditProgress?>
        val profileState = values[28] as UserProfileState
        val remoteState = values[29] as RemoteServersUiState

        val filtered = allArtifacts.filter { item ->
            val matchesFolder = folderFilter == null || item.folderName == folderFilter
            val matchesKind = when (filter) {
                ArtifactFilter.ALL -> true
                ArtifactFilter.PHOTOS -> item.kind == ArtifactKind.PHOTO.name
                ArtifactFilter.VIDEOS -> item.kind == ArtifactKind.VIDEO.name
                ArtifactFilter.QR -> item.kind == ArtifactKind.QR_ARTIFACT.name
                ArtifactFilter.DOCS -> item.kind == ArtifactKind.DOCUMENT.name || item.kind == ArtifactKind.OTHER.name
            }
            val matchesQuery = query.isBlank() ||
                item.name.contains(query, ignoreCase = true) ||
                item.metadataSummary.contains(query, ignoreCase = true) ||
                item.tags.contains(query, ignoreCase = true)
            matchesFolder && matchesKind && matchesQuery
        }

        val selected = allArtifacts.firstOrNull { it.id == selectedId } ?: filtered.firstOrNull()

        MobantUiState(
            currentMiniApp = miniApp,
            workspaceFolders = folders,
            activeTargetFolder = activeTarget,
            selectedWorkspaceFolderFilter = folderFilter,
            artifactFilter = filter,
            searchQuery = query,
            artifacts = allArtifacts,
            filteredArtifacts = filtered,
            selectedArtifact = selected,
            selectedArtifactText = selectedText,
            isEditingText = editing,
            fileSourceMode = sourceMode,
            pinnedFolders = pinned,
            selectedSafTree = safTree,
            safBreadcrumb = breadcrumb,
            safEntries = safList,
            selectedSafEntry = safEntry,
            selectedSafText = safText,
            isSafLoading = safLoading,
            recentHandoffs = handoffs,
            lastCapturedArtifact = lastCaptured,
            latestQrDetection = latestQr,
            darkThemeOverride = darkPref,
            tutorials = tutorialState,
            updater = updaterState,
            isUnzipping = unzipTriple.first,
            unzipStatusLabel = unzipTriple.second,
            imageCacheBustToken = editorState.cacheBustToken,
            editedRecipeKeys = editedKeys,
            archivePasswordRequest = unzipTriple.third,
            isBatchProcessing = batchPair.first,
            batchProgress = batchPair.second,
            profile = profileState,
            remoteServers = remoteState,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = MobantUiState(),
    )

    init {
        viewModelScope.launch {
            val folders = repository.initializeWorkspaceIfNeeded()
            _workspaceFolders.value = folders
            textEditorController.updateAvailableWorkspaceFolders(folders)
        }
        viewModelScope.launch {
            _workspaceFolders.collect { folders ->
                textEditorController.updateAvailableWorkspaceFolders(folders)
            }
        }
        viewModelScope.launch {
            combine(repository.artifacts, repository.pdfEditRecipes) { artifacts, recipes ->
                artifacts to recipes
            }.collect { (artifacts, recipes) ->
                pdfEditorController.syncWorkspacePdfs(artifacts, recipes)
            }
        }
        updaterController.startAutoCheckIfEnabled()
    }

    fun navigateTo(miniAppId: MiniAppId) {
        _currentMiniApp.value = miniAppId
        if (miniAppId != MiniAppId.PROFILE_SETTINGS) {
            _focusedSettingsGroup.value = null
        }
        if (miniAppId != MiniAppId.HUB && miniAppId != MiniAppId.PROFILE_SETTINGS) {
            viewModelScope.launch {
                repository.incrementMiniAppLaunchCount(miniAppId)
            }
        }
    }

    fun openProfileSettings(focusGroup: ProfileFeatureGroup? = null) {
        _focusedSettingsGroup.value = focusGroup
        _currentMiniApp.value = MiniAppId.PROFILE_SETTINGS
    }

    fun setBaseProfile(level: UserProfileLevel) {
        val previous = uiState.value.profile
        if (previous.baseProfile == level && previous.customizedCount == 0) return
        viewModelScope.launch {
            repository.setBaseProfile(level, clearOverrides = true)
            _messages.tryEmit(
                UiMessage.Snackbar(
                    text = "Switched to ${level.displayName} profile",
                    actionLabel = "Undo",
                    onAction = {
                        viewModelScope.launch {
                            repository.restoreProfileSnapshot(previous.baseProfile, previous.overrides)
                        }
                    },
                ),
            )
        }
    }

    fun setProfileFeatureOverride(key: ProfileFeatureKey, enabled: Boolean) {
        viewModelScope.launch {
            repository.setProfileOverride(key, enabled)
        }
    }

    fun resetProfileOverrides() {
        val previous = uiState.value.profile
        if (previous.customizedCount == 0) return
        viewModelScope.launch {
            repository.resetProfileOverrides()
            _messages.tryEmit(
                UiMessage.Snackbar(
                    text = "Reset to ${previous.baseProfile.displayName} defaults",
                    actionLabel = "Undo",
                    onAction = {
                        viewModelScope.launch {
                            repository.restoreProfileSnapshot(previous.baseProfile, previous.overrides)
                        }
                    },
                ),
            )
        }
    }

    fun setSortMiniAppsByUsage(enabled: Boolean) {
        viewModelScope.launch {
            repository.setSortMiniAppsByUsage(enabled)
        }
    }

    fun togglePinnedMiniApp(id: MiniAppId) {
        viewModelScope.launch {
            repository.togglePinnedMiniApp(id)
        }
    }

    fun clearFocusedSettingsGroup() {
        _focusedSettingsGroup.value = null
    }

    fun saveGithubRepo(rawInput: String) = updaterController.saveGithubRepo(rawInput)

    fun setAutoCheckUpdates(enabled: Boolean) = updaterController.setAutoCheckUpdates(enabled)

    fun checkForUpdates() = updaterController.checkForUpdates(silent = false)

    fun selectRelease(release: GitHubReleaseItem) = updaterController.selectRelease(release)

    fun launchDirectApkUpgrade(context: Context, release: GitHubReleaseItem) =
        updaterController.launchDirectApkUpgrade(context, release)

    fun openReleasesInBrowser(context: Context) =
        updaterController.openReleasesInBrowser(context, uiState.value.updater.repoSlug)

    fun downloadReleaseApkToWorkspace(release: GitHubReleaseItem) =
        updaterController.downloadReleaseApkToWorkspace(release)

    fun toggleDarkTheme(dark: Boolean?) {
        viewModelScope.launch {
            repository.setDarkThemeOverride(dark)
        }
    }

    fun setCameraTargetFolder(folderName: String) {
        viewModelScope.launch {
            repository.setActiveTargetFolder(folderName)
            _workspaceFolders.value = repository.listWorkspaceFolders()
        }
    }

    fun setWorkspaceFolderFilter(folderName: String?) {
        _selectedFolderFilter.value = folderName
        _fileSourceMode.value = FileSourceMode.WORKSPACE
    }

    fun setArtifactFilter(filter: ArtifactFilter) {
        _artifactFilter.value = filter
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun selectWorkspaceArtifact(artifact: WorkspaceArtifactEntity) {
        _selectedArtifactId.value = artifact.id
        _isEditingText.value = false
        _fileSourceMode.value = FileSourceMode.WORKSPACE
        if (isTextReadable(artifact.mimeType, artifact.name)) {
            viewModelScope.launch {
                _selectedArtifactText.value = repository.readWorkspaceText(artifact.relativePath)
            }
        } else {
            _selectedArtifactText.value = ""
        }
    }

    fun setEditingText(editing: Boolean) {
        _isEditingText.value = editing
    }

    fun saveEditedArtifactText(artifact: WorkspaceArtifactEntity, updatedContent: String) {
        viewModelScope.launch {
            val updated = repository.updateWorkspaceText(artifact, updatedContent)
            _selectedArtifactText.value = updatedContent
            _isEditingText.value = false
            _messages.tryEmit(UiMessage.Snackbar("Saved changes to ${updated.name}"))
        }
    }

    fun createFolder(name: String) {
        if (name.isBlank()) return
        viewModelScope.launch {
            val created = repository.createWorkspaceFolder(name)
            _workspaceFolders.value = repository.listWorkspaceFolders()
            repository.setActiveTargetFolder(created)
            _selectedFolderFilter.value = created
            _fileSourceMode.value = FileSourceMode.WORKSPACE
            _messages.tryEmit(UiMessage.Snackbar("Created folder /$created"))
        }
    }

    fun createTextDocument(folderName: String, fileName: String, content: String) {
        if (fileName.isBlank()) return
        viewModelScope.launch {
            val artifact = repository.createTextArtifact(folderName, fileName, content)
            _workspaceFolders.value = repository.listWorkspaceFolders()
            selectWorkspaceArtifact(artifact)
            _messages.tryEmit(UiMessage.Snackbar("Created ${artifact.name}"))
        }
    }

    fun importMediaUris(uris: List<Uri>, folderName: String) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            var lastImported: WorkspaceArtifactEntity? = null
            var count = 0
            for (uri in uris) {
                val imported = repository.importFromUri(uri, folderName)
                if (imported != null) {
                    lastImported = imported
                    count++
                }
            }
            _workspaceFolders.value = repository.listWorkspaceFolders()
            if (lastImported != null) {
                selectWorkspaceArtifact(lastImported)
                _messages.tryEmit(UiMessage.Snackbar("Imported $count item(s) into /$folderName"))
            } else {
                _messages.tryEmit(UiMessage.Snackbar("Could not import selected media"))
            }
        }
    }

    fun renameArtifact(artifact: WorkspaceArtifactEntity, newName: String) {
        if (newName.isBlank()) return
        viewModelScope.launch {
            val renamed = repository.renameWorkspaceArtifact(artifact, newName)
            if (renamed != null) {
                selectWorkspaceArtifact(renamed)
                _messages.tryEmit(UiMessage.Snackbar("Renamed to ${renamed.name}"))
            } else {
                _messages.tryEmit(UiMessage.Snackbar("Rename failed (name may already exist)"))
            }
        }
    }

    fun deleteArtifact(artifact: WorkspaceArtifactEntity) {
        viewModelScope.launch {
            val ok = repository.deleteWorkspaceArtifact(artifact)
            if (ok) {
                if (_selectedArtifactId.value == artifact.id) {
                    _selectedArtifactId.value = null
                    _selectedArtifactText.value = ""
                    _isEditingText.value = false
                }
                _messages.tryEmit(UiMessage.Snackbar("Deleted ${artifact.name}"))
            }
        }
    }

    fun handoffCaptureIntoFolder(folderName: String) {
        viewModelScope.launch {
            repository.setActiveTargetFolder(folderName)
            handoffRouter.dispatch(
                source = MiniAppId.FILES,
                action = HandoffAction.CaptureIntoFolder(folderName = folderName),
            )
        }
    }

    fun handoffOpenArtifactInFiles(artifact: WorkspaceArtifactEntity, fromMiniApp: String = "Camera") {
        viewModelScope.launch {
            _fileSourceMode.value = FileSourceMode.WORKSPACE
            _selectedFolderFilter.value = artifact.folderName
            _artifactFilter.value = ArtifactFilter.ALL
            selectWorkspaceArtifact(artifact)
            handoffRouter.dispatch(
                source = MiniAppId.CAMERA,
                overrideSourceLabel = fromMiniApp,
                action = HandoffAction.OpenArtifactInFiles(
                    artifactId = artifact.id,
                    folderName = artifact.folderName,
                    artifactName = artifact.name,
                ),
            )
        }
    }

    fun handoffOpenArtifactById(artifactId: Long, folderName: String) {
        viewModelScope.launch {
            val artifact = uiState.value.artifacts.firstOrNull { it.id == artifactId } ?: return@launch
            handoffOpenArtifactInFiles(artifact, fromMiniApp = "Camera")
        }
    }

    fun handoffEditWorkspaceImage(artifact: WorkspaceArtifactEntity, fromMiniApp: String) {
        val file = repository.storageEngine.resolveFile(artifact.relativePath)
        imageEditorController.openSource(
            source = ImageEditorSource.WorkspaceArtifact(artifact = artifact, file = file),
            fromMiniApp = fromMiniApp,
        )
        handoffRouter.dispatch(
            source = MiniAppId.FILES,
            overrideSourceLabel = fromMiniApp,
            action = HandoffAction.EditImageInEditor(sourceLabel = artifact.name, fromMiniApp = fromMiniApp),
        )
    }

    fun handoffEditTutorialStepImage(step: TutorialStepEntity, fromMiniApp: String = "Tutorials") {
        val file = tutorialRepository.storageEngine.resolveFile(step.imageRelativePath)
        _isSlideshowOpen.value = false
        imageEditorController.openSource(
            source = ImageEditorSource.TutorialStep(step = step, file = file),
            fromMiniApp = fromMiniApp,
        )
        handoffRouter.dispatch(
            source = MiniAppId.TUTORIALS,
            overrideSourceLabel = fromMiniApp,
            action = HandoffAction.EditImageInEditor(sourceLabel = step.stepTitle, fromMiniApp = fromMiniApp),
        )
    }

    fun handoffEditSafImage(entry: SafEntry, fromMiniApp: String = "Tablet Storage") {
        imageEditorController.openSource(
            source = ImageEditorSource.SafImage(entry = entry),
            fromMiniApp = fromMiniApp,
        )
        handoffRouter.dispatch(
            source = MiniAppId.FILES,
            overrideSourceLabel = fromMiniApp,
            action = HandoffAction.EditImageInEditor(sourceLabel = entry.name, fromMiniApp = fromMiniApp),
        )
    }

    fun handoffEditBitmapInEditor(bitmap: android.graphics.Bitmap, label: String, fromMiniApp: String) {
        imageEditorController.saveTempBitmapAndOpen(bitmap = bitmap, label = label, fromMiniApp = fromMiniApp)
        handoffRouter.dispatch(
            source = MiniAppId.PDF_EDITOR,
            overrideSourceLabel = fromMiniApp,
            action = HandoffAction.EditImageInEditor(sourceLabel = label, fromMiniApp = fromMiniApp),
        )
    }

    fun handoffEditWorkspacePdf(artifact: WorkspaceArtifactEntity, fromMiniApp: String) {
        pdfEditorController.openWorkspaceArtifact(
            artifact = artifact,
            fromMiniApp = fromMiniApp,
            initialMode = PdfWorkspaceMode.EDIT,
        )
        handoffRouter.dispatch(
            source = MiniAppId.FILES,
            overrideSourceLabel = fromMiniApp,
            action = HandoffAction.EditPdfInEditor(sourceLabel = artifact.name, fromMiniApp = fromMiniApp),
        )
    }

    fun handoffInspectWorkspacePdf(
        artifact: WorkspaceArtifactEntity,
        fromMiniApp: String,
        openFormatLab: Boolean = false,
    ) {
        pdfEditorController.openWorkspaceArtifact(
            artifact = artifact,
            fromMiniApp = fromMiniApp,
            initialMode = if (openFormatLab) PdfWorkspaceMode.FORMAT_LAB else PdfWorkspaceMode.INSPECT,
        )
        handoffRouter.dispatch(
            source = MiniAppId.FILES,
            overrideSourceLabel = fromMiniApp,
            action = HandoffAction.InspectPdfInEditor(
                sourceLabel = artifact.name,
                fromMiniApp = fromMiniApp,
                openFormatLab = openFormatLab,
            ),
        )
    }

    fun handoffEditSafPdf(uri: Uri, fromMiniApp: String = "Tablet Storage", openFormatLab: Boolean = false) {
        pdfEditorController.openSafUri(
            uri = uri,
            fromMiniApp = fromMiniApp,
            initialMode = if (openFormatLab) PdfWorkspaceMode.FORMAT_LAB else PdfWorkspaceMode.EDIT,
        )
        handoffRouter.dispatch(
            source = MiniAppId.FILES,
            overrideSourceLabel = fromMiniApp,
            action = if (openFormatLab) {
                HandoffAction.InspectPdfInEditor(
                    sourceLabel = uri.lastPathSegment ?: "document.pdf",
                    fromMiniApp = fromMiniApp,
                    openFormatLab = true,
                )
            } else {
                HandoffAction.EditPdfInEditor(
                    sourceLabel = uri.lastPathSegment ?: "document.pdf",
                    fromMiniApp = fromMiniApp,
                )
            },
        )
    }

    fun handoffEditWorkspaceText(artifact: WorkspaceArtifactEntity, fromMiniApp: String = "File Manager") {
        textEditorController.openWorkspaceArtifact(artifact = artifact, fromMiniApp = fromMiniApp)
        handoffRouter.dispatch(
            source = MiniAppId.FILES,
            overrideSourceLabel = fromMiniApp,
            action = HandoffAction.EditTextInEditor(sourceLabel = artifact.name, fromMiniApp = fromMiniApp),
        )
    }

    fun handoffEditSafText(uri: Uri, fromMiniApp: String = "Tablet Storage") {
        textEditorController.openSafDocument(uri = uri, persistPermission = true, fromMiniApp = fromMiniApp)
        handoffRouter.dispatch(
            source = MiniAppId.FILES,
            overrideSourceLabel = fromMiniApp,
            action = HandoffAction.EditTextInEditor(
                sourceLabel = uri.lastPathSegment ?: "document.txt",
                fromMiniApp = fromMiniApp,
            ),
        )
    }

    fun unzipWorkspaceArtifact(artifact: WorkspaceArtifactEntity, password: String? = null) {
        if (_isUnzipping.value) return
        viewModelScope.launch {
            _isUnzipping.value = true
            _unzipStatusLabel.value = "Extracting ${artifact.name}…"
            val outcome = runCatching {
                repository.unzipWorkspaceArtifact(artifact, password = password) { count, entry ->
                    _unzipStatusLabel.value = "Extracted $count: $entry"
                }
            }
            _isUnzipping.value = false
            _unzipStatusLabel.value = ""
            outcome.onSuccess { res ->
                _archivePasswordRequest.value = null
                repository.recordHandoff(
                    fromMiniApp = "File Manager",
                    toMiniApp = "File Manager",
                    actionLabel = "Extract ${res.format.label} (${res.extractedFileCount} files)",
                    artifactName = artifact.name,
                )
                _messages.tryEmit(
                    UiMessage.Snackbar(
                        "Extracted ${res.extractedFileCount} file(s) into /${artifact.folderName}/${res.extractedFolderName}/",
                    ),
                )
            }.onFailure { err ->
                if (err is ArchivePasswordRequiredException) {
                    _archivePasswordRequest.value = ArchivePasswordRequest(
                        archiveName = artifact.name,
                        target = ArchivePasswordTarget.WorkspaceToWorkspace(artifact),
                        errorMessage = if (err.isInvalidPassword) "Incorrect password. Please try again." else null,
                    )
                } else {
                    _archivePasswordRequest.value = null
                    _messages.tryEmit(UiMessage.Snackbar("Extract failed: ${err.message ?: "invalid archive"}"))
                }
            }
        }
    }

    fun unzipWorkspaceArtifactToSafFolder(
        artifact: WorkspaceArtifactEntity,
        destinationTreeUri: Uri,
        password: String? = null,
    ) {
        if (_isUnzipping.value) return
        viewModelScope.launch {
            _isUnzipping.value = true
            _unzipStatusLabel.value = "Extracting ${artifact.name} to tablet…"
            val outcome = runCatching {
                val file = repository.storageEngine.resolveFile(artifact.relativePath)
                repository.unzipUriToSafFolder(
                    zipUri = Uri.fromFile(file),
                    archiveFileName = artifact.name,
                    destinationTreeUri = destinationTreeUri,
                    password = password,
                ) { count, entry ->
                    _unzipStatusLabel.value = "Extracted $count: $entry"
                }
            }
            _isUnzipping.value = false
            _unzipStatusLabel.value = ""
            outcome.onSuccess { res ->
                _archivePasswordRequest.value = null
                refreshCurrentSafDirectoryIfMatches(destinationTreeUri)
                _messages.tryEmit(
                    UiMessage.Snackbar("Extracted ${res.extractedFileCount} file(s) to ${res.destinationLabel}/"),
                )
            }.onFailure { err ->
                if (err is ArchivePasswordRequiredException) {
                    _archivePasswordRequest.value = ArchivePasswordRequest(
                        archiveName = artifact.name,
                        target = ArchivePasswordTarget.WorkspaceToSaf(artifact, destinationTreeUri),
                        errorMessage = if (err.isInvalidPassword) "Incorrect password. Please try again." else null,
                    )
                } else {
                    _archivePasswordRequest.value = null
                    _messages.tryEmit(UiMessage.Snackbar("Extract failed: ${err.message ?: "error"}"))
                }
            }
        }
    }

    fun unzipSafEntryIntoCurrentFolder(entry: SafEntry) {
        val tree = _selectedSafTree.value ?: return
        val currentFolderUri = _safBreadcrumb.value.lastOrNull()?.uriString ?: tree.treeUri
        unzipUriToSafFolder(
            zipUri = Uri.parse(entry.uriString),
            archiveName = entry.name,
            destinationTreeUri = Uri.parse(currentFolderUri),
        )
    }

    fun unzipUriToSafFolder(
        zipUri: Uri,
        archiveName: String,
        destinationTreeUri: Uri,
        password: String? = null,
    ) {
        if (_isUnzipping.value) return
        viewModelScope.launch {
            _isUnzipping.value = true
            _unzipStatusLabel.value = "Extracting $archiveName to tablet storage…"
            val outcome = runCatching {
                repository.unzipUriToSafFolder(
                    zipUri = zipUri,
                    archiveFileName = archiveName,
                    destinationTreeUri = destinationTreeUri,
                    password = password,
                ) { count, currentEntry ->
                    _unzipStatusLabel.value = "Extracted $count: $currentEntry"
                }
            }
            _isUnzipping.value = false
            _unzipStatusLabel.value = ""
            outcome.onSuccess { res ->
                _archivePasswordRequest.value = null
                refreshCurrentSafDirectoryIfMatches(destinationTreeUri)
                repository.recordHandoff(
                    fromMiniApp = "Tablet Storage",
                    toMiniApp = "Tablet Storage",
                    actionLabel = "Extract ${res.format.label} (${res.extractedFileCount} files)",
                    artifactName = archiveName,
                )
                _messages.tryEmit(
                    UiMessage.Snackbar("Extracted ${res.extractedFileCount} file(s) into ${res.destinationLabel}/"),
                )
            }.onFailure { err ->
                if (err is ArchivePasswordRequiredException) {
                    _archivePasswordRequest.value = ArchivePasswordRequest(
                        archiveName = archiveName,
                        target = ArchivePasswordTarget.UriToSaf(zipUri, archiveName, destinationTreeUri),
                        errorMessage = if (err.isInvalidPassword) "Incorrect password. Please try again." else null,
                    )
                } else {
                    _archivePasswordRequest.value = null
                    _messages.tryEmit(UiMessage.Snackbar("Extract failed: ${err.message ?: "error"}"))
                }
            }
        }
    }

    fun unzipUriToWorkspace(
        zipUri: Uri,
        archiveName: String,
        targetFolderName: String? = null,
        password: String? = null,
    ) {
        if (_isUnzipping.value) return
        val folder = targetFolderName ?: uiState.value.selectedWorkspaceFolderFilter ?: WorkspaceStorageEngine.FOLDER_IMPORTS
        viewModelScope.launch {
            _isUnzipping.value = true
            _unzipStatusLabel.value = "Extracting $archiveName into /$folder…"
            val outcome = runCatching {
                repository.unzipUriToWorkspace(
                    zipUri = zipUri,
                    archiveFileName = archiveName,
                    targetFolderName = folder,
                    password = password,
                ) { count, currentEntry ->
                    _unzipStatusLabel.value = "Extracted $count: $currentEntry"
                }
            }
            _isUnzipping.value = false
            _unzipStatusLabel.value = ""
            outcome.onSuccess { res ->
                _archivePasswordRequest.value = null
                _fileSourceMode.value = FileSourceMode.WORKSPACE
                _selectedFolderFilter.value = folder
                repository.recordHandoff(
                    fromMiniApp = "Tablet Storage",
                    toMiniApp = "File Manager",
                    actionLabel = "Extract ${res.format.label} to /$folder (${res.extractedFileCount} files)",
                    artifactName = archiveName,
                )
                _messages.tryEmit(
                    UiMessage.Snackbar("Extracted ${res.extractedFileCount} file(s) into /$folder/${res.extractedFolderName}/"),
                )
            }.onFailure { err ->
                if (err is ArchivePasswordRequiredException) {
                    _archivePasswordRequest.value = ArchivePasswordRequest(
                        archiveName = archiveName,
                        target = ArchivePasswordTarget.UriToWorkspace(zipUri, archiveName, folder),
                        errorMessage = if (err.isInvalidPassword) "Incorrect password. Please try again." else null,
                    )
                } else {
                    _archivePasswordRequest.value = null
                    _messages.tryEmit(UiMessage.Snackbar("Extract failed: ${err.message ?: "error"}"))
                }
            }
        }
    }

    fun submitArchivePassword(password: String) {
        val req = _archivePasswordRequest.value ?: return
        _archivePasswordRequest.value = null
        when (val target = req.target) {
            is ArchivePasswordTarget.WorkspaceToWorkspace -> unzipWorkspaceArtifact(target.artifact, password)
            is ArchivePasswordTarget.WorkspaceToSaf -> unzipWorkspaceArtifactToSafFolder(target.artifact, target.destinationTreeUri, password)
            is ArchivePasswordTarget.UriToSaf -> unzipUriToSafFolder(target.zipUri, target.archiveName, target.destinationTreeUri, password)
            is ArchivePasswordTarget.UriToWorkspace -> unzipUriToWorkspace(target.zipUri, target.archiveName, target.targetFolderName, password)
        }
    }

    fun dismissArchivePasswordRequest() {
        _archivePasswordRequest.value = null
    }

    fun runBatchImageEdit(
        artifacts: List<WorkspaceArtifactEntity>,
        config: BatchEditConfig,
        fromMiniApp: String = "Image Editor",
        onComplete: (() -> Unit)? = null,
    ) {
        if (_isBatchProcessing.value || artifacts.isEmpty()) return
        viewModelScope.launch {
            _isBatchProcessing.value = true
            _batchProgress.value = BatchEditProgress(0, artifacts.size, artifacts.first().name)
            val activeRecipe = if (config.applyCurrentRecipe) imageEditorController.stateFlow.value.recipe else null
            val outcome = runCatching {
                ImageBatchProcessor.processBatch(
                    context = getApplication(),
                    repository = repository,
                    artifacts = artifacts,
                    config = config,
                    currentRecipe = activeRecipe,
                    onProgress = { prog -> _batchProgress.value = prog },
                )
            }
            _isBatchProcessing.value = false
            _batchProgress.value = null
            outcome.onSuccess { res ->
                repository.recordHandoff(
                    fromMiniApp = fromMiniApp,
                    toMiniApp = if (config.safDestinationTreeUri != null) "Tablet Storage" else "File Manager",
                    actionLabel = "Batch edit (${res.succeededCount} images)",
                    artifactName = res.destinationLabel,
                )
                val redactedPart = if (res.redactedItemCount > 0) {
                    " • ${res.redactedItemCount} redacted"
                } else {
                    ""
                }
                val summary = if (res.failedCount > 0) {
                    "Batch done: ${res.succeededCount} saved, ${res.failedCount} failed$redactedPart → ${res.destinationLabel}"
                } else {
                    "Batch saved ${res.succeededCount} image(s)$redactedPart → ${res.destinationLabel}"
                }
                _messages.tryEmit(UiMessage.Snackbar(summary))
                onComplete?.invoke()
            }.onFailure { err ->
                _messages.tryEmit(UiMessage.Snackbar("Batch edit failed: ${err.message ?: "error"}"))
            }
        }
    }

    fun emitSnackbarMessage(text: String) {
        _messages.tryEmit(UiMessage.Snackbar(text))
    }

    private fun refreshCurrentSafDirectoryIfMatches(destinationTreeUri: Uri) {
        val tree = _selectedSafTree.value ?: return
        val currentUri = _safBreadcrumb.value.lastOrNull()?.uriString
        if (tree.treeUri == destinationTreeUri.toString() || currentUri == destinationTreeUri.toString()) {
            loadSafDirectory(tree.treeUri, currentUri)
        }
    }

    suspend fun allocatePhotoFile(): Pair<File, String> {
        val folder = uiState.value.activeTargetFolder
        return repository.createPhotoTargetFile(folder) to folder
    }

    suspend fun allocateVideoFile(): Pair<File, String> {
        val folder = uiState.value.activeTargetFolder
        return repository.createVideoTargetFile(folder) to folder
    }

    fun onPhotoSaved(file: File, folderName: String) {
        viewModelScope.launch {
            val artifact = repository.registerCapturedMedia(
                file = file,
                folderName = folderName,
                kind = ArtifactKind.PHOTO,
                mimeType = "image/jpeg",
                summary = "CameraX photo capture in /$folderName",
                tags = "camera,photo",
            )
            _lastCapturedArtifact.value = artifact
            _messages.tryEmit(
                UiMessage.Snackbar(
                    text = "Photo saved: ${artifact.name}",
                    actionLabel = "Open in Files",
                    targetArtifactId = artifact.id,
                    targetFolder = artifact.folderName,
                ),
            )
        }
    }

    fun onVideoSaved(file: File, folderName: String, hasAudio: Boolean) {
        viewModelScope.launch {
            val artifact = repository.registerCapturedMedia(
                file = file,
                folderName = folderName,
                kind = ArtifactKind.VIDEO,
                mimeType = "video/mp4",
                summary = if (hasAudio) "CameraX video with audio" else "CameraX silent video",
                tags = "camera,video",
            )
            _lastCapturedArtifact.value = artifact
            _messages.tryEmit(
                UiMessage.Snackbar(
                    text = "Video saved: ${artifact.name}",
                    actionLabel = "Open in Files",
                    targetArtifactId = artifact.id,
                    targetFolder = artifact.folderName,
                ),
            )
        }
    }

    fun onQrDecoded(rawValue: String) {
        val now = System.currentTimeMillis()
        val existing = _latestQrDetection.value
        if (existing != null && existing.rawValue == rawValue && now - existing.detectedAtMs < 2_500L) {
            return
        }
        val payloadType = classifyQrPayload(rawValue)
        _latestQrDetection.value = QrDetectionState(
            rawValue = rawValue,
            payloadType = payloadType,
            detectedAtMs = now,
        )
    }

    fun clearQrDetection() {
        _latestQrDetection.value = null
    }

    fun saveLatestQrToWorkspace(openAfterSave: Boolean = false) {
        val detection = _latestQrDetection.value ?: return
        viewModelScope.launch {
            val targetFolder = WorkspaceStorageEngine.FOLDER_QR_SCANS
            val artifact = repository.saveQrArtifact(
                folderName = targetFolder,
                rawPayload = detection.rawValue,
                formatName = "QR_CODE",
                payloadType = detection.payloadType,
            )
            _lastCapturedArtifact.value = artifact
            if (openAfterSave) {
                handoffOpenArtifactInFiles(artifact, fromMiniApp = "Camera QR")
            } else {
                _messages.tryEmit(
                    UiMessage.Snackbar(
                        text = "QR artifact saved to /$targetFolder",
                        actionLabel = "Open in Files",
                        targetArtifactId = artifact.id,
                        targetFolder = artifact.folderName,
                    ),
                )
            }
        }
    }

    fun pinSafFolder(treeUri: Uri) {
        viewModelScope.launch {
            val pinned = repository.pinSafFolder(treeUri)
            if (pinned != null) {
                openSafTree(pinned)
                _messages.tryEmit(UiMessage.Snackbar("Mounted tablet folder: ${pinned.displayName}"))
            } else {
                _messages.tryEmit(UiMessage.Snackbar("Unable to persist folder access"))
            }
        }
    }

    fun unpinSafFolder(folder: PinnedFolderEntity) {
        viewModelScope.launch {
            repository.unpinSafFolder(folder.treeUri)
            if (_selectedSafTree.value?.treeUri == folder.treeUri) {
                _selectedSafTree.value = null
                _safBreadcrumb.value = emptyList()
                _safEntries.value = emptyList()
                _selectedSafEntry.value = null
                _fileSourceMode.value = FileSourceMode.WORKSPACE
            }
            _messages.tryEmit(UiMessage.Snackbar("Unmounted ${folder.displayName}"))
        }
    }

    fun openSafTree(folder: PinnedFolderEntity) {
        _fileSourceMode.value = FileSourceMode.SAF_TREE
        _selectedSafTree.value = folder
        _safBreadcrumb.value = emptyList()
        _selectedSafEntry.value = null
        _selectedSafText.value = ""
        loadSafDirectory(folder.treeUri, null)
    }

    fun openSafSubfolder(entry: SafEntry) {
        val tree = _selectedSafTree.value ?: return
        _safBreadcrumb.update { it + entry }
        _selectedSafEntry.value = null
        _selectedSafText.value = ""
        loadSafDirectory(tree.treeUri, entry.uriString)
    }

    fun navigateSafBreadcrumb(index: Int) {
        val tree = _selectedSafTree.value ?: return
        if (index < 0) {
            _safBreadcrumb.value = emptyList()
            loadSafDirectory(tree.treeUri, null)
        } else {
            val sliced = _safBreadcrumb.value.take(index + 1)
            _safBreadcrumb.value = sliced
            loadSafDirectory(tree.treeUri, sliced.lastOrNull()?.uriString)
        }
    }

    fun selectSafEntry(entry: SafEntry) {
        if (entry.isDirectory) {
            openSafSubfolder(entry)
            return
        }
        _selectedSafEntry.value = entry
        if (isTextReadable(entry.mimeType, entry.name)) {
            viewModelScope.launch {
                _selectedSafText.value = repository.readSafText(entry.uriString)
            }
        } else {
            _selectedSafText.value = ""
        }
    }

    fun importSafEntryToWorkspace(entry: SafEntry) {
        val folder = uiState.value.activeTargetFolder
        viewModelScope.launch {
            val imported = repository.importFromUri(Uri.parse(entry.uriString), folder)
            if (imported != null) {
                _messages.tryEmit(
                    UiMessage.Snackbar(
                        text = "Copied ${imported.name} to Workspace /$folder",
                        actionLabel = "View",
                        targetArtifactId = imported.id,
                        targetFolder = imported.folderName,
                    ),
                )
            } else {
                _messages.tryEmit(UiMessage.Snackbar("Failed to copy ${entry.name}"))
            }
        }
    }

    fun exportArtifactToSafTree(artifact: WorkspaceArtifactEntity, folder: PinnedFolderEntity) {
        viewModelScope.launch {
            val copied = repository.copyArtifactToSafFolder(artifact, folder.treeUri)
            if (copied != null) {
                _messages.tryEmit(UiMessage.Snackbar("Exported ${artifact.name} to ${folder.displayName}"))
            } else {
                _messages.tryEmit(UiMessage.Snackbar("Target folder is read-only or unavailable"))
            }
        }
    }

    fun exportArtifactToUri(artifact: WorkspaceArtifactEntity, destinationUri: Uri) {
        viewModelScope.launch {
            val ok = repository.storageEngine.exportToUri(artifact.relativePath, destinationUri)
            _messages.tryEmit(
                UiMessage.Snackbar(
                    if (ok) "Exported ${artifact.name} to tablet storage" else "Export failed",
                ),
            )
        }
    }

    fun selectTutorialProject(projectId: Long) {
        _selectedTutorialId.value = projectId
        _selectedTutorialStepId.value = null
        val project = uiState.value.tutorials.projects.firstOrNull { it.id == projectId }
        if (project != null && !TutorialCaptureController.state.value.isActive) {
            TutorialCaptureController.setIntervalMs(project.captureIntervalMs)
        }
    }

    fun selectTutorialStep(stepId: Long) {
        _selectedTutorialStepId.value = stepId
    }

    fun createTutorialProject(
        title: String,
        targetAppName: String,
        captureIntervalMs: Long = TutorialProjectEntity.DEFAULT_CAPTURE_INTERVAL_MS,
    ) {
        viewModelScope.launch {
            val created = tutorialRepository.createProject(title, targetAppName, captureIntervalMs)
            _selectedTutorialId.value = created.id
            _selectedTutorialStepId.value = null
            if (!TutorialCaptureController.state.value.isActive) {
                TutorialCaptureController.setIntervalMs(created.captureIntervalMs)
            }
            _messages.tryEmit(UiMessage.Snackbar("Created tutorial: ${created.title}"))
        }
    }

    fun updateTutorialProjectMeta(
        project: TutorialProjectEntity,
        title: String,
        targetAppName: String,
        captureIntervalMs: Long = project.captureIntervalMs,
    ) {
        viewModelScope.launch {
            val updated = tutorialRepository.updateProjectMeta(project, title, targetAppName, captureIntervalMs)
            if (!TutorialCaptureController.state.value.isActive ||
                TutorialCaptureController.state.value.tutorialId == updated.id
            ) {
                TutorialCaptureController.sendUpdateInterval(getApplication(), updated.captureIntervalMs)
            }
            _messages.tryEmit(UiMessage.Snackbar("Updated ${updated.title}"))
        }
    }

    fun setTutorialCaptureInterval(tutorialId: Long?, intervalMs: Long) {
        val clamped = TutorialProjectEntity.clampIntervalMs(intervalMs)
        TutorialCaptureController.sendUpdateInterval(getApplication(), clamped)
        if (tutorialId != null) {
            viewModelScope.launch {
                tutorialRepository.updateProjectCaptureInterval(tutorialId, clamped)
            }
        }
    }

    fun deleteTutorialProject(project: TutorialProjectEntity) {
        viewModelScope.launch {
            tutorialRepository.deleteProject(project)
            if (_selectedTutorialId.value == project.id) {
                _selectedTutorialId.value = null
                _selectedTutorialStepId.value = null
            }
            _messages.tryEmit(UiMessage.Snackbar("Deleted tutorial: ${project.title}"))
        }
    }

    fun importTutorialScreenshots(tutorialId: Long, uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _isImportingTutorialMedia.value = true
            val added = tutorialRepository.importScreenshots(tutorialId, uris)
            _isImportingTutorialMedia.value = false
            if (added.isNotEmpty()) {
                _selectedTutorialStepId.value = added.first().id
                _messages.tryEmit(UiMessage.Snackbar("Added ${added.size} screenshot step(s)"))
            } else {
                _messages.tryEmit(UiMessage.Snackbar("Could not import selected screenshots"))
            }
        }
    }

    fun addWorkspaceArtifactToTutorial(tutorialId: Long, artifact: WorkspaceArtifactEntity) {
        viewModelScope.launch {
            val added = tutorialRepository.addWorkspacePhotoStep(tutorialId, artifact)
            if (added != null) {
                _selectedTutorialStepId.value = added.id
                repository.recordHandoff(
                    fromMiniApp = "File Manager",
                    toMiniApp = "Tutorials",
                    actionLabel = "Attach step screenshot",
                    artifactName = artifact.name,
                )
                _messages.tryEmit(UiMessage.Snackbar("Added ${artifact.name} as Step ${added.orderIndex + 1}"))
            } else {
                _messages.tryEmit(UiMessage.Snackbar("Select a photo artifact to add as a step"))
            }
        }
    }

    suspend fun saveCameraStreamFrameStep(
        tutorialId: Long,
        bitmap: android.graphics.Bitmap,
        note: String,
        outputFormat: com.example.core.camera.FrameOutputFormat = com.example.core.camera.FrameOutputFormat.PNG,
    ): TutorialStepEntity? {
        val added = tutorialRepository.addCapturedFrameStep(
            tutorialId = tutorialId,
            bitmap = bitmap,
            captureNote = note,
            sourceMiniApp = "CAMERA_STREAM",
            sourceTag = "camera_video_frame",
            metadataLabel = "CameraX live stream frame (${outputFormat.extension.uppercase()})",
            filePrefix = "cam",
            outputFormat = outputFormat,
        )
        if (added != null) {
            _selectedTutorialStepId.value = added.id
        }
        return added
    }

    suspend fun saveVideoFrameStep(
        tutorialId: Long,
        bitmap: android.graphics.Bitmap,
        timestampMs: Long,
        videoName: String,
        outputFormat: com.example.core.camera.FrameOutputFormat = com.example.core.camera.FrameOutputFormat.PNG,
    ): TutorialStepEntity? {
        val timestampLabel = com.example.capture.formatVideoTimestamp(timestampMs)
        val added = tutorialRepository.addCapturedFrameStep(
            tutorialId = tutorialId,
            bitmap = bitmap,
            captureNote = "Extracted from $videoName at $timestampLabel",
            sourceMiniApp = "VIDEO_FRAME",
            sourceTag = "video_frame",
            metadataLabel = "Video frame ($timestampLabel, ${outputFormat.extension.uppercase()})",
            filePrefix = "vframe",
            outputFormat = outputFormat,
        )
        if (added != null) {
            _selectedTutorialStepId.value = added.id
        }
        return added
    }

    fun recordInputSourceHandoff(sourceLabel: String, actionLabel: String, artifactName: String) {
        viewModelScope.launch {
            repository.recordHandoff(
                fromMiniApp = sourceLabel,
                toMiniApp = "Tutorials",
                actionLabel = actionLabel,
                artifactName = artifactName,
            )
        }
    }

    fun importTutorialSafImages(tutorialId: Long, uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _isImportingTutorialMedia.value = true
            val added = tutorialRepository.importScreenshots(
                tutorialId = tutorialId,
                uris = uris,
                sourceMiniApp = "SAF_IMPORT",
                sourceTag = "saf_document",
                sourceSummaryLabel = "SAF document import",
            )
            _isImportingTutorialMedia.value = false
            if (added.isNotEmpty()) {
                _selectedTutorialStepId.value = added.first().id
                repository.recordHandoff(
                    fromMiniApp = "SAF Files",
                    toMiniApp = "Tutorials",
                    actionLabel = "Import ${added.size} image(s)",
                    artifactName = "${added.size} file(s)",
                )
                _messages.tryEmit(UiMessage.Snackbar("Imported ${added.size} step(s) from Documents"))
            } else {
                _messages.tryEmit(UiMessage.Snackbar("No supported images found in selection"))
            }
        }
    }

    fun pasteClipboardImageIntoTutorial(context: Context, tutorialId: Long) {
        val clipboard = context.getSystemService(android.content.ClipboardManager::class.java)
        val clip = clipboard?.primaryClip
        if (clip == null || clip.itemCount == 0) {
            _messages.tryEmit(UiMessage.Snackbar("Clipboard is empty. Copy an image first."))
            return
        }
        val imageUris = mutableListOf<Uri>()
        val resolver = context.contentResolver
        for (i in 0 until clip.itemCount) {
            val uri = clip.getItemAt(i).uri ?: continue
            val mime = resolver.getType(uri).orEmpty()
            if (mime.startsWith("image/") || uri.toString().lowercase().let {
                    it.endsWith(".png") || it.endsWith(".jpg") || it.endsWith(".jpeg") || it.endsWith(".webp")
                }
            ) {
                imageUris.add(uri)
            }
        }
        if (imageUris.isEmpty()) {
            _messages.tryEmit(UiMessage.Snackbar("No image found on clipboard. Copy a screenshot or image."))
            return
        }
        viewModelScope.launch {
            _isImportingTutorialMedia.value = true
            val added = tutorialRepository.importScreenshots(
                tutorialId = tutorialId,
                uris = imageUris,
                sourceMiniApp = "CLIPBOARD",
                sourceTag = "clipboard_image",
                sourceSummaryLabel = "Clipboard pasted image",
            )
            _isImportingTutorialMedia.value = false
            if (added.isNotEmpty()) {
                _selectedTutorialStepId.value = added.first().id
                repository.recordHandoff(
                    fromMiniApp = "Clipboard",
                    toMiniApp = "Tutorials",
                    actionLabel = "Paste ${added.size} image(s)",
                    artifactName = "${added.size} clipboard item(s)",
                )
                _messages.tryEmit(UiMessage.Snackbar("Pasted ${added.size} image step(s) from clipboard"))
            } else {
                _messages.tryEmit(UiMessage.Snackbar("Unable to read image from clipboard"))
            }
        }
    }

    fun addTitleCardToTutorial(
        tutorialId: Long,
        headline: String,
        body: String,
        badgeLabel: String,
        style: com.example.capture.TitleCardStyle,
    ) {
        viewModelScope.launch {
            _isImportingTutorialMedia.value = true
            val added = tutorialRepository.addTitleCardStep(
                tutorialId = tutorialId,
                headline = headline,
                body = body,
                badgeLabel = badgeLabel,
                style = style,
            )
            _isImportingTutorialMedia.value = false
            if (added != null) {
                _selectedTutorialStepId.value = added.id
                repository.recordHandoff(
                    fromMiniApp = "Title Card",
                    toMiniApp = "Tutorials",
                    actionLabel = "Create section card",
                    artifactName = added.stepTitle,
                )
                _messages.tryEmit(UiMessage.Snackbar("Added card: ${added.stepTitle}"))
            } else {
                _messages.tryEmit(UiMessage.Snackbar("Could not render section card"))
            }
        }
    }

    fun emitTutorialSnackbar(text: String) {
        _messages.tryEmit(UiMessage.Snackbar(text))
    }

    fun saveTutorialStep(
        step: TutorialStepEntity,
        stepTitle: String,
        actionInstruction: String,
        isIncluded: Boolean,
        focusRect: NormalizedFocusRect? = NormalizedFocusRect.fromStep(step),
    ) {
        viewModelScope.launch {
            tutorialRepository.updateStep(
                step = step,
                stepTitle = stepTitle,
                actionInstruction = actionInstruction,
                isIncluded = isIncluded,
                focusX = focusRect?.x,
                focusY = focusRect?.y,
                focusWidth = focusRect?.width,
                focusHeight = focusRect?.height,
            )
            _messages.tryEmit(UiMessage.Snackbar("Saved Step ${step.orderIndex + 1}"))
        }
    }

    fun updateTutorialStepFocus(
        step: TutorialStepEntity,
        focusRect: NormalizedFocusRect?,
    ) {
        viewModelScope.launch {
            tutorialRepository.updateStepFocus(
                step = step,
                focusX = focusRect?.x,
                focusY = focusRect?.y,
                focusWidth = focusRect?.width,
                focusHeight = focusRect?.height,
            )
        }
    }

    fun openSlideshow() {
        val includedSteps = uiState.value.tutorials.selectedProjectSteps.filter { it.isIncluded }
        if (includedSteps.isEmpty()) {
            _messages.tryEmit(UiMessage.Snackbar("Include at least 1 step to play the slideshow"))
            return
        }
        _isSlideshowOpen.value = true
    }

    fun closeSlideshow() {
        _isSlideshowOpen.value = false
    }

    fun updatePdfExportOptions(options: TutorialPdfExportOptions) {
        _pdfExportOptions.value = options
    }

    fun exportTutorialSlideshow(
        project: TutorialProjectEntity,
        options: TutorialPdfExportOptions = _pdfExportOptions.value,
    ) {
        if (_isExportingTutorial.value) return
        val includedSteps = uiState.value.tutorials.selectedProjectSteps.filter { it.isIncluded }
        if (includedSteps.isEmpty()) {
            _messages.tryEmit(UiMessage.Snackbar("Include at least 1 step before exporting"))
            return
        }
        _pdfExportOptions.value = options
        viewModelScope.launch {
            _isExportingTutorial.value = true
            val outcome = runCatching {
                tutorialRepository.exportSlideshow(project, options)
            }
            _isExportingTutorial.value = false
            outcome.onSuccess { result ->
                _tutorialExportResult.value = result
                val primary = result.primaryArtifact
                val message = when {
                    result.zipArtifact != null && result.pdfArtifact != null ->
                        "Exported PDF, MD & ZIP (${result.slideCount} slides) to /tutorials"
                    result.zipArtifact != null ->
                        "Exported ZIP (${result.zipRootFolderName}/, ${result.slideCount} slides) to /tutorials"
                    else ->
                        "Exported PDF & Markdown (${result.slideCount} slides) to /tutorials"
                }
                _messages.tryEmit(
                    UiMessage.Snackbar(
                        text = message,
                        actionLabel = "Open in Files",
                        targetArtifactId = primary.id,
                        targetFolder = primary.folderName,
                    ),
                )
            }.onFailure { err ->
                _messages.tryEmit(
                    UiMessage.Snackbar("Export failed: ${err.message ?: "unexpected error"}"),
                )
            }
        }
    }

    fun clearExportResult() {
        _tutorialExportResult.value = null
    }

    fun runTutorialPatchBenchmark(project: TutorialProjectEntity) {
        if (_isBenchmarkingPatch.value) return
        _isBenchmarkDialogOpen.value = true
        viewModelScope.launch {
            _isBenchmarkingPatch.value = true
            _benchmarkProgressText.value = "Preparing slide images…"
            val outcome = runCatching {
                tutorialRepository.runPatchBenchmark(
                    project = project,
                    onProgress = { msg -> _benchmarkProgressText.value = msg },
                )
            }
            _isBenchmarkingPatch.value = false
            _benchmarkProgressText.value = ""
            outcome.onSuccess { report ->
                _patchBenchmarkReport.value = report
            }.onFailure { err ->
                _messages.tryEmit(
                    UiMessage.Snackbar("Benchmark failed: ${err.message ?: "unexpected error"}"),
                )
            }
        }
    }

    fun closePatchBenchmarkDialog() {
        _isBenchmarkDialogOpen.value = false
    }

    fun openLastPatchBenchmark() {
        if (_patchBenchmarkReport.value != null) {
            _isBenchmarkDialogOpen.value = true
        }
    }

    fun applyBenchmarkWinnerEncoding(encoding: com.example.data.export.RepoAssetEncoding) {
        _pdfExportOptions.value = _pdfExportOptions.value.copy(
            embedRepoPayload = true,
            repoAssetEncoding = encoding,
        )
        _isBenchmarkDialogOpen.value = false
        _messages.tryEmit(
            UiMessage.Snackbar("Selected ${encoding.label} for Repo PDF export"),
        )
    }

    fun exportPatchBenchmarkReport(format: String) {
        val report = _patchBenchmarkReport.value ?: return
        viewModelScope.launch {
            val outcome = runCatching {
                tutorialRepository.savePatchBenchmarkReport(report, format)
            }
            outcome.onSuccess { artifact ->
                _messages.tryEmit(
                    UiMessage.Snackbar(
                        text = "Saved ${artifact.name} to /tutorials",
                        actionLabel = "Open in Files",
                        targetArtifactId = artifact.id,
                        targetFolder = artifact.folderName,
                    ),
                )
            }.onFailure { err ->
                _messages.tryEmit(
                    UiMessage.Snackbar("Report export failed: ${err.message ?: "unexpected error"}"),
                )
            }
        }
    }

    fun moveTutorialStep(tutorialId: Long, stepId: Long, delta: Int) {
        viewModelScope.launch {
            tutorialRepository.moveStep(tutorialId, stepId, delta)
        }
    }

    fun deleteTutorialStep(step: TutorialStepEntity) {
        viewModelScope.launch {
            val remaining = tutorialRepository.deleteStep(step)
            if (_selectedTutorialStepId.value == step.id) {
                _selectedTutorialStepId.value = remaining.firstOrNull()?.id
            }
            _messages.tryEmit(UiMessage.Snackbar("Removed step from tutorial"))
        }
    }

    fun handoffOpenTutorialStepInFiles(step: TutorialStepEntity) {
        val artifactId = step.artifactId ?: return
        val artifact = uiState.value.artifacts.firstOrNull { it.id == artifactId } ?: return
        handoffOpenArtifactInFiles(artifact, fromMiniApp = "Tutorials")
    }

    fun handoffCapturePhotosForTutorials() {
        viewModelScope.launch {
            repository.setActiveTargetFolder(WorkspaceStorageEngine.FOLDER_CAPTURES)
            handoffRouter.dispatch(
                source = MiniAppId.TUTORIALS,
                action = HandoffAction.CaptureIntoFolder(
                    folderName = WorkspaceStorageEngine.FOLDER_CAPTURES,
                    actionLabel = "Capture step photo",
                ),
            )
        }
    }

    fun handleIncomingIntent(intent: Intent?) {
        intent ?: return
        val startFromTile = intent.action == TutorialCaptureTileService.ACTION_TILE_LAUNCH_CAPTURE ||
            intent.getBooleanExtra(TutorialCaptureTileService.EXTRA_START_LIVE_CAPTURE, false)
        val openFromNotification = intent.action == TutorialCaptureService.ACTION_OPEN_TUTORIALS_FROM_NOTIFICATION ||
            intent.getBooleanExtra(TutorialCaptureService.EXTRA_OPEN_TUTORIALS, false)

        if (startFromTile) {
            _currentMiniApp.value = MiniAppId.TUTORIALS
            TutorialCaptureController.requestStartFromTile()
            intent.removeExtra(TutorialCaptureTileService.EXTRA_START_LIVE_CAPTURE)
        } else if (openFromNotification) {
            _currentMiniApp.value = MiniAppId.TUTORIALS
            intent.removeExtra(TutorialCaptureService.EXTRA_OPEN_TUTORIALS)
        }
    }

    fun setCaptureConsentMode(mode: CaptureConsentMode) {
        TutorialCaptureController.setConsentMode(mode)
    }

    fun setSmartCaptureConfig(config: SmartCaptureConfig) {
        TutorialCaptureController.sendUpdateSmartConfig(getApplication(), config)
    }

    fun setTutorialSearchQuery(query: String) {
        _tutorialSearchQuery.value = query
    }

    fun clearTutorialTriageReport() {
        _triageReport.value = null
        _triageProgressText.value = ""
    }

    fun runTutorialTriage(tutorialId: Long) {
        if (_isRunningTriage.value) return
        val steps = uiState.value.tutorials.allSteps
            .filter { it.tutorialId == tutorialId }
            .sortedBy { it.orderIndex }
        if (steps.isEmpty()) {
            _messages.tryEmit(UiMessage.Snackbar("Add slides before running triage"))
            return
        }
        viewModelScope.launch {
            _isRunningTriage.value = true
            _triageProgressText.value = "Analyzing 0/${steps.size}…"
            val outcome = runCatching {
                TutorialSlideTriage.analyzeSteps(
                    steps = steps,
                    resolveFile = tutorialRepository.storageEngine::resolveFile,
                    ignoreSystemBars = TutorialCaptureController.state.value.smartConfig.ignoreSystemBars,
                    onProgress = { done, total ->
                        _triageProgressText.value = "Analyzing $done/$total…"
                    },
                )
            }
            _isRunningTriage.value = false
            _triageProgressText.value = ""
            outcome.onSuccess { report ->
                _triageReport.value = report
            }.onFailure { err ->
                _messages.tryEmit(UiMessage.Snackbar("Triage failed: ${err.message ?: "error"}"))
            }
        }
    }

    fun excludeTutorialSteps(tutorialId: Long, stepIds: List<Long>) {
        if (stepIds.isEmpty()) return
        viewModelScope.launch {
            val count = tutorialRepository.setStepsIncluded(tutorialId, stepIds, isIncluded = false)
            _lastExcludedStepIdsForUndo.value = stepIds
            _triageReport.value = _triageReport.value?.let { current ->
                current.copy(
                    items = current.items.map { item ->
                        if (item.stepId in stepIds) item.copy(isCurrentlyIncluded = false) else item
                    },
                )
            }
            _messages.tryEmit(UiMessage.Snackbar("Excluded $count slide(s) from slideshow (use Undo to restore)"))
        }
    }

    fun undoLastBulkExclude(tutorialId: Long) {
        val ids = _lastExcludedStepIdsForUndo.value
        if (ids.isEmpty()) return
        viewModelScope.launch {
            val count = tutorialRepository.setStepsIncluded(tutorialId, ids, isIncluded = true)
            _lastExcludedStepIdsForUndo.value = emptyList()
            _messages.tryEmit(UiMessage.Snackbar("Restored $count excluded slide(s)"))
        }
    }

    fun restoreAllExcludedSteps(tutorialId: Long) {
        val excludedIds = uiState.value.tutorials.allSteps
            .filter { it.tutorialId == tutorialId && !it.isIncluded }
            .map { it.id }
        if (excludedIds.isEmpty()) return
        viewModelScope.launch {
            val count = tutorialRepository.setStepsIncluded(tutorialId, excludedIds, isIncluded = true)
            _lastExcludedStepIdsForUndo.value = emptyList()
            _triageReport.value = _triageReport.value?.let { current ->
                current.copy(
                    items = current.items.map { it.copy(isCurrentlyIncluded = true) },
                )
            }
            _messages.tryEmit(UiMessage.Snackbar("Restored all $count excluded slide(s)"))
        }
    }

    fun purgeExcludedSteps(tutorialId: Long) {
        val excludedIds = uiState.value.tutorials.allSteps
            .filter { it.tutorialId == tutorialId && !it.isIncluded }
            .map { it.id }
        if (excludedIds.isEmpty()) return
        viewModelScope.launch {
            val remaining = tutorialRepository.deleteStepsByIds(tutorialId, excludedIds)
            _lastExcludedStepIdsForUndo.value = emptyList()
            _triageReport.value = null
            if (_selectedTutorialStepId.value in excludedIds) {
                _selectedTutorialStepId.value = remaining.firstOrNull()?.id
            }
            _messages.tryEmit(UiMessage.Snackbar("Deleted ${excludedIds.size} excluded slide(s)"))
        }
    }

    fun applyAutoFocusFromTriage(
        tutorialId: Long,
        suggestions: Map<Long, NormalizedFocusRect>,
    ) {
        if (suggestions.isEmpty()) return
        viewModelScope.launch {
            val applied = tutorialRepository.applyAutoFocusSuggestions(tutorialId, suggestions)
            _triageReport.value = _triageReport.value?.let { current ->
                current.copy(
                    items = current.items.map { item ->
                        if (item.stepId in suggestions.keys) item.copy(hasManualFocusRect = true) else item
                    },
                    autoFocusCandidateCount = (current.autoFocusCandidateCount - applied).coerceAtLeast(0),
                )
            }
            _messages.tryEmit(UiMessage.Snackbar("Applied auto-spotlight to $applied slide(s)"))
        }
    }

    fun computeAutoFocusForStep(step: TutorialStepEntity) {
        val projectSteps = uiState.value.tutorials.allSteps
            .filter { it.tutorialId == step.tutorialId }
            .sortedBy { it.orderIndex }
        val idx = projectSteps.indexOfFirst { it.id == step.id }
        if (idx <= 0) {
            _messages.tryEmit(UiMessage.Snackbar("Auto-Focus compares this slide against the previous step"))
            return
        }
        val prevFile = tutorialRepository.storageEngine.resolveFile(projectSteps[idx - 1].imageRelativePath)
        val currFile = tutorialRepository.storageEngine.resolveFile(step.imageRelativePath)
        viewModelScope.launch {
            val rect = TutorialSlideTriage.computeAutoFocusRect(
                previousFile = prevFile,
                currentFile = currFile,
                ignoreSystemBars = TutorialCaptureController.state.value.smartConfig.ignoreSystemBars,
            )
            if (rect != null) {
                tutorialRepository.updateStepFocus(step, rect.x, rect.y, rect.width, rect.height)
                _messages.tryEmit(UiMessage.Snackbar("Spotlight placed on changed screen region"))
            } else {
                _messages.tryEmit(UiMessage.Snackbar("No isolated UI change detected (entire screen changed or identical)"))
            }
        }
    }

    fun scanOcrForStep(step: TutorialStepEntity, onFinished: ((com.example.capture.OcrExtractionResult) -> Unit)? = null) {
        viewModelScope.launch {
            _isIndexingOcr.value = true
            _ocrProgressText.value = "Scanning Step ${step.orderIndex + 1}…"
            val file = tutorialRepository.storageEngine.resolveFile(step.imageRelativePath)
            val result = OcrAndRedactionEngine.recognizeFromFile(file)
            val status = when {
                !result.succeeded -> "FAILED"
                result.fullText.isBlank() -> "EMPTY"
                else -> "DONE"
            }
            if (result.succeeded) {
                tutorialRepository.updateStepOcr(step.id, result.fullText, status)
            }
            _isIndexingOcr.value = false
            _ocrProgressText.value = ""
            onFinished?.invoke(result)
            if (!result.succeeded) {
                _messages.tryEmit(UiMessage.Snackbar(result.errorMessage ?: "Offline OCR unavailable"))
            } else if (result.fullText.isBlank()) {
                _messages.tryEmit(UiMessage.Snackbar("No readable text detected on this slide"))
            } else {
                val piiNote = if (result.sensitiveMatches.isNotEmpty()) {
                    " • ${result.sensitiveMatches.size} sensitive item(s) found"
                } else {
                    ""
                }
                _messages.tryEmit(UiMessage.Snackbar("Indexed OCR text for Step ${step.orderIndex + 1}$piiNote"))
            }
        }
    }

    fun indexOcrForProject(tutorialId: Long) {
        if (_isIndexingOcr.value) return
        val unindexed = uiState.value.tutorials.allSteps
            .filter { it.tutorialId == tutorialId && it.ocrStatus != "DONE" && it.ocrStatus != "EMPTY" }
            .sortedBy { it.orderIndex }
        if (unindexed.isEmpty()) {
            _messages.tryEmit(UiMessage.Snackbar("All slides are already OCR-indexed"))
            return
        }
        viewModelScope.launch {
            _isIndexingOcr.value = true
            var done = 0
            var withText = 0
            var sensitiveFound = 0
            for (step in unindexed) {
                _ocrProgressText.value = "Indexing ${done + 1}/${unindexed.size}…"
                val file = tutorialRepository.storageEngine.resolveFile(step.imageRelativePath)
                val res = OcrAndRedactionEngine.recognizeFromFile(file)
                if (res.succeeded) {
                    val status = if (res.fullText.isBlank()) "EMPTY" else "DONE"
                    tutorialRepository.updateStepOcr(step.id, res.fullText, status)
                    if (res.fullText.isNotBlank()) withText++
                    sensitiveFound += res.sensitiveMatches.size
                } else {
                    tutorialRepository.updateStepOcr(step.id, "", "FAILED")
                }
                done++
            }
            _isIndexingOcr.value = false
            _ocrProgressText.value = ""
            val piiSuffix = if (sensitiveFound > 0) " • $sensitiveFound sensitive match(es)" else ""
            _messages.tryEmit(UiMessage.Snackbar("OCR indexed $done slide(s) ($withText with text)$piiSuffix"))
        }
    }

    fun redactSensitiveTextOnStep(
        step: TutorialStepEntity,
        style: RedactionStyle = RedactionStyle.PIXELATE,
    ) {
        if (_isRedactingStep.value) return
        viewModelScope.launch {
            _isRedactingStep.value = true
            val file = tutorialRepository.storageEngine.resolveFile(step.imageRelativePath)
            val fullBmp = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                TutorialSlideTriage.decodeSampledBitmap(file, 2048)
            }
            if (fullBmp == null) {
                _isRedactingStep.value = false
                _messages.tryEmit(UiMessage.Snackbar("Unable to open step image for redaction"))
                return@launch
            }
            try {
                val res = OcrAndRedactionEngine.detectAndRedact(fullBmp, style)
                if (res.redactedRegions.isEmpty()) {
                    _messages.tryEmit(UiMessage.Snackbar("No emails, keys, cards, or phone numbers detected"))
                } else {
                    val updated = tutorialRepository.replaceStepWithRedactedBitmap(
                        step = step,
                        redactedBitmap = res.bitmap,
                        redactedCount = res.redactedRegions.size,
                    )
                    if (res.bitmap !== fullBmp && !res.bitmap.isRecycled) {
                        res.bitmap.recycle()
                    }
                    if (updated != null) {
                        _messages.tryEmit(
                            UiMessage.Snackbar(
                                "Redacted ${res.redactedRegions.size} sensitive region(s) (${style.label})",
                            ),
                        )
                    } else {
                        _messages.tryEmit(UiMessage.Snackbar("Failed to save redacted slide image"))
                    }
                }
            } finally {
                if (!fullBmp.isRecycled) fullBmp.recycle()
                _isRedactingStep.value = false
            }
        }
    }

    fun createScreenCaptureConsentIntent(context: Context, mode: CaptureConsentMode): Intent {
        val manager = context.getSystemService(MediaProjectionManager::class.java)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val config = when (mode) {
                CaptureConsentMode.USER_CHOICE -> MediaProjectionConfig.createConfigForUserChoice()
                CaptureConsentMode.FULL_SCREEN_ONLY -> MediaProjectionConfig.createConfigForDefaultDisplay()
            }
            manager.createScreenCaptureIntent(config)
        } else {
            manager.createScreenCaptureIntent()
        }
    }

    fun startLiveCaptureWithResult(
        resultCode: Int,
        data: Intent?,
        preferredTutorialId: Long?,
        consentMode: CaptureConsentMode,
    ) {
        if (resultCode != Activity.RESULT_OK || data == null) {
            _messages.tryEmit(UiMessage.Snackbar("Screen capture permission cancelled"))
            return
        }
        viewModelScope.launch {
            val pendingIntervalMs = TutorialCaptureController.state.value.intervalMs
            val project = tutorialRepository.getOrCreateLiveCaptureProject(
                preferredTutorialId = preferredTutorialId,
                defaultIntervalMs = pendingIntervalMs,
            )
            _selectedTutorialId.value = project.id
            repository.recordHandoff(
                fromMiniApp = "Tutorials",
                toMiniApp = "Screen Capture",
                actionLabel = "Live capture (${consentMode.label})",
                artifactName = project.title,
            )
            TutorialCaptureController.startCaptureService(
                context = getApplication(),
                resultCode = resultCode,
                resultData = data,
                tutorialId = project.id,
                tutorialTitle = project.title,
                consentMode = consentMode,
                intervalMs = project.captureIntervalMs,
            )
            _messages.tryEmit(UiMessage.Snackbar("Live screen capture active for ${project.title}"))
        }
    }

    fun snapLiveCaptureNow() {
        TutorialCaptureController.sendSnapNow(getApplication())
    }

    fun togglePauseLiveCapture() {
        TutorialCaptureController.sendTogglePause(getApplication())
    }

    fun stopLiveCapture() {
        TutorialCaptureController.sendStop(getApplication())
    }

    fun requestAddQuickSettingsTile(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val statusBarManager = context.getSystemService(StatusBarManager::class.java)
            statusBarManager.requestAddTileService(
                ComponentName(context, TutorialCaptureTileService::class.java),
                context.getString(R.string.qs_tile_tutorial_capture),
                Icon.createWithResource(context, R.drawable.ic_qs_tutorial_capture),
                context.mainExecutor,
            ) { resultCode ->
                val msg = when (resultCode) {
                    StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED ->
                        "Added 'Tutorial Capture' to Quick Settings"
                    StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED ->
                        "'Tutorial Capture' is already in Quick Settings"
                    else ->
                        "You can add 'Tutorial Capture' via Quick Settings Edit"
                }
                _messages.tryEmit(UiMessage.Snackbar(msg))
            }
        } else {
            _messages.tryEmit(
                UiMessage.Snackbar("Swipe down Quick Settings and tap Edit to add 'Tutorial Capture'"),
            )
        }
    }

    fun scanTutorialPdfRepo(folderFilterUri: String? = _repoFolderFilterUri.value) {
        _repoFolderFilterUri.value = folderFilterUri
        if (_isScanningRepo.value) return
        viewModelScope.launch {
            _isScanningRepo.value = true
            _repoScanError.value = null
            val outcome = runCatching {
                if (folderFilterUri == null) {
                    tutorialRepository.scanWorkspacePdfRepo(uiState.value.artifacts)
                } else {
                    val folder = uiState.value.pinnedFolders.firstOrNull { it.treeUri == folderFilterUri }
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

    fun inspectPdfFromUri(
        uri: Uri,
        mode: PdfExtractionMode = PdfExtractionMode.SMART_HYBRID,
        navigateToTutorials: Boolean = false,
    ) {
        if (_isInspectingPdf.value) return
        if (navigateToTutorials) {
            _currentMiniApp.value = MiniAppId.TUTORIALS
        }
        viewModelScope.launch {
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
                _messages.tryEmit(
                    UiMessage.Snackbar("PDF inspect failed: ${err.message ?: "unreadable PDF"}"),
                )
            }
        }
    }

    fun inspectPdfFromWorkspaceArtifact(
        artifact: WorkspaceArtifactEntity,
        mode: PdfExtractionMode = PdfExtractionMode.SMART_HYBRID,
        navigateToTutorials: Boolean = true,
    ) {
        if (_isInspectingPdf.value) return
        if (navigateToTutorials) {
            _currentMiniApp.value = MiniAppId.TUTORIALS
        }
        viewModelScope.launch {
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
                _messages.tryEmit(
                    UiMessage.Snackbar("PDF inspect failed: ${err.message ?: "unreadable PDF"}"),
                )
            }
        }
    }

    fun inspectPdfFromRepoEntry(entry: PdfRepoEntry) {
        when {
            entry.relativePath != null -> {
                val artifact = uiState.value.artifacts.firstOrNull { it.relativePath == entry.relativePath }
                if (artifact != null) {
                    inspectPdfFromWorkspaceArtifact(artifact, navigateToTutorials = false)
                } else {
                    val file = runCatching {
                        tutorialRepository.storageEngine.resolveFile(entry.relativePath)
                    }.getOrNull()
                    if (file != null && file.exists()) {
                        inspectPdfFromUri(Uri.fromFile(file), navigateToTutorials = false)
                    } else {
                        _messages.tryEmit(UiMessage.Snackbar("PDF file not found on disk"))
                    }
                }
            }
            entry.uriString != null -> {
                inspectPdfFromUri(Uri.parse(entry.uriString), navigateToTutorials = false)
            }
        }
    }

    fun reextractPdfWithMode(newMode: PdfExtractionMode) {
        val current = _pdfImportInspection.value ?: return
        if (current.isMobantRepoPdf || _isInspectingPdf.value) return
        viewModelScope.launch {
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
                _messages.tryEmit(UiMessage.Snackbar("Re-extraction failed: ${err.message ?: "error"}"))
            }
        }
    }

    fun commitPdfImport(
        inspection: PdfImportInspection,
        selectedItemIds: Set<String>,
        targetTitle: String,
        targetAppName: String,
        resolution: PdfImportConflictResolution,
    ) {
        if (_isCommittingPdfImport.value) return
        viewModelScope.launch {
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
                _selectedTutorialId.value = res.project.id
                res.firstStepId?.let { _selectedTutorialStepId.value = it }
                scanTutorialPdfRepo(_repoFolderFilterUri.value)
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
                _messages.tryEmit(UiMessage.Snackbar(msg))
            }.onFailure { err ->
                _messages.tryEmit(
                    UiMessage.Snackbar("Import failed: ${err.message ?: "unexpected error"}"),
                )
            }
        }
    }

    fun dismissPdfImportInspection() {
        val current = _pdfImportInspection.value
        _pdfImportInspection.value = null
        if (current != null) {
            TutorialPdfImporter.cleanupTempDir(current.tempWorkDirPath)
        }
    }

    fun exportProjectById(projectId: Long) {
        val project = uiState.value.tutorials.projects.firstOrNull { it.id == projectId } ?: return
        _selectedTutorialId.value = project.id
        exportTutorialSlideshow(project, _pdfExportOptions.value.copy(embedRepoPayload = true))
    }

    fun showNotice(message: String) {
        _messages.tryEmit(UiMessage.Snackbar(message))
    }

    fun handoffSendArtifactToServer(
        artifact: WorkspaceArtifactEntity,
        fromMiniApp: String,
    ) {
        remoteServersController.openSendToServerDialog(
            SendToServerRequest(
                sourceMiniApp = fromMiniApp,
                fileName = artifact.name,
                localRelativePath = artifact.relativePath,
                mimeType = artifact.mimeType,
                sizeBytes = artifact.sizeBytes,
            ),
        )
        handoffRouter.dispatch(
            source = MiniAppId.FILES,
            overrideSourceLabel = fromMiniApp,
            action = HandoffAction.SendToRemoteServer(fileName = artifact.name, fromMiniApp = fromMiniApp),
        )
    }

    fun handoffOpenDownloadedRemoteArtifact(
        artifactId: Long,
        folderName: String,
        mimeType: String?,
    ) {
        val artifact = uiState.value.artifacts.firstOrNull { it.id == artifactId }
        when {
            artifact != null && mimeType?.startsWith("image/") == true ->
                handoffEditWorkspaceImage(artifact, fromMiniApp = "Remote Servers")
            artifact != null && mimeType == "application/pdf" ->
                handoffEditWorkspacePdf(artifact, fromMiniApp = "Remote Servers")
            artifact != null && isTextReadable(artifact.mimeType, artifact.name) ->
                handoffEditWorkspaceText(artifact, fromMiniApp = "Remote Servers")
            else -> handoffOpenArtifactById(artifactId, folderName)
        }
    }

    private fun loadSafDirectory(treeUri: String, subDirUri: String?) {
        viewModelScope.launch {
            _isSafLoading.value = true
            _safEntries.value = repository.listSafEntries(treeUri, subDirUri)
            _isSafLoading.value = false
        }
    }

    private fun classifyQrPayload(raw: String): String {
        val trimmed = raw.trim()
        return when {
            trimmed.startsWith("http://", ignoreCase = true) ||
                trimmed.startsWith("https://", ignoreCase = true) -> "url"
            trimmed.startsWith("{") || trimmed.startsWith("[") -> "json"
            trimmed.startsWith("WIFI:", ignoreCase = true) -> "wifi"
            trimmed.startsWith("BEGIN:VCARD", ignoreCase = true) -> "vcard"
            else -> "text"
        }
    }

    companion object {
        fun isTextReadable(mimeType: String, name: String): Boolean {
            val lower = name.lowercase()
            return mimeType.startsWith("text/") ||
                mimeType == "application/json" ||
                lower.endsWith(".json") ||
                lower.endsWith(".md") ||
                lower.endsWith(".markdown") ||
                lower.endsWith(".txt") ||
                lower.endsWith(".text") ||
                lower.endsWith(".log") ||
                lower.endsWith(".kt") ||
                lower.endsWith(".xml") ||
                lower.endsWith(".yaml") ||
                lower.endsWith(".yml") ||
                lower.endsWith(".csv")
        }
    }
}

private data class SmartOcrUndoMeta(
    val isIndexingOcr: Boolean,
    val ocrProgressText: String,
    val lastExcludedIds: List<Long>,
    val isRedactingStep: Boolean,
)

private data class SmartTriageMeta(
    val searchQuery: String,
    val isRunningTriage: Boolean,
    val triageProgressText: String,
    val triageReport: TutorialTriageReport?,
    val isIndexingOcr: Boolean,
    val ocrProgressText: String,
    val lastExcludedIds: List<Long>,
    val isRedactingStep: Boolean,
)

private data class BenchmarkMetaSnapshot(
    val isBenchmarking: Boolean,
    val progressText: String,
    val report: com.example.data.export.TutorialPatchBenchmarkReport?,
    val isDialogOpen: Boolean,
)

private data class ExportMetaSnapshot(
    val isSlideshowOpen: Boolean,
    val isExporting: Boolean,
    val exportOptions: TutorialPdfExportOptions,
    val exportResult: TutorialExportResult?,
    val benchmark: BenchmarkMetaSnapshot,
)

private data class PdfImportMeta(
    val isInspecting: Boolean,
    val progressText: String,
    val inspection: PdfImportInspection?,
    val isCommitting: Boolean,
)

private data class PdfRepoMeta(
    val entries: List<PdfRepoEntry>,
    val isScanning: Boolean,
    val scanError: String?,
    val folderFilterUri: String?,
    val isInspecting: Boolean,
    val progressText: String,
    val inspection: PdfImportInspection?,
    val isCommitting: Boolean,
)
