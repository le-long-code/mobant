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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.RotateLeft
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.BlurOn
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Circle
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.CropSquare
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Flip
import androidx.compose.material.icons.filled.Highlight
import androidx.compose.material.icons.filled.NorthEast
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.SaveAs
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import com.example.data.image.CropAspectRatio
import com.example.data.image.ExportResizePreset
import com.example.data.image.ImageAdjustments
import com.example.data.image.ImageExportFormat
import com.example.data.image.ImageFilterPreset
import com.example.data.image.ImageTransformState
import com.example.data.image.MarkupTool
import com.example.data.image.NormalizedCropRect
import kotlin.math.roundToInt

private val MARKUP_SWATCHES = listOf(
    0xFFEF5350.toInt(), // Red
    0xFFFFCA28.toInt(), // Amber
    0xFF4DD0E1.toInt(), // Cyan
    0xFF26A69A.toInt(), // Teal
    0xFF42A5F5.toInt(), // Blue
    0xFFAB47BC.toInt(), // Violet
    0xFFFFFFFF.toInt(), // White
    0xFF101820.toInt(), // Obsidian
)

@Composable
fun AdjustToolPanel(
    adjustments: ImageAdjustments,
    onAutoEnhance: () -> Unit,
    onReset: () -> Unit,
    onBeginDrag: () -> Unit,
    onUpdate: ((ImageAdjustments) -> ImageAdjustments) -> Unit,
    onCommitDrag: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilledTonalButton(
                onClick = onAutoEnhance,
                modifier = Modifier.testTag("editor_auto_enhance_button"),
            ) {
                Icon(Icons.Filled.AutoFixHigh, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Auto Enhance")
            }
            TextButton(
                onClick = onReset,
                enabled = !adjustments.isDefault,
            ) {
                Icon(Icons.Filled.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Reset")
            }
        }

        SectionHeader("Light & Tone")
        AdjustmentSlider("Exposure", adjustments.exposure, -100f..100f, onBeginDrag, onCommitDrag) { v ->
            onUpdate { it.copy(exposure = v) }
        }
        AdjustmentSlider("Brightness", adjustments.brightness, -100f..100f, onBeginDrag, onCommitDrag) { v ->
            onUpdate { it.copy(brightness = v) }
        }
        AdjustmentSlider("Contrast", adjustments.contrast, -100f..100f, onBeginDrag, onCommitDrag) { v ->
            onUpdate { it.copy(contrast = v) }
        }
        AdjustmentSlider("Highlights", adjustments.highlights, -100f..100f, onBeginDrag, onCommitDrag) { v ->
            onUpdate { it.copy(highlights = v) }
        }
        AdjustmentSlider("Shadows", adjustments.shadows, -100f..100f, onBeginDrag, onCommitDrag) { v ->
            onUpdate { it.copy(shadows = v) }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        SectionHeader("Color")
        AdjustmentSlider("Saturation", adjustments.saturation, -100f..100f, onBeginDrag, onCommitDrag) { v ->
            onUpdate { it.copy(saturation = v) }
        }
        AdjustmentSlider("Vibrance", adjustments.vibrance, -100f..100f, onBeginDrag, onCommitDrag) { v ->
            onUpdate { it.copy(vibrance = v) }
        }
        AdjustmentSlider("Warmth", adjustments.warmth, -100f..100f, onBeginDrag, onCommitDrag) { v ->
            onUpdate { it.copy(warmth = v) }
        }
        AdjustmentSlider("Tint", adjustments.tint, -100f..100f, onBeginDrag, onCommitDrag) { v ->
            onUpdate { it.copy(tint = v) }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        SectionHeader("Detail & Effects")
        AdjustmentSlider("Sharpen", adjustments.sharpen, 0f..100f, onBeginDrag, onCommitDrag) { v ->
            onUpdate { it.copy(sharpen = v) }
        }
        AdjustmentSlider("Blur", adjustments.blur, 0f..100f, onBeginDrag, onCommitDrag) { v ->
            onUpdate { it.copy(blur = v) }
        }
        AdjustmentSlider("Vignette", adjustments.vignette, 0f..100f, onBeginDrag, onCommitDrag) { v ->
            onUpdate { it.copy(vignette = v) }
        }
        AdjustmentSlider("Fade", adjustments.fade, 0f..100f, onBeginDrag, onCommitDrag) { v ->
            onUpdate { it.copy(fade = v) }
        }
        AdjustmentSlider("Film Grain", adjustments.grain, 0f..100f, onBeginDrag, onCommitDrag) { v ->
            onUpdate { it.copy(grain = v) }
        }
    }
}

@Composable
private fun AdjustmentSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onBeginDrag: () -> Unit,
    onCommitDrag: () -> Unit,
    onValueChange: (Float) -> Unit,
) {
    var dragging by remember { mutableStateOf(false) }
    val displayInt = value.roundToInt()
    val sign = if (range.start < 0f && displayInt > 0) "+" else ""
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, style = MaterialTheme.typography.labelMedium)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = "$sign$displayInt",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (displayInt != 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (displayInt != 0) {
                    Text(
                        text = "Reset",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clickable {
                                onBeginDrag()
                                onValueChange(0f)
                                onCommitDrag()
                            },
                    )
                }
            }
        }
        Slider(
            value = value,
            onValueChange = { next ->
                if (!dragging) {
                    dragging = true
                    onBeginDrag()
                }
                onValueChange(next)
            },
            onValueChangeFinished = {
                dragging = false
                onCommitDrag()
            },
            valueRange = range,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
fun FiltersToolPanel(
    selectedPreset: ImageFilterPreset,
    intensity: Float,
    thumbnails: Map<ImageFilterPreset, Bitmap>,
    onSelectPreset: (ImageFilterPreset) -> Unit,
    onBeginDrag: () -> Unit,
    onIntensityChange: (Float) -> Unit,
    onCommitDrag: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHeader("Color Grading Presets")
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ImageFilterPreset.entries.forEach { preset ->
                val isSelected = preset == selectedPreset
                val thumb = thumbnails[preset]
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(
                        width = if (isSelected) 2.dp else 1.dp,
                        color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                    ),
                    modifier = Modifier
                        .width(86.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { onSelectPreset(preset) }
                        .testTag("editor_filter_${preset.name.lowercase()}"),
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (thumb != null && !thumb.isRecycled) {
                            Image(
                                bitmap = thumb.asImageBitmap(),
                                contentDescription = preset.label,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(58.dp)
                                    .clip(RoundedCornerShape(9.dp)),
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(58.dp)
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                            )
                        }
                        Text(
                            text = preset.label,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }

        if (selectedPreset != ImageFilterPreset.ORIGINAL) {
            var dragging by remember { mutableStateOf(false) }
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Filter Strength", style = MaterialTheme.typography.labelMedium)
                    Text("${(intensity * 100).roundToInt()}%", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
                Slider(
                    value = intensity,
                    onValueChange = {
                        if (!dragging) {
                            dragging = true
                            onBeginDrag()
                        }
                        onIntensityChange(it)
                    },
                    onValueChangeFinished = {
                        dragging = false
                        onCommitDrag()
                    },
                    valueRange = 0f..1f,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CropToolPanel(
    cropRect: NormalizedCropRect,
    selectedRatio: CropAspectRatio,
    onSelectRatio: (CropAspectRatio) -> Unit,
    onResetCrop: () -> Unit,
    onApplyPreview: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHeader("Aspect Ratio")
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CropAspectRatio.entries.forEach { ratio ->
                FilterChip(
                    selected = ratio == selectedRatio,
                    onClick = { onSelectRatio(ratio) },
                    label = { Text(ratio.label) },
                    leadingIcon = if (ratio == selectedRatio) {
                        { Icon(Icons.Filled.Crop, contentDescription = null, modifier = Modifier.size(16.dp)) }
                    } else null,
                    modifier = Modifier.testTag("editor_crop_ratio_${ratio.name.lowercase()}"),
                )
            }
        }

        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = "Region: ${(cropRect.width * 100).roundToInt()}% × ${(cropRect.height * 100).roundToInt()}% " +
                    "at (${(cropRect.left * 100).roundToInt()}%, ${(cropRect.top * 100).roundToInt()}%)",
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(12.dp),
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = onResetCrop,
                enabled = !cropRect.isFullFrame,
                modifier = Modifier.weight(1f),
            ) {
                Icon(Icons.Filled.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Reset Crop")
            }
            Button(
                onClick = onApplyPreview,
                modifier = Modifier.weight(1f),
            ) {
                Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Preview Crop")
            }
        }
    }
}

@Composable
fun TransformToolPanel(
    transform: ImageTransformState,
    onRotateLeft: () -> Unit,
    onRotateRight: () -> Unit,
    onFlipHorizontal: () -> Unit,
    onFlipVertical: () -> Unit,
    onBeginDrag: () -> Unit,
    onStraightenChange: (Float) -> Unit,
    onCommitDrag: () -> Unit,
    onReset: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHeader("Orientation & Mirror")
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilledTonalButton(
                onClick = onRotateLeft,
                modifier = Modifier
                    .weight(1f)
                    .testTag("editor_rotate_left_button"),
            ) {
                Icon(Icons.AutoMirrored.Filled.RotateLeft, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("90° L")
            }
            FilledTonalButton(
                onClick = onRotateRight,
                modifier = Modifier
                    .weight(1f)
                    .testTag("editor_rotate_right_button"),
            ) {
                Icon(Icons.AutoMirrored.Filled.RotateRight, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("90° R")
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(
                onClick = onFlipHorizontal,
                modifier = Modifier
                    .weight(1f)
                    .testTag("editor_flip_h_button"),
            ) {
                Icon(Icons.Filled.Flip, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (transform.flipHorizontal) "Flip H ✓" else "Flip H")
            }
            OutlinedButton(
                onClick = onFlipVertical,
                modifier = Modifier
                    .weight(1f)
                    .testTag("editor_flip_v_button"),
            ) {
                Icon(Icons.Filled.Flip, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (transform.flipVertical) "Flip V ✓" else "Flip V")
            }
        }

        var dragging by remember { mutableStateOf(false) }
        Column {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("Straighten Angle", style = MaterialTheme.typography.labelMedium)
                Text(
                    text = String.format("%.1f°", transform.straightenDegrees),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Slider(
                value = transform.straightenDegrees,
                onValueChange = {
                    if (!dragging) {
                        dragging = true
                        onBeginDrag()
                    }
                    onStraightenChange(it)
                },
                onValueChangeFinished = {
                    dragging = false
                    onCommitDrag()
                },
                valueRange = -45f..45f,
            )
        }

        OutlinedButton(
            onClick = onReset,
            enabled = !transform.isDefault,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(Icons.Filled.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text("Reset Transform")
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MarkupToolPanel(
    activeTool: MarkupTool,
    activeColorArgb: Int,
    strokeWidthFraction: Float,
    markupCount: Int,
    onSelectTool: (MarkupTool) -> Unit,
    onSelectColor: (Int) -> Unit,
    onStrokeWidthChange: (Float) -> Unit,
    onOpenAddText: () -> Unit,
    onClearMarkup: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHeader("Annotation & Redaction")
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            MarkupTool.entries.forEach { tool ->
                val icon = when (tool) {
                    MarkupTool.PEN -> Icons.Filled.Brush
                    MarkupTool.HIGHLIGHTER -> Icons.Filled.Highlight
                    MarkupTool.ARROW -> Icons.Filled.NorthEast
                    MarkupTool.RECT -> Icons.Filled.CropSquare
                    MarkupTool.OVAL -> Icons.Filled.Circle
                    MarkupTool.REDACT -> Icons.Filled.BlurOn
                    MarkupTool.TEXT -> Icons.Filled.TextFields
                }
                FilterChip(
                    selected = activeTool == tool,
                    onClick = { onSelectTool(tool) },
                    leadingIcon = { Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    label = { Text(tool.label) },
                    modifier = Modifier.testTag("editor_markup_${tool.name.lowercase()}"),
                )
            }
        }

        if (activeTool == MarkupTool.TEXT) {
            Button(
                onClick = onOpenAddText,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("editor_add_text_overlay_button"),
            ) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Add Text Label")
            }
        }

        if (activeTool != MarkupTool.REDACT) {
            SectionHeader("Ink Color")
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                MARKUP_SWATCHES.forEach { argb ->
                    val selected = argb == activeColorArgb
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
                            .clickable { onSelectColor(argb) },
                    )
                }
            }
        }

        if (activeTool != MarkupTool.TEXT && activeTool != MarkupTool.REDACT) {
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Stroke Size", style = MaterialTheme.typography.labelMedium)
                    Text("${(strokeWidthFraction * 1000).roundToInt()}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
                Slider(
                    value = strokeWidthFraction,
                    onValueChange = onStrokeWidthChange,
                    valueRange = 0.004f..0.040f,
                )
            }
        }

        if (markupCount > 0) {
            OutlinedButton(
                onClick = onClearMarkup,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Filled.DeleteSweep, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Clear All Markup ($markupCount)")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExportToolPanel(
    editorState: ImageEditorUiState,
    activeTargetFolder: String,
    onSelectFormat: (ImageExportFormat) -> Unit,
    onQualityChange: (Int) -> Unit,
    onSelectResize: (ExportResizePreset) -> Unit,
    onOverwriteSource: () -> Unit,
    onSaveCopy: () -> Unit,
    onExportToTablet: () -> Unit,
    onShare: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHeader("Output Format")
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            ImageExportFormat.entries.forEach { fmt ->
                FilterChip(
                    selected = editorState.exportFormat == fmt,
                    onClick = { onSelectFormat(fmt) },
                    label = { Text(fmt.label) },
                    modifier = Modifier.testTag("editor_format_${fmt.name.lowercase()}"),
                )
            }
        }

        if (editorState.exportFormat.supportsQuality) {
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Compression Quality", style = MaterialTheme.typography.labelMedium)
                    Text("${editorState.exportQuality}%", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
                Slider(
                    value = editorState.exportQuality.toFloat(),
                    onValueChange = { onQualityChange(it.roundToInt()) },
                    valueRange = 10f..100f,
                )
            }
        }

        SectionHeader("Max Resolution")
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            ExportResizePreset.entries.forEach { preset ->
                FilterChip(
                    selected = editorState.exportResize == preset,
                    onClick = { onSelectResize(preset) },
                    label = { Text(preset.label) },
                )
            }
        }

        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Source: ${editorState.source?.displayName.orEmpty()}", style = MaterialTheme.typography.labelMedium)
                Text(
                    "Original: ${editorState.originalWidth}×${editorState.originalHeight} px → Current: ${editorState.outputWidth}×${editorState.outputHeight} px",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (editorState.source?.canOverwrite == true) {
            Button(
                onClick = onOverwriteSource,
                enabled = !editorState.isSaving,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("editor_overwrite_source_button"),
            ) {
                Icon(Icons.Filled.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Save Changes to Source")
            }
        }

        FilledTonalButton(
            onClick = onSaveCopy,
            enabled = !editorState.isSaving,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("editor_save_copy_button"),
        ) {
            Icon(Icons.Filled.SaveAs, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Save Copy to /$activeTargetFolder")
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(
                onClick = onExportToTablet,
                enabled = !editorState.isSaving,
                modifier = Modifier
                    .weight(1f)
                    .testTag("editor_export_tablet_button"),
            ) {
                Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("To Tablet")
            }
            OutlinedButton(
                onClick = onShare,
                enabled = !editorState.isSaving,
                modifier = Modifier
                    .weight(1f)
                    .testTag("editor_share_button"),
            ) {
                Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Share")
            }
        }

        AssistChip(
            onClick = onSaveCopy,
            label = { Text("Non-destructive recipe until saved") },
        )
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title.uppercase(),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 4.dp),
    )
}
