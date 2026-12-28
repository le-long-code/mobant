package com.example.ui.mcp

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Warning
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
import com.example.data.mcp.McpEmailDraft
import com.example.data.mcp.McpEmailHelper
import com.example.data.mcp.McpToolDefinition
import com.example.data.mcp.McpToolRisk
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.StatusSuccess
import com.example.ui.theme.StatusWarning

/**
 * Global, schema-driven "Send Email via MCP" composer dialog.
 * Defaults `sandbox` / `dry_run` ON when supported, auto-attaches a per-draft
 * `idempotency_key`, warns on secret-like text in message bodies, enforces
 * VIEWER RBAC, and always routes execution through `McpServersController.sendEmailFromComposer`
 * (which delegates to Safe Mode confirmation).
 */
@Composable
fun McpEmailComposerDialog(
    initialDraft: McpEmailDraft,
    servers: List<McpServerEntity>,
    selectedServerId: Long?,
    emailToolsForServer: List<McpToolDefinition>,
    canInvokeTool: (McpToolRisk) -> Boolean,
    onSelectServer: (Long) -> Unit,
    onSend: (server: McpServerEntity, tool: McpToolDefinition, argsJson: String) -> Unit,
    onRequestSaveTemplate: (server: McpServerEntity, tool: McpToolDefinition, suggestedTitle: String, argsJson: String) -> Unit,
    onOpenMcpApp: () -> Unit,
    onDismiss: () -> Unit,
) {
    val selectedServer = servers.firstOrNull { it.id == selectedServerId } ?: servers.firstOrNull()
    var chosenToolName by remember(selectedServer?.id) { mutableStateOf<String?>(null) }
    val selectedTool = emailToolsForServer.firstOrNull { it.name == chosenToolName }
        ?: emailToolsForServer.firstOrNull()

    val mapping = remember(selectedTool?.name, selectedTool?.inputSchemaJson) {
        selectedTool?.let(McpEmailHelper::inspectSchema)
    }

    var draft by remember(initialDraft) { mutableStateOf(initialDraft) }
    var showValidationErrors by remember(initialDraft) { mutableStateOf(false) }

    val validationErrors = remember(draft) { McpEmailHelper.validateDraft(draft) }
    val secretWarnings = remember(draft.body) { McpEmailHelper.detectPotentialSecrets(draft.body) }
    val isSandboxActive = (mapping?.supportsSandboxOrDryRun == true) && draft.sandboxMode

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Filled.Email, contentDescription = null) },
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(stringResource(R.string.mcp_email_dialog_title))
                if (mapping?.supportsSandboxOrDryRun == true) {
                    val badgeColor = if (isSandboxActive) StatusSuccess else StatusWarning
                    Surface(
                        shape = MobantPillShape,
                        color = badgeColor.copy(alpha = 0.16f),
                        border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.45f)),
                    ) {
                        Text(
                            text = stringResource(
                                if (isSandboxActive) R.string.mcp_email_sandbox_badge else R.string.mcp_email_live_badge,
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = badgeColor,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 480.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "From ${draft.sourceMiniApp}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                if (servers.isEmpty()) {
                    Text(
                        text = stringResource(R.string.mcp_email_no_servers),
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
                                modifier = Modifier.testTag("mcp_email_server_${srv.id}"),
                            )
                        }
                    }

                    if (emailToolsForServer.isEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = stringResource(R.string.mcp_email_no_tools),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(12.dp),
                            )
                        }
                    } else {
                        if (emailToolsForServer.size > 1) {
                            Text("Email Tool", style = MaterialTheme.typography.labelLarge)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                emailToolsForServer.forEach { tool ->
                                    FilterChip(
                                        selected = selectedTool?.name == tool.name,
                                        onClick = { chosenToolName = tool.name },
                                        label = { Text(tool.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                        modifier = Modifier.testTag("mcp_email_tool_${tool.name}"),
                                    )
                                }
                            }
                        } else if (selectedTool != null) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = selectedTool.name,
                                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                McpRiskBadge(risk = selectedTool.risk)
                            }
                        }

                        val toError = if (showValidationErrors) validationErrors["to"] else null
                        OutlinedTextField(
                            value = draft.to,
                            onValueChange = { draft = draft.copy(to = it) },
                            label = { Text(stringResource(R.string.mcp_email_to_label)) },
                            placeholder = { Text("alice@example.com, bob@example.com") },
                            isError = toError != null,
                            supportingText = toError?.let { err -> { Text(err) } },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("mcp_email_to_input"),
                        )

                        if (mapping?.ccField != null) {
                            val ccError = if (showValidationErrors) validationErrors["cc"] else null
                            OutlinedTextField(
                                value = draft.cc,
                                onValueChange = { draft = draft.copy(cc = it) },
                                label = { Text(stringResource(R.string.mcp_email_cc_label)) },
                                isError = ccError != null,
                                supportingText = ccError?.let { err -> { Text(err) } },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth().testTag("mcp_email_cc_input"),
                            )
                        }

                        val subjectError = if (showValidationErrors) validationErrors["subject"] else null
                        OutlinedTextField(
                            value = draft.subject,
                            onValueChange = { draft = draft.copy(subject = it) },
                            label = { Text(stringResource(R.string.mcp_email_subject_label)) },
                            isError = subjectError != null,
                            supportingText = subjectError?.let { err -> { Text(err) } },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("mcp_email_subject_input"),
                        )

                        val bodyError = if (showValidationErrors) validationErrors["body"] else null
                        OutlinedTextField(
                            value = draft.body,
                            onValueChange = { draft = draft.copy(body = it) },
                            label = { Text(stringResource(R.string.mcp_email_body_label)) },
                            isError = bodyError != null,
                            supportingText = bodyError?.let { err -> { Text(err) } },
                            minLines = 4,
                            maxLines = 8,
                            modifier = Modifier.fillMaxWidth().testTag("mcp_email_body_input"),
                        )

                        if (mapping?.htmlBodyField != null) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = stringResource(R.string.mcp_email_html_label),
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.weight(1f),
                                )
                                Switch(
                                    checked = draft.isHtml,
                                    onCheckedChange = { draft = draft.copy(isHtml = it) },
                                    modifier = Modifier.testTag("mcp_email_html_switch"),
                                )
                            }
                        }

                        if (mapping?.supportsSandboxOrDryRun == true) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = stringResource(R.string.mcp_email_sandbox_label),
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.weight(1f),
                                )
                                Switch(
                                    checked = draft.sandboxMode,
                                    onCheckedChange = { draft = draft.copy(sandboxMode = it) },
                                    modifier = Modifier.testTag("mcp_email_sandbox_switch"),
                                )
                            }
                        }

                        if (mapping?.supportsIdempotency == true) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(start = 10.dp, end = 2.dp, top = 2.dp, bottom = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = stringResource(R.string.mcp_email_idempotency_label),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        Text(
                                            text = draft.idempotencyKey,
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    IconButton(
                                        onClick = { draft = draft.copy(idempotencyKey = McpEmailDraft.newIdempotencyKey()) },
                                        modifier = Modifier.testTag("mcp_email_regenerate_key_button"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Refresh,
                                            contentDescription = stringResource(R.string.mcp_email_regenerate_key_cd),
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                            }
                        }

                        if (secretWarnings.isNotEmpty()) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = StatusWarning.copy(alpha = 0.14f),
                                border = BorderStroke(1.dp, StatusWarning.copy(alpha = 0.45f)),
                                modifier = Modifier.fillMaxWidth().testTag("mcp_email_secret_warning"),
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Warning,
                                        contentDescription = null,
                                        tint = StatusWarning,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Text(
                                        text = secretWarnings.joinToString(" "),
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                            }
                        }

                        if (selectedTool != null && !canInvokeTool(selectedTool.risk)) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = StatusWarning.copy(alpha = 0.14f),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Lock,
                                        contentDescription = null,
                                        tint = StatusWarning,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Text(
                                        text = stringResource(R.string.mcp_viewer_blocked),
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                            }
                        }

                        Text(
                            text = stringResource(R.string.mcp_email_safety_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        },
        confirmButton = {
            if (selectedServer != null && selectedTool != null && mapping != null) {
                val allowed = canInvokeTool(selectedTool.risk)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            val argsJson = McpEmailHelper.buildEmailArgumentsJson(draft, mapping)
                            onRequestSaveTemplate(
                                selectedServer,
                                selectedTool,
                                McpEmailHelper.suggestTemplateTitle(draft),
                                argsJson,
                            )
                        },
                        modifier = Modifier.testTag("mcp_email_save_template_button"),
                    ) {
                        Icon(Icons.Filled.BookmarkAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.mcp_email_save_template))
                    }
                    Button(
                        enabled = allowed,
                        onClick = {
                            if (validationErrors.isNotEmpty()) {
                                showValidationErrors = true
                            } else {
                                val argsJson = McpEmailHelper.buildEmailArgumentsJson(draft, mapping)
                                onSend(selectedServer, selectedTool, argsJson)
                            }
                        },
                        modifier = Modifier.testTag("mcp_email_send_button"),
                    ) {
                        Icon(Icons.Filled.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            stringResource(
                                if (isSandboxActive) R.string.mcp_email_send_preview else R.string.mcp_email_send_live,
                            ),
                        )
                    }
                }
            } else {
                Button(
                    onClick = onOpenMcpApp,
                    modifier = Modifier.testTag("mcp_email_open_app_button"),
                ) {
                    Text(stringResource(R.string.mcp_email_open_app))
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}
