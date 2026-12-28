package com.example.ui.mcp

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.designsystem.MobantPillShape
import com.example.data.local.McpServerEntity
import com.example.data.mcp.McpJsonRpcCodec
import com.example.data.mcp.McpPresetsCodec
import com.example.data.mcp.McpToolDefinition
import com.example.data.mcp.McpToolPreset
import com.example.data.mcp.McpToolRisk
import com.example.data.mcp.SendToMcpRequest
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusSuccess
import com.example.ui.theme.StatusWarning

/**
 * Compact saved-presets strip shown at the top of the MCP Tools tab for one-tap
 * reuse of frequent read-only checks or parameterized tool calls.
 */
@Composable
fun McpPresetsStrip(
    presets: List<McpToolPreset>,
    onRunPreset: (McpToolPreset) -> Unit,
    onLoadPreset: (McpToolPreset) -> Unit,
    onTogglePin: (String) -> Unit,
    onDeletePreset: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (presets.isEmpty()) return
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = stringResource(R.string.mcp_presets_title),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            presets.forEach { preset ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    tonalElevation = 1.dp,
                    border = BorderStroke(
                        1.dp,
                        if (preset.pinToHub) MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                        else MaterialTheme.colorScheme.outlineVariant,
                    ),
                    modifier = Modifier
                        .clickable { onLoadPreset(preset) }
                        .testTag("mcp_preset_card_${preset.id}"),
                ) {
                    Row(
                        modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Column(modifier = Modifier.padding(vertical = 4.dp)) {
                            Text(
                                text = preset.title,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = preset.toolName,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        IconButton(
                            onClick = { onRunPreset(preset) },
                            modifier = Modifier.testTag("mcp_preset_run_${preset.id}"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.PlayArrow,
                                contentDescription = stringResource(R.string.mcp_preset_run_cd),
                                tint = if (preset.isReadOnly) StatusSuccess else StatusWarning,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        IconButton(
                            onClick = { onTogglePin(preset.id) },
                            modifier = Modifier.testTag("mcp_preset_pin_${preset.id}"),
                        ) {
                            Icon(
                                imageVector = if (preset.pinToHub) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                                contentDescription = stringResource(
                                    if (preset.pinToHub) R.string.mcp_preset_unpin_cd else R.string.mcp_preset_pin_cd,
                                ),
                                tint = if (preset.pinToHub) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        IconButton(
                            onClick = { onDeletePreset(preset.id) },
                            modifier = Modifier.testTag("mcp_preset_delete_${preset.id}"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Delete,
                                contentDescription = stringResource(R.string.mcp_preset_delete_cd),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Dialog to save the current MCP tool invocation arguments as a reusable preset,
 * optionally pinned to the Hub Quick Actions card. Secret-like values are redacted
 * by [McpPresetsCodec.sanitizePresetArgsJson] before persistence.
 */
@Composable
fun McpSavePresetDialog(
    serverName: String,
    toolName: String,
    initialTitle: String,
    rawArgsJson: String,
    onSave: (title: String, pinToHub: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    var title by remember(toolName, initialTitle) { mutableStateOf(initialTitle.ifBlank { toolName }) }
    var pinToHub by remember { mutableStateOf(true) }
    val redactedPreview = remember(rawArgsJson) {
        McpJsonRpcCodec.prettyPrintJson(McpPresetsCodec.sanitizePresetArgsJson(rawArgsJson))
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Filled.BookmarkAdd, contentDescription = null) },
        title = { Text(stringResource(R.string.mcp_save_preset_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "$serverName · $toolName",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text(stringResource(R.string.mcp_save_preset_name_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("mcp_preset_name_input"),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.mcp_save_preset_pin_hub),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(
                        checked = pinToHub,
                        onCheckedChange = { pinToHub = it },
                        modifier = Modifier.testTag("mcp_preset_pin_switch"),
                    )
                }
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = redactedPreview,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        maxLines = 6,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(10.dp),
                    )
                }
                Text(
                    text = stringResource(R.string.mcp_save_preset_security_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(title.trim().ifBlank { toolName }, pinToHub) },
                modifier = Modifier.testTag("mcp_preset_confirm_save_button"),
            ) {
                Text(stringResource(R.string.mcp_save_preset))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

/**
 * Global, non-auto-executing target picker dialog for cross-app "Send to MCP" handoffs
 * (Files, Text Studio, Camera QR). Ranks matching tools (e.g., `forms_validate` for `form.json`)
 * and prefills the best parameter while preserving Safe Mode and RBAC enforcement.
 */
@Composable
fun McpSendToToolDialog(
    request: SendToMcpRequest,
    servers: List<McpServerEntity>,
    selectedServerId: Long?,
    toolsForServer: List<McpToolDefinition>,
    canInvokeTool: (McpToolRisk) -> Boolean,
    onSelectServer: (Long) -> Unit,
    onOpenInRunner: (McpServerEntity, McpToolDefinition, String) -> Unit,
    onRunNow: (McpServerEntity, McpToolDefinition, String) -> Unit,
    onOpenMcpApp: () -> Unit,
    onDismiss: () -> Unit,
) {
    val selectedServer = servers.firstOrNull { it.id == selectedServerId } ?: servers.firstOrNull()
    val rankedTools = remember(request, toolsForServer) {
        McpPresetsCodec.suggestMatchingTools(request, toolsForServer)
    }
    var chosenToolName by remember(selectedServer?.id, request.label) { mutableStateOf<String?>(null) }
    val selectedTool = rankedTools.firstOrNull { it.name == chosenToolName } ?: rankedTools.firstOrNull()

    var argsJson by remember(selectedServer?.id, selectedTool?.name, request.label) {
        mutableStateOf(
            if (selectedTool != null) McpPresetsCodec.prefillArgumentsJson(request, selectedTool) else "{}",
        )
    }
    var jsonError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(selectedTool?.name, request.contentText) {
        if (selectedTool != null) {
            argsJson = McpPresetsCodec.prefillArgumentsJson(request, selectedTool)
            jsonError = null
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Filled.Extension, contentDescription = null) },
        title = { Text(stringResource(R.string.mcp_send_dialog_title)) },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "From ${request.sourceMiniApp} · ${request.label}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )

                if (servers.isEmpty()) {
                    Text(
                        text = stringResource(R.string.mcp_send_no_servers),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                } else {
                    Text("Target Server", style = MaterialTheme.typography.labelLarge)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        servers.forEach { srv ->
                            FilterChip(
                                selected = selectedServer?.id == srv.id,
                                onClick = { onSelectServer(srv.id) },
                                label = { Text(srv.name, maxLines = 1) },
                                modifier = Modifier.testTag("mcp_send_server_${srv.id}"),
                            )
                        }
                    }

                    if (rankedTools.isEmpty()) {
                        Text(
                            text = stringResource(R.string.mcp_send_no_tools),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        Text("Suggested Tools", style = MaterialTheme.typography.labelLarge)
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            rankedTools.take(6).forEachIndexed { idx, tool ->
                                val isSelected = selectedTool?.name == tool.name
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                                    else MaterialTheme.colorScheme.surfaceContainerLow,
                                    border = BorderStroke(
                                        1.dp,
                                        if (isSelected) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.outlineVariant,
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { chosenToolName = tool.name }
                                        .testTag("mcp_send_tool_${tool.name}"),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Text(
                                                    text = tool.name,
                                                    style = MaterialTheme.typography.labelMedium.copy(
                                                        fontFamily = JetBrainsMonoFontFamily,
                                                    ),
                                                    fontWeight = FontWeight.SemiBold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                if (idx == 0) {
                                                    Surface(
                                                        shape = MobantPillShape,
                                                        color = StatusSuccess.copy(alpha = 0.16f),
                                                    ) {
                                                        Text(
                                                            text = stringResource(R.string.mcp_send_suggested_badge),
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = StatusSuccess,
                                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                                                        )
                                                    }
                                                }
                                            }
                                            if (tool.description.isNotBlank()) {
                                                Text(
                                                    text = tool.description,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                        McpRiskBadge(risk = tool.risk)
                                    }
                                }
                            }
                        }

                        selectedTool?.let { tool ->
                            OutlinedTextField(
                                value = argsJson,
                                onValueChange = {
                                    argsJson = it
                                    jsonError = null
                                },
                                label = { Text("Prefilled JSON arguments") },
                                isError = jsonError != null,
                                supportingText = jsonError?.let { err -> { Text(err) } },
                                minLines = 3,
                                maxLines = 6,
                                textStyle = MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = JetBrainsMonoFontFamily,
                                ),
                                modifier = Modifier.fillMaxWidth().testTag("mcp_send_args_input"),
                            )
                            if (!canInvokeTool(tool.risk)) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        Icons.Filled.Lock,
                                        contentDescription = null,
                                        tint = StatusWarning,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Text(
                                        text = stringResource(R.string.mcp_viewer_blocked),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = StatusWarning,
                                    )
                                }
                            }
                            Text(
                                text = stringResource(R.string.mcp_send_safety_note),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (selectedServer != null && selectedTool != null) {
                val allowed = canInvokeTool(selectedTool.risk)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            val parsed = McpJsonRpcCodec.parseObjectMap(argsJson.ifBlank { "{}" })
                            if (parsed == null) {
                                jsonError = "Must be a valid JSON object."
                            } else {
                                onOpenInRunner(selectedServer, selectedTool, McpJsonRpcCodec.toJson(parsed))
                            }
                        },
                        modifier = Modifier.testTag("mcp_send_open_runner_button"),
                    ) {
                        Text(stringResource(R.string.mcp_send_open_runner))
                    }
                    Button(
                        enabled = allowed,
                        onClick = {
                            val parsed = McpJsonRpcCodec.parseObjectMap(argsJson.ifBlank { "{}" })
                            if (parsed == null) {
                                jsonError = "Must be a valid JSON object."
                            } else {
                                onRunNow(selectedServer, selectedTool, McpJsonRpcCodec.toJson(parsed))
                            }
                        },
                        modifier = Modifier.testTag("mcp_send_run_now_button"),
                    ) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.mcp_send_run_now))
                    }
                }
            } else {
                Button(
                    onClick = onOpenMcpApp,
                    modifier = Modifier.testTag("mcp_send_open_app_button"),
                ) {
                    Text(stringResource(R.string.mcp_hub_open_action))
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}
