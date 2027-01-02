package com.example.data.mcp

import androidx.compose.runtime.Immutable

const val MCP_PROTOCOL_VERSION = "2025-03-26"
const val MCP_MAX_TEXT_RESPONSE_BYTES: Long = 5L * 1024L * 1024L // 5 MB
const val MCP_MAX_RESOURCE_DOWNLOAD_BYTES: Long = 50L * 1024L * 1024L // 50 MB

enum class McpTransportType(val displayName: String) {
    STREAMABLE_HTTP("Streamable HTTP"),
    SSH_STDIO("SSH stdio"),
    ;

    companion object {
        fun fromStored(raw: String?): McpTransportType =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: STREAMABLE_HTTP
    }
}

enum class McpAuthMode(val displayName: String) {
    NONE("None"),
    BEARER("Bearer Token"),
    OAUTH_PKCE("OAuth 2.1 (PKCE)"),
    ;

    companion object {
        fun fromStored(raw: String?): McpAuthMode =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: NONE
    }
}

enum class McpServerStatus(val displayName: String) {
    IDLE("Idle"),
    CONNECTED("Connected"),
    AUTH_REQUIRED("Auth Required"),
    FAILED("Failed"),
    ;

    companion object {
        fun fromStored(raw: String?): McpServerStatus =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: IDLE
    }
}

enum class McpCapabilityKind {
    TOOL,
    RESOURCE,
    PROMPT,
    ;

    companion object {
        fun fromStored(raw: String?): McpCapabilityKind =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: TOOL
    }
}

enum class McpToolRisk(val displayName: String) {
    READ_ONLY("READ-ONLY"),
    MUTATING("MUTATING"),
    DESTRUCTIVE("DESTRUCTIVE"),
    ;

    val isMutating: Boolean
        get() = this != READ_ONLY
}

enum class McpActivityKind(val displayName: String) {
    CONNECT("Connect"),
    LIST("Discover"),
    TOOL_CALL("Tool Call"),
    RESOURCE_READ("Resource Read"),
    PROMPT_GET("Prompt"),
    ;

    companion object {
        fun fromStored(raw: String?): McpActivityKind =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: TOOL_CALL
    }
}

enum class McpActivityStatus(val displayName: String) {
    SUCCESS("Success"),
    FAILED("Failed"),
    CANCELLED("Cancelled"),
    DENIED("Denied"),
    ;

    companion object {
        fun fromStored(raw: String?): McpActivityStatus =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: FAILED
    }
}

@Immutable
data class JsonRpcError(
    val code: Int,
    val message: String,
    val dataJson: String? = null,
)

@Immutable
data class JsonRpcResponse(
    val id: String?,
    val resultJson: String?,
    val error: JsonRpcError?,
) {
    val isSuccess: Boolean
        get() = error == null && resultJson != null
}

enum class McpTokenExpiryLevel {
    ACTIVE,
    EXPIRING_SOON,
    EXPIRED,
}

@Immutable
data class McpTokenExpiryStatus(
    val isoTimestamp: String,
    val level: McpTokenExpiryLevel,
    val label: String,
)

@Immutable
data class McpRateLimitStatus(
    val limit: Int? = null,
    val remaining: Int? = null,
    val resetRaw: String? = null,
) {
    val isLowQuota: Boolean
        get() = remaining != null && limit != null && limit > 0 && remaining <= maxOf(10, limit / 10)

    fun formatLabel(): String = when {
        limit != null && remaining != null -> "Quota $remaining/$limit"
        remaining != null -> "Quota $remaining left"
        limit != null -> "Limit $limit"
        else -> ""
    }
}

enum class McpToolRiskFilter(val label: String) {
    ALL("All"),
    READ_ONLY("Read-Only"),
    MUTATING("Mutating"),
    DESTRUCTIVE("Destructive"),
    DRY_RUN("Dry-Run"),
}

@Immutable
data class McpServerInfo(
    val name: String,
    val version: String,
    val protocolVersion: String = MCP_PROTOCOL_VERSION,
    val supportsTools: Boolean = false,
    val supportsResources: Boolean = false,
    val supportsPrompts: Boolean = false,
    val instructions: String = "",
    val tokenExpiresAtIso: String? = null,
)

@Immutable
data class McpToolAnnotations(
    val title: String? = null,
    val readOnlyHint: Boolean? = null,
    val destructiveHint: Boolean? = null,
    val idempotentHint: Boolean? = null,
    val openWorldHint: Boolean? = null,
)

@Immutable
data class McpToolDefinition(
    val name: String,
    val title: String,
    val description: String,
    val inputSchemaJson: String,
    val annotations: McpToolAnnotations = McpToolAnnotations(),
    val outputSchemaJson: String? = null,
) {
    val risk: McpToolRisk
        get() = McpUrlAndSecurityValidator.classifyToolRisk(annotations, name)

    val supportsDryRun: Boolean
        get() = McpSchemaFormModel.hasDryRunParameter(inputSchemaJson)

    val isIdempotent: Boolean
        get() = annotations.idempotentHint == true

    val isOpenWorld: Boolean
        get() = annotations.openWorldHint == true
}

@Immutable
data class McpResourceDefinition(
    val uri: String,
    val name: String,
    val description: String,
    val mimeType: String,
)

@Immutable
data class McpResourceContent(
    val uri: String,
    val mimeType: String,
    val text: String? = null,
    val blobBase64: String? = null,
)

@Immutable
data class McpPromptArgument(
    val name: String,
    val description: String,
    val required: Boolean,
)

@Immutable
data class McpPromptDefinition(
    val name: String,
    val description: String,
    val arguments: List<McpPromptArgument>,
)

@Immutable
data class McpPromptMessage(
    val role: String,
    val contentType: String,
    val text: String,
)

@Immutable
data class McpPromptResult(
    val description: String,
    val messages: List<McpPromptMessage>,
)

@Immutable
data class McpToolCallContent(
    val type: String,
    val text: String? = null,
    val mimeType: String? = null,
    val dataBase64: String? = null,
    val uri: String? = null,
)

@Immutable
data class McpToolCallResult(
    val isError: Boolean,
    val content: List<McpToolCallContent>,
    val structuredJson: String? = null,
    val rawJson: String,
) {
    fun combinedText(): String = content
        .mapNotNull { item ->
            when {
                !item.text.isNullOrEmpty() -> item.text
                !item.uri.isNullOrEmpty() -> "[resource: ${item.uri}]"
                !item.dataBase64.isNullOrEmpty() -> "[binary ${item.mimeType ?: "data"}: ${item.dataBase64.length} b64 chars]"
                else -> null
            }
        }
        .joinToString("\n")
}

sealed interface McpValidationResult {
    data object Valid : McpValidationResult
    data class Invalid(val reason: String) : McpValidationResult
}

data class McpServerConfigDraft(
    val id: Long = 0L,
    val name: String,
    val isPersonalGlobal: Boolean = false,
    val transportType: McpTransportType = McpTransportType.STREAMABLE_HTTP,
    val endpointUrl: String = "",
    val allowCleartextHttp: Boolean = false,
    val linkedRemoteServerId: Long? = null,
    val stdioCommand: String = "",
    val stdioArgs: List<String> = emptyList(),
    val authMode: McpAuthMode = McpAuthMode.NONE,
    val bearerTokenInput: String? = null,
    val customHeaders: Map<String, String> = emptyMap(),
    val safeModeEnabled: Boolean = true,
    val timeoutSeconds: Int = 30,
)
