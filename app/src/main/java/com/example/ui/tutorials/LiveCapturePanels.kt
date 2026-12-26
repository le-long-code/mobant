package com.example.ui.tutorials

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.capture.SmartCaptureConfig
import com.example.capture.formatCaptureInterval
import com.example.data.local.TutorialProjectEntity
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToLong

private val CAPTURE_INTERVAL_PRESETS_MS = listOf(
    100L,
    500L,
    1_000L,
    2_000L,
    5_000L,
    10_000L,
    30_000L,
    60_000L,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CaptureIntervalPicker(
    intervalMs: Long,
    onIntervalChange: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val clamped = TutorialProjectEntity.clampIntervalMs(intervalMs)
    val sliderFraction = remember(clamped) { intervalMsToSliderFraction(clamped) }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Capture Timer Interval",
                    style = MaterialTheme.typography.labelLarge,
                )
                Text(
                    text = "0.1s – 60s (log scale for precision)",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = { onIntervalChange(stepCaptureInterval(clamped, deltaSign = -1)) },
                    enabled = clamped > TutorialProjectEntity.MIN_CAPTURE_INTERVAL_MS,
                    modifier = Modifier.testTag("capture_timer_decrease_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Remove,
                        contentDescription = "Decrease capture interval",
                        modifier = Modifier.size(18.dp),
                    )
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                ) {
                    Text(
                        text = formatCaptureInterval(clamped),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                            .testTag("capture_timer_value_text"),
                    )
                }
                IconButton(
                    onClick = { onIntervalChange(stepCaptureInterval(clamped, deltaSign = +1)) },
                    enabled = clamped < TutorialProjectEntity.MAX_CAPTURE_INTERVAL_MS,
                    modifier = Modifier.testTag("capture_timer_increase_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Add,
                        contentDescription = "Increase capture interval",
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }

        Slider(
            value = sliderFraction,
            onValueChange = { fraction ->
                onIntervalChange(sliderFractionToIntervalMs(fraction))
            },
            valueRange = 0f..1f,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("capture_timer_slider"),
        )

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            CAPTURE_INTERVAL_PRESETS_MS.forEach { presetMs ->
                FilterChip(
                    selected = clamped == presetMs,
                    onClick = { onIntervalChange(presetMs) },
                    label = { Text(formatCaptureInterval(presetMs)) },
                    modifier = Modifier.testTag("capture_timer_preset_$presetMs"),
                )
            }
        }

        if (clamped < 1_000L) {
            Text(
                text = "Sub-second capture (< 1s) catches rapid UI animations, but increases battery and storage usage.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.testTag("capture_timer_subsecond_notice"),
            )
        }
    }
}

private val MIN_LN = ln(TutorialProjectEntity.MIN_CAPTURE_INTERVAL_MS.toDouble())
private val MAX_LN = ln(TutorialProjectEntity.MAX_CAPTURE_INTERVAL_MS.toDouble())

internal fun intervalMsToSliderFraction(intervalMs: Long): Float {
    val clamped = TutorialProjectEntity.clampIntervalMs(intervalMs)
    return ((ln(clamped.toDouble()) - MIN_LN) / (MAX_LN - MIN_LN)).toFloat().coerceIn(0f, 1f)
}

internal fun sliderFractionToIntervalMs(fraction: Float): Long {
    val rawMs = exp(MIN_LN + fraction.coerceIn(0f, 1f) * (MAX_LN - MIN_LN))
    val snapped = when {
        rawMs < 1_000.0 -> (rawMs / 100.0).roundToLong() * 100L
        rawMs < 5_000.0 -> (rawMs / 500.0).roundToLong() * 500L
        rawMs < 15_000.0 -> (rawMs / 1_000.0).roundToLong() * 1_000L
        else -> (rawMs / 5_000.0).roundToLong() * 5_000L
    }
    return TutorialProjectEntity.clampIntervalMs(snapped)
}

internal fun stepCaptureInterval(currentMs: Long, deltaSign: Int): Long {
    val step = when {
        currentMs < 1_000L || (deltaSign < 0 && currentMs == 1_000L) -> 100L
        currentMs < 5_000L || (deltaSign < 0 && currentMs == 5_000L) -> 500L
        currentMs < 15_000L || (deltaSign < 0 && currentMs == 15_000L) -> 1_000L
        else -> 5_000L
    }
    return TutorialProjectEntity.clampIntervalMs(currentMs + deltaSign * step)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SmartCaptureFiltersPanel(
    config: SmartCaptureConfig,
    onConfigChange: (SmartCaptureConfig) -> Unit,
    activeIntervalMs: Long = 10_000L,
    lastMetrics: List<com.example.capture.LayerRunMetric> = emptyList(),
    lastDurationMs: Long = 0L,
    modelPendingNotice: String? = null,
    modifier: Modifier = Modifier,
) {
    var showPipelineEditor by remember { mutableStateOf(false) }
    val enabledLayers = config.pipelineConfig.enabledLayers().size
    val costLabel = if (lastDurationMs > 0L) {
        "Layers ($enabledLayers) • ${lastDurationMs}ms"
    } else {
        "Layers ($enabledLayers)"
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Smart Capture Filters (On-Device)",
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.weight(1f),
            )
            FilterChip(
                selected = showPipelineEditor,
                onClick = { showPipelineEditor = true },
                label = { Text(costLabel) },
                leadingIcon = {
                    Icon(
                        imageVector = androidx.compose.material.icons.Icons.Filled.Layers,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                },
                modifier = Modifier.testTag("smart_open_pipeline_editor_chip"),
            )
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            FilterChip(
                selected = config.ignoreSystemBars,
                onClick = { onConfigChange(config.copy(ignoreSystemBars = !config.ignoreSystemBars).syncedFromLegacyToggles()) },
                label = { Text("Mask Status Bar") },
                modifier = Modifier.testTag("smart_filter_mask_bars"),
            )
            FilterChip(
                selected = config.detectRevisits,
                onClick = { onConfigChange(config.copy(detectRevisits = !config.detectRevisits).syncedFromLegacyToggles()) },
                label = { Text("Skip Revisits") },
                modifier = Modifier.testTag("smart_filter_revisits"),
            )
            FilterChip(
                selected = config.requireSettleFrame,
                onClick = { onConfigChange(config.copy(requireSettleFrame = !config.requireSettleFrame).syncedFromLegacyToggles()) },
                label = { Text("Settle Filter") },
                modifier = Modifier.testTag("smart_filter_settle"),
            )
            FilterChip(
                selected = config.skipBlankFrames,
                onClick = { onConfigChange(config.copy(skipBlankFrames = !config.skipBlankFrames).syncedFromLegacyToggles()) },
                label = { Text("Skip Blanks") },
                modifier = Modifier.testTag("smart_filter_blank"),
            )
            FilterChip(
                selected = config.autoSpotlightDiff,
                onClick = { onConfigChange(config.copy(autoSpotlightDiff = !config.autoSpotlightDiff).syncedFromLegacyToggles()) },
                label = { Text("Auto-Spotlight") },
                modifier = Modifier.testTag("smart_filter_auto_spotlight"),
            )
            FilterChip(
                selected = config.recursiveCropBorders,
                onClick = { onConfigChange(config.copy(recursiveCropBorders = !config.recursiveCropBorders).syncedFromLegacyToggles()) },
                label = { Text("Crop Borders") },
                modifier = Modifier.testTag("smart_filter_crop_borders"),
            )
        }
        Text(
            text = "Crop Borders recursively trims uniform margins. Open Layers to reorder or add Face Detection, OCR, PII Redact, Blur, or QR gates.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Text("Soft Step Cap", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            listOf(50 to "50", 100 to "100", 200 to "200", 0 to "Off").forEach { (cap, label) ->
                FilterChip(
                    selected = config.maxSessionSteps == cap,
                    onClick = { onConfigChange(config.copy(maxSessionSteps = cap)) },
                    label = { Text(label) },
                    modifier = Modifier.testTag("smart_cap_$cap"),
                )
            }
        }

        Text("Idle Auto-Pause", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            listOf(120_000L to "2m", 180_000L to "3m", 300_000L to "5m", 0L to "Off").forEach { (ms, label) ->
                FilterChip(
                    selected = config.idleAutoPauseMs == ms,
                    onClick = { onConfigChange(config.copy(idleAutoPauseMs = ms)) },
                    label = { Text(label) },
                    modifier = Modifier.testTag("smart_idle_$ms"),
                )
            }
        }
    }

    if (showPipelineEditor) {
        FramePipelineEditorSheet(
            smartConfig = config,
            activeIntervalMs = activeIntervalMs,
            lastMetrics = lastMetrics,
            lastDurationMs = lastDurationMs,
            modelPendingNotice = modelPendingNotice,
            onConfigChange = onConfigChange,
            onDismiss = { showPipelineEditor = false },
        )
    }
}
