package com.example.ui.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BlurOn
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.Circle
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.CropSquare
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Highlight
import androidx.compose.material.icons.filled.NorthEast
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.SaveAs
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.image.ExportResizePreset
import com.example.data.image.ImageExportFormat
import com.example.data.image.MarkupTool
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
    onOpenExportCutout: () -> Unit,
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

        if (editorState.hasAnyCutout || editorState.recipe.layers.size > 1) {
            FilledTonalButton(
                onClick = onOpenExportCutout,
                enabled = !editorState.isSaving,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("editor_export_cutout_button"),
            ) {
                Icon(Icons.Filled.ContentCut, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (editorState.hasAnyCutout) "Export Cutout Image (Transparent)" else "Export Active Layer")
            }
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
