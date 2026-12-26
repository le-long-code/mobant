package com.example.ui.editor

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.SaveAs
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.image.CutoutExportMode
import com.example.data.image.CutoutExportOptions
import com.example.data.image.ExportResizePreset
import com.example.data.image.ImageExportFormat
import com.example.data.image.supportsAlphaExport
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CutoutExportDialog(
    options: CutoutExportOptions,
    activeTargetFolder: String,
    isSaving: Boolean,
    onOptionsChange: (CutoutExportOptions) -> Unit,
    onSaveToWorkspace: () -> Unit,
    onExportToTablet: () -> Unit,
    onShare: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Export Cutout Image") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SectionHeader("Export Scope")
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    CutoutExportMode.entries.forEach { mode ->
                        FilterChip(
                            selected = options.mode == mode,
                            onClick = { onOptionsChange(options.copy(mode = mode)) },
                            label = { Text(mode.label) },
                            modifier = Modifier.testTag("cutout_export_mode_${mode.name.lowercase()}"),
                        )
                    }
                }

                SectionHeader("Format")
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    ImageExportFormat.entries.forEach { fmt ->
                        FilterChip(
                            selected = options.format == fmt,
                            onClick = { onOptionsChange(options.copy(format = fmt)) },
                            label = { Text(fmt.label) },
                            modifier = Modifier.testTag("cutout_export_format_${fmt.name.lowercase()}"),
                        )
                    }
                }

                if (!supportsAlphaExport(options.format)) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "JPEG does not support transparency. Transparent regions will be filled with white.",
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }

                if (options.format.supportsQuality) {
                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                if (options.format == ImageExportFormat.WEBP && options.quality >= 100) {
                                    "Quality (Lossless)"
                                } else {
                                    "Quality"
                                },
                                style = MaterialTheme.typography.labelMedium,
                            )
                            Text(
                                "${options.quality}%",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        Slider(
                            value = options.quality.toFloat(),
                            onValueChange = { onOptionsChange(options.copy(quality = it.roundToInt())) },
                            valueRange = 50f..100f,
                        )
                    }
                }

                if (options.mode == CutoutExportMode.CUTOUT_ONLY) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Trim Transparent Edges", style = MaterialTheme.typography.labelLarge)
                            Text(
                                "Auto-crop tight around the cutout subject",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = options.trimToBounds,
                            onCheckedChange = { onOptionsChange(options.copy(trimToBounds = it)) },
                            modifier = Modifier.testTag("cutout_export_trim_switch"),
                        )
                    }

                    if (options.trimToBounds) {
                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text("Trim Padding", style = MaterialTheme.typography.labelMedium)
                                Text(
                                    "${options.paddingPx} px",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                            Slider(
                                value = options.paddingPx.toFloat(),
                                onValueChange = { onOptionsChange(options.copy(paddingPx = it.roundToInt())) },
                                valueRange = 0f..32f,
                            )
                        }
                    }
                }

                SectionHeader("Max Resolution")
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    ExportResizePreset.entries.forEach { preset ->
                        FilterChip(
                            selected = options.resizePreset == preset,
                            onClick = { onOptionsChange(options.copy(resizePreset = preset)) },
                            label = { Text(preset.label) },
                        )
                    }
                }

                Button(
                    onClick = onSaveToWorkspace,
                    enabled = !isSaving,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("cutout_export_workspace_button"),
                ) {
                    Icon(Icons.Filled.SaveAs, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Save to /$activeTargetFolder")
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilledTonalButton(
                        onClick = onExportToTablet,
                        enabled = !isSaving,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("cutout_export_tablet_button"),
                    ) {
                        Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("To Tablet")
                    }
                    OutlinedButton(
                        onClick = onShare,
                        enabled = !isSaving,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("cutout_export_share_button"),
                    ) {
                        Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Share")
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
    )
}
