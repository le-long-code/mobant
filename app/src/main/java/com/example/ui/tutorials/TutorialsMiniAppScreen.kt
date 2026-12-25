package com.example.ui.tutorials

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.capture.TutorialCaptureController
import com.example.core.designsystem.MobantBreakpoints
import com.example.core.miniapp.ArtifactKind
import com.example.core.profile.ProfileFeatureGroup
import com.example.data.local.TutorialProjectEntity
import com.example.data.storage.ContentUriUtils
import com.example.ui.viewmodel.MobantUiState
import com.example.ui.viewmodel.MobantViewModel
import com.example.ui.viewmodel.TutorialWorkspaceMode

@Composable
fun TutorialsMiniAppScreen(
    uiState: MobantUiState,
    viewModel: MobantViewModel,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val tutorialState = uiState.tutorials
    val selectedProject = tutorialState.selectedProject
    val steps = tutorialState.selectedProjectSteps
    val liveCapture = tutorialState.liveCapture
    val pendingTileCapture by TutorialCaptureController.pendingTileCaptureRequest.collectAsStateWithLifecycle()

    var showCreateDialog by remember { mutableStateOf(false) }
    var editingProject by remember { mutableStateOf<TutorialProjectEntity?>(null) }
    var showWorkspacePicker by remember { mutableStateOf(false) }
    var showWorkspaceVideoPicker by remember { mutableStateOf(false) }
    var showInputSourcesDialog by remember { mutableStateOf(false) }
    var showCameraStreamCapture by remember { mutableStateOf(false) }
    var showTitleCardComposer by remember { mutableStateOf(false) }
    var pendingVideoExtractor by remember { mutableStateOf<Pair<Uri, String>?>(null) }
    var showExportOptionsDialog by remember { mutableStateOf(false) }
    var showTriageDialog by remember { mutableStateOf(false) }
    var showRepoDialog by remember { mutableStateOf(false) }
    var compactShowingDetail by rememberSaveable { mutableStateOf(false) }
    var filmstripCollapsed by rememberSaveable { mutableStateOf(false) }
    var workspaceMode by rememberSaveable {
        mutableStateOf(
            if (liveCapture.isActive) TutorialWorkspaceMode.RECORD else TutorialWorkspaceMode.EDIT,
        )
    }
    var prevLiveCaptureActive by rememberSaveable { mutableStateOf(liveCapture.isActive) }

    val videoArtifacts = remember(uiState.artifacts) {
        uiState.artifacts.filter {
            it.kind == ArtifactKind.VIDEO.name || it.mimeType.startsWith("video/")
        }
    }

    val screenshotPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 20),
    ) { uris ->
        val project = selectedProject ?: return@rememberLauncherForActivityResult
        if (uris.isNotEmpty()) {
            viewModel.importTutorialScreenshots(project.id, uris)
        }
    }

    val videoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            val name = ContentUriUtils.queryDisplayName(context, uri) ?: "Selected Video"
            pendingVideoExtractor = uri to name
        }
    }

    val pdfDocumentPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            showRepoDialog = false
            viewModel.inspectPdfFromUri(uri, navigateToTutorials = false)
        }
    }

    val safDocumentPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        val project = selectedProject ?: return@rememberLauncherForActivityResult
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        val resolver = context.contentResolver
        val imageUris = mutableListOf<Uri>()
        var firstVideo: Pair<Uri, String>? = null
        var firstPdf: Uri? = null
        for (uri in uris) {
            val mime = resolver.getType(uri).orEmpty()
            val nameLower = ContentUriUtils.queryDisplayName(context, uri).orEmpty().lowercase()
            if ((mime.equals("application/pdf", ignoreCase = true) || nameLower.endsWith(".pdf")) && firstPdf == null) {
                firstPdf = uri
            } else if (mime.startsWith("video/") && firstVideo == null) {
                firstVideo = uri to (ContentUriUtils.queryDisplayName(context, uri) ?: "SAF Video")
            } else if (mime.startsWith("image/")) {
                imageUris.add(uri)
            }
        }
        if (imageUris.isNotEmpty()) {
            viewModel.importTutorialSafImages(project.id, imageUris)
        }
        if (firstPdf != null) {
            viewModel.inspectPdfFromUri(firstPdf, navigateToTutorials = false)
        } else if (firstVideo != null) {
            pendingVideoExtractor = firstVideo
        } else if (imageUris.isEmpty()) {
            viewModel.emitTutorialSnackbar("Select image, video, or PDF files from Documents.")
        }
    }

    val launchScreenshotPicker = {
        screenshotPicker.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
        )
    }

    val launchVideoPicker = {
        videoPicker.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly),
        )
    }

    val launchPdfPicker = {
        pdfDocumentPicker.launch(arrayOf("application/pdf"))
    }

    val launchSafPicker = {
        safDocumentPicker.launch(arrayOf("image/*", "video/*", "application/pdf"))
    }

    val openPdfRepo = {
        showRepoDialog = true
        viewModel.scanTutorialPdfRepo()
    }

    val mediaProjectionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        viewModel.startLiveCaptureWithResult(
            resultCode = result.resultCode,
            data = result.data,
            preferredTutorialId = selectedProject?.id,
            consentMode = liveCapture.consentMode,
        )
    }

    val launchMediaProjectionConsent = {
        val consentIntent = viewModel.createScreenCaptureConsentIntent(
            context = context,
            mode = liveCapture.consentMode,
        )
        mediaProjectionLauncher.launch(consentIntent)
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { _ ->
        launchMediaProjectionConsent()
    }

    val triggerLiveCaptureFlow = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            launchMediaProjectionConsent()
        }
    }

    LaunchedEffect(pendingTileCapture, liveCapture.isActive) {
        if (pendingTileCapture && !liveCapture.isActive) {
            if (TutorialCaptureController.consumeTileCaptureRequest()) {
                triggerLiveCaptureFlow()
            }
        }
    }

    val features = uiState.profile.features

    // Auto-switch to the dedicated Recording panel when a capture session starts,
    // while still letting the user manually switch to Edit during a session.
    LaunchedEffect(liveCapture.isActive, features.tutorialScreenCapture) {
        if (liveCapture.isActive && !prevLiveCaptureActive && features.tutorialScreenCapture) {
            workspaceMode = TutorialWorkspaceMode.RECORD
        }
        prevLiveCaptureActive = liveCapture.isActive
    }

    val effectiveMode = if (features.tutorialScreenCapture) workspaceMode else TutorialWorkspaceMode.EDIT

    if (selectedProject == null) {
        TutorialsEmptyZeroState(
            features = features,
            liveCapture = liveCapture,
            onIntervalChange = { ms -> viewModel.setTutorialCaptureInterval(null, ms) },
            onCreateProject = { showCreateDialog = true },
            onCapturePhotos = { viewModel.handoffCapturePhotosForTutorials() },
            onSelectConsentMode = viewModel::setCaptureConsentMode,
            onStartLiveCapture = triggerLiveCaptureFlow,
            onSnapNow = viewModel::snapLiveCaptureNow,
            onTogglePause = viewModel::togglePauseLiveCapture,
            onStopCapture = viewModel::stopLiveCapture,
            onPinQuickTile = { viewModel.requestAddQuickSettingsTile(context) },
            onSmartConfigChange = viewModel::setSmartCaptureConfig,
            onImportPdf = launchPdfPicker,
            onOpenPdfRepo = openPdfRepo,
            onCustomizeTools = { viewModel.openProfileSettings(ProfileFeatureGroup.TUTORIALS) },
            modifier = modifier,
        )
    } else {
        val renderFilmstripPane: @Composable (Boolean, Boolean, Modifier) -> Unit = { isSidebarPane, isSplit, paneModifier ->
            TutorialProjectAndFilmstripPane(
                features = features,
                projects = tutorialState.projects,
                selectedProject = selectedProject,
                steps = steps,
                selectedStepId = tutorialState.selectedStep?.id,
                cacheBustToken = uiState.imageCacheBustToken,
                isImporting = tutorialState.isImporting,
                isExporting = tutorialState.isExporting,
                isSidebar = isSidebarPane,
                isSplitPane = isSplit,
                viewModel = viewModel,
                onNewProject = { showCreateDialog = true },
                onEditProject = { editingProject = selectedProject },
                onImportScreenshots = launchScreenshotPicker,
                onOpenInputSources = { showInputSourcesDialog = true },
                onOpenCameraStream = { showCameraStreamCapture = true },
                onOpenVideoPicker = launchVideoPicker,
                onPasteClipboard = { viewModel.pasteClipboardImageIntoTutorial(context, selectedProject.id) },
                onOpenTitleCard = { showTitleCardComposer = true },
                onOpenWorkspacePicker = { showWorkspacePicker = true },
                onImportPdf = launchPdfPicker,
                onOpenPdfRepo = openPdfRepo,
                onPlaySlideshow = viewModel::openSlideshow,
                onOpenExportOptions = { showExportOptionsDialog = true },
                onOpenTriage = {
                    showTriageDialog = true
                    viewModel.runTutorialTriage(selectedProject.id)
                },
                searchQuery = tutorialState.stepSearchQuery,
                onSearchQueryChange = viewModel::setTutorialSearchQuery,
                levelFilterMin = tutorialState.levelFilterMin,
                levelFilterMax = tutorialState.levelFilterMax,
                onLevelFilterChange = viewModel::setTutorialLevelFilterRange,
                collapsedHeadingUids = tutorialState.collapsedHeadingUids,
                activeScopeHeadingUid = tutorialState.activeScopeHeadingUid,
                showFlatFilteredMatches = tutorialState.showFlatFilteredMatches,
                undoExcludedCount = tutorialState.lastExcludedStepIdsForUndo.size,
                onUndoBulkExclude = { viewModel.undoLastBulkExclude(selectedProject.id) },
                isIndexingOcr = tutorialState.isIndexingOcr,
                onStepSelected = { step ->
                    viewModel.selectTutorialStep(step.id)
                    compactShowingDetail = true
                },
                modifier = paneModifier,
            )
        }

        BoxWithConstraints(modifier = modifier.fillMaxSize()) {
            val isSplitPane = MobantBreakpoints.isSplitPane(maxWidth)
            val isSidebar = maxWidth < MobantBreakpoints.CompactSidebarMax
            val isSlideReviewFocused = effectiveMode == TutorialWorkspaceMode.EDIT &&
                tutorialState.selectedStep != null &&
                (isSplitPane || compactShowingDetail)
            val outerPadding = when {
                isSlideReviewFocused -> 4.dp
                isSidebar -> 6.dp
                isSplitPane -> 10.dp
                else -> 8.dp
            }

            if (effectiveMode == TutorialWorkspaceMode.EDIT && !isSplitPane && compactShowingDetail) {
                BackHandler { compactShowingDetail = false }
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(outerPadding),
                verticalArrangement = Arrangement.spacedBy(if (isSlideReviewFocused || isSidebar) 4.dp else 6.dp),
            ) {
                // Only show the standalone top mode bar when NOT actively reviewing a slide.
                // During slide review, Record is embedded inline inside the editor header row.
                if (features.tutorialScreenCapture && !isSlideReviewFocused) {
                    TutorialWorkspaceModeBar(
                        mode = effectiveMode,
                        liveCapture = liveCapture,
                        stepCount = steps.size,
                        isSidebar = isSidebar,
                        onSelectMode = { selected -> workspaceMode = selected },
                    )
                }

                if (effectiveMode == TutorialWorkspaceMode.EDIT && liveCapture.isActive && features.tutorialScreenCapture && !isSlideReviewFocused) {
                    LiveRecordingReturnBanner(
                        liveCapture = liveCapture,
                        stepCount = steps.size,
                        isSidebar = isSidebar,
                        onReturnToRecording = { workspaceMode = TutorialWorkspaceMode.RECORD },
                    )
                }

                Crossfade(
                    targetState = effectiveMode,
                    label = "tutorial_workspace_mode",
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                ) { activeMode ->
                    if (activeMode == TutorialWorkspaceMode.RECORD) {
                        TutorialRecordingPanel(
                            features = features,
                            selectedProject = selectedProject,
                            steps = steps,
                            liveCapture = liveCapture,
                            cacheBustToken = uiState.imageCacheBustToken,
                            resolveImageFile = viewModel.tutorialRepository.storageEngine::resolveFile,
                            onIntervalChange = { ms -> viewModel.setTutorialCaptureInterval(selectedProject.id, ms) },
                            onSelectConsentMode = viewModel::setCaptureConsentMode,
                            onStartCapture = triggerLiveCaptureFlow,
                            onSnapNow = viewModel::snapLiveCaptureNow,
                            onTogglePause = viewModel::togglePauseLiveCapture,
                            onStopCapture = viewModel::stopLiveCapture,
                            onPinQuickTile = { viewModel.requestAddQuickSettingsTile(context) },
                            onSmartConfigChange = viewModel::setSmartCaptureConfig,
                            onQuickDeleteStep = { step -> viewModel.deleteTutorialStep(step) },
                            onQuickToggleIncludeStep = { step ->
                                viewModel.saveTutorialStep(
                                    step = step,
                                    stepTitle = step.stepTitle,
                                    actionInstruction = step.actionInstruction,
                                    isIncluded = !step.isIncluded,
                                    focusRect = NormalizedFocusRect.fromStep(step),
                                )
                            },
                            onOpenInEdit = { step ->
                                viewModel.selectTutorialStep(step.id)
                                compactShowingDetail = true
                                workspaceMode = TutorialWorkspaceMode.EDIT
                            },
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else if (isSplitPane) {
                        val switchToRecordCallback = if (features.tutorialScreenCapture) {
                            { workspaceMode = TutorialWorkspaceMode.RECORD }
                        } else {
                            null
                        }
                        Row(
                            modifier = Modifier.fillMaxSize(),
                            horizontalArrangement = Arrangement.spacedBy(if (filmstripCollapsed) 0.dp else 8.dp),
                        ) {
                            if (!filmstripCollapsed) {
                                renderFilmstripPane(false, true, Modifier.weight(0.28f).fillMaxHeight())
                            }
                            TutorialStepEditorPane(
                                step = tutorialState.selectedStep,
                                totalSteps = steps.size,
                                viewModel = viewModel,
                                showBackButton = false,
                                onBack = {},
                                onPickMoreScreenshots = launchScreenshotPicker,
                                cacheBustToken = uiState.imageCacheBustToken,
                                showFilmstripToggle = true,
                                isFilmstripCollapsed = filmstripCollapsed,
                                onToggleFilmstrip = { filmstripCollapsed = !filmstripCollapsed },
                                liveCapture = liveCapture,
                                onSwitchToRecord = switchToRecordCallback,
                                onOpenFullscreenReview = viewModel::openSlideshow,
                                allSteps = steps,
                                modifier = Modifier
                                    .weight(if (filmstripCollapsed) 1f else 0.72f)
                                    .fillMaxHeight(),
                            )
                        }
                    } else if (compactShowingDetail && tutorialState.selectedStep != null) {
                        val switchToRecordCallback = if (features.tutorialScreenCapture) {
                            { workspaceMode = TutorialWorkspaceMode.RECORD }
                        } else {
                            null
                        }
                        TutorialStepEditorPane(
                            step = tutorialState.selectedStep,
                            totalSteps = steps.size,
                            viewModel = viewModel,
                            showBackButton = true,
                            onBack = { compactShowingDetail = false },
                            onPickMoreScreenshots = launchScreenshotPicker,
                            cacheBustToken = uiState.imageCacheBustToken,
                            liveCapture = liveCapture,
                            onSwitchToRecord = switchToRecordCallback,
                            onOpenFullscreenReview = viewModel::openSlideshow,
                            allSteps = steps,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        renderFilmstripPane(isSidebar, false, Modifier.fillMaxSize())
                    }
                }
            }
        }
    }

    TutorialsDialogsHost(
        context = context,
        uiState = uiState,
        viewModel = viewModel,
        selectedProject = selectedProject,
        steps = steps,
        videoArtifacts = videoArtifacts,
        showCreateDialog = showCreateDialog,
        onDismissCreateDialog = { showCreateDialog = false },
        editingProject = editingProject,
        onDismissEditingProject = { editingProject = null },
        showWorkspacePicker = showWorkspacePicker,
        onSetShowWorkspacePicker = { showWorkspacePicker = it },
        showWorkspaceVideoPicker = showWorkspaceVideoPicker,
        onSetShowWorkspaceVideoPicker = { showWorkspaceVideoPicker = it },
        showInputSourcesDialog = showInputSourcesDialog,
        onDismissInputSourcesDialog = { showInputSourcesDialog = false },
        showCameraStreamCapture = showCameraStreamCapture,
        onSetShowCameraStreamCapture = { showCameraStreamCapture = it },
        showTitleCardComposer = showTitleCardComposer,
        onSetShowTitleCardComposer = { showTitleCardComposer = it },
        pendingVideoExtractor = pendingVideoExtractor,
        onSetPendingVideoExtractor = { pendingVideoExtractor = it },
        showExportOptionsDialog = showExportOptionsDialog,
        onDismissExportOptionsDialog = { showExportOptionsDialog = false },
        showTriageDialog = showTriageDialog,
        onDismissTriageDialog = { showTriageDialog = false },
        showRepoDialog = showRepoDialog,
        onSetShowRepoDialog = { showRepoDialog = it },
        triggerLiveCaptureFlow = triggerLiveCaptureFlow,
        launchScreenshotPicker = launchScreenshotPicker,
        launchVideoPicker = launchVideoPicker,
        launchPdfPicker = launchPdfPicker,
        launchSafPicker = launchSafPicker,
    )
}
