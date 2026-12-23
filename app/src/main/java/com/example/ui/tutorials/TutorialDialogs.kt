package com.example.ui.tutorials

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.TutorialProjectEntity
import com.example.data.local.WorkspaceArtifactEntity

@Composable
fun TutorialProjectFormDialog(
    dialogTitle: String,
    confirmLabel: String,
    initialTitle: String,
    initialTargetApp: String,
    initialIntervalMs: Long = TutorialProjectEntity.DEFAULT_CAPTURE_INTERVAL_MS,
    onDismiss: () -> Unit,
    onConfirm: (String, String, Long) -> Unit,
) {
    var title by remember { mutableStateOf(initialTitle) }
    var targetApp by remember { mutableStateOf(initialTargetApp) }
    var intervalMs by remember { mutableLongStateOf(TutorialProjectEntity.clampIntervalMs(initialIntervalMs)) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(dialogTitle) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Tutorial Title") },
                    placeholder = { Text("e.g. Prompt Testing in AI Studio") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("tutorial_dialog_title_input"),
                )
                OutlinedTextField(
                    value = targetApp,
                    onValueChange = { targetApp = it },
                    label = { Text("Target App (Optional)") },
                    placeholder = { Text("e.g. Google AI Studio, Gemini") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("tutorial_dialog_target_input"),
                )
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    CaptureIntervalPicker(
                        intervalMs = intervalMs,
                        onIntervalChange = { intervalMs = it },
                        modifier = Modifier.padding(10.dp),
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(title, targetApp, intervalMs) },
                enabled = title.isNotBlank(),
                modifier = Modifier.testTag("tutorial_dialog_confirm_button"),
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
fun WorkspacePhotoPickerDialog(
    photos: List<WorkspaceArtifactEntity>,
    onDismiss: () -> Unit,
    onSelect: (WorkspaceArtifactEntity) -> Unit,
    onCaptureNew: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Attach Workspace Photo") },
        text = {
            if (photos.isEmpty()) {
                Text(
                    "No photos found in MOBANT Workspace yet. Open Camera to capture one.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(280.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    itemsIndexed(photos, key = { _, item -> item.id }) { _, item ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onSelect(item) }
                                .testTag("workspace_photo_pick_${item.id}"),
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(item.name, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                                Text(
                                    "/${item.folderName} • ${item.metadataSummary}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onCaptureNew) { Text("Capture in Camera") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
    )
}
