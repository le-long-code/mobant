package com.example.ui.tutorials

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.filled.AddToQueue
import androidx.compose.material.icons.filled.Camera
import androidx.compose.material.icons.filled.CastConnected
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.ScreenShare
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.capture.CaptureConsentMode
import com.example.capture.LiveCaptureState
import com.example.capture.LiveCaptureStatus
import com.example.capture.SmartCaptureConfig
import com.example.capture.formatCaptureInterval

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LiveCaptureControlCard(
    liveCapture: LiveCaptureState,
    intervalMs: Long,
    onIntervalChange: (Long) -> Unit,
    onSelectConsentMode: (CaptureConsentMode) -> Unit,
    onStartCapture: () -> Unit,
    onSnapNow: () -> Unit,
    onTogglePause: () -> Unit,
    onStopCapture: () -> Unit,
    onPinQuickTile: () -> Unit,
    onSmartConfigChange: (SmartCaptureConfig) -> Unit = {},
    allowSmartFilters: Boolean = true,
    compactDocked: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val isActive = liveCapture.isActive
    val isPaused = liveCapture.status == LiveCaptureStatus.PAUSED
    val activeIntervalMs = if (isActive) liveCapture.intervalMs else intervalMs
    val intervalLabel = formatCaptureInterval(activeIntervalMs)
    val smartConfig = liveCapture.smartConfig
    var showTimerPicker by remember { mutableStateOf(false) }
    var showSmartFilters by remember { mutableStateOf(false) }

    val borderColor by animateColorAsState(
        targetValue = when (liveCapture.status) {
            LiveCaptureStatus.CAPTURING -> MaterialTheme.colorScheme.primary
            LiveCaptureStatus.PAUSED -> MaterialTheme.colorScheme.tertiary
            LiveCaptureStatus.IDLE -> MaterialTheme.colorScheme.outlineVariant
        },
        label = "capture_card_border",
    )

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("tutorials_live_capture_card"),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isActive) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f)
            } else {
                MaterialTheme.colorScheme.surface
            },
        ),
        border = BorderStroke(if (isActive) 1.5.dp else 1.dp, borderColor),
    ) {
        Column(
            modifier = Modifier.padding(if (compactDocked) 12.dp else 14.dp),
            verticalArrangement = Arrangement.spacedBy(if (compactDocked) 8.dp else 10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    CaptureStatusDot(status = liveCapture.status)
                    Column {
                        Text(
                            text = when (liveCapture.status) {
                                LiveCaptureStatus.CAPTURING -> "Live Capture • $intervalLabel"
                                LiveCaptureStatus.PAUSED -> "Capture Paused • $intervalLabel"
                                LiveCaptureStatus.IDLE -> "Live Screen Capture"
                            },
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = if (isActive) {
                                liveCapture.tutorialTitle.ifBlank { "Active Session" }
                            } else {
                                "Every $intervalLabel • skips duplicate frames"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    FilterChip(
                        selected = showTimerPicker,
                        onClick = {
                            showTimerPicker = !showTimerPicker
                            if (showTimerPicker) showSmartFilters = false
                        },
                        label = { Text(intervalLabel) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Filled.Timer,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        },
                        trailingIcon = {
                            Icon(
                                imageVector = if (showTimerPicker) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        },
                        modifier = Modifier.testTag("capture_timer_toggle_chip"),
                    )

                    if (allowSmartFilters) {
                        FilterChip(
                            selected = showSmartFilters,
                            onClick = {
                                showSmartFilters = !showSmartFilters
                                if (showSmartFilters) showTimerPicker = false
                            },
                            label = { Text("Smart") },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Filled.Tune,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            },
                            modifier = Modifier.testTag("capture_smart_filters_toggle_chip"),
                        )
                    }

                    if (!compactDocked) {
                        TextButton(
                            onClick = onPinQuickTile,
                            modifier = Modifier.testTag("tutorials_pin_qs_tile_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.AddToQueue,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text("QS Tile")
                        }
                    } else {
                        IconButton(
                            onClick = onPinQuickTile,
                            modifier = Modifier.testTag("tutorials_pin_qs_tile_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.AddToQueue,
                                contentDescription = "Add Quick Settings tile",
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }

            AnimatedVisibility(visible = showTimerPicker) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    CaptureIntervalPicker(
                        intervalMs = activeIntervalMs,
                        onIntervalChange = onIntervalChange,
                        modifier = Modifier.padding(10.dp),
                    )
                }
            }

            AnimatedVisibility(visible = allowSmartFilters && showSmartFilters) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    SmartCaptureFiltersPanel(
                        config = smartConfig,
                        onConfigChange = onSmartConfigChange,
                        activeIntervalMs = activeIntervalMs,
                        lastMetrics = liveCapture.lastPipelineMetrics,
                        lastDurationMs = liveCapture.lastPipelineDurationMs,
                        modelPendingNotice = liveCapture.modelPendingNotice,
                        modifier = Modifier.padding(10.dp),
                    )
                }
            }

            if (!isActive) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    FilterChip(
                        selected = liveCapture.consentMode == CaptureConsentMode.USER_CHOICE,
                        onClick = { onSelectConsentMode(CaptureConsentMode.USER_CHOICE) },
                        label = { Text("App or Screen") },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Filled.CastConnected,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        },
                        modifier = Modifier.testTag("capture_mode_user_choice"),
                    )
                    FilterChip(
                        selected = liveCapture.consentMode == CaptureConsentMode.FULL_SCREEN_ONLY,
                        onClick = { onSelectConsentMode(CaptureConsentMode.FULL_SCREEN_ONLY) },
                        label = { Text("Full Screen") },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Filled.ScreenShare,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        },
                        modifier = Modifier.testTag("capture_mode_full_screen"),
                    )
                }

                Button(
                    onClick = onStartCapture,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("tutorials_start_live_capture_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.ScreenShare,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Start Live Capture ($intervalLabel)")
                }
            } else {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    CaptureMetricBadge(
                        label = "Captured: ${liveCapture.capturedCount}",
                        highlighted = true,
                    )
                    CaptureMetricBadge(
                        label = "Skipped: ${liveCapture.totalSkippedCount}",
                        highlighted = false,
                    )
                    if (liveCapture.skippedRevisitCount > 0) {
                        CaptureMetricBadge(
                            label = "Revisit: ${liveCapture.skippedRevisitCount}",
                            highlighted = false,
                        )
                    }
                    if (liveCapture.skippedBlankCount > 0) {
                        CaptureMetricBadge(
                            label = "Blank: ${liveCapture.skippedBlankCount}",
                            highlighted = false,
                        )
                    }
                    if (liveCapture.captureWidth > 0 && liveCapture.captureHeight > 0) {
                        CaptureMetricBadge(
                            label = "${liveCapture.captureWidth}×${liveCapture.captureHeight}",
                            highlighted = false,
                        )
                    }
                    if (!liveCapture.isContentVisible) {
                        CaptureMetricBadge(
                            label = "Target Hidden",
                            highlighted = false,
                        )
                    }
                }

                liveCapture.autoPausedReason?.takeIf { it.isNotBlank() }?.let { reason ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = reason,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                    }
                }

                if (liveCapture.lastFrameSummary.isNotBlank()) {
                    Text(
                        text = liveCapture.lastFrameSummary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = if (compactDocked) 1 else 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilledTonalButton(
                        onClick = onSnapNow,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("tutorials_capture_snap_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Camera,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Snap Now", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = onTogglePause,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("tutorials_capture_pause_button"),
                    ) {
                        Icon(
                            imageVector = if (isPaused) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(if (isPaused) "Resume" else "Pause", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = onStopCapture,
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.error,
                        ),
                        modifier = Modifier.testTag("tutorials_capture_stop_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Stop,
                            contentDescription = "Stop live capture",
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("Stop", maxLines = 1)
                    }
                }
            }

            liveCapture.errorMessage?.takeIf { it.isNotBlank() }?.let { err ->
                Text(
                    text = err,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}


@Composable
private fun CaptureStatusDot(status: LiveCaptureStatus) {
    val pulseTransition = rememberInfiniteTransition(label = "capture_dot_pulse")
    val pulseAlpha by pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = 0.3f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 850),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "pulse_alpha",
    )

    val dotColor = when (status) {
        LiveCaptureStatus.CAPTURING -> MaterialTheme.colorScheme.primary
        LiveCaptureStatus.PAUSED -> MaterialTheme.colorScheme.tertiary
        LiveCaptureStatus.IDLE -> MaterialTheme.colorScheme.outline
    }

    Box(
        modifier = Modifier
            .size(10.dp)
            .clip(CircleShape)
            .alpha(if (status == LiveCaptureStatus.CAPTURING) pulseAlpha else 1f)
            .background(dotColor),
    )
}


@Composable
private fun CaptureMetricBadge(
    label: String,
    highlighted: Boolean,
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (highlighted) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
        },
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (highlighted) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}
