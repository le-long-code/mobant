package com.example.ui.editor

import android.graphics.Bitmap
import android.provider.OpenableColumns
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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.AutoAwesomeMotion
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FolderCopy
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Rotate90DegreesCw
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.core.miniapp.MiniAppId
import com.example.core.profile.EffectiveProfileFeatures
import com.example.core.profile.ProfileFeatureGroup
import com.example.data.local.WorkspaceArtifactEntity
import com.example.ui.profile.ProfileUpgradeHintPill
import com.example.ui.viewmodel.MobantUiState
import com.example.ui.viewmodel.MobantViewModel

@Composable
fun ImageEditorMiniAppScreen(
    uiState: MobantUiState,
    viewModel: MobantViewModel,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val controller = viewModel.imageEditorController
    val editorState by controller.stateFlow.collectAsStateWithLifecycle()
    val previewBitmap by controller.previewBitmap.collectAsStateWithLifecycle()
    val preCropBitmap by controller.preCropBitmap.collectAsStateWithLifecycle()
    val originalBmp by controller.originalBitmap.collectAsStateWithLifecycle()
    val filterThumbnails by controller.filterThumbnails.collectAsStateWithLifecycle()

    var showWorkspacePicker by remember { mutableStateOf(false) }
    var showAddTextDialog by remember { mutableStateOf(false) }
    var showBatchEditor by remember { mutableStateOf(false) }
    var pendingUndoSnapshot by remember { mutableStateOf<ImageEditRecipe?>(null) }

    val imagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            val name = runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getString(0) else null
                }
            }.getOrNull() ?: "picked_image.jpg"
            controller.openSource(
                source = ImageEditorSource.ExternalUri(uri = uri, displayName = name, originLabel = "Photo Picker"),
                fromMiniApp = "Photo Picker",
            )
        }
    }

    val exportDocLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(editorState.exportFormat.mimeType),
    ) { uri ->
        if (uri != null) {
            controller.exportToUri(uri)
        }
    }

    val launchPhotoPicker = {
        imagePickerLauncher.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
        )
    }

    val workspaceImages = remember(uiState.artifacts) {
        uiState.artifacts.filter { isEditableImageFile(it.mimeType, it.name) }
    }

    val features = uiState.profile.features

    if (editorState.source == null) {
        ImageEditorEmptyState(
            features = features,
            workspaceImageCount = workspaceImages.size,
            errorMessage = editorState.errorMessage,
            onPickPhoto = launchPhotoPicker,
            onBrowseWorkspace = { showWorkspacePicker = true },
            onOpenCamera = { viewModel.navigateTo(MiniAppId.CAMERA) },
            onOpenBatch = { showBatchEditor = true },
            onCustomizeTools = { viewModel.openProfileSettings(ProfileFeatureGroup.IMAGE_EDITOR) },
            modifier = modifier,
        )
    } else {
        Column(modifier = modifier.fillMaxSize()) {
            EditorTopActionBar(
                features = features,
                editorState = editorState,
                onPickNew = launchPhotoPicker,
                onOpenWorkspace = { showWorkspacePicker = true },
                onOpenBatch = { showBatchEditor = true },
                onUndo = controller::undo,
                onRedo = controller::redo,
                onToggleCompare = { controller.setCompareOriginal(!editorState.compareOriginal) },
                onToggleHistogram = controller::toggleHistogram,
                onResetAll = controller::resetAll,
                onQuickSave = {
                    if (editorState.source?.canOverwrite == true) {
                        controller.overwriteSource()
                    } else {
                        controller.saveAsNewWorkspaceCopy(uiState.activeTargetFolder)
                    }
                },
            )

            if (editorState.isSaving || editorState.isLoadingSource) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                val isSplitPane = maxWidth >= 720.dp

                if (isSplitPane) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        ImageEditorCanvasStage(
                            editorState = editorState,
                            previewBitmap = previewBitmap,
                            preCropBitmap = preCropBitmap,
                            originalBitmap = originalBmp,
                            onCropRectChange = { rect, pushUndo -> controller.updateCropRect(rect, pushUndo) },
                            onAddStroke = controller::addMarkupStroke,
                            onTapForText = { showAddTextDialog = true },
                            onMoveTextOverlay = controller::moveTextOverlay,
                            modifier = Modifier
                                .weight(0.62f)
                                .fillMaxHeight(),
                        )

                        EditorInspectorDeck(
                            features = features,
                            editorState = editorState,
                            filterThumbnails = filterThumbnails,
                            activeTargetFolder = uiState.activeTargetFolder,
                            onSelectTab = controller::selectTab,
                            onAutoEnhance = controller::applyAutoEnhance,
                            onResetAdjustments = controller::resetAdjustments,
                            onBeginDrag = { pendingUndoSnapshot = editorState.recipe },
                            onUpdateAdjustments = { transform -> controller.updateAdjustments(transform, pushUndo = false) },
                            onCommitDrag = {
                                pendingUndoSnapshot?.let { controller.commitUndoSnapshot(it) }
                                pendingUndoSnapshot = null
                            },
                            onSelectPreset = controller::selectFilterPreset,
                            onFilterIntensityChange = controller::updateFilterIntensity,
                            onSelectCropRatio = controller::selectCropAspectRatio,
                            onResetCrop = controller::resetCrop,
                            onPreviewCrop = { controller.selectTab(EditorToolTab.ADJUST) },
                            onRotateLeft = controller::rotateLeft90,
                            onRotateRight = controller::rotateRight90,
                            onFlipH = controller::flipHorizontal,
                            onFlipV = controller::flipVertical,
                            onStraightenChange = { deg -> controller.setStraightenDegrees(deg, pushUndo = false) },
                            onResetTransform = controller::resetTransform,
                            onSelectMarkupTool = controller::setActiveMarkupTool,
                            onSelectMarkupColor = controller::setActiveMarkupColor,
                            onStrokeWidthChange = controller::setActiveStrokeWidth,
                            onOpenAddText = { showAddTextDialog = true },
                            onClearMarkup = controller::clearMarkup,
                            onSelectExportFormat = controller::setExportFormat,
                            onExportQualityChange = controller::setExportQuality,
                            onSelectExportResize = controller::setExportResize,
                            onOverwriteSource = { controller.overwriteSource() },
                            onSaveCopy = { controller.saveAsNewWorkspaceCopy(uiState.activeTargetFolder) },
                            onExportToTablet = {
                                val base = editorState.source?.displayName?.substringBeforeLast('.', "edited") ?: "edited"
                                exportDocLauncher.launch("${base}_edited.${editorState.exportFormat.extension}")
                            },
                            onShare = controller::shareEditedImage,
                            modifier = Modifier
                                .weight(0.38f)
                                .fillMaxHeight(),
                        )
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        ImageEditorCanvasStage(
                            editorState = editorState,
                            previewBitmap = previewBitmap,
                            preCropBitmap = preCropBitmap,
                            originalBitmap = originalBmp,
                            onCropRectChange = { rect, pushUndo -> controller.updateCropRect(rect, pushUndo) },
                            onAddStroke = controller::addMarkupStroke,
                            onTapForText = { showAddTextDialog = true },
                            onMoveTextOverlay = controller::moveTextOverlay,
                            modifier = Modifier
                                .weight(0.54f)
                                .fillMaxWidth(),
                        )

                        EditorInspectorDeck(
                            features = features,
                            editorState = editorState,
                            filterThumbnails = filterThumbnails,
                            activeTargetFolder = uiState.activeTargetFolder,
                            onSelectTab = controller::selectTab,
                            onAutoEnhance = controller::applyAutoEnhance,
                            onResetAdjustments = controller::resetAdjustments,
                            onBeginDrag = { pendingUndoSnapshot = editorState.recipe },
                            onUpdateAdjustments = { transform -> controller.updateAdjustments(transform, pushUndo = false) },
                            onCommitDrag = {
                                pendingUndoSnapshot?.let { controller.commitUndoSnapshot(it) }
                                pendingUndoSnapshot = null
                            },
                            onSelectPreset = controller::selectFilterPreset,
                            onFilterIntensityChange = controller::updateFilterIntensity,
                            onSelectCropRatio = controller::selectCropAspectRatio,
                            onResetCrop = controller::resetCrop,
                            onPreviewCrop = { controller.selectTab(EditorToolTab.ADJUST) },
                            onRotateLeft = controller::rotateLeft90,
                            onRotateRight = controller::rotateRight90,
                            onFlipH = controller::flipHorizontal,
                            onFlipV = controller::flipVertical,
                            onStraightenChange = { deg -> controller.setStraightenDegrees(deg, pushUndo = false) },
                            onResetTransform = controller::resetTransform,
                            onSelectMarkupTool = controller::setActiveMarkupTool,
                            onSelectMarkupColor = controller::setActiveMarkupColor,
                            onStrokeWidthChange = controller::setActiveStrokeWidth,
                            onOpenAddText = { showAddTextDialog = true },
                            onClearMarkup = controller::clearMarkup,
                            onSelectExportFormat = controller::setExportFormat,
                            onExportQualityChange = controller::setExportQuality,
                            onSelectExportResize = controller::setExportResize,
                            onOverwriteSource = { controller.overwriteSource() },
                            onSaveCopy = { controller.saveAsNewWorkspaceCopy(uiState.activeTargetFolder) },
                            onExportToTablet = {
                                val base = editorState.source?.displayName?.substringBeforeLast('.', "edited") ?: "edited"
                                exportDocLauncher.launch("${base}_edited.${editorState.exportFormat.extension}")
                            },
                            onShare = controller::shareEditedImage,
                            modifier = Modifier
                                .weight(0.46f)
                                .fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }

    if (showWorkspacePicker) {
        WorkspaceImageBrowserDialog(
            images = workspaceImages,
            resolveFile = viewModel.repository.storageEngine::resolveFile,
            onSelect = { artifact ->
                showWorkspacePicker = false
                viewModel.handoffEditWorkspaceImage(artifact, fromMiniApp = "Image Editor")
            },
            onPickExternal = {
                showWorkspacePicker = false
                launchPhotoPicker()
            },
            onDismiss = { showWorkspacePicker = false },
        )
    }

    if (showAddTextDialog) {
        AddTextOverlayDialog(
            onAdd = { text, withBg ->
                controller.addTextOverlay(text, withBg)
                showAddTextDialog = false
            },
            onDismiss = { showAddTextDialog = false },
        )
    }

    if (showBatchEditor) {
        BatchImageEditorDialog(
            images = workspaceImages,
            workspaceFolders = uiState.workspaceFolders,
            defaultOutputFolder = uiState.activeTargetFolder,
            hasActiveEditorRecipe = editorState.source != null && !editorState.recipe.isPristine,
            isRunning = uiState.isBatchProcessing,
            progress = uiState.batchProgress,
            resolveFile = viewModel.repository.storageEngine::resolveFile,
            onStartBatch = { selected, config ->
                viewModel.runBatchImageEdit(
                    artifacts = selected,
                    config = config,
                    fromMiniApp = "Image Editor",
                    onComplete = { showBatchEditor = false },
                )
            },
            onDismiss = { showBatchEditor = false },
        )
    }
}

@Composable
private fun EditorTopActionBar(
    features: EffectiveProfileFeatures,
    editorState: ImageEditorUiState,
    onPickNew: () -> Unit,
    onOpenWorkspace: () -> Unit,
    onOpenBatch: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onToggleCompare: () -> Unit,
    onToggleHistogram: () -> Unit,
    onResetAll: () -> Unit,
    onQuickSave: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = editorState.source?.displayName ?: "Image Editor",
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = buildString {
                        append(editorState.source?.originLabel.orEmpty())
                        if (editorState.hasSavedRecipe) {
                            append(" • Recipe saved")
                        } else if (editorState.isDirty) {
                            append(" • Modified")
                        }
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = when {
                        editorState.hasSavedRecipe -> MaterialTheme.colorScheme.primary
                        editorState.isDirty -> MaterialTheme.colorScheme.secondary
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.horizontalScroll(rememberScrollState()),
            ) {
                IconButton(onClick = onPickNew, modifier = Modifier.testTag("editor_open_picker_button")) {
                    Icon(Icons.Filled.PhotoLibrary, contentDescription = "Open image from tablet")
                }
                IconButton(onClick = onOpenWorkspace, modifier = Modifier.testTag("editor_open_workspace_button")) {
                    Icon(Icons.Filled.FolderCopy, contentDescription = "Open workspace image")
                }
                if (features.editorHistogramAndBatch) {
                    IconButton(onClick = onOpenBatch, modifier = Modifier.testTag("editor_open_batch_button")) {
                        Icon(Icons.Filled.AutoAwesomeMotion, contentDescription = "Batch edit images")
                    }
                }
                IconButton(
                    onClick = onUndo,
                    enabled = editorState.canUndo,
                    modifier = Modifier.testTag("editor_undo_button"),
                ) {
                    Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "Undo")
                }
                IconButton(
                    onClick = onRedo,
                    enabled = editorState.canRedo,
                    modifier = Modifier.testTag("editor_redo_button"),
                ) {
                    Icon(Icons.AutoMirrored.Filled.Redo, contentDescription = "Redo")
                }
                if (features.editorMarkupAndCompare) {
                    IconButton(
                        onClick = onToggleCompare,
                        modifier = Modifier.testTag("editor_compare_button"),
                    ) {
                        Icon(
                            Icons.Filled.Compare,
                            contentDescription = "Compare original",
                            tint = if (editorState.compareOriginal) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
                if (features.editorHistogramAndBatch) {
                    IconButton(
                        onClick = onToggleHistogram,
                        modifier = Modifier.testTag("editor_histogram_toggle"),
                    ) {
                        Icon(
                            Icons.Filled.BarChart,
                            contentDescription = "Toggle histogram",
                            tint = if (editorState.showHistogram) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
                IconButton(
                    onClick = onResetAll,
                    enabled = editorState.isDirty,
                    modifier = Modifier.testTag("editor_reset_all_button"),
                ) {
                    Icon(Icons.Filled.RestartAlt, contentDescription = "Reset all edits")
                }
                Spacer(Modifier.width(4.dp))
                Button(
                    onClick = onQuickSave,
                    enabled = !editorState.isSaving,
                    modifier = Modifier.testTag("editor_quick_save_button"),
                ) {
                    Icon(Icons.Filled.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Save")
                }
            }
        }
    }
}

@Composable
private fun EditorInspectorDeck(
    features: EffectiveProfileFeatures,
    editorState: ImageEditorUiState,
    filterThumbnails: Map<ImageFilterPreset, Bitmap>,
    activeTargetFolder: String,
    onSelectTab: (EditorToolTab) -> Unit,
    onAutoEnhance: () -> Unit,
    onResetAdjustments: () -> Unit,
    onBeginDrag: () -> Unit,
    onUpdateAdjustments: ((ImageAdjustments) -> ImageAdjustments) -> Unit,
    onCommitDrag: () -> Unit,
    onSelectPreset: (ImageFilterPreset) -> Unit,
    onFilterIntensityChange: (Float) -> Unit,
    onSelectCropRatio: (CropAspectRatio) -> Unit,
    onResetCrop: () -> Unit,
    onPreviewCrop: () -> Unit,
    onRotateLeft: () -> Unit,
    onRotateRight: () -> Unit,
    onFlipH: () -> Unit,
    onFlipV: () -> Unit,
    onStraightenChange: (Float) -> Unit,
    onResetTransform: () -> Unit,
    onSelectMarkupTool: (MarkupTool) -> Unit,
    onSelectMarkupColor: (Int) -> Unit,
    onStrokeWidthChange: (Float) -> Unit,
    onOpenAddText: () -> Unit,
    onClearMarkup: () -> Unit,
    onSelectExportFormat: (ImageExportFormat) -> Unit,
    onExportQualityChange: (Int) -> Unit,
    onSelectExportResize: (ExportResizePreset) -> Unit,
    onOverwriteSource: () -> Unit,
    onSaveCopy: () -> Unit,
    onExportToTablet: () -> Unit,
    onShare: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val availableTabs = remember(
        features.editorToneAdjustments,
        features.editorMarkupAndCompare,
        features.editorAdvancedExport,
    ) {
        buildList {
            if (features.editorToneAdjustments) add(EditorToolTab.ADJUST)
            add(EditorToolTab.FILTERS)
            add(EditorToolTab.CROP)
            add(EditorToolTab.TRANSFORM)
            if (features.editorMarkupAndCompare) add(EditorToolTab.MARKUP)
            if (features.editorAdvancedExport) add(EditorToolTab.EXPORT)
        }
    }
    val effectiveTab = if (editorState.activeTab in availableTabs) editorState.activeTab else EditorToolTab.FILTERS

    Card(
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Tool category tabs
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                availableTabs.forEach { tab ->
                    val icon = when (tab) {
                        EditorToolTab.ADJUST -> Icons.Filled.Tune
                        EditorToolTab.FILTERS -> Icons.Filled.AutoFixHigh
                        EditorToolTab.CROP -> Icons.Filled.Crop
                        EditorToolTab.TRANSFORM -> Icons.Filled.Rotate90DegreesCw
                        EditorToolTab.MARKUP -> Icons.Filled.Brush
                        EditorToolTab.EXPORT -> Icons.Filled.Download
                    }
                    FilterChip(
                        selected = effectiveTab == tab,
                        onClick = { onSelectTab(tab) },
                        leadingIcon = { Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        label = { Text(tab.label, maxLines = 1) },
                        modifier = Modifier.testTag("editor_tab_${tab.name.lowercase()}"),
                    )
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            ) {
                when (effectiveTab) {
                    EditorToolTab.ADJUST -> AdjustToolPanel(
                        adjustments = editorState.recipe.adjustments,
                        onAutoEnhance = onAutoEnhance,
                        onReset = onResetAdjustments,
                        onBeginDrag = onBeginDrag,
                        onUpdate = onUpdateAdjustments,
                        onCommitDrag = onCommitDrag,
                    )
                    EditorToolTab.FILTERS -> FiltersToolPanel(
                        selectedPreset = editorState.recipe.filterPreset,
                        intensity = editorState.recipe.filterIntensity,
                        thumbnails = filterThumbnails,
                        onSelectPreset = onSelectPreset,
                        onBeginDrag = onBeginDrag,
                        onIntensityChange = onFilterIntensityChange,
                        onCommitDrag = onCommitDrag,
                    )
                    EditorToolTab.CROP -> CropToolPanel(
                        cropRect = editorState.recipe.cropRect,
                        selectedRatio = editorState.recipe.cropAspectRatio,
                        onSelectRatio = onSelectCropRatio,
                        onResetCrop = onResetCrop,
                        onApplyPreview = onPreviewCrop,
                    )
                    EditorToolTab.TRANSFORM -> TransformToolPanel(
                        transform = editorState.recipe.transform,
                        onRotateLeft = onRotateLeft,
                        onRotateRight = onRotateRight,
                        onFlipHorizontal = onFlipH,
                        onFlipVertical = onFlipV,
                        onBeginDrag = onBeginDrag,
                        onStraightenChange = onStraightenChange,
                        onCommitDrag = onCommitDrag,
                        onReset = onResetTransform,
                    )
                    EditorToolTab.MARKUP -> MarkupToolPanel(
                        activeTool = editorState.activeMarkupTool,
                        activeColorArgb = editorState.activeMarkupColorArgb,
                        strokeWidthFraction = editorState.activeStrokeWidthFraction,
                        markupCount = editorState.recipe.strokes.size + editorState.recipe.textOverlays.size,
                        onSelectTool = onSelectMarkupTool,
                        onSelectColor = onSelectMarkupColor,
                        onStrokeWidthChange = onStrokeWidthChange,
                        onOpenAddText = onOpenAddText,
                        onClearMarkup = onClearMarkup,
                    )
                    EditorToolTab.EXPORT -> ExportToolPanel(
                        editorState = editorState,
                        activeTargetFolder = activeTargetFolder,
                        onSelectFormat = onSelectExportFormat,
                        onQualityChange = onExportQualityChange,
                        onSelectResize = onSelectExportResize,
                        onOverwriteSource = onOverwriteSource,
                        onSaveCopy = onSaveCopy,
                        onExportToTablet = onExportToTablet,
                        onShare = onShare,
                    )
                }
            }
        }
    }
}

@Composable
private fun ImageEditorEmptyState(
    features: EffectiveProfileFeatures,
    workspaceImageCount: Int,
    errorMessage: String?,
    onPickPhoto: () -> Unit,
    onBrowseWorkspace: () -> Unit,
    onOpenCamera: () -> Unit,
    onOpenBatch: () -> Unit,
    onCustomizeTools: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Card(
            modifier = Modifier.widthIn(max = 560.dp),
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Column(
                modifier = Modifier.padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(64.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Filled.AutoFixHigh,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(34.dp),
                        )
                    }
                }
                Text("Image Editor", style = MaterialTheme.typography.headlineSmall)
                Text(
                    if (!features.editorToneAdjustments && !features.editorHistogramAndBatch) {
                        "Pick a photo to apply filters, crop, rotate, and save right away."
                    } else {
                        "Non-destructive exposure & color grading, 10 film presets, live RGB histogram, crop & straighten, redaction/markup, and lossless export."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (errorMessage != null) {
                    Text(errorMessage, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                Spacer(Modifier.height(4.dp))
                Button(
                    onClick = onPickPhoto,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("editor_empty_pick_photo_button"),
                ) {
                    Icon(Icons.Filled.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Open Image from Tablet")
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = onBrowseWorkspace,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("editor_empty_workspace_button"),
                    ) {
                        Icon(Icons.Filled.FolderCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Workspace ($workspaceImageCount)")
                    }
                    OutlinedButton(
                        onClick = onOpenCamera,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("editor_empty_camera_button"),
                    ) {
                        Icon(Icons.Filled.CameraAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Camera")
                    }
                }
                if (features.editorHistogramAndBatch) {
                    OutlinedButton(
                        onClick = onOpenBatch,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("editor_empty_batch_button"),
                    ) {
                        Icon(Icons.Filled.AutoAwesomeMotion, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Batch Edit Workspace Images")
                    }
                } else {
                    ProfileUpgradeHintPill(
                        text = "Adjust sliders, markup, histogram, and batch tools are hidden on this profile.",
                        onAction = onCustomizeTools,
                    )
                }
            }
        }
    }
}

@Composable
private fun WorkspaceImageBrowserDialog(
    images: List<WorkspaceArtifactEntity>,
    resolveFile: (String) -> java.io.File,
    onSelect: (WorkspaceArtifactEntity) -> Unit,
    onPickExternal: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Select Workspace Image") },
        text = {
            if (images.isEmpty()) {
                Text("No images found in MOBANT Workspace yet. Open one from your tablet or Camera.")
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(300.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(images, key = { it.id }) { artifact ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onSelect(artifact) },
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                AsyncImage(
                                    model = resolveFile(artifact.relativePath),
                                    contentDescription = artifact.name,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(RoundedCornerShape(8.dp)),
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(artifact.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("/${artifact.folderName}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onPickExternal) { Text("Photo Picker") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
    )
}

@Composable
private fun AddTextOverlayDialog(
    onAdd: (String, Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    var text by remember { mutableStateOf("") }
    var withBackground by remember { mutableStateOf(true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Text Label") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("Label text") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("editor_text_overlay_input"),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = withBackground,
                        onCheckedChange = { withBackground = it },
                    )
                    Text("Contrast backdrop pill", style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onAdd(text, withBackground) },
                enabled = text.isNotBlank(),
                modifier = Modifier.testTag("editor_text_overlay_confirm"),
            ) {
                Text("Add")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}
