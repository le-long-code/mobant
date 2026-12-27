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
    private val INLINE_SECRET_PATTERN = Regex(
        "(?i)\"(password|passwd|secret|access_token|refresh_token|token|api_key|apiKey|authorization|privateKeyPem|client_secret)\"\\s*:\\s*\"[^\"]*\"",
    )

    fun validateEndpointUrl(
        rawUrl: String,
        allowCleartextHttp: Boolean,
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
        val host = uri.host?.trim()?.lowercase().orEmpty()
        if (host.isEmpty()) {
            return McpValidationResult.Invalid("Endpoint URL must include a valid hostname.")
        }
        if (host in BLOCKED_METADATA_HOSTS || host.startsWith("169.254.")) {
            return McpValidationResult.Invalid(
                "Connections to link-local cloud metadata endpoints ($host) are blocked.",
            )
        }
        return McpValidationResult.Valid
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

    /**
     * Conservative Safe Mode classification:
     * - If `destructiveHint == true`, always DESTRUCTIVE.
     * - Only explicitly annotated `readOnlyHint == true` tools are READ_ONLY.
     * - Everything else defaults to MUTATING.
     */
    fun classifyToolRisk(annotations: McpToolAnnotations): McpToolRisk = when {
        annotations.destructiveHint == true -> McpToolRisk.DESTRUCTIVE
        annotations.readOnlyHint == true -> McpToolRisk.READ_ONLY
        else -> McpToolRisk.MUTATING
    }

    fun redactHeaders(headers: Map<String, String>): Map<String, String> =
        headers.mapValues { (key, value) ->
            if (isSensitiveHeaderName(key)) "[REDACTED]" else redactSensitiveText(value)
        }

    fun redactSensitiveText(text: String, maxChars: Int = 512): String {
        if (text.isEmpty()) return ""
        var cleaned = BEARER_TOKEN_PATTERN.replace(text, "$1[REDACTED]")
        cleaned = BASIC_TOKEN_PATTERN.replace(cleaned, "$1[REDACTED]")
        cleaned = INLINE_SECRET_PATTERN.replace(cleaned, "\"$1\":\"[REDACTED]\"")
        return if (cleaned.length > maxChars) {
            cleaned.take(maxChars) + "…"
        } else {
            cleaned
        }
    }

    @Suppress("UNCHECKED_CAST")
    fun redactMapRecursively(value: Any?): Any? = when (value) {
        is Map<*, *> -> value.entries.associate { (k, v) ->
            val key = k?.toString().orEmpty()
            key to if (SENSITIVE_KEY_PATTERN.containsMatchIn(key)) {
                "[REDACTED]"
            } else {
                redactMapRecursively(v)
            }
        }
        is List<*> -> value.map { redactMapRecursively(it) }
        is String -> redactSensitiveText(value, maxChars = 4096)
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
