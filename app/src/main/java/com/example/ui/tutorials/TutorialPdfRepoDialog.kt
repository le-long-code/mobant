package com.example.ui.tutorials

import android.text.format.Formatter
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.IosShare
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SyncProblem
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.export.PdfRepoEntry
import com.example.data.export.RepoSyncStatus
import com.example.data.local.PinnedFolderEntity
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusSuccess
import com.example.ui.theme.StatusWarning
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class RepoFilter(val label: String) {
    ALL("All"),
    ROUND_TRIP("Round-Trip"),
    OUT_OF_SYNC("Out of Sync"),
    EXTERNAL("External"),
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TutorialPdfRepoDialog(
    entries: List<PdfRepoEntry>,
    pinnedFolders: List<PinnedFolderEntity>,
    selectedFolderUri: String?,
    isScanning: Boolean,
    scanError: String?,
    onSelectFolder: (String?) -> Unit,
    onRefresh: () -> Unit,
    onPickExternalPdf: () -> Unit,
    onInspectEntry: (PdfRepoEntry) -> Unit,
    onExportMatchedProject: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var activeFilter by remember { mutableStateOf(RepoFilter.ALL) }

    val filteredEntries = remember(entries, activeFilter) {
        when (activeFilter) {
            RepoFilter.ALL -> entries
            RepoFilter.ROUND_TRIP -> entries.filter { it.header != null }
            RepoFilter.OUT_OF_SYNC -> entries.filter {
                it.syncStatus == RepoSyncStatus.LOCAL_CHANGES ||
                    it.syncStatus == RepoSyncStatus.PDF_NEWER ||
                    it.syncStatus == RepoSyncStatus.DIVERGED
            }
            RepoFilter.EXTERNAL -> entries.filter { it.header == null }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Tutorial PDF Repo")
                    Text(
                        text = "Lossless round-trip packages & external PDFs",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(
                    onClick = onRefresh,
                    enabled = !isScanning,
                    modifier = Modifier.testTag("repo_refresh_button"),
                ) {
                    Icon(Icons.Filled.Refresh, contentDescription = "Refresh PDF repo")
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("tutorial_pdf_repo_dialog"),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // Folder source switcher (Workspace /tutorials + mounted SAF folders)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilterChip(
                        selected = selectedFolderUri == null,
                        onClick = { onSelectFolder(null) },
                        label = { Text("Workspace") },
                        leadingIcon = {
                            Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                        },
                        modifier = Modifier.testTag("repo_source_workspace_chip"),
                    )
                    pinnedFolders.forEach { folder ->
                        FilterChip(
                            selected = selectedFolderUri == folder.treeUri,
                            onClick = { onSelectFolder(folder.treeUri) },
                            label = { Text(folder.displayName, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            modifier = Modifier.testTag("repo_source_saf_${folder.displayName}"),
                        )
                    }
                }

                // Filter chips
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    RepoFilter.entries.forEach { filter ->
                        FilterChip(
                            selected = activeFilter == filter,
                            onClick = { activeFilter = filter },
                            label = { Text(filter.label) },
                            modifier = Modifier.testTag("repo_filter_${filter.name}"),
                        )
                    }
                }

                if (isScanning) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }

                if (scanError != null) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                Icons.Filled.SyncProblem,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = scanError,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }

                if (!isScanning && filteredEntries.isEmpty() && scanError == null) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                Icons.Filled.PictureAsPdf,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(36.dp),
                            )
                            Text(
                                text = if (entries.isEmpty()) "No PDFs Found Here" else "No Matches for Filter",
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Text(
                                text = if (entries.isEmpty()) {
                                    "Export a tutorial with Embed Repo Data ON to store it here, or pick any PDF from your device. Mount a Drive/USB/Git folder in File Manager to sync externally."
                                } else {
                                    "Switch filters or refresh to inspect other tutorial PDFs."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(320.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(filteredEntries, key = { it.id }) { entry ->
                            RepoEntryCard(
                                entry = entry,
                                sizeLabel = Formatter.formatShortFileSize(context, entry.sizeBytes),
                                onInspect = { onInspectEntry(entry) },
                                onExportMatched = { projectId -> onExportMatchedProject(projectId) },
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onPickExternalPdf,
                modifier = Modifier.testTag("repo_pick_pdf_button"),
            ) {
                Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Pick PDF")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RepoEntryCard(
    entry: PdfRepoEntry,
    sizeLabel: String,
    onInspect: () -> Unit,
    onExportMatched: (Long) -> Unit,
) {
    val isRepoPdf = entry.header != null
    val statusColor = when (entry.syncStatus) {
        RepoSyncStatus.IN_SYNC -> StatusSuccess
        RepoSyncStatus.LOCAL_CHANGES, RepoSyncStatus.PDF_NEWER -> StatusWarning
        RepoSyncStatus.DIVERGED -> StatusError
        RepoSyncStatus.NOT_IMPORTED -> MaterialTheme.colorScheme.primary
        RepoSyncStatus.EXTERNAL -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val dateLabel = remember(entry.lastModifiedMs) {
        if (entry.lastModifiedMs > 0L) {
            SimpleDateFormat("MMM d, HH:mm", Locale.US).format(Date(entry.lastModifiedMs))
        } else ""
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("repo_entry_card_${entry.id}"),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (isRepoPdf) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    },
                    modifier = Modifier.size(40.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Icon(
                            imageVector = if (isRepoPdf) Icons.Filled.Verified else Icons.Filled.PictureAsPdf,
                            contentDescription = if (isRepoPdf) "Round-trip repo PDF" else "External PDF",
                            tint = if (isRepoPdf) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = entry.header?.title?.takeIf { it.isNotBlank() } ?: entry.displayName,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = buildString {
                            append(entry.displayName)
                            append(" • ")
                            append(entry.locationLabel)
                            append(" • ")
                            append(sizeLabel)
                            if (dateLabel.isNotBlank()) {
                                append(" • ")
                                append(dateLabel)
                            }
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = statusColor.copy(alpha = 0.16f),
                        ) {
                            Text(
                                text = entry.syncStatus.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = statusColor,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                        entry.header?.let { h ->
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                            ) {
                                Text(
                                    text = "v${h.revision} • ${h.slideCount} slides",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                        }
                        if (entry.matchedProjectTitle != null && entry.localRevision != null) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                            ) {
                                Text(
                                    text = "Local v${entry.localRevision}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilledTonalButton(
                    onClick = onInspect,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("repo_entry_import_${entry.id}"),
                ) {
                    Icon(
                        imageVector = if (entry.syncStatus == RepoSyncStatus.IN_SYNC) {
                            Icons.Filled.CloudDone
                        } else {
                            Icons.Filled.Download
                        },
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        when {
                            entry.matchedProjectId != null && entry.syncStatus == RepoSyncStatus.IN_SYNC -> "Inspect"
                            entry.matchedProjectId != null -> "Re-sync"
                            isRepoPdf -> "Import"
                            else -> "Extract"
                        },
                        maxLines = 1,
                    )
                }

                val matchedProjectId = entry.matchedProjectId
                val canExportUpdate = matchedProjectId != null &&
                    (entry.syncStatus == RepoSyncStatus.LOCAL_CHANGES || entry.syncStatus == RepoSyncStatus.DIVERGED)
                if (canExportUpdate) {
                    OutlinedButton(
                        onClick = { onExportMatched(matchedProjectId) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("repo_entry_export_${entry.id}"),
                    ) {
                        Icon(Icons.Filled.IosShare, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Export Update", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}
