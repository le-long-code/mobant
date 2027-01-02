package com.example.data.papihost

import androidx.compose.runtime.Immutable

enum class PapiHostHubTab(val label: String) {
    OVERVIEW("Overview"),
    COLLAB("Collab"),
    STANDARDS("Standards"),
    ROADMAP("Roadmap"),
    SYNC("Sync & Storage"),
}

@Immutable
data class PapiHostWhoAmI(
    val serverVersion: String = "",
    val protocolVersion: String = "",
    val tier: String = "",
    val actor: String = "",
    val memberId: String? = null,
    val allowEmail: Boolean = false,
    val readOnly: Boolean = false,
    val tokenExpiresAtIso: String? = null,
    val allowedTools: Set<String> = emptySet(),
) {
    fun canUse(toolName: String): Boolean =
        allowedTools.isEmpty() || toolName in allowedTools

    val isAdminTier: Boolean
        get() = tier.equals("admin", ignoreCase = true) || tier.equals("root_admin", ignoreCase = true)
}

@Immutable
data class PapiHostHubCounts(
    val standardsVerified: Int = 0,
    val standardsCommunity: Int = 0,
    val featuresOpen: Int = 0,
    val featuresShipped: Int = 0,
    val projectsTotal: Int = 0,
    val handoffsOpen: Int = 0,
)

@Immutable
data class PapiHostProjectEndorsement(
    val projectName: String,
    val projectKey: String = "",
    val endorsedAt: String = "",
    val note: String = "",
)

@Immutable
data class PapiHostKbStandard(
    val id: String = "",
    val slug: String,
    val title: String,
    val category: String = "",
    val severity: String = "should",
    val version: Int = 1,
    val trustLevel: String = "verified",
    val summary: String = "",
    val tags: List<String> = emptyList(),
    val authorProject: String = "",
    val contentMarkdown: String = "",
    val examplesMarkdown: String = "",
    val antiPatternsMarkdown: String = "",
    val helpfulCount: Int = 0,
    val adoptedCount: Int = 0,
    val projectsAdopted: List<PapiHostProjectEndorsement> = emptyList(),
    val projectsHelpful: List<PapiHostProjectEndorsement> = emptyList(),
    val untrustedNotice: String? = null,
    val updatedAt: String = "",
)

@Immutable
data class PapiHostAdoptionSummary(
    val projectName: String = "MOBANT",
    val totalApplicable: Int = 0,
    val adoptedCurrentCount: Int = 0,
    val needsReviewCount: Int = 0,
    val pendingMustCount: Int = 0,
    val pendingShouldCount: Int = 0,
    val compliancePct: Int = 0,
)

@Immutable
data class PapiHostFeatureItem(
    val id: String,
    val slug: String = "",
    val title: String,
    val status: String = "submitted",
    val priority: String = "medium",
    val targetArea: String = "other",
    val useCaseProject: String = "",
    val votesCount: Int = 0,
    val votingProjects: List<String> = emptyList(),
    val commentsCount: Int = 0,
    val problemStatement: String = "",
    val proposedSolution: String = "",
    val updatedAt: String = "",
)

@Immutable
data class PapiHostHubDigest(
    val counts: PapiHostHubCounts = PapiHostHubCounts(),
    val openFeatures: List<PapiHostFeatureItem> = emptyList(),
    val recentStandards: List<PapiHostKbStandard> = emptyList(),
    val pendingReviewCount: Int = 0,
    val generatedAt: String = "",
    val toolsSchemaHash: String? = null,
    val latestBreakingChangeVersion: String? = null,
    val projectInbox: PapiHostInboxSummary? = null,
)

@Immutable
data class PapiHostVfsEntry(
    val path: String,
    val sizeBytes: Long = 0L,
    val sha256: String = "",
    val mimeType: String = "",
    val mtime: String = "",
    val expiresAt: String? = null,
)

@Immutable
data class PapiHostPresignResult(
    val url: String,
    val method: String = "PUT",
    val path: String = "",
    val expiresAt: String? = null,
    val maxBytes: Long? = null,
)

@Immutable
data class PapiHostSchemaCheck(
    val isValid: Boolean,
    val unknownKeys: List<String> = emptyList(),
    val missingRequiredKeys: List<String> = emptyList(),
) {
    val summaryMessage: String
        get() = buildList {
            if (unknownKeys.isNotEmpty()) {
                add("Unknown argument(s): ${unknownKeys.joinToString(", ")}")
            }
            if (missingRequiredKeys.isNotEmpty()) {
                add("Missing required: ${missingRequiredKeys.joinToString(", ")}")
            }
        }.joinToString(" · ")
}

@Immutable
data class PapiHostVfsChangeEvent(
    val path: String,
    val action: String, // "upsert" | "delete"
    val sizeBytes: Long = 0L,
    val sha256: String = "",
    val mimeType: String = "",
    val mtime: String = "",
    val cursor: String? = null,
) {
    val isDelete: Boolean
        get() = action.equals("delete", ignoreCase = true) ||
            action.equals("deleted", ignoreCase = true) ||
            action.equals("remove", ignoreCase = true) ||
            action.equals("removed", ignoreCase = true)
}

@Immutable
data class PapiHostVfsChangesResult(
    val changes: List<PapiHostVfsChangeEvent> = emptyList(),
    val nextCursor: String? = null,
    val hasMore: Boolean = false,
)

@Immutable
data class PapiHostActiveShare(
    val shareId: String,
    val fileName: String,
    val remotePath: String,
    val originalRemotePath: String = "",
    val url: String = "",
    val ttlSeconds: Int = 3600,
    val expiresAt: String? = null,
    val createdAtEpochMs: Long = 0L,
    val isRevocableCopy: Boolean = false,
    val isServerManaged: Boolean = false,
    val maxDownloads: Int? = null,
    val downloadsCount: Int = 0,
    val label: String = "",
    val status: String = "active",
)

@Immutable
data class PapiHostSchemaDriftState(
    val cachedHash: String = "",
    val remoteHash: String = "",
    val checkedAtEpochMs: Long = 0L,
) {
    val isDrifted: Boolean
        get() = cachedHash.isNotBlank() &&
            remoteHash.isNotBlank() &&
            !cachedHash.equals(remoteHash, ignoreCase = true)

    val shortRemoteHash: String
        get() = remoteHash.take(8)

    val shortCachedHash: String
        get() = cachedHash.take(8)
}

@Immutable
data class PapiHostInboxAlert(
    val id: String,
    val alertType: String = "",
    val fromProject: String = "",
    val actor: String = "",
    val refId: String = "",
    val summary: String = "",
    val createdAt: String = "",
    val unread: Boolean = true,
    val shareId: String? = null,
    val ownerMemberId: String? = null,
    val pathPrefix: String? = null,
    val expiresAt: String? = null,
) {
    val isShareGranted: Boolean
        get() = alertType.equals("share_granted", ignoreCase = true)

    val isShareRevoked: Boolean
        get() = alertType.equals("share_revoked", ignoreCase = true)

    val isShareAlert: Boolean
        get() = isShareGranted || isShareRevoked
}

@Immutable
data class PapiHostInboxSummary(
    val projectName: String = "MOBANT",
    val unreadCount: Int = 0,
    val ackCursor: String? = null,
    val nextCursor: String? = null,
    val alerts: List<PapiHostInboxAlert> = emptyList(),
)

@Immutable
data class PapiHostProjectProfile(
    val projectName: String,
    val summary: String = "",
    val stack: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val repoUrl: String = "",
    val currentPhase: String = "",
    val version: Int = 1,
    val updatedAt: String = "",
    val untrustedNotice: String? = null,
)

@Immutable
data class PapiHostHandoffReply(
    val id: String,
    val fromProject: String = "",
    val messageMarkdown: String = "",
    val authorActor: String = "",
    val createdAt: String = "",
)

@Immutable
data class PapiHostHandoffThread(
    val id: String,
    val fromProject: String = "",
    val toProjects: List<String> = emptyList(),
    val title: String = "",
    val status: String = "open",
    val linkedFeatureId: String? = null,
    val linkedStandardSlugs: List<String> = emptyList(),
    val summaryMarkdown: String = "",
    val acceptanceCriteria: List<String> = emptyList(),
    val version: Int = 1,
    val replyCount: Int = 0,
    val authorActor: String = "",
    val createdAt: String = "",
    val updatedAt: String = "",
    val replies: List<PapiHostHandoffReply> = emptyList(),
    val untrustedNotice: String? = null,
)

@Immutable
data class PapiHostSchemaArgChange(
    val tool: String,
    val added: List<String> = emptyList(),
    val removed: List<String> = emptyList(),
    val renamed: List<String> = emptyList(),
    val breaking: Boolean = false,
)

@Immutable
data class PapiHostSchemaReleaseEntry(
    val version: String,
    val releasedAt: String = "",
    val breaking: Boolean = false,
    val summary: String = "",
    val addedTools: List<String> = emptyList(),
    val removedTools: List<String> = emptyList(),
    val renamedTools: List<String> = emptyList(),
    val argChanges: List<PapiHostSchemaArgChange> = emptyList(),
)

@Immutable
data class PapiHostSchemaChangelog(
    val serverVersion: String = "",
    val latestBreakingChangeVersion: String? = null,
    val currentToolsCount: Int = 0,
    val currentToolsSchemaHash: String? = null,
    val upToDate: Boolean = false,
    val entries: List<PapiHostSchemaReleaseEntry> = emptyList(),
)

@Immutable
data class PapiHostSyncCapabilities(
    val storageEngine: String = "",
    val deltaChanges: Boolean = false,
    val batchStat: Boolean = false,
    val batchPresignUpload: Boolean = false,
    val batchPresignDownload: Boolean = false,
    val revocableShares: Boolean = false,
    val range206: Boolean = false,
    val expectedSha256Upload: Boolean = false,
    val contentAddressedDedup: Boolean = false,
) {
    val engineLabel: String
        get() = when {
            storageEngine.isNotBlank() -> storageEngine
            contentAddressedDedup -> "cas"
            else -> "vfs"
        }
}

@Immutable
data class PapiHostQuotasSummary(
    val sourceResourceUri: String = "",
    val memberId: String? = null,
    val maxSingleFileBytes: Long? = null,
    val workspaceQuotaBytes: Long? = null,
    val usedBytes: Long = 0L,
    val freeBytes: Long? = null,
    val activeFileCount: Int = 0,
    val maxVfsEntries: Int? = null,
    val disallowedExtensions: Set<String> = emptySet(),
    val inlineAllowedMimes: List<String> = emptyList(),
    val namespaceConvention: String = "",
    val toolsSchemaHash: String? = null,
    val syncCapabilities: PapiHostSyncCapabilities? = null,
)

@Immutable
data class PapiHostProjectDoc(
    val docId: String,
    val projectName: String = "",
    val logicalPath: String = "",
    val vfsPath: String = "",
    val title: String = "",
    val docType: String = "contract",
    val summary: String = "",
    val visibility: String = "member_grant",
    val ownerMemberId: String = "",
    val sha256: String = "",
    val sizeBytes: Long = 0L,
    val version: Int = 1,
    val updatedAt: String = "",
    val content: String = "",
    val sha256Verified: Boolean? = null,
    val untrustedNotice: String? = null,
)

@Immutable
data class PapiHostGithubRepoRef(
    val owner: String,
    val repo: String,
)

@Immutable
data class PapiHostGithubDocEntry(
    val path: String,
    val docType: String = "",
    val title: String = "",
    val sha256: String = "",
)

@Immutable
data class PapiHostGithubManifest(
    val owner: String,
    val repo: String,
    val ref: String = "",
    val manifestPath: String = "project-manifest.json",
    val sha256: String = "",
    val cacheStatus: String = "",
    val projectName: String = "",
    val displayTitle: String = "",
    val summary: String = "",
    val docsIndex: List<PapiHostGithubDocEntry> = emptyList(),
    val redactionsApplied: Int = 0,
    val untrustedNotice: String? = null,
)

@Immutable
data class PapiHostGithubTreeEntry(
    val path: String,
    val type: String = "blob",
    val size: Long? = null,
    val sha: String = "",
)

@Immutable
data class PapiHostGithubFileResult(
    val owner: String,
    val repo: String,
    val ref: String = "",
    val path: String,
    val sha256: String = "",
    val expectedSha256: String? = null,
    val sha256Verified: Boolean? = null,
    val sizeBytes: Long = 0L,
    val totalLines: Int = 0,
    val startLine: Int = 1,
    val endLine: Int = 0,
    val truncated: Boolean = false,
    val cacheStatus: String = "",
    val redactionsApplied: Int = 0,
    val content: String = "",
    val untrustedNotice: String? = null,
)
