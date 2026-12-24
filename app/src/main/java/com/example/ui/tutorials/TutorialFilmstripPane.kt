package com.example.ui.tutorials

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FilterAlt
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.capture.SlideLevel
import com.example.core.profile.EffectiveProfileFeatures
import com.example.data.local.TutorialProjectEntity
import com.example.data.local.TutorialStepEntity
import com.example.ui.viewmodel.MobantViewModel
import kotlinx.coroutines.launch

@Composable
internal fun TutorialProjectAndFilmstripPane(
    features: EffectiveProfileFeatures,
    projects: List<TutorialProjectEntity>,
    selectedProject: TutorialProjectEntity,
    steps: List<TutorialStepEntity>,
    selectedStepId: Long?,
    cacheBustToken: Long,
    isImporting: Boolean,
    isExporting: Boolean,
    isSidebar: Boolean,
    isSplitPane: Boolean,
    viewModel: MobantViewModel,
    onNewProject: () -> Unit,
    onEditProject: () -> Unit,
    onImportScreenshots: () -> Unit,
    onOpenInputSources: () -> Unit,
    onOpenCameraStream: () -> Unit,
    onOpenVideoPicker: () -> Unit,
    onPasteClipboard: () -> Unit,
    onOpenTitleCard: () -> Unit,
    onOpenWorkspacePicker: () -> Unit,
    onImportPdf: () -> Unit,
    onOpenPdfRepo: () -> Unit,
    onPlaySlideshow: () -> Unit,
    onOpenExportOptions: () -> Unit,
    onOpenTriage: () -> Unit,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    levelFilterMin: Int,
    levelFilterMax: Int,
    onLevelFilterChange: (Int, Int) -> Unit,
    undoExcludedCount: Int,
    onUndoBulkExclude: () -> Unit,
    isIndexingOcr: Boolean,
    onStepSelected: (TutorialStepEntity) -> Unit,
    modifier: Modifier = Modifier,
) {
    val includedCount = remember(steps) { steps.count { it.isIncluded } }
    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()

    var newestFirst by remember { mutableStateOf(false) }
    var actionsExpanded by remember(isSidebar) { mutableStateOf(!isSidebar) }
    var showSearchField by remember(isSidebar) { mutableStateOf(!isSidebar) }
    var reorderMode by rememberSaveable(isSplitPane) { mutableStateOf(isSplitPane) }
    var showLevelFilterPanel by rememberSaveable { mutableStateOf(false) }

    val isLevelFilterActive = SlideLevel.isRangeActive(levelFilterMin, levelFilterMax)
    val isAnyFilterActive = searchQuery.isNotBlank() || isLevelFilterActive

    val filteredSteps = remember(steps, searchQuery, levelFilterMin, levelFilterMax) {
        val q = searchQuery.trim().lowercase()
        steps.filter { step ->
            val matchesQuery = q.isEmpty() ||
                step.stepTitle.lowercase().contains(q) ||
                step.actionInstruction.lowercase().contains(q) ||
                step.ocrText.lowercase().contains(q)
            val matchesLevel = SlideLevel.matchesRange(step.level, levelFilterMin, levelFilterMax)
            matchesQuery && matchesLevel
        }
    }

    val displayedSteps = remember(filteredSteps, newestFirst) {
        if (newestFirst) filteredSteps.asReversed() else filteredSteps
    }
    val latestStepId = remember(steps) { steps.lastOrNull()?.id }

    val isAwayFromLatest by remember(displayedSteps.size, newestFirst) {
        derivedStateOf {
            if (displayedSteps.isEmpty()) {
                false
            } else if (newestFirst) {
                listState.firstVisibleItemIndex > 0
            } else {
                val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                lastVisible < displayedSteps.lastIndex
            }
        }
    }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(if (isSidebar) 6.dp else 10.dp),
    ) {
        // Project Switcher Strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            projects.forEach { proj ->
                FilterChip(
                    selected = proj.id == selectedProject.id,
                    onClick = { viewModel.selectTutorialProject(proj.id) },
                    label = { Text(proj.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    modifier = Modifier.testTag("tutorial_project_chip_${proj.id}"),
                )
            }
            OutlinedButton(
                onClick = onNewProject,
                modifier = Modifier.testTag("tutorials_new_project_button"),
            ) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("New")
            }
            if (features.tutorialAdvancedExport) {
                FilledTonalButton(
                    onClick = onOpenPdfRepo,
                    modifier = Modifier.testTag("tutorials_open_repo_button"),
                ) {
                    Icon(Icons.Filled.Verified, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Repo")
                }
            }
        }

        TutorialProjectHeaderCard(
            features = features,
            selectedProject = selectedProject,
            includedCount = includedCount,
            totalStepCount = steps.size,
            isSidebar = isSidebar,
            actionsExpanded = actionsExpanded,
            isImporting = isImporting,
            isExporting = isExporting,
            onToggleActionsExpanded = { actionsExpanded = !actionsExpanded },
            onEditProject = onEditProject,
            onDeleteProject = { viewModel.deleteTutorialProject(selectedProject) },
            onOpenInputSources = onOpenInputSources,
            onImportScreenshots = onImportScreenshots,
            onOpenWorkspacePicker = onOpenWorkspacePicker,
            onOpenCameraStream = onOpenCameraStream,
            onOpenVideoPicker = onOpenVideoPicker,
            onPasteClipboard = onPasteClipboard,
            onImportPdf = onImportPdf,
            onOpenTitleCard = onOpenTitleCard,
            onPlaySlideshow = onPlaySlideshow,
            onOpenExportOptions = onOpenExportOptions,
        )

        // Search OCR + titles + instructions & undo banner
        if (features.tutorialTriageAndOcr && steps.isNotEmpty() && (showSearchField || searchQuery.isNotBlank())) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchQueryChange,
                placeholder = {
                    Text(
                        if (isSidebar) "Search…" else "Search slide titles, notes, or OCR text…",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                singleLine = true,
                leadingIcon = {
                    Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                },
                trailingIcon = {
                    if (searchQuery.isNotEmpty() || isSidebar) {
                        IconButton(
                            onClick = {
                                if (searchQuery.isNotEmpty()) onSearchQueryChange("")
                                if (isSidebar) showSearchField = false
                            },
                            modifier = Modifier.testTag("tutorial_search_clear_button"),
                        ) {
                            Icon(Icons.Filled.Close, contentDescription = "Clear search", modifier = Modifier.size(18.dp))
                        }
                    }
                },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("tutorial_search_input"),
            )
        }

        if (undoExcludedCount > 0) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "$undoExcludedCount slide(s) excluded",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = onUndoBulkExclude,
                        modifier = Modifier.testTag("tutorial_undo_exclude_button"),
                    ) {
                        Text("Undo")
                    }
                }
            }
        }

        // Filmstrip Order, Reorder Toggle, Triage & Jump-to-Latest Toolbar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (!isAnyFilterActive) {
                    if (isSidebar) "#${steps.size}" else "Slides (${steps.size})"
                } else {
                    "${displayedSteps.size}/${steps.size}"
                },
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(end = 2.dp),
            )
            if (isSidebar && features.tutorialTriageAndOcr && steps.isNotEmpty() && !showSearchField && searchQuery.isBlank()) {
                IconButton(
                    onClick = { showSearchField = true },
                    modifier = Modifier.testTag("tutorial_sidebar_search_toggle"),
                ) {
                    Icon(Icons.Filled.Search, contentDescription = "Search slides", modifier = Modifier.size(18.dp))
                }
            }
            if (steps.size > 1) {
                FilterChip(
                    selected = reorderMode,
                    onClick = { reorderMode = !reorderMode },
                    label = { Text(stringResource(R.string.tutorial_reorder_toggle)) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Filled.SwapVert,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                    },
                    modifier = Modifier.testTag("tutorial_reorder_toggle_chip"),
                )
            }
            if (features.tutorialTriageAndOcr) {
                FilterChip(
                    selected = false,
                    onClick = onOpenTriage,
                    enabled = steps.isNotEmpty(),
                    label = { Text(if (isIndexingOcr) "OCR…" else "Triage") },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Filled.FilterAlt,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                    },
                    modifier = Modifier.testTag("tutorial_open_triage_chip"),
                )
            }
            if (steps.isNotEmpty()) {
                FilterChip(
                    selected = showLevelFilterPanel || isLevelFilterActive,
                    onClick = { showLevelFilterPanel = !showLevelFilterPanel },
                    label = {
                        Text(
                            if (isLevelFilterActive) {
                                SlideLevel.formatRangeLabel(levelFilterMin, levelFilterMax)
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
                    modifier = Modifier.testTag("tutorial_level_filter_chip"),
                )
            }
            if (isAwayFromLatest && displayedSteps.isNotEmpty() && !isAnyFilterActive) {
                TextButton(
                    onClick = {
                        coroutineScope.launch {
                            val targetIdx = if (newestFirst) 0 else displayedSteps.lastIndex
                            listState.animateScrollToItem(targetIdx)
                        }
                    },
                    modifier = Modifier.testTag("tutorial_jump_latest_button"),
                ) {
                    Text("Jump #${steps.size}")
                }
            }
            if (!isSidebar) {
                FilterChip(
                    selected = newestFirst,
                    onClick = { newestFirst = !newestFirst },
                    label = { Text(if (newestFirst) "Newest" else "Order") },
                    modifier = Modifier.testTag("tutorial_sort_order_chip"),
                )
            }
        }

        AnimatedVisibility(visible = showLevelFilterPanel && steps.isNotEmpty()) {
            SlideLevelRangeFilterPanel(
                minLevel = levelFilterMin,
                maxLevel = levelFilterMax,
                matchedCount = displayedSteps.size,
                totalCount = steps.size,
                onRangeChange = onLevelFilterChange,
                title = "Level",
                tagPrefix = "tutorial_filmstrip_level",
            )
        }

        // Edit Mode Step Filmstrip (reordering arrows are opt-in on compact/sidebar widths)
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .testTag("tutorial_steps_lazy_column"),
            verticalArrangement = Arrangement.spacedBy(if (isSidebar) 6.dp else 8.dp),
            contentPadding = PaddingValues(bottom = 4.dp),
        ) {
            if (displayedSteps.isEmpty()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = when {
                                    steps.isNotEmpty() && isAnyFilterActive ->
                                        "No slides match the current search and level filter."
                                    isSidebar ->
                                        "No steps yet. Switch to Record or add a source."
                                    else ->
                                        "No steps yet. Switch to Record mode for live screen capture, or tap 'Add Source' for Camera Stream, Video Frames, Photos, Clipboard, Documents, or Title Cards."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (steps.isNotEmpty() && isAnyFilterActive) {
                                TextButton(
                                    onClick = {
                                        onSearchQueryChange("")
                                        onLevelFilterChange(SlideLevel.MIN, SlideLevel.MAX)
                                    },
                                    modifier = Modifier.testTag("tutorial_reset_filters_button"),
                                ) {
                                    Text("Reset Filters")
                                }
                            }
                        }
                    }
                }
            } else {
                itemsIndexed(displayedSteps, key = { _, step -> step.id }) { _, step ->
                    val originalIndex = step.orderIndex
                    TutorialStepFilmstripRow(
                        step = step,
                        isSelected = step.id == selectedStepId,
                        isLatest = step.id == latestStepId && steps.size > 1,
                        canMoveUp = originalIndex > 0,
                        canMoveDown = originalIndex < steps.lastIndex,
                        showReorderButtons = reorderMode,
                        isSidebar = isSidebar,
                        imageFile = viewModel.tutorialRepository.storageEngine.resolveFile(step.imageRelativePath),
                        cacheBustToken = cacheBustToken,
                        onClick = { onStepSelected(step) },
                        onEditImage = { viewModel.handoffEditTutorialStepImage(step, fromMiniApp = "Tutorials") },
                        onMoveUp = { viewModel.moveTutorialStep(selectedProject.id, step.id, -1) },
                        onMoveDown = { viewModel.moveTutorialStep(selectedProject.id, step.id, +1) },
                    )
                }
            }
        }
    }
}
