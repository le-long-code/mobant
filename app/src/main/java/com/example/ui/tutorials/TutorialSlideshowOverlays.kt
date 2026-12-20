package com.example.ui.tutorials

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.FirstPage
import androidx.compose.material.icons.filled.LastPage
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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

enum class SlideshowOverviewFilter {
    ALL,
    SPOTLIGHT,
    NOTES,
    OCR,
}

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

@Composable
fun SlideshowOverviewGridSheet(
    steps: List<TutorialStepEntity>,
    currentIndex: Int,
    cacheBustToken: Long,
    resolveImageFile: (String) -> File,
    onSelectSlide: (Int) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var searchQuery by remember { mutableStateOf("") }
    var activeFilter by remember { mutableStateOf(SlideshowOverviewFilter.ALL) }
    val gridState = rememberLazyGridState()

    val indexedSteps = remember(steps) { steps.mapIndexed { idx, step -> idx to step } }
    val filteredSteps = remember(indexedSteps, searchQuery, activeFilter) {
        val q = searchQuery.trim().lowercase()
        val numericQuery = q.removePrefix("#").toIntOrNull()
        indexedSteps.filter { (index, step) ->
            val matchesFilter = when (activeFilter) {
                SlideshowOverviewFilter.ALL -> true
                SlideshowOverviewFilter.SPOTLIGHT -> NormalizedFocusRect.fromStep(step) != null
                SlideshowOverviewFilter.NOTES -> step.actionInstruction.isNotBlank()
                SlideshowOverviewFilter.OCR -> step.ocrText.isNotBlank()
            }
            val matchesQuery = if (q.isEmpty()) {
                true
            } else {
                (numericQuery != null && (index + 1) == numericQuery) ||
                    step.stepTitle.lowercase().contains(q) ||
                    step.actionInstruction.lowercase().contains(q) ||
                    step.ocrText.lowercase().contains(q)
            }
            matchesFilter && matchesQuery
        }
    }

    LaunchedEffect(Unit) {
        val currentPos = filteredSteps.indexOfFirst { it.first == currentIndex }
        if (currentPos >= 0) {
            gridState.scrollToItem(currentPos)
        }
    }

    Surface(
        color = Color(0xF50B1118),
        contentColor = Color.White,
        modifier = modifier
            .fillMaxSize()
            .testTag("slideshow_overview_sheet"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.slideshow_overview_title, steps.size),
                    style = MaterialTheme.typography.titleLarge,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(
                        onClick = {
                            onSelectSlide(0)
                            onDismiss()
                        },
                        modifier = Modifier.testTag("slideshow_overview_jump_first"),
                    ) {
                        Text(stringResource(R.string.slideshow_first_slide), color = MaterialTheme.colorScheme.primary)
                    }
                    TextButton(
                        onClick = {
                            onSelectSlide(steps.lastIndex)
                            onDismiss()
                        },
                        modifier = Modifier.testTag("slideshow_overview_jump_last"),
                    ) {
                        Text(stringResource(R.string.slideshow_last_slide), color = MaterialTheme.colorScheme.primary)
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("slideshow_overview_close_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = stringResource(R.string.slideshow_close),
                            tint = Color.White,
                        )
                    }
                }
            }

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = {
                    Text(
                        stringResource(R.string.slideshow_search_placeholder),
                        color = Color.White.copy(alpha = 0.55f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                singleLine = true,
                leadingIcon = {
                    Icon(Icons.Filled.Search, contentDescription = null, tint = Color.White.copy(alpha = 0.7f))
                },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(
                            onClick = { searchQuery = "" },
                            modifier = Modifier.testTag("slideshow_overview_clear_search"),
                        ) {
                            Icon(Icons.Filled.Close, contentDescription = null, tint = Color.White.copy(alpha = 0.7f))
                        }
                    }
                },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = Color.White.copy(alpha = 0.28f),
                    cursorColor = MaterialTheme.colorScheme.primary,
                ),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("slideshow_overview_search_input"),
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val filterItems = listOf(
                    SlideshowOverviewFilter.ALL to stringResource(R.string.slideshow_filter_all),
                    SlideshowOverviewFilter.SPOTLIGHT to stringResource(R.string.slideshow_filter_spotlight),
                    SlideshowOverviewFilter.NOTES to stringResource(R.string.slideshow_filter_notes),
                    SlideshowOverviewFilter.OCR to stringResource(R.string.slideshow_filter_ocr),
                )
                filterItems.forEach { (filter, label) ->
                    FilterChip(
                        selected = activeFilter == filter,
                        onClick = { activeFilter = filter },
                        label = { Text(label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f),
                            selectedLabelColor = MaterialTheme.colorScheme.primary,
                            labelColor = Color.White.copy(alpha = 0.85f),
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = activeFilter == filter,
                            borderColor = Color.White.copy(alpha = 0.25f),
                            selectedBorderColor = MaterialTheme.colorScheme.primary,
                        ),
                        modifier = Modifier.testTag("slideshow_overview_filter_${filter.name.lowercase()}"),
                    )
                }
            }

            if (filteredSteps.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(R.string.slideshow_no_matching_slides),
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.65f),
                    )
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 136.dp),
                    state = gridState,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .testTag("slideshow_overview_grid"),
                ) {
                    items(filteredSteps, key = { (_, step) -> step.id }) { (index, step) ->
                        val isCurrent = index == currentIndex
                        val hasSpotlight = remember(step.id, step.focusX, step.focusY, step.focusWidth, step.focusHeight) {
                            NormalizedFocusRect.fromStep(step) != null
                        }
                        val hasNotes = step.actionInstruction.isNotBlank()
                        val hasOcr = step.ocrText.isNotBlank()
                        val imageFile = remember(step.imageRelativePath) { resolveImageFile(step.imageRelativePath) }
                        val req = remember(imageFile, step.id, cacheBustToken) {
                            ImageRequest.Builder(context)
                                .data(imageFile)
                                .memoryCacheKey("${imageFile.absolutePath}_${step.id}_$cacheBustToken")
                                .diskCacheKey("${imageFile.absolutePath}_${step.id}_$cacheBustToken")
                                .build()
                        }

                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = Color(0xFF151E28),
                            border = BorderStroke(
                                width = if (isCurrent) 2.dp else 1.dp,
                                color = if (isCurrent) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.14f),
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    onSelectSlide(index)
                                    onDismiss()
                                }
                                .testTag("slideshow_overview_tile_$index"),
                        ) {
                            Column {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .aspectRatio(4f / 3f),
                                ) {
                                    AsyncImage(
                                        model = req,
                                        contentDescription = "Slide ${index + 1}",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = if (isCurrent) MaterialTheme.colorScheme.primary else Color.Black.copy(alpha = 0.78f),
                                        modifier = Modifier
                                            .align(Alignment.TopStart)
                                            .padding(6.dp),
                                    ) {
                                        Text(
                                            text = "#${index + 1}",
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                            color = if (isCurrent) MaterialTheme.colorScheme.onPrimary else Color.White,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                        )
                                    }
                                    Row(
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(6.dp),
                                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                                    ) {
                                        if (hasSpotlight) {
                                            MicroBadgeIcon(
                                                imageVector = Icons.Filled.CenterFocusStrong,
                                                tint = MaterialTheme.colorScheme.secondary,
                                            )
                                        }
                                        if (hasNotes) {
                                            MicroBadgeIcon(
                                                imageVector = Icons.Filled.Description,
                                                tint = Color.White,
                                            )
                                        }
                                        if (hasOcr) {
                                            MicroBadgeIcon(
                                                imageVector = Icons.Filled.DocumentScanner,
                                                tint = MaterialTheme.colorScheme.primary,
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = step.stepTitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (isCurrent) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.9f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MicroBadgeIcon(
    imageVector: androidx.compose.ui.graphics.vector.ImageVector,
    tint: Color,
) {
    Surface(
        shape = CircleShape,
        color = Color.Black.copy(alpha = 0.72f),
    ) {
        Icon(
            imageVector = imageVector,
            contentDescription = null,
            tint = tint,
            modifier = Modifier
                .padding(3.dp)
                .size(11.dp),
        )
    }
}
