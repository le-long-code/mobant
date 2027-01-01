package com.example.ui.tutorials

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.example.capture.FreeZoneManager
import com.example.capture.SlideOverviewViewMode
import com.example.data.local.TutorialProjectEntity
import com.example.data.local.TutorialStepEntity
import java.io.File
import kotlin.math.abs
import kotlinx.coroutines.launch

private val AUTO_PLAY_INTERVALS_MS = listOf(2_000L, 4_000L, 6_000L, 10_000L)

@Composable
fun TutorialSlideshowPlayer(
    project: TutorialProjectEntity,
    steps: List<TutorialStepEntity>,
    resolveImageFile: (String) -> File,
    onClose: () -> Unit,
    cacheBustToken: Long = 0L,
    initialPageIndex: Int = 0,
    onEditStep: ((TutorialStepEntity) -> Unit)? = null,
    isDetectingSafeZones: Boolean = false,
    isCroppingBorders: Boolean = false,
    onUpdateStepSafeZones: ((TutorialStepEntity, NormalizedFocusRect?, List<NormalizedFocusRect>) -> Unit)? = null,
    onDetectStepSafeZones: ((TutorialStepEntity) -> Unit)? = null,
    onCropStepBorders: ((TutorialStepEntity) -> Unit)? = null,
    initialOverview3D: Boolean = false,
    onUpdateStepSpatial: ((TutorialStepEntity, Int, Int, Int) -> Unit)? = null,
    onResetAllSpatialOffsets: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val includedSteps = remember(steps) {
        steps.filter { it.isIncluded }.sortedBy { it.orderIndex }
    }

    if (includedSteps.isEmpty()) {
        SlideshowEmptyState(onClose = onClose, modifier = modifier)
        return
    }

    val safeInitialPage = initialPageIndex.coerceIn(0, includedSteps.lastIndex)
    val pagerState = rememberPagerState(initialPage = safeInitialPage) { includedSteps.size }
    val scope = rememberCoroutineScope()
    val focusRequester = remember { FocusRequester() }

    var overlayVisible by remember { mutableStateOf(true) }
    var overviewOpen by remember(initialOverview3D) { mutableStateOf(initialOverview3D) }
    var overviewViewMode by remember(initialOverview3D) {
        mutableStateOf(if (initialOverview3D) SlideOverviewViewMode.SPACE_3D else SlideOverviewViewMode.GRID)
    }
    var showFilmstrip by rememberSaveable { mutableStateOf(includedSteps.size >= 3) }
    val initialOverlayMode = remember(includedSteps) {
        val hasAnyFreeZone = includedSteps.any { NormalizedFocusRect.fromStepSafeZone(it) != null }
        val hasAnySpotlight = includedSteps.any { NormalizedFocusRect.fromStep(it) != null }
        when {
            hasAnyFreeZone -> SlideshowOverlayMode.FREE_ZONES
            hasAnySpotlight -> SlideshowOverlayMode.SPOTLIGHT
            else -> SlideshowOverlayMode.FREE_ZONES
        }
    }
    var overlayMode by rememberSaveable { mutableStateOf(initialOverlayMode) }
    var isAutoPlaying by remember { mutableStateOf(false) }
    var loopPlayback by rememberSaveable { mutableStateOf(false) }
    var speedIndex by rememberSaveable { mutableIntStateOf(1) } // 4s default
    var isZoomed by remember { mutableStateOf(false) }
    var currentZoomScale by remember { mutableFloatStateOf(1f) }
    var currentPanOffset by remember { mutableStateOf(Offset.Zero) }
    var currentStageSize by remember { mutableStateOf(IntSize.Zero) }
    var resetZoomSignal by remember { mutableIntStateOf(0) }
    var zoomCommandToken by remember { mutableIntStateOf(0) }
    var zoomCommandTarget by remember { mutableFloatStateOf(1f) }
    var isPanMode by remember { mutableStateOf(false) }
    var isFullscreen by rememberSaveable { mutableStateOf(false) }
    var isEditingFreeZones by remember { mutableStateOf(false) }
    var selectedZoneIndex by remember { mutableIntStateOf(0) }
    val canManageZones = onUpdateStepSafeZones != null

    val context = LocalContext.current
    val activity = remember(context) { context.findHostActivity() }

    val keepAwake = isFullscreen || isAutoPlaying
    SlideshowImmersiveEffect(
        activity = activity,
        isFullscreen = isFullscreen,
        keepAwake = keepAwake,
    )

    fun toggleFullscreen() {
        val entering = !isFullscreen
        isFullscreen = entering
        overlayVisible = !entering
    }

    fun triggerZoomIn() {
        zoomCommandTarget = SlideZoomDefaults.stepIn(currentZoomScale)
        zoomCommandToken++
    }

    fun triggerZoomOut() {
        zoomCommandTarget = SlideZoomDefaults.stepOut(currentZoomScale)
        zoomCommandToken++
    }

    fun triggerResetZoom() {
        isPanMode = false
        resetZoomSignal++
    }

    val autoPlayProgress = remember { Animatable(0f) }
    val autoPlayIntervalMs = AUTO_PLAY_INTERVALS_MS[speedIndex.coerceIn(0, AUTO_PLAY_INTERVALS_MS.lastIndex)]

    BackHandler {
        when {
            overviewOpen -> overviewOpen = false
            isZoomed -> triggerResetZoom()
            isEditingFreeZones -> {
                isPanMode = false
                isEditingFreeZones = false
            }
            isFullscreen -> {
                isFullscreen = false
                overlayVisible = true
            }
            else -> onClose()
        }
    }

    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }

    fun jumpToPage(target: Int) {
        val clamped = target.coerceIn(0, includedSteps.lastIndex)
        if (clamped == pagerState.currentPage) return
        scope.launch {
            if (abs(clamped - pagerState.currentPage) <= 3) {
                pagerState.animateScrollToPage(clamped)
            } else {
                pagerState.scrollToPage(clamped)
            }
        }
    }

    fun goNext(fromAutoPlay: Boolean = false) {
        if (!fromAutoPlay) isAutoPlaying = false
        val next = pagerState.currentPage + 1
        if (next < includedSteps.size) {
            jumpToPage(next)
        } else if (loopPlayback && includedSteps.size > 1) {
            jumpToPage(0)
        } else if (fromAutoPlay) {
            isAutoPlaying = false
        }
    }

    fun goPrev() {
        isAutoPlaying = false
        val prev = pagerState.currentPage - 1
        if (prev >= 0) {
            jumpToPage(prev)
        }
    }

    // Hands-free auto-play timer with linear visual progress
    LaunchedEffect(isAutoPlaying, pagerState.currentPage, autoPlayIntervalMs, overviewOpen, isZoomed, isEditingFreeZones, loopPlayback) {
        autoPlayProgress.snapTo(0f)
        if (!isAutoPlaying || overviewOpen || isZoomed || isEditingFreeZones || includedSteps.size <= 1) return@LaunchedEffect
        autoPlayProgress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = autoPlayIntervalMs.toInt(), easing = LinearEasing),
        )
        if (isAutoPlaying) {
            goNext(fromAutoPlay = true)
        }
    }

    val currentStep = includedSteps[pagerState.currentPage.coerceIn(0, includedSteps.lastIndex)]
    val currentHasSpotlight = remember(currentStep.id, currentStep.focusX, currentStep.focusY, currentStep.focusWidth, currentStep.focusHeight) {
        NormalizedFocusRect.fromStep(currentStep) != null
    }
    val currentHasFreeZones = remember(
        currentStep.id,
        currentStep.safeZoneX,
        currentStep.safeZoneY,
        currentStep.safeZoneWidth,
        currentStep.safeZoneHeight,
    ) {
        NormalizedFocusRect.fromStepSafeZone(currentStep) != null
    }

    var editingZonesDraft by remember(
        currentStep.id,
        currentStep.safeZoneX,
        currentStep.safeZoneY,
        currentStep.safeZoneWidth,
        currentStep.safeZoneHeight,
        currentStep.extraSafeZonesJson,
    ) {
        mutableStateOf(NormalizedFocusRect.allSafeZonesFromStep(currentStep))
    }
    var dragStartSnapshot by remember(currentStep.id) { mutableStateOf<FreeZoneSnapshot?>(null) }
    val zoneHistory = remember(currentStep.id) { FreeZoneHistory() }

    // Keep Free Zone edit mode open across slide changes so reviewers can step slide-by-slide cleanly.
    LaunchedEffect(currentStep.id) {
        selectedZoneIndex = 0
        isPanMode = false
        currentPanOffset = Offset.Zero
        dragStartSnapshot = null
    }

    LaunchedEffect(editingZonesDraft.size) {
        if (editingZonesDraft.isEmpty()) {
            selectedZoneIndex = 0
        } else if (selectedZoneIndex > editingZonesDraft.lastIndex) {
            selectedZoneIndex = editingZonesDraft.lastIndex
        }
    }

    val clampedSelectedZoneIndex = if (editingZonesDraft.isEmpty()) 0 else selectedZoneIndex.coerceIn(0, editingZonesDraft.lastIndex)

    fun enterFreeZoneEditMode() {
        if (!canManageZones) return
        isAutoPlaying = false
        overlayVisible = true
        overlayMode = SlideshowOverlayMode.FREE_ZONES
        isPanMode = false
        isEditingFreeZones = true
    }

    fun toggleFreeZoneEditMode() {
        if (isEditingFreeZones) {
            isPanMode = false
            isEditingFreeZones = false
        } else {
            enterFreeZoneEditMode()
        }
    }

    fun commitEditingZones(
        updatedZones: List<NormalizedFocusRect>,
        activeIdx: Int,
        previousOverride: FreeZoneSnapshot? = null,
        canCoalesce: Boolean = false,
    ) {
        val (sorted, newActive) = FreeZoneManager.sortByAreaDescending(updatedZones, activeIdx)
        val prevZones = previousOverride?.zones ?: editingZonesDraft
        val prevIdx = previousOverride?.selectedIndex ?: clampedSelectedZoneIndex
        zoneHistory.recordBeforeChange(
            previousZones = prevZones,
            previousSelectedIndex = prevIdx,
            nextZones = sorted,
            canCoalesce = canCoalesce,
        )
        dragStartSnapshot = null
        editingZonesDraft = sorted
        selectedZoneIndex = newActive
        onUpdateStepSafeZones?.invoke(
            currentStep,
            sorted.firstOrNull(),
            if (sorted.size > 1) sorted.drop(1) else emptyList(),
        )
    }

    fun applyHistorySnapshot(snapshot: FreeZoneSnapshot) {
        dragStartSnapshot = null
        editingZonesDraft = snapshot.zones
        selectedZoneIndex = if (snapshot.zones.isEmpty()) 0 else snapshot.selectedIndex.coerceIn(0, snapshot.zones.lastIndex)
        onUpdateStepSafeZones?.invoke(
            currentStep,
            snapshot.zones.firstOrNull(),
            if (snapshot.zones.size > 1) snapshot.zones.drop(1) else emptyList(),
        )
    }

    val handleUndoZone: () -> Unit = {
        zoneHistory.undo(editingZonesDraft, clampedSelectedZoneIndex)?.let(::applyHistorySnapshot)
    }
    val handleRedoZone: () -> Unit = {
        zoneHistory.redo(editingZonesDraft, clampedSelectedZoneIndex)?.let(::applyHistorySnapshot)
    }
    val handleNudgeZone: (Float, Float) -> Unit = { dx, dy ->
        val current = editingZonesDraft.getOrNull(clampedSelectedZoneIndex)
        if (current != null) {
            val moved = current.moveBy(dx, dy)
            if (moved != current) {
                val nextList = editingZonesDraft.toMutableList().apply { set(clampedSelectedZoneIndex, moved) }
                commitEditingZones(nextList, clampedSelectedZoneIndex, canCoalesce = true)
            }
        }
    }

    val handleZonePreview: (Int, NormalizedFocusRect) -> Unit = { idx, updated ->
        if (idx in editingZonesDraft.indices) {
            if (dragStartSnapshot == null) {
                dragStartSnapshot = FreeZoneSnapshot(editingZonesDraft.toList(), clampedSelectedZoneIndex)
            }
            editingZonesDraft = editingZonesDraft.toMutableList().apply { set(idx, updated) }
        }
    }
    val handleZoneCommit: (Int, NormalizedFocusRect) -> Unit = { idx, committed ->
        val before = dragStartSnapshot
        if (idx in editingZonesDraft.indices) {
            val nextList = editingZonesDraft.toMutableList().apply { set(idx, committed) }
            commitEditingZones(nextList, idx, previousOverride = before)
        } else {
            commitEditingZones(editingZonesDraft + committed, editingZonesDraft.size, previousOverride = before)
        }
    }
    val handleAddZoneByDraw: (NormalizedFocusRect) -> Unit = { drawn ->
        if (editingZonesDraft.size < FreeZoneManager.MAX_MANUAL_ZONES) {
            commitEditingZones(editingZonesDraft + drawn, editingZonesDraft.size)
        }
    }
    val handleAddZoneAuto: () -> Unit = {
        val candidate = FreeZoneManager.findNextNonOverlappingZone(editingZonesDraft)
        if (candidate != null) {
            commitEditingZones(editingZonesDraft + candidate, editingZonesDraft.size)
        }
    }
    val handleRemoveZone: () -> Unit = {
        val (remaining, nextActive) = FreeZoneManager.removeZoneAt(editingZonesDraft, clampedSelectedZoneIndex)
        commitEditingZones(remaining, nextActive)
    }
    val handleScaleZone: (Float) -> Unit = { factor ->
        val current = editingZonesDraft.getOrNull(clampedSelectedZoneIndex)
        if (current != null) {
            val scaled = FreeZoneManager.scaleAroundCenter(current, factor)
            val nextList = editingZonesDraft.toMutableList().apply { set(clampedSelectedZoneIndex, scaled) }
            commitEditingZones(nextList, clampedSelectedZoneIndex)
        }
    }
    val handleFixOverlaps: () -> Unit = {
        commitEditingZones(FreeZoneManager.removeOverlapsKeepingLargest(editingZonesDraft), 0)
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF0A0F16))
            .then(
                if (isFullscreen) Modifier else Modifier.windowInsetsPadding(WindowInsets.safeDrawing),
            )
            .focusRequester(focusRequester)
            .focusable()
            .onPreviewKeyEvent { keyEvent ->
                handleSlideshowKeyEvent(
                    keyEvent = keyEvent,
                    overviewOpen = overviewOpen,
                    isZoomed = isZoomed,
                    isFullscreen = isFullscreen,
                    slideCount = includedSteps.size,
                    onDismissOverview = { overviewOpen = false },
                    onResetZoom = ::triggerResetZoom,
                    onExitFullscreen = {
                        isFullscreen = false
                        overlayVisible = true
                    },
                    onClose = onClose,
                    onToggleFullscreen = ::toggleFullscreen,
                    onToggleOverview = {
                        isAutoPlaying = false
                        overviewOpen = !overviewOpen
                    },
                    onNext = ::goNext,
                    onPrev = ::goPrev,
                    onJumpFirst = {
                        isAutoPlaying = false
                        jumpToPage(0)
                    },
                    onJumpLast = {
                        isAutoPlaying = false
                        jumpToPage(includedSteps.lastIndex)
                    },
                    onToggleAutoPlay = { isAutoPlaying = !isAutoPlaying },
                    onToggleSpotlight = { overlayMode = overlayMode.next() },
                    onZoomIn = ::triggerZoomIn,
                    onZoomOut = ::triggerZoomOut,
                    isEditingFreeZones = isEditingFreeZones,
                    onExitEditFreeZones = {
                        isPanMode = false
                        isEditingFreeZones = false
                    },
                    onUndoZone = handleUndoZone,
                    onRedoZone = handleRedoZone,
                    onNudgeZone = handleNudgeZone,
                )
            }
            .testTag("slideshow_player_root"),
    ) {
        val isWideLandscape = maxWidth >= 840.dp && maxHeight < 700.dp
        val isCompact = maxWidth < 460.dp
        val canToggleFilmstrip = includedSteps.size > 1 && maxWidth >= 300.dp
        val effectiveFilmstripVisible = showFilmstrip && canToggleFilmstrip

        Box(modifier = Modifier.fillMaxSize()) {
            if (isWideLandscape) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .weight(0.70f)
                            .fillMaxHeight(),
                    ) {
                        SlideshowPagerStage(
                            includedSteps = includedSteps,
                            pagerState = pagerState,
                            resolveImageFile = resolveImageFile,
                            cacheBustToken = cacheBustToken,
                            overlayMode = overlayMode,
                            isZoomed = isZoomed,
                            resetZoomSignal = resetZoomSignal,
                            zoomCommandToken = zoomCommandToken,
                            zoomCommandTarget = zoomCommandTarget,
                            isPanMode = isPanMode,
                            onZoomStateChanged = { zoomed ->
                                isZoomed = zoomed
                                if (zoomed) isAutoPlaying = false
                            },
                            onZoomScaleChanged = { currentZoomScale = it },
                            onViewportChanged = { offset, size ->
                                currentPanOffset = offset
                                currentStageSize = size
                            },
                            onTapPrev = ::goPrev,
                            onTapNext = ::goNext,
                            onTapCenter = { overlayVisible = !overlayVisible },
                            isEditingFreeZones = isEditingFreeZones,
                            editingZones = editingZonesDraft,
                            selectedZoneIndex = clampedSelectedZoneIndex,
                            onSelectZone = { idx -> selectedZoneIndex = idx },
                            onZonePreviewChange = handleZonePreview,
                            onZoneCommit = handleZoneCommit,
                            onAddZoneByDraw = handleAddZoneByDraw,
                        )

                        androidx.compose.animation.AnimatedVisibility(
                            visible = overlayVisible || isZoomed || isEditingFreeZones,
                            enter = fadeIn(),
                            exit = fadeOut(),
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(8.dp),
                        ) {
                            SlideZoomControlBar(
                                zoomScale = currentZoomScale,
                                onZoomIn = ::triggerZoomIn,
                                onZoomOut = ::triggerZoomOut,
                                onResetZoom = ::triggerResetZoom,
                                darkSurface = true,
                                showPanToggle = isEditingFreeZones,
                                isPanMode = isPanMode,
                                onTogglePanMode = { isPanMode = !isPanMode },
                                panOffset = currentPanOffset,
                                stageSize = currentStageSize,
                                tagPrefix = "slideshow_zoom",
                            )
                        }
                    }

                    Column(
                        modifier = Modifier
                            .weight(0.30f)
                            .fillMaxHeight(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        SlideshowTopHud(
                            project = project,
                            currentIndex = pagerState.currentPage,
                            totalSlides = includedSteps.size,
                            isCompact = false,
                            isFullscreen = isFullscreen,
                            hasFreeZonesOnCurrent = currentHasFreeZones,
                            hasSpotlightOnCurrent = currentHasSpotlight,
                            overlayMode = overlayMode,
                            showFilmstrip = showFilmstrip,
                            canToggleFilmstrip = includedSteps.size > 1,
                            isZoomed = isZoomed,
                            onResetZoom = ::triggerResetZoom,
                            onCycleOverlay = { overlayMode = overlayMode.next() },
                            onToggleFilmstrip = { showFilmstrip = !showFilmstrip },
                            onToggleFullscreen = ::toggleFullscreen,
                            onOpenOverview = {
                                isAutoPlaying = false
                                overviewOpen = true
                            },
                            canManageZones = canManageZones,
                            isEditingFreeZones = isEditingFreeZones,
                            onToggleManageZones = ::toggleFreeZoneEditMode,
                            onEdit = onEditStep?.let { callback -> { callback(currentStep) } },
                            onClose = onClose,
                        )

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .verticalScroll(rememberScrollState()),
                            contentAlignment = Alignment.BottomCenter,
                        ) {
                            SlideshowBottomDock(
                                steps = includedSteps,
                                currentStep = currentStep,
                                currentIndex = pagerState.currentPage,
                                isCompact = false,
                                showFilmstrip = effectiveFilmstripVisible,
                                overlayMode = overlayMode,
                                isAutoPlaying = isAutoPlaying,
                                autoPlayIntervalMs = autoPlayIntervalMs,
                                autoPlayProgress = autoPlayProgress.value,
                                loopPlayback = loopPlayback,
                                cacheBustToken = cacheBustToken,
                                resolveImageFile = resolveImageFile,
                                onScrubStart = { isAutoPlaying = false },
                                onJumpToPage = { idx ->
                                    isAutoPlaying = false
                                    jumpToPage(idx)
                                },
                                onPrev = ::goPrev,
                                onNext = ::goNext,
                                onToggleAutoPlay = { isAutoPlaying = !isAutoPlaying },
                                onCycleSpeed = { speedIndex = (speedIndex + 1) % AUTO_PLAY_INTERVALS_MS.size },
                                onToggleLoop = { loopPlayback = !loopPlayback },
                                isEditingFreeZones = isEditingFreeZones,
                                editingZones = editingZonesDraft,
                                selectedZoneIndex = clampedSelectedZoneIndex,
                                isDetectingSafeZones = isDetectingSafeZones,
                                isCroppingBorders = isCroppingBorders,
                                onStartManageZones = if (canManageZones) ::enterFreeZoneEditMode else null,
                                onSelectZone = { idx -> selectedZoneIndex = idx },
                                onAddZone = handleAddZoneAuto,
                                onRemoveSelectedZone = handleRemoveZone,
                                onScaleSelectedZone = handleScaleZone,
                                onFixOverlaps = handleFixOverlaps,
                                onDetectAutoZones = { onDetectStepSafeZones?.invoke(currentStep) },
                                onCropStepBorders = { onCropStepBorders?.invoke(currentStep) },
                                onClearAllZones = { commitEditingZones(emptyList(), 0) },
                                onDoneEditingZones = {
                                    isPanMode = false
                                    isEditingFreeZones = false
                                },
                                canUndoZone = zoneHistory.canUndo,
                                canRedoZone = zoneHistory.canRedo,
                                onUndoZone = handleUndoZone,
                                onRedoZone = handleRedoZone,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            } else {
                val bottomReservedPadding = when {
                    !overlayVisible -> 8.dp
                    isEditingFreeZones -> if (isCompact) 178.dp else 168.dp
                    effectiveFilmstripVisible -> if (isCompact) 186.dp else 194.dp
                    else -> if (isCompact) 132.dp else 140.dp
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(
                            top = if (overlayVisible) 54.dp else 8.dp,
                            bottom = bottomReservedPadding,
                            start = if (isCompact) 4.dp else 8.dp,
                            end = if (isCompact) 4.dp else 8.dp,
                        ),
                ) {
                    SlideshowPagerStage(
                        includedSteps = includedSteps,
                        pagerState = pagerState,
                        resolveImageFile = resolveImageFile,
                        cacheBustToken = cacheBustToken,
                        overlayMode = overlayMode,
                        isZoomed = isZoomed,
                        resetZoomSignal = resetZoomSignal,
                        zoomCommandToken = zoomCommandToken,
                        zoomCommandTarget = zoomCommandTarget,
                        isPanMode = isPanMode,
                        onZoomStateChanged = { zoomed ->
                            isZoomed = zoomed
                            if (zoomed) isAutoPlaying = false
                        },
                        onZoomScaleChanged = { currentZoomScale = it },
                        onViewportChanged = { offset, size ->
                            currentPanOffset = offset
                            currentStageSize = size
                        },
                        onTapPrev = ::goPrev,
                        onTapNext = ::goNext,
                        onTapCenter = { overlayVisible = !overlayVisible },
                        isEditingFreeZones = isEditingFreeZones,
                        editingZones = editingZonesDraft,
                        selectedZoneIndex = clampedSelectedZoneIndex,
                        onSelectZone = { idx -> selectedZoneIndex = idx },
                        onZonePreviewChange = handleZonePreview,
                        onZoneCommit = handleZoneCommit,
                        onAddZoneByDraw = handleAddZoneByDraw,
                        modifier = Modifier.fillMaxSize(),
                    )

                    AnimatedVisibility(
                        visible = overlayVisible || isZoomed || isEditingFreeZones,
                        enter = fadeIn(),
                        exit = fadeOut(),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(6.dp),
                    ) {
                        SlideZoomControlBar(
                            zoomScale = currentZoomScale,
                            onZoomIn = ::triggerZoomIn,
                            onZoomOut = ::triggerZoomOut,
                            onResetZoom = ::triggerResetZoom,
                            darkSurface = true,
                            showPanToggle = isEditingFreeZones,
                            isPanMode = isPanMode,
                            onTogglePanMode = { isPanMode = !isPanMode },
                            panOffset = currentPanOffset,
                            stageSize = currentStageSize,
                            tagPrefix = "slideshow_zoom",
                        )
                    }
                }

                AnimatedVisibility(
                    visible = overlayVisible,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .padding(horizontal = if (isCompact) 4.dp else 8.dp, vertical = 4.dp),
                ) {
                    SlideshowTopHud(
                        project = project,
                        currentIndex = pagerState.currentPage,
                        totalSlides = includedSteps.size,
                        isCompact = isCompact,
                        isFullscreen = isFullscreen,
                        hasFreeZonesOnCurrent = currentHasFreeZones,
                        hasSpotlightOnCurrent = currentHasSpotlight,
                        overlayMode = overlayMode,
                        showFilmstrip = showFilmstrip,
                        canToggleFilmstrip = canToggleFilmstrip,
                        isZoomed = isZoomed,
                        onResetZoom = ::triggerResetZoom,
                        onCycleOverlay = { overlayMode = overlayMode.next() },
                        onToggleFilmstrip = { showFilmstrip = !showFilmstrip },
                        onToggleFullscreen = ::toggleFullscreen,
                        onOpenOverview = {
                            isAutoPlaying = false
                            overviewViewMode = SlideOverviewViewMode.GRID
                            overviewOpen = true
                        },
                        onOpen3D = {
                            isAutoPlaying = false
                            overviewViewMode = SlideOverviewViewMode.SPACE_3D
                            overviewOpen = true
                        },
                        canManageZones = canManageZones,
                        isEditingFreeZones = isEditingFreeZones,
                        onToggleManageZones = ::toggleFreeZoneEditMode,
                        onEdit = onEditStep?.let { callback -> { callback(currentStep) } },
                        onClose = onClose,
                    )
                }

                AnimatedVisibility(
                    visible = overlayVisible,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .widthIn(max = 860.dp)
                        .fillMaxWidth()
                        .padding(horizontal = if (isCompact) 4.dp else 8.dp, vertical = 4.dp),
                ) {
                    SlideshowBottomDock(
                        steps = includedSteps,
                        currentStep = currentStep,
                        currentIndex = pagerState.currentPage,
                        isCompact = isCompact,
                        showFilmstrip = effectiveFilmstripVisible,
                        overlayMode = overlayMode,
                        isAutoPlaying = isAutoPlaying,
                        autoPlayIntervalMs = autoPlayIntervalMs,
                        autoPlayProgress = autoPlayProgress.value,
                        loopPlayback = loopPlayback,
                        cacheBustToken = cacheBustToken,
                        resolveImageFile = resolveImageFile,
                        onScrubStart = { isAutoPlaying = false },
                        onJumpToPage = { idx ->
                            isAutoPlaying = false
                            jumpToPage(idx)
                        },
                        onPrev = ::goPrev,
                        onNext = ::goNext,
                        onToggleAutoPlay = { isAutoPlaying = !isAutoPlaying },
                        onCycleSpeed = { speedIndex = (speedIndex + 1) % AUTO_PLAY_INTERVALS_MS.size },
                        onToggleLoop = { loopPlayback = !loopPlayback },
                        isEditingFreeZones = isEditingFreeZones,
                        editingZones = editingZonesDraft,
                        selectedZoneIndex = clampedSelectedZoneIndex,
                        isDetectingSafeZones = isDetectingSafeZones,
                        isCroppingBorders = isCroppingBorders,
                        onStartManageZones = if (canManageZones) ::enterFreeZoneEditMode else null,
                        onSelectZone = { idx -> selectedZoneIndex = idx },
                        onAddZone = handleAddZoneAuto,
                        onRemoveSelectedZone = handleRemoveZone,
                        onScaleSelectedZone = handleScaleZone,
                        onFixOverlaps = handleFixOverlaps,
                        onDetectAutoZones = { onDetectStepSafeZones?.invoke(currentStep) },
                        onCropStepBorders = { onCropStepBorders?.invoke(currentStep) },
                        onClearAllZones = { commitEditingZones(emptyList(), 0) },
                        onDoneEditingZones = {
                            isPanMode = false
                            isEditingFreeZones = false
                        },
                        canUndoZone = zoneHistory.canUndo,
                        canRedoZone = zoneHistory.canRedo,
                        onUndoZone = handleUndoZone,
                        onRedoZone = handleRedoZone,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            AnimatedVisibility(
                visible = overviewOpen,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.fillMaxSize(),
            ) {
                SlideshowOverviewGridSheet(
                    steps = includedSteps,
                    currentIndex = pagerState.currentPage,
                    cacheBustToken = cacheBustToken,
                    resolveImageFile = resolveImageFile,
                    onSelectSlide = { target -> jumpToPage(target) },
                    onDismiss = { overviewOpen = false },
                    initialViewMode = overviewViewMode,
                    onUpdateStepSpatial = onUpdateStepSpatial,
                    onResetAllSpatialOffsets = onResetAllSpatialOffsets,
                )
            }
        }
    }
}
