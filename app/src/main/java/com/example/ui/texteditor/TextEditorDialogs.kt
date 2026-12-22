package com.example.ui.texteditor

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.text.TextDocumentFormat

@Composable
fun NewTextDocumentDialog(
    folders: List<String>,
    onConfirm: (folder: String, fileName: String, format: TextDocumentFormat) -> Unit,
    onCreateOnDevice: (suggestedName: String, format: TextDocumentFormat) -> Unit,
    onDismiss: () -> Unit,
) {
    var format by remember { mutableStateOf(TextDocumentFormat.MARKDOWN) }
    var fileName by remember { mutableStateOf("field_note") }
    var selectedFolder by remember { mutableStateOf(folders.firstOrNull { it == "notes" } ?: folders.firstOrNull() ?: "notes") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New Text Document") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    TextDocumentFormat.entries.forEachIndexed { idx, fmt ->
                        SegmentedButton(
                            selected = format == fmt,
                            onClick = { format = fmt },
                            shape = SegmentedButtonDefaults.itemShape(idx, TextDocumentFormat.entries.size),
                        ) {
                            Text("${fmt.label} (.${fmt.defaultExtension})", maxLines = 1)
                        }
                    }
                }
                OutlinedTextField(
                    value = fileName,
                    onValueChange = { fileName = it },
                    singleLine = true,
                    label = { Text("File name") },
                    supportingText = {
                        Text("Saved as ${TextDocumentTools.normalizeFileName(fileName, format)}")
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("new_text_filename_input"),
                )
                Text("Workspace folder", style = MaterialTheme.typography.labelMedium)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    folders.forEach { folder ->
                        FilterChip(
                            selected = selectedFolder == folder,
                            onClick = { selectedFolder = folder },
                            label = { Text("/$folder") },
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val normalized = TextDocumentTools.normalizeFileName(fileName, format)
                    onConfirm(selectedFolder, normalized, format)
                },
                enabled = fileName.isNotBlank(),
                modifier = Modifier.testTag("confirm_new_text_workspace_button"),
            ) {
                Text("Create in /$selectedFolder")
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(
                    onClick = {
                        val normalized = TextDocumentTools.normalizeFileName(fileName, format)
                        onCreateOnDevice(normalized, format)
                    },
                    modifier = Modifier.testTag("confirm_new_text_saf_button"),
                ) {
                    Text("Save on Device…")
                }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}

@Composable
fun UnsavedChangesDialog(
    documentName: String,
    onSave: () -> Unit,
    onDiscard: () -> Unit,
    onCancel: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Unsaved changes") },
        text = { Text("Save your changes to $documentName before leaving?") },
        confirmButton = {
            Button(onClick = onSave, modifier = Modifier.testTag("unsaved_save_button")) {
                Text("Save")
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onDiscard, modifier = Modifier.testTag("unsaved_discard_button")) {
                    Text("Discard")
                }
                TextButton(onClick = onCancel) {
                    Text("Keep Editing")
                }
            }
        },
    )
}

@Composable
fun RenameDocumentDialog(
    currentName: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember(currentName) { mutableStateOf(currentName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rename Document") },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                singleLine = true,
                label = { Text("New filename") },
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(name) },
                enabled = name.isNotBlank() && name != currentName,
            ) {
                Text("Rename")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}
