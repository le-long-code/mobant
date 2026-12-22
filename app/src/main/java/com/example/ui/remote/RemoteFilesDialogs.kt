package com.example.ui.remote

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.WorkspaceArtifactEntity
import com.example.data.remote.RemoteFileEntry

@Composable
internal fun RemoteCreateFolderDialog(
    onCreate: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var folderName by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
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
                        onCreate(folderName.trim())
                        onDismiss()
                    }
                },
            ) { Text("Create") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
internal fun RemoteRenameEntryDialog(
    target: RemoteFileEntry,
    onRename: (RemoteFileEntry, String) -> Unit,
    onDismiss: () -> Unit,
) {
    var newName by remember(target) { mutableStateOf(target.name) }
    AlertDialog(
        onDismissRequest = onDismiss,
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
                        onRename(target, newName.trim())
                    }
                    onDismiss()
                },
            ) { Text("Rename") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
internal fun RemoteDeleteEntryDialog(
    serverName: String,
    target: RemoteFileEntry,
    onDelete: (RemoteFileEntry) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Delete ${target.name}?") },
        text = {
            Text(
                if (target.isDirectory) {
                    "This removes the empty directory ${target.fullPath} on $serverName."
                } else {
                    "This permanently deletes ${target.fullPath} on $serverName."
                },
            )
        },
        confirmButton = {
            Button(
                onClick = {
                    onDelete(target)
                    onDismiss()
                },
            ) { Text("Delete") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RemoteLocalUploadPickerDialog(
    currentRemotePath: String,
    localTargetFolder: String,
    workspaceFolders: List<String>,
    workspaceArtifacts: List<WorkspaceArtifactEntity>,
    onSelectLocalFolder: (String) -> Unit,
    onUploadArtifact: (WorkspaceArtifactEntity) -> Unit,
    onDismiss: () -> Unit,
) {
    val localItems = workspaceArtifacts.filter { it.folderName == localTargetFolder }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Upload to $currentRemotePath") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    workspaceFolders.forEach { folder ->
                        FilterChip(
                            selected = folder == localTargetFolder,
                            onClick = { onSelectLocalFolder(folder) },
                            label = { Text("/$folder") },
                        )
                    }
                }
                if (localItems.isEmpty()) {
                    Text("No files in /$localTargetFolder.", style = MaterialTheme.typography.bodySmall)
                } else {
                    LazyColumn(modifier = Modifier.height(260.dp)) {
                        items(localItems, key = { it.id }) { artifact ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        onUploadArtifact(artifact)
                                        onDismiss()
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
            TextButton(onClick = onDismiss) { Text("Close") }
        },
    )
}
