package com.example.ui.tutorials

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.filled.AddCircleOutline
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FilterAlt
import androidx.compose.material.icons.filled.FolderCopy
import androidx.compose.material.icons.filled.IosShare
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Title
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.capture.formatCaptureInterval
import com.example.core.profile.EffectiveProfileFeatures
import com.example.data.local.TutorialProjectEntity
import com.example.data.local.TutorialStepEntity
import com.example.ui.viewmodel.MobantViewModel
import java.io.File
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

    val filteredSteps = remember(steps, searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) {
            steps
        } else {
            steps.filter { step ->
                step.stepTitle.lowercase().contains(q) ||
                    step.actionInstruction.lowercase().contains(q) ||
                    step.ocrText.lowercase().contains(q)
            }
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

        // Compact & Collapsible Selected Project Header Card
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            shape = RoundedCornerShape(if (isSidebar) 14.dp else 16.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(if (isSidebar) 8.dp else 12.dp),
                verticalArrangement = Arrangement.spacedBy(if (isSidebar) 6.dp else 8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = selectedProject.title,
                            style = if (isSidebar) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (!isSidebar) {
                            val subtitle = buildString {
                                if (selectedProject.targetAppName.isNotBlank()) {
                                    append(selectedProject.targetAppName)
                                    append(" • ")
                                }
                                append("$includedCount/${steps.size} slide(s) • ")
                                append("v${selectedProject.revision} • ")
                                append("Timer ${formatCaptureInterval(selectedProject.captureIntervalMs)}")
                            }
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = { actionsExpanded = !actionsExpanded },
                            modifier = Modifier.testTag("tutorial_toggle_actions_button"),
                        ) {
                            Icon(
                                imageVector = if (actionsExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                contentDescription = if (actionsExpanded) "Collapse project actions" else "Expand project actions",
                            )
                        }
                        if (!isSidebar || actionsExpanded) {
                            IconButton(
                                onClick = onEditProject,
                                modifier = Modifier.testTag("tutorial_edit_project_button"),
                            ) {
                                Icon(Icons.Filled.Edit, contentDescription = "Edit tutorial details")
                            }
                            IconButton(
                                onClick = { viewModel.deleteTutorialProject(selectedProject) },
                                modifier = Modifier.testTag("tutorial_delete_project_button"),
                            ) {
                                Icon(
                                    Icons.Filled.DeleteOutline,
                                    contentDescription = "Delete tutorial project",
                                    tint = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                    }
                }

                AnimatedVisibility(visible = actionsExpanded) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (features.tutorialScreenCapture || features.tutorialVideoExtract || features.tutorialAdvancedExport) {
                                Button(
                                    onClick = onOpenInputSources,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("tutorial_add_source_button"),
                                ) {
                                    Icon(Icons.Filled.AddCircleOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Add Source", maxLines = 1)
                                }
                            }
                            OutlinedButton(
                                onClick = onImportScreenshots,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("tutorial_import_screenshots_button"),
                            ) {
                                Icon(Icons.Filled.PhotoLibrary, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Photos", maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = onOpenWorkspacePicker,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("tutorial_add_workspace_photo_button"),
                            ) {
                                Icon(Icons.Filled.FolderCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Workspace", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }

                        if (features.tutorialVideoExtract || features.tutorialAdvancedExport) {
                            // Quick Input Source Chips
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                if (features.tutorialVideoExtract) {
                                    FilterChip(
                                        selected = false,
                                        onClick = onOpenCameraStream,
                                        label = { Text("Camera Stream") },
                                        leadingIcon = {
                                            Icon(Icons.Filled.Videocam, contentDescription = null, modifier = Modifier.size(16.dp))
                                        },
                                        modifier = Modifier.testTag("tutorial_quick_camera_stream_chip"),
                                    )
                                    FilterChip(
                                        selected = false,
                                        onClick = onOpenVideoPicker,
                                        label = { Text("Video Frames") },
                                        leadingIcon = {
                                            Icon(Icons.Filled.Movie, contentDescription = null, modifier = Modifier.size(16.dp))
                                        },
                                        modifier = Modifier.testTag("tutorial_quick_video_chip"),
                                    )
                                }
                                if (features.tutorialAdvancedExport) {
                                    FilterChip(
                                        selected = false,
                                        onClick = onPasteClipboard,
                                        label = { Text("Clipboard") },
                                        leadingIcon = {
                                            Icon(Icons.Filled.ContentPaste, contentDescription = null, modifier = Modifier.size(16.dp))
                                        },
                                        modifier = Modifier.testTag("tutorial_quick_clipboard_chip"),
                                    )
                                    FilterChip(
                                        selected = false,
                                        onClick = onImportPdf,
                                        label = { Text("Import PDF") },
                                        leadingIcon = {
                                            Icon(Icons.Filled.PictureAsPdf, contentDescription = null, modifier = Modifier.size(16.dp))
                                        },
                                        modifier = Modifier.testTag("tutorial_quick_pdf_chip"),
                                    )
                                    FilterChip(
                                        selected = false,
                                        onClick = onOpenTitleCard,
                                        label = { Text("Title Card") },
                                        leadingIcon = {
                                            Icon(Icons.Filled.Title, contentDescription = null, modifier = Modifier.size(16.dp))
                                        },
                                        modifier = Modifier.testTag("tutorial_quick_title_card_chip"),
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FilledTonalButton(
                                onClick = onPlaySlideshow,
                                enabled = includedCount > 0,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("tutorial_play_slideshow_button"),
                            ) {
                                Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Play Slideshow", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            OutlinedButton(
                                onClick = onOpenExportOptions,
                                enabled = includedCount > 0 && !isExporting,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("tutorial_export_slideshow_button"),
                            ) {
                                Icon(Icons.Filled.IosShare, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(if (isExporting) "Exporting…" else "Export", maxLines = 1)
                            }
                        }
                    }
                }

                if (isImporting || isExporting) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
        }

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
                text = if (searchQuery.isBlank()) {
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
            if (isAwayFromLatest && displayedSteps.isNotEmpty() && searchQuery.isBlank()) {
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
                        Text(
                            text = if (isSidebar) {
                                "No steps yet. Switch to Record or add a source."
                            } else {
                                "No steps yet. Switch to Record mode for live screen capture, or tap 'Add Source' for Camera Stream, Video Frames, Photos, Clipboard, Documents, or Title Cards."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(14.dp),
                        )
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

@Composable
private fun TutorialStepFilmstripRow(
    step: TutorialStepEntity,
    isSelected: Boolean,
    isLatest: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    showReorderButtons: Boolean,
    isSidebar: Boolean,
    imageFile: File,
    cacheBustToken: Long,
    onClick: () -> Unit,
    onEditImage: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
) {
    val context = LocalContext.current
    val thumbRequest = remember(imageFile, step.id, cacheBustToken) {
        ImageRequest.Builder(context)
            .data(imageFile)
            .memoryCacheKey("${imageFile.absolutePath}_${step.id}_$cacheBustToken")
            .diskCacheKey("${imageFile.absolutePath}_${step.id}_$cacheBustToken")
            .build()
    }
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (isSelected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
        } else {
            MaterialTheme.colorScheme.surface
        },
        border = BorderStroke(
            width = if (isSelected) 1.5.dp else 1.dp,
            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag("tutorial_step_row_${step.id}"),
    ) {
        Row(
            modifier = Modifier.padding(if (isSidebar) 8.dp else 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (isSidebar) 8.dp else 10.dp),
        ) {
            AsyncImage(
                model = thumbRequest,
                contentDescription = "Thumbnail for ${step.stepTitle}",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(if (isSidebar) 48.dp else 56.dp)
                    .clip(RoundedCornerShape(10.dp)),
            )

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "#${step.orderIndex + 1}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    if (isLatest) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer,
                        ) {
                            Text(
                                text = "LATEST",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                            )
                        }
                    }
                    if (NormalizedFocusRect.fromStep(step) != null) {
                        Icon(
                            imageVector = Icons.Filled.CenterFocusStrong,
                            contentDescription = "Spotlight set",
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                    if (!step.isIncluded) {
                        Text(
                            text = "HIDDEN",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (step.ocrStatus == "DONE" && step.ocrText.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
                        ) {
                            Text(
                                text = "OCR",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                            )
                        }
                    }
                }
                Text(
                    text = step.stepTitle,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!isSidebar) {
                    Text(
                        text = step.actionInstruction.ifBlank { "Tap to add action instruction" },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (showReorderButtons || (isSelected && !isSidebar)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (isSelected && !isSidebar) {
                        IconButton(
                            onClick = onEditImage,
                            modifier = Modifier.testTag("tutorial_step_edit_${step.id}"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.AutoFixHigh,
                                contentDescription = "Edit step image",
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                    if (showReorderButtons) {
                        IconButton(
                            onClick = onMoveUp,
                            enabled = canMoveUp,
                            modifier = Modifier.testTag("tutorial_step_up_${step.id}"),
                        ) {
                            Icon(Icons.Filled.ArrowUpward, contentDescription = "Move step up")
                        }
                        IconButton(
                            onClick = onMoveDown,
                            enabled = canMoveDown,
                            modifier = Modifier.testTag("tutorial_step_down_${step.id}"),
                        ) {
                            Icon(Icons.Filled.ArrowDownward, contentDescription = "Move step down")
                        }
                    }
                }
            }
        }
    }
}
