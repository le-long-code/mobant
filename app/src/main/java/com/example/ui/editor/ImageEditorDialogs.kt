package com.example.ui.editor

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesomeMotion
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.FolderCopy
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.core.designsystem.MobantSpacing
import com.example.core.designsystem.components.ZeroStateLauncherCard
import com.example.core.profile.EffectiveProfileFeatures
import com.example.data.local.WorkspaceArtifactEntity
import com.example.ui.profile.ProfileUpgradeHintPill
import java.io.File

@Composable
internal fun ImageEditorEmptyState(
    features: EffectiveProfileFeatures,
    workspaceImageCount: Int,
    errorMessage: String?,
    onPickPhoto: () -> Unit,
    onBrowseWorkspace: () -> Unit,
    onOpenCamera: () -> Unit,
    onOpenBatch: () -> Unit,
    onCustomizeTools: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(MobantSpacing.xl),
        contentAlignment = Alignment.Center,
    ) {
        ZeroStateLauncherCard(
            icon = Icons.Filled.AutoFixHigh,
            title = "Image Editor",
            description = if (!features.editorToneAdjustments && !features.editorHistogramAndBatch) {
                "Pick a photo to apply filters, subject cutouts, layers, crop, and export."
            } else {
                "Non-destructive color grading, 10 film presets, subject cutouts & magic wand, multi-layer compositing, crop & straighten, markup, and transparent PNG/WebP cutout export."
            },
            primaryActionLabel = "Open Image from Tablet",
            primaryActionIcon = Icons.Filled.PhotoLibrary,
            onPrimaryAction = onPickPhoto,
            primaryActionTestTag = "editor_empty_pick_photo_button",
            centerHeader = true,
            modifier = Modifier.widthIn(max = MobantSpacing.maxCardContentWidth),
            errorContent = errorMessage?.let { err ->
                {
                    Text(err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            },
            extraActions = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(MobantSpacing.md),
                ) {
                    OutlinedButton(
                        onClick = onBrowseWorkspace,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = MobantSpacing.minTouchTarget)
                            .testTag("editor_empty_workspace_button"),
                    ) {
                        Icon(Icons.Filled.FolderCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Workspace ($workspaceImageCount)")
                    }
                    OutlinedButton(
                        onClick = onOpenCamera,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = MobantSpacing.minTouchTarget)
                            .testTag("editor_empty_camera_button"),
                    ) {
                        Icon(Icons.Filled.CameraAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Camera")
                    }
                }
                if (features.editorHistogramAndBatch) {
                    OutlinedButton(
                        onClick = onOpenBatch,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = MobantSpacing.minTouchTarget)
                            .testTag("editor_empty_batch_button"),
                    ) {
                        Icon(Icons.Filled.AutoAwesomeMotion, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(MobantSpacing.sm))
                        Text("Batch Edit Workspace Images")
                    }
                } else {
                    ProfileUpgradeHintPill(
                        text = "Adjust sliders, markup, histogram, and batch tools are hidden on this profile.",
                        onAction = onCustomizeTools,
                    )
                }
            },
        )
    }
}

@Composable
internal fun WorkspaceImageBrowserDialog(
    images: List<WorkspaceArtifactEntity>,
    resolveFile: (String) -> File,
    onSelect: (WorkspaceArtifactEntity) -> Unit,
    onPickExternal: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Select Workspace Image") },
        text = {
            if (images.isEmpty()) {
                Text("No images found in MOBANT Workspace yet. Open one from your tablet or Camera.")
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(300.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(images, key = { it.id }) { artifact ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onSelect(artifact) },
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                AsyncImage(
                                    model = resolveFile(artifact.relativePath),
                                    contentDescription = artifact.name,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(RoundedCornerShape(8.dp)),
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(artifact.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("/${artifact.folderName}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onPickExternal) { Text("Photo Picker") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
    )
}

@Composable
internal fun AddTextOverlayDialog(
    onAdd: (String, Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    var text by remember { mutableStateOf("") }
    var withBackground by remember { mutableStateOf(true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Text Label") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("Label text") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("editor_text_overlay_input"),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = withBackground,
                        onCheckedChange = { withBackground = it },
                    )
                    Text("Contrast backdrop pill", style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onAdd(text, withBackground) },
                enabled = text.isNotBlank(),
                modifier = Modifier.testTag("editor_text_overlay_confirm"),
            ) {
                Text("Add")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}
