package com.example.ui.tutorials

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.capture.CaptureConsentMode
import com.example.capture.LiveCaptureState
import com.example.capture.SmartCaptureConfig
import com.example.core.profile.EffectiveProfileFeatures
import com.example.data.local.TutorialProjectEntity
import com.example.data.local.TutorialStepEntity
import java.io.File
import kotlinx.coroutines.delay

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
                            activeIntervalMs = activeIntervalMs,
                            lastMetrics = liveCapture.lastPipelineMetrics,
                            lastDurationMs = liveCapture.lastPipelineDurationMs,
                            modelPendingNotice = liveCapture.modelPendingNotice,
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
