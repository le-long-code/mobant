package com.example.ui.tutorials

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FirstPage
import androidx.compose.material.icons.filled.LastPage
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.data.local.TutorialStepEntity
import java.io.File
import kotlin.math.roundToInt

@Composable
fun SlideshowScrubberBar(
    steps: List<TutorialStepEntity>,
    currentIndex: Int,
    showEndButtons: Boolean,
    onScrubStart: () -> Unit,
    onScrubJump: (Int) -> Unit,
    onJumpFirst: () -> Unit,
    onJumpLast: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val total = steps.size
    if (total <= 1) return

    var isScrubbing by remember { mutableStateOf(false) }
    var scrubValue by remember(currentIndex) { mutableFloatStateOf(currentIndex.toFloat()) }
    val previewIndex = if (isScrubbing) {
        scrubValue.roundToInt().coerceIn(0, total - 1)
    } else {
        currentIndex.coerceIn(0, total - 1)
    }
    val previewStep = steps[previewIndex]

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        AnimatedVisibility(
            visible = isScrubbing,
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("slideshow_scrub_preview_pill"),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.primary,
                    ) {
                        Text(
                            text = "#${previewIndex + 1}",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                    Text(
                        text = previewStep.stepTitle,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            if (showEndButtons) {
                IconButton(
                    onClick = onJumpFirst,
                    enabled = currentIndex > 0,
                    modifier = Modifier.testTag("slideshow_first_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.FirstPage,
                        contentDescription = stringResource(R.string.slideshow_first_slide),
                        tint = if (currentIndex > 0) Color.White else Color.White.copy(alpha = 0.3f),
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            Slider(
                value = if (isScrubbing) scrubValue else currentIndex.toFloat(),
                onValueChange = { raw ->
                    if (!isScrubbing) {
                        isScrubbing = true
                        onScrubStart()
                    }
                    scrubValue = raw
                    val target = raw.roundToInt().coerceIn(0, total - 1)
                    if (target != currentIndex) {
                        onScrubJump(target)
                    }
                },
                onValueChangeFinished = {
                    val target = scrubValue.roundToInt().coerceIn(0, total - 1)
                    isScrubbing = false
                    onScrubJump(target)
                },
                valueRange = 0f..(total - 1).toFloat(),
                colors = SliderDefaults.colors(
                    thumbColor = MaterialTheme.colorScheme.primary,
                    activeTrackColor = MaterialTheme.colorScheme.primary,
                    inactiveTrackColor = Color.White.copy(alpha = 0.24f),
                ),
                modifier = Modifier
                    .weight(1f)
                    .height(32.dp)
                    .testTag("slideshow_scrubber_slider"),
            )

            if (showEndButtons) {
                IconButton(
                    onClick = onJumpLast,
                    enabled = currentIndex < total - 1,
                    modifier = Modifier.testTag("slideshow_last_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.LastPage,
                        contentDescription = stringResource(R.string.slideshow_last_slide),
                        tint = if (currentIndex < total - 1) Color.White else Color.White.copy(alpha = 0.3f),
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}

@Composable
fun SlideshowFilmstripRibbon(
    steps: List<TutorialStepEntity>,
    currentIndex: Int,
    cacheBustToken: Long,
    resolveImageFile: (String) -> File,
    onSelectSlide: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val listState = rememberLazyListState()

    LaunchedEffect(currentIndex, steps.size) {
        if (steps.isNotEmpty()) {
            val target = currentIndex.coerceIn(0, steps.lastIndex)
            val info = listState.layoutInfo
            val isVisible = info.visibleItemsInfo.any { it.index == target }
            if (!isVisible) {
                listState.animateScrollToItem((target - 1).coerceAtLeast(0))
            }
        }
    }

    LazyRow(
        state = listState,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        contentPadding = PaddingValues(horizontal = 2.dp),
        modifier = modifier
            .fillMaxWidth()
            .height(60.dp)
            .testTag("slideshow_filmstrip_ribbon"),
    ) {
        itemsIndexed(steps, key = { _, step -> step.id }) { index, step ->
            val selected = index == currentIndex
            val hasSpotlight = remember(step.id, step.focusX, step.focusY, step.focusWidth, step.focusHeight) {
                NormalizedFocusRect.fromStep(step) != null
            }
            val imageFile = remember(step.imageRelativePath) { resolveImageFile(step.imageRelativePath) }
            val req = remember(imageFile, step.id, cacheBustToken) {
                ImageRequest.Builder(context)
                    .data(imageFile)
                    .memoryCacheKey("${imageFile.absolutePath}_${step.id}_$cacheBustToken")
                    .diskCacheKey("${imageFile.absolutePath}_${step.id}_$cacheBustToken")
                    .build()
            }

            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(
                    width = if (selected) 2.dp else 1.dp,
                    color = if (selected) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.22f),
                ),
                modifier = Modifier
                    .fillMaxHeight()
                    .aspectRatio(4f / 3f)
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { onSelectSlide(index) }
                    .testTag("slideshow_filmstrip_item_$index"),
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    AsyncImage(
                        model = req,
                        contentDescription = "#${index + 1}",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                    Surface(
                        shape = RoundedCornerShape(5.dp),
                        color = if (selected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            Color.Black.copy(alpha = 0.72f)
                        },
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(3.dp),
                    ) {
                        Text(
                            text = "${index + 1}",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = if (selected) MaterialTheme.colorScheme.onPrimary else Color.White,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                        )
                    }
                    if (hasSpotlight) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(4.dp)
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.secondary),
                        )
                    }
                }
            }
        }
    }
}
