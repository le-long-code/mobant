package com.example.ui.tutorials

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.WindowManager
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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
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

private tailrec fun Context.findHostActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findHostActivity()
    else -> null
}
