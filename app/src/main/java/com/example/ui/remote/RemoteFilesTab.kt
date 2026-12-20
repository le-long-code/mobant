package com.example.ui.remote

import android.text.format.Formatter
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.RemoteServerEntity
import com.example.data.local.WorkspaceArtifactEntity
import com.example.data.remote.RemoteFileEntry
import com.example.data.remote.RemoteValidationAndSecurity
import com.example.data.storage.WorkspaceStorageEngine
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.StatusError

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RemoteFilesTab(
    server: RemoteServerEntity,
    state: RemoteServersUiState,
    workspaceFolders: List<String>,
    workspaceArtifacts: List<WorkspaceArtifactEntity>,
    onBrowse: (String) -> Unit,
    onCreateFolder: (String) -> Unit,
    onRenameEntry: (RemoteFileEntry, String) -> Unit,
    onDeleteEntry: (RemoteFileEntry) -> Unit,
    onDownloadEntry: (RemoteFileEntry) -> Unit,
    onUploadArtifact: (WorkspaceArtifactEntity) -> Unit,
    onSelectLocalFolder: (String) -> Unit,
    onCancelTransfer: () -> Unit,
    onOpenDownloadedArtifact: (Long, String, String?) -> Unit,
    onDismissDownloadedBanner: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showNewFolderDialog by remember { mutableStateOf(false) }
    var entryToRename by remember { mutableStateOf<RemoteFileEntry?>(null) }
    var entryToDelete by remember { mutableStateOf<RemoteFileEntry?>(null) }
    var showLocalUploadPicker by remember { mutableStateOf(false) }

    Column(modifier = modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // Active transfer progress bar
        AnimatedVisibility(visible = state.transferProgress != null) {
            state.transferProgress?.let { progress ->
                val context = LocalContext.current
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                "${progress.label}: ${progress.fileName}",
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            LinearProgressIndicator(
                                progress = { progress.fraction },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Text(
                                "${Formatter.formatShortFileSize(context, progress.bytesTransferred)} / ${Formatter.formatShortFileSize(context, progress.totalBytes)}",
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                        IconButton(onClick = onCancelTransfer, modifier = Modifier.testTag("remote_cancel_transfer")) {
                            Icon(Icons.Filled.Cancel, contentDescription = "Cancel transfer")
                        }
                    }
                }
            }
        }

        // Quick-open downloaded file handoff banner
        AnimatedVisibility(visible = state.lastDownloadedArtifactId != null && state.lastDownloadedArtifactName != null) {
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(20.dp))
                    Text(
                        "Saved ${state.lastDownloadedArtifactName}",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    TextButton(
                        onClick = {
                            val id = state.lastDownloadedArtifactId ?: return@TextButton
                            val folder = state.lastDownloadedArtifactFolder ?: WorkspaceStorageEngine.FOLDER_IMPORTS
                            onOpenDownloadedArtifact(id, folder, state.lastDownloadedArtifactMime)
                            onDismissDownloadedBanner()
                        },
                    ) {
                        Text("Open")
                    }
                    TextButton(onClick = onDismissDownloadedBanner) {
                        Text("Dismiss")
                    }
                }
            }
        }

        BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxWidth()) {
            val dualPane = maxWidth >= 680.dp
            if (dualPane) {
                Row(
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    RemoteDirectoryPane(
                        server = server,
                        state = state,
                        onBrowse = onBrowse,
                        onShowNewFolder = { showNewFolderDialog = true },
                        onShowUploadSheet = { showLocalUploadPicker = true },
                        onDownload = onDownloadEntry,
                        onRename = { entryToRename = it },
                        onDelete = { entryToDelete = it },
                        modifier = Modifier.weight(1.25f),
                    )
                    LocalWorkspaceQuickPane(
                        folders = workspaceFolders,
                        selectedFolder = state.localTargetFolder,
                        artifacts = workspaceArtifacts.filter { it.folderName == state.localTargetFolder },
                        onSelectFolder = onSelectLocalFolder,
                        onUpload = onUploadArtifact,
                        modifier = Modifier.weight(0.95f),
                    )
                }
            } else {
                RemoteDirectoryPane(
                    server = server,
                    state = state,
                    onBrowse = onBrowse,
                    onShowNewFolder = { showNewFolderDialog = true },
                    onShowUploadSheet = { showLocalUploadPicker = true },
                    onDownload = onDownloadEntry,
                    onRename = { entryToRename = it },
                    onDelete = { entryToDelete = it },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }

    if (showNewFolderDialog) {
        var folderName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showNewFolderDialog = false },
            title = { Text("Create Remote Folder") },
            text = {
                OutlinedTextField(
                    value = folderName,
                    onValueChange = { folderName = it },
                    label = { Text("Folder name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("remote_mkdir_input"),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (folderName.isNotBlank()) {
                            onCreateFolder(folderName.trim())
                            showNewFolderDialog = false
                        }
                    },
                ) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { showNewFolderDialog = false }) { Text("Cancel") }
            },
        )
    }

    entryToRename?.let { target ->
        var newName by remember(target) { mutableStateOf(target.name) }
        AlertDialog(
            onDismissRequest = { entryToRename = null },
            title = { Text("Rename Remote Item") },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text("New name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (newName.isNotBlank() && newName != target.name) {
                            onRenameEntry(target, newName.trim())
                        }
                        entryToRename = null
                    },
                ) { Text("Rename") }
            },
            dismissButton = {
                TextButton(onClick = { entryToRename = null }) { Text("Cancel") }
            },
        )
    }

    entryToDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { entryToDelete = null },
            title = { Text("Delete ${target.name}?") },
            text = {
                Text(
                    if (target.isDirectory) {
                        "This removes the empty directory ${target.fullPath} on ${server.name}."
                    } else {
                        "This permanently deletes ${target.fullPath} on ${server.name}."
                    },
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteEntry(target)
                        entryToDelete = null
                    },
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { entryToDelete = null }) { Text("Cancel") }
            },
        )
    }

    if (showLocalUploadPicker) {
        val localItems = workspaceArtifacts.filter { it.folderName == state.localTargetFolder }
        AlertDialog(
            onDismissRequest = { showLocalUploadPicker = false },
            title = { Text("Upload to ${state.currentRemotePath}") },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        workspaceFolders.forEach { folder ->
                            FilterChip(
                                selected = folder == state.localTargetFolder,
                                onClick = { onSelectLocalFolder(folder) },
                                label = { Text("/$folder") },
                            )
                        }
                    }
                    if (localItems.isEmpty()) {
                        Text("No files in /${state.localTargetFolder}.", style = MaterialTheme.typography.bodySmall)
                    } else {
                        LazyColumn(modifier = Modifier.height(260.dp)) {
                            items(localItems, key = { it.id }) { artifact ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            onUploadArtifact(artifact)
                                            showLocalUploadPicker = false
                                        }
                                        .padding(vertical = 10.dp, horizontal = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Icon(Icons.Filled.CloudUpload, contentDescription = null, modifier = Modifier.size(20.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(artifact.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(
                                            artifact.kind,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showLocalUploadPicker = false }) { Text("Close") }
            },
        )
    }
}

@Composable
private fun RemoteDirectoryPane(
    server: RemoteServerEntity,
    state: RemoteServersUiState,
    onBrowse: (String) -> Unit,
    onShowNewFolder: () -> Unit,
    onShowUploadSheet: () -> Unit,
    onDownload: (RemoteFileEntry) -> Unit,
    onRename: (RemoteFileEntry) -> Unit,
    onDelete: (RemoteFileEntry) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    Card(
        modifier = modifier.fillMaxSize(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(modifier = Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                IconButton(
                    onClick = { onBrowse(RemoteValidationAndSecurity.parentRemotePath(state.currentRemotePath)) },
                    enabled = state.currentRemotePath != "/",
                ) {
                    Icon(Icons.Filled.ArrowUpward, contentDescription = "Parent folder")
                }
                Text(
                    text = state.currentRemotePath,
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily, fontWeight = FontWeight.Medium),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onShowUploadSheet, modifier = Modifier.testTag("remote_upload_picker_button")) {
                    Icon(Icons.Filled.CloudUpload, contentDescription = "Upload from Workspace")
                }
                IconButton(onClick = onShowNewFolder, modifier = Modifier.testTag("remote_mkdir_button")) {
                    Icon(Icons.Filled.CreateNewFolder, contentDescription = "Create remote folder")
                }
                IconButton(onClick = { onBrowse(state.currentRemotePath) }, modifier = Modifier.testTag("remote_refresh_sftp_button")) {
                    Icon(Icons.Filled.Refresh, contentDescription = "Refresh remote directory")
                }
            }

            if (state.isRemoteLoading) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            if (!state.remoteError.isNullOrBlank()) {
                Surface(
                    color = StatusError.copy(alpha = 0.12f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        state.remoteError,
                        style = MaterialTheme.typography.bodySmall,
                        color = StatusError,
                        modifier = Modifier.padding(10.dp),
                    )
                }
            }

            if (!state.isRemoteLoading && state.remoteEntries.isEmpty()) {
                Column(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(Icons.Filled.Folder, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(36.dp))
                    Spacer(Modifier.height(8.dp))
                    Text("Remote folder is empty or not loaded yet.", style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = { onBrowse(state.currentRemotePath) }) {
                        Text("Load ${server.name}")
                    }
                }
            } else {
                LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    items(state.remoteEntries, key = { it.fullPath }) { entry ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (entry.isDirectory) onBrowse(entry.fullPath) else onDownload(entry)
                                }
                                .padding(horizontal = 6.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = if (entry.isDirectory) Icons.Filled.Folder else Icons.Filled.Description,
                                contentDescription = null,
                                tint = if (entry.isDirectory) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(22.dp),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(entry.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                val meta = if (entry.isDirectory) {
                                    entry.permissionsString
                                } else {
                                    "${Formatter.formatShortFileSize(context, entry.sizeBytes)} • ${entry.permissionsString}"
                                }
                                Text(
                                    meta,
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (!entry.isDirectory) {
                                IconButton(onClick = { onDownload(entry) }) {
                                    Icon(Icons.Filled.CloudDownload, contentDescription = "Download to Workspace", modifier = Modifier.size(20.dp))
                                }
                            }
                            IconButton(onClick = { onRename(entry) }) {
                                Icon(Icons.Filled.Edit, contentDescription = "Rename", modifier = Modifier.size(18.dp))
                            }
                            IconButton(onClick = { onDelete(entry) }) {
                                Icon(Icons.Filled.Delete, contentDescription = "Delete", modifier = Modifier.size(18.dp))
                            }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LocalWorkspaceQuickPane(
    folders: List<String>,
    selectedFolder: String,
    artifacts: List<WorkspaceArtifactEntity>,
    onSelectFolder: (String) -> Unit,
    onUpload: (WorkspaceArtifactEntity) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    Card(
        modifier = modifier.fillMaxSize(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(modifier = Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Local Workspace Bridge", style = MaterialTheme.typography.titleSmall)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                folders.forEach { folder ->
                    FilterChip(
                        selected = folder == selectedFolder,
                        onClick = { onSelectFolder(folder) },
                        label = { Text("/$folder") },
                    )
                }
            }
            if (artifacts.isEmpty()) {
                Column(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        "No files in /$selectedFolder",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    items(artifacts, key = { it.id }) { artifact ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(artifact.name, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    Formatter.formatShortFileSize(context, artifact.sizeBytes),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            IconButton(onClick = { onUpload(artifact) }) {
                                Icon(Icons.Filled.CloudUpload, contentDescription = "Upload ${artifact.name}", modifier = Modifier.size(20.dp))
                            }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                    }
                }
            }
        }
    }
}
