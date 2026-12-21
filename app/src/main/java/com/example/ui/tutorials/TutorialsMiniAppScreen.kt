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
