package com.example.data.mcp

import com.squareup.moshi.JsonAdapter
import com.squareup.moshi.JsonWriter
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import okio.Buffer

/**
 * Strict, pure-JVM JSON-RPC 2.0 codec for MCP protocol messages backed by Moshi.
 * Works identically in Android runtime and pure-JVM unit tests (no org.json stubs).
 */
object McpJsonRpcCodec {

    private val moshi: Moshi = Moshi.Builder().build()
    private val mapType = Types.newParameterizedType(
        Map::class.java,
        String::class.java,
        Any::class.java,
    )
    private val listType = Types.newParameterizedType(
        List::class.java,
        String::class.java,
    )
    private val stringMapType = Types.newParameterizedType(
        Map::class.java,
        String::class.java,
        String::class.java,
    )

    val mapAdapter: JsonAdapter<Map<String, Any?>> = moshi.adapter<Map<String, Any?>>(mapType).serializeNulls()
    val stringListAdapter: JsonAdapter<List<String>> = moshi.adapter(listType)
    val stringMapAdapter: JsonAdapter<Map<String, String>> = moshi.adapter(stringMapType)
    private val anyAdapter: JsonAdapter<Any> = moshi.adapter(Any::class.java)

    fun toJson(value: Any?): String = when (value) {
        null -> "null"
        is Map<*, *> -> {
            @Suppress("UNCHECKED_CAST")
            mapAdapter.toJson(value as Map<String, Any?>)
        }
        else -> anyAdapter.toJson(value)
    }

    fun prettyPrintJson(rawJson: String): String {
        if (rawJson.isBlank()) return "{}"
        val parsed = runCatching { anyAdapter.fromJson(rawJson) }.getOrNull() ?: return rawJson
        val buffer = Buffer()
        JsonWriter.of(buffer).apply {
            indent = "  "
            serializeNulls = true
            anyAdapter.toJson(this, parsed)
        }
        return buffer.readUtf8()
    }

    fun parseObjectMap(rawJson: String?): Map<String, Any?>? {
        if (rawJson.isNullOrBlank()) return null
        return runCatching { mapAdapter.fromJson(rawJson) }.getOrNull()
    }

    fun buildRequestJson(
        id: String,
        method: String,
        params: Map<String, Any?>? = null,
    ): String {
        val payload = linkedMapOf<String, Any?>(
            "jsonrpc" to "2.0",
            "id" to id.toLongOrNull().let { it ?: id },
            "method" to method,
        )
        if (params != null) {
            payload["params"] = params
        }
        return mapAdapter.toJson(payload)
    }

    fun buildNotificationJson(
        method: String,
        params: Map<String, Any?>? = null,
    ): String {
        val payload = linkedMapOf<String, Any?>(
            "jsonrpc" to "2.0",
            "method" to method,
        )
        if (params != null) {
            payload["params"] = params
        }
        return mapAdapter.toJson(payload)
    }

    fun buildInitializeRequest(
        id: String,
        clientName: String = "MOBANT",
        clientVersion: String = "1.0.0",
        protocolVersion: String = MCP_PROTOCOL_VERSION,
    ): String = buildRequestJson(
        id = id,
        method = "initialize",
        params = mapOf(
            "protocolVersion" to protocolVersion,
            "capabilities" to emptyMap<String, Any?>(),
            "clientInfo" to mapOf(
                "name" to clientName,
                "version" to clientVersion,
            ),
        ),
    )

    fun buildInitializedNotification(): String =
        buildNotificationJson(method = "notifications/initialized")

    fun buildCancelledNotification(requestId: String, reason: String = "Cancelled by user"): String =
        buildNotificationJson(
            method = "notifications/cancelled",
            params = mapOf(
                "requestId" to (requestId.toLongOrNull() ?: requestId),
                "reason" to reason,
            ),
        )

    fun buildToolsListRequest(id: String, cursor: String? = null): String = buildRequestJson(
        id = id,
        method = "tools/list",
        params = cursor?.takeIf { it.isNotBlank() }?.let { mapOf("cursor" to it) } ?: emptyMap(),
    )

    fun buildToolCallRequest(
        id: String,
        toolName: String,
        argumentsJson: String,
    ): String {
        val argsMap = if (argumentsJson.isBlank()) {
            emptyMap()
        } else {
            parseObjectMap(argumentsJson)
                ?: throw IllegalArgumentException("Tool arguments must be a valid JSON object.")
        }
        return buildRequestJson(
            id = id,
            method = "tools/call",
            params = mapOf(
                "name" to toolName,
                "arguments" to argsMap,
            ),
        )
    }

    fun buildResourcesListRequest(id: String, cursor: String? = null): String = buildRequestJson(
        id = id,
        method = "resources/list",
        params = cursor?.takeIf { it.isNotBlank() }?.let { mapOf("cursor" to it) } ?: emptyMap(),
    )

    fun buildResourceReadRequest(id: String, uri: String): String = buildRequestJson(
        id = id,
        method = "resources/read",
        params = mapOf("uri" to uri),
    )

    fun buildPromptsListRequest(id: String, cursor: String? = null): String = buildRequestJson(
        id = id,
        method = "prompts/list",
        params = cursor?.takeIf { it.isNotBlank() }?.let { mapOf("cursor" to it) } ?: emptyMap(),
    )

    fun buildPromptGetRequest(
        id: String,
        name: String,
        arguments: Map<String, String> = emptyMap(),
    ): String = buildRequestJson(
        id = id,
        method = "prompts/get",
        params = mapOf(
            "name" to name,
            "arguments" to arguments,
        ),
    )

    fun parseResponse(rawJson: String): JsonRpcResponse? {
        val map = parseObjectMap(rawJson) ?: return null
        val version = map["jsonrpc"] as? String
        if (version != "2.0") return null

        val idVal = map["id"]
        val idString = when (idVal) {
            null -> null
            is Number -> if (idVal.toDouble() % 1.0 == 0.0) idVal.toLong().toString() else idVal.toString()
            else -> idVal.toString()
        }

        val errObj = map["error"] as? Map<*, *>
        if (errObj != null) {
            val code = (errObj["code"] as? Number)?.toInt() ?: -32603
            val message = (errObj["message"] as? String)?.ifBlank { "Unknown JSON-RPC error" }
                ?: "Unknown JSON-RPC error"
            val dataJson = errObj["data"]?.let { toJson(it) }
            return JsonRpcResponse(
                id = idString,
                resultJson = null,
                error = JsonRpcError(code = code, message = message, dataJson = dataJson),
            )
        }

        if (!map.containsKey("result")) return null
        val resultJson = toJson(map["result"])
        return JsonRpcResponse(
            id = idString,
            resultJson = resultJson,
            error = null,
        )
    }

    fun parseInitializeResult(resultJson: String): McpServerInfo {
        val map = parseObjectMap(resultJson).orEmpty()
        val protocolVersion = (map["protocolVersion"] as? String)?.ifBlank { MCP_PROTOCOL_VERSION }
            ?: MCP_PROTOCOL_VERSION
        val serverInfoMap = map["serverInfo"] as? Map<*, *>
        val caps = map["capabilities"] as? Map<*, *>
        val instructions = (map["instructions"] as? String).orEmpty().trim()
        val tokenExpiresAt = extractTokenExpiryIso(instructions)
        return McpServerInfo(
            name = (serverInfoMap?.get("name") as? String)?.ifBlank { "MCP Server" } ?: "MCP Server",
            version = (serverInfoMap?.get("version") as? String).orEmpty(),
            protocolVersion = protocolVersion,
            supportsTools = caps?.containsKey("tools") == true,
            supportsResources = caps?.containsKey("resources") == true,
            supportsPrompts = caps?.containsKey("prompts") == true,
            instructions = instructions,
            tokenExpiresAtIso = tokenExpiresAt,
        )
    }

    fun encodeServerInfoJson(info: McpServerInfo): String {
        val payload = linkedMapOf<String, Any?>(
            "name" to info.name,
            "version" to info.version,
            "protocolVersion" to info.protocolVersion,
            "supportsTools" to info.supportsTools,
            "supportsResources" to info.supportsResources,
            "supportsPrompts" to info.supportsPrompts,
        )
        if (info.instructions.isNotBlank()) payload["instructions"] = info.instructions
        if (!info.tokenExpiresAtIso.isNullOrBlank()) payload["tokenExpiresAtIso"] = info.tokenExpiresAtIso
        return toJson(payload)
    }

    fun parseServerInfoJson(rawJson: String?): McpServerInfo? {
        val map = parseObjectMap(rawJson) ?: return null
        val name = (map["name"] as? String)?.takeIf { it.isNotBlank() } ?: return null
        val instructions = (map["instructions"] as? String).orEmpty().trim()
        val explicitExpiry = (map["tokenExpiresAtIso"] as? String)?.takeIf { it.isNotBlank() }
        return McpServerInfo(
            name = name,
            version = (map["version"] as? String).orEmpty(),
            protocolVersion = (map["protocolVersion"] as? String)?.ifBlank { MCP_PROTOCOL_VERSION }
                ?: MCP_PROTOCOL_VERSION,
            supportsTools = map["supportsTools"] as? Boolean ?: false,
            supportsResources = map["supportsResources"] as? Boolean ?: false,
            supportsPrompts = map["supportsPrompts"] as? Boolean ?: false,
            instructions = instructions,
            tokenExpiresAtIso = explicitExpiry ?: extractTokenExpiryIso(instructions),
        )
    }

    private val expiryIsoRegex = Regex(
        """(?i)expir\w*\s+(?:at|on|:)?\s*(\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(?:\.\d+)?(?:Z|[+-]\d{2}:?\d{2}))""",
    )

    fun extractTokenExpiryIso(instructions: String?): String? {
        if (instructions.isNullOrBlank()) return null
        return expiryIsoRegex.find(instructions)?.groupValues?.getOrNull(1)?.trim()
    }

    fun evaluateTokenExpiry(
        isoTimestamp: String?,
        nowEpochMs: Long = System.currentTimeMillis(),
    ): McpTokenExpiryStatus? {
        val raw = isoTimestamp?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val expiryMs = parseIso8601EpochMs(raw) ?: return null
        val diffMs = expiryMs - nowEpochMs
        val utcDate = SimpleDateFormat("yyyy-MM-dd HH:mm 'UTC'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }.format(java.util.Date(expiryMs))
        return when {
            diffMs <= 0L -> McpTokenExpiryStatus(
                isoTimestamp = raw,
                level = McpTokenExpiryLevel.EXPIRED,
                label = "Token expired ($utcDate)",
            )
            diffMs <= 24L * 60L * 60L * 1000L -> {
                val hoursLeft = (diffMs / (60L * 60L * 1000L)).coerceAtLeast(0L)
                val minutesLeft = ((diffMs % (60L * 60L * 1000L)) / (60L * 1000L)).coerceAtLeast(0L)
                val rel = if (hoursLeft > 0L) "${hoursLeft}h ${minutesLeft}m left" else "${minutesLeft}m left"
                McpTokenExpiryStatus(
                    isoTimestamp = raw,
                    level = McpTokenExpiryLevel.EXPIRING_SOON,
                    label = "Token expires in $rel",
                )
            }
            else -> McpTokenExpiryStatus(
                isoTimestamp = raw,
                level = McpTokenExpiryLevel.ACTIVE,
                label = "Token valid until $utcDate",
            )
        }
    }

    private fun parseIso8601EpochMs(raw: String): Long? {
        val normalized = when {
            raw.endsWith("Z", ignoreCase = true) -> raw.dropLast(1) + "+0000"
            raw.length >= 6 && (raw[raw.length - 6] == '+' || raw[raw.length - 6] == '-') && raw[raw.length - 3] == ':' ->
                raw.removeRange(raw.length - 3, raw.length - 2)
            else -> raw
        }
        val patterns = listOf(
            "yyyy-MM-dd'T'HH:mm:ss.SSSZ",
            "yyyy-MM-dd'T'HH:mm:ssZ",
            "yyyy-MM-dd'T'HH:mm:ss",
        )
        for (pattern in patterns) {
            val sdf = SimpleDateFormat(pattern, Locale.US).apply {
                isLenient = false
                timeZone = TimeZone.getTimeZone("UTC")
            }
            val parsed = runCatching { sdf.parse(normalized)?.time }.getOrNull()
            if (parsed != null) return parsed
        }
        return null
    }

    fun parseToolsListResult(resultJson: String): Pair<List<McpToolDefinition>, String?> {
        val map = parseObjectMap(resultJson).orEmpty()
        val nextCursor = (map["nextCursor"] as? String)?.takeIf { it.isNotBlank() }
        val toolsRaw = map["tools"] as? List<*> ?: return emptyList<McpToolDefinition>() to nextCursor
        val tools = toolsRaw.mapNotNull { entry ->
            val obj = entry as? Map<*, *> ?: return@mapNotNull null
            val name = (obj["name"] as? String)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val annMap = obj["annotations"] as? Map<*, *>
            val annotations = parseToolAnnotations(annMap)
            val title = (obj["title"] as? String)?.takeIf { it.isNotBlank() }
                ?: annotations.title
                ?: name
            val schemaObj = obj["inputSchema"]
            val schemaJson = if (schemaObj != null) toJson(schemaObj) else "{\"type\":\"object\",\"properties\":{}}"
            val outputSchemaJson = obj["outputSchema"]?.let { toJson(it) }
            McpToolDefinition(
                name = name,
                title = title,
                description = (obj["description"] as? String).orEmpty(),
                inputSchemaJson = schemaJson,
                annotations = annotations,
                outputSchemaJson = outputSchemaJson,
            )
        }
        return tools to nextCursor
    }

    fun parseToolAnnotations(annMap: Map<*, *>?): McpToolAnnotations {
        if (annMap == null) return McpToolAnnotations()
        return McpToolAnnotations(
            title = (annMap["title"] as? String)?.takeIf { it.isNotBlank() },
            readOnlyHint = annMap["readOnlyHint"] as? Boolean,
            destructiveHint = annMap["destructiveHint"] as? Boolean,
            idempotentHint = annMap["idempotentHint"] as? Boolean,
            openWorldHint = annMap["openWorldHint"] as? Boolean,
        )
    }

    fun parseToolAnnotationsJson(rawJson: String?): McpToolAnnotations =
        parseToolAnnotations(parseObjectMap(rawJson))

    fun encodeToolAnnotationsJson(annotations: McpToolAnnotations): String {
        val map = linkedMapOf<String, Any?>()
        annotations.title?.let { map["title"] = it }
        annotations.readOnlyHint?.let { map["readOnlyHint"] = it }
        annotations.destructiveHint?.let { map["destructiveHint"] = it }
        annotations.idempotentHint?.let { map["idempotentHint"] = it }
        annotations.openWorldHint?.let { map["openWorldHint"] = it }
        return mapAdapter.toJson(map)
    }

    fun parseToolCallResult(resultJson: String): McpToolCallResult {
        val map = parseObjectMap(resultJson).orEmpty()
        val isError = map["isError"] as? Boolean ?: false
        val structured = map["structuredContent"]?.let { toJson(it) }
        val items = (map["content"] as? List<*>).orEmpty().mapNotNull { entry ->
            val obj = entry as? Map<*, *> ?: return@mapNotNull null
            val type = (obj["type"] as? String).orEmpty().ifBlank { "text" }
            val resourceObj = obj["resource"] as? Map<*, *>
            McpToolCallContent(
                type = type,
                text = (obj["text"] as? String) ?: (resourceObj?.get("text") as? String),
                mimeType = (obj["mimeType"] as? String) ?: (resourceObj?.get("mimeType") as? String),
                dataBase64 = (obj["data"] as? String) ?: (resourceObj?.get("blob") as? String),
                uri = (obj["uri"] as? String) ?: (resourceObj?.get("uri") as? String),
            )
        }
        return McpToolCallResult(
            isError = isError,
            content = items,
            structuredJson = structured,
            rawJson = resultJson,
        )
    }

    fun parseResourcesListResult(resultJson: String): Pair<List<McpResourceDefinition>, String?> {
        val map = parseObjectMap(resultJson).orEmpty()
        val nextCursor = (map["nextCursor"] as? String)?.takeIf { it.isNotBlank() }
        val raw = map["resources"] as? List<*> ?: return emptyList<McpResourceDefinition>() to nextCursor
        val list = raw.mapNotNull { entry ->
            val obj = entry as? Map<*, *> ?: return@mapNotNull null
            val uri = (obj["uri"] as? String)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            McpResourceDefinition(
                uri = uri,
                name = (obj["name"] as? String)?.ifBlank { uri } ?: uri,
                description = (obj["description"] as? String).orEmpty(),
                mimeType = (obj["mimeType"] as? String).orEmpty(),
            )
        }
        return list to nextCursor
    }

    fun parseResourceReadResult(resultJson: String): List<McpResourceContent> {
        val map = parseObjectMap(resultJson).orEmpty()
        val contents = map["contents"] as? List<*> ?: return emptyList()
        return contents.mapNotNull { entry ->
            val obj = entry as? Map<*, *> ?: return@mapNotNull null
            val uri = (obj["uri"] as? String).orEmpty()
            McpResourceContent(
                uri = uri,
                mimeType = (obj["mimeType"] as? String).orEmpty(),
                text = obj["text"] as? String,
                blobBase64 = obj["blob"] as? String,
            )
        }
    }

    fun parsePromptsListResult(resultJson: String): Pair<List<McpPromptDefinition>, String?> {
        val map = parseObjectMap(resultJson).orEmpty()
        val nextCursor = (map["nextCursor"] as? String)?.takeIf { it.isNotBlank() }
        val raw = map["prompts"] as? List<*> ?: return emptyList<McpPromptDefinition>() to nextCursor
        val list = raw.mapNotNull { entry ->
            val obj = entry as? Map<*, *> ?: return@mapNotNull null
            val name = (obj["name"] as? String)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val args = (obj["arguments"] as? List<*>).orEmpty().mapNotNull { argEntry ->
                val argObj = argEntry as? Map<*, *> ?: return@mapNotNull null
                val argName = (argObj["name"] as? String)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                McpPromptArgument(
                    name = argName,
                    description = (argObj["description"] as? String).orEmpty(),
                    required = argObj["required"] as? Boolean ?: false,
                )
            }
            McpPromptDefinition(
                name = name,
                description = (obj["description"] as? String).orEmpty(),
                arguments = args,
            )
        }
        return list to nextCursor
    }

    fun parsePromptGetResult(resultJson: String): McpPromptResult {
        val map = parseObjectMap(resultJson).orEmpty()
        val desc = (map["description"] as? String).orEmpty()
        val messages = (map["messages"] as? List<*>).orEmpty().mapNotNull { entry ->
            val obj = entry as? Map<*, *> ?: return@mapNotNull null
            val role = (obj["role"] as? String).orEmpty().ifBlank { "user" }
            val contentObj = obj["content"] as? Map<*, *>
            val type = (contentObj?.get("type") as? String).orEmpty().ifBlank { "text" }
            val text = (contentObj?.get("text") as? String).orEmpty()
            McpPromptMessage(role = role, contentType = type, text = text)
        }
        return McpPromptResult(description = desc, messages = messages)
    }

    fun encodeSshArgs(args: List<String>): String = stringListAdapter.toJson(args)

    fun parseSshArgs(rawJson: String?): List<String> {
        if (rawJson.isNullOrBlank()) return emptyList()
        return runCatching { stringListAdapter.fromJson(rawJson).orEmpty() }.getOrDefault(emptyList())
    }

    fun encodeCustomHeaders(headers: Map<String, String>): String {
        val safe = headers.filterKeys { !McpUrlAndSecurityValidator.isSensitiveHeaderName(it) }
        return stringMapAdapter.toJson(safe)
    }

    fun parseCustomHeaders(rawJson: String?): Map<String, String> {
        if (rawJson.isNullOrBlank()) return emptyMap()
        return runCatching { stringMapAdapter.fromJson(rawJson).orEmpty() }
            .getOrDefault(emptyMap())
            .filterKeys { !McpUrlAndSecurityValidator.isSensitiveHeaderName(it) }
    }
}
