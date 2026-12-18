package com.example.ui.tutorials

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DriveFileMove
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FolderCopy
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.IosShare
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.capture.CaptureConsentMode
import com.example.capture.LiveCaptureState
import com.example.capture.TutorialCaptureController
import com.example.core.miniapp.ArtifactKind
import com.example.data.export.TutorialExportResult
import com.example.data.local.PinnedFolderEntity
import com.example.data.local.TutorialProjectEntity
import com.example.data.local.TutorialStepEntity
import com.example.data.local.WorkspaceArtifactEntity
import com.example.ui.viewmodel.MobantUiState
import com.example.ui.viewmodel.MobantViewModel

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
    var compactShowingDetail by remember { mutableStateOf(false) }

    val screenshotPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 20),
    ) { uris ->
        val project = selectedProject ?: return@rememberLauncherForActivityResult
        if (uris.isNotEmpty()) {
            viewModel.importTutorialScreenshots(project.id, uris)
        }
    }

    val launchScreenshotPicker = {
        screenshotPicker.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
        )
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

    if (selectedProject == null) {
        TutorialsEmptyZeroState(
            liveCapture = liveCapture,
            onCreateProject = { showCreateDialog = true },
            onCapturePhotos = { viewModel.handoffCapturePhotosForTutorials() },
            onSelectConsentMode = viewModel::setCaptureConsentMode,
            onStartLiveCapture = triggerLiveCaptureFlow,
            onSnapNow = viewModel::snapLiveCaptureNow,
            onTogglePause = viewModel::togglePauseLiveCapture,
            onStopCapture = viewModel::stopLiveCapture,
            onPinQuickTile = { viewModel.requestAddQuickSettingsTile(context) },
            modifier = modifier,
        )
    } else {
        BoxWithConstraints(modifier = modifier.fillMaxSize()) {
            val isSplitPane = maxWidth >= 720.dp
            if (!isSplitPane && compactShowingDetail) {
                BackHandler { compactShowingDetail = false }
            }

            if (isSplitPane) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    TutorialProjectAndFilmstripPane(
                        projects = tutorialState.projects,
                        selectedProject = selectedProject,
                        steps = steps,
                        selectedStepId = tutorialState.selectedStep?.id,
                        isImporting = tutorialState.isImporting,
                        isExporting = tutorialState.isExporting,
                        liveCapture = liveCapture,
                        viewModel = viewModel,
                        onNewProject = { showCreateDialog = true },
                        onEditProject = { editingProject = selectedProject },
                        onImportScreenshots = launchScreenshotPicker,
                        onOpenWorkspacePicker = { showWorkspacePicker = true },
                        onPlaySlideshow = viewModel::openSlideshow,
                        onExportSlideshow = { viewModel.exportTutorialSlideshow(selectedProject) },
                        onStartLiveCapture = triggerLiveCaptureFlow,
                        onPinQuickTile = { viewModel.requestAddQuickSettingsTile(context) },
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
                        modifier = Modifier
                            .weight(0.56f)
                            .fillMaxHeight(),
                    )
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(12.dp),
                ) {
                    if (compactShowingDetail && tutorialState.selectedStep != null) {
                        TutorialStepEditorPane(
                            step = tutorialState.selectedStep,
                            totalSteps = steps.size,
                            viewModel = viewModel,
                            showBackButton = true,
                            onBack = { compactShowingDetail = false },
                            onPickMoreScreenshots = launchScreenshotPicker,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        TutorialProjectAndFilmstripPane(
                            projects = tutorialState.projects,
                            selectedProject = selectedProject,
                            steps = steps,
                            selectedStepId = tutorialState.selectedStep?.id,
                            isImporting = tutorialState.isImporting,
                            isExporting = tutorialState.isExporting,
                            liveCapture = liveCapture,
                            viewModel = viewModel,
                            onNewProject = { showCreateDialog = true },
                            onEditProject = { editingProject = selectedProject },
                            onImportScreenshots = launchScreenshotPicker,
                            onOpenWorkspacePicker = { showWorkspacePicker = true },
                            onPlaySlideshow = viewModel::openSlideshow,
                            onExportSlideshow = { viewModel.exportTutorialSlideshow(selectedProject) },
                            onStartLiveCapture = triggerLiveCaptureFlow,
                            onPinQuickTile = { viewModel.requestAddQuickSettingsTile(context) },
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
            onDismiss = { showCreateDialog = false },
            onConfirm = { title, target ->
                viewModel.createTutorialProject(title, target)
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
            onDismiss = { editingProject = null },
            onConfirm = { title, target ->
                viewModel.updateTutorialProjectMeta(project, title, target)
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

    tutorialState.exportResult?.let { result ->
        TutorialExportReadyDialog(
            result = result,
            pinnedFolders = uiState.pinnedFolders,
            getShareUri = viewModel.repository.storageEngine::getShareUri,
            onExportPdfToUri = { uri -> viewModel.exportArtifactToUri(result.pdfArtifact, uri) },
            onExportMarkdownToUri = { uri -> viewModel.exportArtifactToUri(result.markdownArtifact, uri) },
            onCopyBothToSaf = { folder ->
                viewModel.exportArtifactToSafTree(result.pdfArtifact, folder)
                viewModel.exportArtifactToSafTree(result.markdownArtifact, folder)
            },
            onOpenInFiles = {
                viewModel.clearExportResult()
                viewModel.handoffOpenArtifactInFiles(result.pdfArtifact, fromMiniApp = "Tutorials")
            },
            onDismiss = viewModel::clearExportResult,
        )
    }
}

@Composable
private fun TutorialsEmptyZeroState(
    liveCapture: LiveCaptureState,
    onCreateProject: () -> Unit,
    onCapturePhotos: () -> Unit,
    onSelectConsentMode: (CaptureConsentMode) -> Unit,
    onStartLiveCapture: () -> Unit,
    onSnapNow: () -> Unit,
    onTogglePause: () -> Unit,
    onStopCapture: () -> Unit,
    onPinQuickTile: () -> Unit,
    modifier: Modifier = Modifier,
) {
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
                Text("Tutorial Slideshow Builder", style = MaterialTheme.typography.headlineSmall)
                Text(
                    "Capture live screen walkthroughs via Android MediaProjection or import screenshots from your tablet, edit instructions inline, and keep full-resolution slides organized locally.",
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
            }
        }

        LiveCaptureControlCard(
            liveCapture = liveCapture,
            onSelectConsentMode = onSelectConsentMode,
            onStartCapture = onStartLiveCapture,
            onSnapNow = onSnapNow,
            onTogglePause = onTogglePause,
            onStopCapture = onStopCapture,
            onPinQuickTile = onPinQuickTile,
            modifier = Modifier.fillMaxWidth(0.92f),
        )
    }
}

@Composable
private fun TutorialProjectAndFilmstripPane(
    projects: List<TutorialProjectEntity>,
    selectedProject: TutorialProjectEntity,
    steps: List<TutorialStepEntity>,
    selectedStepId: Long?,
    isImporting: Boolean,
    isExporting: Boolean,
    liveCapture: LiveCaptureState,
    viewModel: MobantViewModel,
    onNewProject: () -> Unit,
    onEditProject: () -> Unit,
    onImportScreenshots: () -> Unit,
    onOpenWorkspacePicker: () -> Unit,
    onPlaySlideshow: () -> Unit,
    onExportSlideshow: () -> Unit,
    onStartLiveCapture: () -> Unit,
    onPinQuickTile: () -> Unit,
    onStepSelected: (TutorialStepEntity) -> Unit,
    modifier: Modifier = Modifier,
) {
    val includedCount = remember(steps) { steps.count { it.isIncluded } }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(12.dp),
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
        }

        // Selected Project Header Card
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = selectedProject.title,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val subtitle = buildString {
                            if (selectedProject.targetAppName.isNotBlank()) {
                                append(selectedProject.targetAppName)
                                append(" • ")
                            }
                            append("$includedCount/${steps.size} active slide(s)")
                        }
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Row {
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

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = onImportScreenshots,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("tutorial_import_screenshots_button"),
                    ) {
                        Icon(Icons.Filled.PhotoLibrary, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Import Photos", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = onOpenWorkspacePicker,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("tutorial_add_workspace_photo_button"),
                    ) {
                        Icon(Icons.Filled.FolderCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Workspace", maxLines = 1)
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
                        onClick = onExportSlideshow,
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

                if (isImporting || isExporting) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
        }

        LiveCaptureControlCard(
            liveCapture = liveCapture,
            onSelectConsentMode = viewModel::setCaptureConsentMode,
            onStartCapture = onStartLiveCapture,
            onSnapNow = viewModel::snapLiveCaptureNow,
            onTogglePause = viewModel::togglePauseLiveCapture,
            onStopCapture = viewModel::stopLiveCapture,
            onPinQuickTile = onPinQuickTile,
        )

        // Step Filmstrip
        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(bottom = 12.dp),
        ) {
            if (steps.isEmpty()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "No screenshots yet. Use 'Import Photos' or attach photos from your MOBANT Workspace.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                }
            } else {
                itemsIndexed(steps, key = { _, step -> step.id }) { index, step ->
                    TutorialStepFilmstripRow(
                        step = step,
                        isSelected = step.id == selectedStepId,
                        canMoveUp = index > 0,
                        canMoveDown = index < steps.lastIndex,
                        imageFile = viewModel.tutorialRepository.storageEngine.resolveFile(step.imageRelativePath),
                        onClick = { onStepSelected(step) },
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
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    imageFile: java.io.File,
    onClick: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
) {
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
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            AsyncImage(
                model = imageFile,
                contentDescription = "Thumbnail for ${step.stepTitle}",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(56.dp)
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
                }
                Text(
                    text = step.stepTitle,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = step.actionInstruction.ifBlank { "Tap to add action instruction" },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Row {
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

@Composable
private fun TutorialProjectFormDialog(
    dialogTitle: String,
    confirmLabel: String,
    initialTitle: String,
    initialTargetApp: String,
    onDismiss: () -> Unit,
    onConfirm: (String, String) -> Unit,
) {
    var title by remember { mutableStateOf(initialTitle) }
    var targetApp by remember { mutableStateOf(initialTargetApp) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(dialogTitle) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Tutorial Title") },
                    placeholder = { Text("e.g. Prompt Testing in AI Studio") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("tutorial_dialog_title_input"),
                )
                OutlinedTextField(
                    value = targetApp,
                    onValueChange = { targetApp = it },
                    label = { Text("Target App (Optional)") },
                    placeholder = { Text("e.g. Google AI Studio, Gemini") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("tutorial_dialog_target_input"),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(title, targetApp) },
                enabled = title.isNotBlank(),
                modifier = Modifier.testTag("tutorial_dialog_confirm_button"),
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
private fun WorkspacePhotoPickerDialog(
    photos: List<WorkspaceArtifactEntity>,
    onDismiss: () -> Unit,
    onSelect: (WorkspaceArtifactEntity) -> Unit,
    onCaptureNew: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Attach Workspace Photo") },
        text = {
            if (photos.isEmpty()) {
                Text(
                    "No photos found in MOBANT Workspace yet. Open Camera to capture one.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(280.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    itemsIndexed(photos, key = { _, item -> item.id }) { _, item ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onSelect(item) }
                                .testTag("workspace_photo_pick_${item.id}"),
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(item.name, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                                Text(
                                    "/${item.folderName} • ${item.metadataSummary}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onCaptureNew) { Text("Capture in Camera") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TutorialExportReadyDialog(
    result: TutorialExportResult,
    pinnedFolders: List<PinnedFolderEntity>,
    getShareUri: (String) -> Uri,
    onExportPdfToUri: (Uri) -> Unit,
    onExportMarkdownToUri: (Uri) -> Unit,
    onCopyBothToSaf: (PinnedFolderEntity) -> Unit,
    onOpenInFiles: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var showSafMenu by remember { mutableStateOf(false) }

    val savePdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf"),
    ) { destUri ->
        if (destUri != null) {
            onExportPdfToUri(destUri)
        }
    }

    val saveMarkdownLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/markdown"),
    ) { destUri ->
        if (destUri != null) {
            onExportMarkdownToUri(destUri)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Slideshow Exported") },
        text = {
            Column(
                modifier = Modifier.testTag("tutorial_export_dialog"),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    "Rendered ${result.slideCount} active slide(s) for \"${result.projectTitle}\" into your MOBANT Workspace (/tutorials).",
                    style = MaterialTheme.typography.bodyMedium,
                )

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.PictureAsPdf,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = "${result.pdfArtifact.name} (${Formatter.formatShortFileSize(context, result.pdfArtifact.sizeBytes)})",
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Description,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = "${result.markdownArtifact.name} (${Formatter.formatShortFileSize(context, result.markdownArtifact.sizeBytes)})",
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = {
                            val pdfUri = getShareUri(result.pdfArtifact.relativePath)
                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "application/pdf"
                                putExtra(Intent.EXTRA_STREAM, pdfUri)
                                putExtra(Intent.EXTRA_SUBJECT, "${result.projectTitle} (PDF)")
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(Intent.createChooser(shareIntent, "Share Tutorial PDF"))
                        },
                        modifier = Modifier.testTag("tutorial_export_share_pdf_button"),
                    ) {
                        Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Share PDF")
                    }

                    OutlinedButton(
                        onClick = {
                            val mdUri = getShareUri(result.markdownArtifact.relativePath)
                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/markdown"
                                putExtra(Intent.EXTRA_STREAM, mdUri)
                                putExtra(Intent.EXTRA_SUBJECT, "${result.projectTitle} (Markdown)")
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(Intent.createChooser(shareIntent, "Share Markdown"))
                        },
                        modifier = Modifier.testTag("tutorial_export_share_md_button"),
                    ) {
                        Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Share MD")
                    }

                    OutlinedButton(
                        onClick = {
                            val uris = arrayListOf(
                                getShareUri(result.pdfArtifact.relativePath),
                                getShareUri(result.markdownArtifact.relativePath),
                            )
                            val shareIntent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                                type = "*/*"
                                putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                                putExtra(Intent.EXTRA_SUBJECT, result.projectTitle)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(Intent.createChooser(shareIntent, "Share PDF & Markdown"))
                        },
                        modifier = Modifier.testTag("tutorial_export_share_both_button"),
                    ) {
                        Icon(Icons.Filled.IosShare, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Share Both")
                    }

                    OutlinedButton(
                        onClick = { savePdfLauncher.launch(result.pdfArtifact.name) },
                        modifier = Modifier.testTag("tutorial_export_saf_pdf_button"),
                    ) {
                        Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Save PDF (SAF)")
                    }

                    OutlinedButton(
                        onClick = { saveMarkdownLauncher.launch(result.markdownArtifact.name) },
                        modifier = Modifier.testTag("tutorial_export_saf_md_button"),
                    ) {
                        Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Save MD (SAF)")
                    }

                    if (pinnedFolders.isNotEmpty()) {
                        Box {
                            OutlinedButton(
                                onClick = { showSafMenu = true },
                                modifier = Modifier.testTag("tutorial_export_saf_folder_button"),
                            ) {
                                Icon(Icons.Filled.DriveFileMove, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Mounted Folder")
                            }
                            DropdownMenu(
                                expanded = showSafMenu,
                                onDismissRequest = { showSafMenu = false },
                            ) {
                                pinnedFolders.forEach { folder ->
                                    DropdownMenuItem(
                                        text = { Text(folder.displayName) },
                                        leadingIcon = { Icon(Icons.Filled.FolderOpen, contentDescription = null) },
                                        onClick = {
                                            showSafMenu = false
                                            onCopyBothToSaf(folder)
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onOpenInFiles,
                modifier = Modifier.testTag("tutorial_export_open_files_button"),
            ) {
                Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Open in Files")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Done") }
        },
    )
}
