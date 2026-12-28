package com.example.data.mcp

import androidx.compose.runtime.Immutable
import java.util.UUID

/**
 * Outbound email draft edited inside MOBANT's schema-driven "Send Email via MCP" composer.
 * Always defaults [sandboxMode] to `true` and attaches a per-draft [idempotencyKey] so retries
 * never send duplicate messages.
 */
@Immutable
data class McpEmailDraft(
    val sourceMiniApp: String = "MCP Servers",
    val to: String = "",
    val cc: String = "",
    val subject: String = "",
    val body: String = "",
    val sandboxMode: Boolean = true,
    val idempotencyKey: String = newIdempotencyKey(),
    val isHtml: Boolean = false,
) {
    companion object {
        fun newIdempotencyKey(): String = "mobant-${UUID.randomUUID()}"
    }
}

/**
 * Resolved parameter mapping between [McpEmailDraft] fields and an MCP tool's JSON Schema.
 */
@Immutable
data class McpEmailFieldMapping(
    val toField: String? = null,
    val toIsArray: Boolean = false,
    val ccField: String? = null,
    val ccIsArray: Boolean = false,
    val subjectField: String? = null,
    val bodyField: String? = null,
    val htmlBodyField: String? = null,
    val idempotencyField: String? = null,
    val sandboxField: String? = null,
    val dryRunField: String? = null,
) {
    val supportsSandboxOrDryRun: Boolean
        get() = sandboxField != null || dryRunField != null

    val supportsIdempotency: Boolean
        get() = idempotencyField != null
}

data class ParsedRecipients(
    val valid: List<String>,
    val invalid: List<String>,
)

/**
 * Pure-JVM helper for discovering outbound email tools across any MCP server,
 * mapping draft fields onto arbitrary JSON schemas, validating recipients,
 * attaching idempotency keys & sandbox flags, and flagging secret-like text in bodies.
 */
object McpEmailHelper {
    private val emailRegex = Regex("""^[^@\s,;<>]+@[^@\s,;<>]+\.[^@\s,;<>]{2,}$""")
    private val recipientSplitRegex = Regex("""[,;\n\r]+""")

    private val sendVerbs = listOf("send", "compose", "dispatch", "deliver", "notify", "post")
    private val readOrDeleteVerbs = listOf("list", "get", "read", "fetch", "search", "delete", "remove", "inbox", "status", "history", "log")
    private val secretPatterns = listOf(
        Regex("""\bph_mcp_[A-Za-z0-9_-]{12,}\b"""),
        Regex("""\bsk-[A-Za-z0-9_-]{16,}\b"""),
        Regex("""\bgh[pousr]_[A-Za-z0-9]{20,}\b"""),
        Regex("""\bAKIA[0-9A-Z]{16}\b"""),
        Regex("""(?i)bearer\s+[A-Za-z0-9._-]{16,}"""),
        Regex("""(?i)(api[_-]?key|password|secret)\s*[:=]\s*['"]?[^\s'"]{8,}"""),
    )

    /**
     * Returns tools that appear capable of sending outbound emails, ranked with
     * `send` + `email`/`mail` tools and `dry_run`/`sandbox`-capable tools first.
     */
    fun findEmailTools(tools: List<McpToolDefinition>): List<McpToolDefinition> {
        if (tools.isEmpty()) return emptyList()
        return tools.mapNotNull { tool ->
            val name = tool.name.lowercase()
            val desc = tool.description.lowercase()
            val mapping = inspectSchema(tool)
            val looksLikeEmailName = name.contains("email") || name.contains("mail") || name.contains("smtp")
            val hasSendVerb = sendVerbs.any { verb ->
                name.contains("${verb}_") || name.contains("_$verb") || name == verb || desc.contains("$verb an email") || desc.contains("$verb email")
            }
            val isReadOnlyInboxOp = readOrDeleteVerbs.any { verb ->
                name.contains("${verb}_") || name.contains("_$verb")
            } && !hasSendVerb
            val hasCoreEmailSchema = mapping.toField != null && mapping.subjectField != null

            val score = when {
                isReadOnlyInboxOp && !hasCoreEmailSchema -> 0
                looksLikeEmailName && hasSendVerb -> 100
                looksLikeEmailName && hasCoreEmailSchema && !isReadOnlyInboxOp -> 85
                hasCoreEmailSchema && (hasSendVerb || desc.contains("email") || desc.contains("mail")) -> 70
                else -> 0
            }
            if (score <= 0) return@mapNotNull null
            val bonus = (if (mapping.supportsSandboxOrDryRun) 12 else 0) +
                (if (mapping.supportsIdempotency) 8 else 0) +
                (if (mapping.bodyField != null || mapping.htmlBodyField != null) 5 else 0)
            tool to (score + bonus)
        }
            .sortedWith(compareByDescending<Pair<McpToolDefinition, Int>> { it.second }.thenBy { it.first.name.lowercase() })
            .map { it.first }
    }

    /**
     * Inspects [tool]'s JSON Schema and resolves matching parameter names for To, CC,
     * Subject, Body, HTML body, Idempotency Key, and Sandbox / Dry-Run flags.
     */
    fun inspectSchema(tool: McpToolDefinition): McpEmailFieldMapping {
        val fields = McpSchemaFormModel.parseSchemaFields(tool.inputSchemaJson)
        val rawMap = McpJsonRpcCodec.parseObjectMap(tool.inputSchemaJson)
        @Suppress("UNCHECKED_CAST")
        val rawProps = (rawMap?.get("properties") as? Map<String, Any?>).orEmpty()

        fun isArrayProp(fieldName: String): Boolean {
            val propDef = rawProps[fieldName] as? Map<*, *>
            val typeStr = (propDef?.get("type") as? String)?.lowercase()
            if (typeStr == "array") return true
            if (propDef?.get("type") is List<*>) {
                if ((propDef["type"] as List<*>).any { it.toString().equals("array", ignoreCase = true) }) return true
            }
            val lower = fieldName.lowercase()
            return lower == "recipients" || lower == "to_emails" || lower == "cc_emails"
        }

        fun pick(vararg candidates: String): String? =
            candidates.firstNotNullOfOrNull { key ->
                fields.firstOrNull { it.name.equals(key, ignoreCase = true) }?.name
            }

        val toField = pick("to", "recipient", "recipients", "to_email", "to_emails", "email")
        val ccField = pick("cc", "cc_email", "cc_emails")
        val subjectField = pick("subject", "title")
        val bodyField = pick("body", "text_body", "plain_body", "text", "message", "content")
        val htmlBodyField = pick("html_body", "html")
        val idempotencyField = pick("idempotency_key", "idempotencyKey", "request_id", "dedupe_key")
        val sandboxField = pick("sandbox", "sandbox_mode", "test_mode")
        val dryRunField = pick("dry_run", "dryRun")

        return McpEmailFieldMapping(
            toField = toField,
            toIsArray = toField?.let(::isArrayProp) ?: false,
            ccField = ccField,
            ccIsArray = ccField?.let(::isArrayProp) ?: false,
            subjectField = subjectField,
            bodyField = bodyField,
            htmlBodyField = htmlBodyField?.takeIf { it != bodyField },
            idempotencyField = idempotencyField,
            sandboxField = sandboxField,
            dryRunField = dryRunField,
        )
    }

    fun parseRecipients(raw: String): ParsedRecipients {
        val tokens = raw.split(recipientSplitRegex)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
        val valid = mutableListOf<String>()
        val invalid = mutableListOf<String>()
        tokens.forEach { addr ->
            if (emailRegex.matches(addr)) valid.add(addr) else invalid.add(addr)
        }
        return ParsedRecipients(valid = valid, invalid = invalid)
    }

    fun validateDraft(draft: McpEmailDraft): Map<String, String> {
        val errors = linkedMapOf<String, String>()
        val toParsed = parseRecipients(draft.to)
        when {
            draft.to.isBlank() -> errors["to"] = "Enter at least one recipient email address."
            toParsed.invalid.isNotEmpty() -> errors["to"] = "Invalid email: ${toParsed.invalid.joinToString(", ")}"
            toParsed.valid.isEmpty() -> errors["to"] = "Enter at least one valid recipient email address."
        }
        if (draft.cc.isNotBlank()) {
            val ccParsed = parseRecipients(draft.cc)
            if (ccParsed.invalid.isNotEmpty()) {
                errors["cc"] = "Invalid CC email: ${ccParsed.invalid.joinToString(", ")}"
            }
        }
        if (draft.subject.isBlank()) {
            errors["subject"] = "Subject is required."
        }
        if (draft.body.isBlank()) {
            errors["body"] = "Message body cannot be empty."
        }
        return errors
    }

    /**
     * Converts [draft] into a canonical JSON arguments object matching [mapping].
     * Automatically injects `idempotency_key` and `sandbox`/`dry_run` flags whenever supported.
     */
    fun buildEmailArgumentsJson(
        draft: McpEmailDraft,
        mapping: McpEmailFieldMapping,
    ): String {
        val args = linkedMapOf<String, Any?>()
        val toRecipients = parseRecipients(draft.to).valid
        val ccRecipients = parseRecipients(draft.cc).valid

        mapping.toField?.let { field ->
            args[field] = if (mapping.toIsArray) toRecipients else toRecipients.joinToString(", ")
        }
        if (ccRecipients.isNotEmpty()) {
            mapping.ccField?.let { field ->
                args[field] = if (mapping.ccIsArray) ccRecipients else ccRecipients.joinToString(", ")
            }
        }
        mapping.subjectField?.let { args[it] = draft.subject.trim() }

        when {
            draft.isHtml && mapping.htmlBodyField != null -> {
                args[mapping.htmlBodyField] = draft.body
                mapping.bodyField?.let { args[it] = draft.body }
            }
            mapping.bodyField != null -> args[mapping.bodyField] = draft.body
            mapping.htmlBodyField != null -> args[mapping.htmlBodyField] = draft.body
        }

        mapping.idempotencyField?.let { field ->
            val key = draft.idempotencyKey.trim().ifBlank { McpEmailDraft.newIdempotencyKey() }
            args[field] = key
        }
        mapping.sandboxField?.let { args[it] = draft.sandboxMode }
        mapping.dryRunField?.let { args[it] = draft.sandboxMode }

        return McpJsonRpcCodec.toJson(args)
    }

    /**
     * Non-blocking check flagging potential credentials, API keys, or tokens inside an email body
     * before a user sends a live message.
     */
    fun detectPotentialSecrets(text: String): List<String> {
        if (text.isBlank()) return emptyList()
        val hits = mutableListOf<String>()
        if (secretPatterns.any { it.containsMatchIn(text) }) {
            hits.add("Possible API token, Bearer string, or password detected in message body.")
        }
        return hits
    }

    fun suggestTemplateTitle(draft: McpEmailDraft): String {
        val clean = draft.subject.trim()
        return if (clean.isNotBlank()) "Email: ${clean.take(36)}" else "Email Template"
    }
}
