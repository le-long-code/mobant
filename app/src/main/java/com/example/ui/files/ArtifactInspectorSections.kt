package com.example.ui.files

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Unarchive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.core.miniapp.ArtifactKind
import com.example.data.local.WorkspaceArtifactEntity
import com.example.data.storage.ZipArchiveExtractor
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.viewmodel.MobantViewModel
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ArtifactPreviewSection(
    context: Context,
    artifact: WorkspaceArtifactEntity,
    isZip: Boolean,
    isUnzipping: Boolean,
    isEditing: Boolean,
    editorText: String,
    textContent: String,
    cacheBustToken: Long,
    resolveFile: (String) -> File,
    getShareUri: (String) -> Uri,
    onUnzipToWorkspace: () -> Unit,
    onLaunchUnzipDestinationTree: () -> Unit,
    onEditorTextChange: (String) -> Unit,
    onCancelEdit: () -> Unit,
    onSaveText: (String) -> Unit,
    onStartEdit: () -> Unit,
) {
    when {
        artifact.kind == ArtifactKind.PHOTO.name || artifact.mimeType.startsWith("image/") -> {
            val file = resolveFile(artifact.relativePath)
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 220.dp, max = 380.dp),
            ) {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(file)
                        .memoryCacheKey("${file.absolutePath}_${artifact.updatedAtEpochMs}_$cacheBustToken")
                        .diskCacheKey("${file.absolutePath}_${artifact.updatedAtEpochMs}_$cacheBustToken")
                        .build(),
                    contentDescription = "Preview of ${artifact.name}",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(16.dp)),
                )
            }
        }

        artifact.kind == ArtifactKind.VIDEO.name || artifact.mimeType.startsWith("video/") -> {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        Icons.Filled.PlayCircle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(56.dp),
                    )
                    Text("Video clip ready for playback", style = MaterialTheme.typography.titleMedium)
                    Button(
                        onClick = {
                            val uri = getShareUri(artifact.relativePath)
                            val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                                setDataAndType(uri, artifact.mimeType)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            runCatching { context.startActivity(viewIntent) }
                        },
                    ) {
                        Text("Open in Video Player")
                    }
                }
            }
        }

        isZip -> {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        Icons.Filled.FolderZip,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.size(56.dp),
                    )
                    val fmtLabel = ZipArchiveExtractor.detectFormat(artifact.mimeType, artifact.name)?.label ?: "Archive"
                    Text("$fmtLabel archive ready", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "Extracts safely into subfolder ${ZipArchiveExtractor.folderNameForArchive(artifact.name)}/ (supports ZIP/7Z passwords & path-traversal protection).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                    if (isUnzipping) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = onUnzipToWorkspace,
                            enabled = !isUnzipping,
                        ) {
                            Icon(Icons.Filled.Unarchive, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Unzip to /${artifact.folderName}")
                        }
                        OutlinedButton(
                            onClick = onLaunchUnzipDestinationTree,
                            enabled = !isUnzipping,
                            modifier = Modifier.testTag("inspector_unzip_to_tablet_button"),
                        ) {
                            Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Unzip to Tablet Folder")
                        }
                    }
                }
            }
        }

        MobantViewModel.isTextReadable(artifact.mimeType, artifact.name) -> {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Content Inspector", style = MaterialTheme.typography.titleMedium)
                if (isEditing) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = onCancelEdit) {
                            Icon(Icons.Filled.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Cancel")
                        }
                        Button(
                            onClick = { onSaveText(editorText) },
                            modifier = Modifier.testTag("inspector_save_text_button"),
                        ) {
                            Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Save")
                        }
                    }
                } else {
                    FilledTonalButton(
                        onClick = onStartEdit,
                        modifier = Modifier.testTag("inspector_edit_text_button"),
                    ) {
                        Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Edit Inline")
                    }
                }
            }

            if (isEditing) {
                OutlinedTextField(
                    value = editorText,
                    onValueChange = onEditorTextChange,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 220.dp, max = 420.dp)
                        .testTag("inspector_text_editor"),
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                )
            } else {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = textContent.ifBlank { "(Empty file)" },
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
        }
    }
}

@Composable
internal fun ArtifactMetadataCard(artifact: WorkspaceArtifactEntity) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text("Agent & Workspace Metadata", style = MaterialTheme.typography.labelLarge)
            Text("Source Mini-App: ${artifact.sourceMiniApp}", style = MaterialTheme.typography.bodySmall)
            Text("Path: mobant_workspace/${artifact.relativePath}", style = MaterialTheme.typography.labelSmall)
            Text(
                "Updated: ${formatArtifactTimestamp(artifact.updatedAtEpochMs)}",
                style = MaterialTheme.typography.labelSmall,
            )
            if (artifact.metadataSummary.isNotBlank()) {
                Text("Summary: ${artifact.metadataSummary}", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
internal fun ArtifactRenameDialog(
    currentName: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var newName by remember(currentName) { mutableStateOf(currentName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rename Artifact") },
        text = {
            OutlinedTextField(
                value = newName,
                onValueChange = { newName = it },
                singleLine = true,
                label = { Text("New file name") },
            )
        },
        confirmButton = {
            Button(onClick = { onConfirm(newName) }) {
                Text("Rename")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
internal fun ArtifactDeleteDialog(
    artifactName: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Delete $artifactName?") },
        text = { Text("This removes the file permanently from your local MOBANT workspace.") },
        confirmButton = {
            Button(onClick = onConfirm) {
                Text("Delete")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

private fun formatArtifactTimestamp(epochMs: Long): String {
    val formatter = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
    return formatter.format(Date(epochMs))
}
