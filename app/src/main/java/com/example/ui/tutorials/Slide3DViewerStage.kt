package com.example.ui.tutorials

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.capture.Slide3DInteractionMode
import com.example.capture.SlideCamera3D
import com.example.capture.SlideOutlineNode
import com.example.capture.SlideSpatial
import com.example.capture.SlideSpatialItem
import com.example.capture.SlideSpatialLayoutMode
import com.example.capture.SlideSpatialMath
import com.example.capture.Slide3DUndoEntry
import com.example.capture.Vec3f
import com.example.data.local.TutorialStepEntity
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.launch

/**
 * Pure Jetpack Compose interactive 3D card viewer stage for tutorial slides.
 * Uses painter's-algorithm perspective projection from [SlideSpatialMath] — zero external 3D SDKs.
 */
@Composable
fun Slide3DViewerStage(
    steps: List<TutorialStepEntity>,
    outlineNodes: List<SlideOutlineNode>,
    matchedStepIds: Set<Long>,
    isFilterActive: Boolean,
    initialFocusIndex: Int,
    cacheBustToken: Long,
    resolveImageFile: (String) -> File,
    onSelectSlide: (Int) -> Unit,
    onUpdateStepSpatial: ((TutorialStepEntity, Int, Int, Int) -> Unit)? = null,
    onResetAllSpatialOffsets: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()

    var interactionMode by rememberSaveable { mutableStateOf(Slide3DInteractionMode.ORBIT) }
    var layoutMode by rememberSaveable { mutableStateOf(SlideSpatialLayoutMode.AUTO_SPREAD) }
    var hideFiltered by rememberSaveable { mutableStateOf(false) }
    var inspectorOpen by rememberSaveable { mutableStateOf(false) }
    var showResetAllDialog by remember { mutableStateOf(false) }

    val safeInitialStepId = steps.getOrNull(initialFocusIndex.coerceIn(0, (steps.size - 1).coerceAtLeast(0)))?.id
    var selectedStepId by remember(steps.size) { mutableStateOf(safeInitialStepId) }

    // Live drag / slider preview override so 60 fps updates never wait on Room
    var previewOverride by remember { mutableStateOf<Pair<Long, Triple<Int, Int, Int>>?>(null) }
    var undoEntry by remember { mutableStateOf<Slide3DUndoEntry?>(null) }

    // Camera state (Animatable for smooth spring fly-to transitions)
    val initialHomeZoom = remember(steps.size, layoutMode) {
        SlideSpatialMath.computeHomeZoom(steps.size, layoutMode)
    }
    var cameraYaw by remember { mutableFloatStateOf(SlideCamera3D.DEFAULT_YAW_DEG) }
    var cameraPitch by remember { mutableFloatStateOf(SlideCamera3D.DEFAULT_PITCH_DEG) }
    var cameraZoom by remember { mutableFloatStateOf(initialHomeZoom) }
    var targetX by remember { mutableFloatStateOf(0f) }
    var targetY by remember { mutableFloatStateOf(0f) }
    var targetZ by remember { mutableFloatStateOf(0f) }

    val camera = SlideCamera3D(
        yawDeg = cameraYaw,
        pitchDeg = cameraPitch,
        zoom = cameraZoom,
        targetX = targetX,
        targetY = targetY,
        targetZ = targetZ,
    ).clamped()

    fun animateCameraTo(target: SlideCamera3D) {
        val clamped = target.clamped()
        scope.launch {
            launch { Animatable(cameraYaw).animateTo(clamped.yawDeg, spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMediumLow)) { cameraYaw = value } }
            launch { Animatable(cameraPitch).animateTo(clamped.pitchDeg, spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMediumLow)) { cameraPitch = value } }
            launch { Animatable(cameraZoom).animateTo(clamped.zoom, spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMediumLow)) { cameraZoom = value } }
            launch { Animatable(targetX).animateTo(clamped.targetX, spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMediumLow)) { targetX = value } }
            launch { Animatable(targetY).animateTo(clamped.targetY, spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMediumLow)) { targetY = value } }
            launch { Animatable(targetZ).animateTo(clamped.targetZ, spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMediumLow)) { targetZ = value } }
        }
    }

    val spatialItems by remember(steps, matchedStepIds, isFilterActive, hideFiltered, previewOverride) {
        derivedStateOf {
            steps.mapIndexedNotNull { idx, step ->
                val isMatched = !isFilterActive || step.id in matchedStepIds
                if (hideFiltered && !isMatched) return@mapIndexedNotNull null
                val override = previewOverride?.takeIf { it.first == step.id }?.second
                SlideSpatialItem(
                    id = step.id,
                    uid = step.stepUid,
                    index = idx,
                    title = step.stepTitle,
                    outlineLevel = step.outlineLevel,
                    isDivider = step.isDivider,
                    dx = override?.first ?: step.spatialDx,
                    dy = override?.second ?: step.spatialDy,
                    dz = override?.third ?: step.spatialDz,
                    isMatched = isMatched,
                )
            }
        }
    }

    val hasAnyCustomOffsets = remember(steps) {
        steps.any { !SlideSpatial.isDefault(it.spatialDx, it.spatialDy, it.spatialDz) }
    }

    val nodeById = remember(outlineNodes) { outlineNodes.associateBy { it.item.id } }
    val selectedStep = remember(steps, selectedStepId) {
        steps.firstOrNull { it.id == selectedStepId } ?: steps.firstOrNull()
    }
    val selectedIndex = remember(steps, selectedStep?.id) {
        steps.indexOfFirst { it.id == selectedStep?.id }.coerceAtLeast(0)
    }
    val selectedDisplayCoords = remember(selectedStep, previewOverride) {
        val step = selectedStep
        if (step == null) {
            Triple(0, 0, 0)
        } else {
            val ov = previewOverride?.takeIf { it.first == step.id }?.second
            ov ?: Triple(
                SlideSpatial.clamp(step.spatialDx),
                SlideSpatial.clamp(step.spatialDy),
                SlideSpatial.clamp(step.spatialDz),
            )
        }
    }

    fun commitSpatialForStep(step: TutorialStepEntity, nx: Int, ny: Int, nz: Int) {
        val cx = SlideSpatial.clamp(nx)
        val cy = SlideSpatial.clamp(ny)
        val cz = SlideSpatial.clamp(nz)
        val prevDx = SlideSpatial.clamp(step.spatialDx)
        val prevDy = SlideSpatial.clamp(step.spatialDy)
        val prevDz = SlideSpatial.clamp(step.spatialDz)
        if (cx != prevDx || cy != prevDy || cz != prevDz) {
            undoEntry = Slide3DUndoEntry(step.id, prevDx, prevDy, prevDz)
            onUpdateStepSpatial?.invoke(step, cx, cy, cz)
        }
        previewOverride = null
    }

    // Re-focus camera smoothly when entering from a non-zero initial slide
    LaunchedEffect(Unit) {
        if (steps.size > 1) {
            cameraZoom = SlideSpatialMath.computeHomeZoom(steps.size, layoutMode)
        }
    }

    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.secondary
    val tertiaryColor = MaterialTheme.colorScheme.tertiary
    val backgroundTop = MaterialTheme.colorScheme.background
    val backgroundBottom = MaterialTheme.colorScheme.surface
    val gridColor = MaterialTheme.colorScheme.outlineVariant

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .testTag("slide_3d_stage"),
    ) {
        val canShowInspectorRail = maxWidth >= 720.dp
        val isWide = maxWidth >= 720.dp
        val effectiveInspectorOpen = canShowInspectorRail && inspectorOpen && selectedStep != null

        val stageWidthDp = if (effectiveInspectorOpen) (maxWidth - 288.dp).coerceAtLeast(240.dp) else maxWidth
        val cardWidthDp = remember(stageWidthDp) {
            (stageWidthDp.value * if (isWide) 0.24f else 0.36f).coerceIn(124f, 224f).dp
        }
        val cardHeightDp = remember(cardWidthDp) { cardWidthDp * 0.72f }

        val viewportWPx = with(density) { stageWidthDp.toPx() }
        val viewportHPx = with(density) { maxHeight.toPx() }
        val cardWidthPx = with(density) { cardWidthDp.toPx() }
        val cardHeightPx = with(density) { cardHeightDp.toPx() }

        val scene = remember(
            spatialItems,
            layoutMode,
            camera,
            viewportWPx,
            viewportHPx,
            cardWidthPx,
            cardHeightPx,
            selectedStep?.id,
            interactionMode,
        ) {
            SlideSpatialMath.projectScene(
                items = spatialItems,
                layoutMode = layoutMode,
                camera = camera,
                viewportWidth = viewportWPx,
                viewportHeight = viewportHPx,
                cardWidth = cardWidthPx,
                cardHeight = cardHeightPx,
                selectedStepId = selectedStep?.id,
                showSelectedAxes = interactionMode == Slide3DInteractionMode.MOVE_CARD,
            )
        }

        fun focusOnStep(stepId: Long) {
            val worldPos = scene.worldPositionsById[stepId] ?: return
            animateCameraTo(
                SlideCamera3D(
                    yawDeg = cameraYaw * 0.5f,
                    pitchDeg = 8f,
                    zoom = 1.28f,
                    targetX = worldPos.x,
                    targetY = worldPos.y,
                    targetZ = worldPos.z,
                ),
            )
        }

        Row(
            modifier = Modifier
                .fillMaxSize()
                .navigationBarsPadding(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                backgroundTop,
                                backgroundBottom,
                                backgroundTop,
                            ),
                        ),
                    ),
            ) {
                // Perspective Grid, Horizon Glow, Chapter Spines & Axis Gizmo
                Canvas(modifier = Modifier.fillMaxSize()) {
                    // Subtle atmospheric radial horizon glow behind center
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                primaryColor.copy(alpha = 0.14f),
                                Color.Transparent,
                            ),
                            center = Offset(size.width * 0.5f, size.height * 0.46f),
                            radius = size.minDimension * 0.62f,
                        ),
                        center = Offset(size.width * 0.5f, size.height * 0.46f),
                        radius = size.minDimension * 0.62f,
                    )

                    // Floor drafting grid
                    scene.floorGridSegments.forEach { seg ->
                        drawLine(
                            color = if (seg.isAccent) {
                                primaryColor.copy(alpha = seg.alpha)
                            } else {
                                gridColor.copy(alpha = seg.alpha * 1.4f)
                            },
                            start = Offset(seg.startX, seg.startY),
                            end = Offset(seg.endX, seg.endY),
                            strokeWidth = if (seg.isAccent) 1.6f else 1f,
                        )
                    }

                    // Chapter spine connectors
                    val dashEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
                    scene.spineSegments.forEach { seg ->
                        drawLine(
                            color = if (seg.isAccent) {
                                primaryColor.copy(alpha = seg.alpha)
                            } else {
                                tertiaryColor.copy(alpha = seg.alpha)
                            },
                            start = Offset(seg.startX, seg.startY),
                            end = Offset(seg.endX, seg.endY),
                            strokeWidth = if (seg.isAccent) 2.2f else 1.4f,
                            cap = StrokeCap.Round,
                            pathEffect = if (seg.isAccent) null else dashEffect,
                        )
                    }

                    // X/Y/Z axis gizmo on selected card in Move mode
                    val axisColors = listOf(primaryColor, secondaryColor, tertiaryColor)
                    scene.selectedAxesSegments.forEachIndexed { idx, seg ->
                        drawLine(
                            color = axisColors.getOrElse(idx) { primaryColor }.copy(alpha = seg.alpha),
                            start = Offset(seg.startX, seg.startY),
                            end = Offset(seg.endX, seg.endY),
                            strokeWidth = 3.2f,
                            cap = StrokeCap.Round,
                        )
                    }
                }

                // Depth-sorted 3D cards wrapped by unified Orbit / Pan / Zoom / Move gesture layer
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(interactionMode, selectedStep?.id, scene.cardsBackToFront.size, onUpdateStepSpatial != null) {
                            val touchSlop = viewConfiguration.touchSlop
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false, pass = androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                                val moveStartStep = selectedStep
                                val canMoveCard = interactionMode == Slide3DInteractionMode.MOVE_CARD &&
                                    moveStartStep != null &&
                                    onUpdateStepSpatial != null
                                val startDx = moveStartStep?.spatialDx ?: 0
                                val startDy = moveStartStep?.spatialDy ?: 0
                                val startDz = moveStartStep?.spatialDz ?: 0
                                var fracDx = 0f
                                var fracDy = 0f
                                var totalDragDist = 0f
                                var gestureEngaged = false
                                var draggedCard = false
                                val activeViewZ = scene.cardsBackToFront
                                    .firstOrNull { it.item.id == moveStartStep?.id }
                                    ?.viewPos?.z ?: scene.cameraDistance

                                do {
                                    val event = awaitPointerEvent(pass = androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                                    val pressedCount = event.changes.count { it.pressed }
                                    if (pressedCount >= 2) {
                                        gestureEngaged = true
                                        val zoomDelta = event.calculateZoom()
                                        val pan = event.calculatePan()
                                        if (abs(zoomDelta - 1f) > 0.002f || event.calculateCentroidSize() > 0f) {
                                            cameraZoom = (cameraZoom * zoomDelta).coerceIn(
                                                SlideCamera3D.MIN_ZOOM,
                                                SlideCamera3D.MAX_ZOOM,
                                            )
                                        }
                                        val panScale = scene.cameraDistance / scene.focalLengthPx.coerceAtLeast(1f)
                                        val yawRad = cameraYaw * (PI / 180.0)
                                        val cy = cos(yawRad).toFloat()
                                        val sy = sin(yawRad).toFloat()
                                        targetX -= pan.x * panScale * cy
                                        targetZ -= pan.x * panScale * sy
                                        targetY += pan.y * panScale
                                        event.changes.forEach { if (it.positionChanged()) it.consume() }
                                    } else if (pressedCount == 1) {
                                        val pan = event.calculatePan()
                                        totalDragDist += kotlin.math.sqrt(pan.x * pan.x + pan.y * pan.y)
                                        if (!gestureEngaged && totalDragDist >= touchSlop) {
                                            gestureEngaged = true
                                        }
                                        if (gestureEngaged && (abs(pan.x) > 0.1f || abs(pan.y) > 0.1f)) {
                                            if (canMoveCard && moveStartStep != null) {
                                                draggedCard = true
                                                val delta = SlideSpatialMath.screenDragToSpatialDelta(
                                                    dragXPx = pan.x,
                                                    dragYPx = pan.y,
                                                    camera = camera,
                                                    cardWidth = cardWidthPx,
                                                    cardViewZ = activeViewZ,
                                                    focalLengthPx = scene.focalLengthPx,
                                                )
                                                fracDx += delta.x
                                                fracDy += delta.y
                                                val nx = SlideSpatial.clamp((startDx + fracDx).roundToInt())
                                                val ny = SlideSpatial.clamp((startDy + fracDy).roundToInt())
                                                val nz = SlideSpatial.clamp(
                                                    previewOverride?.takeIf { it.first == moveStartStep.id }?.second?.third ?: startDz,
                                                )
                                                previewOverride = moveStartStep.id to Triple(nx, ny, nz)
                                            } else {
                                                cameraYaw = (cameraYaw + pan.x * 0.24f).coerceIn(
                                                    SlideCamera3D.MIN_YAW_DEG,
                                                    SlideCamera3D.MAX_YAW_DEG,
                                                )
                                                cameraPitch = (cameraPitch + pan.y * 0.20f).coerceIn(
                                                    SlideCamera3D.MIN_PITCH_DEG,
                                                    SlideCamera3D.MAX_PITCH_DEG,
                                                )
                                            }
                                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                                        }
                                    }
                                } while (event.changes.any { it.pressed })

                                if (draggedCard && moveStartStep != null) {
                                    val finalCoords = previewOverride?.takeIf { it.first == moveStartStep.id }?.second
                                    if (finalCoords != null) {
                                        commitSpatialForStep(moveStartStep, finalCoords.first, finalCoords.second, finalCoords.third)
                                    }
                                }
                            }
                        },
                ) {
                if (spatialItems.isEmpty()) {
                    Column(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.ViewInAr,
                            contentDescription = null,
                            tint = Color.White.copy(alpha = 0.4f),
                            modifier = Modifier.size(44.dp),
                        )
                        Text(
                            text = stringResource(R.string.slide_3d_empty_filtered),
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.72f),
                        )
                    }
                } else {
                    scene.cardsBackToFront.forEach { projected ->
                        val step = steps.getOrNull(projected.item.index) ?: return@forEach
                        val isSelected = step.id == selectedStep?.id
                        val isMoveTarget = isSelected && interactionMode == Slide3DInteractionMode.MOVE_CARD
                        val imageFile = remember(step.imageRelativePath) { resolveImageFile(step.imageRelativePath) }
                        val req = remember(imageFile, step.id, cacheBustToken) {
                            ImageRequest.Builder(context)
                                .data(imageFile)
                                .size(480)
                                .memoryCacheKey("${imageFile.absolutePath}_${step.id}_${cacheBustToken}_3d")
                                .diskCacheKey("${imageFile.absolutePath}_${step.id}_${cacheBustToken}")
                                .build()
                        }
                        val cardDesc = "Slide ${projected.item.index + 1}, ${projected.item.title}, " +
                            SlideSpatial.formatCompact(projected.item.dx, projected.item.dy, projected.item.dz)

                        Box(
                            modifier = Modifier
                                .requiredSize(cardWidthDp, cardHeightDp)
                                .graphicsLayer {
                                    // Offset from container's default TopStart to projected center
                                    translationX = projected.screenX - size.width * 0.5f
                                    translationY = projected.screenY - size.height * 0.5f
                                    scaleX = projected.perspectiveScale
                                    scaleY = projected.perspectiveScale
                                    rotationX = projected.tiltXDeg
                                    rotationY = projected.tiltYDeg
                                    alpha = if (isSelected) maxOf(projected.fogAlpha, 0.96f) else projected.fogAlpha
                                    cameraDistance = 14f * density.density
                                }
                                .semantics { contentDescription = cardDesc }
                                .pointerInput(step.id, projected.item.index) {
                                    detectTapGestures(
                                        onTap = {
                                            selectedStepId = step.id
                                        },
                                        onDoubleTap = {
                                            selectedStepId = step.id
                                            onSelectSlide(projected.item.index)
                                        },
                                    )
                                }
                                .testTag("slide_3d_card_${projected.item.index}"),
                        ) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (projected.item.isDivider) {
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainer
                                },
                                border = BorderStroke(
                                    width = if (isSelected || isMoveTarget) 2.5.dp else 1.dp,
                                    color = when {
                                        isMoveTarget -> secondaryColor
                                        isSelected -> primaryColor
                                        projected.item.isDivider -> tertiaryColor.copy(alpha = 0.72f)
                                        else -> Color.White.copy(alpha = 0.22f)
                                    },
                                ),
                                shadowElevation = if (isSelected) 10.dp else 3.dp,
                                modifier = Modifier.fillMaxSize(),
                            ) {
                                Column(modifier = Modifier.fillMaxSize()) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .weight(1f),
                                    ) {
                                        AsyncImage(
                                            model = req,
                                            contentDescription = null,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                        Row(
                                            modifier = Modifier
                                                .align(Alignment.TopStart)
                                                .padding(4.dp),
                                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Surface(
                                                shape = RoundedCornerShape(5.dp),
                                                color = if (isSelected) primaryColor else Color.Black.copy(alpha = 0.76f),
                                            ) {
                                                Text(
                                                    text = "#${projected.item.index + 1}",
                                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                                    color = if (isSelected) MaterialTheme.colorScheme.onPrimary else Color.White,
                                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                                                )
                                            }
                                            SlideOutlineBadge(
                                                outlineLevel = projected.item.outlineLevel,
                                                isDivider = projected.item.isDivider,
                                                darkBackdrop = true,
                                            )
                                        }
                                        if (!SlideSpatial.isDefault(projected.item.dx, projected.item.dy, projected.item.dz)) {
                                            Surface(
                                                shape = RoundedCornerShape(5.dp),
                                                color = Color.Black.copy(alpha = 0.74f),
                                                modifier = Modifier
                                                    .align(Alignment.TopEnd)
                                                    .padding(4.dp),
                                            ) {
                                                Text(
                                                    text = SlideSpatial.formatTuple(
                                                        projected.item.dx,
                                                        projected.item.dy,
                                                        projected.item.dz,
                                                    ),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = secondaryColor,
                                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                                                )
                                            }
                                        }
                                    }
                                    Text(
                                        text = projected.item.title,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                        ),
                                        color = if (isSelected) primaryColor else Color.White.copy(alpha = 0.90f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                                    )
                                }
                            }
                        }
                    }
                }
                }

                // Top floating mode bar
                Slide3DControlBar(
                    interactionMode = interactionMode,
                    layoutMode = layoutMode,
                    hideFiltered = hideFiltered,
                    isFilterActive = isFilterActive,
                    hasAnyCustomOffsets = hasAnyCustomOffsets && onResetAllSpatialOffsets != null,
                    camera = camera,
                    showInspectorToggle = canShowInspectorRail && onUpdateStepSpatial != null,
                    isInspectorOpen = inspectorOpen,
                    onInteractionModeChange = { next ->
                        interactionMode = next
                        if (next == Slide3DInteractionMode.MOVE_CARD && selectedStep == null) {
                            selectedStepId = steps.firstOrNull()?.id
                        }
                    },
                    onLayoutModeToggle = {
                        layoutMode = if (layoutMode == SlideSpatialLayoutMode.AUTO_SPREAD) {
                            SlideSpatialLayoutMode.MANUAL
                        } else {
                            SlideSpatialLayoutMode.AUTO_SPREAD
                        }
                        animateCameraTo(
                            SlideCamera3D.home().copy(
                                zoom = SlideSpatialMath.computeHomeZoom(steps.size, layoutMode),
                            ),
                        )
                    },
                    onHideFilteredToggle = { hideFiltered = !hideFiltered },
                    onResetView = {
                        animateCameraTo(
                            SlideCamera3D.home().copy(
                                zoom = SlideSpatialMath.computeHomeZoom(steps.size, layoutMode),
                            ),
                        )
                    },
                    onFrontView = { animateCameraTo(SlideCamera3D.front()) },
                    onTopView = { animateCameraTo(SlideCamera3D.topDown()) },
                    onRequestResetAllOffsets = { showResetAllDialog = true },
                    onToggleInspector = { inspectorOpen = !inspectorOpen },
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                )

                // Trailing Z-Depth scrub rail in Move mode
                androidx.compose.animation.AnimatedVisibility(
                    visible = interactionMode == Slide3DInteractionMode.MOVE_CARD &&
                        selectedStep != null &&
                        onUpdateStepSpatial != null,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = 10.dp),
                ) {
                    val step = selectedStep ?: return@AnimatedVisibility
                    Slide3DDepthRail(
                        dzValue = selectedDisplayCoords.third,
                        onPreviewDz = { nextZ ->
                            previewOverride = step.id to Triple(
                                selectedDisplayCoords.first,
                                selectedDisplayCoords.second,
                                nextZ,
                            )
                        },
                        onCommitDz = { nextZ ->
                            commitSpatialForStep(
                                step,
                                selectedDisplayCoords.first,
                                selectedDisplayCoords.second,
                                nextZ,
                            )
                        },
                    )
                }

                // Bottom floating card bar + undo pill + hint
                Slide3DBottomHud(
                    selectedStep = selectedStep,
                    selectedIndex = selectedIndex,
                    displayDx = selectedDisplayCoords.first,
                    displayDy = selectedDisplayCoords.second,
                    displayDz = selectedDisplayCoords.third,
                    interactionMode = interactionMode,
                    canUndo = undoEntry != null && onUpdateStepSpatial != null,
                    onUndo = {
                        val entry = undoEntry ?: return@Slide3DBottomHud
                        val targetStep = steps.firstOrNull { it.id == entry.stepId } ?: return@Slide3DBottomHud
                        onUpdateStepSpatial?.invoke(targetStep, entry.prevDx, entry.prevDy, entry.prevDz)
                        undoEntry = null
                        previewOverride = null
                    },
                    onCenterSelected = {
                        selectedStep?.let { focusOnStep(it.id) }
                    },
                    onToggleMoveMode = {
                        interactionMode = if (interactionMode == Slide3DInteractionMode.MOVE_CARD) {
                            Slide3DInteractionMode.ORBIT
                        } else {
                            Slide3DInteractionMode.MOVE_CARD
                        }
                    },
                    onOpenSelectedSlide = {
                        onSelectSlide(selectedIndex)
                    },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                )
            }

            // Optional tablet trailing inspector rail
            if (effectiveInspectorOpen && selectedStep != null) {
                val breadcrumb = nodeById[selectedStep.id]?.breadcrumb.orEmpty()
                Slide3DInspectorRail(
                    step = selectedStep,
                    slideIndex = selectedIndex,
                    breadcrumb = breadcrumb,
                    dx = selectedDisplayCoords.first,
                    dy = selectedDisplayCoords.second,
                    dz = selectedDisplayCoords.third,
                    cacheBustToken = cacheBustToken,
                    resolveImageFile = resolveImageFile,
                    onPreviewChange = { nx, ny, nz ->
                        previewOverride = selectedStep.id to Triple(nx, ny, nz)
                    },
                    onCommit = { nx, ny, nz ->
                        commitSpatialForStep(selectedStep, nx, ny, nz)
                    },
                    onClose = { inspectorOpen = false },
                )
            }
        }
    }

    if (showResetAllDialog) {
        ResetAllSpatialOffsetsDialog(
            onConfirm = {
                showResetAllDialog = false
                previewOverride = null
                undoEntry = null
                onResetAllSpatialOffsets?.invoke()
            },
            onDismiss = { showResetAllDialog = false },
        )
    }
}
