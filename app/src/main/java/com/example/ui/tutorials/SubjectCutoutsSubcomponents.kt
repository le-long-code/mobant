package com.example.ui.tutorials

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.capture.SubjectCutoutConfig
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Interactive brush refinement mode for direct alpha-mask editing on [SubjectCutoutOverlay].
 */
internal enum class CutoutBrushMode(val label: String) {
    NONE("Select"),
    KEEP("Keep"),
    ERASE("Erase"),
}

internal enum class CutoutBrushSize(val label: String, val radiusNorm: Float) {
    SMALL("S", 0.025f),
    MEDIUM("M", 0.050f),
    LARGE("L", 0.090f),
}

/**
 * Draws a crisp M3-tinted transparency checkerboard behind cutout previews so white halos,
 * semi-transparent fringes, and alpha leaks are immediately visible.
 */
@Composable
internal fun Modifier.transparencyCheckerboard(
    cellSize: Dp = 8.dp,
    lightColor: Color = MaterialTheme.colorScheme.surface,
    darkColor: Color = MaterialTheme.colorScheme.surfaceVariant,
): Modifier = drawBehind {
    val cellPx = cellSize.toPx().coerceAtLeast(2f)
    val cols = ceil(size.width / cellPx).toInt()
    val rows = ceil(size.height / cellPx).toInt()
    drawRect(color = lightColor)
    for (r in 0 until rows) {
        val top = r * cellPx
        val h = minOf(cellPx, size.height - top)
        for (c in 0 until cols) {
            if ((r + c) and 1 == 1) {
                val left = c * cellPx
                val w = minOf(cellPx, size.width - left)
                drawRect(
                    color = darkColor,
                    topLeft = Offset(left, top),
                    size = Size(w, h),
                )
            }
        }
    }
}

/**
 * Expandable precision sliders for crop padding (bleed), alpha feathering, matte choke/erode,
 * edge margin, and connected-component despeckle cleanup.
 */
@Composable
internal fun SubjectCutoutAdvancedControls(
    config: SubjectCutoutConfig,
    enabled: Boolean,
    onConfigChange: (SubjectCutoutConfig) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 2.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        CompactSliderRow(
            label = "Padding ${config.cropPaddingPx}px",
            value = config.cropPaddingPx.toFloat(),
            valueRange = SubjectCutoutConfig.MIN_CROP_PADDING_PX.toFloat()..SubjectCutoutConfig.MAX_CROP_PADDING_PX.toFloat(),
            enabled = enabled,
            testTag = "cutout_padding_slider",
            onValueChange = { onConfigChange(config.copy(cropPaddingPx = it.roundToInt())) },
        )
        CompactSliderRow(
            label = "Feather ${(config.featherRange * 100f).roundToInt()}%",
            value = config.featherRange,
            valueRange = 0f..SubjectCutoutConfig.MAX_FEATHER_RANGE,
            enabled = enabled,
            testTag = "cutout_feather_slider",
            onValueChange = { next ->
                val snapped = (next * 20f).roundToInt() / 20f
                onConfigChange(config.copy(featherRange = snapped))
            },
        )
        CompactSliderRow(
            label = "Choke ${config.erodeIterations}px",
            value = config.erodeIterations.toFloat(),
            valueRange = 0f..SubjectCutoutConfig.MAX_ERODE_ITERATIONS.toFloat(),
            enabled = enabled,
            testTag = "cutout_erode_slider",
            onValueChange = { onConfigChange(config.copy(erodeIterations = it.roundToInt())) },
        )
        CompactSliderRow(
            label = "Edge ${(config.edgeMarginFraction * 100f).roundToInt()}%",
            value = config.edgeMarginFraction,
            valueRange = 0f..0.15f,
            enabled = enabled,
            testTag = "cutout_edge_margin_slider",
            onValueChange = { next ->
                val snapped = (next * 100f).roundToInt() / 100f
                onConfigChange(config.copy(edgeMarginFraction = snapped))
            },
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilterChip(
                selected = config.despeckle,
                onClick = { onConfigChange(config.copy(despeckle = !config.despeckle)) },
                enabled = enabled,
                label = { Text("Despeckle & fill holes", style = MaterialTheme.typography.labelSmall) },
                modifier = Modifier.testTag("cutout_despeckle_chip"),
            )
        }
    }
}

@Composable
private fun CompactSliderRow(
    label: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    enabled: Boolean,
    testTag: String,
    onValueChange: (Float) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(88.dp),
        )
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            enabled = enabled,
            modifier = Modifier
                .weight(1f)
                .testTag(testTag),
        )
    }
}

@Composable
internal fun CutoutRenameDialog(
    initialLabel: String,
    subjectNumber: Int,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var draft by remember(initialLabel) { mutableStateOf(initialLabel) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Label cutout #$subjectNumber") },
        text = {
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it.take(32) },
                label = { Text("Cutout name") },
                placeholder = { Text("e.g., Presenter, Product, Badge") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("cutout_rename_input"),
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(draft) },
                modifier = Modifier.testTag("cutout_rename_confirm_button"),
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("cutout_rename_cancel_button"),
            ) {
                Text("Cancel")
            }
        },
    )
}
