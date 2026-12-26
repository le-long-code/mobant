package com.example.ui.browser

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FilterAltOff
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PermMedia
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VideoFile
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.core.designsystem.MobantPillShape
import com.example.core.designsystem.MobantSpacing
import com.example.data.browser.BrowserMediaCandidate
import com.example.data.browser.BrowserMediaKind
import com.example.data.browser.BrowserMediaSizeFilter
import com.example.data.browser.BrowserMediaSort
import com.example.data.browser.BrowserUrlAndMediaUtils
import java.util.Locale

@Composable
internal fun MediaScannerTabContent(
    state: BrowserUiState,
    onRescan: () -> Unit,
    onSetFilter: (BrowserMediaKind?) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onSetSort: (BrowserMediaSort) -> Unit,
    onSetSizeFilter: (BrowserMediaSizeFilter) -> Unit,
    onSetHostFilter: (String?) -> Unit,
    onSetExtensionFilter: (String?) -> Unit,
    onToggleSelectedOnly: () -> Unit,
    onToggleFiltersExpanded: () -> Unit,
    onClearFilters: () -> Unit,
    onToggleSelect: (String) -> Unit,
    onToggleSelectAll: () -> Unit,
    onDownloadSelected: () -> Unit,
    onDownloadSingle: (BrowserMediaCandidate) -> Unit,
    onCopyText: (text: String, notice: String) -> Unit,
    onOpenUrlInNewTab: (String) -> Unit,
) {
    val filtered = remember(
        state.mediaCandidates,
        state.mediaFilterKind,
        state.mediaSearchQuery,
        state.mediaSizeFilter,
        state.mediaHostFilter,
        state.mediaExtensionFilter,
        state.mediaSelectedOnly,
        state.selectedMediaUrls,
        state.mediaSort,
    ) {
        state.filteredMediaCandidates
    }
    val hostsWithCounts = remember(state.mediaCandidates) {
        BrowserUrlAndMediaUtils.distinctMediaHostsWithCounts(state.mediaCandidates)
    }
    val extensionsWithCounts = remember(state.mediaCandidates) {
        BrowserUrlAndMediaUtils.distinctMediaExtensionsWithCounts(state.mediaCandidates)
    }
    val selectedCandidates = remember(state.mediaCandidates, state.selectedMediaUrls) {
        state.mediaCandidates.filter { it.url in state.selectedMediaUrls }
    }
    val kindCounts = remember(state.mediaCandidates) {
        BrowserMediaKind.entries.associateWith { kind ->
            state.mediaCandidates.count { it.kind == kind }
        }
    }

    var sortMenuExpanded by remember { mutableStateOf(false) }
    var copyMenuExpanded by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize()) {
        // Search, Sort, Filter Toggle, and Bulk Copy URLs toolbar
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = MobantSpacing.md, end = MobantSpacing.xs, top = MobantSpacing.sm),
        ) {
            Surface(
                shape = MobantPillShape,
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                    .weight(1f)
                    .height(40.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(start = MobantSpacing.sm, end = MobantSpacing.xs),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Search,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Box(
                        contentAlignment = Alignment.CenterStart,
                        modifier = Modifier.weight(1f),
                    ) {
                        BasicTextField(
                            value = state.mediaSearchQuery,
                            onValueChange = onSearchQueryChange,
                            singleLine = true,
                            textStyle = TextStyle(
                                color = MaterialTheme.colorScheme.onSurface,
                                fontSize = MaterialTheme.typography.bodySmall.fontSize,
                            ),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("browser_media_search_input"),
                        )
                        if (state.mediaSearchQuery.isEmpty()) {
                            Text(
                                text = "Filter name, URL, or host…",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (state.mediaSearchQuery.isNotEmpty()) {
                        IconButton(
                            onClick = { onSearchQueryChange("") },
                            modifier = Modifier.testTag("browser_media_search_clear_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = "Clear search",
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }

            Box {
                IconButton(
                    onClick = { sortMenuExpanded = true },
                    modifier = Modifier.testTag("browser_media_sort_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Sort,
                        contentDescription = "Sort media list",
                        tint = if (state.mediaSort != BrowserMediaSort.DOM_ORDER) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(20.dp),
                    )
                }
                DropdownMenu(
                    expanded = sortMenuExpanded,
                    onDismissRequest = { sortMenuExpanded = false },
                ) {
                    BrowserMediaSort.entries.forEach { option ->
                        val isSelected = state.mediaSort == option
                        DropdownMenuItem(
                            text = { Text(option.label) },
                            leadingIcon = {
                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Filled.Check,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                } else {
                                    Spacer(Modifier.size(18.dp))
                                }
                            },
                            onClick = {
                                sortMenuExpanded = false
                                onSetSort(option)
                            },
                            modifier = Modifier.testTag("browser_media_sort_${option.name.lowercase(Locale.ROOT)}"),
                        )
                    }
                }
            }

            IconButton(
                onClick = onToggleFiltersExpanded,
                modifier = Modifier.testTag("browser_media_filters_toggle_button"),
            ) {
                BadgedBox(
                    badge = {
                        if (state.activeAdvancedMediaFilterCount > 0) {
                            Badge { Text("${state.activeAdvancedMediaFilterCount}") }
                        }
                    },
                ) {
                    Icon(
                        imageVector = Icons.Filled.Tune,
                        contentDescription = "Toggle advanced filters",
                        tint = if (state.isMediaFiltersExpanded || state.activeAdvancedMediaFilterCount > 0) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            Box {
                IconButton(
                    onClick = { copyMenuExpanded = true },
                    enabled = state.mediaCandidates.isNotEmpty(),
                    modifier = Modifier.testTag("browser_media_copy_menu_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.ContentCopy,
                        contentDescription = "Copy media URLs menu",
                        modifier = Modifier.size(18.dp),
                    )
                }
                DropdownMenu(
                    expanded = copyMenuExpanded,
                    onDismissRequest = { copyMenuExpanded = false },
                ) {
                    DropdownMenuItem(
                        text = { Text("Copy Selected URLs (${selectedCandidates.size})") },
                        leadingIcon = { Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        enabled = selectedCandidates.isNotEmpty(),
                        onClick = {
                            copyMenuExpanded = false
                            val payload = BrowserUrlAndMediaUtils.formatUrlsForCopy(selectedCandidates)
                            onCopyText(payload, "Copied ${selectedCandidates.size} selected URL(s).")
                        },
                        modifier = Modifier.testTag("browser_media_copy_selected_urls"),
                    )
                    DropdownMenuItem(
                        text = { Text("Copy Filtered URLs (${filtered.size})") },
                        leadingIcon = { Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        enabled = filtered.isNotEmpty(),
                        onClick = {
                            copyMenuExpanded = false
                            val payload = BrowserUrlAndMediaUtils.formatUrlsForCopy(filtered)
                            onCopyText(payload, "Copied ${filtered.size} filtered URL(s).")
                        },
                        modifier = Modifier.testTag("browser_media_copy_filtered_urls"),
                    )
                    DropdownMenuItem(
                        text = { Text("Copy All URLs (${state.mediaCandidates.size})") },
                        leadingIcon = { Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        enabled = state.mediaCandidates.isNotEmpty(),
                        onClick = {
                            copyMenuExpanded = false
                            val payload = BrowserUrlAndMediaUtils.formatUrlsForCopy(state.mediaCandidates)
                            onCopyText(payload, "Copied ${state.mediaCandidates.size} URL(s).")
                        },
                        modifier = Modifier.testTag("browser_media_copy_all_urls"),
                    )
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = { Text("Copy Selected (Name + URL)") },
                        leadingIcon = { Icon(Icons.Filled.InsertDriveFile, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        enabled = selectedCandidates.isNotEmpty(),
                        onClick = {
                            copyMenuExpanded = false
                            val payload = BrowserUrlAndMediaUtils.formatUrlsForCopy(selectedCandidates, includeLabels = true)
                            onCopyText(payload, "Copied ${selectedCandidates.size} item(s) with names.")
                        },
                        modifier = Modifier.testTag("browser_media_copy_selected_with_labels"),
                    )
                    DropdownMenuItem(
                        text = { Text("Copy Filtered (Name + URL)") },
                        leadingIcon = { Icon(Icons.Filled.InsertDriveFile, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        enabled = filtered.isNotEmpty(),
                        onClick = {
                            copyMenuExpanded = false
                            val payload = BrowserUrlAndMediaUtils.formatUrlsForCopy(filtered, includeLabels = true)
                            onCopyText(payload, "Copied ${filtered.size} item(s) with names.")
                        },
                        modifier = Modifier.testTag("browser_media_copy_filtered_with_labels"),
                    )
                }
            }
        }

        // Kind filter chips row
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MobantSpacing.xs),
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = MobantSpacing.md, vertical = 4.dp),
        ) {
            FilterChip(
                selected = state.mediaFilterKind == null,
                onClick = { onSetFilter(null) },
                label = { Text("All (${state.mediaCandidates.size})") },
                modifier = Modifier.testTag("browser_media_kind_all"),
            )
            BrowserMediaKind.entries.forEach { kind ->
                val count = kindCounts[kind] ?: 0
                if (count > 0) {
                    FilterChip(
                        selected = state.mediaFilterKind == kind,
                        onClick = { onSetFilter(if (state.mediaFilterKind == kind) null else kind) },
                        label = { Text("${kind.label} ($count)") },
                        modifier = Modifier.testTag("browser_media_kind_${kind.name.lowercase(Locale.ROOT)}"),
                    )
                }
            }
            if (state.selectedMediaUrls.isNotEmpty()) {
                FilterChip(
                    selected = state.mediaSelectedOnly,
                    onClick = onToggleSelectedOnly,
                    label = { Text("Selected (${state.selectedMediaUrls.size})") },
                    modifier = Modifier.testTag("browser_media_filter_selected_only"),
                )
            }
        }

        // Collapsible advanced filters (Size, Extension, Domain)
        AnimatedVisibility(visible = state.isMediaFiltersExpanded) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                tonalElevation = 1.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = MobantSpacing.md, vertical = 4.dp),
                shape = RoundedCornerShape(12.dp),
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(horizontal = MobantSpacing.sm, vertical = MobantSpacing.xs),
                ) {
                    Text(
                        text = "Dimensions",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(MobantSpacing.xs),
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                    ) {
                        BrowserMediaSizeFilter.entries.forEach { sizeOption ->
                            FilterChip(
                                selected = state.mediaSizeFilter == sizeOption,
                                onClick = { onSetSizeFilter(sizeOption) },
                                label = { Text(sizeOption.label) },
                                modifier = Modifier.testTag("browser_media_size_${sizeOption.name.lowercase(Locale.ROOT)}"),
                            )
                        }
                    }

                    if (extensionsWithCounts.size > 1) {
                        Text(
                            text = "Format",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(MobantSpacing.xs),
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                        ) {
                            FilterChip(
                                selected = state.mediaExtensionFilter == null,
                                onClick = { onSetExtensionFilter(null) },
                                label = { Text("Any") },
                            )
                            extensionsWithCounts.take(12).forEach { (ext, count) ->
                                val selected = state.mediaExtensionFilter.equals(ext, ignoreCase = true)
                                FilterChip(
                                    selected = selected,
                                    onClick = { onSetExtensionFilter(if (selected) null else ext) },
                                    label = { Text("${ext.uppercase(Locale.ROOT)} ($count)") },
                                )
                            }
                        }
                    }

                    if (hostsWithCounts.size > 1) {
                        Text(
                            text = "Domain",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(MobantSpacing.xs),
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                        ) {
                            FilterChip(
                                selected = state.mediaHostFilter == null,
                                onClick = { onSetHostFilter(null) },
                                label = { Text("All Hosts") },
                            )
                            hostsWithCounts.take(12).forEach { (host, count) ->
                                val selected = state.mediaHostFilter.equals(host, ignoreCase = true)
                                FilterChip(
                                    selected = selected,
                                    onClick = { onSetHostFilter(if (selected) null else host) },
                                    label = { Text("$host ($count)", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                )
                            }
                        }
                    }

                    if (state.hasAnyMediaFilter) {
                        Row(
                            horizontalArrangement = Arrangement.End,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            TextButton(
                                onClick = onClearFilters,
                                modifier = Modifier.testTag("browser_media_clear_filters_button"),
                            ) {
                                Icon(Icons.Filled.FilterAltOff, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Clear Filters")
                            }
                        }
                    }
                }
            }
        }

        // Actions & summary bar
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = MobantSpacing.md),
        ) {
            TextButton(onClick = onRescan, modifier = Modifier.testTag("browser_rescan_media_button")) {
                Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Scan")
            }
            if (filtered.isNotEmpty()) {
                TextButton(
                    onClick = onToggleSelectAll,
                    modifier = Modifier.testTag("browser_media_select_all_button"),
                ) {
                    Text(
                        if (filtered.all { it.url in state.selectedMediaUrls }) {
                            "Deselect"
                        } else {
                            "Select All"
                        },
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            if (state.selectedMediaUrls.isNotEmpty()) {
                Button(
                    onClick = onDownloadSelected,
                    modifier = Modifier.testTag("browser_download_selected_button"),
                ) {
                    Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Get (${state.selectedMediaUrls.size})")
                }
            } else if (state.mediaCandidates.isNotEmpty()) {
                val summary = buildString {
                    if (filtered.size != state.mediaCandidates.size) {
                        append("${filtered.size} / ${state.mediaCandidates.size}")
                    } else {
                        append("${state.mediaCandidates.size} items")
                    }
                    if (state.mediaSort != BrowserMediaSort.DOM_ORDER) {
                        append(" • ${state.mediaSort.label}")
                    }
                }
                Text(
                    text = summary,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        when {
            state.isScanningMedia -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator()
                        Spacer(Modifier.height(MobantSpacing.sm))
                        Text("Scanning page for media…", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            state.mediaCandidates.isEmpty() -> {
                EmptyPanelMessage(
                    icon = Icons.Filled.PermMedia,
                    title = "No media listed",
                    subtitle = "Tap Scan to list images, video, audio, and downloadable links on the current webpage.",
                )
            }
            filtered.isEmpty() -> {
                EmptyPanelMessage(
                    icon = Icons.Filled.FilterAltOff,
                    title = "No matching media",
                    subtitle = "Try broadening your search, size, format, or domain filters.",
                    actionLabel = "Clear Filters",
                    onAction = onClearFilters,
                )
            }
            else -> {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("browser_media_list"),
                    verticalArrangement = Arrangement.spacedBy(MobantSpacing.xs),
                ) {
                    items(filtered, key = { it.url }) { candidate ->
                        MediaCandidateCard(
                            candidate = candidate,
                            selected = candidate.url in state.selectedMediaUrls,
                            onToggleSelect = { onToggleSelect(candidate.url) },
                            onDownloadSingle = { onDownloadSingle(candidate) },
                            onCopyUrl = { onCopyText(candidate.url, "URL copied to clipboard.") },
                            onCopyLabelAndUrl = {
                                onCopyText("${candidate.label}\n${candidate.url}", "Name and URL copied.")
                            },
                            onOpenInNewTab = { onOpenUrlInNewTab(candidate.url) },
                        )
                    }
                    item { Spacer(Modifier.height(MobantSpacing.lg)) }
                }
            }
        }
    }
}

@Composable
private fun MediaCandidateCard(
    candidate: BrowserMediaCandidate,
    selected: Boolean,
    onToggleSelect: () -> Unit,
    onDownloadSingle: () -> Unit,
    onCopyUrl: () -> Unit,
    onCopyLabelAndUrl: () -> Unit,
    onOpenInNewTab: () -> Unit,
) {
    var itemMenuExpanded by remember { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        } else {
            MaterialTheme.colorScheme.surface
        },
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MobantSpacing.md)
            .clickable(onClick = onToggleSelect),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 2.dp, top = MobantSpacing.xs, bottom = MobantSpacing.xs, end = 0.dp),
        ) {
            Checkbox(
                checked = selected,
                onCheckedChange = { onToggleSelect() },
            )
            if (candidate.kind == BrowserMediaKind.IMAGE) {
                AsyncImage(
                    model = candidate.url,
                    contentDescription = candidate.label,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(8.dp)),
                )
            } else {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    modifier = Modifier.size(44.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = when (candidate.kind) {
                                BrowserMediaKind.VIDEO -> Icons.Filled.VideoFile
                                BrowserMediaKind.AUDIO -> Icons.Filled.AudioFile
                                else -> Icons.Filled.InsertDriveFile
                            },
                            contentDescription = null,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            }
            Spacer(Modifier.width(MobantSpacing.sm))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = candidate.label,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val extLabel = remember(candidate.url) {
                    BrowserUrlAndMediaUtils.extractExtension(candidate.url).uppercase(Locale.ROOT)
                }
                val dimLabel = if (candidate.widthPx > 0 && candidate.heightPx > 0) {
                    " • ${candidate.widthPx}×${candidate.heightPx}"
                } else {
                    ""
                }
                val extPart = if (extLabel.isNotEmpty()) " • $extLabel" else ""
                Text(
                    text = "${candidate.kind.label}$extPart$dimLabel • ${BrowserUrlAndMediaUtils.displayHostFor(candidate.url)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = onDownloadSingle) {
                Icon(
                    imageVector = Icons.Filled.Download,
                    contentDescription = "Download ${candidate.label}",
                    modifier = Modifier.size(19.dp),
                )
            }
            Box {
                IconButton(
                    onClick = { itemMenuExpanded = true },
                    modifier = Modifier.testTag("browser_media_item_menu_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.MoreVert,
                        contentDescription = "More options for ${candidate.label}",
                        modifier = Modifier.size(19.dp),
                    )
                }
                DropdownMenu(
                    expanded = itemMenuExpanded,
                    onDismissRequest = { itemMenuExpanded = false },
                ) {
                    DropdownMenuItem(
                        text = { Text("Copy URL") },
                        leadingIcon = { Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        onClick = {
                            itemMenuExpanded = false
                            onCopyUrl()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Copy Name & URL") },
                        leadingIcon = { Icon(Icons.Filled.InsertDriveFile, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        onClick = {
                            itemMenuExpanded = false
                            onCopyLabelAndUrl()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Open in New Tab") },
                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        onClick = {
                            itemMenuExpanded = false
                            onOpenInNewTab()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Download") },
                        leadingIcon = { Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        onClick = {
                            itemMenuExpanded = false
                            onDownloadSingle()
                        },
                    )
                }
            }
        }
    }
}
