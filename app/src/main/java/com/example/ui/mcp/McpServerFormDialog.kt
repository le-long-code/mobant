package com.example.ui.mcp

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.McpServerEntity
import com.example.data.local.RemoteServerEntity
import com.example.data.mcp.McpAuthMode
import com.example.data.mcp.McpJsonRpcCodec
import com.example.data.mcp.McpServerConfigDraft
import com.example.data.mcp.McpToolRisk
import com.example.data.mcp.McpTransportType
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusWarning

@Composable
fun McpServerFormDialog(
    initialServer: McpServerEntity?,
    remoteSshServers: List<RemoteServerEntity>,
    hasExistingToken: Boolean,
    activeWorkspaceName: String,
    onSave: (McpServerConfigDraft) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember(initialServer) { mutableStateOf(initialServer?.name.orEmpty()) }
    var isPersonalGlobal by remember(initialServer) { mutableStateOf(initialServer?.workspaceId == null && initialServer != null) }
    var transportType by remember(initialServer) {
        mutableStateOf(McpTransportType.fromStored(initialServer?.transportType))
    }
    var endpointUrl by remember(initialServer) { mutableStateOf(initialServer?.endpointUrl.orEmpty()) }
    var allowCleartextHttp by remember(initialServer) { mutableStateOf(initialServer?.allowCleartextHttp ?: false) }
    var linkedRemoteId by remember(initialServer, remoteSshServers) {
        mutableStateOf(initialServer?.linkedRemoteServerId ?: remoteSshServers.firstOrNull()?.id)
    }
    var showRemotePicker by remember { mutableStateOf(false) }
    var stdioCommand by remember(initialServer) { mutableStateOf(initialServer?.stdioCommand.orEmpty()) }
    val stdioArgs = remember(initialServer) {
        mutableStateListOf<String>().apply {
            addAll(McpJsonRpcCodec.parseSshArgs(initialServer?.stdioArgsJson))
        }
    }
    var newArgInput by remember { mutableStateOf("") }
    var authMode by remember(initialServer) { mutableStateOf(McpAuthMode.fromStored(initialServer?.authMode)) }
    var bearerTokenInput by remember { mutableStateOf("") }
    var safeModeEnabled by remember(initialServer) { mutableStateOf(initialServer?.safeModeEnabled ?: true) }
    var timeoutSeconds by remember(initialServer) {
        mutableFloatStateOf((initialServer?.timeoutSeconds ?: 30).coerceIn(5, 180).toFloat())
    }

    val isHttpScheme = endpointUrl.trim().startsWith("http://", ignoreCase = true)
    val canSave = name.trim().isNotEmpty() && when (transportType) {
        McpTransportType.STREAMABLE_HTTP -> endpointUrl.trim().isNotEmpty()
        McpTransportType.SSH_STDIO -> linkedRemoteId != null && stdioCommand.trim().isNotEmpty()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(if (initialServer == null) R.string.mcp_add_server else R.string.mcp_edit_server),
                fontWeight = FontWeight.SemiBold,
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Server name") },
                    placeholder = { Text("e.g., Docs MCP or Prod SSH Tool") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("mcp_server_name_input"),
                )

                // Scope toggle: Workspace vs Personal/Global
                Text(
                    text = "Scope",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !isPersonalGlobal,
                        onClick = { isPersonalGlobal = false },
                        label = { Text(activeWorkspaceName.ifBlank { "Workspace" }) },
                        modifier = Modifier.testTag("mcp_scope_workspace_chip"),
                    )
                    FilterChip(
                        selected = isPersonalGlobal,
                        onClick = { isPersonalGlobal = true },
                        label = { Text("Personal (all workspaces)") },
                        modifier = Modifier.testTag("mcp_scope_personal_chip"),
                    )
                }

                // Transport selector
                Text(
                    text = "Transport",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    McpTransportType.entries.forEach { option ->
                        FilterChip(
                            selected = transportType == option,
                            onClick = { transportType = option },
                            label = { Text(option.displayName) },
                            modifier = Modifier.testTag("mcp_transport_${option.name.lowercase()}_chip"),
                        )
                    }
                }

                when (transportType) {
                    McpTransportType.STREAMABLE_HTTP -> {
                        OutlinedTextField(
                            value = endpointUrl,
                            onValueChange = { endpointUrl = it },
                            label = { Text("MCP Endpoint URL") },
                            placeholder = { Text("https://example.com/mcp") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("mcp_endpoint_url_input"),
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Allow HTTP (LAN only)", style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    "Disabled by default for security",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = allowCleartextHttp,
                                onCheckedChange = { allowCleartextHttp = it },
                                modifier = Modifier.testTag("mcp_allow_http_switch"),
                            )
                        }
                        if (allowCleartextHttp || isHttpScheme) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = StatusWarning.copy(alpha = 0.14f),
                                border = BorderStroke(1.dp, StatusWarning.copy(alpha = 0.45f)),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.Top,
                                ) {
                                    Icon(
                                        Icons.Filled.Warning,
                                        contentDescription = null,
                                        tint = StatusWarning,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Text(
                                        text = stringResource(R.string.mcp_http_warning),
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                            }
                        }

                        Text(
                            text = "Authentication",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            McpAuthMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = authMode == mode,
                                    onClick = { authMode = mode },
                                    label = {
                                        Text(
                                            when (mode) {
                                                McpAuthMode.NONE -> "None"
                                                McpAuthMode.BEARER -> "Bearer"
                                                McpAuthMode.OAUTH_PKCE -> "OAuth PKCE"
                                            },
                                        )
                                    },
                                    modifier = Modifier.testTag("mcp_auth_${mode.name.lowercase()}_chip"),
                                )
                            }
                        }
                        if (authMode == McpAuthMode.BEARER) {
                            OutlinedTextField(
                                value = bearerTokenInput,
                                onValueChange = { bearerTokenInput = it },
                                label = {
                                    Text(
                                        if (hasExistingToken) "Bearer token (leave blank to keep stored)" else "Bearer token (Vault encrypted)",
                                    )
                                },
                                visualTransformation = PasswordVisualTransformation(),
                                singleLine = true,
                                leadingIcon = {
                                    Icon(Icons.Filled.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
                                },
                                modifier = Modifier.fillMaxWidth().testTag("mcp_bearer_token_input"),
                            )
                        } else if (authMode == McpAuthMode.OAUTH_PKCE) {
                            Text(
                                text = "Uses OAuth 2.1 Authorization Code + PKCE (S256) with RFC 9728 metadata discovery and Keystore-encrypted token storage.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    McpTransportType.SSH_STDIO -> {
                        if (remoteSshServers.isEmpty()) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.errorContainer,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = "Add an SSH server in the Remote Servers mini-app first to tunnel MCP stdio securely with TOFU pinning.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.padding(10.dp),
                                )
                            }
                        } else {
                            val selectedRemote = remoteSshServers.firstOrNull { it.id == linkedRemoteId }
                            OutlinedButton(
                                onClick = { showRemotePicker = true },
                                modifier = Modifier.fillMaxWidth().testTag("mcp_ssh_remote_picker"),
                            ) {
                                Text(
                                    selectedRemote?.let { "SSH Host: ${it.name} (${it.host}:${it.sshPort})" }
                                        ?: "Select SSH Host",
                                )
                            }
                            DropdownMenu(
                                expanded = showRemotePicker,
                                onDismissRequest = { showRemotePicker = false },
                            ) {
                                remoteSshServers.forEach { remote ->
                                    DropdownMenuItem(
                                        text = { Text("${remote.name} — ${remote.username}@${remote.host}:${remote.sshPort}") },
                                        onClick = {
                                            linkedRemoteId = remote.id
                                            showRemotePicker = false
                                        },
                                    )
                                }
                            }
                        }

                        OutlinedTextField(
                            value = stdioCommand,
                            onValueChange = { stdioCommand = it },
                            label = { Text("Executable path or command") },
                            placeholder = { Text("e.g., npx or /usr/local/bin/my-mcp") },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                            modifier = Modifier.fillMaxWidth().testTag("mcp_stdio_executable_input"),
                        )

                        Text(
                            text = "Arguments (strictly POSIX-quoted individually)",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        stdioArgs.forEachIndexed { index, arg ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text(
                                        text = arg,
                                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    )
                                }
                                IconButton(
                                    onClick = { stdioArgs.removeAt(index) },
                                    modifier = Modifier.testTag("mcp_stdio_remove_arg_$index"),
                                ) {
                                    Icon(
                                        Icons.Filled.Delete,
                                        contentDescription = "Remove argument $arg",
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedTextField(
                                value = newArgInput,
                                onValueChange = { newArgInput = it },
                                label = { Text("Add argument") },
                                placeholder = { Text("e.g., -y") },
                                singleLine = true,
                                modifier = Modifier.weight(1f).testTag("mcp_stdio_new_arg_input"),
                            )
                            IconButton(
                                onClick = {
                                    val trimmed = newArgInput.trim()
                                    if (trimmed.isNotEmpty()) {
                                        stdioArgs.add(trimmed)
                                        newArgInput = ""
                                    }
                                },
                                modifier = Modifier.testTag("mcp_stdio_add_arg_button"),
                            ) {
                                Icon(Icons.Filled.Add, contentDescription = "Add argument")
                            }
                        }
                    }
                }

                // Safe Mode & Timeout
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Safe Mode confirmations", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "Confirm workspace, user, risk & JSON args before non-read-only tools",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = safeModeEnabled,
                        onCheckedChange = { safeModeEnabled = it },
                        modifier = Modifier.testTag("mcp_safe_mode_switch"),
                    )
                }

                Column {
                    Text(
                        text = "Request timeout: ${timeoutSeconds.toInt()}s",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Slider(
                        value = timeoutSeconds,
                        onValueChange = { timeoutSeconds = it },
                        valueRange = 5f..180f,
                        modifier = Modifier.testTag("mcp_timeout_slider"),
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = canSave,
                onClick = {
                    val tokenToSave = when (authMode) {
                        McpAuthMode.BEARER -> bearerTokenInput.takeIf { it.isNotBlank() }
                        else -> null
                    }
                    val draftArgs = stdioArgs.toList().let { list ->
                        val pending = newArgInput.trim()
                        if (pending.isNotEmpty()) list + pending else list
                    }
                    onSave(
                        McpServerConfigDraft(
                            id = initialServer?.id ?: 0L,
                            name = name.trim(),
                            isPersonalGlobal = isPersonalGlobal,
                            transportType = transportType,
                            endpointUrl = endpointUrl.trim(),
                            allowCleartextHttp = allowCleartextHttp,
                            linkedRemoteServerId = linkedRemoteId,
                            stdioCommand = stdioCommand.trim(),
                            stdioArgs = draftArgs,
                            authMode = if (transportType == McpTransportType.SSH_STDIO) McpAuthMode.NONE else authMode,
                            bearerTokenInput = tokenToSave,
                            customHeaders = McpJsonRpcCodec.parseCustomHeaders(initialServer?.customHeadersJson),
                            safeModeEnabled = safeModeEnabled,
                            timeoutSeconds = timeoutSeconds.toInt(),
                        ),
                    )
                },
                modifier = Modifier.testTag("mcp_save_server_button"),
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
fun McpSafeModeConfirmDialog(
    request: McpSafeModeConfirmRequest,
    onConfirm: () -> Unit,
    onDryRun: (() -> Unit)? = null,
    onCancel: () -> Unit,
) {
    val isDestructive = request.tool.risk == McpToolRisk.DESTRUCTIVE
    val tint = if (isDestructive) StatusError else StatusWarning
    AlertDialog(
        onDismissRequest = onCancel,
        icon = {
            Icon(
                imageVector = if (isDestructive) Icons.Filled.Warning else Icons.Filled.Security,
                contentDescription = null,
                tint = tint,
            )
        },
        title = { Text(stringResource(R.string.mcp_safe_mode_title), fontWeight = FontWeight.SemiBold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    McpRiskBadge(risk = request.tool.risk)
                    Text(
                        text = request.tool.name,
                        style = MaterialTheme.typography.titleSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text("Workspace: ${request.workspaceName}", style = MaterialTheme.typography.bodySmall)
                        Text("User: ${request.userName}", style = MaterialTheme.typography.bodySmall)
                        Text("Server: ${request.server.name}", style = MaterialTheme.typography.bodySmall)
                    }
                }
                Text(
                    text = "Arguments (secrets redacted):",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    border = BorderStroke(1.dp, tint.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = request.prettyRedactedArgs,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        modifier = Modifier.padding(10.dp),
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = if (isDestructive) {
                    ButtonDefaults.buttonColors(containerColor = StatusError)
                } else {
                    ButtonDefaults.buttonColors()
                },
                modifier = Modifier.testTag("mcp_safe_mode_confirm_button"),
            ) {
                Text(stringResource(R.string.mcp_safe_mode_execute))
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onCancel) { Text("Cancel") }
                if (onDryRun != null) {
                    OutlinedButton(
                        onClick = onDryRun,
                        modifier = Modifier.testTag("mcp_safe_mode_dry_run_button"),
                    ) {
                        Text(stringResource(R.string.mcp_safe_mode_dry_run))
                    }
                }
            }
        },
    )
}

@Composable
fun McpOAuthSignInDialog(
    prompt: McpOAuthPromptState,
    onLaunchBrowser: (clientId: String) -> Unit,
    onDismiss: () -> Unit,
) {
    var clientId by remember(prompt.server.id) { mutableStateOf("mobant-android") }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Filled.Lock, contentDescription = null) },
        title = { Text("OAuth 2.1 Sign-In Required") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "${prompt.server.name} returned HTTP 401. MOBANT will launch your browser using PKCE (S256) and store the resulting token encrypted in the Android Keystore.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                OutlinedTextField(
                    value = clientId,
                    onValueChange = { clientId = it },
                    label = { Text("OAuth Client ID") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("mcp_oauth_client_id_input"),
                )
                Text(
                    text = "Redirect URI: ${McpServersController.OAUTH_REDIRECT_URI}",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            Button(
                enabled = !prompt.isInProgress,
                onClick = { onLaunchBrowser(clientId) },
                modifier = Modifier.testTag("mcp_oauth_launch_button"),
            ) {
                Spacer(Modifier.width(2.dp))
                Text(if (prompt.isInProgress) "Opening…" else stringResource(R.string.mcp_oauth_sign_in))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}
