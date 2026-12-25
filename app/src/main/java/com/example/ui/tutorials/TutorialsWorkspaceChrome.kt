package com.example.ui.tutorials

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.capture.CaptureConsentMode
import com.example.capture.LiveCaptureState
import com.example.capture.LiveCaptureStatus
import com.example.capture.SmartCaptureConfig
import com.example.core.profile.EffectiveProfileFeatures
import com.example.ui.profile.ProfileUpgradeHintPill
import com.example.ui.viewmodel.TutorialWorkspaceMode

@Composable
internal fun TutorialsEmptyZeroState(
    features: EffectiveProfileFeatures,
    liveCapture: LiveCaptureState,
    onIntervalChange: (Long) -> Unit,
    onCreateProject: () -> Unit,
    onCapturePhotos: () -> Unit,
    onSelectConsentMode: (CaptureConsentMode) -> Unit,
    onStartLiveCapture: () -> Unit,
    onSnapNow: () -> Unit,
    onTogglePause: () -> Unit,
    onStopCapture: () -> Unit,
    onPinQuickTile: () -> Unit,
    onSmartConfigChange: (SmartCaptureConfig) -> Unit,
    onImportPdf: () -> Unit,
    onOpenPdfRepo: () -> Unit,
    onCustomizeTools: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isSimplified = !features.tutorialScreenCapture && !features.tutorialAdvancedExport
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth(0.92f),
        ) {
            Column(
                modifier = Modifier.padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.AutoStories,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(48.dp),
                )
                Text("Tutorials", style = MaterialTheme.typography.headlineSmall)
                Text(
                    if (isSimplified) {
                        "Create a step-by-step guide from photos or camera shots, then present or export as PDF."
                    } else if (!features.tutorialAdvancedExport) {
                        "Create a step-by-step guide from live screen capture, camera stream, video frames, or photos, then present or export as PDF."
                    } else {
                        "Capture live screen walkthroughs, snap frames from a CameraX video stream, extract video frames, import photos/documents, paste clipboard images, or generate section title cards."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(
                        onClick = onCreateProject,
                        modifier = Modifier.testTag("tutorials_new_project_button"),
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("New Tutorial")
                    }
                    OutlinedButton(
                        onClick = onCapturePhotos,
                        modifier = Modifier.testTag("tutorials_capture_handoff_button"),
                    ) {
                        Icon(Icons.Filled.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Open Camera")
                    }
                }
                if (features.tutorialAdvancedExport) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        FilledTonalButton(
                            onClick = onOpenPdfRepo,
                            modifier = Modifier.testTag("tutorials_open_repo_zero_button"),
                        ) {
                            Icon(Icons.Filled.Verified, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("PDF Repo")
                        }
                        OutlinedButton(
                            onClick = onImportPdf,
                            modifier = Modifier.testTag("tutorials_import_pdf_zero_button"),
                        ) {
                            Icon(Icons.Filled.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Import PDF")
                        }
                    }
                }
            }
        }

        if (features.tutorialScreenCapture) {
            LiveCaptureControlCard(
                liveCapture = liveCapture,
                intervalMs = liveCapture.intervalMs,
                onIntervalChange = onIntervalChange,
                onSelectConsentMode = onSelectConsentMode,
                onStartCapture = onStartLiveCapture,
                onSnapNow = onSnapNow,
                onTogglePause = onTogglePause,
                onStopCapture = onStopCapture,
                onPinQuickTile = onPinQuickTile,
                onSmartConfigChange = onSmartConfigChange,
                allowSmartFilters = features.tutorialSmartCaptureFilters,
                modifier = Modifier.fillMaxWidth(0.92f),
            )
        } else {
            ProfileUpgradeHintPill(
                text = "Screen capture, OCR, and PDF import are hidden on this profile.",
                onAction = onCustomizeTools,
                modifier = Modifier.fillMaxWidth(0.92f),
            )
        }
    }
}

@Composable
internal fun TutorialWorkspaceModeBar(
    mode: TutorialWorkspaceMode,
    liveCapture: LiveCaptureState,
    stepCount: Int,
    isSidebar: Boolean,
    onSelectMode: (TutorialWorkspaceMode) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("tutorial_mode_switcher"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Start,
    ) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Row(
                modifier = Modifier.padding(2.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TutorialModeSegment(
                    selected = mode == TutorialWorkspaceMode.RECORD,
                    label = if (liveCapture.isActive && isSidebar) {
                        "#$stepCount"
                    } else {
                        stringResource(R.string.tutorial_mode_record)
                    },
                    icon = Icons.Filled.FiberManualRecord,
                    iconTint = if (liveCapture.status == LiveCaptureStatus.CAPTURING) {
                        MaterialTheme.colorScheme.primary
                    } else if (liveCapture.status == LiveCaptureStatus.PAUSED) {
                        MaterialTheme.colorScheme.tertiary
                    } else if (mode == TutorialWorkspaceMode.RECORD) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    showBadge = liveCapture.isActive && !isSidebar,
                    badgeText = "#$stepCount",
                    onClick = { onSelectMode(TutorialWorkspaceMode.RECORD) },
                    modifier = Modifier.testTag("tutorial_mode_record_tab"),
                )
                TutorialModeSegment(
                    selected = mode == TutorialWorkspaceMode.EDIT,
                    label = stringResource(R.string.tutorial_mode_edit),
                    icon = Icons.Filled.Edit,
                    iconTint = if (mode == TutorialWorkspaceMode.EDIT) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    showBadge = false,
                    badgeText = "",
                    onClick = { onSelectMode(TutorialWorkspaceMode.EDIT) },
                    modifier = Modifier.testTag("tutorial_mode_edit_tab"),
                )
            }
        }
    }
}

@Composable
internal fun RecordModeChip(
    liveCapture: LiveCaptureState,
    stepCount: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val dotTint = when {
        liveCapture.status == LiveCaptureStatus.CAPTURING -> MaterialTheme.colorScheme.error
        liveCapture.status == LiveCaptureStatus.PAUSED -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (liveCapture.isActive) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.8f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
        },
        border = BorderStroke(
            width = 1.dp,
            color = if (liveCapture.isActive) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
            } else {
                MaterialTheme.colorScheme.outlineVariant
            },
        ),
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .testTag("tutorial_mode_record_tab"),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = Icons.Filled.FiberManualRecord,
                contentDescription = stringResource(R.string.tutorial_mode_record),
                tint = dotTint,
                modifier = Modifier.size(12.dp),
            )
            Text(
                text = if (liveCapture.isActive) {
                    "${stringResource(R.string.tutorial_switch_record_short)} #$stepCount"
                } else {
                    stringResource(R.string.tutorial_switch_record_short)
                },
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = if (liveCapture.isActive) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun TutorialModeSegment(
    selected: Boolean,
    label: String,
    icon: ImageVector,
    iconTint: Color,
    showBadge: Boolean,
    badgeText: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (selected) MaterialTheme.colorScheme.surface else Color.Transparent,
        border = if (selected) BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)) else null,
        tonalElevation = if (selected) 1.dp else 0.dp,
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(14.dp),
            )
            Spacer(Modifier.width(5.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                ),
                color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (showBadge) {
                Spacer(Modifier.width(5.dp))
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                ) {
                    Text(
                        text = badgeText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                    )
                }
            }
        }
    }
}

@Composable
internal fun LiveRecordingReturnBanner(
    liveCapture: LiveCaptureState,
    stepCount: Int,
    isSidebar: Boolean,
    onReturnToRecording: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)),
        modifier = Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onReturnToRecording)
            .testTag("tutorial_return_to_recording_banner"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f),
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(
                            if (liveCapture.status == LiveCaptureStatus.PAUSED) {
                                MaterialTheme.colorScheme.tertiary
                            } else {
                                MaterialTheme.colorScheme.primary
                            },
                        ),
                )
                Text(
                    text = if (isSidebar) {
                        "${stringResource(R.string.tutorial_rec_badge)} #$stepCount"
                    } else {
                        stringResource(R.string.tutorial_recording_active_banner, stepCount)
                    },
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = stringResource(R.string.tutorial_mode_record),
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
            )
        }
    }
}
