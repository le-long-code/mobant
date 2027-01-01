package com.example.ui.tutorials

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.capture.FreeZoneManager
import com.example.capture.LiveCaptureState
import com.example.capture.RedactionStyle
import com.example.capture.SlideLevel
import com.example.capture.SlideOutline
import com.example.capture.SlideOutlineItem
import com.example.capture.SlideOutlineTree
import com.example.capture.SlideSpatial
import com.example.capture.SubjectCutoutMath
import com.example.data.local.TutorialStepEntity
import com.example.ui.viewmodel.MobantViewModel
import com.example.ui.viewmodel.SlideMapLayer

@Composable
fun TutorialStepEditorPane(
    step: TutorialStepEntity?,
    totalSteps: Int,
    viewModel: MobantViewModel,
    showBackButton: Boolean,
    onBack: () -> Unit,
    onPickMoreScreenshots: () -> Unit,
    cacheBustToken: Long = 0L,
    showFilmstripToggle: Boolean = false,
    isFilmstripCollapsed: Boolean = false,
    onToggleFilmstrip: (() -> Unit)? = null,
    liveCapture: LiveCaptureState? = null,
    onSwitchToRecord: (() -> Unit)? = null,
    onOpenFullscreenReview: (() -> Unit)? = null,
    allSteps: List<TutorialStepEntity> = emptyList(),
    modifier: Modifier = Modifier,
) {
    if (step == null) {
        NoStepSelectedCard(
            onPickMoreScreenshots = onPickMoreScreenshots,
            modifier = modifier,
        )
        return
    }

    val tutorialUiState by viewModel.tutorialsController.uiState.collectAsStateWithLifecycle()
    val layersState = tutorialUiState.reviewLayers

    // Sheet UI posture persists across slide changes for uninterrupted review flow
    var sheetDetent by rememberSaveable { mutableStateOf(SlideSheetDetent.PEEK) }
    var activeSheetTab by rememberSaveable { mutableStateOf(SlideSheetTab.FREE_ZONES) }
    var layersPickerExpanded by remember { mutableStateOf(false) }

    // Per-slide editable drafts
    var titleDraft by remember(step.id, step.stepTitle) { mutableStateOf(step.stepTitle) }
    var instructionDraft by remember(step.id, step.actionInstruction) { mutableStateOf(step.actionInstruction) }
    var includedDraft by remember(step.id, step.isIncluded) { mutableStateOf(step.isIncluded) }
    var focusRectDraft by remember(step.id, step.focusX, step.focusY, step.focusWidth, step.focusHeight) {
        mutableStateOf(NormalizedFocusRect.fromStep(step))
    }
    var freeZonesDraft by remember(
        step.id,
        step.safeZoneX,
        step.safeZoneY,
        step.safeZoneWidth,
        step.safeZoneHeight,
        step.extraSafeZonesJson,
    ) {
        mutableStateOf(NormalizedFocusRect.allSafeZonesFromStep(step))
    }
    var selectedZoneIndex by remember(step.id) { mutableIntStateOf(0) }
    var levelDraft by remember(step.id, step.level) { mutableStateOf(SlideLevel.clamp(step.level)) }
    var outlineLevelDraft by remember(step.id, step.outlineLevel) { mutableIntStateOf(SlideOutline.clamp(step.outlineLevel)) }
    var isDividerDraft by remember(step.id, step.isDivider) { mutableStateOf(step.isDivider) }
    var spatialDxDraft by remember(step.id, step.spatialDx) { mutableIntStateOf(SlideSpatial.clamp(step.spatialDx)) }
    var spatialDyDraft by remember(step.id, step.spatialDy) { mutableIntStateOf(SlideSpatial.clamp(step.spatialDy)) }
    var spatialDzDraft by remember(step.id, step.spatialDz) { mutableIntStateOf(SlideSpatial.clamp(step.spatialDz)) }
    var showDeleteBranchDialog by remember(step.id) { mutableStateOf(false) }
    val stepCutouts = remember(step.id, step.subjectCutoutsJson) {
        SubjectCutoutMath.decodeCutoutRecords(step.subjectCutoutsJson)
    }
    var selectedCutoutId by remember(step.id) { mutableStateOf<String?>(null) }
    var showRejectedCutouts by remember(step.id) { mutableStateOf(false) }
    var cutoutSoloMode by remember(step.id) { mutableStateOf(false) }
    var cutoutBrushMode by remember(step.id) { mutableStateOf(CutoutBrushMode.NONE) }
    var cutoutBrushSize by remember(step.id) { mutableStateOf(CutoutBrushSize.MEDIUM) }
    val stepRejectedCutouts = tutorialUiState.rejectedCutoutsByStep[step.id].orEmpty()
    val hasCachedCutoutMasks = step.id in tutorialUiState.cachedCutoutMaskStepIds
    val canUndoCutout = step.id in tutorialUiState.cutoutUndoStepIds
    val canRedoCutout = step.id in tutorialUiState.cutoutRedoStepIds
    val activeSelectedCutout = stepCutouts.firstOrNull { it.id == selectedCutoutId } ?: stepCutouts.firstOrNull()
    val activeSoloCutoutFile = remember(activeSelectedCutout?.imageRelativePath) {
        activeSelectedCutout?.let { rec ->
            runCatching { viewModel.tutorialRepository.storageEngine.resolveFile(rec.imageRelativePath) }.getOrNull()
        }
    }

    val hasUnsavedChanges = titleDraft != step.stepTitle ||
        instructionDraft != step.actionInstruction ||
        includedDraft != step.isIncluded

    val currentStepIndex = remember(allSteps, step.id) {
        val idx = allSteps.indexOfFirst { it.id == step.id }
        if (idx >= 0) idx else step.orderIndex
    }
    val prevStep = if (allSteps.isNotEmpty() && currentStepIndex > 0) allSteps.getOrNull(currentStepIndex - 1) else null
    val nextStep = if (allSteps.isNotEmpty() && currentStepIndex < allSteps.lastIndex) allSteps.getOrNull(currentStepIndex + 1) else null

    val currentOutlineNode = remember(allSteps, step.id, step.outlineLevel, step.isDivider) {
        if (allSteps.isEmpty()) {
            null
        } else {
            val items = allSteps.map { s ->
                SlideOutlineItem(s.id, s.stepUid, s.stepTitle, s.outlineLevel, s.isDivider)
            }
            SlideOutlineTree.buildNodes(items).firstOrNull { it.item.id == step.id }
        }
    }
    val ancestorPairs = remember(currentOutlineNode) {
        currentOutlineNode?.let { node -> node.ancestorUids.zip(node.breadcrumb) }.orEmpty()
    }
    val descendantCount = currentOutlineNode?.descendantCount ?: 0

    var zoomScale by remember(step.id) { mutableFloatStateOf(1f) }
    var panOffset by remember(step.id) { mutableStateOf(Offset.Zero) }
    var isPanMode by remember(step.id) { mutableStateOf(false) }
    var canvasFrameSize by remember(step.id) { mutableStateOf(IntSize.Zero) }
    var dragStartSnapshot by remember(step.id) { mutableStateOf<FreeZoneSnapshot?>(null) }
    val zoneHistory = remember(step.id) { FreeZoneHistory() }
    val overlappingIndices = remember(freeZonesDraft) { FreeZoneManager.overlappingIndices(freeZonesDraft) }
    val clampedSelectedZoneIndex = if (freeZonesDraft.isEmpty()) 0 else selectedZoneIndex.coerceIn(0, freeZonesDraft.lastIndex)
    val totalDeckCutouts = remember(allSteps) {
        allSteps.sumOf { SubjectCutoutMath.decodeCutoutRecords(it.subjectCutoutsJson).size }
    }

    fun applyZoom(nextScale: Float, nextOffset: Offset = panOffset) {
        val clampedScale = nextScale.coerceIn(SlideZoomDefaults.MIN_ZOOM, SlideZoomDefaults.MAX_ZOOM)
        zoomScale = clampedScale
        panOffset = SlideZoomDefaults.clampOffset(
            offset = nextOffset,
            scale = clampedScale,
            widthPx = canvasFrameSize.width.toFloat(),
            heightPx = canvasFrameSize.height.toFloat(),
        )
        if (clampedScale <= 1.02f) isPanMode = false
    }

    // Reset transient viewport state when changing slides while keeping layers state intact
    LaunchedEffect(step.id) {
        titleDraft = step.stepTitle
        instructionDraft = step.actionInstruction
        includedDraft = step.isIncluded
        focusRectDraft = NormalizedFocusRect.fromStep(step)
        freeZonesDraft = NormalizedFocusRect.allSafeZonesFromStep(step)
        selectedZoneIndex = 0
        levelDraft = SlideLevel.clamp(step.level)
        outlineLevelDraft = SlideOutline.clamp(step.outlineLevel)
        isDividerDraft = step.isDivider
        showDeleteBranchDialog = false
        zoomScale = 1f
        panOffset = Offset.Zero
        isPanMode = false
        dragStartSnapshot = null
    }

    LaunchedEffect(freeZonesDraft.size) {
        if (freeZonesDraft.isEmpty()) {
            selectedZoneIndex = 0
        } else if (selectedZoneIndex > freeZonesDraft.lastIndex) {
            selectedZoneIndex = freeZonesDraft.lastIndex
        }
    }

    fun commitZones(
        updatedZones: List<NormalizedFocusRect>,
        activeIdx: Int,
        previousOverride: FreeZoneSnapshot? = null,
    ) {
        val (sorted, newActive) = FreeZoneManager.sortByAreaDescending(updatedZones, activeIdx)
        val prevZones = previousOverride?.zones ?: freeZonesDraft
        val prevIdx = previousOverride?.selectedIndex ?: clampedSelectedZoneIndex
        zoneHistory.recordBeforeChange(
            previousZones = prevZones,
            previousSelectedIndex = prevIdx,
            nextZones = sorted,
        )
        dragStartSnapshot = null
        freeZonesDraft = sorted
        selectedZoneIndex = newActive
        viewModel.updateTutorialStepSafeZone(
            step = step,
            safeZone = sorted.firstOrNull(),
            extraSafeZones = if (sorted.size > 1) sorted.drop(1) else emptyList(),
            filterOverlaps = false,
        )
    }

    fun applyZoneSnapshot(snapshot: FreeZoneSnapshot) {
        dragStartSnapshot = null
        freeZonesDraft = snapshot.zones
        selectedZoneIndex = if (snapshot.zones.isEmpty()) 0 else snapshot.selectedIndex.coerceIn(0, snapshot.zones.lastIndex)
        viewModel.updateTutorialStepSafeZone(
            step = step,
            safeZone = snapshot.zones.firstOrNull(),
            extraSafeZones = if (snapshot.zones.size > 1) snapshot.zones.drop(1) else emptyList(),
            filterOverlaps = false,
        )
    }

    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var redactionStyle by remember { mutableStateOf(RedactionStyle.PIXELATE) }
    val imageFile = remember(step.imageRelativePath) {
        viewModel.tutorialRepository.storageEngine.resolveFile(step.imageRelativePath)
    }
    val imageAspectRatio = rememberImageAspectRatio(imageFile)
    val imageRequest = remember(imageFile, step.id, cacheBustToken) {
        ImageRequest.Builder(context)
            .data(imageFile)
            .memoryCacheKey("${imageFile.absolutePath}_${step.id}_$cacheBustToken")
            .diskCacheKey("${imageFile.absolutePath}_${step.id}_$cacheBustToken")
            .build()
    }

    val dotColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.14f)

    Card(
        modifier = modifier.fillMaxSize(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .drawBehind {
                    val spacing = 22.dp.toPx()
                    val dotRadius = 1.1.dp.toPx()
                    var y = spacing * 0.5f
                    while (y < size.height) {
                        var x = spacing * 0.5f
                        while (x < size.width) {
                            drawCircle(color = dotColor, radius = dotRadius, center = Offset(x, y))
                            x += spacing
                        }
                        y += spacing
                    }
                },
        ) {
            val containerWidth = maxWidth
            val containerHeight = maxHeight
            val compactHeader = containerWidth < 620.dp

            val peekHeight = 112.dp.coerceAtMost(containerHeight)
            val halfHeight = (containerHeight * 0.44f).coerceIn(220.dp, 380.dp).coerceAtMost(containerHeight)
            val bottomOverlayReserve by animateDpAsState(
                targetValue = when (sheetDetent) {
                    SlideSheetDetent.PEEK -> peekHeight
                    SlideSheetDetent.HALF, SlideSheetDetent.EXPANDED -> halfHeight
                },
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMediumLow,
                ),
                label = "slide_map_bottom_reserve",
            )
            val topChromeReserve = if (ancestorPairs.isNotEmpty()) 92.dp else 64.dp

            // 1. Full-bleed interactive slide map viewport (centered in the clear region above the sheet)
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(
                        start = 8.dp,
                        end = 8.dp,
                        top = topChromeReserve,
                        bottom = bottomOverlayReserve + 8.dp,
                    )
                    .onSizeChanged { canvasFrameSize = it }
                    .pointerInput(step.id, isPanMode) {
                        val pass = if (isPanMode) PointerEventPass.Main else PointerEventPass.Initial
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false, pass = pass)
                            do {
                                val event = awaitPointerEvent(pass = pass)
                                val pressedCount = event.changes.count { it.pressed }
                                if (pressedCount >= 2 || (isPanMode && zoomScale > 1.01f)) {
                                    val zoomChange = event.calculateZoom()
                                    val panChange = event.calculatePan()
                                    applyZoom(zoomScale * zoomChange, panOffset + panChange)
                                    event.changes.forEach { change ->
                                        if (change.positionChanged()) change.consume()
                                    }
                                }
                            } while (event.changes.any { it.pressed })
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                val fitWidth = maxHeight * imageAspectRatio
                val imageBoxModifier = if (fitWidth <= maxWidth) {
                    Modifier
                        .height(maxHeight)
                        .aspectRatio(imageAspectRatio)
                } else {
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(imageAspectRatio)
                }

                // Multi-layer stack: background slide map + all visible overlays;
                // active visible layer is drawn LAST so its handles sit cleanly on top.
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    shadowElevation = 6.dp,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                    modifier = imageBoxModifier
                        .graphicsLayer(
                            scaleX = zoomScale,
                            scaleY = zoomScale,
                            translationX = panOffset.x,
                            translationY = panOffset.y,
                        )
                        .testTag("tutorial_spotlight_canvas"),
                ) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        AsyncImage(
                            model = imageRequest,
                            contentDescription = "Screenshot for ${step.stepTitle}",
                            contentScale = ContentScale.FillBounds,
                            modifier = Modifier.fillMaxSize(),
                        )

                        val orderedLayers = remember(layersState.activeLayer) {
                            SlideMapLayer.entries.sortedBy { if (it == layersState.activeLayer) 1 else 0 }
                        }

                        orderedLayers.forEach { layer ->
                            if (!layersState.isVisible(layer)) return@forEach
                            val isInteractiveLayer = !isPanMode && layersState.activeLayer == layer

                            when (layer) {
                                SlideMapLayer.SPOTLIGHT -> {
                                    SpotlightCalloutOverlay(
                                        focusRect = focusRectDraft,
                                        dimmedBackdrop = layersState.dimSpotlightBackdrop,
                                        interactive = isInteractiveLayer,
                                        visualStyle = OverlayVisualStyle.SPOTLIGHT,
                                        zoomScale = zoomScale,
                                        onFocusPreviewChange = { updated -> focusRectDraft = updated },
                                        onFocusCommit = { committed ->
                                            focusRectDraft = committed
                                            viewModel.updateTutorialStepFocus(step, committed)
                                        },
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                                SlideMapLayer.FREE_ZONES -> {
                                    SpotlightCalloutOverlay(
                                        focusRect = freeZonesDraft.firstOrNull(),
                                        secondaryRects = if (freeZonesDraft.size > 1) freeZonesDraft.drop(1) else emptyList(),
                                        dimmedBackdrop = false,
                                        interactive = isInteractiveLayer,
                                        visualStyle = OverlayVisualStyle.SAFE_ZONE,
                                        selectedZoneIndex = clampedSelectedZoneIndex,
                                        overlappingZoneIndices = overlappingIndices,
                                        zoomScale = zoomScale,
                                        onSelectZone = { idx -> selectedZoneIndex = idx },
                                        onZonePreviewChange = { idx, updated ->
                                            if (idx in freeZonesDraft.indices) {
                                                if (dragStartSnapshot == null) {
                                                    dragStartSnapshot = FreeZoneSnapshot(freeZonesDraft.toList(), clampedSelectedZoneIndex)
                                                }
                                                freeZonesDraft = freeZonesDraft.toMutableList().apply { set(idx, updated) }
                                            }
                                        },
                                        onZoneCommit = { idx, committed ->
                                            val before = dragStartSnapshot
                                            if (idx in freeZonesDraft.indices) {
                                                val nextList = freeZonesDraft.toMutableList().apply { set(idx, committed) }
                                                commitZones(nextList, idx, previousOverride = before)
                                            } else {
                                                commitZones(freeZonesDraft + committed, freeZonesDraft.size, previousOverride = before)
                                            }
                                        },
                                        onAddZoneByDraw = { drawn ->
                                            if (freeZonesDraft.size < FreeZoneManager.MAX_MANUAL_ZONES) {
                                                commitZones(freeZonesDraft + drawn, freeZonesDraft.size)
                                            } else {
                                                viewModel.emitTutorialSnackbar("Max ${FreeZoneManager.MAX_MANUAL_ZONES} free zones per slide")
                                            }
                                        },
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                                SlideMapLayer.CUTOUTS -> {
                                    if (stepCutouts.isNotEmpty() || (showRejectedCutouts && stepRejectedCutouts.isNotEmpty())) {
                                        SubjectCutoutOverlay(
                                            cutouts = stepCutouts,
                                            selectedCutoutId = selectedCutoutId,
                                            rejectedCandidates = stepRejectedCutouts,
                                            showRejectedGhosts = showRejectedCutouts,
                                            soloMode = cutoutSoloMode,
                                            soloCutoutFile = activeSoloCutoutFile,
                                            interactive = isInteractiveLayer,
                                            brushMode = cutoutBrushMode,
                                            brushRadiusNorm = cutoutBrushSize.radiusNorm,
                                            zoomScale = zoomScale,
                                            onSelectCutout = { id -> selectedCutoutId = id },
                                            onRestoreRejected = { rawIdx ->
                                                viewModel.restoreRejectedCutoutCandidate(step, rawIdx)
                                            },
                                            onBrushStrokeCommit = { id, pts, radius, isErase ->
                                                viewModel.applyCutoutBrushStroke(step, id, pts, radius, isErase)
                                            },
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 2. Floating Google Maps Top Pill Bar + Optional Breadcrumb
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            ) {
                SlideMapTopPillBar(
                    slideIndex = currentStepIndex,
                    totalSteps = totalSteps,
                    slideTitle = titleDraft,
                    isIncluded = includedDraft,
                    showBackButton = showBackButton,
                    showFilmstripToggle = showFilmstripToggle,
                    isFilmstripCollapsed = isFilmstripCollapsed,
                    canPrevSlide = prevStep != null,
                    canNextSlide = nextStep != null,
                    compact = compactHeader,
                    hasArtifact = step.artifactId != null,
                    liveCapture = liveCapture,
                    onBack = onBack,
                    onToggleFilmstrip = onToggleFilmstrip,
                    onPrevSlide = { prevStep?.let { viewModel.selectTutorialStep(it.id) } },
                    onNextSlide = { nextStep?.let { viewModel.selectTutorialStep(it.id) } },
                    onTitleClick = {
                        activeSheetTab = SlideSheetTab.DETAILS
                        sheetDetent = SlideSheetDetent.EXPANDED
                    },
                    onSwitchToRecord = onSwitchToRecord,
                    onOpenFullscreenReview = onOpenFullscreenReview,
                    onEditImage = { viewModel.handoffEditTutorialStepImage(step, fromMiniApp = "Tutorials") },
                    onOpenInFiles = { viewModel.handoffOpenTutorialStepInFiles(step) },
                    onDeleteSlide = {
                        if (SlideOutline.isHeading(step.outlineLevel) && descendantCount > 0) {
                            showDeleteBranchDialog = true
                        } else {
                            viewModel.deleteTutorialStep(step)
                        }
                    },
                )

                if (ancestorPairs.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                        tonalElevation = 2.dp,
                        modifier = Modifier
                            .padding(top = 6.dp, start = 4.dp, end = 4.dp),
                    ) {
                        SlideOutlineBreadcrumbBar(
                            ancestors = ancestorPairs,
                            onSelectAncestor = { uid ->
                                allSteps.firstOrNull { it.stepUid == uid }?.let { ancestor ->
                                    viewModel.selectTutorialStep(ancestor.id)
                                }
                            },
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }
            }

            // 3. Floating Top-Right Layers FAB & Popover Picker (Google Maps style)
            Column(
                horizontalAlignment = Alignment.End,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = topChromeReserve + 2.dp, end = 10.dp),
            ) {
                SlideMapLayersFab(
                    visibleLayerCount = layersState.visibleCount,
                    expanded = layersPickerExpanded,
                    onClick = { layersPickerExpanded = !layersPickerExpanded },
                )
                SlideMapLayersPickerCard(
                    visible = layersPickerExpanded,
                    layersState = layersState,
                    freeZoneCount = freeZonesDraft.size,
                    hasSpotlight = focusRectDraft != null,
                    cutoutCount = stepCutouts.size,
                    onToggleLayerVisibility = { layer ->
                        viewModel.toggleSlideReviewLayer(layer)
                    },
                    onSelectActiveLayer = { layer ->
                        viewModel.selectActiveSlideReviewLayer(layer)
                        activeSheetTab = when (layer) {
                            SlideMapLayer.FREE_ZONES -> SlideSheetTab.FREE_ZONES
                            SlideMapLayer.SPOTLIGHT -> SlideSheetTab.SPOTLIGHT
                            SlideMapLayer.CUTOUTS -> SlideSheetTab.CUTOUTS
                        }
                    },
                    onToggleDimBackdrop = { dimmed ->
                        viewModel.setSlideReviewDimBackdrop(dimmed)
                    },
                    onSetAllVisible = { visible ->
                        viewModel.setSlideReviewAllLayersVisible(visible)
                    },
                    onDismiss = { layersPickerExpanded = false },
                    modifier = Modifier.padding(top = 8.dp),
                )
            }

            // 4. Floating Active Tool Legend Pill (bottom-left above sheet)
            SlideMapActiveToolPill(
                isPanMode = isPanMode,
                layersState = layersState,
                freeZoneCount = freeZonesDraft.size,
                cutoutCount = stepCutouts.size,
                hasSpotlight = focusRectDraft != null,
                onClick = { layersPickerExpanded = !layersPickerExpanded },
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 10.dp, bottom = bottomOverlayReserve + 8.dp),
            )

            // 5. Floating Zoom / Pan / Mini-map Controls (bottom-right above sheet)
            SlideZoomControlBar(
                zoomScale = zoomScale,
                onZoomIn = { applyZoom(SlideZoomDefaults.stepIn(zoomScale)) },
                onZoomOut = { applyZoom(SlideZoomDefaults.stepOut(zoomScale)) },
                onResetZoom = { applyZoom(1f, Offset.Zero) },
                darkSurface = false,
                showPanToggle = true,
                isPanMode = isPanMode,
                onTogglePanMode = { isPanMode = !isPanMode },
                panOffset = panOffset,
                stageSize = canvasFrameSize,
                tagPrefix = "editor_zoom",
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 10.dp, bottom = bottomOverlayReserve + 8.dp),
            )

            // 6. Google Maps Expandable Bottom Inspector Sheet
            SlideMapBottomSheet(
                maxContainerHeight = containerHeight,
                detent = sheetDetent,
                onDetentChange = { sheetDetent = it },
                activeTab = activeSheetTab,
                onSelectTab = { tab ->
                    activeSheetTab = tab
                    when (tab) {
                        SlideSheetTab.FREE_ZONES -> viewModel.selectActiveSlideReviewLayer(SlideMapLayer.FREE_ZONES)
                        SlideSheetTab.SPOTLIGHT -> viewModel.selectActiveSlideReviewLayer(SlideMapLayer.SPOTLIGHT)
                        SlideSheetTab.CUTOUTS -> viewModel.selectActiveSlideReviewLayer(SlideMapLayer.CUTOUTS)
                        SlideSheetTab.DETAILS, SlideSheetTab.OCR -> Unit
                    }
                },
                step = step,
                layersState = layersState,
                titleDraft = titleDraft,
                onTitleDraftChange = { titleDraft = it },
                instructionDraft = instructionDraft,
                onInstructionDraftChange = { instructionDraft = it },
                includedDraft = includedDraft,
                onIncludedDraftChange = { includedDraft = it },
                hasUnsavedChanges = hasUnsavedChanges,
                levelDraft = levelDraft,
                safeZoneAreaPct = FreeZoneManager.largestAreaFraction(freeZonesDraft)?.let {
                    SlideLevel.fromAreaFraction(it)
                },
                onLevelCommit = { updatedLevel ->
                    levelDraft = updatedLevel
                    viewModel.updateTutorialStepLevel(step, updatedLevel)
                },
                outlineLevelDraft = outlineLevelDraft,
                isDividerDraft = isDividerDraft,
                descendantCount = descendantCount,
                onOutlineLevelChange = { nextLevel ->
                    outlineLevelDraft = nextLevel
                    viewModel.updateTutorialStepOutline(step, nextLevel, isDividerDraft)
                },
                onIsDividerChange = { divider ->
                    isDividerDraft = divider
                    viewModel.updateTutorialStepOutline(step, outlineLevelDraft, divider)
                },
                onShiftBranch = if (descendantCount > 0) {
                    { delta ->
                        viewModel.shiftTutorialSubtreeOutlineLevel(step.tutorialId, step.id, delta)
                    }
                } else {
                    null
                },
                spatialDxDraft = spatialDxDraft,
                spatialDyDraft = spatialDyDraft,
                spatialDzDraft = spatialDzDraft,
                onSpatialPreviewChange = { nx, ny, nz ->
                    spatialDxDraft = SlideSpatial.clamp(nx)
                    spatialDyDraft = SlideSpatial.clamp(ny)
                    spatialDzDraft = SlideSpatial.clamp(nz)
                },
                onSpatialCommit = { nx, ny, nz ->
                    val cx = SlideSpatial.clamp(nx)
                    val cy = SlideSpatial.clamp(ny)
                    val cz = SlideSpatial.clamp(nz)
                    spatialDxDraft = cx
                    spatialDyDraft = cy
                    spatialDzDraft = cz
                    viewModel.updateTutorialStepSpatial(step, cx, cy, cz)
                },
                onOpenIn3D = {
                    viewModel.selectTutorialStep(step.id)
                    viewModel.openSlideshowIn3D()
                },
                onSaveStep = {
                    viewModel.saveTutorialStep(
                        step = step,
                        stepTitle = titleDraft,
                        actionInstruction = instructionDraft,
                        isIncluded = includedDraft,
                        focusRect = focusRectDraft,
                        level = levelDraft,
                        outlineLevel = outlineLevelDraft,
                        isDivider = isDividerDraft,
                        spatialDx = spatialDxDraft,
                        spatialDy = spatialDyDraft,
                        spatialDz = spatialDzDraft,
                    )
                },
                freeZones = freeZonesDraft,
                selectedZoneIndex = clampedSelectedZoneIndex,
                isDetectingSafeZones = tutorialUiState.isDetectingSafeZones,
                isCroppingBorders = tutorialUiState.isCroppingBorders,
                onSelectZone = { idx -> selectedZoneIndex = idx },
                onAddZone = {
                    val candidate = FreeZoneManager.findNextNonOverlappingZone(freeZonesDraft)
                    if (candidate != null) {
                        commitZones(freeZonesDraft + candidate, freeZonesDraft.size)
                    } else {
                        viewModel.emitTutorialSnackbar(
                            if (freeZonesDraft.size >= FreeZoneManager.MAX_MANUAL_ZONES) {
                                "Max ${FreeZoneManager.MAX_MANUAL_ZONES} free zones reached"
                            } else {
                                "No open space left — remove or shrink a zone first"
                            },
                        )
                    }
                },
                onRemoveSelectedZone = {
                    val (remaining, nextActive) = FreeZoneManager.removeZoneAt(freeZonesDraft, clampedSelectedZoneIndex)
                    commitZones(remaining, nextActive)
                },
                onScaleSelectedZone = { factor ->
                    val current = freeZonesDraft.getOrNull(clampedSelectedZoneIndex) ?: return@SlideMapBottomSheet
                    val scaled = FreeZoneManager.scaleAroundCenter(current, factor)
                    val nextList = freeZonesDraft.toMutableList().apply { set(clampedSelectedZoneIndex, scaled) }
                    commitZones(nextList, clampedSelectedZoneIndex)
                },
                onFixOverlaps = {
                    val fixed = FreeZoneManager.removeOverlapsKeepingLargest(freeZonesDraft)
                    commitZones(fixed, 0)
                },
                onDetectSafeZonesAuto = { viewModel.detectSafeZoneForStep(step) },
                onCropBorders = { viewModel.cropBordersForStep(step) },
                onClearAllZones = { commitZones(emptyList(), 0) },
                canUndoZone = zoneHistory.canUndo,
                canRedoZone = zoneHistory.canRedo,
                onUndoZone = {
                    zoneHistory.undo(freeZonesDraft, clampedSelectedZoneIndex)?.let(::applyZoneSnapshot)
                },
                onRedoZone = {
                    zoneHistory.redo(freeZonesDraft, clampedSelectedZoneIndex)?.let(::applyZoneSnapshot)
                },
                focusRect = focusRectDraft,
                onAddSpotlight = {
                    val defaultRect = NormalizedFocusRect.defaultCenter()
                    focusRectDraft = defaultRect
                    viewModel.updateTutorialStepFocus(step, defaultRect)
                },
                onAutoFocus = { viewModel.computeAutoFocusForStep(step) },
                onToggleDimmedBackdrop = { viewModel.setSlideReviewDimBackdrop(!layersState.dimSpotlightBackdrop) },
                onClearFocus = {
                    focusRectDraft = null
                    viewModel.updateTutorialStepFocus(step, null)
                },
                cutouts = stepCutouts,
                selectedCutoutId = selectedCutoutId,
                cutoutConfig = tutorialUiState.cutoutConfig,
                isDetectingCutouts = tutorialUiState.isDetectingCutouts,
                cutoutProgressText = tutorialUiState.cutoutProgressText,
                totalDeckCutouts = totalDeckCutouts,
                rejectedCutouts = stepRejectedCutouts,
                hasCachedCutoutMasks = hasCachedCutoutMasks,
                canUndoCutout = canUndoCutout,
                canRedoCutout = canRedoCutout,
                showRejectedCutouts = showRejectedCutouts,
                cutoutSoloMode = cutoutSoloMode,
                cutoutBrushMode = cutoutBrushMode,
                cutoutBrushSize = cutoutBrushSize,
                resolveFile = { rel ->
                    runCatching { viewModel.tutorialRepository.storageEngine.resolveFile(rel) }.getOrNull()
                },
                onSelectCutout = { id -> selectedCutoutId = id },
                onCutoutConfigChange = { nextCfg -> viewModel.updateCutoutConfig(nextCfg) },
                onDetectCutouts = { forceRerun -> viewModel.detectCutoutsForStep(step, forceRerunMlKit = forceRerun) },
                onRestoreRejectedCutout = { rawIdx -> viewModel.restoreRejectedCutoutCandidate(step, rawIdx) },
                onToggleShowRejectedCutouts = { showRejectedCutouts = !showRejectedCutouts },
                onToggleCutoutSoloMode = { cutoutSoloMode = !cutoutSoloMode },
                onCutoutBrushModeChange = { next ->
                    cutoutBrushMode = next
                    if (next != CutoutBrushMode.NONE) isPanMode = false
                },
                onCutoutBrushSizeChange = { next -> cutoutBrushSize = next },
                onRenameCutout = { id, label -> viewModel.renameCutout(step, id, label) },
                onPromoteCutoutToSpotlight = { rec ->
                    val rect = NormalizedFocusRect(
                        x = rec.normBounds.left,
                        y = rec.normBounds.top,
                        width = rec.normBounds.width,
                        height = rec.normBounds.height,
                    ).clamped()
                    focusRectDraft = rect
                    viewModel.updateTutorialStepFocus(step, rect)
                    viewModel.setSlideReviewLayerVisible(SlideMapLayer.SPOTLIGHT, true)
                    viewModel.emitTutorialSnackbar("Updated Spotlight from cutout bounds")
                },
                onExcludeCutoutFromFreeZones = { rec ->
                    val cb = rec.normBounds
                    val remaining = freeZonesDraft.filterNot { z ->
                        val ix = minOf(z.right, cb.right) - maxOf(z.x, cb.left)
                        val iy = minOf(z.bottom, cb.bottom) - maxOf(z.y, cb.top)
                        ix > 0f && iy > 0f
                    }
                    if (remaining.size == freeZonesDraft.size) {
                        viewModel.emitTutorialSnackbar("No Free Zones overlap this cutout")
                    } else {
                        commitZones(remaining, 0)
                        viewModel.emitTutorialSnackbar("Removed ${freeZonesDraft.size - remaining.size} overlapping Free Zone(s)")
                    }
                },
                onUndoCutout = { viewModel.undoCutoutEdit(step) },
                onRedoCutout = { viewModel.redoCutoutEdit(step) },
                onRemoveCutout = { id -> viewModel.removeCutoutFromStep(step, id) },
                onClearAllCutouts = { viewModel.clearCutoutsForStep(step) },
                onQuickExportCutoutsZip = {
                    tutorialUiState.selectedProject?.let { proj ->
                        viewModel.quickExportSubjectCutoutsZip(proj)
                    }
                },
                redactionStyle = redactionStyle,
                onRedactionStyleChange = { redactionStyle = it },
                onScanOcr = { viewModel.scanOcrForStep(step) },
                onUseSuggestedTitle = { titleDraft = it },
                onCopyOcrText = { text ->
                    clipboard.setText(AnnotatedString(text))
                    viewModel.emitTutorialSnackbar("Copied OCR text to clipboard")
                },
                onRedactPii = { viewModel.redactSensitiveTextOnStep(step, redactionStyle) },
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }

    if (showDeleteBranchDialog) {
        DeleteHeadingBranchDialog(
            headingStep = step,
            descendantCount = descendantCount,
            onKeepSlidesPromote = {
                showDeleteBranchDialog = false
                viewModel.deleteTutorialHeadingKeepSlides(step)
            },
            onDeleteBranch = {
                showDeleteBranchDialog = false
                viewModel.deleteTutorialSubtree(step)
            },
            onDismiss = { showDeleteBranchDialog = false },
        )
    }
}
