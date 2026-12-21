package com.example.ui.viewmodel

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.capture.CaptureConsentMode
import com.example.capture.RedactionStyle
import com.example.capture.SmartCaptureConfig
import com.example.core.di.AppContainer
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
import com.example.data.export.TutorialPdfExportOptions
import com.example.data.image.BatchEditConfig
import com.example.data.image.BatchEditProgress
import com.example.data.image.ImageEditorSource
import com.example.data.local.HandoffEventEntity
import com.example.data.local.PinnedFolderEntity
import com.example.data.local.TutorialProjectEntity
import com.example.data.local.TutorialStepEntity
import com.example.data.local.WorkspaceArtifactEntity
import com.example.data.repository.MobantRepository
import com.example.data.repository.TutorialRepository
import com.example.data.storage.SafEntry
import com.example.data.storage.WorkspaceStorageEngine
import com.example.ui.editor.BatchImageOperationsController
import com.example.ui.editor.ImageEditorController
import com.example.ui.files.ArchiveOperationsController
import com.example.ui.files.SafFilesController
import com.example.ui.pdfeditor.PdfEditorController
import com.example.ui.pdfeditor.PdfWorkspaceMode
import com.example.ui.remote.RemoteServersController
import com.example.ui.remote.RemoteServersUiState
import com.example.ui.remote.SendToServerRequest
import com.example.ui.texteditor.TextEditorController
import com.example.ui.tutorials.NormalizedFocusRect
import com.example.ui.tutorials.TutorialsController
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

    val appContainer: AppContainer = AppContainer.get(application)
    val repository: MobantRepository = appContainer.mobantRepository
    val tutorialRepository: TutorialRepository = appContainer.tutorialRepository

    private val _currentMiniApp = MutableStateFlow(MiniAppId.HUB)
    private val _workspaceFolders = MutableStateFlow(WorkspaceStorageEngine.DEFAULT_FOLDERS)
    private val _selectedFolderFilter = MutableStateFlow<String?>(null)
    private val _artifactFilter = MutableStateFlow(ArtifactFilter.ALL)
    private val _searchQuery = MutableStateFlow("")
    private val _selectedArtifactId = MutableStateFlow<Long?>(null)
    private val _selectedArtifactText = MutableStateFlow("")
    private val _isEditingText = MutableStateFlow(false)

    private val _fileSourceMode = MutableStateFlow(FileSourceMode.WORKSPACE)
    private val _focusedSettingsGroup = MutableStateFlow<ProfileFeatureGroup?>(null)

    private val _lastCapturedArtifact = MutableStateFlow<WorkspaceArtifactEntity?>(null)
    private val _latestQrDetection = MutableStateFlow<QrDetectionState?>(null)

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

    val safFilesController = SafFilesController(
        scope = viewModelScope,
        repository = repository,
        activeTargetFolderProvider = { uiState.value.activeTargetFolder },
        onSourceModeChanged = { mode -> _fileSourceMode.value = mode },
        emitMessage = { _messages.tryEmit(it) },
        isTextReadable = ::isTextReadable,
    )

    val tutorialsController = TutorialsController(
        application = application,
        scope = viewModelScope,
        repository = repository,
        tutorialRepository = tutorialRepository,
        handoffRouter = handoffRouter,
        artifactsProvider = { uiState.value.artifacts },
        pinnedFoldersProvider = { uiState.value.pinnedFolders },
        onNavigateToTutorials = { _currentMiniApp.value = MiniAppId.TUTORIALS },
        onHandoffOpenArtifactInFiles = { artifact, from -> handoffOpenArtifactInFiles(artifact, from) },
        emitMessage = { _messages.tryEmit(it) },
    )

    val archiveController = ArchiveOperationsController(
        scope = viewModelScope,
        repository = repository,
        emitMessage = { _messages.tryEmit(it) },
        onSafDirectoryChanged = { destUri -> safFilesController.refreshCurrentDirectoryIfMatches(destUri) },
        onWorkspaceFolderExtracted = { folder ->
            _fileSourceMode.value = FileSourceMode.WORKSPACE
            _selectedFolderFilter.value = folder
        },
        defaultTargetFolderProvider = {
            _selectedFolderFilter.value ?: WorkspaceStorageEngine.FOLDER_IMPORTS
        },
    )

    val batchImageController = BatchImageOperationsController(
        application = application,
        scope = viewModelScope,
        repository = repository,
        currentRecipeProvider = { imageEditorController.stateFlow.value.recipe },
        emitMessage = { _messages.tryEmit(it) },
    )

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

    private val profileWithFocusFlow = combine(
        repository.userProfileState,
        _focusedSettingsGroup,
    ) { profile, focusedGroup ->
        profile.copy(focusedSettingsGroup = focusedGroup)
    }

    private val captureSnapshotFlow = combine(
        _lastCapturedArtifact,
        _latestQrDetection,
    ) { lastCaptured, latestQr ->
        lastCaptured to latestQr
    }

    private val shellSnapshotFlow = combine(
        _currentMiniApp,
        repository.darkThemePreference,
        profileWithFocusFlow,
        captureSnapshotFlow,
        repository.recentHandoffs,
    ) { miniApp, darkPref, profile, capturePair, handoffs ->
        ShellSnapshot(
            currentMiniApp = miniApp,
            darkThemeOverride = darkPref,
            profile = profile,
            lastCapturedArtifact = capturePair.first,
            latestQrDetection = capturePair.second,
            recentHandoffs = handoffs,
        )
    }

    private val workspaceFilterSnapshotFlow = combine(
        _workspaceFolders,
        repository.activeTargetFolder,
        _selectedFolderFilter,
        _artifactFilter,
        _searchQuery,
    ) { folders, activeTarget, folderFilter, filter, query ->
        WorkspaceFilterSnapshot(
            workspaceFolders = folders,
            activeTargetFolder = activeTarget,
            selectedFolderFilter = folderFilter,
            artifactFilter = filter,
            searchQuery = query,
        )
    }

    private val workspaceSelectionSnapshotFlow = combine(
        repository.artifacts,
        _selectedArtifactId,
        _selectedArtifactText,
        _isEditingText,
        _fileSourceMode,
    ) { artifacts, selectedId, selectedText, isEditing, sourceMode ->
        WorkspaceSelectionSnapshot(
            artifacts = artifacts,
            selectedArtifactId = selectedId,
            selectedArtifactText = selectedText,
            isEditingText = isEditing,
            fileSourceMode = sourceMode,
        )
    }

    private val workspaceSnapshotFlow = combine(
        workspaceFilterSnapshotFlow,
        workspaceSelectionSnapshotFlow,
        repository.editedRecipeKeys,
    ) { filter, selection, editedKeys ->
        WorkspaceSnapshot(
            filter = filter,
            selection = selection,
            editedRecipeKeys = editedKeys,
        )
    }

    private val operationsSnapshotFlow = combine(
        archiveController.uiState,
        batchImageController.uiState,
        imageEditorController.stateFlow,
    ) { archive, batch, editor ->
        OperationsSnapshot(
            archive = archive,
            batch = batch,
            imageCacheBustToken = editor.cacheBustToken,
        )
    }

    private val featureStatesSnapshotFlow = combine(
        tutorialsController.uiState,
        updaterController.stateFlow,
        remoteServersController.state,
    ) { tutorials, updater, remote ->
        FeatureStatesSnapshot(
            tutorials = tutorials,
            updater = updater,
            remoteServers = remote,
        )
    }

    val uiState: StateFlow<MobantUiState> = combine(
        shellSnapshotFlow,
        workspaceSnapshotFlow,
        safFilesController.uiState,
        operationsSnapshotFlow,
        featureStatesSnapshotFlow,
    ) { shell, ws, saf, ops, features ->
        val folderFilter = ws.filter.selectedFolderFilter
        val filter = ws.filter.artifactFilter
        val query = ws.filter.searchQuery
        val allArtifacts = ws.selection.artifacts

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

        val selected = allArtifacts.firstOrNull { it.id == ws.selection.selectedArtifactId } ?: filtered.firstOrNull()

        MobantUiState(
            currentMiniApp = shell.currentMiniApp,
            workspaceFolders = ws.filter.workspaceFolders,
            activeTargetFolder = ws.filter.activeTargetFolder,
            selectedWorkspaceFolderFilter = folderFilter,
            artifactFilter = filter,
            searchQuery = query,
            artifacts = allArtifacts,
            filteredArtifacts = filtered,
            selectedArtifact = selected,
            selectedArtifactText = ws.selection.selectedArtifactText,
            isEditingText = ws.selection.isEditingText,
            fileSourceMode = ws.selection.fileSourceMode,
            pinnedFolders = saf.pinnedFolders,
            selectedSafTree = saf.selectedSafTree,
            safBreadcrumb = saf.safBreadcrumb,
            safEntries = saf.safEntries,
            selectedSafEntry = saf.selectedSafEntry,
            selectedSafText = saf.selectedSafText,
            isSafLoading = saf.isSafLoading,
            recentHandoffs = shell.recentHandoffs,
            lastCapturedArtifact = shell.lastCapturedArtifact,
            latestQrDetection = shell.latestQrDetection,
            darkThemeOverride = shell.darkThemeOverride,
            tutorials = features.tutorials,
            updater = features.updater,
            isUnzipping = ops.archive.isUnzipping,
            unzipStatusLabel = ops.archive.statusLabel,
            imageCacheBustToken = ops.imageCacheBustToken,
            editedRecipeKeys = ws.editedRecipeKeys,
            archivePasswordRequest = ops.archive.passwordRequest,
            isBatchProcessing = ops.batch.isBatchProcessing,
            batchProgress = ops.batch.progress,
            profile = shell.profile,
            remoteServers = features.remoteServers,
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
        tutorialsController.closeSlideshow()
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

    fun unzipWorkspaceArtifact(artifact: WorkspaceArtifactEntity, password: String? = null) =
        archiveController.unzipWorkspaceArtifact(artifact, password)

    fun unzipWorkspaceArtifactToSafFolder(
        artifact: WorkspaceArtifactEntity,
        destinationTreeUri: Uri,
        password: String? = null,
    ) = archiveController.unzipWorkspaceArtifactToSafFolder(artifact, destinationTreeUri, password)

    fun unzipSafEntryIntoCurrentFolder(entry: SafEntry) {
        val currentFolderUri = safFilesController.currentFolderUriOrNull() ?: return
        archiveController.unzipUriToSafFolder(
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
    ) = archiveController.unzipUriToSafFolder(zipUri, archiveName, destinationTreeUri, password)

    fun unzipUriToWorkspace(
        zipUri: Uri,
        archiveName: String,
        targetFolderName: String? = null,
        password: String? = null,
    ) = archiveController.unzipUriToWorkspace(zipUri, archiveName, targetFolderName, password)

    fun submitArchivePassword(password: String) = archiveController.submitArchivePassword(password)

    fun dismissArchivePasswordRequest() = archiveController.dismissArchivePasswordRequest()

    fun runBatchImageEdit(
        artifacts: List<WorkspaceArtifactEntity>,
        config: BatchEditConfig,
        fromMiniApp: String = "Image Editor",
        onComplete: (() -> Unit)? = null,
    ) = batchImageController.runBatchImageEdit(artifacts, config, fromMiniApp, onComplete)

    fun emitSnackbarMessage(text: String) {
        _messages.tryEmit(UiMessage.Snackbar(text))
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

    fun pinSafFolder(treeUri: Uri) = safFilesController.pinSafFolder(treeUri)

    fun unpinSafFolder(folder: PinnedFolderEntity) = safFilesController.unpinSafFolder(folder)

    fun openSafTree(folder: PinnedFolderEntity) = safFilesController.openSafTree(folder)

    fun openSafSubfolder(entry: SafEntry) = safFilesController.openSafSubfolder(entry)

    fun navigateSafBreadcrumb(index: Int) = safFilesController.navigateSafBreadcrumb(index)

    fun selectSafEntry(entry: SafEntry) = safFilesController.selectSafEntry(entry)

    fun importSafEntryToWorkspace(entry: SafEntry) = safFilesController.importSafEntryToWorkspace(entry)

    fun exportArtifactToSafTree(artifact: WorkspaceArtifactEntity, folder: PinnedFolderEntity) =
        safFilesController.exportArtifactToSafTree(artifact, folder)

    fun exportArtifactToUri(artifact: WorkspaceArtifactEntity, destinationUri: Uri) =
        safFilesController.exportArtifactToUri(artifact, destinationUri)

    fun selectTutorialProject(projectId: Long) = tutorialsController.selectTutorialProject(projectId)

    fun selectTutorialStep(stepId: Long) = tutorialsController.selectTutorialStep(stepId)

    fun createTutorialProject(
        title: String,
        targetAppName: String,
        captureIntervalMs: Long = TutorialProjectEntity.DEFAULT_CAPTURE_INTERVAL_MS,
    ) = tutorialsController.createTutorialProject(title, targetAppName, captureIntervalMs)

    fun updateTutorialProjectMeta(
        project: TutorialProjectEntity,
        title: String,
        targetAppName: String,
        captureIntervalMs: Long = project.captureIntervalMs,
    ) = tutorialsController.updateTutorialProjectMeta(project, title, targetAppName, captureIntervalMs)

    fun setTutorialCaptureInterval(tutorialId: Long?, intervalMs: Long) =
        tutorialsController.setTutorialCaptureInterval(tutorialId, intervalMs)

    fun deleteTutorialProject(project: TutorialProjectEntity) =
        tutorialsController.deleteTutorialProject(project)

    fun importTutorialScreenshots(tutorialId: Long, uris: List<Uri>) =
        tutorialsController.importTutorialScreenshots(tutorialId, uris)

    fun addWorkspaceArtifactToTutorial(tutorialId: Long, artifact: WorkspaceArtifactEntity) =
        tutorialsController.addWorkspaceArtifactToTutorial(tutorialId, artifact)

    suspend fun saveCameraStreamFrameStep(
        tutorialId: Long,
        bitmap: android.graphics.Bitmap,
        note: String,
        outputFormat: com.example.core.camera.FrameOutputFormat = com.example.core.camera.FrameOutputFormat.PNG,
    ): TutorialStepEntity? =
        tutorialsController.saveCameraStreamFrameStep(tutorialId, bitmap, note, outputFormat)

    suspend fun saveVideoFrameStep(
        tutorialId: Long,
        bitmap: android.graphics.Bitmap,
        timestampMs: Long,
        videoName: String,
        outputFormat: com.example.core.camera.FrameOutputFormat = com.example.core.camera.FrameOutputFormat.PNG,
    ): TutorialStepEntity? =
        tutorialsController.saveVideoFrameStep(tutorialId, bitmap, timestampMs, videoName, outputFormat)

    fun recordInputSourceHandoff(sourceLabel: String, actionLabel: String, artifactName: String) =
        tutorialsController.recordInputSourceHandoff(sourceLabel, actionLabel, artifactName)

    fun importTutorialSafImages(tutorialId: Long, uris: List<Uri>) =
        tutorialsController.importTutorialSafImages(tutorialId, uris)

    fun pasteClipboardImageIntoTutorial(context: Context, tutorialId: Long) =
        tutorialsController.pasteClipboardImageIntoTutorial(context, tutorialId)

    fun addTitleCardToTutorial(
        tutorialId: Long,
        headline: String,
        body: String,
        badgeLabel: String,
        style: com.example.capture.TitleCardStyle,
    ) = tutorialsController.addTitleCardToTutorial(tutorialId, headline, body, badgeLabel, style)

    fun emitTutorialSnackbar(text: String) = tutorialsController.emitTutorialSnackbar(text)

    fun saveTutorialStep(
        step: TutorialStepEntity,
        stepTitle: String,
        actionInstruction: String,
        isIncluded: Boolean,
        focusRect: NormalizedFocusRect? = NormalizedFocusRect.fromStep(step),
    ) = tutorialsController.saveTutorialStep(step, stepTitle, actionInstruction, isIncluded, focusRect)

    fun updateTutorialStepFocus(
        step: TutorialStepEntity,
        focusRect: NormalizedFocusRect?,
    ) = tutorialsController.updateTutorialStepFocus(step, focusRect)

    fun openSlideshow() = tutorialsController.openSlideshow()

    fun closeSlideshow() = tutorialsController.closeSlideshow()

    fun updatePdfExportOptions(options: TutorialPdfExportOptions) =
        tutorialsController.updatePdfExportOptions(options)

    fun exportTutorialSlideshow(
        project: TutorialProjectEntity,
        options: TutorialPdfExportOptions? = null,
    ) {
        if (options != null) {
            tutorialsController.exportTutorialSlideshow(project, options)
        } else {
            tutorialsController.exportTutorialSlideshow(project)
        }
    }

    fun clearExportResult() = tutorialsController.clearExportResult()

    fun runTutorialPatchBenchmark(project: TutorialProjectEntity) =
        tutorialsController.runTutorialPatchBenchmark(project)

    fun closePatchBenchmarkDialog() = tutorialsController.closePatchBenchmarkDialog()

    fun openLastPatchBenchmark() = tutorialsController.openLastPatchBenchmark()

    fun applyBenchmarkWinnerEncoding(encoding: com.example.data.export.RepoAssetEncoding) =
        tutorialsController.applyBenchmarkWinnerEncoding(encoding)

    fun exportPatchBenchmarkReport(format: String) =
        tutorialsController.exportPatchBenchmarkReport(format)

    fun moveTutorialStep(tutorialId: Long, stepId: Long, delta: Int) =
        tutorialsController.moveTutorialStep(tutorialId, stepId, delta)

    fun deleteTutorialStep(step: TutorialStepEntity) = tutorialsController.deleteTutorialStep(step)

    fun handoffOpenTutorialStepInFiles(step: TutorialStepEntity) =
        tutorialsController.handoffOpenTutorialStepInFiles(step)

    fun handoffCapturePhotosForTutorials() = tutorialsController.handoffCapturePhotosForTutorials()

    fun handleIncomingIntent(intent: Intent?) = tutorialsController.handleIncomingIntent(intent)

    fun setCaptureConsentMode(mode: CaptureConsentMode) = tutorialsController.setCaptureConsentMode(mode)

    fun setSmartCaptureConfig(config: SmartCaptureConfig) =
        tutorialsController.setSmartCaptureConfig(config)

    fun setTutorialSearchQuery(query: String) = tutorialsController.setTutorialSearchQuery(query)

    fun clearTutorialTriageReport() = tutorialsController.clearTutorialTriageReport()

    fun runTutorialTriage(tutorialId: Long) = tutorialsController.runTutorialTriage(tutorialId)

    fun excludeTutorialSteps(tutorialId: Long, stepIds: List<Long>) =
        tutorialsController.excludeTutorialSteps(tutorialId, stepIds)

    fun undoLastBulkExclude(tutorialId: Long) = tutorialsController.undoLastBulkExclude(tutorialId)

    fun restoreAllExcludedSteps(tutorialId: Long) =
        tutorialsController.restoreAllExcludedSteps(tutorialId)

    fun purgeExcludedSteps(tutorialId: Long) = tutorialsController.purgeExcludedSteps(tutorialId)

    fun applyAutoFocusFromTriage(
        tutorialId: Long,
        suggestions: Map<Long, NormalizedFocusRect>,
    ) = tutorialsController.applyAutoFocusFromTriage(tutorialId, suggestions)

    fun computeAutoFocusForStep(step: TutorialStepEntity) =
        tutorialsController.computeAutoFocusForStep(step)

    fun scanOcrForStep(
        step: TutorialStepEntity,
        onFinished: ((com.example.capture.OcrExtractionResult) -> Unit)? = null,
    ) = tutorialsController.scanOcrForStep(step, onFinished)

    fun indexOcrForProject(tutorialId: Long) = tutorialsController.indexOcrForProject(tutorialId)

    fun redactSensitiveTextOnStep(
        step: TutorialStepEntity,
        style: RedactionStyle = RedactionStyle.PIXELATE,
    ) = tutorialsController.redactSensitiveTextOnStep(step, style)

    fun createScreenCaptureConsentIntent(context: Context, mode: CaptureConsentMode): Intent =
        tutorialsController.createScreenCaptureConsentIntent(context, mode)

    fun startLiveCaptureWithResult(
        resultCode: Int,
        data: Intent?,
        preferredTutorialId: Long?,
        consentMode: CaptureConsentMode,
    ) = tutorialsController.startLiveCaptureWithResult(resultCode, data, preferredTutorialId, consentMode)

    fun snapLiveCaptureNow() = tutorialsController.snapLiveCaptureNow()

    fun togglePauseLiveCapture() = tutorialsController.togglePauseLiveCapture()

    fun stopLiveCapture() = tutorialsController.stopLiveCapture()

    fun requestAddQuickSettingsTile(context: Context) =
        tutorialsController.requestAddQuickSettingsTile(context)

    fun scanTutorialPdfRepo(folderFilterUri: String? = uiState.value.tutorials.repoFolderFilterUri) =
        tutorialsController.scanTutorialPdfRepo(folderFilterUri)

    fun inspectPdfFromUri(
        uri: Uri,
        mode: PdfExtractionMode = PdfExtractionMode.SMART_HYBRID,
        navigateToTutorials: Boolean = false,
    ) = tutorialsController.inspectPdfFromUri(uri, mode, navigateToTutorials)

    fun inspectPdfFromWorkspaceArtifact(
        artifact: WorkspaceArtifactEntity,
        mode: PdfExtractionMode = PdfExtractionMode.SMART_HYBRID,
        navigateToTutorials: Boolean = true,
    ) = tutorialsController.inspectPdfFromWorkspaceArtifact(artifact, mode, navigateToTutorials)

    fun inspectPdfFromRepoEntry(entry: PdfRepoEntry) =
        tutorialsController.inspectPdfFromRepoEntry(entry)

    fun reextractPdfWithMode(newMode: PdfExtractionMode) =
        tutorialsController.reextractPdfWithMode(newMode)

    fun commitPdfImport(
        inspection: PdfImportInspection,
        selectedItemIds: Set<String>,
        targetTitle: String,
        targetAppName: String,
        resolution: PdfImportConflictResolution,
    ) = tutorialsController.commitPdfImport(
        inspection,
        selectedItemIds,
        targetTitle,
        targetAppName,
        resolution,
    )

    fun dismissPdfImportInspection() = tutorialsController.dismissPdfImportInspection()

    fun exportProjectById(projectId: Long) = tutorialsController.exportProjectById(projectId)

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

private data class ShellSnapshot(
    val currentMiniApp: MiniAppId,
    val darkThemeOverride: Boolean?,
    val profile: UserProfileState,
    val lastCapturedArtifact: WorkspaceArtifactEntity?,
    val latestQrDetection: QrDetectionState?,
    val recentHandoffs: List<HandoffEventEntity>,
)

private data class WorkspaceFilterSnapshot(
    val workspaceFolders: List<String>,
    val activeTargetFolder: String,
    val selectedFolderFilter: String?,
    val artifactFilter: ArtifactFilter,
    val searchQuery: String,
)

private data class WorkspaceSelectionSnapshot(
    val artifacts: List<WorkspaceArtifactEntity>,
    val selectedArtifactId: Long?,
    val selectedArtifactText: String,
    val isEditingText: Boolean,
    val fileSourceMode: FileSourceMode,
)

private data class WorkspaceSnapshot(
    val filter: WorkspaceFilterSnapshot,
    val selection: WorkspaceSelectionSnapshot,
    val editedRecipeKeys: Set<String>,
)

private data class OperationsSnapshot(
    val archive: com.example.ui.files.ArchiveUiState,
    val batch: com.example.ui.editor.BatchOperationsUiState,
    val imageCacheBustToken: Long,
)

private data class FeatureStatesSnapshot(
    val tutorials: TutorialUiState,
    val updater: UpdaterUiState,
    val remoteServers: RemoteServersUiState,
)
