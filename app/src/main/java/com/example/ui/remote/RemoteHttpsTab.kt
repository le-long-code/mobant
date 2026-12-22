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
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.HttpsPresetEntity
import com.example.data.local.RemoteServerEntity
import com.example.data.remote.RemoteHttpsMethod
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusSuccess

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RemoteHttpsTab(
    server: RemoteServerEntity,
    state: RemoteServersUiState,
    onRunRequest: (RemoteHttpsMethod, String, String) -> Unit,
    onRunPreset: (HttpsPresetEntity) -> Unit,
    onSavePreset: (HttpsPresetEntity) -> Unit,
    onDeletePreset: (Long) -> Unit,
    onSaveResponseToNotes: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var method by remember { mutableStateOf(RemoteHttpsMethod.GET) }
    var path by remember { mutableStateOf("/health") }
    var bodyText by remember { mutableStateOf("") }
    var showAddPreset by remember { mutableStateOf(false) }
    val presets = state.presetsForSelected()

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
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("HTTPS Probe & Webhook", style = MaterialTheme.typography.titleSmall)
                            Text(
                                server.httpsBaseUrl.ifBlank { "No HTTPS base URL set for this server" },
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        TextButton(onClick = { showAddPreset = true }) {
                            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Save Preset")
                        }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        RemoteHttpsMethod.entries.forEach { m ->
                            FilterChip(selected = method == m, onClick = { method = m }, label = { Text(m.label) })
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = path,
                            onValueChange = { path = it },
                            label = { Text("Path") },
                            placeholder = { Text("/health") },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            modifier = Modifier.weight(1f).testTag("remote_https_path_input"),
                        )
                        Button(
                            onClick = { onRunRequest(method, path, bodyText) },
                            enabled = server.httpsBaseUrl.isNotBlank() && !state.isRunningHttps,
                            modifier = Modifier.testTag("remote_https_send_button"),
                        ) {
                            Text("Send")
                        }
                    }
                    if (method.acceptsBody) {
                        OutlinedTextField(
                            value = bodyText,
                            onValueChange = { bodyText = it },
                            label = { Text("JSON / Text Body") },
                            minLines = 2,
                            maxLines = 5,
                            textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }

        if (state.isRunningHttps) {
            item { LinearProgressIndicator(modifier = Modifier.fillMaxWidth()) }
        }

        state.lastHttpsError?.let { err ->
            item {
                Surface(color = StatusError.copy(alpha = 0.12f), shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Text(err, color = StatusError, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(12.dp))
                }
            }
        }

        state.lastHttpsResult?.let { res ->
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)),
                    border = BorderStroke(1.dp, if (res.isSuccess) StatusSuccess else StatusError),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            StatusPill(
                                text = "${res.statusCode} ${res.statusMessage} • ${res.durationMs} ms",
                                color = if (res.isSuccess) StatusSuccess else StatusError,
                            )
                            Spacer(Modifier.weight(1f))
                            OutlinedButton(onClick = onSaveResponseToNotes, modifier = Modifier.testTag("remote_save_https_response_button")) {
                                Icon(Icons.Filled.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Save")
                            }
                        }
                        if (res.body.isNotBlank()) {
                            Surface(
                                color = MaterialTheme.colorScheme.background,
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp),
                            ) {
                                Text(
                                    text = res.body + if (res.truncated) "\n... (truncated)" else "",
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                    modifier = Modifier.verticalScroll(rememberScrollState()).padding(10.dp),
                                )
                            }
                        }
                    }
                }
            }
        }

        items(presets, key = { it.id }) { preset ->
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
                    Column(modifier = Modifier.weight(1f)) {
                        Text(preset.label, style = MaterialTheme.typography.titleSmall)
                        Text(
                            "${preset.method} ${preset.relativePath}",
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = { onDeletePreset(preset.id) }) {
                        Icon(Icons.Filled.Delete, contentDescription = "Delete preset", modifier = Modifier.size(18.dp))
                    }
                    Button(onClick = { onRunPreset(preset) }, enabled = !state.isRunningHttps) {
                        Text("Run")
                    }
                }
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }

    if (showAddPreset) {
        var label by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddPreset = false },
            title = { Text("Save HTTPS Preset") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = label, onValueChange = { label = it }, label = { Text("Preset label") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Text("${method.label} $path", style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily))
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (label.isNotBlank()) {
                            onSavePreset(
                                HttpsPresetEntity(
                                    serverId = server.id,
                                    label = label.trim(),
                                    method = method.label,
                                    relativePath = path.trim().ifEmpty { "/" },
                                    bodyTemplate = bodyText,
                                ),
                            )
                            showAddPreset = false
                        }
                    },
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showAddPreset = false }) { Text("Cancel") }
            },
        )
    }
}
