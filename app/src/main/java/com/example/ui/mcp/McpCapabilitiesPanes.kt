package com.example.ui.mcp

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.designsystem.MobantPillShape
import com.example.data.local.McpActivityLogEntity
import com.example.data.local.McpServerEntity
import com.example.data.mcp.McpActivityStatus
import com.example.data.mcp.McpPromptDefinition
import com.example.data.mcp.McpResourceDefinition
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusSuccess
import com.example.ui.theme.StatusWarning
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun McpResourcesTabPane(
    server: McpServerEntity,
    resources: List<McpResourceDefinition>,
    selectedResourceUri: String?,
    isRunning: Boolean,
    lastOutput: McpOutputPayload?,
    onReadResource: (String) -> Unit,
    onSaveOutput: (McpOutputPayload, openInTextStudio: Boolean) -> Unit,
    onCopiedNotice: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (resources.isEmpty()) {
        McpEmptyTabHint(
            title = "No resources exposed",
            description = "${server.name} does not list any readable resources yet. Tap Refresh after connecting.",
            modifier = modifier,
        )
        return
    }
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (isRunning) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
        resources.forEach { res ->
            val selected = selectedResourceUri == res.uri
            Surface(
                shape = RoundedCornerShape(14.dp),
                tonalElevation = if (selected) 3.dp else 1.dp,
                border = BorderStroke(
                    1.dp,
                    if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onReadResource(res.uri) }
                    .testTag("mcp_resource_row_${res.name}"),
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        Icons.Filled.Description,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp),
                    )
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = res.name.ifBlank { res.uri },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = res.uri,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (res.description.isNotBlank()) {
                            Text(
                                text = res.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Icon(
                        Icons.Filled.Download,
                        contentDescription = "Read resource ${res.name}",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
        lastOutput?.let { output ->
            McpOutputCard(
                output = output,
                onSaveToWorkspace = { onSaveOutput(output, false) },
                onOpenInTextStudio = { onSaveOutput(output, true) },
                onCopiedNotice = onCopiedNotice,
            )
        }
    }
}

@Composable
fun McpPromptsTabPane(
    server: McpServerEntity,
    prompts: List<McpPromptDefinition>,
    isRunning: Boolean,
    lastOutput: McpOutputPayload?,
    onFetchPrompt: (String, Map<String, String>) -> Unit,
    onSaveOutput: (McpOutputPayload, openInTextStudio: Boolean) -> Unit,
    onCopiedNotice: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (prompts.isEmpty()) {
        McpEmptyTabHint(
            title = "No prompts exposed",
            description = "${server.name} has no prompt templates cached yet.",
            modifier = modifier,
        )
        return
    }
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (isRunning) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
        prompts.forEach { prompt ->
            val argValues = remember(prompt.name) { mutableStateMapOf<String, String>() }
            Surface(
                shape = RoundedCornerShape(14.dp),
                tonalElevation = 1.dp,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            Icons.Filled.ChatBubbleOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = prompt.name,
                            style = MaterialTheme.typography.titleSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    if (prompt.description.isNotBlank()) {
                        Text(
                            text = prompt.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    prompt.arguments.forEach { arg ->
                        OutlinedTextField(
                            value = argValues[arg.name].orEmpty(),
                            onValueChange = { argValues[arg.name] = it },
                            label = { Text(if (arg.required) "${arg.name} *" else arg.name) },
                            placeholder = if (arg.description.isNotBlank()) {
                                { Text(arg.description) }
                            } else {
                                null
                            },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("mcp_prompt_arg_${prompt.name}_${arg.name}"),
                        )
                    }
                    Button(
                        enabled = !isRunning && prompt.arguments.all { !it.required || !argValues[it.name].isNullOrBlank() },
                        onClick = { onFetchPrompt(prompt.name, argValues.toMap()) },
                        modifier = Modifier.testTag("mcp_fetch_prompt_${prompt.name}"),
                    ) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Load Prompt")
                    }
                }
            }
        }
        lastOutput?.let { output ->
            McpOutputCard(
                output = output,
                onSaveToWorkspace = { onSaveOutput(output, false) },
                onOpenInTextStudio = { onSaveOutput(output, true) },
                onCopiedNotice = onCopiedNotice,
            )
        }
    }
}

@Composable
fun McpActivityTabPane(
    logs: List<McpActivityLogEntity>,
    onClearLogs: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val formatter = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (logs.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Recent calls (secrets redacted)",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(
                    onClick = onClearLogs,
                    modifier = Modifier.testTag("mcp_clear_logs_button"),
                ) {
                    Icon(Icons.Filled.DeleteSweep, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.mcp_clear_activity))
                }
            }
        }

        if (logs.isEmpty()) {
            McpEmptyTabHint(
                title = "No activity yet",
                description = "Connections, tool runs, resource reads, and prompt loads appear here with sensitive fields redacted.",
            )
            return@Column
        }

        logs.forEach { log ->
            val status = McpActivityStatus.fromStored(log.status)
            val tint = when (status) {
                McpActivityStatus.SUCCESS -> StatusSuccess
                McpActivityStatus.DENIED -> StatusWarning
                McpActivityStatus.CANCELLED -> MaterialTheme.colorScheme.outline
                McpActivityStatus.FAILED -> StatusError
            }
            Surface(
                shape = RoundedCornerShape(12.dp),
                tonalElevation = 1.dp,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f),
                        ) {
                            Surface(
                                shape = MobantPillShape,
                                color = tint.copy(alpha = 0.16f),
                            ) {
                                Text(
                                    text = status.displayName,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = tint,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                )
                            }
                            Text(
                                text = "${log.kind} • ${log.targetName}",
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            text = "${formatter.format(Date(log.timestampEpochMs))} · ${log.durationMs}ms",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (log.redactedSummary.isNotBlank()) {
                        Text(
                            text = log.redactedSummary,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}
