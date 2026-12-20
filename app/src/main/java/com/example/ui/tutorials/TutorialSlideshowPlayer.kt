package com.example.ui.tutorials

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.WindowManager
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
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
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
    modifier: Modifier = Modifier,
) {
    val includedSteps = remember(steps) {
        steps.filter { it.isIncluded }.sortedBy { it.orderIndex }
    }

    if (includedSteps.isEmpty()) {
        BackHandler(onBack = onClose)
        Surface(
            modifier = modifier
                .fillMaxSize()
                .background(Color(0xFF0A0F16))
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .testTag("slideshow_player_root"),
            color = Color(0xFF0A0F16),
            contentColor = Color.White,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(stringResource(R.string.slideshow_no_active_slides), style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.slideshow_no_active_slides_desc),
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.72f),
                )
                Spacer(Modifier.height(16.dp))
                Button(
                    onClick = onClose,
                    modifier = Modifier.testTag("slideshow_close_button"),
                ) {
                    Text(stringResource(R.string.slideshow_close))
                }
            }
        }
        return
    }

    val safeInitialPage = initialPageIndex.coerceIn(0, includedSteps.lastIndex)
    val pagerState = rememberPagerState(initialPage = safeInitialPage) { includedSteps.size }
    val scope = rememberCoroutineScope()
    val focusRequester = remember { FocusRequester() }

    var overlayVisible by remember { mutableStateOf(true) }
    var overviewOpen by remember { mutableStateOf(false) }
    var showFilmstrip by rememberSaveable { mutableStateOf(includedSteps.size >= 3) }
    var showSpotlight by rememberSaveable { mutableStateOf(true) }
    var isAutoPlaying by remember { mutableStateOf(false) }
    var loopPlayback by rememberSaveable { mutableStateOf(false) }
    var speedIndex by rememberSaveable { mutableIntStateOf(1) } // 4s default
    var isZoomed by remember { mutableStateOf(false) }
    var resetZoomSignal by remember { mutableIntStateOf(0) }
    var isFullscreen by rememberSaveable { mutableStateOf(false) }

    val context = LocalContext.current
    val activity = remember(context) { context.findHostActivity() }

    // Keep display awake during fullscreen presentation or hands-free auto-play,
    // and hide system bars when in immersive fullscreen mode. Always restore on dispose.
    val keepAwake = isFullscreen || isAutoPlaying
    DisposableEffect(activity, isFullscreen, keepAwake) {
        val window = activity?.window
        if (window != null) {
            if (keepAwake) {
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
            val controller = WindowCompat.getInsetsController(window, window.decorView)
            if (isFullscreen) {
                controller.systemBarsBehavior =
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controller.hide(WindowInsetsCompat.Type.systemBars())
            } else {
                controller.show(WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose {
            val w = activity?.window ?: return@onDispose
            w.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            WindowCompat.getInsetsController(w, w.decorView)
                .show(WindowInsetsCompat.Type.systemBars())
        }
    }

    fun toggleFullscreen() {
        val entering = !isFullscreen
        isFullscreen = entering
        overlayVisible = !entering
    }

    val autoPlayProgress = remember { Animatable(0f) }
    val autoPlayIntervalMs = AUTO_PLAY_INTERVALS_MS[speedIndex.coerceIn(0, AUTO_PLAY_INTERVALS_MS.lastIndex)]

    BackHandler {
        when {
            overviewOpen -> overviewOpen = false
            isZoomed -> resetZoomSignal++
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
    LaunchedEffect(isAutoPlaying, pagerState.currentPage, autoPlayIntervalMs, overviewOpen, isZoomed, loopPlayback) {
        autoPlayProgress.snapTo(0f)
        if (!isAutoPlaying || overviewOpen || isZoomed || includedSteps.size <= 1) return@LaunchedEffect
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
                if (keyEvent.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (keyEvent.key) {
                    Key.Escape -> {
                        when {
                            overviewOpen -> overviewOpen = false
                            isZoomed -> resetZoomSignal++
                            isFullscreen -> {
                                isFullscreen = false
                                overlayVisible = true
                            }
                            else -> onClose()
                        }
                        true
                    }
                    Key.F -> {
                        toggleFullscreen()
                        true
                    }
                    Key.G, Key.O -> {
                        isAutoPlaying = false
                        overviewOpen = !overviewOpen
                        true
                    }
                    Key.DirectionRight, Key.Spacebar, Key.Enter, Key.PageDown -> {
                        if (!overviewOpen) {
                            goNext()
                            true
                        } else {
                            false
                        }
                    }
                    Key.DirectionLeft, Key.PageUp -> {
                        if (!overviewOpen) {
                            goPrev()
                            true
                        } else {
                            false
                        }
                    }
                    Key.MoveHome -> {
                        if (!overviewOpen) {
                            isAutoPlaying = false
                            jumpToPage(0)
                            true
                        } else {
                            false
                        }
                    }
                    Key.MoveEnd -> {
                        if (!overviewOpen) {
                            isAutoPlaying = false
                            jumpToPage(includedSteps.lastIndex)
                            true
                        } else {
                            false
                        }
                    }
                    Key.P -> {
                        if (!overviewOpen && includedSteps.size > 1) {
                            isAutoPlaying = !isAutoPlaying
                            true
                        } else {
                            false
                        }
                    }
                    Key.S -> {
                        showSpotlight = !showSpotlight
                        true
                    }
                    Key.R, Key.Z -> {
                        resetZoomSignal++
                        true
                    }
                    else -> false
                }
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
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .weight(0.62f)
                            .fillMaxHeight(),
                    ) {
                        SlideshowPagerStage(
                            includedSteps = includedSteps,
                            pagerState = pagerState,
                            resolveImageFile = resolveImageFile,
                            cacheBustToken = cacheBustToken,
                            showSpotlight = showSpotlight,
                            isZoomed = isZoomed,
                            resetZoomSignal = resetZoomSignal,
                            onZoomStateChanged = { zoomed ->
                                isZoomed = zoomed
                                if (zoomed) isAutoPlaying = false
                            },
                            onTapPrev = ::goPrev,
                            onTapNext = ::goNext,
                            onTapCenter = { overlayVisible = !overlayVisible },
                        )
                    }

                    Column(
                        modifier = Modifier
                            .weight(0.38f)
                            .fillMaxHeight(),
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        SlideshowTopHud(
                            project = project,
                            currentIndex = pagerState.currentPage,
                            totalSlides = includedSteps.size,
                            isCompact = false,
                            isFullscreen = isFullscreen,
                            hasSpotlightOnCurrent = currentHasSpotlight,
                            showSpotlight = showSpotlight,
                            showFilmstrip = showFilmstrip,
                            canToggleFilmstrip = includedSteps.size > 1,
                            isZoomed = isZoomed,
                            onResetZoom = { resetZoomSignal++ },
                            onToggleSpotlight = { showSpotlight = !showSpotlight },
                            onToggleFilmstrip = { showFilmstrip = !showFilmstrip },
                            onToggleFullscreen = ::toggleFullscreen,
                            onOpenOverview = {
                                isAutoPlaying = false
                                overviewOpen = true
                            },
                            onEdit = onEditStep?.let { callback -> { callback(currentStep) } },
                            onClose = onClose,
                        )

                        SlideshowBottomDock(
                            steps = includedSteps,
                            currentStep = currentStep,
                            currentIndex = pagerState.currentPage,
                            isCompact = false,
                            showFilmstrip = effectiveFilmstripVisible,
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
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            } else {
                val bottomReservedPadding = when {
                    !overlayVisible -> 16.dp
                    effectiveFilmstripVisible -> if (isCompact) 248.dp else 264.dp
                    else -> if (isCompact) 182.dp else 198.dp
                }

                SlideshowPagerStage(
                    includedSteps = includedSteps,
                    pagerState = pagerState,
                    resolveImageFile = resolveImageFile,
                    cacheBustToken = cacheBustToken,
                    showSpotlight = showSpotlight,
                    isZoomed = isZoomed,
                    resetZoomSignal = resetZoomSignal,
                    onZoomStateChanged = { zoomed ->
                        isZoomed = zoomed
                        if (zoomed) isAutoPlaying = false
                    },
                    onTapPrev = ::goPrev,
                    onTapNext = ::goNext,
                    onTapCenter = { overlayVisible = !overlayVisible },
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(
                            top = if (overlayVisible) 70.dp else 12.dp,
                            bottom = bottomReservedPadding,
                            start = if (isCompact) 6.dp else 16.dp,
                            end = if (isCompact) 6.dp else 16.dp,
                        ),
                )

                AnimatedVisibility(
                    visible = overlayVisible,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .padding(horizontal = if (isCompact) 8.dp else 16.dp, vertical = 8.dp),
                ) {
                    SlideshowTopHud(
                        project = project,
                        currentIndex = pagerState.currentPage,
                        totalSlides = includedSteps.size,
                        isCompact = isCompact,
                        isFullscreen = isFullscreen,
                        hasSpotlightOnCurrent = currentHasSpotlight,
                        showSpotlight = showSpotlight,
                        showFilmstrip = showFilmstrip,
                        canToggleFilmstrip = canToggleFilmstrip,
                        isZoomed = isZoomed,
                        onResetZoom = { resetZoomSignal++ },
                        onToggleSpotlight = { showSpotlight = !showSpotlight },
                        onToggleFilmstrip = { showFilmstrip = !showFilmstrip },
                        onToggleFullscreen = ::toggleFullscreen,
                        onOpenOverview = {
                            isAutoPlaying = false
                            overviewOpen = true
                        },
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
                        .widthIn(max = 820.dp)
                        .fillMaxWidth()
                        .padding(horizontal = if (isCompact) 8.dp else 16.dp, vertical = 10.dp),
                ) {
                    SlideshowBottomDock(
                        steps = includedSteps,
                        currentStep = currentStep,
                        currentIndex = pagerState.currentPage,
                        isCompact = isCompact,
                        showFilmstrip = effectiveFilmstripVisible,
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
                )
            }
        }
    }
}

@Composable
private fun SlideshowPagerStage(
    includedSteps: List<TutorialStepEntity>,
    pagerState: androidx.compose.foundation.pager.PagerState,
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
private fun SlideshowTopHud(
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
private fun SlideshowBottomDock(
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

private tailrec fun Context.findHostActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findHostActivity()
    else -> null
}
