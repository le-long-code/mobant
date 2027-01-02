package com.example.data.papihost

import com.example.data.mcp.McpJsonRpcCodec

/**
 * Pure-Kotlin parsers for `papihost-php-mcp` v1.8.0 collaboration tools:
 * project profiles, typed handoff threads, project-scoped inbox alerts, and tool schema changelogs.
 */
object PapiHostCollabParsers {

    const val PROJECT_NAME_MOBANT = "MOBANT"

    const val TOOL_SCHEMA_CHANGELOG = "papihost_schema_changelog"
    const val TOOL_PROJECT_LIST = "papihost_project_list"
    const val TOOL_PROJECT_GET = "papihost_project_get"
    const val TOOL_PROJECT_REGISTER = "papihost_project_register"
    const val TOOL_HANDOFF_LIST = "papihost_handoff_list"
    const val TOOL_HANDOFF_GET = "papihost_handoff_get"
    const val TOOL_HANDOFF_REPLY = "papihost_handoff_reply"
    const val TOOL_HANDOFF_UPDATE_STATUS = "papihost_handoff_update_status"
    const val TOOL_INBOX_LIST = "papihost_agent_inbox_list"
    const val TOOL_INBOX_ACK = "papihost_agent_inbox_ack"

    fun parseInbox(rawJson: String): PapiHostInboxSummary? {
        val map = McpJsonRpcCodec.parseObjectMap(rawJson) ?: return null
        return parseInboxMap(map)
    }

    internal fun parseInboxMap(map: Map<*, *>?, fallbackProject: String = PROJECT_NAME_MOBANT): PapiHostInboxSummary? {
        map ?: return null
        val alerts = (map["alerts"] as? List<*>).orEmpty().mapNotNull { item ->
            val obj = item as? Map<*, *> ?: return@mapNotNull null
            val id = obj.str("id")
            if (id.isBlank()) return@mapNotNull null
            val meta = (obj["metadata"] as? Map<*, *>) ?: (obj["payload"] as? Map<*, *>)
            val alertType = obj.str("alert_type")
            val shareId = obj.str("share_id").ifBlank { meta.str("share_id") }
                .ifBlank { if (alertType.startsWith("share_", ignoreCase = true)) obj.str("ref_id") else "" }
                .takeIf(String::isNotBlank)
            val ownerMemberId = obj.str("owner_member_id").ifBlank { meta.str("owner_member_id") }
                .takeIf(String::isNotBlank)
            val pathPrefix = obj.str("path_prefix").ifBlank { meta.str("path_prefix") }
                .takeIf(String::isNotBlank)
            val expiresAt = obj.str("expires_at").ifBlank { meta.str("expires_at") }
                .takeIf(String::isNotBlank)
            PapiHostInboxAlert(
                id = id,
                alertType = alertType,
                fromProject = obj.str("from_project"),
                actor = obj.str("actor"),
                refId = obj.str("ref_id"),
                summary = obj.str("summary"),
                createdAt = obj.str("created_at"),
                unread = obj["unread"] as? Boolean ?: true,
                shareId = shareId,
                ownerMemberId = ownerMemberId,
                pathPrefix = pathPrefix,
                expiresAt = expiresAt,
            )
        }
        return PapiHostInboxSummary(
            projectName = map.str("project_name").ifBlank { fallbackProject },
            unreadCount = (map["unread_count"] as? Number)?.toInt() ?: alerts.count { it.unread },
            ackCursor = (map["ack_cursor"] as? String)?.takeIf(String::isNotBlank),
            nextCursor = (map["next_cursor"] as? String)?.takeIf(String::isNotBlank),
            alerts = alerts,
        )
    }

    fun parseProjectList(rawJson: String): List<PapiHostProjectProfile> {
        val map = McpJsonRpcCodec.parseObjectMap(rawJson) ?: return emptyList()
        val topNotice = (map["untrusted_notice"] as? String)?.takeIf(String::isNotBlank)
        val rawList = (map["projects"] ?: map["items"]) as? List<*> ?: return emptyList()
        return rawList.mapNotNull { item ->
            val obj = item as? Map<*, *> ?: return@mapNotNull null
            val name = obj.str("project_name")
            if (name.isBlank()) return@mapNotNull null
            PapiHostProjectProfile(
                projectName = name,
                summary = obj.str("summary"),
                stack = obj.strList("stack"),
                tags = obj.strList("tags"),
                repoUrl = obj.str("repo_url"),
                currentPhase = obj.str("current_phase"),
                version = ((obj["version"] as? Number)?.toInt() ?: 1).coerceAtLeast(1),
                updatedAt = obj.str("updated_at"),
                untrustedNotice = (obj["untrusted_notice"] as? String)?.takeIf(String::isNotBlank) ?: topNotice,
            )
        }
    }

    fun parseHandoffList(rawJson: String): List<PapiHostHandoffThread> {
        val map = McpJsonRpcCodec.parseObjectMap(rawJson) ?: return emptyList()
        val topNotice = (map["untrusted_notice"] as? String)?.takeIf(String::isNotBlank)
        val rawList = (map["handoffs"] ?: map["items"]) as? List<*> ?: return emptyList()
        return rawList.mapNotNull { parseHandoffMap(it as? Map<*, *>, topNotice) }
    }

    fun parseHandoffDetail(rawJson: String): PapiHostHandoffThread? {
        val map = McpJsonRpcCodec.parseObjectMap(rawJson) ?: return null
        val topNotice = (map["untrusted_notice"] as? String)?.takeIf(String::isNotBlank)
        val target = (map["handoff"] as? Map<*, *>) ?: map
        return parseHandoffMap(target, topNotice)
    }

    fun parseSchemaChangelog(rawJson: String): PapiHostSchemaChangelog? {
        val map = McpJsonRpcCodec.parseObjectMap(rawJson) ?: return null
        val entries = (map["entries"] as? List<*>).orEmpty().mapNotNull { item ->
            val obj = item as? Map<*, *> ?: return@mapNotNull null
            val version = obj.str("version")
            if (version.isBlank()) return@mapNotNull null
            val argChanges = (obj["arg_changes"] as? List<*>).orEmpty().mapNotNull { ac ->
                val acObj = ac as? Map<*, *> ?: return@mapNotNull null
                val tool = acObj.str("tool")
                if (tool.isBlank()) return@mapNotNull null
                PapiHostSchemaArgChange(
                    tool = tool,
                    added = acObj.strList("added"),
                    removed = acObj.strList("removed"),
                    renamed = acObj.strList("renamed"),
                    breaking = acObj["breaking"] as? Boolean ?: false,
                )
            }
            PapiHostSchemaReleaseEntry(
                version = version,
                releasedAt = obj.str("released_at"),
                breaking = obj["breaking"] as? Boolean ?: false,
                summary = obj.str("summary"),
                addedTools = obj.strList("added_tools"),
                removedTools = obj.strList("removed_tools"),
                renamedTools = obj.strList("renamed_tools"),
                argChanges = argChanges,
            )
        }
        return PapiHostSchemaChangelog(
            serverVersion = map.str("server_version"),
            latestBreakingChangeVersion = (map["latest_breaking_change_version"] as? String)?.takeIf(String::isNotBlank),
            currentToolsCount = (map["current_tools_count"] as? Number)?.toInt() ?: 0,
            currentToolsSchemaHash = (map["current_tools_schema_hash"] as? String)?.takeIf(String::isNotBlank),
            upToDate = map["up_to_date"] as? Boolean ?: false,
            entries = entries,
        )
    }

    private fun parseHandoffMap(map: Map<*, *>?, fallbackNotice: String?): PapiHostHandoffThread? {
        map ?: return null
        val id = map.str("id")
        if (id.isBlank()) return null
        val replies = (map["replies"] as? List<*>).orEmpty().mapNotNull { item ->
            val obj = item as? Map<*, *> ?: return@mapNotNull null
            val replyId = obj.str("id")
            if (replyId.isBlank()) return@mapNotNull null
            PapiHostHandoffReply(
                id = replyId,
                fromProject = obj.str("from_project"),
                messageMarkdown = obj.str("message_markdown"),
                authorActor = obj.str("author_actor"),
                createdAt = obj.str("created_at"),
            )
        }
        val replyCount = (map["reply_count"] as? Number)?.toInt() ?: replies.size
        return PapiHostHandoffThread(
            id = id,
            fromProject = map.str("from_project"),
            toProjects = map.strList("to_projects"),
            title = map.str("title").ifBlank { id },
            status = map.str("status").ifBlank { "open" },
            linkedFeatureId = (map["linked_feature_id"] as? String)?.takeIf(String::isNotBlank),
            linkedStandardSlugs = map.strList("linked_standard_slugs"),
            summaryMarkdown = map.str("summary_markdown"),
            acceptanceCriteria = map.strList("acceptance_criteria"),
            version = ((map["version"] as? Number)?.toInt() ?: 1).coerceAtLeast(1),
            replyCount = replyCount,
            authorActor = map.str("author_actor"),
            createdAt = map.str("created_at"),
            updatedAt = map.str("updated_at"),
            replies = replies,
            untrustedNotice = (map["untrusted_notice"] as? String)?.takeIf(String::isNotBlank) ?: fallbackNotice,
        )
    }

    private fun Map<*, *>?.str(key: String): String =
        (this?.get(key) as? String).orEmpty()

    private fun Map<*, *>?.strList(key: String): List<String> =
        (this?.get(key) as? List<*>).orEmpty()
            .mapNotNull { it?.toString()?.takeIf(String::isNotBlank) }
}
