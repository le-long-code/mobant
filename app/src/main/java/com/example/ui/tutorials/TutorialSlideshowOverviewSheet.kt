package com.example.ui.tutorials

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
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
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CropFree
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.ViewInAr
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
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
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
import com.example.capture.SlideOutline
import com.example.capture.SlideOutlineItem
import com.example.capture.SlideOutlineTree
import com.example.capture.SlideOverviewViewMode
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
    initialViewMode: SlideOverviewViewMode = SlideOverviewViewMode.GRID,
    onUpdateStepSpatial: ((TutorialStepEntity, Int, Int, Int) -> Unit)? = null,
    onResetAllSpatialOffsets: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var viewMode by remember(initialViewMode) { mutableStateOf(initialViewMode) }
    var searchQuery by remember { mutableStateOf("") }
    var activeFilter by remember { mutableStateOf(SlideshowOverviewFilter.ALL) }
    var levelMin by remember { mutableIntStateOf(SlideLevel.MIN) }
    var levelMax by remember { mutableIntStateOf(SlideLevel.MAX) }
    var showLevelFilterPanel by remember { mutableStateOf(false) }
    var selectedScopeUid by remember { mutableStateOf<String?>(null) }
    var showFlatMatches by remember { mutableStateOf(false) }
    val gridState = rememberLazyGridState()
    val isLevelFilterActive = SlideLevel.isRangeActive(levelMin, levelMax)
    val isAnyFilterActive = searchQuery.isNotBlank() || activeFilter != SlideshowOverviewFilter.ALL || isLevelFilterActive

    val outlineItems = remember(steps) {
        steps.map { step ->
            SlideOutlineItem(
                id = step.id,
                uid = step.stepUid,
                title = step.stepTitle,
                outlineLevel = step.outlineLevel,
                isDivider = step.isDivider,
            )
        }
    }
    val outlineNodes = remember(outlineItems) { SlideOutlineTree.buildNodes(outlineItems) }
    val headingNodes = remember(outlineNodes) { SlideOutlineTree.headingNodes(outlineNodes) }
    val hasHeadings = headingNodes.isNotEmpty()
    val validScopeUid = selectedScopeUid?.takeIf { uid -> outlineNodes.any { it.item.uid == uid } }

    val visibleRows = remember(
        outlineNodes,
        steps,
        searchQuery,
        activeFilter,
        levelMin,
        levelMax,
        validScopeUid,
        isAnyFilterActive,
        showFlatMatches,
    ) {
        val q = searchQuery.trim().lowercase()
        val numericQuery = q.removePrefix("#").toIntOrNull()
        SlideOutlineTree.buildVisibleRows(
            nodes = outlineNodes,
            scopeRootUid = validScopeUid,
            isFilterActive = isAnyFilterActive,
            flatMatchesOnly = showFlatMatches,
            matchesPredicate = { node ->
                val index = node.index
                val step = steps[index]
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
            },
        )
    }

    val matchedCount = remember(visibleRows, isAnyFilterActive) {
        if (isAnyFilterActive) visibleRows.count { it.isDirectMatch } else visibleRows.size
    }

    LaunchedEffect(Unit) {
        val currentPos = visibleRows.indexOfFirst { it.node.index == currentIndex }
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
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = Color.White.copy(alpha = 0.08f),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Surface(
                                shape = RoundedCornerShape(9.dp),
                                color = if (viewMode == SlideOverviewViewMode.GRID) MaterialTheme.colorScheme.primary else Color.Transparent,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(9.dp))
                                    .clickable { viewMode = SlideOverviewViewMode.GRID }
                                    .testTag("slideshow_overview_mode_grid"),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Icon(
                                        Icons.Filled.GridView,
                                        contentDescription = null,
                                        tint = if (viewMode == SlideOverviewViewMode.GRID) MaterialTheme.colorScheme.onPrimary else Color.White.copy(alpha = 0.8f),
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Text(
                                        text = stringResource(R.string.slide_3d_view_grid),
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = if (viewMode == SlideOverviewViewMode.GRID) MaterialTheme.colorScheme.onPrimary else Color.White.copy(alpha = 0.8f),
                                    )
                                }
                            }
                            Surface(
                                shape = RoundedCornerShape(9.dp),
                                color = if (viewMode == SlideOverviewViewMode.SPACE_3D) MaterialTheme.colorScheme.primary else Color.Transparent,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(9.dp))
                                    .clickable { viewMode = SlideOverviewViewMode.SPACE_3D }
                                    .testTag("slideshow_overview_mode_3d"),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Icon(
                                        Icons.Filled.ViewInAr,
                                        contentDescription = null,
                                        tint = if (viewMode == SlideOverviewViewMode.SPACE_3D) MaterialTheme.colorScheme.onPrimary else Color.White.copy(alpha = 0.8f),
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Text(
                                        text = stringResource(R.string.slide_3d_view_3d),
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = if (viewMode == SlideOverviewViewMode.SPACE_3D) MaterialTheme.colorScheme.onPrimary else Color.White.copy(alpha = 0.8f),
                                    )
                                }
                            }
                        }
                    }
                    if (viewMode == SlideOverviewViewMode.GRID) {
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
                if (hasHeadings && isAnyFilterActive) {
                    FilterChip(
                        selected = !showFlatMatches,
                        onClick = { showFlatMatches = !showFlatMatches },
                        label = { Text(if (showFlatMatches) "Flat" else "Tree Context") },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Filled.AccountTree,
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
                            selected = !showFlatMatches,
                            borderColor = Color.White.copy(alpha = 0.25f),
                            selectedBorderColor = MaterialTheme.colorScheme.primary,
                        ),
                        modifier = Modifier.testTag("slideshow_overview_filter_tree_context"),
                    )
                }
            }

            if (hasHeadings) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Filled.AccountTree,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.65f),
                        modifier = Modifier.size(16.dp),
                    )
                    FilterChip(
                        selected = validScopeUid == null,
                        onClick = { selectedScopeUid = null },
                        label = { Text("All Sections") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.32f),
                            selectedLabelColor = Color.White,
                            labelColor = Color.White.copy(alpha = 0.78f),
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = validScopeUid == null,
                            borderColor = Color.White.copy(alpha = 0.2f),
                            selectedBorderColor = MaterialTheme.colorScheme.tertiary,
                        ),
                        modifier = Modifier.testTag("slideshow_overview_scope_all"),
                    )
                    headingNodes.forEach { heading ->
                        val isSelected = validScopeUid == heading.item.uid
                        val badge = SlideOutline.formatBadge(heading.item.outlineLevel) ?: ""
                        FilterChip(
                            selected = isSelected,
                            onClick = { selectedScopeUid = if (isSelected) null else heading.item.uid },
                            label = {
                                Text(
                                    text = "$badge ${heading.item.title} (${heading.descendantCount})",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.32f),
                                selectedLabelColor = Color.White,
                                labelColor = Color.White.copy(alpha = 0.78f),
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = isSelected,
                                borderColor = Color.White.copy(alpha = 0.2f),
                                selectedBorderColor = MaterialTheme.colorScheme.tertiary,
                            ),
                            modifier = Modifier.testTag("slideshow_overview_scope_${heading.item.id}"),
                        )
                    }
                }
            }

            AnimatedVisibility(visible = showLevelFilterPanel) {
                SlideLevelRangeFilterPanel(
                    minLevel = levelMin,
                    maxLevel = levelMax,
                    matchedCount = matchedCount,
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

            val matchedStepIds = remember(visibleRows) {
                visibleRows.filter { !it.isContextOnly }.map { it.node.item.id }.toSet()
            }
            val filterOrScopeActive = isAnyFilterActive || validScopeUid != null
            Crossfade(
                targetState = viewMode,
                label = "overview_view_mode",
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) { mode ->
                if (mode == SlideOverviewViewMode.SPACE_3D) {
                    Slide3DViewerStage(
                        steps = steps,
                        outlineNodes = outlineNodes,
                        matchedStepIds = matchedStepIds,
                        isFilterActive = filterOrScopeActive,
                        initialFocusIndex = currentIndex,
                        cacheBustToken = cacheBustToken,
                        resolveImageFile = resolveImageFile,
                        onSelectSlide = { target ->
                            onSelectSlide(target)
                            onDismiss()
                        },
                        onUpdateStepSpatial = onUpdateStepSpatial,
                        onResetAllSpatialOffsets = onResetAllSpatialOffsets,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else if (visibleRows.isEmpty()) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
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
                            if (filterOrScopeActive) {
                                TextButton(
                                    onClick = {
                                        searchQuery = ""
                                        activeFilter = SlideshowOverviewFilter.ALL
                                        levelMin = SlideLevel.MIN
                                        levelMax = SlideLevel.MAX
                                        selectedScopeUid = null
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
                            .fillMaxSize()
                            .testTag("slideshow_overview_grid"),
                    ) {
                    items(visibleRows, key = { it.node.item.uid }) { row ->
                        val node = row.node
                        val index = node.index
                        val step = steps[index]
                        val isCurrent = index == currentIndex
                        val isHeading = node.isHeading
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
                            color = when {
                                isHeading && step.isDivider -> Color(0xFF1A2836)
                                else -> Color(0xFF151E28)
                            },
                            border = BorderStroke(
                                width = if (isCurrent || (isHeading && step.isDivider)) 2.dp else 1.dp,
                                color = when {
                                    isCurrent -> MaterialTheme.colorScheme.primary
                                    isHeading && step.isDivider -> MaterialTheme.colorScheme.tertiary.copy(alpha = 0.72f)
                                    row.isContextOnly -> MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                                    else -> Color.White.copy(alpha = 0.14f)
                                },
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .alpha(if (row.isContextOnly) 0.72f else 1f)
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
                                        SlideOutlineBadge(
                                            outlineLevel = step.outlineLevel,
                                            isDivider = step.isDivider,
                                            darkBackdrop = true,
                                            modifier = Modifier.testTag("slideshow_overview_tile_outline_$index"),
                                        )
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
                                    if (row.totalDescendantCount > 0) {
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = Color.Black.copy(alpha = 0.78f),
                                            modifier = Modifier
                                                .align(Alignment.BottomEnd)
                                                .padding(6.dp),
                                        ) {
                                            Text(
                                                text = if (isAnyFilterActive) {
                                                    "${row.matchedDescendantCount}/${row.totalDescendantCount}"
                                                } else {
                                                    "${row.totalDescendantCount} slides"
                                                },
                                                style = MaterialTheme.typography.labelSmall,
                                                color = Color.White.copy(alpha = 0.9f),
                                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                                            )
                                        }
                                    }
                                }
                                Column(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                    verticalArrangement = Arrangement.spacedBy(1.dp),
                                ) {
                                    if (node.breadcrumb.isNotEmpty()) {
                                        Text(
                                            text = node.breadcrumb.joinToString(" › "),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.8f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Text(
                                        text = step.stepTitle,
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            fontWeight = if (isHeading) FontWeight.SemiBold else FontWeight.Normal,
                                        ),
                                        color = if (isCurrent) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.92f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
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
