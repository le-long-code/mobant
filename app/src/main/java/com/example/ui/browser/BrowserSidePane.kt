package com.example.ui.browser

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.LocalMobantExtendedColors
import com.example.core.designsystem.MobantSpacing
import com.example.data.browser.AutoActionType
import com.example.data.browser.BrowserDownloadEngine
import com.example.data.browser.BrowserMediaCandidate
import com.example.data.browser.BrowserMediaKind
import com.example.data.browser.BrowserMediaSizeFilter
import com.example.data.browser.BrowserMediaSort
import com.example.data.browser.BrowserMediaSource
import com.example.data.browser.BrowserTiledImageGroup
import com.example.data.browser.BrowserUrlAndMediaUtils
import com.example.data.local.BrowserBookmarkEntity
import com.example.data.local.BrowserDownloadEntity

@Composable
fun BrowserInspectorPanel(
    state: BrowserUiState,
    onSelectTab: (BrowserSideTab) -> Unit,
    onClose: () -> Unit,
    onRescanMedia: () -> Unit,
    onToggleLiveMonitor: () -> Unit,
    onToggleAutoTileScan: () -> Unit,
    onToggleTileAxisOrder: (String) -> Unit,
    onOpenTileComposerForGroup: (BrowserTiledImageGroup) -> Unit,
    onOpenMediaTileComposer: () -> Unit,
    onOpenDomTileComposer: () -> Unit,
    onStitchTiledImage: (BrowserTiledImageGroup) -> Unit,
    onCancelTileStitch: (String) -> Unit,
    onRemoveTileGroup: (String) -> Unit,
    onToggleDomPickMode: () -> Unit,
    onAutoFindDomTileContainer: () -> Unit,
    onSelectDomParent: () -> Unit,
    onSelectDomChild: (Int) -> Unit,
    onRefreshDomComposition: () -> Unit,
    onClearDomSelection: () -> Unit,
    onStitchDomComposition: () -> Unit,
    onCancelDomStitch: () -> Unit,
    onCaptureDomNodeRender: () -> Unit,
    onClearMediaList: () -> Unit,
    onSetMediaFilter: (BrowserMediaKind?) -> Unit,
    onMediaSearchQueryChange: (String) -> Unit,
    onSetMediaSort: (BrowserMediaSort) -> Unit,
    onSetMediaSizeFilter: (BrowserMediaSizeFilter) -> Unit,
    onSetMediaHostFilter: (String?) -> Unit,
    onSetMediaExtensionFilter: (String?) -> Unit,
    onSetMediaSourceFilter: (BrowserMediaSource?) -> Unit,
    onToggleHideStreamSegments: () -> Unit,
    onToggleMediaSelectedOnly: () -> Unit,
    onToggleMediaFiltersExpanded: () -> Unit,
    onClearMediaFilters: () -> Unit,
    onToggleMediaSelection: (String) -> Unit,
    onToggleSelectAllMedia: () -> Unit,
    onDownloadSelectedMedia: () -> Unit,
    onDownloadSingleMedia: (BrowserMediaCandidate) -> Unit,
    onProbeSingleMetadata: (BrowserMediaCandidate) -> Unit,
    onProbeBulkMetadata: () -> Unit,
    onCopyText: (text: String, notice: String) -> Unit,
    onOpenUrlInNewTab: (String) -> Unit,
    onOpenBookmark: (BrowserBookmarkEntity) -> Unit,
    onDeleteBookmark: (Long) -> Unit,
    onAddBookmark: () -> Unit,
    onCancelDownload: (Long) -> Unit,
    onRetryDownload: (BrowserDownloadEntity) -> Unit,
    onOpenDownloadArtifact: (BrowserDownloadEntity) -> Unit,
    onDeleteDownload: (Long) -> Unit,
    onClearCompletedDownloads: () -> Unit,
    onAutoRequestSnapshot: () -> Unit = {},
    onAutoRequestAudit: () -> Unit = {},
    onAutoRequestSomCapture: () -> Unit = {},
    onAutoRequestCaptureBaseline: () -> Unit = {},
    onAutoRequestDiffBaseline: () -> Unit = {},
    onAutoRequestOcrAudit: () -> Unit = {},
    onAutoHighlightRef: (String) -> Unit = {},
    onAutoQuickAction: (AutoActionType, String, String) -> Unit = { _, _, _ -> },
    onAutoAddStep: (AutoActionType, String, String) -> Unit = { _, _, _ -> },
    onAutoRemoveStep: (String) -> Unit = {},
    onAutoClearSteps: () -> Unit = {},
    onAutoResetStepStatuses: () -> Unit = {},
    onAutoRunAllSteps: () -> Unit = {},
    onAutoRunSingleStep: (String) -> Unit = {},
    onAutoStopFlow: () -> Unit = {},
    onAutoApprovePendingStep: () -> Unit = {},
    onAutoCancelPendingStep: () -> Unit = {},
    onAutoToggleSafeMode: () -> Unit = {},
    onAutoExportTrace: () -> Unit = {},
    onAutoClearLogs: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = 1.dp,
        modifier = modifier.fillMaxSize(),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = MobantSpacing.md, end = MobantSpacing.xs, top = MobantSpacing.xs),
            ) {
                Text(
                    text = "Browser Inspector",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.testTag("browser_panel_close_button"),
                ) {
                    Icon(Icons.Filled.Close, contentDescription = "Close inspector panel")
                }
            }

            PrimaryScrollableTabRow(
                selectedTabIndex = state.activeSideTab.ordinal,
                edgePadding = MobantSpacing.sm,
            ) {
                BrowserSideTab.entries.forEach { tab ->
                    val count = when (tab) {
                        BrowserSideTab.MEDIA -> state.mediaCandidates.size + state.tiledImageGroups.size
                        BrowserSideTab.DOM -> state.domComposition?.tiles?.size ?: 0
                        BrowserSideTab.AUTO -> state.autoSnapshot?.elements?.size ?: 0
                        BrowserSideTab.BOOKMARKS -> state.bookmarks.size
                        BrowserSideTab.DOWNLOADS -> state.downloads.size
                    }
                    Tab(
                        selected = state.activeSideTab == tab,
                        onClick = { onSelectTab(tab) },
                        text = {
                            Text(
                                text = if (count > 0) "${tab.label} ($count)" else tab.label,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        modifier = Modifier.testTag("browser_panel_tab_${tab.name.lowercase()}"),
                    )
                }
            }

            HorizontalDivider()

            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when (state.activeSideTab) {
                    BrowserSideTab.MEDIA -> MediaScannerTabContent(
                        state = state,
                        onRescan = onRescanMedia,
                        onToggleLiveMonitor = onToggleLiveMonitor,
                        onToggleAutoTileScan = onToggleAutoTileScan,
                        onToggleTileAxisOrder = onToggleTileAxisOrder,
                        onOpenTileComposerForGroup = onOpenTileComposerForGroup,
                        onOpenMediaTileComposer = onOpenMediaTileComposer,
                        onStitchTiledImage = onStitchTiledImage,
                        onCancelTileStitch = onCancelTileStitch,
                        onRemoveTileGroup = onRemoveTileGroup,
                        onClearMediaList = onClearMediaList,
                        onSetFilter = onSetMediaFilter,
                        onSearchQueryChange = onMediaSearchQueryChange,
                        onSetSort = onSetMediaSort,
                        onSetSizeFilter = onSetMediaSizeFilter,
                        onSetHostFilter = onSetMediaHostFilter,
                        onSetExtensionFilter = onSetMediaExtensionFilter,
                        onSetSourceFilter = onSetMediaSourceFilter,
                        onToggleHideStreamSegments = onToggleHideStreamSegments,
                        onToggleSelectedOnly = onToggleMediaSelectedOnly,
                        onToggleFiltersExpanded = onToggleMediaFiltersExpanded,
                        onClearFilters = onClearMediaFilters,
                        onToggleSelect = onToggleMediaSelection,
                        onToggleSelectAll = onToggleSelectAllMedia,
                        onDownloadSelected = onDownloadSelectedMedia,
                        onDownloadSingle = onDownloadSingleMedia,
                        onProbeSingleMetadata = onProbeSingleMetadata,
                        onProbeBulkMetadata = onProbeBulkMetadata,
                        onCopyText = onCopyText,
                        onOpenUrlInNewTab = onOpenUrlInNewTab,
                    )
                    BrowserSideTab.DOM -> DomInspectorTabContent(
                        state = state,
                        onTogglePickMode = onToggleDomPickMode,
                        onAutoFindTileContainer = onAutoFindDomTileContainer,
                        onSelectParent = onSelectDomParent,
                        onSelectChild = onSelectDomChild,
                        onRefreshComposition = onRefreshDomComposition,
                        onClearSelection = onClearDomSelection,
                        onOpenComposer = onOpenDomTileComposer,
                        onStitchComposition = onStitchDomComposition,
                        onCancelStitch = onCancelDomStitch,
                        onCaptureNodeRender = onCaptureDomNodeRender,
                        onCopyText = onCopyText,
                    )
                    BrowserSideTab.AUTO -> AutomateTabContent(
                        state = state,
                        onRequestSnapshot = onAutoRequestSnapshot,
                        onRequestAudit = onAutoRequestAudit,
                        onRequestSomCapture = onAutoRequestSomCapture,
                        onRequestCaptureBaseline = onAutoRequestCaptureBaseline,
                        onRequestDiffBaseline = onAutoRequestDiffBaseline,
                        onRequestOcrAudit = onAutoRequestOcrAudit,
                        onHighlightRef = onAutoHighlightRef,
                        onQuickAction = onAutoQuickAction,
                        onAddStep = onAutoAddStep,
                        onRemoveStep = onAutoRemoveStep,
                        onClearSteps = onAutoClearSteps,
                        onResetStepStatuses = onAutoResetStepStatuses,
                        onRunAllSteps = onAutoRunAllSteps,
                        onRunSingleStep = onAutoRunSingleStep,
                        onStopFlow = onAutoStopFlow,
                        onApprovePendingStep = onAutoApprovePendingStep,
                        onCancelPendingStep = onAutoCancelPendingStep,
                        onToggleSafeMode = onAutoToggleSafeMode,
                        onExportTrace = onAutoExportTrace,
                        onClearLogs = onAutoClearLogs,
                        onCopyText = onCopyText,
                    )
                    BrowserSideTab.BOOKMARKS -> BookmarksTabContent(
                        bookmarks = state.bookmarks,
                        onOpen = onOpenBookmark,
                        onDelete = onDeleteBookmark,
                        onAddCurrent = onAddBookmark,
                    )
                    BrowserSideTab.DOWNLOADS -> DownloadsTabContent(
                        downloads = state.downloads,
                        progressMap = state.downloadProgress,
                        onCancel = onCancelDownload,
                        onRetry = onRetryDownload,
                        onOpenArtifact = onOpenDownloadArtifact,
                        onDelete = onDeleteDownload,
                        onClearCompleted = onClearCompletedDownloads,
                    )
                }
            }
        }
    }
}


@Composable
private fun BookmarksTabContent(
    bookmarks: List<BrowserBookmarkEntity>,
    onOpen: (BrowserBookmarkEntity) -> Unit,
    onDelete: (Long) -> Unit,
    onAddCurrent: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = MobantSpacing.md, vertical = MobantSpacing.xs),
        ) {
            Text(
                text = "Saved Bookmarks",
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onAddCurrent, modifier = Modifier.testTag("browser_add_bookmark_button")) {
                Icon(Icons.Filled.Bookmark, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Save Page")
            }
        }

        if (bookmarks.isEmpty()) {
            EmptyPanelMessage(
                icon = Icons.Filled.Bookmark,
                title = "No bookmarks yet",
                subtitle = "Save docs, dashboards, and reference pages here for quick access.",
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(MobantSpacing.xs),
            ) {
                items(bookmarks, key = { it.id }) { bm ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = MobantSpacing.md)
                            .clickable { onOpen(bm) },
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(start = MobantSpacing.md, top = MobantSpacing.sm, bottom = MobantSpacing.sm, end = 4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Bookmark,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(MobantSpacing.sm))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = bm.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = bm.url,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            IconButton(onClick = { onDelete(bm.id) }) {
                                Icon(
                                    imageVector = Icons.Filled.Delete,
                                    contentDescription = "Delete bookmark",
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
                item { Spacer(Modifier.height(MobantSpacing.lg)) }
            }
        }
    }
}

@Composable
private fun DownloadsTabContent(
    downloads: List<BrowserDownloadEntity>,
    progressMap: Map<Long, BrowserDownloadProgress>,
    onCancel: (Long) -> Unit,
    onRetry: (BrowserDownloadEntity) -> Unit,
    onOpenArtifact: (BrowserDownloadEntity) -> Unit,
    onDelete: (Long) -> Unit,
    onClearCompleted: () -> Unit,
) {
    val extended = LocalMobantExtendedColors.current
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = MobantSpacing.md, vertical = MobantSpacing.xs),
        ) {
            Text(
                text = "Saved to /imports/downloads",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            if (downloads.any { it.status != BrowserDownloadEngine.STATUS_DOWNLOADING }) {
                TextButton(onClick = onClearCompleted) {
                    Text("Clear Finished")
                }
            }
        }

        if (downloads.isEmpty()) {
            EmptyPanelMessage(
                icon = Icons.Filled.Download,
                title = "No downloads yet",
                subtitle = "Long-press images/links or tap Find Media to save assets directly into your MOBANT Workspace.",
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(MobantSpacing.xs),
            ) {
                items(downloads, key = { it.id }) { item ->
                    val progress = progressMap[item.id]
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = MobantSpacing.md),
                    ) {
                        Column(
                            modifier = Modifier.padding(MobantSpacing.sm),
                            verticalArrangement = Arrangement.spacedBy(MobantSpacing.xs),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = when (item.status) {
                                        BrowserDownloadEngine.STATUS_COMPLETED -> Icons.Filled.CheckCircle
                                        BrowserDownloadEngine.STATUS_FAILED -> Icons.Filled.ErrorOutline
                                        BrowserDownloadEngine.STATUS_CANCELLED -> Icons.Filled.Cancel
                                        else -> Icons.Filled.Image
                                    },
                                    contentDescription = null,
                                    tint = when (item.status) {
                                        BrowserDownloadEngine.STATUS_COMPLETED -> extended.success
                                        BrowserDownloadEngine.STATUS_FAILED -> extended.error
                                        else -> MaterialTheme.colorScheme.primary
                                    },
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(MobantSpacing.sm))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.fileName,
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    val meta = when (item.status) {
                                        BrowserDownloadEngine.STATUS_COMPLETED ->
                                            "${BrowserUrlAndMediaUtils.formatFileSize(item.sizeBytes)} • ${item.mimeType}"
                                        BrowserDownloadEngine.STATUS_DOWNLOADING ->
                                            if (progress != null) {
                                                val totalLabel = if (progress.totalBytes > 0) {
                                                    " / ${BrowserUrlAndMediaUtils.formatFileSize(progress.totalBytes)}"
                                                } else {
                                                    ""
                                                }
                                                "Downloading ${BrowserUrlAndMediaUtils.formatFileSize(progress.downloadedBytes)}$totalLabel"
                                            } else {
                                                "Starting download…"
                                            }
                                        else -> item.errorMessage.ifBlank { item.status }
                                    }
                                    Text(
                                        text = meta,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                when (item.status) {
                                    BrowserDownloadEngine.STATUS_DOWNLOADING -> {
                                        IconButton(onClick = { onCancel(item.id) }) {
                                            Icon(Icons.Filled.Close, contentDescription = "Cancel download", modifier = Modifier.size(18.dp))
                                        }
                                    }
                                    BrowserDownloadEngine.STATUS_COMPLETED -> {
                                        if (item.artifactId != null) {
                                            IconButton(onClick = { onOpenArtifact(item) }) {
                                                Icon(Icons.Filled.FolderOpen, contentDescription = "Open file", modifier = Modifier.size(18.dp))
                                            }
                                        }
                                    }
                                    else -> {
                                        IconButton(onClick = { onRetry(item) }) {
                                            Icon(Icons.Filled.Refresh, contentDescription = "Retry download", modifier = Modifier.size(18.dp))
                                        }
                                    }
                                }
                                if (item.status != BrowserDownloadEngine.STATUS_DOWNLOADING) {
                                    IconButton(onClick = { onDelete(item.id) }) {
                                        Icon(Icons.Filled.Delete, contentDescription = "Remove record", modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                            if (item.status == BrowserDownloadEngine.STATUS_DOWNLOADING) {
                                if (progress != null && progress.totalBytes > 0L) {
                                    LinearProgressIndicator(
                                        progress = { (progress.downloadedBytes.toFloat() / progress.totalBytes.toFloat()).coerceIn(0f, 1f) },
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                } else {
                                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                }
                            }
                        }
                    }
                }
                item { Spacer(Modifier.height(MobantSpacing.lg)) }
            }
        }
    }
}

@Composable
internal fun EmptyPanelMessage(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier
            .fillMaxSize()
            .padding(MobantSpacing.xl),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
            modifier = Modifier.size(40.dp),
        )
        Spacer(Modifier.height(MobantSpacing.sm))
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
        )
        Spacer(Modifier.height(MobantSpacing.xs))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(MobantSpacing.sm))
            TextButton(onClick = onAction) {
                Text(actionLabel)
            }
        }
    }
}
