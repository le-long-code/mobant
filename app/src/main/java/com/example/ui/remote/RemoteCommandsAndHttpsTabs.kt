package com.example.ui.remote

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.RemoteServerEntity
import com.example.data.local.SshSnippetEntity
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusSuccess

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RemoteCommandsTab(
    server: RemoteServerEntity,
    state: RemoteServersUiState,
    onRunSnippet: (SshSnippetEntity) -> Unit,
    onRunCustomCommand: (String, String) -> Unit,
    onSaveSnippet: (SshSnippetEntity) -> Unit,
    onDeleteSnippet: (Long) -> Unit,
    onSaveOutputToNotes: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val clipboard = LocalClipboardManager.current
    val snippets = state.snippetsForSelected()
    var customCmd by remember { mutableStateOf("") }
    var workingDir by remember(server.id) { mutableStateOf(server.baseRemotePath) }
    var selectedCategory by remember { mutableStateOf("All") }
    var snippetPendingConfirm by remember { mutableStateOf<SshSnippetEntity?>(null) }
    var showAddSnippet by remember { mutableStateOf(false) }

    val categories = remember(snippets) {
        listOf("All") + snippets.map { it.category }.distinct().sorted()
    }
    val filteredSnippets = remember(snippets, selectedCategory) {
        if (selectedCategory == "All") snippets else snippets.filter { it.category == selectedCategory }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.Filled.Terminal, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text("Quick SSH Command", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                        TextButton(onClick = { showAddSnippet = true }, modifier = Modifier.testTag("remote_add_snippet_button")) {
                            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Save Snippet")
                        }
                    }
                    OutlinedTextField(
                        value = customCmd,
                        onValueChange = { customCmd = it },
                        label = { Text("Command") },
                        placeholder = { Text("e.g., ls -la && df -h") },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        modifier = Modifier.fillMaxWidth().testTag("remote_custom_ssh_input"),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedTextField(
                            value = workingDir,
                            onValueChange = { workingDir = it },
                            label = { Text("Working Dir") },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            modifier = Modifier.weight(1f),
                        )
                        Button(
                            onClick = { onRunCustomCommand(customCmd, workingDir) },
                            enabled = customCmd.isNotBlank() && !state.isRunningCommand,
                            modifier = Modifier.testTag("remote_run_custom_ssh_button"),
                        ) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Run")
                        }
                    }
                }
            }
        }

        if (state.isRunningCommand) {
            item { LinearProgressIndicator(modifier = Modifier.fillMaxWidth()) }
        }

        state.lastSshError?.let { err ->
            item {
                Surface(
                    color = StatusError.copy(alpha = 0.12f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(err, color = StatusError, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(12.dp))
                }
            }
        }

        state.lastSshResult?.let { result ->
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)),
                    border = BorderStroke(1.dp, if (result.exitStatus == 0) StatusSuccess else StatusError),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            StatusPill(
                                text = "exit ${result.exitStatus} • ${result.durationMs} ms",
                                color = if (result.exitStatus == 0) StatusSuccess else StatusError,
                            )
                            Spacer(Modifier.weight(1f))
                            IconButton(
                                onClick = {
                                    clipboard.setText(AnnotatedString(buildString {
                                        if (result.stdout.isNotBlank()) appendLine(result.stdout)
                                        if (result.stderr.isNotBlank()) appendLine(result.stderr)
                                    }))
                                },
                            ) {
                                Icon(Icons.Filled.ContentCopy, contentDescription = "Copy output", modifier = Modifier.size(18.dp))
                            }
                            OutlinedButton(onClick = onSaveOutputToNotes, modifier = Modifier.testTag("remote_save_ssh_log_button")) {
                                Icon(Icons.Filled.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Save Log")
                            }
                        }
                        Text(
                            text = "$ ${result.command}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily, fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.primary,
                        )
                        val combined = buildString {
                            append(result.stdout.ifBlank { "(no stdout)" })
                            if (result.stderr.isNotBlank()) {
                                append("\n\n[stderr]\n")
                                append(result.stderr)
                            }
                            if (result.truncated) append("\n\n... (output truncated at 512 KB)")
                        }
                        Surface(
                            color = MaterialTheme.colorScheme.background,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp),
                        ) {
                            Text(
                                text = combined,
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                modifier = Modifier.verticalScroll(rememberScrollState()).padding(10.dp),
                            )
                        }
                    }
                }
            }
        }

        item {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                categories.forEach { cat ->
                    FilterChip(
                        selected = cat == selectedCategory,
                        onClick = { selectedCategory = cat },
                        label = { Text(cat) },
                    )
                }
            }
        }

        items(filteredSnippets, key = { it.id }) { snippet ->
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(snippet.label, style = MaterialTheme.typography.titleSmall)
                            Surface(
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                shape = RoundedCornerShape(6.dp),
                            ) {
                                Text(
                                    snippet.category,
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                        }
                        Text(
                            snippet.commandTemplate,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (snippet.serverId != null) {
                        IconButton(onClick = { onDeleteSnippet(snippet.id) }) {
                            Icon(Icons.Filled.Delete, contentDescription = "Delete snippet", modifier = Modifier.size(18.dp))
                        }
                    }
                    Button(
                        onClick = {
                            if (snippet.confirmBeforeRun) {
                                snippetPendingConfirm = snippet
                            } else {
                                onRunSnippet(snippet)
                            }
                        },
                        enabled = !state.isRunningCommand,
                    ) {
                        Text("Run")
                    }
                }
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }

    snippetPendingConfirm?.let { snippet ->
        AlertDialog(
            onDismissRequest = { snippetPendingConfirm = null },
            title = { Text("Run \"${snippet.label}\"?") },
            text = {
                Text(
                    "Execute on ${server.name}:\n\n${snippet.commandTemplate}",
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        snippetPendingConfirm = null
                        onRunSnippet(snippet)
                    },
                ) { Text("Confirm & Run") }
            },
            dismissButton = {
                TextButton(onClick = { snippetPendingConfirm = null }) { Text("Cancel") }
            },
        )
    }

    if (showAddSnippet) {
        var label by remember { mutableStateOf("") }
        var category by remember { mutableStateOf("Ops") }
        var command by remember { mutableStateOf(customCmd) }
        var confirmFlag by remember { mutableStateOf(true) }
        AlertDialog(
            onDismissRequest = { showAddSnippet = false },
            title = { Text("Save SSH Snippet") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(value = label, onValueChange = { label = it }, label = { Text("Label") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = category, onValueChange = { category = it }, label = { Text("Category") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(
                        value = command,
                        onValueChange = { command = it },
                        label = { Text("Command Template") },
                        minLines = 2,
                        textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = confirmFlag, onCheckedChange = { confirmFlag = it })
                        Text("Ask confirmation before running", style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (label.isNotBlank() && command.isNotBlank()) {
                            onSaveSnippet(
                                SshSnippetEntity(
                                    serverId = server.id,
                                    label = label.trim(),
                                    category = category.trim().ifEmpty { "Ops" },
                                    commandTemplate = command.trim(),
                                    confirmBeforeRun = confirmFlag,
                                ),
                            )
                            showAddSnippet = false
                        }
                    },
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showAddSnippet = false }) { Text("Cancel") }
            },
        )
    }
}


@Composable
internal fun StatusPill(text: String, color: androidx.compose.ui.graphics.Color) {
    Surface(
        color = color.copy(alpha = 0.16f),
        shape = RoundedCornerShape(999.dp),
    ) {
        Text(
            text = text,
            color = color,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}
