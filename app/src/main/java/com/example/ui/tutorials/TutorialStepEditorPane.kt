package com.example.ui.tutorials

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CropFree
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PersonSearch
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.ViewSidebar
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.capture.FreeZoneManager
import com.example.capture.LiveCaptureState
import com.example.capture.RedactionStyle
import com.example.capture.SlideLevel
import com.example.capture.SlideOutline
import com.example.capture.SlideOutlineItem
import com.example.capture.SlideOutlineTree
import com.example.capture.SubjectCutoutMath
import com.example.data.local.TutorialStepEntity
import com.example.ui.viewmodel.MobantViewModel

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
    var showDeleteBranchDialog by remember(step.id) { mutableStateOf(false) }
    var activeOverlayLayer by remember(step.id) { mutableStateOf(OverlayVisualStyle.SAFE_ZONE) }
    var showCutoutsLayer by remember(step.id) { mutableStateOf(false) }
    val stepCutouts = remember(step.id, step.subjectCutoutsJson) {
        SubjectCutoutMath.decodeCutoutRecords(step.subjectCutoutsJson)
    }
    var selectedCutoutId by remember(step.id) { mutableStateOf<String?>(null) }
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
    var dimmedBackdropPreview by remember(step.id) { mutableStateOf(true) }
    var zoomScale by remember(step.id) { mutableFloatStateOf(1f) }
    var panOffset by remember(step.id) { mutableStateOf(Offset.Zero) }
    var isPanMode by remember(step.id) { mutableStateOf(false) }
    var canvasFrameSize by remember(step.id) { mutableStateOf(IntSize.Zero) }
    var dragStartSnapshot by remember(step.id) { mutableStateOf<FreeZoneSnapshot?>(null) }
    val zoneHistory = remember(step.id) { FreeZoneHistory() }
    val tutorialUiState by viewModel.tutorialsController.uiState.collectAsStateWithLifecycle()
    val overlappingIndices = remember(freeZonesDraft) { FreeZoneManager.overlappingIndices(freeZonesDraft) }
    val clampedSelectedZoneIndex = if (freeZonesDraft.isEmpty()) 0 else selectedZoneIndex.coerceIn(0, freeZonesDraft.lastIndex)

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

    Card(
        modifier = modifier.fillMaxSize(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val compactHeader = maxWidth < 680.dp
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (showBackButton) {
                            IconButton(
                                onClick = onBack,
                                modifier = Modifier.testTag("tutorial_step_back_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "Back to step list",
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        } else if (showFilmstripToggle && onToggleFilmstrip != null) {
                            IconButton(
                                onClick = onToggleFilmstrip,
                                modifier = Modifier.testTag("tutorial_toggle_filmstrip_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.ViewSidebar,
                                    contentDescription = stringResource(
                                        if (isFilmstripCollapsed) {
                                            R.string.tutorial_show_filmstrip_cd
                                        } else {
                                            R.string.tutorial_hide_filmstrip_cd
                                        },
                                    ),
                                    tint = if (isFilmstripCollapsed) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(8.dp),
                        ) {
                            Text(
                                text = if (compactHeader) {
                                    "#${step.orderIndex + 1}/$totalSteps"
                                } else {
                                    "SLIDE ${step.orderIndex + 1} / $totalSteps"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                        if (onSwitchToRecord != null && liveCapture != null) {
                            RecordModeChip(
                                liveCapture = liveCapture,
                                stepCount = totalSteps,
                                onClick = onSwitchToRecord,
                            )
                        }
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(0.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (onOpenFullscreenReview != null) {
                            IconButton(
                                onClick = onOpenFullscreenReview,
                                modifier = Modifier.testTag("tutorial_open_fullscreen_review_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.OpenInFull,
                                    contentDescription = stringResource(R.string.tutorial_open_fullscreen_review_cd),
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                        if (compactHeader) {
                            IconButton(
                                onClick = { viewModel.handoffEditTutorialStepImage(step, fromMiniApp = "Tutorials") },
                                modifier = Modifier.testTag("tutorial_edit_image_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.AutoFixHigh,
                                    contentDescription = "Edit Image",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            if (step.artifactId != null) {
                                IconButton(
                                    onClick = { viewModel.handoffOpenTutorialStepInFiles(step) },
                                    modifier = Modifier.testTag("tutorial_inspect_in_files_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.FolderOpen,
                                        contentDescription = "Open in Files",
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }
                        } else {
                            FilledTonalButton(
                                onClick = { viewModel.handoffEditTutorialStepImage(step, fromMiniApp = "Tutorials") },
                                modifier = Modifier.testTag("tutorial_edit_image_button"),
                            ) {
                                Icon(Icons.Filled.AutoFixHigh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Edit Image")
                            }
                            if (step.artifactId != null) {
                                OutlinedButton(
                                    onClick = { viewModel.handoffOpenTutorialStepInFiles(step) },
                                    modifier = Modifier.testTag("tutorial_inspect_in_files_button"),
                                ) {
                                    Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Open in Files")
                                }
                            }
                        }
                        IconButton(
                            onClick = {
                                if (SlideOutline.isHeading(step.outlineLevel) && descendantCount > 0) {
                                    showDeleteBranchDialog = true
                                } else {
                                    viewModel.deleteTutorialStep(step)
                                }
                            },
                            modifier = Modifier.testTag("tutorial_delete_step_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Delete,
                                contentDescription = "Delete step",
                                tint = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
            }

            if (ancestorPairs.isNotEmpty()) {
                SlideOutlineBreadcrumbBar(
                    ancestors = ancestorPairs,
                    onSelectAncestor = { uid ->
                        allSteps.firstOrNull { it.stepUid == uid }?.let { ancestor ->
                            viewModel.selectTutorialStep(ancestor.id)
                        }
                    },
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }

            // Interactive Spotlight / Callout Canvas over Screenshot with Zoom & Pan Controls
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 260.dp, max = 560.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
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
                val frameHeight = if (maxHeight < 560.dp) maxHeight else 560.dp
                val fitWidth = frameHeight * imageAspectRatio
                val imageBoxModifier = if (fitWidth <= maxWidth) {
                    Modifier
                        .height(frameHeight)
                        .aspectRatio(imageAspectRatio)
                } else {
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(imageAspectRatio)
                }

                Box(
                    modifier = imageBoxModifier
                        .graphicsLayer(
                            scaleX = zoomScale,
                            scaleY = zoomScale,
                            translationX = panOffset.x,
                            translationY = panOffset.y,
                        )
                        .clip(RoundedCornerShape(8.dp))
                        .testTag("tutorial_spotlight_canvas"),
                ) {
                    AsyncImage(
                        model = imageRequest,
                        contentDescription = "Screenshot for ${step.stepTitle}",
                        contentScale = ContentScale.FillBounds,
                        modifier = Modifier.fillMaxSize(),
                    )
                    SpotlightCalloutOverlay(
                        focusRect = focusRectDraft,
                        dimmedBackdrop = dimmedBackdropPreview && !showCutoutsLayer && activeOverlayLayer == OverlayVisualStyle.SPOTLIGHT,
                        interactive = !isPanMode && !showCutoutsLayer && activeOverlayLayer == OverlayVisualStyle.SPOTLIGHT,
                        visualStyle = OverlayVisualStyle.SPOTLIGHT,
                        zoomScale = zoomScale,
                        onFocusPreviewChange = { updated -> focusRectDraft = updated },
                        onFocusCommit = { committed ->
                            focusRectDraft = committed
                            viewModel.updateTutorialStepFocus(step, committed)
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                    SpotlightCalloutOverlay(
                        focusRect = freeZonesDraft.firstOrNull(),
                        secondaryRects = if (freeZonesDraft.size > 1) freeZonesDraft.drop(1) else emptyList(),
                        dimmedBackdrop = false,
                        interactive = !isPanMode && !showCutoutsLayer && activeOverlayLayer == OverlayVisualStyle.SAFE_ZONE,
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
                    if (showCutoutsLayer && stepCutouts.isNotEmpty()) {
                        SubjectCutoutOverlay(
                            cutouts = stepCutouts,
                            selectedCutoutId = selectedCutoutId,
                            zoomScale = zoomScale,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }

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
                        .padding(6.dp),
                )
            }

            // Overlay Layer Switcher (Free Zones shown first and active by default)
            val zoneCount = freeZonesDraft.size
            val totalDeckCutouts = remember(allSteps) {
                allSteps.sumOf { SubjectCutoutMath.decodeCutoutRecords(it.subjectCutoutsJson).size }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.horizontalScroll(rememberScrollState()),
            ) {
                FilterChip(
                    selected = !showCutoutsLayer && activeOverlayLayer == OverlayVisualStyle.SAFE_ZONE,
                    onClick = {
                        showCutoutsLayer = false
                        activeOverlayLayer = OverlayVisualStyle.SAFE_ZONE
                    },
                    label = { Text(if (zoneCount > 0) "Free Zones ($zoneCount)" else "Free Zones") },
                    leadingIcon = {
                        Icon(Icons.Filled.CropFree, contentDescription = null, modifier = Modifier.size(16.dp))
                    },
                    modifier = Modifier.testTag("tutorial_layer_safe_zone_chip"),
                )
                FilterChip(
                    selected = !showCutoutsLayer && activeOverlayLayer == OverlayVisualStyle.SPOTLIGHT,
                    onClick = {
                        showCutoutsLayer = false
                        activeOverlayLayer = OverlayVisualStyle.SPOTLIGHT
                    },
                    label = { Text("Spotlight") },
                    leadingIcon = {
                        Icon(Icons.Filled.CenterFocusStrong, contentDescription = null, modifier = Modifier.size(16.dp))
                    },
                    modifier = Modifier.testTag("tutorial_layer_spotlight_chip"),
                )
                FilterChip(
                    selected = showCutoutsLayer,
                    onClick = { showCutoutsLayer = true },
                    label = { Text(if (stepCutouts.isNotEmpty()) "Cutouts (${stepCutouts.size})" else "Cutouts") },
                    leadingIcon = {
                        Icon(Icons.Filled.PersonSearch, contentDescription = null, modifier = Modifier.size(16.dp))
                    },
                    modifier = Modifier.testTag("tutorial_layer_cutouts_chip"),
                )
            }

            if (showCutoutsLayer) {
                SubjectCutoutsPanel(
                    cutouts = stepCutouts,
                    selectedCutoutId = selectedCutoutId,
                    cutoutStatus = step.subjectCutoutStatus,
                    config = tutorialUiState.cutoutConfig,
                    isDetecting = tutorialUiState.isDetectingCutouts,
                    progressText = tutorialUiState.cutoutProgressText,
                    totalDeckCutouts = totalDeckCutouts,
                    resolveFile = { rel ->
                        runCatching { viewModel.tutorialRepository.storageEngine.resolveFile(rel) }.getOrNull()
                    },
                    onSelectCutout = { id -> selectedCutoutId = id },
                    onConfigChange = { nextCfg -> viewModel.updateCutoutConfig(nextCfg) },
                    onDetectCurrentSlide = { viewModel.detectCutoutsForStep(step) },
                    onRemoveCutout = { id -> viewModel.removeCutoutFromStep(step, id) },
                    onClearAllCutouts = { viewModel.clearCutoutsForStep(step) },
                    onQuickExportZip = {
                        tutorialUiState.selectedProject?.let { proj ->
                            viewModel.quickExportSubjectCutoutsZip(proj)
                        }
                    },
                )
            } else if (activeOverlayLayer == OverlayVisualStyle.SPOTLIGHT) {
                SpotlightControlsPanel(
                    focusRect = focusRectDraft,
                    dimmedBackdropPreview = dimmedBackdropPreview,
                    canAutoFocus = step.orderIndex > 0,
                    onAddSpotlight = {
                        val defaultRect = NormalizedFocusRect.defaultCenter()
                        focusRectDraft = defaultRect
                        viewModel.updateTutorialStepFocus(step, defaultRect)
                    },
                    onAutoFocus = { viewModel.computeAutoFocusForStep(step) },
                    onToggleDimmedBackdrop = { dimmedBackdropPreview = !dimmedBackdropPreview },
                    onClearFocus = {
                        focusRectDraft = null
                        viewModel.updateTutorialStepFocus(step, null)
                    },
                )
            } else {
                FreeZoneManagerPanel(
                    zones = freeZonesDraft,
                    selectedZoneIndex = clampedSelectedZoneIndex,
                    safeZoneStatus = step.safeZoneStatus,
                    isDetecting = tutorialUiState.isDetectingSafeZones,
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
                        val current = freeZonesDraft.getOrNull(clampedSelectedZoneIndex) ?: return@FreeZoneManagerPanel
                        val scaled = FreeZoneManager.scaleAroundCenter(current, factor)
                        val nextList = freeZonesDraft.toMutableList().apply { set(clampedSelectedZoneIndex, scaled) }
                        commitZones(nextList, clampedSelectedZoneIndex)
                    },
                    onFixOverlaps = {
                        val fixed = FreeZoneManager.removeOverlapsKeepingLargest(freeZonesDraft)
                        commitZones(fixed, 0)
                    },
                    onDetectAuto = { viewModel.detectSafeZoneForStep(step) },
                    onCropBorders = { viewModel.cropBordersForStep(step) },
                    onClearAll = { commitZones(emptyList(), 0) },
                    canUndo = zoneHistory.canUndo,
                    canRedo = zoneHistory.canRedo,
                    onUndo = {
                        zoneHistory.undo(freeZonesDraft, clampedSelectedZoneIndex)?.let(::applyZoneSnapshot)
                    },
                    onRedo = {
                        zoneHistory.redo(freeZonesDraft, clampedSelectedZoneIndex)?.let(::applyZoneSnapshot)
                    },
                )
            }

            StepLevelEditorPanel(
                level = levelDraft,
                safeZoneAreaPct = FreeZoneManager.largestAreaFraction(freeZonesDraft)?.let {
                    SlideLevel.fromAreaFraction(it)
                },
                onLevelCommit = { updatedLevel ->
                    levelDraft = updatedLevel
                    viewModel.updateTutorialStepLevel(step, updatedLevel)
                },
            )

            StepOutlineEditorPanel(
                outlineLevel = outlineLevelDraft,
                isDivider = isDividerDraft,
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
            )

            OutlinedTextField(
                value = titleDraft,
                onValueChange = { titleDraft = it },
                label = { Text("Step Headline") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("tutorial_step_title_input"),
            )

            OutlinedTextField(
                value = instructionDraft,
                onValueChange = { instructionDraft = it },
                label = { Text("Action Instruction") },
                placeholder = { Text("Describe the tap, input, or action the user should take...") },
                minLines = 3,
                maxLines = 6,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("tutorial_step_instruction_input"),
            )

            // Offline OCR & Privacy Redaction Panel
            StepOcrPrivacyPanel(
                step = step,
                redactionStyle = redactionStyle,
                onRedactionStyleChange = { redactionStyle = it },
                onScanOcr = { viewModel.scanOcrForStep(step) },
                onUseSuggestedTitle = { titleDraft = it },
                onCopyOcrText = { text ->
                    clipboard.setText(AnnotatedString(text))
                    viewModel.emitTutorialSnackbar("Copied OCR text to clipboard")
                },
                onRedactPii = { viewModel.redactSensitiveTextOnStep(step, redactionStyle) },
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Include in Slideshow", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Toggle off to keep this frame as reference without showing it in exports.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = includedDraft,
                    onCheckedChange = { includedDraft = it },
                    modifier = Modifier.testTag("tutorial_step_include_switch"),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                Button(
                    onClick = {
                        viewModel.saveTutorialStep(
                            step = step,
                            stepTitle = titleDraft,
                            actionInstruction = instructionDraft,
                            isIncluded = includedDraft,
                            focusRect = focusRectDraft,
                            level = levelDraft,
                            outlineLevel = outlineLevelDraft,
                            isDivider = isDividerDraft,
                        )
                    },
                    modifier = Modifier.testTag("tutorial_save_step_button"),
                ) {
                    Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Save Step")
                }
            }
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
