package com.example.data.papihost

import androidx.compose.runtime.Immutable

enum class PapiHostHubTab(val label: String) {
    OVERVIEW("Overview"),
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
