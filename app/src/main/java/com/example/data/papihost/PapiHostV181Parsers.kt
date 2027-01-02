package com.example.data.papihost

import com.example.data.mcp.McpJsonRpcCodec

/**
 * Pure-Kotlin parsers for `papihost-php-mcp` v1.8.1 and dual-backend `SERVANT` `templates/agent-hub`
 * quotas, `sync_capabilities`, Project Doc Index, and allowlisted GitHub public repo reader tools.
 */
object PapiHostV181Parsers {

    private val GITHUB_URL_REGEX = Regex(
        """^https://github\.com/([A-Za-z0-9._-]{1,39})/([A-Za-z0-9._-]{1,100})(?:\.git)?(?:/.*)?$""",
        RegexOption.IGNORE_CASE,
    )

    fun parseGithubRepoRef(repoUrl: String): PapiHostGithubRepoRef? {
        val match = GITHUB_URL_REGEX.matchEntire(repoUrl.trim()) ?: return null
        val owner = match.groupValues[1]
        val repo = match.groupValues[2].removeSuffix(".git")
        if (owner.isBlank() || repo.isBlank()) return null
        return PapiHostGithubRepoRef(owner = owner, repo = repo)
    }

    /**
     * Parses either PapiHost `mcp://quotas` / `papihost://quotas` (snake_case) or
     * SERVANT `servant://hub/quotas` (camelCase with optional snake_case mirrors).
     */
    fun parseQuotas(rawJson: String, sourceResourceUri: String = ""): PapiHostQuotasSummary? {
        val map = McpJsonRpcCodec.parseObjectMap(rawJson) ?: return null
        val uploadLimits = map["upload_limits"] as? Map<*, *>
        val workspace = map["workspace"] as? Map<*, *>
        val wsQuota = workspace?.get("quota") as? Map<*, *>

        val maxSingle = map.long("max_single_file_bytes", "maxSingleFileBytes")
            ?: uploadLimits.long("max_single_file_bytes", "maxSingleFileBytes")
            ?: wsQuota.long("max_single_file_bytes", "maxSingleFileBytes")
        val quotaBytes = map.long("workspace_quota_bytes", "workspaceQuotaBytes")
            ?: uploadLimits.long("workspace_quota_bytes", "workspaceQuotaBytes")
            ?: wsQuota.long("workspace_quota_bytes", "quota_bytes", "workspaceQuotaBytes")
        val usedBytes = map.long("used_bytes", "usedBytes")
            ?: uploadLimits.long("used_bytes", "usedBytes")
            ?: wsQuota.long("used_bytes", "total_bytes", "usedBytes")
            ?: 0L
        val freeBytes = map.long("free_bytes", "freeBytes")
            ?: uploadLimits.long("free_bytes", "freeBytes")
            ?: wsQuota.long("free_bytes", "freeBytes")
        val activeFiles = map.int("active_file_count", "activeFileCount")
            ?: uploadLimits.int("active_file_count", "activeFileCount")
            ?: wsQuota.int("active_file_count", "vfs_entries", "activeFileCount")
            ?: 0
        val maxEntries = map.int("max_vfs_entries", "maxVfsEntries")
            ?: uploadLimits.int("max_vfs_entries", "maxVfsEntries")
            ?: wsQuota.int("max_vfs_entries", "maxVfsEntries")

        val disallowed = map.strList("disallowed_extensions", "disallowedExtensions")
            .ifEmpty { uploadLimits.strList("disallowed_extensions", "disallowedExtensions") }
            .ifEmpty { wsQuota.strList("disallowed_extensions", "disallowedExtensions") }
            .map { it.trim().lowercase().removePrefix(".") }
            .filter(String::isNotBlank)
            .toSet()

        val inlineMimes = map.strList("inline_allowed_mimes", "inlineAllowedMimes")
        val namespace = map.str("namespace_convention", "namespaceConvention")
        val capsMap = (map["sync_capabilities"] as? Map<*, *>) ?: (map["syncCapabilities"] as? Map<*, *>)
        val syncCaps = capsMap?.let { parseSyncCapabilitiesMap(it) }
        val schemaHash = PapiHostParsers.parseToolsSchemaHash(rawJson)

        return PapiHostQuotasSummary(
            sourceResourceUri = sourceResourceUri,
            memberId = map.str("member_id", "memberId").takeIf(String::isNotBlank)
                ?: workspace.str("member_id", "memberId").takeIf(String::isNotBlank),
            maxSingleFileBytes = maxSingle,
            workspaceQuotaBytes = quotaBytes,
            usedBytes = usedBytes,
            freeBytes = freeBytes,
            activeFileCount = activeFiles,
            maxVfsEntries = maxEntries,
            disallowedExtensions = disallowed,
            inlineAllowedMimes = inlineMimes,
            namespaceConvention = namespace,
            toolsSchemaHash = schemaHash,
            syncCapabilities = syncCaps,
        )
    }

    private fun parseSyncCapabilitiesMap(map: Map<*, *>): PapiHostSyncCapabilities =
        PapiHostSyncCapabilities(
            storageEngine = map.str("storage_engine", "storageEngine"),
            deltaChanges = map.bool("delta_changes", "deltaChanges"),
            batchStat = map.bool("batch_stat", "batchStat"),
            batchPresignUpload = map.bool("batch_presign_upload", "batchPresignUpload"),
            batchPresignDownload = map.bool("batch_presign_download", "batchPresignDownload"),
            revocableShares = map.bool("revocable_shares", "revocableShares"),
            range206 = map.bool("range_206", "range206"),
            expectedSha256Upload = map.bool("expected_sha256_upload", "expectedSha256Upload"),
            contentAddressedDedup = map.bool("content_addressed_dedup", "contentAddressedDedup"),
        )

    fun parseProjectDocList(rawJson: String): List<PapiHostProjectDoc> {
        val map = McpJsonRpcCodec.parseObjectMap(rawJson) ?: return emptyList()
        val topNotice = map.str("untrusted_notice").takeIf(String::isNotBlank)
        val rawList = (map["docs"] ?: map["documents"] ?: map["items"]) as? List<*> ?: return emptyList()
        return rawList.mapNotNull { parseProjectDocMap(it as? Map<*, *>, topNotice) }
    }

    fun parseProjectDocDetail(rawJson: String): PapiHostProjectDoc? {
        val map = McpJsonRpcCodec.parseObjectMap(rawJson) ?: return null
        val topNotice = map.str("untrusted_notice").takeIf(String::isNotBlank)
        val target = (map["doc"] as? Map<*, *>) ?: (map["document"] as? Map<*, *>) ?: map
        val parsed = parseProjectDocMap(target, topNotice) ?: return null
        val topContent = map.str("content")
        val topVerified = (map["sha256_verified"] as? Boolean) ?: parsed.sha256Verified
        return if (parsed.content.isBlank() && topContent.isNotBlank()) {
            parsed.copy(content = topContent, sha256Verified = topVerified)
        } else {
            parsed.copy(sha256Verified = topVerified)
        }
    }

    private fun parseProjectDocMap(map: Map<*, *>?, fallbackNotice: String?): PapiHostProjectDoc? {
        map ?: return null
        val docId = map.str("doc_id", "id")
        val logicalPath = map.str("logical_path", "path")
        if (docId.isBlank() && logicalPath.isBlank()) return null
        return PapiHostProjectDoc(
            docId = docId.ifBlank { logicalPath },
            projectName = map.str("project_name"),
            logicalPath = logicalPath,
            vfsPath = map.str("vfs_path"),
            title = map.str("title").ifBlank { logicalPath.substringAfterLast('/') }.ifBlank { docId },
            docType = map.str("doc_type").ifBlank { "contract" },
            summary = map.str("summary"),
            visibility = map.str("visibility").ifBlank { "member_grant" },
            ownerMemberId = map.str("owner_member_id"),
            sha256 = map.str("sha256").lowercase(),
            sizeBytes = map.long("size_bytes", "size") ?: 0L,
            version = (map.int("version") ?: 1).coerceAtLeast(1),
            updatedAt = map.str("updated_at"),
            content = map.str("content"),
            sha256Verified = map["sha256_verified"] as? Boolean,
            untrustedNotice = map.str("untrusted_notice").takeIf(String::isNotBlank) ?: fallbackNotice,
        )
    }

    fun parseGithubManifest(rawJson: String): PapiHostGithubManifest? {
        val map = McpJsonRpcCodec.parseObjectMap(rawJson) ?: return null
        val owner = map.str("owner")
        val repo = map.str("repo")
        val manifest = (map["manifest"] as? Map<*, *>) ?: emptyMap<String, Any?>()
        val docsIndex = (manifest["docs_index"] as? List<*>).orEmpty().mapNotNull { item ->
            val obj = item as? Map<*, *> ?: return@mapNotNull null
            val path = obj.str("path")
            if (path.isBlank()) return@mapNotNull null
            PapiHostGithubDocEntry(
                path = path,
                docType = obj.str("doc_type"),
                title = obj.str("title").ifBlank { path.substringAfterLast('/') },
                sha256 = obj.str("sha256").lowercase(),
            )
        }
        return PapiHostGithubManifest(
            owner = owner,
            repo = repo,
            ref = map.str("ref"),
            manifestPath = map.str("manifest_path").ifBlank { "project-manifest.json" },
            sha256 = map.str("sha256").lowercase(),
            cacheStatus = map.str("cache_status"),
            projectName = manifest.str("project_name"),
            displayTitle = manifest.str("display_title"),
            summary = manifest.str("summary"),
            docsIndex = docsIndex,
            redactionsApplied = map.int("redactions_applied") ?: 0,
            untrustedNotice = map.str("untrusted_notice").takeIf(String::isNotBlank),
        )
    }

    fun parseGithubRepoTree(rawJson: String): List<PapiHostGithubTreeEntry> {
        val map = McpJsonRpcCodec.parseObjectMap(rawJson) ?: return emptyList()
        val rawList = (map["entries"] ?: map["tree"] ?: map["items"]) as? List<*> ?: return emptyList()
        return rawList.mapNotNull { item ->
            val obj = item as? Map<*, *> ?: return@mapNotNull null
            val path = obj.str("path")
            if (path.isBlank()) return@mapNotNull null
            PapiHostGithubTreeEntry(
                path = path,
                type = obj.str("type").ifBlank { "blob" },
                size = obj.long("size"),
                sha = obj.str("sha"),
            )
        }
    }

    fun parseGithubFile(rawJson: String): PapiHostGithubFileResult? {
        val map = McpJsonRpcCodec.parseObjectMap(rawJson) ?: return null
        val path = map.str("path").ifBlank { "README.md" }
        return PapiHostGithubFileResult(
            owner = map.str("owner"),
            repo = map.str("repo"),
            ref = map.str("ref"),
            path = path,
            sha256 = map.str("sha256").lowercase(),
            expectedSha256 = map.str("expected_sha256").takeIf(String::isNotBlank)?.lowercase(),
            sha256Verified = map["sha256_verified"] as? Boolean,
            sizeBytes = map.long("size_bytes", "size") ?: 0L,
            totalLines = map.int("total_lines") ?: 0,
            startLine = map.int("start_line") ?: 1,
            endLine = map.int("end_line") ?: 0,
            truncated = map["truncated"] as? Boolean ?: false,
            cacheStatus = map.str("cache_status"),
            redactionsApplied = map.int("redactions_applied") ?: 0,
            content = map.str("content"),
            untrustedNotice = map.str("untrusted_notice").takeIf(String::isNotBlank),
        )
    }

    private fun Map<*, *>?.str(vararg keys: String): String {
        this ?: return ""
        for (key in keys) {
            val value = get(key) as? String
            if (!value.isNullOrBlank()) return value
        }
        return ""
    }

    private fun Map<*, *>?.int(vararg keys: String): Int? {
        this ?: return null
        for (key in keys) {
            val value = get(key) as? Number
            if (value != null) return value.toInt()
        }
        return null
    }

    private fun Map<*, *>?.long(vararg keys: String): Long? {
        this ?: return null
        for (key in keys) {
            val value = get(key) as? Number
            if (value != null) return value.toLong()
        }
        return null
    }

    private fun Map<*, *>?.bool(vararg keys: String): Boolean {
        this ?: return false
        for (key in keys) {
            val value = get(key)
            if (value is Boolean) return value
        }
        return false
    }

    private fun Map<*, *>?.strList(vararg keys: String): List<String> {
        this ?: return emptyList()
        for (key in keys) {
            val list = get(key) as? List<*>
            if (list != null) {
                return list.mapNotNull { it?.toString()?.takeIf(String::isNotBlank) }
            }
        }
        return emptyList()
    }
}
