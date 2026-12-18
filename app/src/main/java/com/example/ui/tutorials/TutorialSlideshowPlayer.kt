package com.example.ui.tutorials

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.data.local.TutorialProjectEntity
import com.example.data.local.TutorialStepEntity
import java.io.File
import kotlinx.coroutines.launch

@Composable
fun TutorialSlideshowPlayer(
    project: TutorialProjectEntity,
    steps: List<TutorialStepEntity>,
    resolveImageFile: (String) -> File,
    onClose: () -> Unit,
    cacheBustToken: Long = 0L,
    onEditStep: ((TutorialStepEntity) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val includedSteps = remember(steps) {
        steps.filter { it.isIncluded }.sortedBy { it.orderIndex }
    }

    BackHandler(onBack = onClose)

    if (includedSteps.isEmpty()) {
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
                Text("No active slides", style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(8.dp))
                Text(
                    "Enable 'Include in Slideshow' on at least one step to play.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.72f),
                )
                Spacer(Modifier.height(16.dp))
                Button(
                    onClick = onClose,
                    modifier = Modifier.testTag("slideshow_close_button"),
                ) {
                    Text("Close")
                }
            }
        }
        return
    }

    val pagerState = rememberPagerState(initialPage = 0) { includedSteps.size }
    val scope = rememberCoroutineScope()
    val focusRequester = remember { FocusRequester() }
    var overlayVisible by remember { mutableStateOf(true) }

    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }

    fun goNext() {
        val next = pagerState.currentPage + 1
        if (next < includedSteps.size) {
            scope.launch { pagerState.animateScrollToPage(next) }
        }
    }

    fun goPrev() {
        val prev = pagerState.currentPage - 1
        if (prev >= 0) {
            scope.launch { pagerState.animateScrollToPage(prev) }
        }
    }

    val currentStep = includedSteps[pagerState.currentPage.coerceIn(0, includedSteps.lastIndex)]

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF0A0F16))
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .focusRequester(focusRequester)
            .focusable()
            .onPreviewKeyEvent { keyEvent ->
                if (keyEvent.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (keyEvent.key) {
                    Key.DirectionRight, Key.Spacebar, Key.Enter, Key.PageDown -> {
                        goNext()
                        true
                    }
                    Key.DirectionLeft, Key.PageUp -> {
                        goPrev()
                        true
                    }
                    Key.Escape -> {
                        onClose()
                        true
                    }
                    else -> false
                }
            }
            .testTag("slideshow_player_root"),
    ) {
        val isWideLandscape = maxWidth >= 840.dp && maxHeight < 700.dp

        if (isWideLandscape) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Box(
                    modifier = Modifier
                        .weight(0.65f)
                        .fillMaxHeight(),
                ) {
                    SlideshowPagerStage(
                        includedSteps = includedSteps,
                        pagerState = pagerState,
                        resolveImageFile = resolveImageFile,
                        cacheBustToken = cacheBustToken,
                        onTapPrev = ::goPrev,
                        onTapNext = ::goNext,
                        onTapCenter = { overlayVisible = !overlayVisible },
                    )
                }

                Column(
                    modifier = Modifier
                        .weight(0.35f)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    SlideshowTopHud(
                        project = project,
                        currentIndex = pagerState.currentPage,
                        totalSlides = includedSteps.size,
                        onEdit = onEditStep?.let { callback -> { callback(currentStep) } },
                        onClose = onClose,
                    )
                    SlideshowInstructionCard(
                        step = currentStep,
                        currentIndex = pagerState.currentPage,
                        totalSlides = includedSteps.size,
                        onPrev = ::goPrev,
                        onNext = ::goNext,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        } else {
            Box(modifier = Modifier.fillMaxSize()) {
                SlideshowPagerStage(
                    includedSteps = includedSteps,
                    pagerState = pagerState,
                    resolveImageFile = resolveImageFile,
                    cacheBustToken = cacheBustToken,
                    onTapPrev = ::goPrev,
                    onTapNext = ::goNext,
                    onTapCenter = { overlayVisible = !overlayVisible },
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(
                            top = 72.dp,
                            bottom = if (overlayVisible) 184.dp else 20.dp,
                            start = 16.dp,
                            end = 16.dp,
                        ),
                )

                AnimatedVisibility(
                    visible = overlayVisible,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                ) {
                    SlideshowTopHud(
                        project = project,
                        currentIndex = pagerState.currentPage,
                        totalSlides = includedSteps.size,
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
                        .widthIn(max = 760.dp)
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    SlideshowInstructionCard(
                        step = currentStep,
                        currentIndex = pagerState.currentPage,
                        totalSlides = includedSteps.size,
                        onPrev = ::goPrev,
                        onNext = ::goNext,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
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
    onTapPrev: () -> Unit,
    onTapNext: () -> Unit,
    onTapCenter: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    HorizontalPager(
        state = pagerState,
        modifier = modifier
            .fillMaxSize()
            .testTag("slideshow_pager"),
    ) { page ->
        val step = includedSteps[page]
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
                    detectTapGestures { offset ->
                        val width = size.width.toFloat().coerceAtLeast(1f)
                        val fractionX = offset.x / width
                        when {
                            fractionX < 0.25f -> onTapPrev()
                            fractionX > 0.75f -> onTapNext()
                            else -> onTapCenter()
                        }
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
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFF131A23)),
            ) {
                AsyncImage(
                    model = imageRequest,
                    contentDescription = "Slide ${page + 1}: ${step.stepTitle}",
                    contentScale = ContentScale.FillBounds,
                    modifier = Modifier.fillMaxSize(),
                )
                if (focusRect != null) {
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
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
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

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.24f),
                ) {
                    Text(
                        text = "SLIDE ${currentIndex + 1} / $totalSlides",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                            .testTag("slideshow_counter_text"),
                    )
                }

                if (onEdit != null) {
                    IconButton(
                        onClick = onEdit,
                        modifier = Modifier.testTag("slideshow_edit_image_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.AutoFixHigh,
                            contentDescription = "Edit slide image in Image Editor",
                            tint = Color.White,
                        )
                    }
                }

                IconButton(
                    onClick = onClose,
                    modifier = Modifier.testTag("slideshow_close_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "Exit slideshow",
                        tint = Color.White,
                    )
                }
            }
        }
    }
}

@Composable
private fun SlideshowInstructionCard(
    step: TutorialStepEntity,
    currentIndex: Int,
    totalSlides: Int,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val hasSpotlight = NormalizedFocusRect.fromStep(step) != null
    val progress = ((currentIndex + 1).toFloat() / totalSlides.coerceAtLeast(1)).coerceIn(0f, 1f)

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        color = Color(0xEB131A23),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
        contentColor = Color.White,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(CircleShape),
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = step.stepTitle,
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("slideshow_step_title"),
                )
                if (hasSpotlight) {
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
                                contentDescription = "Spotlight active",
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = "Spotlight",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary,
                            )
                        }
                    }
                }
            }

            Text(
                text = step.actionInstruction.ifBlank { "Swipe or tap Next to continue." },
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White.copy(alpha = 0.86f),
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("slideshow_step_instruction"),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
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
                    Text("Previous")
                }

                Text(
                    text = "Swipe • Tap edges • Arrow keys",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.56f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )

                Button(
                    onClick = onNext,
                    enabled = currentIndex < totalSlides - 1,
                    modifier = Modifier.testTag("slideshow_next_button"),
                ) {
                    Text("Next")
                    Spacer(Modifier.width(6.dp))
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}
