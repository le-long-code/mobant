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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddToQueue
import androidx.compose.material.icons.filled.Camera
import androidx.compose.material.icons.filled.CastConnected
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.ScreenShare
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.capture.CaptureConsentMode
import com.example.capture.LiveCaptureState
import com.example.capture.LiveCaptureStatus
import com.example.capture.SmartCaptureConfig
import com.example.capture.formatCaptureInterval
import com.example.core.profile.EffectiveProfileFeatures
import com.example.data.local.TutorialProjectEntity
import com.example.data.local.TutorialStepEntity
import java.io.File
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun TutorialRecordingPanel(
    features: EffectiveProfileFeatures,
    selectedProject: TutorialProjectEntity,
    steps: List<TutorialStepEntity>,
    liveCapture: LiveCaptureState,
    cacheBustToken: Long,
    resolveImageFile: (String) -> File,
    onIntervalChange: (Long) -> Unit,
    onSelectConsentMode: (CaptureConsentMode) -> Unit,
    onStartCapture: () -> Unit,
    onSnapNow: () -> Unit,
    onTogglePause: () -> Unit,
    onStopCapture: () -> Unit,
    onPinQuickTile: () -> Unit,
    onSmartConfigChange: (SmartCaptureConfig) -> Unit,
    onQuickDeleteStep: (TutorialStepEntity) -> Unit,
    onQuickToggleIncludeStep: (TutorialStepEntity) -> Unit,
    onOpenInEdit: (TutorialStepEntity) -> Unit,
    modifier: Modifier = Modifier,
) {
    val activeIntervalMs = if (liveCapture.isActive) liveCapture.intervalMs else selectedProject.captureIntervalMs
    var showTimerPicker by remember { mutableStateOf(false) }
    var showSmartFilters by remember { mutableStateOf(false) }
    var newestFirst by remember { mutableStateOf(true) }
    var pinnedStepId by remember { mutableStateOf<Long?>(null) }

    // Clear stale pin if the pinned frame was deleted
    LaunchedEffect(steps) {
        if (pinnedStepId != null && steps.none { it.id == pinnedStepId }) {
            pinnedStepId = null
        }
    }

    // Pulse border on each newly captured screenshot
    var flashActive by remember { mutableStateOf(false) }
    var lastSeenCount by remember { mutableIntStateOf(steps.size) }
    LaunchedEffect(steps.size, liveCapture.lastCapturedStepId) {
        if (steps.size > lastSeenCount && liveCapture.isActive) {
            flashActive = true
            delay(360)
            flashActive = false
        }
        lastSeenCount = steps.size
    }

    val latestStep = remember(steps, liveCapture.lastCapturedStepId) {
        steps.find { it.id == liveCapture.lastCapturedStepId } ?: steps.lastOrNull()
    }
    val inspectedStep = remember(steps, pinnedStepId, latestStep) {
        steps.find { it.id == pinnedStepId } ?: latestStep
    }
    val isViewingLatest = pinnedStepId == null || inspectedStep?.id == latestStep?.id
    val orderedThumbnails = remember(steps, newestFirst) {
        if (newestFirst) steps.asReversed() else steps
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .testTag("tutorials_live_capture_card"),
    ) {
        val isSidebar = maxWidth < 360.dp
        val isUltraNarrow = maxWidth < 250.dp
        val isWide = maxWidth >= 720.dp
        val spacing = if (isSidebar) 6.dp else 12.dp

        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(spacing),
        ) {
            RecordingStatusHeader(
                liveCapture = liveCapture,
                activeIntervalMs = activeIntervalMs,
                stepCount = steps.size,
                isSidebar = isSidebar,
                isWide = isWide,
                allowSmartFilters = features.tutorialSmartCaptureFilters,
                showTimerPicker = showTimerPicker,
                showSmartFilters = showSmartFilters,
                onToggleTimer = {
                    showTimerPicker = !showTimerPicker
                    if (showTimerPicker) showSmartFilters = false
                },
                onToggleFilters = {
                    showSmartFilters = !showSmartFilters
                    if (showSmartFilters) showTimerPicker = false
                },
                onPinQuickTile = onPinQuickTile,
            )

            AnimatedVisibility(visible = showTimerPicker) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .then(
                                if (isSidebar) Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState())
                                else Modifier,
                            )
                            .padding(10.dp),
                    ) {
                        CaptureIntervalPicker(
                            intervalMs = activeIntervalMs,
                            onIntervalChange = onIntervalChange,
                        )
                    }
                }
            }

            AnimatedVisibility(visible = features.tutorialSmartCaptureFilters && showSmartFilters) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .then(
                                if (isSidebar) Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState())
                                else Modifier,
                            )
                            .padding(10.dp),
                    ) {
                        SmartCaptureFiltersPanel(
                            config = liveCapture.smartConfig,
                            onConfigChange = onSmartConfigChange,
                        )
                    }
                }
            }

            RecordingInlineAlerts(
                liveCapture = liveCapture,
                isSidebar = isSidebar,
            )

            if (isWide) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Column(
                        modifier = Modifier
                            .weight(0.58f)
                            .fillMaxHeight(),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        LastScreenshotHeroPreview(
                            step = inspectedStep,
                            latestStep = latestStep,
                            liveCapture = liveCapture,
                            isViewingLatest = isViewingLatest,
                            flashActive = flashActive,
                            isSidebar = false,
                            isUltraNarrow = false,
                            cacheBustToken = cacheBustToken,
                            resolveImageFile = resolveImageFile,
                            onReturnToLatest = { pinnedStepId = null },
                            onToggleInclude = onQuickToggleIncludeStep,
                            onDelete = onQuickDeleteStep,
                            onOpenInEdit = onOpenInEdit,
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                        )
                        RecordingTransportBar(
                            liveCapture = liveCapture,
                            activeIntervalMs = activeIntervalMs,
                            hasSteps = steps.isNotEmpty(),
                            isSidebar = false,
                            onSelectConsentMode = onSelectConsentMode,
                            onStartCapture = onStartCapture,
                            onSnapNow = onSnapNow,
                            onTogglePause = onTogglePause,
                            onStopCapture = onStopCapture,
                            onReviewInEdit = { latestStep?.let(onOpenInEdit) },
                        )
                    }

                    ThumbnailGridPane(
                        steps = orderedThumbnails,
                        latestStepId = latestStep?.id,
                        inspectedStepId = inspectedStep?.id,
                        newestFirst = newestFirst,
                        columns = 2,
                        squareTiles = false,
                        isSidebar = false,
                        cacheBustToken = cacheBustToken,
                        resolveImageFile = resolveImageFile,
                        onToggleSort = { newestFirst = !newestFirst },
                        onSelectStep = { tapped ->
                            pinnedStepId = if (tapped.id == latestStep?.id) null else tapped.id
                        },
                        modifier = Modifier
                            .weight(0.42f)
                            .fillMaxHeight(),
                    )
                }
            } else if (isSidebar) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    LastScreenshotHeroPreview(
                        step = inspectedStep,
                        latestStep = latestStep,
                        liveCapture = liveCapture,
                        isViewingLatest = isViewingLatest,
                        flashActive = flashActive,
                        isSidebar = true,
                        isUltraNarrow = isUltraNarrow,
                        cacheBustToken = cacheBustToken,
                        resolveImageFile = resolveImageFile,
                        onReturnToLatest = { pinnedStepId = null },
                        onToggleInclude = onQuickToggleIncludeStep,
                        onDelete = onQuickDeleteStep,
                        onOpenInEdit = onOpenInEdit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(0.48f),
                    )
                    ThumbnailGridPane(
                        steps = orderedThumbnails,
                        latestStepId = latestStep?.id,
                        inspectedStepId = inspectedStep?.id,
                        newestFirst = newestFirst,
                        columns = if (isUltraNarrow) 1 else 2,
                        squareTiles = true,
                        isSidebar = true,
                        cacheBustToken = cacheBustToken,
                        resolveImageFile = resolveImageFile,
                        onToggleSort = { newestFirst = !newestFirst },
                        onSelectStep = { tapped ->
                            pinnedStepId = if (tapped.id == latestStep?.id) null else tapped.id
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(0.52f),
                    )
                }
                RecordingTransportBar(
                    liveCapture = liveCapture,
                    activeIntervalMs = activeIntervalMs,
                    hasSteps = steps.isNotEmpty(),
                    isSidebar = true,
                    onSelectConsentMode = onSelectConsentMode,
                    onStartCapture = onStartCapture,
                    onSnapNow = onSnapNow,
                    onTogglePause = onTogglePause,
                    onStopCapture = onStopCapture,
                    onReviewInEdit = { latestStep?.let(onOpenInEdit) },
                )
            } else {
                // Medium (phone / half-tablet): Hero preview + horizontal thumbnail strip + transport
                LastScreenshotHeroPreview(
                    step = inspectedStep,
                    latestStep = latestStep,
                    liveCapture = liveCapture,
                    isViewingLatest = isViewingLatest,
                    flashActive = flashActive,
                    isSidebar = false,
                    isUltraNarrow = false,
                    cacheBustToken = cacheBustToken,
                    resolveImageFile = resolveImageFile,
                    onReturnToLatest = { pinnedStepId = null },
                    onToggleInclude = onQuickToggleIncludeStep,
                    onDelete = onQuickDeleteStep,
                    onOpenInEdit = onOpenInEdit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                )
                HorizontalThumbnailStrip(
                    steps = orderedThumbnails,
                    latestStepId = latestStep?.id,
                    inspectedStepId = inspectedStep?.id,
                    newestFirst = newestFirst,
                    cacheBustToken = cacheBustToken,
                    resolveImageFile = resolveImageFile,
                    onToggleSort = { newestFirst = !newestFirst },
                    onSelectStep = { tapped ->
                        pinnedStepId = if (tapped.id == latestStep?.id) null else tapped.id
                    },
                )
                RecordingTransportBar(
                    liveCapture = liveCapture,
                    activeIntervalMs = activeIntervalMs,
                    hasSteps = steps.isNotEmpty(),
                    isSidebar = false,
                    onSelectConsentMode = onSelectConsentMode,
                    onStartCapture = onStartCapture,
                    onSnapNow = onSnapNow,
                    onTogglePause = onTogglePause,
                    onStopCapture = onStopCapture,
                    onReviewInEdit = { latestStep?.let(onOpenInEdit) },
                )
            }
        }
    }
}

@Composable
private fun RecordingStatusHeader(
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
private fun RecordingInlineAlerts(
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
private fun LastScreenshotHeroPreview(
    step: TutorialStepEntity?,
    latestStep: TutorialStepEntity?,
    liveCapture: LiveCaptureState,
    isViewingLatest: Boolean,
    flashActive: Boolean,
    isSidebar: Boolean,
    isUltraNarrow: Boolean,
    cacheBustToken: Long,
    resolveImageFile: (String) -> File,
    onReturnToLatest: () -> Unit,
    onToggleInclude: (TutorialStepEntity) -> Unit,
    onDelete: (TutorialStepEntity) -> Unit,
    onOpenInEdit: (TutorialStepEntity) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val borderColor by animateColorAsState(
        targetValue = when {
            flashActive -> MaterialTheme.colorScheme.secondary
            liveCapture.status == LiveCaptureStatus.CAPTURING && isViewingLatest -> MaterialTheme.colorScheme.primary
            liveCapture.status == LiveCaptureStatus.PAUSED -> MaterialTheme.colorScheme.tertiary
            !isViewingLatest -> MaterialTheme.colorScheme.secondary
            else -> MaterialTheme.colorScheme.outlineVariant
        },
        animationSpec = tween(durationMillis = 220),
        label = "hero_preview_border",
    )
    val borderWidth = if (flashActive || (liveCapture.isActive && isViewingLatest)) 2.dp else 1.dp

    Surface(
        shape = RoundedCornerShape(if (isSidebar) 14.dp else 18.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        border = BorderStroke(borderWidth, borderColor),
        modifier = modifier.testTag("recording_hero_preview"),
    ) {
        if (step == null) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    imageVector = Icons.Filled.CenterFocusStrong,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                    modifier = Modifier.size(if (isSidebar) 32.dp else 44.dp),
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = if (liveCapture.isActive) {
                        stringResource(R.string.tutorial_waiting_first_frame)
                    } else {
                        stringResource(R.string.tutorial_empty_record_hint)
                    },
                    style = if (isSidebar) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        } else {
            val imageFile = remember(step.imageRelativePath) { resolveImageFile(step.imageRelativePath) }
            val imageRequest = remember(imageFile, step.id, cacheBustToken) {
                ImageRequest.Builder(context)
                    .data(imageFile)
                    .memoryCacheKey("${imageFile.absolutePath}_${step.id}_$cacheBustToken")
                    .diskCacheKey("${imageFile.absolutePath}_${step.id}_$cacheBustToken")
                    .build()
            }

            Box(modifier = Modifier.fillMaxSize()) {
                AsyncImage(
                    model = imageRequest,
                    contentDescription = "#${step.orderIndex + 1}",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .alpha(if (step.isIncluded) 1f else 0.45f)
                        .padding(if (isSidebar) 2.dp else 6.dp),
                )

                // Top-left: crisp index-only badge (#N + LIVE/PINNED)
                Row(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = if (isViewingLatest && liveCapture.isActive) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.surface.copy(alpha = 0.88f)
                        },
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                    ) {
                        Text(
                            text = "#${step.orderIndex + 1}",
                            style = (if (isSidebar) MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleMedium)
                                .copy(fontWeight = FontWeight.Bold),
                            color = if (isViewingLatest && liveCapture.isActive) {
                                MaterialTheme.colorScheme.onPrimary
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            modifier = Modifier
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                                .testTag("recording_hero_index_badge"),
                        )
                    }

                    if (!isViewingLatest) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer,
                        ) {
                            Text(
                                text = stringResource(R.string.tutorial_pinned_badge),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                            )
                        }
                    } else if (!step.isIncluded) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                        ) {
                            Text(
                                text = stringResource(R.string.tutorial_hidden_badge),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                            )
                        }
                    }
                }

                // Top-right: 1-tap return to latest when inspecting an older thumbnail
                if (!isViewingLatest && latestStep != null) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(4.dp)
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(onClick = onReturnToLatest)
                            .testTag("recording_return_latest_button"),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            if (liveCapture.isActive) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.onPrimary),
                                )
                            }
                            Text(
                                text = "${stringResource(R.string.tutorial_live_badge)} #${latestStep.orderIndex + 1}",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onPrimary,
                                maxLines = 1,
                            )
                        }
                    }
                }

                // Bottom-right: lightweight quick actions (exclude/delete/edit) without clutter
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.86f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = { onToggleInclude(step) },
                            modifier = Modifier.testTag("recording_hero_toggle_include"),
                        ) {
                            Icon(
                                imageVector = if (step.isIncluded) Icons.Filled.Visibility else Icons.Filled.VisibilityOff,
                                contentDescription = stringResource(R.string.tutorial_cd_toggle_include),
                                tint = if (step.isIncluded) {
                                    MaterialTheme.colorScheme.onSurface
                                } else {
                                    MaterialTheme.colorScheme.error
                                },
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        if (!isUltraNarrow) {
                            IconButton(
                                onClick = { onDelete(step) },
                                modifier = Modifier.testTag("recording_hero_delete"),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.DeleteOutline,
                                    contentDescription = stringResource(R.string.tutorial_cd_delete_frame),
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                        if (!isSidebar || !liveCapture.isActive) {
                            IconButton(
                                onClick = { onOpenInEdit(step) },
                                modifier = Modifier.testTag("recording_hero_open_edit"),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Edit,
                                    contentDescription = stringResource(R.string.tutorial_cd_open_in_edit),
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ThumbnailGridPane(
    steps: List<TutorialStepEntity>,
    latestStepId: Long?,
    inspectedStepId: Long?,
    newestFirst: Boolean,
    columns: Int,
    squareTiles: Boolean,
    isSidebar: Boolean,
    cacheBustToken: Long,
    resolveImageFile: (String) -> File,
    onToggleSort: () -> Unit,
    onSelectStep: (TutorialStepEntity) -> Unit,
    modifier: Modifier = Modifier,
) {
    val gridState = rememberLazyGridState()
    val coroutineScope = rememberCoroutineScope()

    LaunchedEffect(steps.size, latestStepId, newestFirst) {
        if (steps.isNotEmpty()) {
            val target = if (newestFirst) 0 else steps.lastIndex
            gridState.animateScrollToItem(target)
        }
    }

    val isAwayFromLatest by remember(steps.size, newestFirst) {
        derivedStateOf {
            if (steps.isEmpty()) false
            else if (newestFirst) gridState.firstVisibleItemIndex > 0
            else (gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) < steps.lastIndex
        }
    }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(if (isSidebar) 4.dp else 8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (isSidebar) "#${steps.size}" else "Past (${steps.size})",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 2.dp),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (isAwayFromLatest && steps.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                coroutineScope.launch {
                                    gridState.animateScrollToItem(if (newestFirst) 0 else steps.lastIndex)
                                }
                            }
                            .testTag("recording_jump_latest_thumb"),
                    ) {
                        Text(
                            text = "#${steps.maxOf { it.orderIndex + 1 }}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                        )
                    }
                }
                IconButton(
                    onClick = onToggleSort,
                    modifier = Modifier.testTag("recording_sort_thumbs_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.SwapVert,
                        contentDescription = stringResource(R.string.tutorial_cd_toggle_sort),
                        tint = if (newestFirst) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }

        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            state = gridState,
            verticalArrangement = Arrangement.spacedBy(if (isSidebar) 6.dp else 8.dp),
            horizontalArrangement = Arrangement.spacedBy(if (isSidebar) 6.dp else 8.dp),
            contentPadding = PaddingValues(bottom = 4.dp),
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .testTag("recording_thumbnails_grid"),
        ) {
            items(steps, key = { it.id }) { step ->
                RecordingThumbnailTile(
                    step = step,
                    isLatest = step.id == latestStepId,
                    isInspected = step.id == inspectedStepId,
                    aspectRatio = if (squareTiles) 1f else 4f / 3f,
                    imageFile = resolveImageFile(step.imageRelativePath),
                    cacheBustToken = cacheBustToken,
                    onClick = { onSelectStep(step) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun HorizontalThumbnailStrip(
    steps: List<TutorialStepEntity>,
    latestStepId: Long?,
    inspectedStepId: Long?,
    newestFirst: Boolean,
    cacheBustToken: Long,
    resolveImageFile: (String) -> File,
    onToggleSort: () -> Unit,
    onSelectStep: (TutorialStepEntity) -> Unit,
) {
    val listState = rememberLazyListState()
    LaunchedEffect(steps.size, latestStepId, newestFirst) {
        if (steps.isNotEmpty()) {
            listState.animateScrollToItem(if (newestFirst) 0 else steps.lastIndex)
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Past (${steps.size})",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            IconButton(
                onClick = onToggleSort,
                modifier = Modifier.testTag("recording_sort_thumbs_button"),
            ) {
                Icon(
                    imageVector = Icons.Filled.SwapVert,
                    contentDescription = stringResource(R.string.tutorial_cd_toggle_sort),
                    tint = if (newestFirst) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
        }

        LazyRow(
            state = listState,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(horizontal = 2.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(88.dp)
                .testTag("recording_thumbnails_strip"),
        ) {
            items(steps, key = { it.id }) { step ->
                RecordingThumbnailTile(
                    step = step,
                    isLatest = step.id == latestStepId,
                    isInspected = step.id == inspectedStepId,
                    aspectRatio = 4f / 3f,
                    imageFile = resolveImageFile(step.imageRelativePath),
                    cacheBustToken = cacheBustToken,
                    onClick = { onSelectStep(step) },
                    modifier = Modifier.fillMaxHeight(),
                )
            }
        }
    }
}

@Composable
private fun RecordingThumbnailTile(
    step: TutorialStepEntity,
    isLatest: Boolean,
    isInspected: Boolean,
    aspectRatio: Float,
    imageFile: File,
    cacheBustToken: Long,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val thumbRequest = remember(imageFile, step.id, cacheBustToken) {
        ImageRequest.Builder(context)
            .data(imageFile)
            .memoryCacheKey("${imageFile.absolutePath}_${step.id}_$cacheBustToken")
            .diskCacheKey("${imageFile.absolutePath}_${step.id}_$cacheBustToken")
            .build()
    }
    val borderColor = when {
        isInspected -> MaterialTheme.colorScheme.primary
        isLatest -> MaterialTheme.colorScheme.secondary
        else -> MaterialTheme.colorScheme.outlineVariant
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(if (isInspected || isLatest) 2.dp else 1.dp, borderColor),
        modifier = modifier
            .aspectRatio(aspectRatio)
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .testTag("recording_thumb_${step.id}"),
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            AsyncImage(
                model = thumbRequest,
                contentDescription = "#${step.orderIndex + 1}",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(if (step.isIncluded) 1f else 0.42f),
            )

            // Index badge ONLY — zero generated titles or reorder clutter
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = if (isInspected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.surface.copy(alpha = 0.88f)
                },
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(5.dp),
            ) {
                Text(
                    text = "#${step.orderIndex + 1}",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = if (isInspected) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                )
            }

            if (!step.isIncluded) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(5.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.VisibilityOff,
                        contentDescription = stringResource(R.string.tutorial_hidden_badge),
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier
                            .padding(3.dp)
                            .size(12.dp),
                    )
                }
            } else if (isLatest) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary),
                )
            }
        }
    }
}

@Composable
private fun RecordingTransportBar(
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
