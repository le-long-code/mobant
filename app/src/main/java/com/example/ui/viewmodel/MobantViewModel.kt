package com.example.ui.viewmodel

import android.app.Application
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.capture.CaptureConsentMode
import com.example.capture.OcrExtractionResult
import com.example.capture.RedactionStyle
import com.example.capture.SmartCaptureConfig
import com.example.capture.TitleCardStyle
import com.example.core.camera.CameraStreamSettings
import com.example.core.camera.FrameOutputFormat
import com.example.core.camera.VideoQualityOption
import com.example.core.di.AppContainer
import com.example.core.miniapp.HandoffRouter
import com.example.core.miniapp.MiniAppId
import com.example.core.profile.ProfileFeatureGroup
import com.example.core.profile.ProfileFeatureKey
import com.example.core.profile.UserProfileLevel
import com.example.core.session.ActiveSessionState
import com.example.core.session.LocalUserSummary
import com.example.core.session.SessionManager
import com.example.core.session.WorkspaceAction
import com.example.core.session.WorkspaceMemberSummary
import com.example.core.session.WorkspaceRole
import com.example.core.session.WorkspaceSummary
import com.example.data.export.PdfExtractionMode
import com.example.data.export.PdfImportConflictResolution
import com.example.data.export.PdfImportInspection
import com.example.data.export.PdfRepoEntry
import com.example.data.export.RepoAssetEncoding
import com.example.data.export.TutorialPdfExportOptions
import com.example.data.image.BatchEditConfig
import com.example.data.local.PinnedFolderEntity
import com.example.data.local.TutorialProjectEntity
import com.example.data.local.TutorialStepEntity
import com.example.data.local.WorkspaceArtifactEntity
import com.example.data.repository.BrowserRepository
import com.example.data.repository.McpRepository
import com.example.data.repository.MobantRepository
import com.example.data.repository.TutorialRepository
import com.example.data.storage.SafEntry
import com.example.ui.browser.BrowserController
import com.example.ui.editor.BatchImageOperationsController
import com.example.ui.editor.ImageEditorController
import com.example.ui.files.ArchiveOperationsController
import com.example.ui.files.SafFilesController
import com.example.ui.mcp.McpServersController
import com.example.ui.pdfeditor.PdfEditorController
import com.example.ui.remote.RemoteServersController
import com.example.ui.texteditor.TextEditorController
import com.example.ui.tutorials.NormalizedFocusRect
import com.example.ui.tutorials.TutorialsController
import com.example.ui.updater.GitHubReleaseItem
import com.example.ui.updater.UpdaterController
import java.io.File
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Top-level ViewModel orchestrating Mobant's mini-app controllers, UI state composition,
 * navigation/profile preferences, and delegated workspace, camera/QR, and handoff workflows.
 */
class MobantViewModel(application: Application) : AndroidViewModel(application) {

    val appContainer: AppContainer = AppContainer.get(application)
    val sessionManager: SessionManager = appContainer.sessionManager
    val repository: MobantRepository = appContainer.mobantRepository
    val tutorialRepository: TutorialRepository = appContainer.tutorialRepository
    val browserRepository: BrowserRepository = appContainer.browserRepository
    val mcpRepository: McpRepository = appContainer.mcpRepository

    private val _currentMiniApp = MutableStateFlow(MiniAppId.HUB)
    private val _focusedSettingsGroup = MutableStateFlow<ProfileFeatureGroup?>(null)

    private val _messages = MutableSharedFlow<UiMessage>(extraBufferCapacity = 8)
    val messages: SharedFlow<UiMessage> = _messages.asSharedFlow()

    private val graph: MobantViewModelGraph = MobantViewModelGraph(
        application = application,
        scope = viewModelScope,
        repository = repository,
        tutorialRepository = tutorialRepository,
        browserRepository = browserRepository,
        mcpRepository = mcpRepository,
        sessionManager = sessionManager,
        navigateTo = { target -> _currentMiniApp.value = target },
        emitMessage = { _messages.tryEmit(it) },
        activeTargetFolderProvider = { uiState.value.activeTargetFolder },
        artifactsProvider = { uiState.value.artifacts },
        pinnedFoldersProvider = { uiState.value.pinnedFolders },
        isTextReadable = ::isTextReadable,
    )

    private val workspaceDelegate: MobantWorkspaceDelegate get() = graph.workspaceDelegate
    private val cameraCaptureDelegate: MobantCameraCaptureDelegate get() = graph.cameraCaptureDelegate
    private val updaterController: UpdaterController get() = graph.updaterController
    val imageEditorController: ImageEditorController get() = graph.imageEditorController
    val pdfEditorController: PdfEditorController get() = graph.pdfEditorController
    val textEditorController: TextEditorController get() = graph.textEditorController
    val handoffRouter: HandoffRouter get() = graph.handoffRouter
    val remoteServersController: RemoteServersController get() = graph.remoteServersController
    val mcpServersController: McpServersController get() = graph.mcpServersController
    val papiHostHubController: com.example.ui.papihost.PapiHostHubController get() = graph.papiHostHubController
    val browserController: BrowserController get() = graph.browserController
    val safFilesController: SafFilesController get() = graph.safFilesController
    val tutorialsController: TutorialsController get() = graph.tutorialsController
    val archiveController: ArchiveOperationsController get() = graph.archiveController
    val batchImageController: BatchImageOperationsController get() = graph.batchImageController
    private val handoffCoordinator: MobantHandoffCoordinator get() = graph.handoffCoordinator
    private val sessionDelegate: MobantSessionDelegate by lazy {
        MobantSessionDelegate(
            application = application,
            scope = viewModelScope,
            sessionManager = sessionManager,
            repository = repository,
            workspaceDelegate = workspaceDelegate,
            onWorkspaceFoldersRefreshed = { folders ->
                textEditorController.updateAvailableWorkspaceFolders(folders)
            },
            emitMessage = { _messages.tryEmit(it) },
        )
    }

    val sessionState: StateFlow<ActiveSessionState> get() = sessionDelegate.sessionState
    val localUsers: StateFlow<List<LocalUserSummary>> get() = sessionDelegate.localUsers
    val allWorkspaces: StateFlow<List<WorkspaceSummary>> get() = sessionDelegate.allWorkspaces
    val accessibleWorkspaces: StateFlow<List<WorkspaceSummary>> get() = sessionDelegate.accessibleWorkspaces

    val videoQualityPreference: StateFlow<VideoQualityOption> =
        repository.videoQualityPreference.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = VideoQualityOption.FHD,
        )

    val cameraStreamSettingsPreference: StateFlow<CameraStreamSettings> =
        repository.cameraStreamSettingsPreference.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = CameraStreamSettings(),
        )

    private val profileWithFocusFlow = combine(
        repository.userProfileState,
        _focusedSettingsGroup,
    ) { profile, focusedGroup ->
        profile.copy(focusedSettingsGroup = focusedGroup)
    }

    private val shellSnapshotFlow = combine(
        _currentMiniApp,
        repository.darkThemePreference,
        profileWithFocusFlow,
        cameraCaptureDelegate.captureSnapshotFlow,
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
        mcpServersController.state,
        papiHostHubController.state,
    ) { tutorials, updater, remote, mcp, papiHost ->
        FeatureStatesSnapshot(
            tutorials = tutorials,
            updater = updater,
            remoteServers = remote,
            mcpServers = mcp,
            papiHostHub = papiHost,
        )
    }

    val uiState: StateFlow<MobantUiState> = combine(
        shellSnapshotFlow,
        workspaceDelegate.workspaceSnapshotFlow,
        safFilesController.uiState,
        operationsSnapshotFlow,
        featureStatesSnapshotFlow,
    ) { shell, ws, saf, ops, features ->
        composeMobantUiState(shell, ws, saf, ops, features)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = MobantUiState(),
    )

    init {
        viewModelScope.launch {
            sessionDelegate.initialize()
            val folders = workspaceDelegate.initializeWorkspace()
            textEditorController.updateAvailableWorkspaceFolders(folders)
        }
        viewModelScope.launch {
            workspaceDelegate.workspaceFolders.collect { folders ->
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

    // --- Navigation, Profile & Theme ---

    fun navigateTo(miniAppId: MiniAppId) {
        _currentMiniApp.value = miniAppId
        if (miniAppId != MiniAppId.PROFILE_SETTINGS) _focusedSettingsGroup.value = null
        if (miniAppId != MiniAppId.HUB && miniAppId != MiniAppId.PROFILE_SETTINGS) {
            viewModelScope.launch { repository.incrementMiniAppLaunchCount(miniAppId) }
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
        viewModelScope.launch { repository.setProfileOverride(key, enabled) }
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
        viewModelScope.launch { repository.setSortMiniAppsByUsage(enabled) }
    }

    fun togglePinnedMiniApp(id: MiniAppId) {
        viewModelScope.launch { repository.togglePinnedMiniApp(id) }
    }

    fun clearFocusedSettingsGroup() { _focusedSettingsGroup.value = null }

    fun toggleDarkTheme(dark: Boolean?) {
        viewModelScope.launch { repository.setDarkThemeOverride(dark) }
    }

    fun setVideoQuality(option: VideoQualityOption) {
        viewModelScope.launch { repository.setVideoQuality(option) }
    }

    fun setCameraStreamSettings(settings: CameraStreamSettings) {
        viewModelScope.launch { repository.setCameraStreamSettings(settings) }
    }

    fun emitSnackbarMessage(text: String) { _messages.tryEmit(UiMessage.Snackbar(text)) }
    fun showNotice(message: String) { _messages.tryEmit(UiMessage.Snackbar(message)) }

    // --- Updater ---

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

    // --- Workspace ---

    fun setCameraTargetFolder(folderName: String) = workspaceDelegate.setCameraTargetFolder(folderName)
    fun setWorkspaceFolderFilter(folderName: String?) = workspaceDelegate.setWorkspaceFolderFilter(folderName)
    fun setArtifactFilter(filter: ArtifactFilter) = workspaceDelegate.setArtifactFilter(filter)
    fun setSearchQuery(query: String) = workspaceDelegate.setSearchQuery(query)
    fun selectWorkspaceArtifact(artifact: WorkspaceArtifactEntity) = workspaceDelegate.selectWorkspaceArtifact(artifact)
    fun setEditingText(editing: Boolean) = workspaceDelegate.setEditingText(editing)
    fun saveEditedArtifactText(artifact: WorkspaceArtifactEntity, updatedContent: String) {
        if (!sessionDelegate.checkPermissionOrNotify(WorkspaceAction.WRITE_CONTENT)) return
        workspaceDelegate.saveEditedArtifactText(artifact, updatedContent)
    }
    fun createFolder(name: String) {
        if (!sessionDelegate.checkPermissionOrNotify(WorkspaceAction.WRITE_CONTENT)) return
        workspaceDelegate.createFolder(name)
    }
    fun createTextDocument(folderName: String, fileName: String, content: String) {
        if (!sessionDelegate.checkPermissionOrNotify(WorkspaceAction.WRITE_CONTENT)) return
        workspaceDelegate.createTextDocument(folderName, fileName, content)
    }
    fun importMediaUris(uris: List<Uri>, folderName: String) {
        if (!sessionDelegate.checkPermissionOrNotify(WorkspaceAction.WRITE_CONTENT)) return
        workspaceDelegate.importMediaUris(uris, folderName)
    }
    fun renameArtifact(artifact: WorkspaceArtifactEntity, newName: String) {
        if (!sessionDelegate.checkPermissionOrNotify(WorkspaceAction.WRITE_CONTENT)) return
        workspaceDelegate.renameArtifact(artifact, newName)
    }
    fun deleteArtifact(artifact: WorkspaceArtifactEntity) {
        if (!sessionDelegate.checkPermissionOrNotify(WorkspaceAction.DELETE_CONTENT)) return
        workspaceDelegate.deleteArtifact(artifact)
    }

    // --- Local Multi-User & Multi-Workspace Sessions ---

    fun observeWorkspaceMembers(workspaceId: Long) = sessionDelegate.observeWorkspaceMembers(workspaceId)
    fun recordSessionActivity() = sessionDelegate.recordSessionActivity()
    fun checkAutoLockIfIdle() = sessionDelegate.checkAutoLockIfIdle()
    fun lockSession() = sessionDelegate.lockSession()
    fun unlockWithPin(pin: String, onResult: (String?) -> Unit = {}) = sessionDelegate.unlockWithPin(pin, onResult)
    fun unlockViaBiometric() = sessionDelegate.unlockViaBiometric()
    fun switchUser(userId: Long, pin: String? = null, onResult: (String?) -> Unit = {}) =
        sessionDelegate.switchUser(userId, pin, onResult)
    fun switchWorkspace(workspaceId: Long) = sessionDelegate.switchWorkspace(workspaceId)
    fun createLocalUser(
        displayName: String,
        avatarColorKey: String,
        defaultTier: UserProfileLevel,
        pin: String?,
        biometricEnabled: Boolean,
        autoLockMinutes: Int,
        grantDefaultWorkspaceRole: WorkspaceRole = WorkspaceRole.EDITOR,
        onComplete: (String?) -> Unit = {},
    ) = sessionDelegate.createLocalUser(
        displayName = displayName,
        avatarColorKey = avatarColorKey,
        defaultTier = defaultTier,
        pin = pin,
        biometricEnabled = biometricEnabled,
        autoLockMinutes = autoLockMinutes,
        grantDefaultWorkspaceRole = grantDefaultWorkspaceRole,
        onComplete = onComplete,
    )
    fun updateUserLock(
        userId: Long,
        newPin: String?,
        biometricEnabled: Boolean,
        autoLockMinutes: Int,
        onComplete: (String?) -> Unit = {},
    ) = sessionDelegate.updateUserLock(userId, newPin, biometricEnabled, autoLockMinutes, onComplete)
    fun createWorkspace(
        name: String,
        accentColorKey: String,
        switchImmediately: Boolean = true,
        onComplete: (String?) -> Unit = {},
    ) = sessionDelegate.createWorkspace(name, accentColorKey, switchImmediately, onComplete)
    fun renameWorkspace(
        workspaceId: Long,
        newName: String,
        newAccentColorKey: String,
        onComplete: (String?) -> Unit = {},
    ) = sessionDelegate.renameWorkspace(workspaceId, newName, newAccentColorKey, onComplete)
    fun assignMemberRole(workspaceId: Long, targetUserId: Long, newRole: WorkspaceRole) =
        sessionDelegate.assignMemberRole(workspaceId, targetUserId, newRole)
    fun removeMember(workspaceId: Long, targetUserId: Long) =
        sessionDelegate.removeMember(workspaceId, targetUserId)
    fun deleteWorkspace(workspace: WorkspaceSummary) = sessionDelegate.deleteWorkspace(workspace)
    fun copyArtifactToWorkspace(artifact: WorkspaceArtifactEntity, targetWorkspace: WorkspaceSummary) =
        sessionDelegate.copyArtifactToWorkspace(artifact, targetWorkspace)
    fun moveArtifactToWorkspace(artifact: WorkspaceArtifactEntity, targetWorkspace: WorkspaceSummary) =
        sessionDelegate.moveArtifactToWorkspace(artifact, targetWorkspace)

    // --- Cross-Mini-App Handoffs ---

    fun handoffCaptureIntoFolder(folderName: String) = handoffCoordinator.handoffCaptureIntoFolder(folderName)
    fun handoffOpenArtifactInFiles(artifact: WorkspaceArtifactEntity, fromMiniApp: String = "Camera") =
        handoffCoordinator.handoffOpenArtifactInFiles(artifact, fromMiniApp)
    fun handoffOpenArtifactById(artifactId: Long, folderName: String) =
        handoffCoordinator.handoffOpenArtifactById(artifactId, folderName)
    fun handoffEditWorkspaceImage(artifact: WorkspaceArtifactEntity, fromMiniApp: String) =
        handoffCoordinator.handoffEditWorkspaceImage(artifact, fromMiniApp)
    fun handoffEditTutorialStepImage(step: TutorialStepEntity, fromMiniApp: String = "Tutorials") =
        handoffCoordinator.handoffEditTutorialStepImage(step, fromMiniApp)
    fun handoffEditSafImage(entry: SafEntry, fromMiniApp: String = "Tablet Storage") =
        handoffCoordinator.handoffEditSafImage(entry, fromMiniApp)
    fun handoffEditBitmapInEditor(bitmap: Bitmap, label: String, fromMiniApp: String) =
        handoffCoordinator.handoffEditBitmapInEditor(bitmap, label, fromMiniApp)
    fun handoffEditWorkspacePdf(artifact: WorkspaceArtifactEntity, fromMiniApp: String) =
        handoffCoordinator.handoffEditWorkspacePdf(artifact, fromMiniApp)
    fun handoffInspectWorkspacePdf(artifact: WorkspaceArtifactEntity, fromMiniApp: String, openFormatLab: Boolean = false) =
        handoffCoordinator.handoffInspectWorkspacePdf(artifact, fromMiniApp, openFormatLab)
    fun handoffEditSafPdf(uri: Uri, fromMiniApp: String = "Tablet Storage", openFormatLab: Boolean = false) =
        handoffCoordinator.handoffEditSafPdf(uri, fromMiniApp, openFormatLab)
    fun handoffEditWorkspaceText(artifact: WorkspaceArtifactEntity, fromMiniApp: String = "File Manager") =
        handoffCoordinator.handoffEditWorkspaceText(artifact, fromMiniApp)
    fun handoffEditSafText(uri: Uri, fromMiniApp: String = "Tablet Storage") =
        handoffCoordinator.handoffEditSafText(uri, fromMiniApp)
    fun handoffSendArtifactToServer(artifact: WorkspaceArtifactEntity, fromMiniApp: String) =
        handoffCoordinator.handoffSendArtifactToServer(artifact, fromMiniApp)
    fun handoffSendArtifactToMcp(artifact: WorkspaceArtifactEntity, fromMiniApp: String = "File Manager") =
        handoffCoordinator.handoffSendArtifactToMcp(artifact, fromMiniApp)
    fun handoffSendTextToMcp(displayName: String, content: String, mimeType: String? = null, fromMiniApp: String = "Text Studio") =
        handoffCoordinator.handoffSendTextToMcp(displayName, content, mimeType, fromMiniApp)
    fun handoffSendQrToMcp(rawValue: String, fromMiniApp: String = "Camera QR") =
        handoffCoordinator.handoffSendQrToMcp(rawValue, fromMiniApp)
    fun handoffComposeMcpEmail(subject: String = "", body: String = "", fromMiniApp: String = "MOBANT") =
        handoffCoordinator.handoffComposeMcpEmail(subject, body, fromMiniApp)
    fun handoffEmailArtifactViaMcp(artifact: WorkspaceArtifactEntity, fromMiniApp: String = "File Manager") =
        handoffCoordinator.handoffEmailArtifactViaMcp(artifact, fromMiniApp)
    fun handoffOpenDownloadedRemoteArtifact(artifactId: Long, folderName: String, mimeType: String?) =
        handoffCoordinator.handoffOpenDownloadedRemoteArtifact(artifactId, folderName, mimeType)
    fun handoffOpenUrlInBrowser(url: String, fromMiniApp: String = "MOBANT") =
        handoffCoordinator.handoffOpenUrlInBrowser(url, fromMiniApp)

    // --- Archive & Batch Image ---

    fun unzipWorkspaceArtifact(artifact: WorkspaceArtifactEntity, password: String? = null) =
        archiveController.unzipWorkspaceArtifact(artifact, password)
    fun unzipWorkspaceArtifactToSafFolder(artifact: WorkspaceArtifactEntity, destinationTreeUri: Uri, password: String? = null) =
        archiveController.unzipWorkspaceArtifactToSafFolder(artifact, destinationTreeUri, password)
    fun unzipSafEntryIntoCurrentFolder(entry: SafEntry) {
        val currentFolderUri = safFilesController.currentFolderUriOrNull() ?: return
        archiveController.unzipUriToSafFolder(Uri.parse(entry.uriString), entry.name, Uri.parse(currentFolderUri))
    }
    fun unzipUriToSafFolder(zipUri: Uri, archiveName: String, destinationTreeUri: Uri, password: String? = null) =
        archiveController.unzipUriToSafFolder(zipUri, archiveName, destinationTreeUri, password)
    fun unzipUriToWorkspace(zipUri: Uri, archiveName: String, targetFolderName: String? = null, password: String? = null) =
        archiveController.unzipUriToWorkspace(zipUri, archiveName, targetFolderName, password)
    fun submitArchivePassword(password: String) = archiveController.submitArchivePassword(password)
    fun dismissArchivePasswordRequest() = archiveController.dismissArchivePasswordRequest()
    fun runBatchImageEdit(
        artifacts: List<WorkspaceArtifactEntity>,
        config: BatchEditConfig,
        fromMiniApp: String = "Image Editor",
        onComplete: (() -> Unit)? = null,
    ) = batchImageController.runBatchImageEdit(artifacts, config, fromMiniApp, onComplete)

    // --- Camera & QR ---

    suspend fun allocatePhotoFile(): Pair<File, String> = cameraCaptureDelegate.allocatePhotoFile()
    suspend fun allocateVideoFile(): Pair<File, String> = cameraCaptureDelegate.allocateVideoFile()
    fun onPhotoSaved(file: File, folderName: String) = cameraCaptureDelegate.onPhotoSaved(file, folderName)
    fun onVideoSaved(file: File, folderName: String, hasAudio: Boolean) = cameraCaptureDelegate.onVideoSaved(file, folderName, hasAudio)
    fun onQrDecoded(rawValue: String) = cameraCaptureDelegate.onQrDecoded(rawValue)
    fun clearQrDetection() = cameraCaptureDelegate.clearQrDetection()
    fun saveLatestQrToWorkspace(openAfterSave: Boolean = false) = cameraCaptureDelegate.saveLatestQrToWorkspace(openAfterSave)

    // --- SAF Files ---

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

    // --- Tutorials ---

    fun selectTutorialProject(projectId: Long) = tutorialsController.selectTutorialProject(projectId)
    fun selectTutorialStep(stepId: Long) = tutorialsController.selectTutorialStep(stepId)
    fun createTutorialProject(title: String, targetAppName: String, captureIntervalMs: Long = TutorialProjectEntity.DEFAULT_CAPTURE_INTERVAL_MS) =
        tutorialsController.createTutorialProject(title, targetAppName, captureIntervalMs)
    fun updateTutorialProjectMeta(project: TutorialProjectEntity, title: String, targetAppName: String, captureIntervalMs: Long = project.captureIntervalMs) =
        tutorialsController.updateTutorialProjectMeta(project, title, targetAppName, captureIntervalMs)
    fun setTutorialCaptureInterval(tutorialId: Long?, intervalMs: Long) =
        tutorialsController.setTutorialCaptureInterval(tutorialId, intervalMs)
    fun deleteTutorialProject(project: TutorialProjectEntity) = tutorialsController.deleteTutorialProject(project)
    fun importTutorialScreenshots(tutorialId: Long, uris: List<Uri>) = tutorialsController.importTutorialScreenshots(tutorialId, uris)
    fun addWorkspaceArtifactToTutorial(tutorialId: Long, artifact: WorkspaceArtifactEntity) =
        tutorialsController.addWorkspaceArtifactToTutorial(tutorialId, artifact)
    suspend fun saveCameraStreamFrameStep(
        tutorialId: Long,
        bitmap: Bitmap,
        note: String,
        outputFormat: FrameOutputFormat = FrameOutputFormat.PNG,
    ): TutorialStepEntity? = tutorialsController.saveCameraStreamFrameStep(tutorialId, bitmap, note, outputFormat)
    suspend fun saveVideoFrameStep(
        tutorialId: Long,
        bitmap: Bitmap,
        timestampMs: Long,
        videoName: String,
        outputFormat: FrameOutputFormat = FrameOutputFormat.PNG,
    ): TutorialStepEntity? = tutorialsController.saveVideoFrameStep(tutorialId, bitmap, timestampMs, videoName, outputFormat)
    fun recordInputSourceHandoff(sourceLabel: String, actionLabel: String, artifactName: String) =
        tutorialsController.recordInputSourceHandoff(sourceLabel, actionLabel, artifactName)
    fun importTutorialSafImages(tutorialId: Long, uris: List<Uri>) = tutorialsController.importTutorialSafImages(tutorialId, uris)
    fun pasteClipboardImageIntoTutorial(context: Context, tutorialId: Long) = tutorialsController.pasteClipboardImageIntoTutorial(context, tutorialId)
    fun addTitleCardToTutorial(
        tutorialId: Long,
        headline: String,
        body: String,
        badgeLabel: String,
        style: TitleCardStyle,
        outlineLevel: Int = 0,
        isDivider: Boolean = false,
    ) = tutorialsController.addTitleCardToTutorial(tutorialId, headline, body, badgeLabel, style, outlineLevel, isDivider)
    fun emitTutorialSnackbar(text: String) = tutorialsController.emitTutorialSnackbar(text)
    fun saveTutorialStep(
        step: TutorialStepEntity,
        stepTitle: String,
        actionInstruction: String,
        isIncluded: Boolean,
        focusRect: NormalizedFocusRect? = NormalizedFocusRect.fromStep(step),
        level: Int = step.level,
        outlineLevel: Int = step.outlineLevel,
        isDivider: Boolean = step.isDivider,
        spatialDx: Int = step.spatialDx,
        spatialDy: Int = step.spatialDy,
        spatialDz: Int = step.spatialDz,
    ) = tutorialsController.saveTutorialStep(
        step,
        stepTitle,
        actionInstruction,
        isIncluded,
        focusRect,
        level,
        outlineLevel,
        isDivider,
        spatialDx,
        spatialDy,
        spatialDz,
    )
    fun updateTutorialStepFocus(step: TutorialStepEntity, focusRect: NormalizedFocusRect?) =
        tutorialsController.updateTutorialStepFocus(step, focusRect)
    fun updateTutorialStepOutline(step: TutorialStepEntity, outlineLevel: Int, isDivider: Boolean = step.isDivider) =
        tutorialsController.updateTutorialStepOutline(step, outlineLevel, isDivider)
    fun updateTutorialStepSpatial(step: TutorialStepEntity, dx: Int, dy: Int, dz: Int, touchParentProject: Boolean = true) =
        tutorialsController.updateTutorialStepSpatial(step, dx, dy, dz, touchParentProject)
    fun resetProjectSpatialOffsets(tutorialId: Long) =
        tutorialsController.resetProjectSpatialOffsets(tutorialId)
    fun toggleHeadingCollapsed(stepUid: String) = tutorialsController.toggleHeadingCollapsed(stepUid)
    fun expandAllHeadings() = tutorialsController.expandAllHeadings()
    fun collapseAllHeadings(steps: List<TutorialStepEntity>) = tutorialsController.collapseAllHeadings(steps)
    fun setOutlineScopeHeading(stepUid: String?) = tutorialsController.setOutlineScopeHeading(stepUid)
    fun setOutlineFlatMatchesOnly(flatOnly: Boolean) = tutorialsController.setOutlineFlatMatchesOnly(flatOnly)
    fun openSlideshow() = tutorialsController.openSlideshow()
    fun openSlideshowIn3D() = tutorialsController.openSlideshowIn3D()
    fun closeSlideshow() = tutorialsController.closeSlideshow()
    fun updatePdfExportOptions(options: TutorialPdfExportOptions) = tutorialsController.updatePdfExportOptions(options)
    fun exportTutorialSlideshow(project: TutorialProjectEntity, options: TutorialPdfExportOptions? = null) {
        if (options != null) tutorialsController.exportTutorialSlideshow(project, options)
        else tutorialsController.exportTutorialSlideshow(project)
    }
    fun clearExportResult() = tutorialsController.clearExportResult()
    fun runTutorialPatchBenchmark(project: TutorialProjectEntity) = tutorialsController.runTutorialPatchBenchmark(project)
    fun closePatchBenchmarkDialog() = tutorialsController.closePatchBenchmarkDialog()
    fun openLastPatchBenchmark() = tutorialsController.openLastPatchBenchmark()
    fun applyBenchmarkWinnerEncoding(encoding: RepoAssetEncoding) = tutorialsController.applyBenchmarkWinnerEncoding(encoding)
    fun exportPatchBenchmarkReport(format: String) = tutorialsController.exportPatchBenchmarkReport(format)
    fun moveTutorialStep(tutorialId: Long, stepId: Long, delta: Int) = tutorialsController.moveTutorialStep(tutorialId, stepId, delta)
    fun moveTutorialStepSubtree(tutorialId: Long, stepId: Long, delta: Int) =
        tutorialsController.moveTutorialStepSubtree(tutorialId, stepId, delta)
    fun deleteTutorialStep(step: TutorialStepEntity) = tutorialsController.deleteTutorialStep(step)
    fun deleteTutorialHeadingKeepSlides(step: TutorialStepEntity) =
        tutorialsController.deleteTutorialHeadingKeepSlides(step)
    fun deleteTutorialSubtree(step: TutorialStepEntity) = tutorialsController.deleteTutorialSubtree(step)
    fun toggleSlideReviewLayer(layer: com.example.ui.viewmodel.SlideMapLayer) =
        tutorialsController.toggleSlideReviewLayer(layer)
    fun setSlideReviewLayerVisible(layer: com.example.ui.viewmodel.SlideMapLayer, visible: Boolean) =
        tutorialsController.setSlideReviewLayerVisible(layer, visible)
    fun selectActiveSlideReviewLayer(layer: com.example.ui.viewmodel.SlideMapLayer) =
        tutorialsController.selectActiveSlideReviewLayer(layer)
    fun setSlideReviewDimBackdrop(dimmed: Boolean) =
        tutorialsController.setSlideReviewDimBackdrop(dimmed)
    fun setSlideReviewAllLayersVisible(visible: Boolean) =
        tutorialsController.setSlideReviewAllLayersVisible(visible)
    fun setTutorialSubtreeIncluded(tutorialId: Long, rootStepId: Long, isIncluded: Boolean) =
        tutorialsController.setTutorialSubtreeIncluded(tutorialId, rootStepId, isIncluded)
    fun shiftTutorialSubtreeOutlineLevel(tutorialId: Long, rootStepId: Long, delta: Int) =
        tutorialsController.shiftTutorialSubtreeOutlineLevel(tutorialId, rootStepId, delta)
    fun handoffOpenTutorialStepInFiles(step: TutorialStepEntity) = tutorialsController.handoffOpenTutorialStepInFiles(step)
    fun handoffCapturePhotosForTutorials() = tutorialsController.handoffCapturePhotosForTutorials()
    fun handleIncomingIntent(intent: Intent?) {
        if (mcpServersController.handleOAuthRedirect(intent)) return
        tutorialsController.handleIncomingIntent(intent)
    }
    fun setCaptureConsentMode(mode: CaptureConsentMode) = tutorialsController.setCaptureConsentMode(mode)
    fun setSmartCaptureConfig(config: SmartCaptureConfig) = tutorialsController.setSmartCaptureConfig(config)
    fun setTutorialSearchQuery(query: String) = tutorialsController.setTutorialSearchQuery(query)
    fun setTutorialLevelFilterRange(minLevel: Int, maxLevel: Int) =
        tutorialsController.setTutorialLevelFilterRange(minLevel, maxLevel)
    fun clearTutorialTriageReport() = tutorialsController.clearTutorialTriageReport()
    fun runTutorialTriage(tutorialId: Long) = tutorialsController.runTutorialTriage(tutorialId)
    fun excludeTutorialSteps(tutorialId: Long, stepIds: List<Long>) = tutorialsController.excludeTutorialSteps(tutorialId, stepIds)
    fun undoLastBulkExclude(tutorialId: Long) = tutorialsController.undoLastBulkExclude(tutorialId)
    fun restoreAllExcludedSteps(tutorialId: Long) = tutorialsController.restoreAllExcludedSteps(tutorialId)
    fun purgeExcludedSteps(tutorialId: Long) = tutorialsController.purgeExcludedSteps(tutorialId)
    fun applyAutoFocusFromTriage(tutorialId: Long, suggestions: Map<Long, NormalizedFocusRect>) =
        tutorialsController.applyAutoFocusFromTriage(tutorialId, suggestions)
    fun computeAutoFocusForStep(step: TutorialStepEntity) = tutorialsController.computeAutoFocusForStep(step)
    fun scanOcrForStep(step: TutorialStepEntity, onFinished: ((OcrExtractionResult) -> Unit)? = null) =
        tutorialsController.scanOcrForStep(step, onFinished)
    fun indexOcrForProject(tutorialId: Long) = tutorialsController.indexOcrForProject(tutorialId)
    fun detectSafeZonesForProject(
        tutorialId: Long,
        overwriteExisting: Boolean = false,
        overwriteManual: Boolean = false,
    ) = tutorialsController.detectSafeZonesForProject(tutorialId, overwriteExisting, overwriteManual)
    fun cancelSafeZoneBatch() = tutorialsController.cancelSafeZoneBatch()
    fun clearSafeZoneSummary() = tutorialsController.clearSafeZoneSummary()
    fun detectSafeZoneForStep(step: TutorialStepEntity) = tutorialsController.detectSafeZoneForStep(step)
    fun cropBordersForProject(tutorialId: Long) = tutorialsController.cropBordersForProject(tutorialId)
    fun cropBordersForStep(step: TutorialStepEntity) = tutorialsController.cropBordersForStep(step)
    fun updateTutorialStepSafeZone(
        step: TutorialStepEntity,
        safeZone: NormalizedFocusRect?,
        extraSafeZones: List<NormalizedFocusRect>? = null,
        filterOverlaps: Boolean = (extraSafeZones == null),
    ) = tutorialsController.updateTutorialStepSafeZone(step, safeZone, extraSafeZones, filterOverlaps)
    fun updateTutorialStepLevel(step: TutorialStepEntity, level: Int) =
        tutorialsController.updateTutorialStepLevel(step, level)
    fun redactSensitiveTextOnStep(step: TutorialStepEntity, style: RedactionStyle = RedactionStyle.PIXELATE) =
        tutorialsController.redactSensitiveTextOnStep(step, style)
    fun updateCutoutConfig(config: com.example.capture.SubjectCutoutConfig) =
        tutorialsController.updateCutoutConfig(config)
    fun detectCutoutsForStep(step: TutorialStepEntity, forceRerunMlKit: Boolean = false) =
        tutorialsController.detectCutoutsForStep(step, forceRerunMlKit)
    fun detectCutoutsForProject(tutorialId: Long, overwriteExisting: Boolean = false) =
        tutorialsController.detectCutoutsForProject(tutorialId, overwriteExisting)
    fun cancelCutoutBatch() = tutorialsController.cancelCutoutBatch()
    fun clearCutoutSummary() = tutorialsController.clearCutoutSummary()
    fun restoreRejectedCutoutCandidate(step: TutorialStepEntity, rawIndex: Int) =
        tutorialsController.restoreRejectedCutoutCandidate(step, rawIndex)
    fun renameCutout(step: TutorialStepEntity, cutoutId: String, newLabel: String) =
        tutorialsController.renameCutout(step, cutoutId, newLabel)
    fun applyCutoutBrushStroke(
        step: TutorialStepEntity,
        cutoutId: String,
        strokePoints: List<com.example.capture.CutoutPoint>,
        brushRadiusNorm: Float,
        isErase: Boolean,
    ) = tutorialsController.applyCutoutBrushStroke(step, cutoutId, strokePoints, brushRadiusNorm, isErase)
    fun undoCutoutEdit(step: TutorialStepEntity) = tutorialsController.undoCutoutEdit(step)
    fun redoCutoutEdit(step: TutorialStepEntity) = tutorialsController.redoCutoutEdit(step)
    fun removeCutoutFromStep(step: TutorialStepEntity, cutoutId: String) =
        tutorialsController.removeCutoutFromStep(step, cutoutId)
    fun clearCutoutsForStep(step: TutorialStepEntity) =
        tutorialsController.clearCutoutsForStep(step)
    fun quickExportSubjectCutoutsZip(project: TutorialProjectEntity) =
        tutorialsController.quickExportSubjectCutoutsZip(project)
    fun createScreenCaptureConsentIntent(context: Context, mode: CaptureConsentMode): Intent =
        tutorialsController.createScreenCaptureConsentIntent(context, mode)
    fun startLiveCaptureWithResult(resultCode: Int, data: Intent?, preferredTutorialId: Long?, consentMode: CaptureConsentMode) =
        tutorialsController.startLiveCaptureWithResult(resultCode, data, preferredTutorialId, consentMode)
    fun snapLiveCaptureNow() = tutorialsController.snapLiveCaptureNow()
    fun togglePauseLiveCapture() = tutorialsController.togglePauseLiveCapture()
    fun stopLiveCapture() = tutorialsController.stopLiveCapture()
    fun requestAddQuickSettingsTile(context: Context) = tutorialsController.requestAddQuickSettingsTile(context)
    fun scanTutorialPdfRepo(folderFilterUri: String? = uiState.value.tutorials.repoFolderFilterUri) =
        tutorialsController.scanTutorialPdfRepo(folderFilterUri)
    fun inspectPdfFromUri(uri: Uri, mode: PdfExtractionMode = PdfExtractionMode.SMART_HYBRID, navigateToTutorials: Boolean = false) =
        tutorialsController.inspectPdfFromUri(uri, mode, navigateToTutorials)
    fun inspectPdfFromWorkspaceArtifact(artifact: WorkspaceArtifactEntity, mode: PdfExtractionMode = PdfExtractionMode.SMART_HYBRID, navigateToTutorials: Boolean = true) =
        tutorialsController.inspectPdfFromWorkspaceArtifact(artifact, mode, navigateToTutorials)
    fun inspectPdfFromRepoEntry(entry: PdfRepoEntry) = tutorialsController.inspectPdfFromRepoEntry(entry)
    fun reextractPdfWithMode(newMode: PdfExtractionMode) = tutorialsController.reextractPdfWithMode(newMode)
    fun commitPdfImport(
        inspection: PdfImportInspection,
        selectedItemIds: Set<String>,
        targetTitle: String,
        targetAppName: String,
        resolution: PdfImportConflictResolution,
    ) = tutorialsController.commitPdfImport(inspection, selectedItemIds, targetTitle, targetAppName, resolution)
    fun dismissPdfImportInspection() = tutorialsController.dismissPdfImportInspection()
    fun exportProjectById(projectId: Long) = tutorialsController.exportProjectById(projectId)

    companion object {
        fun isTextReadable(mimeType: String, name: String): Boolean =
            isMobantTextReadable(mimeType, name)
    }
}
