package com.example.ui.editor

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FolderCopy
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Rotate90DegreesCw
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.profile.EffectiveProfileFeatures
import com.example.data.image.CropAspectRatio
import com.example.data.image.CutoutBackdropPreview
import com.example.data.image.CutoutBrushConfig
import com.example.data.image.CutoutRefineConfig
import com.example.data.image.CutoutToolMode
import com.example.data.image.CutoutWandConfig
import com.example.data.image.ExportResizePreset
import com.example.data.image.ImageAdjustments
import com.example.data.image.ImageExportFormat
import com.example.data.image.ImageFilterPreset
import com.example.data.image.LayerBlendMode
import com.example.data.image.MarkupTool

@Composable
internal fun EditorTopActionBar(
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
internal fun EditorInspectorDeck(
    features: EffectiveProfileFeatures,
    editorState: ImageEditorUiState,
    filterThumbnails: Map<ImageFilterPreset, Bitmap>,
    layerThumbnails: Map<String, Bitmap>,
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
    onSelectCutoutMode: (CutoutToolMode) -> Unit,
    onSelectCutoutBackdrop: (CutoutBackdropPreview) -> Unit,
    onRunAutoCutout: () -> Unit,
    onToggleSubject: (Int) -> Unit,
    onUpdateCutoutBrush: (CutoutBrushConfig) -> Unit,
    onUpdateCutoutWand: (CutoutWandConfig) -> Unit,
    onUpdateCutoutRefine: (CutoutRefineConfig, Boolean) -> Unit,
    onInvertMask: () -> Unit,
    onToggleMaskEnabled: () -> Unit,
    onClearMask: () -> Unit,
    onExtractCutoutToLayer: () -> Unit,
    onOpenExportCutout: () -> Unit,
    onSelectLayer: (String) -> Unit,
    onToggleLayerVisibility: (String) -> Unit,
    onToggleLayerLock: (String) -> Unit,
    onMoveLayerUp: (String) -> Unit,
    onMoveLayerDown: (String) -> Unit,
    onDuplicateLayer: (String) -> Unit,
    onDeleteLayer: (String) -> Unit,
    onRenameLayer: (String, String) -> Unit,
    onLayerOpacityChange: (String, Float, Boolean) -> Unit,
    onLayerBlendModeChange: (String, LayerBlendMode) -> Unit,
    onLayerTransformChange: (String, Float?, Float?, Boolean?, Boolean) -> Unit,
    onResetLayerTransform: (String) -> Unit,
    onUpdateLayerColors: (String, Int, Int?) -> Unit,
    onAddImageLayer: () -> Unit,
    onAddSolidBackdrop: (Int) -> Unit,
    onAddGradientBackdrop: (Int, Int, String) -> Unit,
    onAddTextLayer: () -> Unit,
    onFlattenLayers: () -> Unit,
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
            add(EditorToolTab.CUTOUT)
            add(EditorToolTab.LAYERS)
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
                        EditorToolTab.CUTOUT -> Icons.Filled.ContentCut
                        EditorToolTab.LAYERS -> Icons.Filled.Layers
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
                    EditorToolTab.CUTOUT -> CutoutToolPanel(
                        editorState = editorState,
                        onSelectToolMode = onSelectCutoutMode,
                        onSelectBackdrop = onSelectCutoutBackdrop,
                        onRunAutoCutout = onRunAutoCutout,
                        onToggleSubject = onToggleSubject,
                        onUpdateBrush = onUpdateCutoutBrush,
                        onUpdateWand = onUpdateCutoutWand,
                        onUpdateRefine = onUpdateCutoutRefine,
                        onInvertMask = onInvertMask,
                        onToggleMaskEnabled = onToggleMaskEnabled,
                        onClearMask = onClearMask,
                        onExtractToLayer = onExtractCutoutToLayer,
                        onOpenExportCutout = onOpenExportCutout,
                    )
                    EditorToolTab.LAYERS -> LayersToolPanel(
                        editorState = editorState,
                        layerThumbnails = layerThumbnails,
                        onSelectLayer = onSelectLayer,
                        onToggleVisibility = onToggleLayerVisibility,
                        onToggleLock = onToggleLayerLock,
                        onMoveUp = onMoveLayerUp,
                        onMoveDown = onMoveLayerDown,
                        onDuplicate = onDuplicateLayer,
                        onDelete = onDeleteLayer,
                        onRename = onRenameLayer,
                        onOpacityChange = onLayerOpacityChange,
                        onBlendModeChange = onLayerBlendModeChange,
                        onTransformChange = onLayerTransformChange,
                        onResetTransform = onResetLayerTransform,
                        onUpdateColors = onUpdateLayerColors,
                        onAddImageLayer = onAddImageLayer,
                        onAddSolidBackdrop = onAddSolidBackdrop,
                        onAddGradientBackdrop = onAddGradientBackdrop,
                        onAddTextLayer = onAddTextLayer,
                        onFlattenVisible = onFlattenLayers,
                        onOpenCutoutForLayer = { onSelectTab(EditorToolTab.CUTOUT) },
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
                        onOpenExportCutout = onOpenExportCutout,
                    )
                }
            }
        }
    }
}
