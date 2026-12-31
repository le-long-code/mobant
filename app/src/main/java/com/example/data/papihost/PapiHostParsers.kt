package com.example.data.papihost

import com.example.data.mcp.McpJsonRpcCodec
import com.example.data.mcp.McpToolDefinition

/**
 * Pure-Kotlin capability detector, local inputSchema key validator, and JSON parsers
 * for `papihost-php-mcp` v1.4.0–v1.5.0 servers (`applh.com/mcp` and self-hosted peers).
 */
object PapiHostParsers {

    const val TOOL_WHOAMI = "papihost_whoami"
    const val TOOL_HUB_DIGEST = "papihost_hub_digest"
    const val TOOL_KB_SEARCH = "papihost_kb_search"
    const val TOOL_KB_GET = "papihost_kb_get"
    const val TOOL_KB_EXPORT_BUNDLE = "papihost_kb_export_bundle"
    const val TOOL_KB_ADOPTION_STATUS = "papihost_kb_adoption_status"
    const val TOOL_KB_ENDORSE = "papihost_kb_endorse"
    const val TOOL_KB_PUBLISH = "papihost_kb_publish"
    const val TOOL_FEATURES_SEARCH = "papihost_features_search"
    const val TOOL_FEATURES_VOTE = "papihost_features_vote"
    const val TOOL_FEATURES_REQUEST = "papihost_features_request"
    const val TOOL_VFS_LIST = "papihost_workspace_vfs_list"
    const val TOOL_VFS_STAT = "papihost_workspace_vfs_stat"
    const val TOOL_VFS_WRITE_BATCH = "papihost_workspace_vfs_write_batch"
    const val TOOL_VFS_PRESIGN_UPLOAD = "papihost_workspace_vfs_presign_upload"
    const val TOOL_VFS_PRESIGN_DOWNLOAD = "papihost_workspace_vfs_presign_download"
    const val TOOL_VFS_DELETE = "papihost_workspace_vfs_delete"
    const val TOOL_FORMS_VALIDATE = "papihost_forms_validate"
    const val TOOL_PLUGINS_VALIDATE = "papihost_plugins_validate"

    private val SIGNATURE_TOOLS = setOf(TOOL_WHOAMI, TOOL_HUB_DIGEST, TOOL_KB_SEARCH, TOOL_VFS_LIST)

    fun isPapiHostToolSet(toolNames: Collection<String>): Boolean =
        toolNames.any { it in SIGNATURE_TOOLS }

    /**
     * Validates caller arguments against a tool's cached JSON Schema locally.
     * Prevents silent unknown-key skips (e.g., passing `code` instead of `php_code`
     * to `papihost_plugins_validate` on papihost-php-mcp v1.5.0).
     */
    fun validateArgumentsAgainstSchema(
        argumentsJson: String,
        inputSchemaJson: String,
    ): PapiHostSchemaCheck {
        val argsMap = McpJsonRpcCodec.parseObjectMap(argumentsJson.ifBlank { "{}" })
            ?: return PapiHostSchemaCheck(isValid = false, missingRequiredKeys = listOf("<invalid JSON>"))
        val schemaMap = McpJsonRpcCodec.parseObjectMap(inputSchemaJson.ifBlank { "{}" })
            ?: return PapiHostSchemaCheck(isValid = true)

        val properties = (schemaMap["properties"] as? Map<*, *>)
            ?.keys
            ?.mapNotNull { it?.toString() }
            ?.toSet()
            .orEmpty()
        val required = (schemaMap["required"] as? List<*>)
            ?.mapNotNull { it?.toString() }
            .orEmpty()

        val unknown = if (properties.isNotEmpty()) {
            argsMap.keys.filterNot { it in properties }.sorted()
        } else {
            emptyList()
        }
        val missing = required.filter { key ->
            !argsMap.containsKey(key) || argsMap[key] == null
        }.sorted()

        return PapiHostSchemaCheck(
            isValid = unknown.isEmpty() && missing.isEmpty(),
            unknownKeys = unknown,
            missingRequiredKeys = missing,
        )
    }

    fun findTool(tools: List<McpToolDefinition>, name: String): McpToolDefinition? =
        tools.firstOrNull { it.name == name }

    fun parseWhoAmI(rawJson: String): PapiHostWhoAmI? {
        val map = McpJsonRpcCodec.parseObjectMap(rawJson) ?: return null
        val tools = (map["allowed_tools"] as? List<*>).orEmpty()
            .mapNotNull { it?.toString()?.takeIf(String::isNotBlank) }
            .toSet()
        return PapiHostWhoAmI(
            serverVersion = map.str("server_version"),
            protocolVersion = map.str("protocol_version"),
            tier = map.str("tier"),
            actor = map.str("actor"),
            memberId = (map["member_id"] as? String)?.takeIf(String::isNotBlank),
            allowEmail = map["allow_email"] as? Boolean ?: false,
            readOnly = map["read_only"] as? Boolean ?: false,
            tokenExpiresAtIso = (map["token_expires_at"] as? String)?.takeIf(String::isNotBlank),
            allowedTools = tools,
        )
    }

    fun parseHubDigest(rawJson: String): PapiHostHubDigest? {
        val map = McpJsonRpcCodec.parseObjectMap(rawJson) ?: return null
        val countsMap = map["counts"] as? Map<*, *>
        val counts = PapiHostHubCounts(
            standardsVerified = countsMap.int("standards_verified"),
            standardsCommunity = countsMap.int("standards_community"),
            featuresOpen = countsMap.int("features_open"),
            featuresShipped = countsMap.int("features_shipped"),
        )
        val openFeatures = (map["open_features"] as? List<*>).orEmpty()
            .mapNotNull { parseFeatureMap(it as? Map<*, *>) }
        val recentStandards = (map["recent_standards"] as? List<*>).orEmpty()
            .mapNotNull { parseStandardMap(it as? Map<*, *>) }
        val pendingCount = when (val pending = map["pending_review"]) {
            is List<*> -> pending.size
            is Number -> pending.toInt()
            else -> counts.standardsCommunity
        }
        return PapiHostHubDigest(
            counts = counts,
            openFeatures = openFeatures,
            recentStandards = recentStandards,
            pendingReviewCount = pendingCount,
            generatedAt = map.str("generated_at"),
        )
    }

    fun parseAdoptionStatus(rawJson: String): PapiHostAdoptionSummary? {
        val map = McpJsonRpcCodec.parseObjectMap(rawJson) ?: return null
        val summary = map["summary"] as? Map<*, *> ?: return null
        return PapiHostAdoptionSummary(
            projectName = map.str("project_name").ifBlank { "MOBANT" },
            totalApplicable = summary.int("total_applicable"),
            adoptedCurrentCount = summary.int("adopted_current_count"),
            needsReviewCount = summary.int("needs_review_count"),
            pendingMustCount = summary.int("pending_must_count"),
            pendingShouldCount = summary.int("pending_should_count"),
            compliancePct = summary.int("compliance_pct"),
        )
    }

    fun parseKbSearch(rawJson: String): List<PapiHostKbStandard> {
        val map = McpJsonRpcCodec.parseObjectMap(rawJson) ?: return emptyList()
        val rawList = (map["items"] ?: map["standards"]) as? List<*> ?: return emptyList()
        return rawList.mapNotNull { parseStandardMap(it as? Map<*, *>) }
    }

    fun parseKbDetail(rawJson: String): PapiHostKbStandard? {
        val map = McpJsonRpcCodec.parseObjectMap(rawJson) ?: return null
        val target = (map["standard"] as? Map<*, *>) ?: map
        return parseStandardMap(target)
    }

    fun parseFeaturesSearch(rawJson: String): List<PapiHostFeatureItem> {
        val map = McpJsonRpcCodec.parseObjectMap(rawJson) ?: return emptyList()
        val rawList = (map["items"] ?: map["feature_requests"] ?: map["requests"]) as? List<*> ?: return emptyList()
        return rawList.mapNotNull { parseFeatureMap(it as? Map<*, *>) }
    }

    fun parseVfsList(rawJson: String): List<PapiHostVfsEntry> {
        val map = McpJsonRpcCodec.parseObjectMap(rawJson) ?: return emptyList()
        val rawList = (map["entries"] ?: map["files"] ?: map["items"]) as? List<*> ?: return emptyList()
        return rawList.mapNotNull { parseVfsEntryMap(it as? Map<*, *>) }
    }

    fun parseVfsStat(rawJson: String): PapiHostVfsEntry? {
        val map = McpJsonRpcCodec.parseObjectMap(rawJson) ?: return null
        if (map["exists"] == false) return null
        val target = (map["entry"] as? Map<*, *>) ?: (map["file"] as? Map<*, *>) ?: map
        return parseVfsEntryMap(target)
    }

    fun parsePresignResult(rawJson: String, fallbackMethod: String = "PUT"): PapiHostPresignResult? {
        val map = McpJsonRpcCodec.parseObjectMap(rawJson) ?: return null
        val url = (map["url"] ?: map["upload_url"] ?: map["download_url"])?.toString()?.trim().orEmpty()
        if (url.isEmpty()) return null
        return PapiHostPresignResult(
            url = url,
            method = map.str("method").ifBlank { fallbackMethod }.uppercase(),
            path = map.str("path"),
            expiresAt = (map["expires_at"] as? String)?.takeIf(String::isNotBlank),
            maxBytes = (map["max_bytes"] as? Number)?.toLong(),
        )
    }

    fun extractExportMarkdown(rawJson: String): String {
        val map = McpJsonRpcCodec.parseObjectMap(rawJson) ?: return rawJson
        return (map["markdown"] ?: map["bundle_markdown"] ?: map["content"])?.toString()
            ?.takeIf(String::isNotBlank)
            ?: McpJsonRpcCodec.prettyPrintJson(rawJson)
    }

    private fun parseStandardMap(map: Map<*, *>?): PapiHostKbStandard? {
        map ?: return null
        val slug = map.str("slug")
        val title = map.str("title")
        if (slug.isBlank() && title.isBlank()) return null
        val tags = (map["tags"] as? List<*>).orEmpty()
            .mapNotNull { it?.toString()?.takeIf(String::isNotBlank) }
        return PapiHostKbStandard(
            id = map.str("id"),
            slug = slug,
            title = title.ifBlank { slug },
            category = map.str("category"),
            severity = map.str("severity").ifBlank { "should" },
            version = map.int("version").coerceAtLeast(1),
            trustLevel = map.str("trust_level").ifBlank { "verified" },
            summary = map.str("summary"),
            tags = tags,
            authorProject = map.str("author_project"),
            contentMarkdown = map.str("content_markdown"),
            examplesMarkdown = map.str("examples_markdown"),
            antiPatternsMarkdown = map.str("anti_patterns_markdown"),
            helpfulCount = map.int("helpful_count"),
            adoptedCount = map.int("adopted_count"),
            untrustedNotice = (map["untrusted_notice"] as? String)?.takeIf(String::isNotBlank),
            updatedAt = map.str("updated_at"),
        )
    }

    private fun parseFeatureMap(map: Map<*, *>?): PapiHostFeatureItem? {
        map ?: return null
        val id = map.str("id")
        val title = map.str("title")
        if (id.isBlank() && title.isBlank()) return null
        return PapiHostFeatureItem(
            id = id,
            slug = map.str("slug"),
            title = title.ifBlank { id },
            status = map.str("status").ifBlank { "submitted" },
            priority = map.str("priority").ifBlank { "medium" },
            targetArea = map.str("target_area").ifBlank { "other" },
            useCaseProject = map.str("use_case_project"),
            votesCount = map.int("votes_count"),
            commentsCount = map.int("comments_count"),
            problemStatement = map.str("problem_statement"),
            proposedSolution = map.str("proposed_solution"),
            updatedAt = map.str("updated_at"),
        )
    }

    private fun parseVfsEntryMap(map: Map<*, *>?): PapiHostVfsEntry? {
        map ?: return null
        val path = map.str("path").ifBlank { map.str("name") }
        if (path.isBlank()) return null
        return PapiHostVfsEntry(
            path = path,
            sizeBytes = (map["size"] as? Number)?.toLong() ?: (map["size_bytes"] as? Number)?.toLong() ?: 0L,
            sha256 = map.str("sha256").ifBlank { map.str("etag") }.trim('"').lowercase(),
            mimeType = map.str("mime_type"),
            mtime = map.str("mtime").ifBlank { map.str("updated_at") },
            expiresAt = (map["expires_at"] as? String)?.takeIf(String::isNotBlank),
        )
    }

    private fun Map<*, *>?.str(key: String): String =
        (this?.get(key) as? String).orEmpty()

    private fun Map<*, *>?.int(key: String): Int =
        (this?.get(key) as? Number)?.toInt() ?: 0
}
