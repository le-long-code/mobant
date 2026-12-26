package com.example.ui.editor

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.designsystem.MobantBreakpoints
import com.example.core.miniapp.MiniAppId
import com.example.core.profile.ProfileFeatureGroup
import com.example.data.image.ImageEditRecipe
import com.example.data.image.ImageEditorSource
import com.example.data.image.isEditableImageFile
import com.example.data.storage.ContentUriUtils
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
    val layerThumbnails by controller.layerThumbnails.collectAsStateWithLifecycle()

    var showWorkspacePicker by remember { mutableStateOf(false) }
    var showAddTextDialog by remember { mutableStateOf(false) }
    var addTextAsLayer by remember { mutableStateOf(false) }
    var showBatchEditor by remember { mutableStateOf(false) }
    var showCutoutExportDialog by remember { mutableStateOf(false) }
    var pendingUndoSnapshot by remember { mutableStateOf<ImageEditRecipe?>(null) }

    val imagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            val name = ContentUriUtils.queryDisplayName(context, uri) ?: "picked_image.jpg"
            controller.openSource(
                source = ImageEditorSource.ExternalUri(uri = uri, displayName = name, originLabel = "Photo Picker"),
                fromMiniApp = "Photo Picker",
            )
        }
    }

    val layerImagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            controller.importImageUriAsLayer(uri)
        }
    }

    val exportDocLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(editorState.exportFormat.mimeType),
    ) { uri ->
        if (uri != null) {
            controller.exportToUri(uri)
        }
    }

    val exportCutoutDocLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(editorState.cutoutExportOptions.format.mimeType),
    ) { uri ->
        if (uri != null) {
            controller.exportCutoutToUri(uri, editorState.cutoutExportOptions)
            showCutoutExportDialog = false
        }
    }

    val launchPhotoPicker = {
        imagePickerLauncher.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
        )
    }

    val launchLayerImagePicker = {
        layerImagePickerLauncher.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
        )
    }

    val workspaceImages = remember(uiState.artifacts) {
        uiState.artifacts.filter { isEditableImageFile(it.mimeType, it.name) }
    }

    val features = uiState.profile.features

    val renderCanvas: @Composable (Modifier) -> Unit = { stageModifier ->
        ImageEditorCanvasStage(
            editorState = editorState,
            previewBitmap = previewBitmap,
            preCropBitmap = preCropBitmap,
            originalBitmap = originalBmp,
            onCropRectChange = { rect, pushUndo -> controller.updateCropRect(rect, pushUndo) },
            onAddStroke = controller::addMarkupStroke,
            onTapForText = {
                addTextAsLayer = false
                showAddTextDialog = true
            },
            onMoveTextOverlay = controller::moveTextOverlay,
            onCutoutBrushStroke = controller::applyCutoutBrushStroke,
            onCutoutWandTap = controller::applyMagicWandTap,
            onDragActiveLayer = { dx, dy, commit ->
                val active = editorState.activeLayer ?: return@ImageEditorCanvasStage
                if (commit) {
                    pendingUndoSnapshot?.let { controller.commitUndoSnapshot(it) }
                    pendingUndoSnapshot = null
                } else {
                    if (pendingUndoSnapshot == null) pendingUndoSnapshot = editorState.recipe
                    controller.updateLayerTransform(
                        layerId = active.id,
                        offsetX = active.offsetX + dx,
                        offsetY = active.offsetY + dy,
                        pushUndo = false,
                    )
                }
            },
            modifier = stageModifier,
        )
    }

    val renderInspector: @Composable (Modifier) -> Unit = { deckModifier ->
        EditorInspectorDeck(
            features = features,
            editorState = editorState,
            filterThumbnails = filterThumbnails,
            layerThumbnails = layerThumbnails,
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
            onOpenAddText = {
                addTextAsLayer = false
                showAddTextDialog = true
            },
            onClearMarkup = controller::clearMarkup,
            onSelectCutoutMode = controller::setCutoutToolMode,
            onSelectCutoutBackdrop = controller::setCutoutBackdropPreview,
            onRunAutoCutout = controller::runAutoSubjectCutout,
            onToggleSubject = controller::toggleSubjectCandidate,
            onUpdateCutoutBrush = controller::updateCutoutBrushConfig,
            onUpdateCutoutWand = controller::updateCutoutWandConfig,
            onUpdateCutoutRefine = controller::updateCutoutRefineConfig,
            onInvertMask = controller::invertActiveMask,
            onToggleMaskEnabled = controller::toggleActiveMaskEnabled,
            onClearMask = controller::clearActiveMask,
            onExtractCutoutToLayer = controller::extractCutoutToNewLayer,
            onOpenExportCutout = { showCutoutExportDialog = true },
            onSelectLayer = controller::selectLayer,
            onToggleLayerVisibility = controller::toggleLayerVisibility,
            onToggleLayerLock = controller::toggleLayerLock,
            onMoveLayerUp = controller::moveLayerUp,
            onMoveLayerDown = controller::moveLayerDown,
            onDuplicateLayer = controller::duplicateLayer,
            onDeleteLayer = controller::deleteLayer,
            onRenameLayer = controller::renameLayer,
            onLayerOpacityChange = controller::updateLayerOpacity,
            onLayerBlendModeChange = controller::updateLayerBlendMode,
            onLayerTransformChange = { id, scale, rot, flipH, commit ->
                if (commit) {
                    pendingUndoSnapshot?.let { controller.commitUndoSnapshot(it) }
                    pendingUndoSnapshot = null
                    if (flipH != null) {
                        controller.updateLayerTransform(layerId = id, flipHorizontal = flipH, pushUndo = true)
                    }
                } else {
                    if (pendingUndoSnapshot == null) pendingUndoSnapshot = editorState.recipe
                    controller.updateLayerTransform(
                        layerId = id,
                        scale = scale,
                        rotationDegrees = rot,
                        flipHorizontal = flipH,
                        pushUndo = false,
                    )
                }
            },
            onResetLayerTransform = controller::resetLayerTransform,
            onUpdateLayerColors = { id, c1, c2 -> controller.updateLayerColors(id, c1, c2) },
            onAddImageLayer = launchLayerImagePicker,
            onAddSolidBackdrop = { color -> controller.addSolidColorLayer(color, placeBehind = true) },
            onAddGradientBackdrop = { c1, c2, name -> controller.addGradientLayer(c1, c2, label = name) },
            onAddTextLayer = {
                addTextAsLayer = true
                showAddTextDialog = true
            },
            onFlattenLayers = controller::flattenVisibleLayers,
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
            modifier = deckModifier,
        )
    }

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

            if (editorState.isSaving || editorState.isLoadingSource || editorState.isCutoutBusy) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                val isSplitPane = MobantBreakpoints.isSplitPane(maxWidth)

                if (isSplitPane) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        renderCanvas(Modifier.weight(0.62f).fillMaxHeight())
                        renderInspector(Modifier.weight(0.38f).fillMaxHeight())
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        renderCanvas(Modifier.weight(0.54f).fillMaxWidth())
                        renderInspector(Modifier.weight(0.46f).fillMaxWidth())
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
                if (addTextAsLayer) {
                    controller.addTextLayer(text, editorState.activeMarkupColorArgb, withBg)
                } else {
                    controller.addTextOverlay(text, withBg)
                }
                showAddTextDialog = false
            },
            onDismiss = { showAddTextDialog = false },
        )
    }

    if (showCutoutExportDialog) {
        CutoutExportDialog(
            options = editorState.cutoutExportOptions,
            activeTargetFolder = uiState.activeTargetFolder,
            isSaving = editorState.isSaving,
            onOptionsChange = controller::updateCutoutExportOptions,
            onSaveToWorkspace = {
                controller.saveCutoutToWorkspace(
                    options = editorState.cutoutExportOptions,
                    targetFolder = uiState.activeTargetFolder,
                )
                showCutoutExportDialog = false
            },
            onExportToTablet = {
                val base = editorState.source?.displayName?.substringBeforeLast('.', "cutout") ?: "cutout"
                exportCutoutDocLauncher.launch("${base}_cutout.${editorState.cutoutExportOptions.format.extension}")
            },
            onShare = {
                controller.shareCutoutImage(editorState.cutoutExportOptions)
                showCutoutExportDialog = false
            },
            onDismiss = { showCutoutExportDialog = false },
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
