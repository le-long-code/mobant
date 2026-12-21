package com.example.ui.tutorials

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddToQueue
import androidx.compose.material.icons.filled.Camera
import androidx.compose.material.icons.filled.CastConnected
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.ScreenShare
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.capture.CaptureConsentMode
import com.example.capture.LiveCaptureState
import com.example.capture.LiveCaptureStatus
import com.example.capture.formatCaptureInterval

@Composable
internal fun RecordingStatusHeader(
    liveCapture: LiveCaptureState,
    activeIntervalMs: Long,
    stepCount: Int,
    isSidebar: Boolean,
    isWide: Boolean,
    allowSmartFilters: Boolean,
    showTimerPicker: Boolean,
    showSmartFilters: Boolean,
    onToggleTimer: () -> Unit,
    onToggleFilters: () -> Unit,
    onPinQuickTile: () -> Unit,
) {
    val intervalLabel = formatCaptureInterval(activeIntervalMs)
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (liveCapture.isActive) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.30f)
        } else {
            MaterialTheme.colorScheme.surface
        },
        border = BorderStroke(
            width = 1.dp,
            color = when (liveCapture.status) {
                LiveCaptureStatus.CAPTURING -> MaterialTheme.colorScheme.primary
                LiveCaptureStatus.PAUSED -> MaterialTheme.colorScheme.tertiary
                LiveCaptureStatus.IDLE -> MaterialTheme.colorScheme.outlineVariant
            },
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = if (isSidebar) 8.dp else 12.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (isSidebar) 6.dp else 8.dp),
                modifier = Modifier.weight(1f),
            ) {
                RecordingPulseDot(status = liveCapture.status)
                Text(
                    text = when (liveCapture.status) {
                        LiveCaptureStatus.CAPTURING -> stringResource(R.string.tutorial_rec_badge)
                        LiveCaptureStatus.PAUSED -> stringResource(R.string.tutorial_paused_badge)
                        LiveCaptureStatus.IDLE -> stringResource(R.string.tutorial_ready_badge)
                    },
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = when (liveCapture.status) {
                        LiveCaptureStatus.CAPTURING -> MaterialTheme.colorScheme.primary
                        LiveCaptureStatus.PAUSED -> MaterialTheme.colorScheme.tertiary
                        LiveCaptureStatus.IDLE -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                )
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                ) {
                    Text(
                        text = "#$stepCount",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
                if (!isSidebar && liveCapture.isActive && liveCapture.totalSkippedCount > 0) {
                    Text(
                        text = "skip ${liveCapture.totalSkippedCount}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
                if (isWide && liveCapture.isActive && liveCapture.captureWidth > 0 && liveCapture.captureHeight > 0) {
                    Text(
                        text = "${liveCapture.captureWidth}×${liveCapture.captureHeight}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (showTimerPicker) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
                    },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(onClick = onToggleTimer)
                        .testTag("capture_timer_toggle_chip"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Timer,
                            contentDescription = stringResource(R.string.tutorial_cd_toggle_timer),
                            modifier = Modifier.size(15.dp),
                            tint = if (showTimerPicker) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                        Text(
                            text = intervalLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (showTimerPicker) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            maxLines = 1,
                        )
                    }
                }
                if (allowSmartFilters) {
                    IconButton(
                        onClick = onToggleFilters,
                        modifier = Modifier.testTag("capture_smart_filters_toggle_chip"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Tune,
                            contentDescription = stringResource(R.string.tutorial_cd_toggle_filters),
                            tint = if (showSmartFilters) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                if (!isSidebar) {
                    IconButton(
                        onClick = onPinQuickTile,
                        modifier = Modifier.testTag("tutorials_pin_qs_tile_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.AddToQueue,
                            contentDescription = stringResource(R.string.tutorial_cd_pin_qs_tile),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun RecordingInlineAlerts(
    liveCapture: LiveCaptureState,
    isSidebar: Boolean,
) {
    val lines = if (isSidebar) 1 else 2
    if (liveCapture.isActive && !liveCapture.isContentVisible) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.75f),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = stringResource(R.string.tutorial_target_hidden),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            )
        }
    }
    liveCapture.autoPausedReason?.takeIf { it.isNotBlank() }?.let { reason ->
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.75f),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = reason,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
                maxLines = lines,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            )
        }
    }
    liveCapture.errorMessage?.takeIf { it.isNotBlank() }?.let { err ->
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = err,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
                maxLines = lines,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            )
        }
    }
}

@Composable
internal fun RecordingTransportBar(
    liveCapture: LiveCaptureState,
    activeIntervalMs: Long,
    hasSteps: Boolean,
    isSidebar: Boolean,
    onSelectConsentMode: (CaptureConsentMode) -> Unit,
    onStartCapture: () -> Unit,
    onSnapNow: () -> Unit,
    onTogglePause: () -> Unit,
    onStopCapture: () -> Unit,
    onReviewInEdit: () -> Unit,
) {
    val isPaused = liveCapture.status == LiveCaptureStatus.PAUSED
    val intervalLabel = formatCaptureInterval(activeIntervalMs)

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        if (!liveCapture.isActive) {
            Column(
                modifier = Modifier.padding(if (isSidebar) 8.dp else 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (!isSidebar) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = liveCapture.consentMode == CaptureConsentMode.USER_CHOICE,
                            onClick = { onSelectConsentMode(CaptureConsentMode.USER_CHOICE) },
                            label = { Text("App or Screen", maxLines = 1) },
                            leadingIcon = {
                                Icon(Icons.Filled.CastConnected, contentDescription = null, modifier = Modifier.size(16.dp))
                            },
                            modifier = Modifier.testTag("capture_mode_user_choice"),
                        )
                        FilterChip(
                            selected = liveCapture.consentMode == CaptureConsentMode.FULL_SCREEN_ONLY,
                            onClick = { onSelectConsentMode(CaptureConsentMode.FULL_SCREEN_ONLY) },
                            label = { Text("Full Screen", maxLines = 1) },
                            leadingIcon = {
                                Icon(Icons.Filled.ScreenShare, contentDescription = null, modifier = Modifier.size(16.dp))
                            },
                            modifier = Modifier.testTag("capture_mode_full_screen"),
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Button(
                        onClick = onStartCapture,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("tutorials_start_live_capture_button"),
                    ) {
                        Icon(Icons.Filled.ScreenShare, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (isSidebar) intervalLabel else "${stringResource(R.string.tutorial_start_capture)} ($intervalLabel)",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (hasSteps && !isSidebar) {
                        OutlinedButton(
                            onClick = onReviewInEdit,
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("recording_review_edit_button"),
                        ) {
                            Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.tutorial_review_edit), maxLines = 1)
                        }
                    }
                }
            }
        } else if (isSidebar) {
            // Icon-first transport row so buttons never crush or wrap on narrow split-screen sidebars
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilledTonalIconButton(
                    onClick = onSnapNow,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("tutorials_capture_snap_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Camera,
                        contentDescription = stringResource(R.string.tutorial_cd_snap_now),
                        modifier = Modifier.size(20.dp),
                    )
                }
                FilledTonalIconButton(
                    onClick = onTogglePause,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("tutorials_capture_pause_button"),
                ) {
                    Icon(
                        imageVector = if (isPaused) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                        contentDescription = stringResource(R.string.tutorial_cd_pause_resume),
                        modifier = Modifier.size(22.dp),
                    )
                }
                FilledIconButton(
                    onClick = onStopCapture,
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("tutorials_capture_stop_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Stop,
                        contentDescription = stringResource(R.string.tutorial_cd_stop_capture),
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilledTonalButton(
                    onClick = onSnapNow,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("tutorials_capture_snap_button"),
                ) {
                    Icon(Icons.Filled.Camera, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.tutorial_snap_short), maxLines = 1)
                }
                OutlinedButton(
                    onClick = onTogglePause,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("tutorials_capture_pause_button"),
                ) {
                    Icon(
                        imageVector = if (isPaused) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(if (isPaused) R.string.tutorial_resume_short else R.string.tutorial_pause_short),
                        maxLines = 1,
                    )
                }
                OutlinedButton(
                    onClick = onStopCapture,
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("tutorials_capture_stop_button"),
                ) {
                    Icon(Icons.Filled.Stop, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.tutorial_stop_short), maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun RecordingPulseDot(status: LiveCaptureStatus) {
    val transition = rememberInfiniteTransition(label = "rec_panel_dot")
    val pulse by transition.animateFloat(
        initialValue = 1f,
        targetValue = 0.28f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 800),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "rec_panel_dot_alpha",
    )
    val color = when (status) {
        LiveCaptureStatus.CAPTURING -> MaterialTheme.colorScheme.primary
        LiveCaptureStatus.PAUSED -> MaterialTheme.colorScheme.tertiary
        LiveCaptureStatus.IDLE -> MaterialTheme.colorScheme.outline
    }
    Box(
        modifier = Modifier
            .size(10.dp)
            .clip(CircleShape)
            .alpha(if (status == LiveCaptureStatus.CAPTURING) pulse else 1f)
            .background(color),
    )
}
