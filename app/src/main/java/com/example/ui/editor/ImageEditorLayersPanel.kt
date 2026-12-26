package com.example.ui.editor

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Flip
import androidx.compose.material.icons.filled.Gradient
import androidx.compose.material.icons.filled.LayersClear
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.image.EditorLayer
import com.example.data.image.EditorLayerType
import com.example.data.image.LayerBlendMode
import com.example.ui.tutorials.transparencyCheckerboard
import kotlin.math.roundToInt

private val BACKDROP_SWATCHES = listOf(
    0xFFFFFFFF.toInt(), // White
    0xFF0E141B.toInt(), // Obsidian
    0xFF006876.toInt(), // Cyan Teal
    0xFFFFCA28.toInt(), // Amber
    0xFFEF5350.toInt(), // Coral Red
    0xFF1E5F9B.toInt(), // Cobalt Blue
    0xFF26A69A.toInt(), // Mint
    0xFFAB47BC.toInt(), // Violet
)

private val GRADIENT_PRESETS = listOf(
    Triple("Studio", 0xFF132030.toInt(), 0xFF006876.toInt()),
    Triple("Sunset", 0xFFFF7043.toInt(), 0xFFFFCA28.toInt()),
    Triple("Aurora", 0xFF004F58.toInt(), 0xFF4DD0E1.toInt()),
    Triple("Clean", 0xFFF5F7FA.toInt(), 0xFFD0DAE5.toInt()),
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LayersToolPanel(
    editorState: ImageEditorUiState,
    layerThumbnails: Map<String, Bitmap>,
    onSelectLayer: (String) -> Unit,
    onToggleVisibility: (String) -> Unit,
    onToggleLock: (String) -> Unit,
    onMoveUp: (String) -> Unit,
    onMoveDown: (String) -> Unit,
    onDuplicate: (String) -> Unit,
    onDelete: (String) -> Unit,
    onRename: (String, String) -> Unit,
    onOpacityChange: (String, Float, Boolean) -> Unit,
    onBlendModeChange: (String, LayerBlendMode) -> Unit,
    onTransformChange: (layerId: String, scale: Float?, rotationDeg: Float?, flipH: Boolean?, commit: Boolean) -> Unit,
    onResetTransform: (String) -> Unit,
    onUpdateColors: (layerId: String, primaryArgb: Int, endArgb: Int?) -> Unit,
    onAddImageLayer: () -> Unit,
    onAddSolidBackdrop: (Int) -> Unit,
    onAddGradientBackdrop: (Int, Int, String) -> Unit,
    onAddTextLayer: () -> Unit,
    onFlattenVisible: () -> Unit,
    onOpenCutoutForLayer: () -> Unit,
) {
    val layersBottomToTop = editorState.recipe.layers
    val layersTopToBottom = remember(layersBottomToTop) { layersBottomToTop.asReversed() }
    val activeLayer = editorState.activeLayer
    var renameTarget by remember { mutableStateOf<EditorLayer?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHeader("Add Layer")
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            FilledTonalButton(
                onClick = onAddImageLayer,
                modifier = Modifier.testTag("editor_layer_add_image_button"),
            ) {
                Icon(Icons.Filled.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Image")
            }
            FilledTonalButton(
                onClick = { onAddSolidBackdrop(0xFFFFFFFF.toInt()) },
                modifier = Modifier.testTag("editor_layer_add_color_button"),
            ) {
                Icon(Icons.Filled.Palette, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Color")
            }
            FilledTonalButton(
                onClick = { onAddGradientBackdrop(0xFF132030.toInt(), 0xFF006876.toInt(), "Studio Gradient") },
                modifier = Modifier.testTag("editor_layer_add_gradient_button"),
            ) {
                Icon(Icons.Filled.Gradient, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Gradient")
            }
            FilledTonalButton(
                onClick = onAddTextLayer,
                modifier = Modifier.testTag("editor_layer_add_text_button"),
            ) {
                Icon(Icons.Filled.TextFields, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Text")
            }
        }

        // Active layer properties
        if (activeLayer != null) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = activeLayer.name,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = { renameTarget = activeLayer },
                    modifier = Modifier.testTag("editor_layer_rename_button"),
                ) {
                    Icon(Icons.Filled.Edit, contentDescription = "Rename layer", modifier = Modifier.size(18.dp))
                }
                if (activeLayer.type == EditorLayerType.IMAGE) {
                    IconButton(
                        onClick = onOpenCutoutForLayer,
                        modifier = Modifier.testTag("editor_layer_cutout_shortcut"),
                    ) {
                        Icon(
                            Icons.Filled.ContentCut,
                            contentDescription = "Edit cutout mask",
                            tint = if (activeLayer.hasCutoutMask) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }

            // Opacity
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Opacity", style = MaterialTheme.typography.labelMedium)
                    Text(
                        "${(activeLayer.opacity * 100f).roundToInt()}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Slider(
                    value = activeLayer.opacity,
                    onValueChange = { onOpacityChange(activeLayer.id, it, false) },
                    onValueChangeFinished = { onOpacityChange(activeLayer.id, activeLayer.opacity, true) },
                    valueRange = 0f..1f,
                    modifier = Modifier.testTag("editor_layer_opacity_slider"),
                )
            }

            // Blend Mode
            SectionHeader("Blend Mode")
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                LayerBlendMode.entries.forEach { blend ->
                    FilterChip(
                        selected = activeLayer.blendMode == blend,
                        onClick = { onBlendModeChange(activeLayer.id, blend) },
                        label = { Text(blend.label, maxLines = 1) },
                        modifier = Modifier.testTag("editor_layer_blend_${blend.name.lowercase()}"),
                    )
                }
            }

            // Solid color / gradient swatches
            if (activeLayer.type == EditorLayerType.SOLID_COLOR) {
                SectionHeader("Backdrop Color")
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    BACKDROP_SWATCHES.forEach { argb ->
                        val selected = argb == activeLayer.solidColorArgb
                        Box(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(Color(argb))
                                .border(
                                    width = if (selected) 3.dp else 1.dp,
                                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                    shape = CircleShape,
                                )
                                .clickable { onUpdateColors(activeLayer.id, argb, null) },
                        )
                    }
                }
            } else if (activeLayer.type == EditorLayerType.GRADIENT) {
                SectionHeader("Gradient Presets")
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    GRADIENT_PRESETS.forEach { (label, c1, c2) ->
                        FilterChip(
                            selected = activeLayer.solidColorArgb == c1 && activeLayer.gradientEndColorArgb == c2,
                            onClick = { onUpdateColors(activeLayer.id, c1, c2) },
                            label = { Text(label) },
                        )
                    }
                }
            }

            // Spatial transform for Image & Text layers
            if (activeLayer.type == EditorLayerType.IMAGE || activeLayer.type == EditorLayerType.TEXT) {
                SectionHeader("Transform (Drag on canvas to move)")
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("Scale", style = MaterialTheme.typography.labelMedium)
                        Text(
                            "${(activeLayer.scale * 100f).roundToInt()}%",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Slider(
                        value = activeLayer.scale,
                        onValueChange = { onTransformChange(activeLayer.id, it, null, null, false) },
                        onValueChangeFinished = { onTransformChange(activeLayer.id, activeLayer.scale, null, null, true) },
                        valueRange = 0.2f..3f,
                        enabled = !activeLayer.locked,
                    )
                }
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("Rotate", style = MaterialTheme.typography.labelMedium)
                        Text(
                            "${activeLayer.rotationDegrees.roundToInt()}°",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Slider(
                        value = activeLayer.rotationDegrees,
                        onValueChange = { onTransformChange(activeLayer.id, null, it, null, false) },
                        onValueChangeFinished = { onTransformChange(activeLayer.id, null, activeLayer.rotationDegrees, null, true) },
                        valueRange = -180f..180f,
                        enabled = !activeLayer.locked,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = { onTransformChange(activeLayer.id, null, null, !activeLayer.flipHorizontal, true) },
                        enabled = !activeLayer.locked,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Filled.Flip, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (activeLayer.flipHorizontal) "Flipped" else "Flip H")
                    }
                    OutlinedButton(
                        onClick = { onResetTransform(activeLayer.id) },
                        enabled = !activeLayer.locked && activeLayer.hasAnyTransform,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Filled.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Reset")
                    }
                }
            }
        }

        // Layer stack list (topmost first)
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SectionHeader("Layer Stack (${layersBottomToTop.size})")
            if (layersBottomToTop.size > 1) {
                TextButton(
                    onClick = onFlattenVisible,
                    enabled = !editorState.isSaving,
                    modifier = Modifier.testTag("editor_layer_flatten_button"),
                ) {
                    Icon(Icons.Filled.LayersClear, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Flatten")
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            layersTopToBottom.forEachIndexed { displayIdx, layer ->
                val isSelected = layer.id == activeLayer?.id
                val canMoveUp = displayIdx > 0
                val canMoveDown = displayIdx < layersTopToBottom.lastIndex
                val canDelete = layersBottomToTop.size > 1
                LayerRowCard(
                    layer = layer,
                    thumbnail = layerThumbnails[layer.id],
                    isSelected = isSelected,
                    canMoveUp = canMoveUp,
                    canMoveDown = canMoveDown,
                    canDelete = canDelete,
                    onSelect = { onSelectLayer(layer.id) },
                    onToggleVisibility = { onToggleVisibility(layer.id) },
                    onToggleLock = { onToggleLock(layer.id) },
                    onMoveUp = { onMoveUp(layer.id) },
                    onMoveDown = { onMoveDown(layer.id) },
                    onDuplicate = { onDuplicate(layer.id) },
                    onDelete = { onDelete(layer.id) },
                )
            }
        }
    }

    renameTarget?.let { target ->
        var draft by remember(target.id) { mutableStateOf(target.name) }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Rename Layer") },
            text = {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it.take(32) },
                    singleLine = true,
                    label = { Text("Layer name") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("editor_layer_rename_input"),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onRename(target.id, draft)
                        renameTarget = null
                    },
                    enabled = draft.isNotBlank(),
                    modifier = Modifier.testTag("editor_layer_rename_confirm"),
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun LayerRowCard(
    layer: EditorLayer,
    thumbnail: Bitmap?,
    isSelected: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    canDelete: Boolean,
    onSelect: () -> Unit,
    onToggleVisibility: () -> Unit,
    onToggleLock: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (isSelected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
        },
        border = BorderStroke(
            width = if (isSelected) 1.5.dp else 1.dp,
            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onSelect)
            .testTag("editor_layer_item_${layer.id}"),
    ) {
        Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .transparencyCheckerboard(cellSize = 6.dp)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    if (thumbnail != null && !thumbnail.isRecycled) {
                        Image(
                            bitmap = thumbnail.asImageBitmap(),
                            contentDescription = layer.name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(44.dp),
                        )
                    } else {
                        val icon = when (layer.type) {
                            EditorLayerType.IMAGE -> Icons.Filled.AddPhotoAlternate
                            EditorLayerType.SOLID_COLOR -> Icons.Filled.Palette
                            EditorLayerType.GRADIENT -> Icons.Filled.Gradient
                            EditorLayerType.TEXT -> Icons.Filled.TextFields
                            EditorLayerType.MARKUP -> Icons.Filled.Brush
                        }
                        Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
                    }
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = layer.name,
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = buildString {
                            append(layer.type.label)
                            append(" • ${(layer.opacity * 100f).roundToInt()}%")
                            if (layer.blendMode != LayerBlendMode.NORMAL) append(" • ${layer.blendMode.label}")
                            if (layer.hasCutoutMask) append(" • Cutout")
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (layer.hasCutoutMask) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                IconButton(onClick = onToggleVisibility) {
                    Icon(
                        if (layer.visible) Icons.Filled.Visibility else Icons.Filled.VisibilityOff,
                        contentDescription = if (layer.visible) "Hide layer" else "Show layer",
                        tint = if (layer.visible) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
                IconButton(onClick = onToggleLock) {
                    Icon(
                        if (layer.locked) Icons.Filled.Lock else Icons.Filled.LockOpen,
                        contentDescription = if (layer.locked) "Unlock layer" else "Lock layer",
                        tint = if (layer.locked) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            if (isSelected) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onMoveUp, enabled = canMoveUp) {
                        Icon(Icons.Filled.ArrowUpward, contentDescription = "Move layer up", modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = onMoveDown, enabled = canMoveDown) {
                        Icon(Icons.Filled.ArrowDownward, contentDescription = "Move layer down", modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = onDuplicate) {
                        Icon(Icons.Filled.ContentCopy, contentDescription = "Duplicate layer", modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = onDelete, enabled = canDelete) {
                        Icon(
                            Icons.Filled.Delete,
                            contentDescription = "Delete layer",
                            tint = if (canDelete) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}
