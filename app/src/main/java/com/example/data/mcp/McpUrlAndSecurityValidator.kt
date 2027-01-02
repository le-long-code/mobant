package com.example.data.mcp

import java.net.URI

/**
 * Security validator, Safe Mode classifier, POSIX command quoter, and log redactor
 * for MOBANT's MCP client.
 */
object McpUrlAndSecurityValidator {

    private val BLOCKED_METADATA_HOSTS = setOf(
        "169.254.169.254",
        "metadata.google.internal",
        "metadata.azure.internal",
        "metadata",
    )

    private val SENSITIVE_HEADERS = setOf(
        "authorization",
        "proxy-authorization",
        "cookie",
        "set-cookie",
        "x-api-key",
        "api-key",
        "x-auth-token",
    )

    private val SENSITIVE_KEY_PATTERN = Regex(
        "(?i)(authorization|password|passwd|secret|token|api[_-]?key|cookie|credential|private[_-]?key|passphrase|bearer)",
    )

    private val BEARER_TOKEN_PATTERN = Regex("(?i)(bearer\\s+)[A-Za-z0-9._\\-+/=]+")
    private val BASIC_TOKEN_PATTERN = Regex("(?i)(basic\\s+)[A-Za-z0-9+/=]+")
    private val PAPIHOST_TOKEN_PATTERN = Regex("""\bph_mcp_[A-Za-z0-9_-]{8,}\b""")
    private val OPENAI_TOKEN_PATTERN = Regex("""\bsk-[A-Za-z0-9_-]{12,}\b""")
    private val GITHUB_TOKEN_PATTERN = Regex("""\bgh[pousr]_[A-Za-z0-9]{16,}\b""")
    private val GOOGLE_API_KEY_PATTERN = Regex("""\bAIza[0-9A-Za-z_-]{20,}\b""")
    private val AWS_ACCESS_KEY_PATTERN = Regex("""\bAKIA[0-9A-Z]{16}\b""")
    private val SIGNED_QUERY_PARAM_PATTERN = Regex(
        """(?i)([?&](?:sig|signature|x-amz-signature|x-amz-security-token|token|access_token|refresh_token|api[_-]?key)=)[^&\s"'<>]+""",
    )
    private val INLINE_SECRET_PATTERN = Regex(
        "(?i)\"(password|passwd|secret|access_token|refresh_token|token|api_key|apiKey|authorization|privateKeyPem|client_secret)\"\\s*:\\s*\"[^\"]*\"",
    )

    fun validateEndpointUrl(
        rawUrl: String,
        allowCleartextHttp: Boolean,
        blockPrivateAndLoopback: Boolean = false,
    ): McpValidationResult {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) {
            return McpValidationResult.Invalid("Endpoint URL cannot be empty.")
        }
        val uri = runCatching { URI(trimmed) }.getOrNull()
            ?: return McpValidationResult.Invalid("Malformed endpoint URL.")

        val scheme = uri.scheme?.lowercase().orEmpty()
        if (scheme != "https" && scheme != "http") {
            return McpValidationResult.Invalid(
                "Only https:// and http:// MCP endpoints are allowed (blocked scheme: ${scheme.ifEmpty { "none" }}).",
            )
        }
        if (scheme == "http" && !allowCleartextHttp) {
            return McpValidationResult.Invalid(
                "Cleartext http:// is blocked by default. Enable 'Allow HTTP (LAN only)' if connecting to a trusted local server.",
            )
        }
        if (uri.rawUserInfo != null || uri.userInfo != null) {
            return McpValidationResult.Invalid("Embedded credentials inside endpoint URLs are not allowed.")
        }
        val rawHost = uri.host?.trim()?.lowercase().orEmpty()
        if (rawHost.isEmpty()) {
            return McpValidationResult.Invalid("Endpoint URL must include a valid hostname.")
        }
        val host = rawHost.removePrefix("[").removeSuffix("]").substringBefore('%')
        if (isMetadataOrUnspecifiedHost(host)) {
            return McpValidationResult.Invalid(
                "Connections to link-local cloud metadata or unspecified endpoints ($rawHost) are blocked.",
            )
        }
        if (blockPrivateAndLoopback && isPrivateOrLoopbackHost(host)) {
            return McpValidationResult.Invalid(
                "Connections to loopback or private network hosts ($rawHost) are blocked for this URL.",
            )
        }
        return McpValidationResult.Valid
    }

    private fun isMetadataOrUnspecifiedHost(host: String): Boolean {
        if (host in BLOCKED_METADATA_HOSTS) return true
        val normalized = if (host.startsWith("::ffff:")) host.removePrefix("::ffff:") else host
        if (normalized == "0.0.0.0" || normalized == "::") return true
        if (normalized.startsWith("169.254.") || normalized == "100.100.100.200") return true
        if (host.startsWith("fe80:") || host.startsWith("fe90:") || host.startsWith("fea0:") || host.startsWith("feb0:")) {
            return true
        }
        if (host.startsWith("::ffff:a9fe:")) return true // IPv4-mapped hex 169.254.x.x
        return false
    }

    private fun isPrivateOrLoopbackHost(host: String): Boolean {
        if (host == "localhost" || host.endsWith(".localhost") || host == "::1" || host == "0:0:0:0:0:0:0:1") {
            return true
        }
        if (host.startsWith("fc") || host.startsWith("fd")) return true // IPv6 ULA
        val normalized = if (host.startsWith("::ffff:")) host.removePrefix("::ffff:") else host
        val octets = normalized.split('.')
        if (octets.size == 4) {
            val nums = octets.map { it.toIntOrNull() }
            if (nums.all { it != null && it in 0..255 }) {
                val a = nums[0]!!
                val b = nums[1]!!
                if (a == 127 || a == 10 || a == 0) return true
                if (a == 172 && b in 16..31) return true
                if (a == 192 && b == 168) return true
            }
        }
        if (host.startsWith("::ffff:7f") || host.startsWith("::ffff:a00:") || host.startsWith("::ffff:c0a8:")) {
            return true
        }
        return false
    }

    fun isSensitiveHeaderName(name: String): Boolean {
        val lowered = name.trim().lowercase()
        return lowered in SENSITIVE_HEADERS || lowered.contains("token") || lowered.contains("secret") || lowered.contains("api-key")
    }

    /**
     * Strict POSIX single-quote escaping so SSH stdio commands never interpolate
     * untrusted arguments into shell syntax.
     */
    fun quotePosixArg(value: String): String {
        require('\u0000' !in value) { "Command argument must not contain NUL bytes." }
        return "'" + value.replace("'", "'\\''") + "'"
    }

    fun buildPosixCommand(executable: String, args: List<String>): String {
        val trimmedExe = executable.trim()
        require(trimmedExe.isNotEmpty()) { "Executable path or command name cannot be empty." }
        require('\u0000' !in trimmedExe) { "Executable must not contain NUL bytes." }
        require('\n' !in trimmedExe && '\r' !in trimmedExe) { "Executable must not contain newline characters." }
        val parts = mutableListOf(quotePosixArg(trimmedExe))
        args.forEach { arg ->
            require('\n' !in arg && '\r' !in arg) { "Arguments must not contain newline characters." }
            parts.add(quotePosixArg(arg))
        }
        return parts.joinToString(" ")
    }

    fun validateSshStdioConfig(executable: String, args: List<String>): McpValidationResult =
        runCatching {
            buildPosixCommand(executable, args)
            McpValidationResult.Valid
        }.getOrElse { ex ->
            McpValidationResult.Invalid(ex.message ?: "Invalid SSH stdio command configuration.")
        }

    private val EXPLICIT_MUTATING_TOOLS = setOf(
        "papihost_handoff_update_status",
        "papihost_handoff_create",
        "papihost_handoff_reply",
        "papihost_project_register",
        "papihost_project_doc_publish",
        "papihost_agent_inbox_ack",
        "papihost_workspace_share_create",
        "papihost_workspace_share_revoke",
        "vfs_share_create",
        "vfs_share_revoke",
    )

    private val EXPLICIT_MUTATING_SUFFIXES = listOf(
        "_update_status",
        "_set_status",
        "_change_status",
        "_ack",
    )

    /**
     * Conservative Safe Mode classification:
     * - If `destructiveHint == true`, always DESTRUCTIVE.
     * - Explicit mutating tool names/suffixes (e.g. `papihost_handoff_update_status`)
     *   always classify as MUTATING even if a server sets `readOnlyHint == true`.
     * - Only explicitly annotated `readOnlyHint == true` tools are READ_ONLY.
     * - Everything else defaults to MUTATING.
     */
    fun classifyToolRisk(annotations: McpToolAnnotations, toolName: String): McpToolRisk {
        val normalized = toolName.trim().lowercase()
        return when {
            annotations.destructiveHint == true -> McpToolRisk.DESTRUCTIVE
            normalized in EXPLICIT_MUTATING_TOOLS ||
                EXPLICIT_MUTATING_SUFFIXES.any { normalized.endsWith(it) } -> McpToolRisk.MUTATING
            annotations.readOnlyHint == true -> McpToolRisk.READ_ONLY
            else -> McpToolRisk.MUTATING
        }
    }

    fun classifyToolRisk(annotations: McpToolAnnotations): McpToolRisk =
        classifyToolRisk(annotations, toolName = "")

    fun redactHeaders(headers: Map<String, String>): Map<String, String> =
        headers.mapValues { (key, value) ->
            if (isSensitiveHeaderName(key)) "[REDACTED]" else redactSensitiveText(value)
        }

    fun redactSensitiveText(text: String, maxChars: Int = 512): String {
        if (text.isEmpty()) return ""
        var cleaned = BEARER_TOKEN_PATTERN.replace(text, "$1[REDACTED]")
        cleaned = BASIC_TOKEN_PATTERN.replace(cleaned, "$1[REDACTED]")
        cleaned = PAPIHOST_TOKEN_PATTERN.replace(cleaned, "ph_mcp_[REDACTED]")
        cleaned = OPENAI_TOKEN_PATTERN.replace(cleaned, "sk-[REDACTED]")
        cleaned = GITHUB_TOKEN_PATTERN.replace(cleaned, "[REDACTED_GH_TOKEN]")
        cleaned = GOOGLE_API_KEY_PATTERN.replace(cleaned, "[REDACTED_API_KEY]")
        cleaned = AWS_ACCESS_KEY_PATTERN.replace(cleaned, "[REDACTED_AWS_KEY]")
        cleaned = SIGNED_QUERY_PARAM_PATTERN.replace(cleaned, "$1[REDACTED]")
        cleaned = INLINE_SECRET_PATTERN.replace(cleaned, "\"$1\":\"[REDACTED]\"")
        return if (cleaned.length > maxChars) {
            cleaned.take(maxChars) + "…"
        } else {
            cleaned
        }
    }

    @Suppress("UNCHECKED_CAST")
    fun redactMapRecursively(value: Any?, maxStringChars: Int = 4096): Any? = when (value) {
        is Map<*, *> -> value.entries.associate { (k, v) ->
            val key = k?.toString().orEmpty()
            key to if (SENSITIVE_KEY_PATTERN.containsMatchIn(key)) {
                "[REDACTED]"
            } else {
                redactMapRecursively(v, maxStringChars)
            }
        }
        is List<*> -> value.map { redactMapRecursively(it, maxStringChars) }
        is String -> redactSensitiveText(value, maxChars = maxStringChars)
        else -> value
    }

    fun redactJsonForLog(rawJson: String, maxChars: Int = 1024): String {
        if (rawJson.isBlank()) return ""
        val parsed = McpJsonRpcCodec.parseObjectMap(rawJson)
        val redacted = if (parsed != null) {
            McpJsonRpcCodec.toJson(redactMapRecursively(parsed))
        } else {
            redactSensitiveText(rawJson, maxChars = maxChars)
        }
        return if (redacted.length > maxChars) redacted.take(maxChars) + "…" else redacted
    }

    /**
     * Redacts sensitive keys and token patterns inside a JSON object without truncating
     * the outer JSON syntax, keeping persisted presets valid JSON.
     */
    fun redactJsonObjectPreservingStructure(rawJson: String): String? {
        if (rawJson.isBlank()) return "{}"
        val parsed = McpJsonRpcCodec.parseObjectMap(rawJson) ?: return null
        return McpJsonRpcCodec.toJson(redactMapRecursively(parsed, maxStringChars = Int.MAX_VALUE))
    }

    fun prettyRedactedJsonForPreview(rawJson: String): String {
        if (rawJson.isBlank()) return "{}"
        val parsed = McpJsonRpcCodec.parseObjectMap(rawJson) ?: return redactSensitiveText(rawJson, maxChars = 4096)
        val redactedJson = McpJsonRpcCodec.toJson(redactMapRecursively(parsed))
        return McpJsonRpcCodec.prettyPrintJson(redactedJson)
    }

    fun buildVaultAlias(
        userId: Long,
        workspaceId: Long?,
        serverUid: String,
    ): String {
        val safeUid = serverUid.trim().replace(Regex("[^a-zA-Z0-9_\\-]"), "")
        return if (workspaceId == null) {
            "u:$userId:global:s:$safeUid"
        } else {
            "u:$userId:w:$workspaceId:s:$safeUid"
        }
    }
}
