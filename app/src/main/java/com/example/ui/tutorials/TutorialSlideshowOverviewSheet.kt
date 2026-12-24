package com.example.ui.tutorials

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CropFree
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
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
import com.example.capture.SlideLevel
import com.example.data.local.TutorialStepEntity
import java.io.File

enum class SlideshowOverviewFilter {
    ALL,
    FREE_ZONES,
    SPOTLIGHT,
    NOTES,
    OCR,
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
    var levelMin by remember { mutableIntStateOf(SlideLevel.MIN) }
    var levelMax by remember { mutableIntStateOf(SlideLevel.MAX) }
    var showLevelFilterPanel by remember { mutableStateOf(false) }
    val gridState = rememberLazyGridState()
    val isLevelFilterActive = SlideLevel.isRangeActive(levelMin, levelMax)

    val indexedSteps = remember(steps) { steps.mapIndexed { idx, step -> idx to step } }
    val filteredSteps = remember(indexedSteps, searchQuery, activeFilter, levelMin, levelMax) {
        val q = searchQuery.trim().lowercase()
        val numericQuery = q.removePrefix("#").toIntOrNull()
        indexedSteps.filter { (index, step) ->
            val matchesFilter = when (activeFilter) {
                SlideshowOverviewFilter.ALL -> true
                SlideshowOverviewFilter.FREE_ZONES -> NormalizedFocusRect.fromStepSafeZone(step) != null
                SlideshowOverviewFilter.SPOTLIGHT -> NormalizedFocusRect.fromStep(step) != null
                SlideshowOverviewFilter.NOTES -> step.actionInstruction.isNotBlank()
                SlideshowOverviewFilter.OCR -> step.ocrText.isNotBlank()
            }
            val matchesLevel = SlideLevel.matchesRange(step.level, levelMin, levelMax)
            val matchesQuery = if (q.isEmpty()) {
                true
            } else {
                (numericQuery != null && (index + 1) == numericQuery) ||
                    step.stepTitle.lowercase().contains(q) ||
                    step.actionInstruction.lowercase().contains(q) ||
                    step.ocrText.lowercase().contains(q)
            }
            matchesFilter && matchesLevel && matchesQuery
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
                    SlideshowOverviewFilter.FREE_ZONES to stringResource(R.string.slideshow_filter_free_zones),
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
                FilterChip(
                    selected = showLevelFilterPanel || isLevelFilterActive,
                    onClick = { showLevelFilterPanel = !showLevelFilterPanel },
                    label = {
                        Text(
                            if (isLevelFilterActive) {
                                SlideLevel.formatRangeLabel(levelMin, levelMax)
                            } else {
                                "Level"
                            },
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Filled.Tune,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f),
                        selectedLabelColor = MaterialTheme.colorScheme.primary,
                        labelColor = Color.White.copy(alpha = 0.85f),
                    ),
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = true,
                        selected = showLevelFilterPanel || isLevelFilterActive,
                        borderColor = Color.White.copy(alpha = 0.25f),
                        selectedBorderColor = MaterialTheme.colorScheme.primary,
                    ),
                    modifier = Modifier.testTag("slideshow_overview_filter_level"),
                )
            }

            AnimatedVisibility(visible = showLevelFilterPanel) {
                SlideLevelRangeFilterPanel(
                    minLevel = levelMin,
                    maxLevel = levelMax,
                    matchedCount = filteredSteps.size,
                    totalCount = steps.size,
                    onRangeChange = { lo, hi ->
                        levelMin = lo
                        levelMax = hi
                    },
                    darkSurface = true,
                    title = "Level Range",
                    tagPrefix = "slideshow_overview_level",
                )
            }

            if (filteredSteps.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.slideshow_no_matching_slides),
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.65f),
                        )
                        if (isLevelFilterActive || searchQuery.isNotBlank() || activeFilter != SlideshowOverviewFilter.ALL) {
                            TextButton(
                                onClick = {
                                    searchQuery = ""
                                    activeFilter = SlideshowOverviewFilter.ALL
                                    levelMin = SlideLevel.MIN
                                    levelMax = SlideLevel.MAX
                                },
                                modifier = Modifier.testTag("slideshow_overview_reset_filters_button"),
                            ) {
                                Text("Reset Filters", color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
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
                        val hasFreeZones = remember(step.id, step.safeZoneX, step.safeZoneY, step.safeZoneWidth, step.safeZoneHeight) {
                            NormalizedFocusRect.fromStepSafeZone(step) != null
                        }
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
                                    Row(
                                        modifier = Modifier
                                            .align(Alignment.TopStart)
                                            .padding(6.dp),
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = if (isCurrent) MaterialTheme.colorScheme.primary else Color.Black.copy(alpha = 0.78f),
                                        ) {
                                            Text(
                                                text = "#${index + 1}",
                                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                                color = if (isCurrent) MaterialTheme.colorScheme.onPrimary else Color.White,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                            )
                                        }
                                        SlideLevelBadge(
                                            level = step.level,
                                            darkBackdrop = true,
                                            modifier = Modifier.testTag("slideshow_overview_tile_level_$index"),
                                        )
                                    }
                                    Row(
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(6.dp),
                                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                                    ) {
                                        if (hasFreeZones) {
                                            MicroBadgeIcon(
                                                imageVector = Icons.Filled.CropFree,
                                                tint = MaterialTheme.colorScheme.secondary,
                                            )
                                        }
                                        if (hasSpotlight) {
                                            MicroBadgeIcon(
                                                imageVector = Icons.Filled.CenterFocusStrong,
                                                tint = MaterialTheme.colorScheme.primary,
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
    imageVector: ImageVector,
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
