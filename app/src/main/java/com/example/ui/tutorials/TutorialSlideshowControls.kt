package com.example.ui.tutorials

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CropFree
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.ViewCarousel
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.ZoomOutMap
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.capture.FreeZoneManager
import com.example.data.local.TutorialProjectEntity
import com.example.data.local.TutorialStepEntity
import java.io.File

@Composable
internal fun SlideshowPagerStage(
    includedSteps: List<TutorialStepEntity>,
    pagerState: PagerState,
    resolveImageFile: (String) -> File,
    cacheBustToken: Long,
    overlayMode: SlideshowOverlayMode,
    isZoomed: Boolean,
    resetZoomSignal: Int,
    zoomCommandToken: Int = 0,
    zoomCommandTarget: Float = 1f,
    isPanMode: Boolean = false,
    onZoomStateChanged: (Boolean) -> Unit,
    onZoomScaleChanged: (Float) -> Unit = {},
    onViewportChanged: (Offset, IntSize) -> Unit = { _, _ -> },
    onTapPrev: () -> Unit,
    onTapNext: () -> Unit,
    onTapCenter: () -> Unit,
    isEditingFreeZones: Boolean = false,
    editingZones: List<NormalizedFocusRect> = emptyList(),
    selectedZoneIndex: Int = 0,
    onSelectZone: (Int) -> Unit = {},
    onZonePreviewChange: (Int, NormalizedFocusRect) -> Unit = { _, _ -> },
    onZoneCommit: (Int, NormalizedFocusRect) -> Unit = { _, _ -> },
    onAddZoneByDraw: (NormalizedFocusRect) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    HorizontalPager(
        state = pagerState,
        beyondViewportPageCount = 1,
        userScrollEnabled = !isZoomed && !isEditingFreeZones,
        modifier = modifier
            .fillMaxSize()
            .testTag("slideshow_pager"),
    ) { page ->
        val step = includedSteps[page]
        val isCurrentPage = page == pagerState.currentPage
        var scale by remember(step.id) { mutableFloatStateOf(1f) }
        var offset by remember(step.id) { mutableStateOf(Offset.Zero) }
        var stageSize by remember(step.id) { mutableStateOf(IntSize.Zero) }

        fun applyScale(nextScale: Float, nextOffset: Offset = offset) {
            val clampedScale = nextScale.coerceIn(SlideZoomDefaults.MIN_ZOOM, SlideZoomDefaults.MAX_ZOOM)
            val clampedOffset = SlideZoomDefaults.clampOffset(
                offset = nextOffset,
                scale = clampedScale,
                widthPx = stageSize.width.toFloat(),
                heightPx = stageSize.height.toFloat(),
            )
            scale = clampedScale
            offset = clampedOffset
            if (isCurrentPage) {
                onZoomScaleChanged(clampedScale)
                onZoomStateChanged(clampedScale > 1.05f)
                onViewportChanged(clampedOffset, stageSize)
            }
        }

        LaunchedEffect(isCurrentPage, resetZoomSignal) {
            if (!isCurrentPage || resetZoomSignal > 0) {
                applyScale(1f, Offset.Zero)
            }
        }

        LaunchedEffect(isCurrentPage, zoomCommandToken) {
            if (isCurrentPage && zoomCommandToken > 0) {
                applyScale(zoomCommandTarget)
            }
        }

        val imageFile = remember(step.imageRelativePath) { resolveImageFile(step.imageRelativePath) }
        val aspectRatio = rememberImageAspectRatio(imageFile)
        val imageRequest = remember(imageFile, step.id, cacheBustToken) {
            ImageRequest.Builder(context)
                .data(imageFile)
                .memoryCacheKey("${imageFile.absolutePath}_${step.id}_$cacheBustToken")
                .diskCacheKey("${imageFile.absolutePath}_${step.id}_$cacheBustToken")
                .build()
        }
        val focusRect = remember(step.id, step.focusX, step.focusY, step.focusWidth, step.focusHeight) {
            NormalizedFocusRect.fromStep(step)
        }
        val safeZones = remember(
            step.id,
            step.safeZoneX,
            step.safeZoneY,
            step.safeZoneWidth,
            step.safeZoneHeight,
            step.extraSafeZonesJson,
        ) {
            NormalizedFocusRect.allSafeZonesFromStep(step)
        }

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .onSizeChanged {
                    stageSize = it
                    if (isCurrentPage) onViewportChanged(offset, it)
                }
                .pointerInput(page, includedSteps.size, isEditingFreeZones) {
                    if (isEditingFreeZones) return@pointerInput
                    detectTapGestures(
                        onDoubleTap = {
                            if (scale > 1.05f) {
                                applyScale(1f, Offset.Zero)
                            } else {
                                applyScale(SlideZoomDefaults.DOUBLE_TAP_ZOOM)
                            }
                        },
                        onTap = { tapOffset ->
                            if (scale > 1.05f) {
                                onTapCenter()
                            } else {
                                val width = size.width.toFloat().coerceAtLeast(1f)
                                val fractionX = tapOffset.x / width
                                when {
                                    fractionX < 0.24f -> onTapPrev()
                                    fractionX > 0.76f -> onTapNext()
                                    else -> onTapCenter()
                                }
                            }
                        },
                    )
                }
                .pointerInput(page, isEditingFreeZones, isPanMode) {
                    val pass = if (isEditingFreeZones && !isPanMode) {
                        PointerEventPass.Initial
                    } else {
                        PointerEventPass.Main
                    }
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false, pass = pass)
                        do {
                            val event = awaitPointerEvent(pass = pass)
                            val pressedCount = event.changes.count { it.pressed }
                            val allowSingleDragPan = !isEditingFreeZones || isPanMode
                            if (pressedCount >= 2 || (allowSingleDragPan && scale > 1.01f)) {
                                val zoomChange = event.calculateZoom()
                                val panChange = event.calculatePan()
                                val newScale = (scale * zoomChange).coerceIn(
                                    SlideZoomDefaults.MIN_ZOOM,
                                    SlideZoomDefaults.MAX_ZOOM,
                                )
                                val newOffset = SlideZoomDefaults.clampOffset(
                                    offset = offset + panChange,
                                    scale = newScale,
                                    widthPx = size.width.toFloat(),
                                    heightPx = size.height.toFloat(),
                                )
                                scale = newScale
                                offset = newOffset
                                if (isCurrentPage) {
                                    onZoomScaleChanged(newScale)
                                    onZoomStateChanged(newScale > 1.05f)
                                    onViewportChanged(newOffset, stageSize)
                                }
                                event.changes.forEach { change ->
                                    if (change.positionChanged()) change.consume()
                                }
                            }
                        } while (event.changes.any { it.pressed })
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            val containerRatio = if (maxHeight.value > 0f) maxWidth.value / maxHeight.value else aspectRatio
            val fitModifier = if (aspectRatio >= containerRatio) {
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(aspectRatio)
            } else {
                Modifier
                    .fillMaxHeight()
                    .aspectRatio(aspectRatio)
            }

            Box(
                modifier = fitModifier
                    .graphicsLayer(
                        scaleX = scale,
                        scaleY = scale,
                        translationX = offset.x,
                        translationY = offset.y,
                    )
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xFF131A23)),
            ) {
                AsyncImage(
                    model = imageRequest,
                    contentDescription = "Slide ${page + 1}: ${step.stepTitle}",
                    contentScale = ContentScale.FillBounds,
                    modifier = Modifier.fillMaxSize(),
                )
                when {
                    isEditingFreeZones && isCurrentPage -> {
                        val overlapping = remember(editingZones) { FreeZoneManager.overlappingIndices(editingZones) }
                        SpotlightCalloutOverlay(
                            focusRect = editingZones.firstOrNull(),
                            secondaryRects = if (editingZones.size > 1) editingZones.drop(1) else emptyList(),
                            dimmedBackdrop = false,
                            interactive = !isPanMode,
                            visualStyle = OverlayVisualStyle.SAFE_ZONE,
                            selectedZoneIndex = selectedZoneIndex,
                            overlappingZoneIndices = overlapping,
                            zoomScale = scale,
                            onSelectZone = onSelectZone,
                            onZonePreviewChange = onZonePreviewChange,
                            onZoneCommit = onZoneCommit,
                            onAddZoneByDraw = onAddZoneByDraw,
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("slideshow_free_zones_editor_overlay_${step.id}"),
                        )
                    }
                    overlayMode == SlideshowOverlayMode.FREE_ZONES -> {
                        if (safeZones.isNotEmpty()) {
                            SpotlightCalloutOverlay(
                                focusRect = safeZones.first(),
                                secondaryRects = safeZones.drop(1),
                                dimmedBackdrop = false,
                                interactive = false,
                                visualStyle = OverlayVisualStyle.SAFE_ZONE,
                                zoomScale = scale,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .testTag("slideshow_free_zones_overlay_${step.id}"),
                            )
                        }
                    }
                    overlayMode == SlideshowOverlayMode.SPOTLIGHT -> {
                        if (focusRect != null) {
                            SpotlightCalloutOverlay(
                                focusRect = focusRect,
                                dimmedBackdrop = true,
                                interactive = false,
                                zoomScale = scale,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .testTag("slideshow_spotlight_overlay_${step.id}"),
                            )
                        }
                    }
                    else -> Unit
                }
            }
        }
    }
}

@Composable
internal fun SlideshowTopHud(
    project: TutorialProjectEntity,
    currentIndex: Int,
    totalSlides: Int,
    isCompact: Boolean,
    isFullscreen: Boolean,
    hasFreeZonesOnCurrent: Boolean,
    hasSpotlightOnCurrent: Boolean,
    overlayMode: SlideshowOverlayMode,
    showFilmstrip: Boolean,
    canToggleFilmstrip: Boolean,
    isZoomed: Boolean,
    onResetZoom: () -> Unit,
    onCycleOverlay: () -> Unit,
    onToggleFilmstrip: () -> Unit,
    onToggleFullscreen: () -> Unit,
    onOpenOverview: () -> Unit,
    onOpen3D: (() -> Unit)? = null,
    canManageZones: Boolean = false,
    isEditingFreeZones: Boolean = false,
    onToggleManageZones: () -> Unit = {},
    onEdit: (() -> Unit)?,
    onClose: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = Color(0xCC131A23),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
        contentColor = Color.White,
        modifier = Modifier.fillMaxWidth(),
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val showInlineTitle = !isCompact && maxWidth >= 560.dp
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = if (showInlineTitle) 10.dp else 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                if (showInlineTitle) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = project.title,
                            style = MaterialTheme.typography.titleSmall,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (project.targetAppName.isNotBlank()) {
                            Text(
                                text = project.targetAppName,
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.68f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(0.dp),
                    modifier = if (showInlineTitle) Modifier else Modifier.weight(1f),
                ) {
                    // Tappable SLIDE X / Y badge opens the full Overview Grid
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.24f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = onOpenOverview)
                            .testTag("slideshow_counter_text"),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.GridView,
                                contentDescription = stringResource(R.string.slideshow_grid_cd),
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = "SLIDE ${currentIndex + 1} / $totalSlides",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                            )
                        }
                    }

                    if (onOpen3D != null) {
                        IconButton(
                            onClick = onOpen3D,
                            modifier = Modifier.testTag("slideshow_open_3d_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.ViewInAr,
                                contentDescription = stringResource(R.string.slide_3d_open_cd),
                                tint = MaterialTheme.colorScheme.tertiary,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                    }

                    if (isZoomed) {
                        IconButton(
                            onClick = onResetZoom,
                            modifier = Modifier.testTag("slideshow_reset_zoom_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.ZoomOutMap,
                                contentDescription = stringResource(R.string.slideshow_reset_zoom),
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }

                    if (hasFreeZonesOnCurrent || hasSpotlightOnCurrent) {
                        IconButton(
                            onClick = onCycleOverlay,
                            modifier = Modifier.testTag("slideshow_spotlight_toggle_button"),
                        ) {
                            val icon = when (overlayMode) {
                                SlideshowOverlayMode.FREE_ZONES -> Icons.Filled.CropFree
                                SlideshowOverlayMode.SPOTLIGHT -> Icons.Filled.Visibility
                                SlideshowOverlayMode.NONE -> Icons.Filled.VisibilityOff
                            }
                            val tint = when (overlayMode) {
                                SlideshowOverlayMode.FREE_ZONES -> MaterialTheme.colorScheme.secondary
                                SlideshowOverlayMode.SPOTLIGHT -> MaterialTheme.colorScheme.primary
                                SlideshowOverlayMode.NONE -> Color.White.copy(alpha = 0.6f)
                            }
                            Icon(
                                imageVector = icon,
                                contentDescription = stringResource(R.string.slideshow_overlay_toggle_cd),
                                tint = tint,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }

                    if (canManageZones) {
                        IconButton(
                            onClick = onToggleManageZones,
                            modifier = Modifier.testTag("slideshow_manage_zones_button"),
                        ) {
                            Icon(
                                imageVector = if (isEditingFreeZones) Icons.Filled.Check else Icons.Filled.Edit,
                                contentDescription = stringResource(
                                    if (isEditingFreeZones) {
                                        R.string.slideshow_manage_zones_done_cd
                                    } else {
                                        R.string.slideshow_manage_zones_cd
                                    },
                                ),
                                tint = if (isEditingFreeZones) MaterialTheme.colorScheme.secondary else Color.White,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }

                    if (canToggleFilmstrip && !isCompact) {
                        IconButton(
                            onClick = onToggleFilmstrip,
                            modifier = Modifier.testTag("slideshow_filmstrip_toggle_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.ViewCarousel,
                                contentDescription = stringResource(R.string.slideshow_filmstrip_cd),
                                tint = if (showFilmstrip) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.7f),
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }

                    if (onEdit != null && !isCompact) {
                        IconButton(
                            onClick = onEdit,
                            modifier = Modifier.testTag("slideshow_edit_image_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.AutoFixHigh,
                                contentDescription = stringResource(R.string.slideshow_edit_cd),
                                tint = Color.White,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }

                    if (!showInlineTitle) {
                        Spacer(Modifier.weight(1f))
                    }

                    IconButton(
                        onClick = onToggleFullscreen,
                        modifier = Modifier.testTag("slideshow_fullscreen_toggle_button"),
                    ) {
                        Icon(
                            imageVector = if (isFullscreen) Icons.Filled.FullscreenExit else Icons.Filled.Fullscreen,
                            contentDescription = stringResource(
                                if (isFullscreen) {
                                    R.string.slideshow_exit_fullscreen_cd
                                } else {
                                    R.string.slideshow_enter_fullscreen_cd
                                },
                            ),
                            tint = if (isFullscreen) MaterialTheme.colorScheme.primary else Color.White,
                            modifier = Modifier.size(20.dp),
                        )
                    }

                    IconButton(
                        onClick = onClose,
                        modifier = Modifier.testTag("slideshow_close_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = stringResource(R.string.slideshow_exit_cd),
                            tint = Color.White,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }
    }
}
