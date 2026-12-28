package com.example.ui.mcp

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.designsystem.MobantPillShape
import com.example.data.local.McpServerEntity
import com.example.data.mcp.McpJsonRpcCodec
import com.example.data.mcp.McpSchemaField
import com.example.data.mcp.McpSchemaFieldType
import com.example.data.mcp.McpSchemaFormModel
import com.example.data.mcp.McpToolDefinition
import com.example.data.mcp.McpToolRisk
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusSuccess
import com.example.ui.theme.StatusWarning

@Composable
fun McpRiskBadge(
    risk: McpToolRisk,
    modifier: Modifier = Modifier,
) {
    val color = when (risk) {
        McpToolRisk.READ_ONLY -> StatusSuccess
        McpToolRisk.MUTATING -> StatusWarning
        McpToolRisk.DESTRUCTIVE -> StatusError
    }
    Surface(
        shape = MobantPillShape,
        color = color.copy(alpha = 0.16f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.45f)),
        modifier = modifier,
    ) {
        Text(
            text = risk.displayName,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = color,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

@Composable
fun McpToolsTabPane(
    server: McpServerEntity,
    tools: List<McpToolDefinition>,
    selectedTool: McpToolDefinition?,
    canInvokeTool: (McpToolRisk) -> Boolean,
    isRunning: Boolean,
    activeRequestLabel: String,
    lastOutput: McpOutputPayload?,
    onSelectTool: (String) -> Unit,
    onRunTool: (McpToolDefinition, String) -> Unit,
    onCancelRequest: () -> Unit,
    onSaveOutput: (McpOutputPayload, openInTextStudio: Boolean) -> Unit,
    onCopiedNotice: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (tools.isEmpty()) {
        McpEmptyTabHint(
            title = "No tools discovered",
            description = "Tap Connect or Refresh to discover tools exposed by ${server.name}.",
            modifier = modifier,
        )
        return
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Horizontal tool selector chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            tools.forEach { tool ->
                val isSelected = selectedTool?.name == tool.name
                FilterChip(
                    selected = isSelected,
                    onClick = { onSelectTool(tool.name) },
                    label = {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(tool.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    },
                    modifier = Modifier.testTag("mcp_tool_chip_${tool.name}"),
                )
            }
        }

        selectedTool?.let { tool ->
            McpToolRunnerCard(
                tool = tool,
                allowed = canInvokeTool(tool.risk),
                isRunning = isRunning,
                activeRequestLabel = activeRequestLabel,
                onRun = { argsJson -> onRunTool(tool, argsJson) },
                onCancel = onCancelRequest,
            )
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
private fun McpToolRunnerCard(
    tool: McpToolDefinition,
    allowed: Boolean,
    isRunning: Boolean,
    activeRequestLabel: String,
    onRun: (String) -> Unit,
    onCancel: () -> Unit,
) {
    val fields = remember(tool.name, tool.inputSchemaJson) {
        McpSchemaFormModel.parseSchemaFields(tool.inputSchemaJson)
    }
    val formValues = remember(tool.name, tool.inputSchemaJson) {
        mutableStateMapOf<String, String>().apply {
            putAll(McpSchemaFormModel.initialValuesFor(fields))
        }
    }
    var fieldErrors by remember(tool.name) { mutableStateOf<Map<String, String>>(emptyMap()) }
    var useRawJson by remember(tool.name) { mutableStateOf(fields.isEmpty()) }
    var rawJsonText by remember(tool.name) { mutableStateOf("{}") }
    var rawJsonError by remember(tool.name) { mutableStateOf<String?>(null) }

    LaunchedEffect(useRawJson) {
        if (useRawJson && fields.isNotEmpty()) {
            val preview = McpSchemaFormModel.buildAndValidate(fields, formValues.toMap())
            if (preview.argumentsJson != null) {
                rawJsonText = McpJsonRpcCodec.prettyPrintJson(preview.argumentsJson)
            }
        }
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        tonalElevation = 2.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = tool.title.ifBlank { tool.name },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = tool.name,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                McpRiskBadge(risk = tool.risk)
            }

            if (tool.description.isNotBlank()) {
                Text(
                    text = tool.description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            // Form / Raw JSON toggle
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (useRawJson) "Raw JSON Arguments" else "Schema Form",
                    style = MaterialTheme.typography.labelLarge,
                )
                if (fields.isNotEmpty()) {
                    FilterChip(
                        selected = useRawJson,
                        onClick = { useRawJson = !useRawJson },
                        leadingIcon = {
                            Icon(Icons.Filled.Code, contentDescription = null, modifier = Modifier.size(16.dp))
                        },
                        label = { Text("Raw JSON") },
                        modifier = Modifier.testTag("mcp_raw_json_toggle"),
                    )
                }
            }

            if (useRawJson) {
                OutlinedTextField(
                    value = rawJsonText,
                    onValueChange = {
                        rawJsonText = it
                        rawJsonError = null
                    },
                    label = { Text("Arguments JSON object") },
                    isError = rawJsonError != null,
                    supportingText = rawJsonError?.let { err -> { Text(err) } },
                    minLines = 3,
                    maxLines = 8,
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                    modifier = Modifier.fillMaxWidth().testTag("mcp_raw_json_input"),
                )
            } else {
                fields.forEach { field ->
                    McpSchemaFieldInput(
                        field = field,
                        value = formValues[field.name].orEmpty(),
                        error = fieldErrors[field.name],
                        onValueChange = { updated ->
                            formValues[field.name] = updated
                            fieldErrors = fieldErrors - field.name
                        },
                    )
                }
            }

            if (!allowed) {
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
                            Icons.Filled.Lock,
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

            if (isRunning) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = activeRequestLabel.ifBlank { "Running…" },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedButton(
                        onClick = onCancel,
                        modifier = Modifier.testTag("mcp_cancel_tool_button"),
                    ) {
                        Icon(Icons.Filled.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.mcp_cancel_request))
                    }
                }
            } else {
                Button(
                    enabled = allowed,
                    onClick = {
                        if (useRawJson) {
                            val parsed = McpJsonRpcCodec.parseObjectMap(rawJsonText.ifBlank { "{}" })
                            if (parsed == null) {
                                rawJsonError = "Must be a valid JSON object (e.g., {\"key\":\"value\"})."
                            } else {
                                onRun(McpJsonRpcCodec.toJson(parsed))
                            }
                        } else {
                            val validation = McpSchemaFormModel.buildAndValidate(fields, formValues.toMap())
                            if (!validation.isValid) {
                                fieldErrors = validation.errors
                            } else {
                                onRun(validation.argumentsJson.orEmpty())
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth().testTag("mcp_run_tool_button"),
                ) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Run ${tool.name}")
                }
            }
        }
    }
}

@Composable
private fun McpSchemaFieldInput(
    field: McpSchemaField,
    value: String,
    error: String?,
    onValueChange: (String) -> Unit,
) {
    val labelText = if (field.required) "${field.name} *" else field.name
    when (field.type) {
        McpSchemaFieldType.BOOLEAN -> {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(labelText, style = MaterialTheme.typography.bodyMedium)
                    if (field.description.isNotBlank()) {
                        Text(
                            field.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Switch(
                    checked = value.equals("true", ignoreCase = true),
                    onCheckedChange = { onValueChange(it.toString()) },
                    modifier = Modifier.testTag("mcp_field_${field.name}"),
                )
            }
        }
        McpSchemaFieldType.ENUM -> {
            var expanded by remember { mutableStateOf(false) }
            Column(modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = { expanded = true },
                    modifier = Modifier.fillMaxWidth().testTag("mcp_field_${field.name}"),
                ) {
                    Text("$labelText: ${value.ifBlank { "Select…" }}")
                }
                DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                    field.enumOptions.forEach { option ->
                        DropdownMenuItem(
                            text = { Text(option) },
                            onClick = {
                                onValueChange(option)
                                expanded = false
                            },
                        )
                    }
                }
                if (error != null) {
                    Text(error, style = MaterialTheme.typography.bodySmall, color = StatusError)
                }
            }
        }
        else -> {
            val keyboardType = when (field.type) {
                McpSchemaFieldType.INTEGER -> KeyboardType.Number
                McpSchemaFieldType.NUMBER -> KeyboardType.Decimal
                else -> KeyboardType.Text
            }
            OutlinedTextField(
                value = value,
                onValueChange = onValueChange,
                label = { Text(labelText) },
                placeholder = if (field.description.isNotBlank()) {
                    { Text(field.description, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                } else {
                    null
                },
                isError = error != null,
                supportingText = if (error != null) {
                    { Text(error) }
                } else if (field.description.isNotBlank()) {
                    { Text(field.description) }
                } else {
                    null
                },
                singleLine = field.type != McpSchemaFieldType.JSON_RAW,
                minLines = if (field.type == McpSchemaFieldType.JSON_RAW) 2 else 1,
                keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
                textStyle = if (field.type == McpSchemaFieldType.JSON_RAW) {
                    MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily)
                } else {
                    MaterialTheme.typography.bodyMedium
                },
                modifier = Modifier.fillMaxWidth().testTag("mcp_field_${field.name}"),
            )
        }
    }
}

@Composable
fun McpOutputCard(
    output: McpOutputPayload,
    onSaveToWorkspace: () -> Unit,
    onOpenInTextStudio: () -> Unit,
    onCopiedNotice: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val clipboard = LocalClipboardManager.current
    val borderColor = if (output.isError) StatusError.copy(alpha = 0.5f) else MaterialTheme.colorScheme.outlineVariant
    Surface(
        shape = RoundedCornerShape(16.dp),
        tonalElevation = 1.dp,
        border = BorderStroke(1.dp, borderColor),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = output.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = if (output.isError) StatusError else MaterialTheme.colorScheme.onSurface,
                )
                if (output.durationMs > 0L) {
                    Text(
                        text = "${output.durationMs} ms",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = output.text,
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                    modifier = Modifier.padding(12.dp),
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = {
                        clipboard.setText(AnnotatedString(output.text))
                        onCopiedNotice("Copied output to clipboard.")
                    },
                    modifier = Modifier.testTag("mcp_copy_output_button"),
                ) {
                    Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.mcp_copy_output))
                }
                OutlinedButton(
                    onClick = onSaveToWorkspace,
                    modifier = Modifier.testTag("mcp_save_output_button"),
                ) {
                    Icon(Icons.Filled.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.mcp_save_to_workspace))
                }
                TextButton(
                    onClick = onOpenInTextStudio,
                    modifier = Modifier.testTag("mcp_open_text_studio_button"),
                ) {
                    Icon(Icons.Filled.EditNote, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.mcp_open_in_text_studio))
                }
            }
        }
    }
}

@Composable
fun McpEmptyTabHint(
    title: String,
    description: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                Icons.Filled.Description,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(28.dp),
            )
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(
                description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
