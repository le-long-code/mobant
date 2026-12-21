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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.ViewCarousel
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.ZoomOutMap
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.data.local.TutorialProjectEntity
import com.example.data.local.TutorialStepEntity
import java.io.File

@Composable
internal fun SlideshowPagerStage(
    includedSteps: List<TutorialStepEntity>,
    pagerState: PagerState,
    resolveImageFile: (String) -> File,
    cacheBustToken: Long,
    showSpotlight: Boolean,
    isZoomed: Boolean,
    resetZoomSignal: Int,
    onZoomStateChanged: (Boolean) -> Unit,
    onTapPrev: () -> Unit,
    onTapNext: () -> Unit,
    onTapCenter: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    HorizontalPager(
        state = pagerState,
        beyondViewportPageCount = 1,
        userScrollEnabled = !isZoomed,
        modifier = modifier
            .fillMaxSize()
            .testTag("slideshow_pager"),
    ) { page ->
        val step = includedSteps[page]
        val isCurrentPage = page == pagerState.currentPage
        var scale by remember(step.id) { mutableFloatStateOf(1f) }
        var offset by remember(step.id) { mutableStateOf(Offset.Zero) }

        LaunchedEffect(isCurrentPage, resetZoomSignal) {
            if (!isCurrentPage || resetZoomSignal > 0) {
                scale = 1f
                offset = Offset.Zero
                if (isCurrentPage) onZoomStateChanged(false)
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

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(page, includedSteps.size) {
                    detectTapGestures(
                        onDoubleTap = {
                            if (scale > 1.05f) {
                                scale = 1f
                                offset = Offset.Zero
                                onZoomStateChanged(false)
                            } else {
                                scale = 2.2f
                                onZoomStateChanged(true)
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
                .pointerInput(page) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        do {
                            val event = awaitPointerEvent()
                            val pointerCount = event.changes.size
                            val zoomChange = event.calculateZoom()
                            val panChange = event.calculatePan()

                            if (pointerCount >= 2 || scale > 1.01f) {
                                val newScale = (scale * zoomChange).coerceIn(1f, 4f)
                                val maxPanX = (size.width * (newScale - 1f)) / 2f
                                val maxPanY = (size.height * (newScale - 1f)) / 2f
                                val newOffset = if (newScale <= 1.01f) {
                                    Offset.Zero
                                } else {
                                    Offset(
                                        x = (offset.x + panChange.x).coerceIn(-maxPanX, maxPanX),
                                        y = (offset.y + panChange.y).coerceIn(-maxPanY, maxPanY),
                                    )
                                }
                                scale = newScale
                                offset = newOffset
                                onZoomStateChanged(newScale > 1.05f)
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
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFF131A23)),
            ) {
                AsyncImage(
                    model = imageRequest,
                    contentDescription = "Slide ${page + 1}: ${step.stepTitle}",
                    contentScale = ContentScale.FillBounds,
                    modifier = Modifier.fillMaxSize(),
                )
                if (focusRect != null && showSpotlight) {
                    SpotlightCalloutOverlay(
                        focusRect = focusRect,
                        dimmedBackdrop = true,
                        interactive = false,
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("slideshow_spotlight_overlay_${step.id}"),
                    )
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
    hasSpotlightOnCurrent: Boolean,
    showSpotlight: Boolean,
    showFilmstrip: Boolean,
    canToggleFilmstrip: Boolean,
    isZoomed: Boolean,
    onResetZoom: () -> Unit,
    onToggleSpotlight: () -> Unit,
    onToggleFilmstrip: () -> Unit,
    onToggleFullscreen: () -> Unit,
    onOpenOverview: () -> Unit,
    onEdit: (() -> Unit)?,
    onClose: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = Color(0xCC131A23),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
        contentColor = Color.White,
        modifier = Modifier.fillMaxWidth(),
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val showInlineTitle = !isCompact && maxWidth >= 520.dp
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = if (showInlineTitle) 14.dp else 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                if (showInlineTitle) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = project.title,
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (project.targetAppName.isNotBlank()) {
                            Text(
                                text = project.targetAppName,
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.72f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(if (showInlineTitle) 4.dp else 0.dp),
                    modifier = if (showInlineTitle) Modifier else Modifier.weight(1f),
                ) {
                    // Tappable SLIDE X / Y badge opens the full Overview Grid
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.24f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(onClick = onOpenOverview)
                            .testTag("slideshow_counter_text"),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = if (showInlineTitle) 10.dp else 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.GridView,
                                contentDescription = stringResource(R.string.slideshow_grid_cd),
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = "SLIDE ${currentIndex + 1} / $totalSlides",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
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
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }

                    if (hasSpotlightOnCurrent) {
                        IconButton(
                            onClick = onToggleSpotlight,
                            modifier = Modifier.testTag("slideshow_spotlight_toggle_button"),
                        ) {
                            Icon(
                                imageVector = if (showSpotlight) Icons.Filled.Visibility else Icons.Filled.VisibilityOff,
                                contentDescription = stringResource(R.string.slideshow_spotlight_toggle_cd),
                                tint = if (showSpotlight) MaterialTheme.colorScheme.secondary else Color.White.copy(alpha = 0.6f),
                                modifier = Modifier.size(20.dp),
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
                                modifier = Modifier.size(20.dp),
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
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }

                    if (isCompact) {
                        Spacer(Modifier.weight(1f))
                    }

                    if (!showInlineTitle && !isCompact) {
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
                            modifier = Modifier.size(22.dp),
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
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun SlideshowBottomDock(
    steps: List<TutorialStepEntity>,
    currentStep: TutorialStepEntity,
    currentIndex: Int,
    isCompact: Boolean,
    showFilmstrip: Boolean,
    isAutoPlaying: Boolean,
    autoPlayIntervalMs: Long,
    autoPlayProgress: Float,
    loopPlayback: Boolean,
    cacheBustToken: Long,
    resolveImageFile: (String) -> File,
    onScrubStart: () -> Unit,
    onJumpToPage: (Int) -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onToggleAutoPlay: () -> Unit,
    onCycleSpeed: () -> Unit,
    onToggleLoop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val totalSlides = steps.size
    val hasSpotlight = remember(currentStep.id, currentStep.focusX, currentStep.focusY, currentStep.focusWidth, currentStep.focusHeight) {
        NormalizedFocusRect.fromStep(currentStep) != null
    }
    val atLastSlide = currentIndex >= totalSlides - 1

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        color = Color(0xEB131A23),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
        contentColor = Color.White,
    ) {
        Column(
            modifier = Modifier.padding(
                horizontal = if (isCompact) 10.dp else 14.dp,
                vertical = if (isCompact) 10.dp else 12.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(if (isCompact) 6.dp else 8.dp),
        ) {
            if (isAutoPlaying) {
                LinearProgressIndicator(
                    progress = { autoPlayProgress.coerceIn(0f, 1f) },
                    color = MaterialTheme.colorScheme.secondary,
                    trackColor = Color.White.copy(alpha = 0.14f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(CircleShape)
                        .testTag("slideshow_autoplay_progress"),
                )
            }

            SlideshowScrubberBar(
                steps = steps,
                currentIndex = currentIndex,
                showEndButtons = !isCompact,
                onScrubStart = onScrubStart,
                onScrubJump = onJumpToPage,
                onJumpFirst = { onJumpToPage(0) },
                onJumpLast = { onJumpToPage(totalSlides - 1) },
            )

            if (showFilmstrip) {
                SlideshowFilmstripRibbon(
                    steps = steps,
                    currentIndex = currentIndex,
                    cacheBustToken = cacheBustToken,
                    resolveImageFile = resolveImageFile,
                    onSelectSlide = onJumpToPage,
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = currentStep.stepTitle,
                    style = if (isCompact) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium,
                    color = Color.White,
                    maxLines = if (isCompact) 1 else 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("slideshow_step_title"),
                )
                if (hasSpotlight && !isCompact) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.22f),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.CenterFocusStrong,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = stringResource(R.string.slideshow_filter_spotlight),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary,
                            )
                        }
                    }
                }
            }

            if (!isCompact || currentStep.actionInstruction.isNotBlank()) {
                Text(
                    text = currentStep.actionInstruction.ifBlank { "Swipe or tap Next to continue." },
                    style = if (isCompact) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.84f),
                    maxLines = if (isCompact) 1 else 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("slideshow_step_instruction"),
                )
            }

            // Transport bar: Prev | Auto-Play + Speed + Loop | Next/Replay
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val compactTransport = isCompact || maxWidth < 420.dp
                val showKeyboardHint = !compactTransport && maxWidth >= 640.dp && totalSlides > 1
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (compactTransport) {
                        IconButton(
                            onClick = onPrev,
                            enabled = currentIndex > 0,
                            modifier = Modifier.testTag("slideshow_prev_button"),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(R.string.slideshow_previous),
                                tint = if (currentIndex > 0) Color.White else Color.White.copy(alpha = 0.35f),
                            )
                        }
                    } else {
                        OutlinedButton(
                            onClick = onPrev,
                            enabled = currentIndex > 0,
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = Color.White,
                                disabledContentColor = Color.White.copy(alpha = 0.35f),
                            ),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.28f)),
                            modifier = Modifier.testTag("slideshow_prev_button"),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.slideshow_previous))
                        }
                    }

                    // Auto-play controls
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(if (compactTransport) 2.dp else 4.dp),
                    ) {
                        if (totalSlides > 1) {
                            FilledTonalIconButton(
                                onClick = onToggleAutoPlay,
                                modifier = Modifier.testTag("slideshow_autoplay_toggle_button"),
                            ) {
                                Icon(
                                    imageVector = if (isAutoPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                    contentDescription = stringResource(R.string.slideshow_auto_play_cd),
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = Color.White.copy(alpha = 0.12f),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable(onClick = onCycleSpeed)
                                    .testTag("slideshow_autoplay_speed_button"),
                            ) {
                                Text(
                                    text = "${autoPlayIntervalMs / 1000L}s",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                )
                            }
                            if (!compactTransport) {
                                IconButton(
                                    onClick = onToggleLoop,
                                    modifier = Modifier.testTag("slideshow_loop_toggle_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Repeat,
                                        contentDescription = stringResource(R.string.slideshow_loop_cd),
                                        tint = if (loopPlayback) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.45f),
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                        if (showKeyboardHint) {
                            Text(
                                text = stringResource(R.string.slideshow_swipe_hint),
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.5f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 6.dp),
                            )
                        }
                    }

                    if (compactTransport) {
                        IconButton(
                            onClick = { if (atLastSlide && loopPlayback) onJumpToPage(0) else onNext() },
                            enabled = !atLastSlide || loopPlayback,
                            modifier = Modifier.testTag("slideshow_next_button"),
                        ) {
                            Icon(
                                imageVector = if (atLastSlide && loopPlayback) {
                                    Icons.Filled.Replay
                                } else {
                                    Icons.AutoMirrored.Filled.ArrowForward
                                },
                                contentDescription = stringResource(
                                    if (atLastSlide && loopPlayback) R.string.slideshow_replay else R.string.slideshow_next,
                                ),
                                tint = if (!atLastSlide || loopPlayback) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.35f),
                            )
                        }
                    } else {
                        Button(
                            onClick = { if (atLastSlide && loopPlayback) onJumpToPage(0) else onNext() },
                            enabled = !atLastSlide || loopPlayback,
                            modifier = Modifier.testTag("slideshow_next_button"),
                        ) {
                            Text(
                                stringResource(
                                    if (atLastSlide && loopPlayback) R.string.slideshow_replay else R.string.slideshow_next,
                                ),
                            )
                            Spacer(Modifier.width(6.dp))
                            Icon(
                                imageVector = if (atLastSlide && loopPlayback) {
                                    Icons.Filled.Replay
                                } else {
                                    Icons.AutoMirrored.Filled.ArrowForward
                                },
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}
