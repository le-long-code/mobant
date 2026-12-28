package com.example.ui.mcp

import androidx.compose.runtime.Immutable
import com.example.data.local.McpActivityLogEntity
import com.example.data.local.McpCachedCapabilityEntity
import com.example.data.local.McpServerEntity
import com.example.data.local.RemoteServerEntity
import com.example.data.mcp.McpCapabilityKind
import com.example.data.mcp.McpEmailDraft
import com.example.data.mcp.McpEmailHelper
import com.example.data.mcp.McpJsonRpcCodec
import com.example.data.mcp.McpPromptDefinition
import com.example.data.mcp.McpPromptResult
import com.example.data.mcp.McpRateLimitStatus
import com.example.data.mcp.McpResourceContent
import com.example.data.mcp.McpResourceDefinition
import com.example.data.mcp.McpSchemaFormModel
import com.example.data.mcp.McpServerInfo
import com.example.data.mcp.McpServerStatus
import com.example.data.mcp.McpToolCallResult
import com.example.data.mcp.McpToolDefinition
import com.example.data.mcp.McpToolPreset
import com.example.data.mcp.McpToolRisk
import com.example.data.mcp.McpToolRiskFilter
import com.example.data.mcp.SendToMcpRequest
import com.example.data.remote.TofuPromptState
import com.example.data.repository.McpRepository

enum class McpDetailTab(val label: String) {
    TOOLS("Tools"),
    RESOURCES("Resources"),
    PROMPTS("Prompts"),
    ACTIVITY("Activity"),
}

@Immutable
data class McpSafeModeConfirmRequest(
    val server: McpServerEntity,
    val tool: McpToolDefinition,
    val rawArgumentsJson: String,
    val prettyRedactedArgs: String,
    val workspaceName: String,
    val userName: String,
)

@Immutable
data class McpOAuthPromptState(
    val server: McpServerEntity,
    val resourceMetadataUrl: String?,
    val wwwAuthenticateHeader: String?,
    val isInProgress: Boolean = false,
)

enum class McpOutputViewMode(val label: String) {
    TEXT("Text"),
    STRUCTURED_JSON("Structured JSON"),
}

@Immutable
data class McpOutputPayload(
    val title: String,
    val suggestedFileName: String,
    val mimeType: String,
    val text: String,
    val textOnly: String = text,
    val structuredJson: String? = null,
    val isError: Boolean = false,
    val durationMs: Long = 0L,
    val targetLabel: String = "",
)

@Immutable
data class McpServersUiState(
    val servers: List<McpServerEntity> = emptyList(),
    val selectedServerId: Long? = null,
    val remoteSshServers: List<RemoteServerEntity> = emptyList(),
    val activeTab: McpDetailTab = McpDetailTab.TOOLS,
    val capabilities: List<McpCachedCapabilityEntity> = emptyList(),
    val activityLogs: List<McpActivityLogEntity> = emptyList(),
    val connectedServerIds: Set<Long> = emptySet(),
    val isConnecting: Boolean = false,
    val isRefreshing: Boolean = false,
    val isRunningRequest: Boolean = false,
    val activeRequestLabel: String = "",
    val connectionError: String? = null,
    val selectedToolName: String? = null,
    val selectedResourceUri: String? = null,
    val selectedPromptName: String? = null,
    val lastOutput: McpOutputPayload? = null,
    val pendingSafeModeConfirm: McpSafeModeConfirmRequest? = null,
    val pendingTofuPrompt: TofuPromptState? = null,
    val pendingOAuthPrompt: McpOAuthPromptState? = null,
    val searchQuery: String = "",
    val toolRiskFilter: McpToolRiskFilter = McpToolRiskFilter.ALL,
    val toolPrefixFilter: String? = null,
    val rateLimitsByServerId: Map<Long, McpRateLimitStatus> = emptyMap(),
    val presets: List<McpToolPreset> = emptyList(),
    val pendingSendToMcp: SendToMcpRequest? = null,
    val sendToMcpTargetServerId: Long? = null,
    val sendToMcpTools: List<McpToolDefinition> = emptyList(),
    val pendingToolPrefill: Pair<String, String>? = null,
    val pendingEmailDraft: McpEmailDraft? = null,
    val emailTargetServerId: Long? = null,
    val emailToolsForServer: List<McpToolDefinition> = emptyList(),
) {
    val selectedServer: McpServerEntity?
        get() = servers.firstOrNull { it.id == selectedServerId } ?: servers.firstOrNull()

    val selectedServerInfo: McpServerInfo?
        get() = McpJsonRpcCodec.parseServerInfoJson(selectedServer?.serverInfoJson)

    val selectedServerRateLimit: McpRateLimitStatus?
        get() = selectedServer?.id?.let { rateLimitsByServerId[it] }

    val hubPinnedPresets: List<McpToolPreset>
        get() = presets.filter { it.pinToHub }

    val selectedServerPresets: List<McpToolPreset>
        get() = selectedServer?.id?.let { sid -> presets.filter { it.serverId == sid } }.orEmpty()

    val isSelectedConnected: Boolean
        get() = selectedServer?.id?.let { it in connectedServerIds } == true

    val tools: List<McpToolDefinition>
        get() = capabilities
            .filter { it.kind == McpCapabilityKind.TOOL.name }
            .map(McpRepository::entityToTool)

    val selectedServerEmailTools: List<McpToolDefinition>
        get() = McpEmailHelper.findEmailTools(tools)

    val availableToolPrefixes: List<String>
        get() = McpSchemaFormModel.extractToolPrefixes(tools.map { it.name })

    val filteredTools: List<McpToolDefinition>
        get() = filterTools(
            tools = tools,
            query = searchQuery,
            riskFilter = toolRiskFilter,
            prefixFilter = toolPrefixFilter,
        )

    val resources: List<McpResourceDefinition>
        get() = capabilities
            .filter { it.kind == McpCapabilityKind.RESOURCE.name }
            .map(McpRepository::entityToResource)

    val prompts: List<McpPromptDefinition>
        get() = capabilities
            .filter { it.kind == McpCapabilityKind.PROMPT.name }
            .map { entity ->
                val rawArgs = McpJsonRpcCodec.parseObjectMap("{\"args\":${entity.schemaJson}}")
                val argsList = (rawArgs?.get("args") as? List<*>).orEmpty().mapNotNull { entry ->
                    val map = entry as? Map<*, *> ?: return@mapNotNull null
                    val argName = (map["name"] as? String)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    com.example.data.mcp.McpPromptArgument(
                        name = argName,
                        description = (map["description"] as? String).orEmpty(),
                        required = map["required"] as? Boolean ?: false,
                    )
                }
                McpPromptDefinition(
                    name = entity.name,
                    description = entity.description,
                    arguments = argsList,
                )
            }

    val selectedTool: McpToolDefinition?
        get() = filteredTools.firstOrNull { it.name == selectedToolName }
            ?: tools.firstOrNull { it.name == selectedToolName }
            ?: filteredTools.firstOrNull()
            ?: tools.firstOrNull()

    val selectedResource: McpResourceDefinition?
        get() = resources.firstOrNull { it.uri == selectedResourceUri } ?: resources.firstOrNull()

    val selectedPrompt: McpPromptDefinition?
        get() = prompts.firstOrNull { it.name == selectedPromptName } ?: prompts.firstOrNull()

    fun statusFor(server: McpServerEntity): McpServerStatus = when {
        server.id in connectedServerIds -> McpServerStatus.CONNECTED
        else -> McpServerStatus.fromStored(server.status)
    }

    fun formatToolResult(toolName: String, result: McpToolCallResult, durationMs: Long): McpOutputPayload {
        val combined = result.combinedText()
        val prettyStructured = result.structuredJson?.takeIf { it.isNotBlank() }
            ?.let(McpJsonRpcCodec::prettyPrintJson)
        val textOnlyBody = when {
            combined.isNotBlank() -> combined
            prettyStructured != null -> prettyStructured
            else -> McpJsonRpcCodec.prettyPrintJson(result.rawJson)
        }
        val textBody = buildString {
            if (combined.isNotBlank()) append(combined)
            if (prettyStructured != null) {
                if (isNotEmpty()) append("\n\n--- Structured JSON ---\n")
                append(prettyStructured)
            }
            if (isEmpty()) {
                append(McpJsonRpcCodec.prettyPrintJson(result.rawJson))
            }
        }
        val isJson = textBody.trimStart().startsWith("{") || textBody.trimStart().startsWith("[")
        val ext = if (isJson) "json" else "txt"
        val mime = if (isJson) "application/json" else "text/plain"
        return McpOutputPayload(
            title = "Tool: $toolName",
            suggestedFileName = "${toolName}_output.$ext",
            mimeType = mime,
            text = textBody,
            textOnly = textOnlyBody,
            structuredJson = prettyStructured,
            isError = result.isError,
            durationMs = durationMs,
            targetLabel = toolName,
        )
    }

    fun formatResourceContents(uri: String, contents: List<McpResourceContent>, durationMs: Long): McpOutputPayload {
        val body = contents.joinToString("\n\n") { item ->
            when {
                !item.text.isNullOrEmpty() -> item.text
                !item.blobBase64.isNullOrEmpty() -> "[Binary resource ${item.mimeType}: ${item.blobBase64.length} base64 chars]"
                else -> "[Empty resource]"
            }
        }.ifEmpty { "[No resource contents returned]" }
        val mime = contents.firstOrNull()?.mimeType?.ifBlank { "text/plain" } ?: "text/plain"
        val leafName = uri.substringAfterLast('/').substringBefore('?').ifBlank { "resource.txt" }
        return McpOutputPayload(
            title = "Resource: $leafName",
            suggestedFileName = leafName,
            mimeType = mime,
            text = body,
            durationMs = durationMs,
            targetLabel = uri,
        )
    }

    fun formatPromptResult(promptName: String, result: McpPromptResult, durationMs: Long): McpOutputPayload {
        val body = buildString {
            if (result.description.isNotBlank()) {
                append("# ").append(result.description).append("\n\n")
            }
            result.messages.forEach { msg ->
                append("[").append(msg.role.uppercase()).append("]\n")
                append(msg.text).append("\n\n")
            }
        }.trim().ifEmpty { "[No prompt messages returned]" }
        return McpOutputPayload(
            title = "Prompt: $promptName",
            suggestedFileName = "${promptName}_prompt.md",
            mimeType = "text/markdown",
            text = body,
            durationMs = durationMs,
            targetLabel = promptName,
        )
    }

    companion object {
        fun riskSortOrder(risk: McpToolRisk): Int = when (risk) {
            McpToolRisk.READ_ONLY -> 0
            McpToolRisk.MUTATING -> 1
            McpToolRisk.DESTRUCTIVE -> 2
        }

        fun filterTools(
            tools: List<McpToolDefinition>,
            query: String,
            riskFilter: McpToolRiskFilter,
            prefixFilter: String?,
        ): List<McpToolDefinition> {
            val normalizedQuery = query.trim().lowercase()
            return tools.filter { tool ->
                val matchesRisk = when (riskFilter) {
                    McpToolRiskFilter.ALL -> true
                    McpToolRiskFilter.READ_ONLY -> tool.risk == McpToolRisk.READ_ONLY
                    McpToolRiskFilter.MUTATING -> tool.risk == McpToolRisk.MUTATING
                    McpToolRiskFilter.DESTRUCTIVE -> tool.risk == McpToolRisk.DESTRUCTIVE
                    McpToolRiskFilter.DRY_RUN -> tool.supportsDryRun
                }
                val matchesPrefix = prefixFilter.isNullOrBlank() ||
                    tool.name.startsWith("${prefixFilter}_") ||
                    tool.name.startsWith("${prefixFilter}:") ||
                    tool.name.startsWith("${prefixFilter}.") ||
                    tool.name.startsWith("${prefixFilter}/") ||
                    tool.name == prefixFilter
                val matchesQuery = normalizedQuery.isEmpty() ||
                    tool.name.lowercase().contains(normalizedQuery) ||
                    tool.title.lowercase().contains(normalizedQuery) ||
                    tool.description.lowercase().contains(normalizedQuery)
                matchesRisk && matchesPrefix && matchesQuery
            }
        }
    }
}
