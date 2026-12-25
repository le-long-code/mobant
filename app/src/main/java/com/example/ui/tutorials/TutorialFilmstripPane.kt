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
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FilterAlt
import androidx.compose.material.icons.filled.FilterCenterFocus
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.UnfoldLess
import androidx.compose.material.icons.filled.UnfoldMore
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
import com.example.capture.SlideOutlineItem
import com.example.capture.SlideOutlineTree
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
    collapsedHeadingUids: Set<String> = emptySet(),
    activeScopeHeadingUid: String? = null,
    showFlatFilteredMatches: Boolean = false,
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
    var moveSubtreeMode by rememberSaveable { mutableStateOf(true) }
    var showLevelFilterPanel by rememberSaveable { mutableStateOf(false) }

    val isLevelFilterActive = SlideLevel.isRangeActive(levelFilterMin, levelFilterMax)
    val isAnyFilterActive = searchQuery.isNotBlank() || isLevelFilterActive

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
    val stepsById = remember(steps) { steps.associateBy { it.id } }
    val scopeNode = remember(outlineNodes, activeScopeHeadingUid) {
        activeScopeHeadingUid?.let { uid -> outlineNodes.firstOrNull { it.item.uid == uid } }
    }
    val allHeadingsCollapsed = remember(headingNodes, collapsedHeadingUids) {
        headingNodes.isNotEmpty() && headingNodes.all { !it.hasChildren || it.item.uid in collapsedHeadingUids }
    }

    val visibleRows = remember(
        outlineNodes,
        stepsById,
        searchQuery,
        levelFilterMin,
        levelFilterMax,
        collapsedHeadingUids,
        activeScopeHeadingUid,
        isAnyFilterActive,
        showFlatFilteredMatches,
    ) {
        val q = searchQuery.trim().lowercase()
        SlideOutlineTree.buildVisibleRows(
            nodes = outlineNodes,
            collapsedUids = collapsedHeadingUids,
            scopeRootUid = activeScopeHeadingUid,
            isFilterActive = isAnyFilterActive,
            flatMatchesOnly = showFlatFilteredMatches,
            matchesPredicate = { node ->
                val step = stepsById[node.item.id] ?: return@buildVisibleRows false
                val matchesQuery = q.isEmpty() ||
                    step.stepTitle.lowercase().contains(q) ||
                    step.actionInstruction.lowercase().contains(q) ||
                    step.ocrText.lowercase().contains(q)
                val matchesLevel = SlideLevel.matchesRange(step.level, levelFilterMin, levelFilterMax)
                matchesQuery && matchesLevel
            },
        )
    }

    val matchedDirectCount = remember(visibleRows, isAnyFilterActive) {
        if (isAnyFilterActive) visibleRows.count { it.isDirectMatch } else visibleRows.size
    }

    val displayedRows = remember(visibleRows, newestFirst, hasHeadings) {
        if (newestFirst && !hasHeadings) visibleRows.asReversed() else visibleRows
    }
    val latestStepId = remember(steps) { steps.lastOrNull()?.id }

    val isAwayFromLatest by remember(displayedRows.size, newestFirst, hasHeadings) {
        derivedStateOf {
            if (displayedRows.isEmpty()) {
                false
            } else if (newestFirst && !hasHeadings) {
                listState.firstVisibleItemIndex > 0
            } else {
                val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                lastVisible < displayedRows.lastIndex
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

        if (scopeNode != null) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.72f),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("tutorial_active_scope_banner"),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.FilterCenterFocus,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "Section: ${scopeNode.item.title}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = { viewModel.setTutorialSubtreeIncluded(selectedProject.id, scopeNode.item.id, true) },
                        modifier = Modifier.testTag("tutorial_scope_include_all_button"),
                    ) {
                        Text("Show")
                    }
                    IconButton(
                        onClick = { viewModel.setOutlineScopeHeading(null) },
                        modifier = Modifier.testTag("tutorial_clear_scope_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "Clear section filter",
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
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

        // Filmstrip Order, Outline, Reorder Toggle, Triage & Jump-to-Latest Toolbar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (!isAnyFilterActive && scopeNode == null) {
                    if (isSidebar) "#${steps.size}" else "Slides (${steps.size})"
                } else {
                    "$matchedDirectCount/${steps.size}"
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
            if (hasHeadings && !isAnyFilterActive) {
                IconButton(
                    onClick = {
                        if (allHeadingsCollapsed) {
                            viewModel.expandAllHeadings()
                        } else {
                            viewModel.collapseAllHeadings(steps)
                        }
                    },
                    modifier = Modifier.testTag("tutorial_outline_collapse_all_button"),
                ) {
                    Icon(
                        imageVector = if (allHeadingsCollapsed) Icons.Filled.UnfoldMore else Icons.Filled.UnfoldLess,
                        contentDescription = if (allHeadingsCollapsed) "Expand all sections" else "Collapse all sections",
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            if (hasHeadings && isAnyFilterActive) {
                FilterChip(
                    selected = !showFlatFilteredMatches,
                    onClick = { viewModel.setOutlineFlatMatchesOnly(!showFlatFilteredMatches) },
                    label = { Text(if (showFlatFilteredMatches) "Flat" else "Tree") },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Filled.AccountTree,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                    },
                    modifier = Modifier.testTag("tutorial_outline_tree_flat_chip"),
                )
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
            if (reorderMode && hasHeadings) {
                FilterChip(
                    selected = moveSubtreeMode,
                    onClick = { moveSubtreeMode = !moveSubtreeMode },
                    label = { Text(if (moveSubtreeMode) "Branch" else "Single") },
                    modifier = Modifier.testTag("tutorial_reorder_scope_chip"),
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
            if (isAwayFromLatest && displayedRows.isNotEmpty() && !isAnyFilterActive && scopeNode == null) {
                TextButton(
                    onClick = {
                        coroutineScope.launch {
                            val targetIdx = if (newestFirst && !hasHeadings) 0 else displayedRows.lastIndex
                            listState.animateScrollToItem(targetIdx)
                        }
                    },
                    modifier = Modifier.testTag("tutorial_jump_latest_button"),
                ) {
                    Text("Jump #${steps.size}")
                }
            }
            if (!isSidebar && !hasHeadings) {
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
                matchedCount = matchedDirectCount,
                totalCount = steps.size,
                onRangeChange = onLevelFilterChange,
                title = "Level",
                tagPrefix = "tutorial_filmstrip_level",
            )
        }

        // Edit Mode Step Filmstrip (Outline Tree + optional Reorder arrows)
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .testTag("tutorial_steps_lazy_column"),
            verticalArrangement = Arrangement.spacedBy(if (isSidebar) 6.dp else 8.dp),
            contentPadding = PaddingValues(bottom = 4.dp),
        ) {
            if (displayedRows.isEmpty()) {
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
                                    steps.isNotEmpty() && (isAnyFilterActive || scopeNode != null) ->
                                        "No slides match the current search, section, and level filter."
                                    isSidebar ->
                                        "No steps yet. Switch to Record or add a source."
                                    else ->
                                        "No steps yet. Switch to Record mode for live screen capture, or tap 'Add Source' for Camera Stream, Video Frames, Photos, Clipboard, Documents, or Title Cards."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (steps.isNotEmpty() && (isAnyFilterActive || scopeNode != null)) {
                                TextButton(
                                    onClick = {
                                        onSearchQueryChange("")
                                        onLevelFilterChange(SlideLevel.MIN, SlideLevel.MAX)
                                        viewModel.setOutlineScopeHeading(null)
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
                itemsIndexed(displayedRows, key = { _, row -> row.node.item.uid }) { _, row ->
                    val node = row.node
                    val step = stepsById[node.item.id] ?: return@itemsIndexed
                    val originalIndex = step.orderIndex
                    val showIndent = !(isAnyFilterActive && showFlatFilteredMatches)
                    val breadcrumbLabel = if (isAnyFilterActive && showFlatFilteredMatches && node.breadcrumb.isNotEmpty()) {
                        node.breadcrumb.joinToString(" › ")
                    } else {
                        null
                    }
                    val canMoveUp = if (moveSubtreeMode && node.isHeading) node.index > 0 else originalIndex > 0
                    val canMoveDown = if (moveSubtreeMode && node.isHeading) {
                        node.subtreeEndIndex < steps.lastIndex
                    } else {
                        originalIndex < steps.lastIndex
                    }
                    TutorialStepFilmstripRow(
                        step = step,
                        isSelected = step.id == selectedStepId,
                        isLatest = step.id == latestStepId && steps.size > 1,
                        canMoveUp = canMoveUp,
                        canMoveDown = canMoveDown,
                        showReorderButtons = reorderMode,
                        isSidebar = isSidebar,
                        imageFile = viewModel.tutorialRepository.storageEngine.resolveFile(step.imageRelativePath),
                        cacheBustToken = cacheBustToken,
                        indentSteps = if (showIndent) {
                            (node.visualDepth - (scopeNode?.visualDepth ?: 0)).coerceAtLeast(0)
                        } else {
                            0
                        },
                        hasChildren = node.hasChildren,
                        isCollapsed = row.isCollapsed,
                        isContextOnly = row.isContextOnly,
                        isScopeRoot = row.isScopeRoot,
                        matchedDescendantCount = row.matchedDescendantCount,
                        totalDescendantCount = row.totalDescendantCount,
                        isFilterActive = isAnyFilterActive,
                        breadcrumbLabel = breadcrumbLabel,
                        onToggleCollapse = if (node.hasChildren) {
                            { viewModel.toggleHeadingCollapsed(step.stepUid) }
                        } else {
                            null
                        },
                        onToggleScope = if (node.isHeading) {
                            {
                                val nextScope = if (row.isScopeRoot) null else step.stepUid
                                viewModel.setOutlineScopeHeading(nextScope)
                            }
                        } else {
                            null
                        },
                        onClick = { onStepSelected(step) },
                        onEditImage = { viewModel.handoffEditTutorialStepImage(step, fromMiniApp = "Tutorials") },
                        onMoveUp = {
                            if (moveSubtreeMode && node.isHeading) {
                                viewModel.moveTutorialStepSubtree(selectedProject.id, step.id, -1)
                            } else {
                                viewModel.moveTutorialStep(selectedProject.id, step.id, -1)
                            }
                        },
                        onMoveDown = {
                            if (moveSubtreeMode && node.isHeading) {
                                viewModel.moveTutorialStepSubtree(selectedProject.id, step.id, +1)
                            } else {
                                viewModel.moveTutorialStep(selectedProject.id, step.id, +1)
                            }
                        },
                    )
                }
            }
        }
    }
}

