package com.example.ui.editor

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.Colorize
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.InvertColors
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.image.CutoutBackdropPreview
import com.example.data.image.CutoutBrushConfig
import com.example.data.image.CutoutEngineStatus
import com.example.data.image.CutoutRefineConfig
import com.example.data.image.CutoutToolMode
import com.example.data.image.CutoutWandConfig
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CutoutToolPanel(
    editorState: ImageEditorUiState,
    onSelectToolMode: (CutoutToolMode) -> Unit,
    onSelectBackdrop: (CutoutBackdropPreview) -> Unit,
    onRunAutoCutout: () -> Unit,
    onToggleSubject: (Int) -> Unit,
    onUpdateBrush: (CutoutBrushConfig) -> Unit,
    onUpdateWand: (CutoutWandConfig) -> Unit,
    onUpdateRefine: (CutoutRefineConfig, commit: Boolean) -> Unit,
    onInvertMask: () -> Unit,
    onToggleMaskEnabled: () -> Unit,
    onClearMask: () -> Unit,
    onExtractToLayer: () -> Unit,
    onOpenExportCutout: () -> Unit,
) {
    val activeLayer = editorState.activeLayer
    val hasMask = !activeLayer?.maskRelativePath.isNullOrBlank()
    val maskEnabled = activeLayer?.maskEnabled == true
    val mode = editorState.cutoutToolMode

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHeader("Cutout Mode")
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            CutoutToolMode.entries.forEach { tool ->
                val icon = when (tool) {
                    CutoutToolMode.AUTO -> Icons.Filled.AutoFixHigh
                    CutoutToolMode.KEEP -> Icons.Filled.Brush
                    CutoutToolMode.ERASE -> Icons.Filled.ContentCut
                    CutoutToolMode.WAND -> Icons.Filled.Colorize
                }
                FilterChip(
                    selected = mode == tool,
                    onClick = { onSelectToolMode(tool) },
                    leadingIcon = { Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    label = { Text(tool.label, maxLines = 1) },
                    modifier = Modifier.testTag("editor_cutout_mode_${tool.name.lowercase()}"),
                )
            }
        }

        // Primary mode controls
        when (mode) {
            CutoutToolMode.AUTO -> {
                Button(
                    onClick = onRunAutoCutout,
                    enabled = !editorState.isCutoutBusy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("editor_cutout_auto_detect_button"),
                ) {
                    if (editorState.isCutoutBusy && editorState.cutoutStatus == CutoutEngineStatus.DETECTING) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(18.dp),
                        )
                    } else {
                        Icon(Icons.Filled.AutoFixHigh, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(if (hasMask) "Re-Detect Subjects" else "Auto Remove Background")
                }

                if (editorState.cutoutCandidates.isNotEmpty()) {
                    SectionHeader("Detected Subjects")
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        editorState.cutoutCandidates.forEach { cand ->
                            FilterChip(
                                selected = cand.selected,
                                onClick = { onToggleSubject(cand.rawIndex) },
                                label = {
                                    Text("${cand.label} (${(cand.areaFraction * 100f).roundToInt()}%)")
                                },
                                modifier = Modifier.testTag("editor_cutout_subject_${cand.rawIndex}"),
                            )
                        }
                    }

                    val refine = editorState.cutoutRefineConfig
                    SectionHeader("Refine Auto Mask")
                    CutoutLabeledSlider(
                        label = "Threshold",
                        valueText = "${(refine.threshold * 100f).roundToInt()}%",
                        value = refine.threshold,
                        range = 0.25f..0.90f,
                        onValueChange = { onUpdateRefine(refine.copy(threshold = it), false) },
                        onValueChangeFinished = { onUpdateRefine(refine, true) },
                    )
                    CutoutLabeledSlider(
                        label = "Edge Feather",
                        valueText = "${(refine.feather * 100f).roundToInt()}%",
                        value = refine.feather,
                        range = 0f..0.25f,
                        onValueChange = { onUpdateRefine(refine.copy(feather = it), false) },
                        onValueChangeFinished = { onUpdateRefine(refine, true) },
                    )
                    CutoutLabeledSlider(
                        label = "Edge Choke",
                        valueText = "${refine.erodeIterations} px",
                        value = refine.erodeIterations.toFloat(),
                        range = 0f..3f,
                        onValueChange = { onUpdateRefine(refine.copy(erodeIterations = it.roundToInt()), false) },
                        onValueChangeFinished = { onUpdateRefine(refine, true) },
                    )
                    FilterChip(
                        selected = refine.despeckle,
                        onClick = { onUpdateRefine(refine.copy(despeckle = !refine.despeckle), true) },
                        label = { Text("Despeckle & fill holes") },
                        modifier = Modifier.testTag("editor_cutout_despeckle_chip"),
                    )
                }
            }

            CutoutToolMode.KEEP, CutoutToolMode.ERASE -> {
                val brush = editorState.cutoutBrushConfig
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = if (mode == CutoutToolMode.KEEP) {
                            "Paint over the canvas to restore hidden areas."
                        } else {
                            "Paint over the canvas to erase unwanted background."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(10.dp),
                    )
                }
                CutoutLabeledSlider(
                    label = "Brush Size",
                    valueText = "${(brush.radiusFraction * 1000f).roundToInt()}",
                    value = brush.radiusFraction,
                    range = 0.01f..0.16f,
                    onValueChange = { onUpdateBrush(brush.copy(radiusFraction = it)) },
                    onValueChangeFinished = {},
                )
                CutoutLabeledSlider(
                    label = "Brush Hardness",
                    valueText = "${(brush.hardness * 100f).roundToInt()}%",
                    value = brush.hardness,
                    range = 0.1f..1f,
                    onValueChange = { onUpdateBrush(brush.copy(hardness = it)) },
                    onValueChangeFinished = {},
                )
            }

            CutoutToolMode.WAND -> {
                val wand = editorState.cutoutWandConfig
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "Tap any background color on the image to punch it out cleanly.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(10.dp),
                    )
                }
                CutoutLabeledSlider(
                    label = "Color Tolerance",
                    valueText = "${(wand.tolerance * 100f).roundToInt()}%",
                    value = wand.tolerance,
                    range = 0.02f..0.75f,
                    onValueChange = { onUpdateWand(wand.copy(tolerance = it)) },
                    onValueChangeFinished = {},
                )
                CutoutLabeledSlider(
                    label = "Soft Edge",
                    valueText = "${(wand.feather * 100f).roundToInt()}%",
                    value = wand.feather,
                    range = 0f..0.30f,
                    onValueChange = { onUpdateWand(wand.copy(feather = it)) },
                    onValueChangeFinished = {},
                )
                FilterChip(
                    selected = wand.contiguous,
                    onClick = { onUpdateWand(wand.copy(contiguous = !wand.contiguous)) },
                    label = { Text(if (wand.contiguous) "Contiguous region" else "All matching color") },
                    modifier = Modifier.testTag("editor_cutout_wand_contiguous_chip"),
                )
            }
        }

        editorState.cutoutStatusMessage?.let { msg ->
            Surface(
                color = if (editorState.cutoutStatus == CutoutEngineStatus.ERROR ||
                    editorState.cutoutStatus == CutoutEngineStatus.MODEL_PENDING
                ) {
                    MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f)
                } else {
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = msg,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(10.dp),
                )
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        SectionHeader("Backdrop Preview")
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            CutoutBackdropPreview.entries.forEach { bg ->
                FilterChip(
                    selected = editorState.cutoutBackdropPreview == bg,
                    onClick = { onSelectBackdrop(bg) },
                    label = { Text(bg.label, maxLines = 1) },
                    modifier = Modifier.testTag("editor_cutout_backdrop_${bg.name.lowercase()}"),
                )
            }
        }

        if (hasMask) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            SectionHeader("Mask Actions")
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                OutlinedButton(
                    onClick = onInvertMask,
                    modifier = Modifier.testTag("editor_cutout_invert_button"),
                ) {
                    Icon(Icons.Filled.InvertColors, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (activeLayer?.maskInverted == true) "Un-Invert" else "Invert")
                }
                OutlinedButton(
                    onClick = onToggleMaskEnabled,
                    modifier = Modifier.testTag("editor_cutout_toggle_mask_button"),
                ) {
                    Icon(
                        if (maskEnabled) Icons.Filled.Visibility else Icons.Filled.VisibilityOff,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(if (maskEnabled) "Hide Mask" else "Show Mask")
                }
                OutlinedButton(
                    onClick = onClearMask,
                    modifier = Modifier.testTag("editor_cutout_clear_mask_button"),
                ) {
                    Icon(Icons.Filled.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Reset")
                }
            }

            FilledTonalButton(
                onClick = onExtractToLayer,
                enabled = !editorState.isCutoutBusy,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("editor_cutout_extract_layer_button"),
            ) {
                Icon(Icons.Filled.Layers, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Extract Cutout to New Layer")
            }

            // Highlighted Cutout Export Card
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "Cutout Ready to Export",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "Save transparent PNG/WebP with optional tight auto-trim padding.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(
                        onClick = onOpenExportCutout,
                        enabled = !editorState.isSaving && !editorState.isCutoutBusy,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("editor_cutout_export_button"),
                    ) {
                        Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Export Cutout Image")
                    }
                }
            }
        }
    }
}

@Composable
private fun CutoutLabeledSlider(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(label, style = MaterialTheme.typography.labelMedium)
            Text(valueText, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            onValueChangeFinished = onValueChangeFinished,
            valueRange = range,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
