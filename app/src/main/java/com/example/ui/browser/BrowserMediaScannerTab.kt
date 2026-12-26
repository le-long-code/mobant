package com.example.ui.browser

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DashboardCustomize
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FilterAltOff
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.PermMedia
import androidx.compose.material.icons.filled.RadioButtonChecked
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.MobantPillShape
import com.example.core.designsystem.MobantSpacing
import com.example.data.browser.BrowserMediaCandidate
import com.example.data.browser.BrowserMediaKind
import com.example.data.browser.BrowserMediaSizeFilter
import com.example.data.browser.BrowserMediaSort
import com.example.data.browser.BrowserMediaSource
import com.example.data.browser.BrowserTiledImageGroup
import com.example.data.browser.BrowserTiledImageUtils
import com.example.data.browser.BrowserUrlAndMediaUtils
import java.util.Locale

@Composable
internal fun MediaScannerTabContent(
    state: BrowserUiState,
    onRescan: () -> Unit,
    onToggleLiveMonitor: () -> Unit,
    onToggleAutoTileScan: () -> Unit,
    onToggleTileAxisOrder: (String) -> Unit,
    onOpenTileComposerForGroup: (BrowserTiledImageGroup) -> Unit,
    onOpenMediaTileComposer: () -> Unit,
    onStitchTiledImage: (BrowserTiledImageGroup) -> Unit,
    onCancelTileStitch: (String) -> Unit,
    onRemoveTileGroup: (String) -> Unit,
    onClearMediaList: () -> Unit,
    onSetFilter: (BrowserMediaKind?) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onSetSort: (BrowserMediaSort) -> Unit,
    onSetSizeFilter: (BrowserMediaSizeFilter) -> Unit,
    onSetHostFilter: (String?) -> Unit,
    onSetExtensionFilter: (String?) -> Unit,
    onSetSourceFilter: (BrowserMediaSource?) -> Unit,
    onToggleHideStreamSegments: () -> Unit,
    onToggleSelectedOnly: () -> Unit,
    onToggleFiltersExpanded: () -> Unit,
    onClearFilters: () -> Unit,
    onToggleSelect: (String) -> Unit,
    onToggleSelectAll: () -> Unit,
    onDownloadSelected: () -> Unit,
    onDownloadSingle: (BrowserMediaCandidate) -> Unit,
    onProbeSingleMetadata: (BrowserMediaCandidate) -> Unit,
    onProbeBulkMetadata: () -> Unit,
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
        state.mediaSourceFilter,
        state.hideStreamSegments,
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
    val segmentCount = remember(state.mediaCandidates) { state.streamSegmentCount }
    val liveCount = remember(state.mediaCandidates) { state.liveMediaCount }

    var sortMenuExpanded by remember { mutableStateOf(false) }
    var copyMenuExpanded by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize()) {
        // Search, Sort, Filter Toggle, and Bulk Copy / Probe toolbar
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
                        contentDescription = "Copy URLs and inspect menu",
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
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = {
                            Text(
                                if (selectedCandidates.isNotEmpty()) {
                                    "Check Info: Selected (${selectedCandidates.size})"
                                } else {
                                    "Check Info: Visible (up to 25)"
                                },
                            )
                        },
                        leadingIcon = { Icon(Icons.Filled.Info, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        enabled = filtered.isNotEmpty() && !state.isProbingMetadata,
                        onClick = {
                            copyMenuExpanded = false
                            onProbeBulkMetadata()
                        },
                        modifier = Modifier.testTag("browser_media_probe_bulk_menu_item"),
                    )
                    DropdownMenuItem(
                        text = { Text("Compose Grid from Selected (${selectedCandidates.count { it.kind == BrowserMediaKind.IMAGE }})") },
                        leadingIcon = { Icon(Icons.Filled.DashboardCustomize, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        enabled = selectedCandidates.count { it.kind == BrowserMediaKind.IMAGE } >= 2,
                        onClick = {
                            copyMenuExpanded = false
                            onOpenMediaTileComposer()
                        },
                        modifier = Modifier.testTag("browser_media_compose_selected_menu_item"),
                    )
                }
            }
        }

        // Kind & live status filter chips row
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MobantSpacing.xs),
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = MobantSpacing.md, vertical = 2.dp),
        ) {
            FilterChip(
                selected = state.isLiveMediaMonitorEnabled,
                onClick = onToggleLiveMonitor,
                leadingIcon = {
                    Icon(
                        imageVector = if (state.isLiveMediaMonitorEnabled) {
                            Icons.Filled.RadioButtonChecked
                        } else {
                            Icons.Filled.RadioButtonUnchecked
                        },
                        contentDescription = null,
                        tint = if (state.isLiveMediaMonitorEnabled) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(16.dp),
                    )
                },
                label = {
                    Text(
                        if (state.isLiveMediaMonitorEnabled) "Live ON" else "Live",
                    )
                },
                modifier = Modifier.testTag("browser_media_live_toggle_chip"),
            )
            FilterChip(
                selected = state.isAutoTileScanEnabled,
                onClick = onToggleAutoTileScan,
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Filled.GridView,
                        contentDescription = null,
                        tint = if (state.isAutoTileScanEnabled) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(16.dp),
                    )
                },
                label = {
                    Text(
                        when {
                            state.tiledImageGroups.isNotEmpty() -> "Tiles (${state.tiledImageGroups.size})"
                            state.isAutoTileScanEnabled -> "Auto Tiles"
                            else -> "Tiles Off"
                        },
                    )
                },
                modifier = Modifier.testTag("browser_media_auto_tiles_chip"),
            )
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
            if (segmentCount > 0) {
                FilterChip(
                    selected = state.hideStreamSegments,
                    onClick = onToggleHideStreamSegments,
                    label = { Text("Hide Seg ($segmentCount)") },
                    modifier = Modifier.testTag("browser_media_hide_segments_chip"),
                )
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

        // Collapsible advanced filters (Source, Size, Extension, Domain)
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
                    if (liveCount > 0 || state.isLiveMediaMonitorEnabled) {
                        Text(
                            text = "Source",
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
                                selected = state.mediaSourceFilter == null,
                                onClick = { onSetSourceFilter(null) },
                                label = { Text("All") },
                            )
                            BrowserMediaSource.entries.forEach { src ->
                                FilterChip(
                                    selected = state.mediaSourceFilter == src,
                                    onClick = { onSetSourceFilter(if (state.mediaSourceFilter == src) null else src) },
                                    label = { Text(src.label) },
                                    modifier = Modifier.testTag("browser_media_source_${src.name.lowercase(Locale.ROOT)}"),
                                )
                            }
                        }
                    }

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
                .padding(start = MobantSpacing.sm, end = MobantSpacing.xs),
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
            if ((state.mediaCandidates.isNotEmpty() || state.tiledImageGroups.isNotEmpty()) && state.selectedMediaUrls.isEmpty()) {
                IconButton(
                    onClick = onClearMediaList,
                    modifier = Modifier.testTag("browser_media_clear_list_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.DeleteSweep,
                        contentDescription = "Clear scanned media list",
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            if (state.isProbingMetadata) {
                CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
            }
            if (state.selectedMediaUrls.isNotEmpty()) {
                Button(
                    onClick = onDownloadSelected,
                    modifier = Modifier.testTag("browser_download_selected_button"),
                ) {
                    Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Get (${state.selectedMediaUrls.size})")
                }
            } else if (state.mediaCandidates.isNotEmpty() || state.tiledImageGroups.isNotEmpty()) {
                val summary = buildString {
                    if (state.tiledImageGroups.isNotEmpty()) {
                        append("${state.tiledImageGroups.size} tiled")
                        if (state.mediaCandidates.isNotEmpty()) append(" • ")
                    }
                    if (state.mediaCandidates.isNotEmpty()) {
                        if (filtered.size != state.mediaCandidates.size) {
                            append("${filtered.size}/${state.mediaCandidates.size}")
                        } else {
                            append("${state.mediaCandidates.size} items")
                        }
                    }
                    if (liveCount > 0) {
                        append(" • $liveCount live")
                    }
                }
                Text(
                    text = summary,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(end = MobantSpacing.sm),
                )
            }
        }

        when {
            state.isScanningMedia && state.mediaCandidates.isEmpty() && state.tiledImageGroups.isEmpty() -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator()
                        Spacer(Modifier.height(MobantSpacing.sm))
                        Text("Scanning page for media…", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            state.mediaCandidates.isEmpty() && state.tiledImageGroups.isEmpty() -> {
                EmptyPanelMessage(
                    icon = Icons.Filled.PermMedia,
                    title = if (state.isLiveMediaMonitorEnabled) "Listening for media…" else "No media listed",
                    subtitle = if (state.isLiveMediaMonitorEnabled) {
                        "Scroll or play media on the page to capture dynamically loaded images, streams, and tiled images live."
                    } else {
                        "Tap Scan for loaded media. Auto Tiles is ready to group 700×700 tiled images as you browse."
                    },
                )
            }
            filtered.isEmpty() && state.tiledImageGroups.isEmpty() -> {
                EmptyPanelMessage(
                    icon = Icons.Filled.FilterAltOff,
                    title = "No matching media",
                    subtitle = "Try broadening your search, source, size, format, or domain filters.",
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
                    if (state.tiledImageGroups.isNotEmpty()) {
                        item(key = "tiled_images_header") {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = MobantSpacing.md, vertical = 4.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.GridView,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = "Tiled Images (${state.tiledImageGroups.size})",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                        items(state.tiledImageGroups, key = { "tile_group_${it.groupId}" }) { group ->
                            TiledImageGroupCard(
                                group = group,
                                stitchProgress = state.tileStitchProgress[group.groupId],
                                onToggleAxisOrder = { onToggleTileAxisOrder(group.groupId) },
                                onOpenComposer = { onOpenTileComposerForGroup(group) },
                                onStitchAndSave = { onStitchTiledImage(group) },
                                onCancelStitch = { onCancelTileStitch(group.groupId) },
                                onCopyTileUrls = {
                                    val payload = BrowserTiledImageUtils.formatUrlsForCopy(group)
                                    onCopyText(payload, "Copied ${group.tiles.size} tile URL(s).")
                                },
                                onRemoveGroup = { onRemoveTileGroup(group.groupId) },
                            )
                        }
                        if (filtered.isNotEmpty()) {
                            item(key = "tiled_images_divider") {
                                HorizontalDivider(
                                    modifier = Modifier.padding(
                                        horizontal = MobantSpacing.md,
                                        vertical = MobantSpacing.xs,
                                    ),
                                )
                            }
                        }
                    }
                    items(filtered, key = { it.url }) { candidate ->
                        MediaCandidateCard(
                            candidate = candidate,
                            selected = candidate.url in state.selectedMediaUrls,
                            isProbing = candidate.url in state.probingMediaUrls,
                            onToggleSelect = { onToggleSelect(candidate.url) },
                            onDownloadSingle = { onDownloadSingle(candidate) },
                            onProbeMetadata = { onProbeSingleMetadata(candidate) },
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
