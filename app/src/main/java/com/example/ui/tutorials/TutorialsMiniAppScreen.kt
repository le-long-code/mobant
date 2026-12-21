package com.example.ui.tutorials

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.AddCircleOutline
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.FilterAlt
import androidx.compose.material.icons.filled.FolderCopy
import androidx.compose.material.icons.filled.IosShare
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Title
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.capture.CaptureConsentMode
import com.example.capture.LiveCaptureState
import com.example.capture.LiveCaptureStatus
import com.example.capture.TutorialCaptureController
import com.example.capture.formatCaptureInterval
import com.example.core.designsystem.MobantBreakpoints
import com.example.core.miniapp.ArtifactKind
import com.example.core.profile.EffectiveProfileFeatures
import com.example.core.profile.ProfileFeatureGroup
import com.example.data.local.TutorialProjectEntity
import com.example.data.local.TutorialStepEntity
import com.example.ui.profile.ProfileUpgradeHintPill
import com.example.ui.viewmodel.MobantUiState
import com.example.ui.viewmodel.MobantViewModel
import com.example.ui.viewmodel.TutorialWorkspaceMode
import kotlinx.coroutines.launch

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
            val name = queryDisplayName(context, uri) ?: "Selected Video"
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
            val nameLower = queryDisplayName(context, uri).orEmpty().lowercase()
            if ((mime.equals("application/pdf", ignoreCase = true) || nameLower.endsWith(".pdf")) && firstPdf == null) {
                firstPdf = uri
            } else if (mime.startsWith("video/") && firstVideo == null) {
                firstVideo = uri to (queryDisplayName(context, uri) ?: "SAF Video")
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
        BoxWithConstraints(modifier = modifier.fillMaxSize()) {
            val isSplitPane = MobantBreakpoints.isSplitPane(maxWidth)
            val isSidebar = maxWidth < MobantBreakpoints.CompactSidebarMax
            val outerPadding = when {
                isSidebar -> 6.dp
                isSplitPane -> 16.dp
                else -> 12.dp
            }

            if (effectiveMode == TutorialWorkspaceMode.EDIT && !isSplitPane && compactShowingDetail) {
                BackHandler { compactShowingDetail = false }
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(outerPadding),
                verticalArrangement = Arrangement.spacedBy(if (isSidebar) 6.dp else 10.dp),
            ) {
                if (features.tutorialScreenCapture) {
                    TutorialWorkspaceModeBar(
                        mode = effectiveMode,
                        liveCapture = liveCapture,
                        stepCount = steps.size,
                        isSidebar = isSidebar,
                        onSelectMode = { selected -> workspaceMode = selected },
                    )
                }

                if (effectiveMode == TutorialWorkspaceMode.EDIT && liveCapture.isActive && features.tutorialScreenCapture) {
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
                        Row(
                            modifier = Modifier.fillMaxSize(),
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            TutorialProjectAndFilmstripPane(
                                features = features,
                                projects = tutorialState.projects,
                                selectedProject = selectedProject,
                                steps = steps,
                                selectedStepId = tutorialState.selectedStep?.id,
                                cacheBustToken = uiState.imageCacheBustToken,
                                isImporting = tutorialState.isImporting,
                                isExporting = tutorialState.isExporting,
                                isSidebar = false,
                                isSplitPane = true,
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
                                undoExcludedCount = tutorialState.lastExcludedStepIdsForUndo.size,
                                onUndoBulkExclude = { viewModel.undoLastBulkExclude(selectedProject.id) },
                                isIndexingOcr = tutorialState.isIndexingOcr,
                                onStepSelected = { step ->
                                    viewModel.selectTutorialStep(step.id)
                                    compactShowingDetail = true
                                },
                                modifier = Modifier
                                    .weight(0.44f)
                                    .fillMaxHeight(),
                            )

                            TutorialStepEditorPane(
                                step = tutorialState.selectedStep,
                                totalSteps = steps.size,
                                viewModel = viewModel,
                                showBackButton = false,
                                onBack = {},
                                onPickMoreScreenshots = launchScreenshotPicker,
                                cacheBustToken = uiState.imageCacheBustToken,
                                modifier = Modifier
                                    .weight(0.56f)
                                    .fillMaxHeight(),
                            )
                        }
                    } else if (compactShowingDetail && tutorialState.selectedStep != null) {
                        TutorialStepEditorPane(
                            step = tutorialState.selectedStep,
                            totalSteps = steps.size,
                            viewModel = viewModel,
                            showBackButton = true,
                            onBack = { compactShowingDetail = false },
                            onPickMoreScreenshots = launchScreenshotPicker,
                            cacheBustToken = uiState.imageCacheBustToken,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        TutorialProjectAndFilmstripPane(
                            features = features,
                            projects = tutorialState.projects,
                            selectedProject = selectedProject,
                            steps = steps,
                            selectedStepId = tutorialState.selectedStep?.id,
                            cacheBustToken = uiState.imageCacheBustToken,
                            isImporting = tutorialState.isImporting,
                            isExporting = tutorialState.isExporting,
                            isSidebar = isSidebar,
                            isSplitPane = false,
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
                            undoExcludedCount = tutorialState.lastExcludedStepIdsForUndo.size,
                            onUndoBulkExclude = { viewModel.undoLastBulkExclude(selectedProject.id) },
                            isIndexingOcr = tutorialState.isIndexingOcr,
                            onStepSelected = { step ->
                                viewModel.selectTutorialStep(step.id)
                                compactShowingDetail = true
                            },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        TutorialProjectFormDialog(
            dialogTitle = "New Tutorial Project",
            confirmLabel = "Create",
            initialTitle = "",
            initialTargetApp = "",
            initialIntervalMs = TutorialProjectEntity.DEFAULT_CAPTURE_INTERVAL_MS,
            onDismiss = { showCreateDialog = false },
            onConfirm = { title, target, intervalMs ->
                viewModel.createTutorialProject(title, target, intervalMs)
                showCreateDialog = false
            },
        )
    }

    editingProject?.let { project ->
        TutorialProjectFormDialog(
            dialogTitle = "Edit Tutorial Details",
            confirmLabel = "Save",
            initialTitle = project.title,
            initialTargetApp = project.targetAppName,
            initialIntervalMs = project.captureIntervalMs,
            onDismiss = { editingProject = null },
            onConfirm = { title, target, intervalMs ->
                viewModel.updateTutorialProjectMeta(project, title, target, intervalMs)
                editingProject = null
            },
        )
    }

    if (showWorkspacePicker && selectedProject != null) {
        val photoArtifacts = remember(uiState.artifacts) {
            uiState.artifacts.filter {
                it.kind == ArtifactKind.PHOTO.name || it.mimeType.startsWith("image/")
            }
        }
        WorkspacePhotoPickerDialog(
            photos = photoArtifacts,
            onDismiss = { showWorkspacePicker = false },
            onSelect = { artifact ->
                viewModel.addWorkspaceArtifactToTutorial(selectedProject.id, artifact)
                showWorkspacePicker = false
            },
            onCaptureNew = {
                showWorkspacePicker = false
                viewModel.handoffCapturePhotosForTutorials()
            },
        )
    }

    if (showInputSourcesDialog && selectedProject != null) {
        TutorialInputSourcesDialog(
            projectTitle = selectedProject.title,
            workspaceVideoCount = videoArtifacts.size,
            onDismiss = { showInputSourcesDialog = false },
            onSelectSource = { sourceType ->
                showInputSourcesDialog = false
                when (sourceType) {
                    TutorialInputSourceType.LIVE_SCREEN -> triggerLiveCaptureFlow()
                    TutorialInputSourceType.CAMERA_STREAM -> showCameraStreamCapture = true
                    TutorialInputSourceType.PICK_VIDEO -> launchVideoPicker()
                    TutorialInputSourceType.WORKSPACE_VIDEO -> showWorkspaceVideoPicker = true
                    TutorialInputSourceType.IMPORT_PHOTOS -> launchScreenshotPicker()
                    TutorialInputSourceType.WORKSPACE_PHOTO -> showWorkspacePicker = true
                    TutorialInputSourceType.CLIPBOARD_IMAGE ->
                        viewModel.pasteClipboardImageIntoTutorial(context, selectedProject.id)
                    TutorialInputSourceType.SAF_DOCUMENTS -> launchSafPicker()
                    TutorialInputSourceType.IMPORT_PDF -> launchPdfPicker()
                    TutorialInputSourceType.TITLE_CARD -> showTitleCardComposer = true
                }
            },
        )
    }

    if (showWorkspaceVideoPicker && selectedProject != null) {
        WorkspaceVideoPickerDialog(
            videos = videoArtifacts,
            onDismiss = { showWorkspaceVideoPicker = false },
            onSelect = { artifact ->
                showWorkspaceVideoPicker = false
                val file = viewModel.repository.storageEngine.resolveFile(artifact.relativePath)
                pendingVideoExtractor = Uri.fromFile(file) to artifact.name
            },
            onOpenCamera = {
                showWorkspaceVideoPicker = false
                viewModel.handoffCapturePhotosForTutorials()
            },
        )
    }

    if (showCameraStreamCapture && selectedProject != null) {
        val streamSettings by viewModel.cameraStreamSettingsPreference.collectAsStateWithLifecycle()
        CameraTutorialCaptureDialog(
            projectTitle = selectedProject.title,
            initialIntervalMs = selectedProject.captureIntervalMs,
            initialSettings = streamSettings,
            onSettingsChange = viewModel::setCameraStreamSettings,
            onSaveFrame = { bitmap, note, outputFormat ->
                viewModel.saveCameraStreamFrameStep(selectedProject.id, bitmap, note, outputFormat) != null
            },
            onDone = { count ->
                showCameraStreamCapture = false
                if (count > 0) {
                    viewModel.recordInputSourceHandoff(
                        sourceLabel = "Camera Stream",
                        actionLabel = "Captured $count video frame(s)",
                        artifactName = selectedProject.title,
                    )
                    viewModel.emitTutorialSnackbar("Added $count camera frame step(s)")
                }
            },
            onDismiss = { showCameraStreamCapture = false },
        )
    }

    pendingVideoExtractor?.let { (videoUri, videoName) ->
        if (selectedProject != null) {
            VideoFrameExtractorDialog(
                videoUri = videoUri,
                videoName = videoName,
                projectTitle = selectedProject.title,
                onSaveFrame = { bitmap, tsMs, outputFormat ->
                    viewModel.saveVideoFrameStep(selectedProject.id, bitmap, tsMs, videoName, outputFormat) != null
                },
                onDone = { count ->
                    pendingVideoExtractor = null
                    if (count > 0) {
                        viewModel.recordInputSourceHandoff(
                            sourceLabel = "Video Extractor",
                            actionLabel = "Extracted $count frame(s)",
                            artifactName = videoName,
                        )
                        viewModel.emitTutorialSnackbar("Extracted $count frame step(s) from $videoName")
                    }
                },
                onDismiss = { pendingVideoExtractor = null },
                onEditFrame = { bmp, tsMs ->
                    pendingVideoExtractor = null
                    viewModel.handoffEditBitmapInEditor(bmp, "frame_${tsMs}", "Video Extractor")
                },
            )
        }
    }

    if (showTitleCardComposer && selectedProject != null) {
        TitleCardComposerDialog(
            onDismiss = { showTitleCardComposer = false },
            onCreate = { headline, body, badgeLabel, style ->
                showTitleCardComposer = false
                viewModel.addTitleCardToTutorial(
                    tutorialId = selectedProject.id,
                    headline = headline,
                    body = body,
                    badgeLabel = badgeLabel,
                    style = style,
                )
            },
        )
    }

    if (showExportOptionsDialog && selectedProject != null) {
        val includedCount = remember(steps) { steps.count { it.isIncluded } }
        TutorialExportOptionsDialog(
            projectTitle = selectedProject.title,
            slideCount = includedCount,
            totalStepCount = steps.size,
            initialOptions = tutorialState.exportOptions,
            onDismiss = { showExportOptionsDialog = false },
            onRunBenchmark = {
                viewModel.runTutorialPatchBenchmark(selectedProject)
            },
            onConfirmExport = { chosenOptions ->
                showExportOptionsDialog = false
                viewModel.exportTutorialSlideshow(selectedProject, chosenOptions)
            },
        )
    }

    if (tutorialState.isBenchmarkDialogOpen) {
        TutorialPatchBenchmarkDialog(
            isBenchmarking = tutorialState.isBenchmarking,
            progressText = tutorialState.benchmarkProgressText,
            report = tutorialState.benchmarkReport,
            onExportJson = { viewModel.exportPatchBenchmarkReport("json") },
            onExportCsv = { viewModel.exportPatchBenchmarkReport("csv") },
            onApplyWinner = { winner -> viewModel.applyBenchmarkWinnerEncoding(winner) },
            onDismiss = viewModel::closePatchBenchmarkDialog,
        )
    }

    tutorialState.exportResult?.let { result ->
        TutorialExportReadyDialog(
            result = result,
            pinnedFolders = uiState.pinnedFolders,
            getShareUri = viewModel.repository.storageEngine::getShareUri,
            onExportArtifactToUri = { artifact, uri -> viewModel.exportArtifactToUri(artifact, uri) },
            onCopyAllToSaf = { artifacts, folder ->
                artifacts.forEach { artifact ->
                    viewModel.exportArtifactToSafTree(artifact, folder)
                }
            },
            onOpenInFiles = { artifact ->
                viewModel.clearExportResult()
                viewModel.handoffOpenArtifactInFiles(artifact, fromMiniApp = "Tutorials")
            },
            onInspectPdfLab = { pdfArtifact ->
                viewModel.clearExportResult()
                viewModel.handoffInspectWorkspacePdf(pdfArtifact, fromMiniApp = "Tutorials", openFormatLab = true)
            },
            onSendArtifactToServer = { artifact ->
                viewModel.clearExportResult()
                viewModel.handoffSendArtifactToServer(artifact, fromMiniApp = "Tutorials")
            },
            onDismiss = viewModel::clearExportResult,
        )
    }

    if (showTriageDialog && selectedProject != null) {
        TutorialTriageDialog(
            projectTitle = selectedProject.title,
            steps = steps,
            report = tutorialState.triageReport,
            isRunningTriage = tutorialState.isRunningTriage,
            triageProgressText = tutorialState.triageProgressText,
            isIndexingOcr = tutorialState.isIndexingOcr,
            ocrProgressText = tutorialState.ocrProgressText,
            resolveFile = viewModel.tutorialRepository.storageEngine::resolveFile,
            onRunTriage = { viewModel.runTutorialTriage(selectedProject.id) },
            onIndexOcr = { viewModel.indexOcrForProject(selectedProject.id) },
            onExcludeSelected = { ids -> viewModel.excludeTutorialSteps(selectedProject.id, ids) },
            onRestoreAllExcluded = { viewModel.restoreAllExcludedSteps(selectedProject.id) },
            onPurgeExcluded = { viewModel.purgeExcludedSteps(selectedProject.id) },
            onApplyAutoFocus = { map -> viewModel.applyAutoFocusFromTriage(selectedProject.id, map) },
            onDismiss = {
                showTriageDialog = false
                viewModel.clearTutorialTriageReport()
            },
        )
    }

    if (showRepoDialog) {
        TutorialPdfRepoDialog(
            entries = tutorialState.repoEntries,
            pinnedFolders = uiState.pinnedFolders,
            selectedFolderUri = tutorialState.repoFolderFilterUri,
            isScanning = tutorialState.isScanningRepo,
            scanError = tutorialState.repoScanError,
            onSelectFolder = { uri -> viewModel.scanTutorialPdfRepo(uri) },
            onRefresh = { viewModel.scanTutorialPdfRepo(tutorialState.repoFolderFilterUri) },
            onPickExternalPdf = launchPdfPicker,
            onInspectEntry = { entry ->
                showRepoDialog = false
                viewModel.inspectPdfFromRepoEntry(entry)
            },
            onExportMatchedProject = { projectId ->
                showRepoDialog = false
                viewModel.exportProjectById(projectId)
            },
            onDismiss = { showRepoDialog = false },
        )
    }

    if (tutorialState.isInspectingPdf && tutorialState.pdfImportInspection == null) {
        PdfInspectingProgressDialog(progressText = tutorialState.pdfImportProgressText)
    }

    tutorialState.pdfImportInspection?.let { inspection ->
        TutorialPdfImportPreviewDialog(
            inspection = inspection,
            isReextracting = tutorialState.isInspectingPdf,
            isCommitting = tutorialState.isCommittingPdfImport,
            onChangeExtractionMode = viewModel::reextractPdfWithMode,
            onCommitImport = { selectedIds, title, targetApp, resolution ->
                viewModel.commitPdfImport(
                    inspection = inspection,
                    selectedItemIds = selectedIds,
                    targetTitle = title,
                    targetAppName = targetApp,
                    resolution = resolution,
                )
            },
            onDismiss = viewModel::dismissPdfImportInspection,
        )
    }
}

@Composable
private fun TutorialsEmptyZeroState(
    features: EffectiveProfileFeatures,
    liveCapture: LiveCaptureState,
    onIntervalChange: (Long) -> Unit,
    onCreateProject: () -> Unit,
    onCapturePhotos: () -> Unit,
    onSelectConsentMode: (CaptureConsentMode) -> Unit,
    onStartLiveCapture: () -> Unit,
    onSnapNow: () -> Unit,
    onTogglePause: () -> Unit,
    onStopCapture: () -> Unit,
    onPinQuickTile: () -> Unit,
    onSmartConfigChange: (com.example.capture.SmartCaptureConfig) -> Unit,
    onImportPdf: () -> Unit,
    onOpenPdfRepo: () -> Unit,
    onCustomizeTools: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isSimplified = !features.tutorialScreenCapture && !features.tutorialAdvancedExport
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth(0.92f),
        ) {
            Column(
                modifier = Modifier.padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.AutoStories,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(48.dp),
                )
                Text("Tutorials", style = MaterialTheme.typography.headlineSmall)
                Text(
                    if (isSimplified) {
                        "Create a step-by-step guide from photos or camera shots, then present or export as PDF."
                    } else {
                        "Capture live screen walkthroughs, snap frames from a CameraX video stream, extract video frames, import photos/documents, paste clipboard images, or generate section title cards."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(
                        onClick = onCreateProject,
                        modifier = Modifier.testTag("tutorials_new_project_button"),
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("New Tutorial")
                    }
                    OutlinedButton(
                        onClick = onCapturePhotos,
                        modifier = Modifier.testTag("tutorials_capture_handoff_button"),
                    ) {
                        Icon(Icons.Filled.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Open Camera")
                    }
                }
                if (features.tutorialAdvancedExport) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        FilledTonalButton(
                            onClick = onOpenPdfRepo,
                            modifier = Modifier.testTag("tutorials_open_repo_zero_button"),
                        ) {
                            Icon(Icons.Filled.Verified, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("PDF Repo")
                        }
                        OutlinedButton(
                            onClick = onImportPdf,
                            modifier = Modifier.testTag("tutorials_import_pdf_zero_button"),
                        ) {
                            Icon(Icons.Filled.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Import PDF")
                        }
                    }
                }
            }
        }

        if (features.tutorialScreenCapture) {
            LiveCaptureControlCard(
                liveCapture = liveCapture,
                intervalMs = liveCapture.intervalMs,
                onIntervalChange = onIntervalChange,
                onSelectConsentMode = onSelectConsentMode,
                onStartCapture = onStartLiveCapture,
                onSnapNow = onSnapNow,
                onTogglePause = onTogglePause,
                onStopCapture = onStopCapture,
                onPinQuickTile = onPinQuickTile,
                onSmartConfigChange = onSmartConfigChange,
                allowSmartFilters = features.tutorialSmartCaptureFilters,
                modifier = Modifier.fillMaxWidth(0.92f),
            )
        } else {
            ProfileUpgradeHintPill(
                text = "Screen capture, OCR, and PDF import are hidden on this profile.",
                onAction = onCustomizeTools,
                modifier = Modifier.fillMaxWidth(0.92f),
            )
        }
    }
}

@Composable
private fun TutorialWorkspaceModeBar(
    mode: TutorialWorkspaceMode,
    liveCapture: LiveCaptureState,
    stepCount: Int,
    isSidebar: Boolean,
    onSelectMode: (TutorialWorkspaceMode) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("tutorial_mode_switcher"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TutorialModeSegment(
                selected = mode == TutorialWorkspaceMode.RECORD,
                label = if (liveCapture.isActive && isSidebar) {
                    "#$stepCount"
                } else {
                    stringResource(R.string.tutorial_mode_record)
                },
                icon = Icons.Filled.FiberManualRecord,
                iconTint = if (liveCapture.status == LiveCaptureStatus.CAPTURING) {
                    MaterialTheme.colorScheme.primary
                } else if (liveCapture.status == LiveCaptureStatus.PAUSED) {
                    MaterialTheme.colorScheme.tertiary
                } else if (mode == TutorialWorkspaceMode.RECORD) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                showBadge = liveCapture.isActive && !isSidebar,
                badgeText = "#$stepCount",
                onClick = { onSelectMode(TutorialWorkspaceMode.RECORD) },
                modifier = Modifier
                    .weight(1f)
                    .testTag("tutorial_mode_record_tab"),
            )
            TutorialModeSegment(
                selected = mode == TutorialWorkspaceMode.EDIT,
                label = stringResource(R.string.tutorial_mode_edit),
                icon = Icons.Filled.Edit,
                iconTint = if (mode == TutorialWorkspaceMode.EDIT) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                showBadge = false,
                badgeText = "",
                onClick = { onSelectMode(TutorialWorkspaceMode.EDIT) },
                modifier = Modifier
                    .weight(1f)
                    .testTag("tutorial_mode_edit_tab"),
            )
        }
    }
}

@Composable
private fun TutorialModeSegment(
    selected: Boolean,
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    iconTint: androidx.compose.ui.graphics.Color,
    showBadge: Boolean,
    badgeText: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(11.dp),
        color = if (selected) MaterialTheme.colorScheme.surface else androidx.compose.ui.graphics.Color.Transparent,
        border = if (selected) BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)) else null,
        tonalElevation = if (selected) 2.dp else 0.dp,
        modifier = modifier
            .minimumInteractiveComponentSize()
            .height(48.dp)
            .clip(RoundedCornerShape(11.dp))
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                ),
                color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (showBadge) {
                Spacer(Modifier.width(6.dp))
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                ) {
                    Text(
                        text = badgeText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun LiveRecordingReturnBanner(
    liveCapture: LiveCaptureState,
    stepCount: Int,
    isSidebar: Boolean,
    onReturnToRecording: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)),
        modifier = Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onReturnToRecording)
            .testTag("tutorial_return_to_recording_banner"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f),
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(
                            if (liveCapture.status == LiveCaptureStatus.PAUSED) {
                                MaterialTheme.colorScheme.tertiary
                            } else {
                                MaterialTheme.colorScheme.primary
                            },
                        ),
                )
                Text(
                    text = if (isSidebar) {
                        "${stringResource(R.string.tutorial_rec_badge)} #$stepCount"
                    } else {
                        stringResource(R.string.tutorial_recording_active_banner, stepCount)
                    },
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = stringResource(R.string.tutorial_mode_record),
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun TutorialProjectAndFilmstripPane(
    features: EffectiveProfileFeatures,
    projects: List<TutorialProjectEntity>,
    selectedProject: TutorialProjectEntity,
    steps: List<TutorialStepEntity>,
    selectedStepId: Long?,
    cacheBustToken: Long,
    isImporting: Boolean,
    isExporting: Boolean,
    isSidebar: Boolean,
    isSplitPane: Boolean,
    viewModel: MobantViewModel,
    onNewProject: () -> Unit,
    onEditProject: () -> Unit,
    onImportScreenshots: () -> Unit,
    onOpenInputSources: () -> Unit,
    onOpenCameraStream: () -> Unit,
    onOpenVideoPicker: () -> Unit,
    onPasteClipboard: () -> Unit,
    onOpenTitleCard: () -> Unit,
    onOpenWorkspacePicker: () -> Unit,
    onImportPdf: () -> Unit,
    onOpenPdfRepo: () -> Unit,
    onPlaySlideshow: () -> Unit,
    onOpenExportOptions: () -> Unit,
    onOpenTriage: () -> Unit,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    undoExcludedCount: Int,
    onUndoBulkExclude: () -> Unit,
    isIndexingOcr: Boolean,
    onStepSelected: (TutorialStepEntity) -> Unit,
    modifier: Modifier = Modifier,
) {
    val includedCount = remember(steps) { steps.count { it.isIncluded } }
    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()

    var newestFirst by remember { mutableStateOf(false) }
    var actionsExpanded by remember(isSidebar) { mutableStateOf(!isSidebar) }
    var showSearchField by remember(isSidebar) { mutableStateOf(!isSidebar) }
    var reorderMode by rememberSaveable(isSplitPane) { mutableStateOf(isSplitPane) }

    val filteredSteps = remember(steps, searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) {
            steps
        } else {
            steps.filter { step ->
                step.stepTitle.lowercase().contains(q) ||
                    step.actionInstruction.lowercase().contains(q) ||
                    step.ocrText.lowercase().contains(q)
            }
        }
    }

    val displayedSteps = remember(filteredSteps, newestFirst) {
        if (newestFirst) filteredSteps.asReversed() else filteredSteps
    }
    val latestStepId = remember(steps) { steps.lastOrNull()?.id }

    val isAwayFromLatest by remember(displayedSteps.size, newestFirst) {
        derivedStateOf {
            if (displayedSteps.isEmpty()) {
                false
            } else if (newestFirst) {
                listState.firstVisibleItemIndex > 0
            } else {
                val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                lastVisible < displayedSteps.lastIndex
            }
        }
    }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(if (isSidebar) 6.dp else 10.dp),
    ) {
        // Project Switcher Strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            projects.forEach { proj ->
                FilterChip(
                    selected = proj.id == selectedProject.id,
                    onClick = { viewModel.selectTutorialProject(proj.id) },
                    label = { Text(proj.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    modifier = Modifier.testTag("tutorial_project_chip_${proj.id}"),
                )
            }
            OutlinedButton(
                onClick = onNewProject,
                modifier = Modifier.testTag("tutorials_new_project_button"),
            ) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("New")
            }
            if (features.tutorialAdvancedExport) {
                FilledTonalButton(
                    onClick = onOpenPdfRepo,
                    modifier = Modifier.testTag("tutorials_open_repo_button"),
                ) {
                    Icon(Icons.Filled.Verified, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Repo")
                }
            }
        }

        // Compact & Collapsible Selected Project Header Card
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            shape = RoundedCornerShape(if (isSidebar) 14.dp else 16.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(if (isSidebar) 8.dp else 12.dp),
                verticalArrangement = Arrangement.spacedBy(if (isSidebar) 6.dp else 8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = selectedProject.title,
                            style = if (isSidebar) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (!isSidebar) {
                            val subtitle = buildString {
                                if (selectedProject.targetAppName.isNotBlank()) {
                                    append(selectedProject.targetAppName)
                                    append(" • ")
                                }
                                append("$includedCount/${steps.size} slide(s) • ")
                                append("v${selectedProject.revision} • ")
                                append("Timer ${formatCaptureInterval(selectedProject.captureIntervalMs)}")
                            }
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = { actionsExpanded = !actionsExpanded },
                            modifier = Modifier.testTag("tutorial_toggle_actions_button"),
                        ) {
                            Icon(
                                imageVector = if (actionsExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                contentDescription = if (actionsExpanded) "Collapse project actions" else "Expand project actions",
                            )
                        }
                        if (!isSidebar || actionsExpanded) {
                            IconButton(
                                onClick = onEditProject,
                                modifier = Modifier.testTag("tutorial_edit_project_button"),
                            ) {
                                Icon(Icons.Filled.Edit, contentDescription = "Edit tutorial details")
                            }
                            IconButton(
                                onClick = { viewModel.deleteTutorialProject(selectedProject) },
                                modifier = Modifier.testTag("tutorial_delete_project_button"),
                            ) {
                                Icon(
                                    Icons.Filled.DeleteOutline,
                                    contentDescription = "Delete tutorial project",
                                    tint = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                    }
                }

                AnimatedVisibility(visible = actionsExpanded) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (features.tutorialScreenCapture || features.tutorialVideoExtract || features.tutorialAdvancedExport) {
                                Button(
                                    onClick = onOpenInputSources,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("tutorial_add_source_button"),
                                ) {
                                    Icon(Icons.Filled.AddCircleOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Add Source", maxLines = 1)
                                }
                            }
                            OutlinedButton(
                                onClick = onImportScreenshots,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("tutorial_import_screenshots_button"),
                            ) {
                                Icon(Icons.Filled.PhotoLibrary, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Photos", maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = onOpenWorkspacePicker,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("tutorial_add_workspace_photo_button"),
                            ) {
                                Icon(Icons.Filled.FolderCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Workspace", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }

                        if (features.tutorialVideoExtract || features.tutorialAdvancedExport) {
                            // Quick Input Source Chips
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                if (features.tutorialVideoExtract) {
                                    FilterChip(
                                        selected = false,
                                        onClick = onOpenCameraStream,
                                        label = { Text("Camera Stream") },
                                        leadingIcon = {
                                            Icon(Icons.Filled.Videocam, contentDescription = null, modifier = Modifier.size(16.dp))
                                        },
                                        modifier = Modifier.testTag("tutorial_quick_camera_stream_chip"),
                                    )
                                    FilterChip(
                                        selected = false,
                                        onClick = onOpenVideoPicker,
                                        label = { Text("Video Frames") },
                                        leadingIcon = {
                                            Icon(Icons.Filled.Movie, contentDescription = null, modifier = Modifier.size(16.dp))
                                        },
                                        modifier = Modifier.testTag("tutorial_quick_video_chip"),
                                    )
                                }
                                if (features.tutorialAdvancedExport) {
                                    FilterChip(
                                        selected = false,
                                        onClick = onPasteClipboard,
                                        label = { Text("Clipboard") },
                                        leadingIcon = {
                                            Icon(Icons.Filled.ContentPaste, contentDescription = null, modifier = Modifier.size(16.dp))
                                        },
                                        modifier = Modifier.testTag("tutorial_quick_clipboard_chip"),
                                    )
                                    FilterChip(
                                        selected = false,
                                        onClick = onImportPdf,
                                        label = { Text("Import PDF") },
                                        leadingIcon = {
                                            Icon(Icons.Filled.PictureAsPdf, contentDescription = null, modifier = Modifier.size(16.dp))
                                        },
                                        modifier = Modifier.testTag("tutorial_quick_pdf_chip"),
                                    )
                                    FilterChip(
                                        selected = false,
                                        onClick = onOpenTitleCard,
                                        label = { Text("Title Card") },
                                        leadingIcon = {
                                            Icon(Icons.Filled.Title, contentDescription = null, modifier = Modifier.size(16.dp))
                                        },
                                        modifier = Modifier.testTag("tutorial_quick_title_card_chip"),
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FilledTonalButton(
                                onClick = onPlaySlideshow,
                                enabled = includedCount > 0,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("tutorial_play_slideshow_button"),
                            ) {
                                Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Play Slideshow", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            OutlinedButton(
                                onClick = onOpenExportOptions,
                                enabled = includedCount > 0 && !isExporting,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("tutorial_export_slideshow_button"),
                            ) {
                                Icon(Icons.Filled.IosShare, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(if (isExporting) "Exporting…" else "Export", maxLines = 1)
                            }
                        }
                    }
                }

                if (isImporting || isExporting) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
        }

        // Search OCR + titles + instructions & undo banner
        if (features.tutorialTriageAndOcr && steps.isNotEmpty() && (showSearchField || searchQuery.isNotBlank())) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchQueryChange,
                placeholder = {
                    Text(
                        if (isSidebar) "Search…" else "Search slide titles, notes, or OCR text…",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                singleLine = true,
                leadingIcon = {
                    Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                },
                trailingIcon = {
                    if (searchQuery.isNotEmpty() || isSidebar) {
                        IconButton(
                            onClick = {
                                if (searchQuery.isNotEmpty()) onSearchQueryChange("")
                                if (isSidebar) showSearchField = false
                            },
                            modifier = Modifier.testTag("tutorial_search_clear_button"),
                        ) {
                            Icon(Icons.Filled.Close, contentDescription = "Clear search", modifier = Modifier.size(18.dp))
                        }
                    }
                },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("tutorial_search_input"),
            )
        }

        if (undoExcludedCount > 0) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "$undoExcludedCount slide(s) excluded",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = onUndoBulkExclude,
                        modifier = Modifier.testTag("tutorial_undo_exclude_button"),
                    ) {
                        Text("Undo")
                    }
                }
            }
        }

        // Filmstrip Order, Reorder Toggle, Triage & Jump-to-Latest Toolbar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (searchQuery.isBlank()) {
                    if (isSidebar) "#${steps.size}" else "Slides (${steps.size})"
                } else {
                    "${displayedSteps.size}/${steps.size}"
                },
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(end = 2.dp),
            )
            if (isSidebar && features.tutorialTriageAndOcr && steps.isNotEmpty() && !showSearchField && searchQuery.isBlank()) {
                IconButton(
                    onClick = { showSearchField = true },
                    modifier = Modifier.testTag("tutorial_sidebar_search_toggle"),
                ) {
                    Icon(Icons.Filled.Search, contentDescription = "Search slides", modifier = Modifier.size(18.dp))
                }
            }
            if (steps.size > 1) {
                FilterChip(
                    selected = reorderMode,
                    onClick = { reorderMode = !reorderMode },
                    label = { Text(stringResource(R.string.tutorial_reorder_toggle)) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Filled.SwapVert,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                    },
                    modifier = Modifier.testTag("tutorial_reorder_toggle_chip"),
                )
            }
            if (features.tutorialTriageAndOcr) {
                FilterChip(
                    selected = false,
                    onClick = onOpenTriage,
                    enabled = steps.isNotEmpty(),
                    label = { Text(if (isIndexingOcr) "OCR…" else "Triage") },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Filled.FilterAlt,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                    },
                    modifier = Modifier.testTag("tutorial_open_triage_chip"),
                )
            }
            if (isAwayFromLatest && displayedSteps.isNotEmpty() && searchQuery.isBlank()) {
                TextButton(
                    onClick = {
                        coroutineScope.launch {
                            val targetIdx = if (newestFirst) 0 else displayedSteps.lastIndex
                            listState.animateScrollToItem(targetIdx)
                        }
                    },
                    modifier = Modifier.testTag("tutorial_jump_latest_button"),
                ) {
                    Text("Jump #${steps.size}")
                }
            }
            if (!isSidebar) {
                FilterChip(
                    selected = newestFirst,
                    onClick = { newestFirst = !newestFirst },
                    label = { Text(if (newestFirst) "Newest" else "Order") },
                    modifier = Modifier.testTag("tutorial_sort_order_chip"),
                )
            }
        }

        // Edit Mode Step Filmstrip (reordering arrows are opt-in on compact/sidebar widths)
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .testTag("tutorial_steps_lazy_column"),
            verticalArrangement = Arrangement.spacedBy(if (isSidebar) 6.dp else 8.dp),
            contentPadding = PaddingValues(bottom = 4.dp),
        ) {
            if (displayedSteps.isEmpty()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = if (isSidebar) {
                                "No steps yet. Switch to Record or add a source."
                            } else {
                                "No steps yet. Switch to Record mode for live screen capture, or tap 'Add Source' for Camera Stream, Video Frames, Photos, Clipboard, Documents, or Title Cards."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(14.dp),
                        )
                    }
                }
            } else {
                itemsIndexed(displayedSteps, key = { _, step -> step.id }) { _, step ->
                    val originalIndex = step.orderIndex
                    TutorialStepFilmstripRow(
                        step = step,
                        isSelected = step.id == selectedStepId,
                        isLatest = step.id == latestStepId && steps.size > 1,
                        canMoveUp = originalIndex > 0,
                        canMoveDown = originalIndex < steps.lastIndex,
                        showReorderButtons = reorderMode,
                        isSidebar = isSidebar,
                        imageFile = viewModel.tutorialRepository.storageEngine.resolveFile(step.imageRelativePath),
                        cacheBustToken = cacheBustToken,
                        onClick = { onStepSelected(step) },
                        onEditImage = { viewModel.handoffEditTutorialStepImage(step, fromMiniApp = "Tutorials") },
                        onMoveUp = { viewModel.moveTutorialStep(selectedProject.id, step.id, -1) },
                        onMoveDown = { viewModel.moveTutorialStep(selectedProject.id, step.id, +1) },
                    )
                }
            }
        }
    }
}

@Composable
private fun TutorialStepFilmstripRow(
    step: TutorialStepEntity,
    isSelected: Boolean,
    isLatest: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    showReorderButtons: Boolean,
    isSidebar: Boolean,
    imageFile: java.io.File,
    cacheBustToken: Long,
    onClick: () -> Unit,
    onEditImage: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
) {
    val context = LocalContext.current
    val thumbRequest = remember(imageFile, step.id, cacheBustToken) {
        ImageRequest.Builder(context)
            .data(imageFile)
            .memoryCacheKey("${imageFile.absolutePath}_${step.id}_$cacheBustToken")
            .diskCacheKey("${imageFile.absolutePath}_${step.id}_$cacheBustToken")
            .build()
    }
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (isSelected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
        } else {
            MaterialTheme.colorScheme.surface
        },
        border = BorderStroke(
            width = if (isSelected) 1.5.dp else 1.dp,
            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag("tutorial_step_row_${step.id}"),
    ) {
        Row(
            modifier = Modifier.padding(if (isSidebar) 8.dp else 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (isSidebar) 8.dp else 10.dp),
        ) {
            AsyncImage(
                model = thumbRequest,
                contentDescription = "Thumbnail for ${step.stepTitle}",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(if (isSidebar) 48.dp else 56.dp)
                    .clip(RoundedCornerShape(10.dp)),
            )

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "#${step.orderIndex + 1}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    if (isLatest) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer,
                        ) {
                            Text(
                                text = "LATEST",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                            )
                        }
                    }
                    if (NormalizedFocusRect.fromStep(step) != null) {
                        Icon(
                            imageVector = Icons.Filled.CenterFocusStrong,
                            contentDescription = "Spotlight set",
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                    if (!step.isIncluded) {
                        Text(
                            text = "HIDDEN",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (step.ocrStatus == "DONE" && step.ocrText.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
                        ) {
                            Text(
                                text = "OCR",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                            )
                        }
                    }
                }
                Text(
                    text = step.stepTitle,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!isSidebar) {
                    Text(
                        text = step.actionInstruction.ifBlank { "Tap to add action instruction" },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (showReorderButtons || (isSelected && !isSidebar)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (isSelected && !isSidebar) {
                        IconButton(
                            onClick = onEditImage,
                            modifier = Modifier.testTag("tutorial_step_edit_${step.id}"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.AutoFixHigh,
                                contentDescription = "Edit step image",
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                    if (showReorderButtons) {
                        IconButton(
                            onClick = onMoveUp,
                            enabled = canMoveUp,
                            modifier = Modifier.testTag("tutorial_step_up_${step.id}"),
                        ) {
                            Icon(Icons.Filled.ArrowUpward, contentDescription = "Move step up")
                        }
                        IconButton(
                            onClick = onMoveDown,
                            enabled = canMoveDown,
                            modifier = Modifier.testTag("tutorial_step_down_${step.id}"),
                        ) {
                            Icon(Icons.Filled.ArrowDownward, contentDescription = "Move step down")
                        }
                    }
                }
            }
        }
    }
}

private fun queryDisplayName(context: android.content.Context, uri: Uri): String? {
    return runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) cursor.getString(idx) else null
            } else {
                null
            }
        }
    }.getOrNull()
}
