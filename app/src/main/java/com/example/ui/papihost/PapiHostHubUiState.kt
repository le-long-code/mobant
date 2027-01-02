package com.example.ui.papihost

import androidx.compose.runtime.Immutable
import com.example.data.local.McpServerEntity
import com.example.data.mcp.McpRateLimitStatus
import com.example.data.papihost.PapiHostActiveShare
import com.example.data.papihost.PapiHostAdoptionSummary
import com.example.data.papihost.PapiHostFeatureItem
import com.example.data.papihost.PapiHostGithubFileResult
import com.example.data.papihost.PapiHostGithubManifest
import com.example.data.papihost.PapiHostGithubTreeEntry
import com.example.data.papihost.PapiHostHandoffThread
import com.example.data.papihost.PapiHostHubDigest
import com.example.data.papihost.PapiHostHubTab
import com.example.data.papihost.PapiHostInboxAlert
import com.example.data.papihost.PapiHostInboxSummary
import com.example.data.papihost.PapiHostKbStandard
import com.example.data.papihost.PapiHostProjectDoc
import com.example.data.papihost.PapiHostProjectProfile
import com.example.data.papihost.PapiHostQuotasSummary
import com.example.data.papihost.PapiHostSchemaChangelog
import com.example.data.papihost.PapiHostSchemaDriftState
import com.example.data.papihost.PapiHostSyncCapabilities
import com.example.data.papihost.PapiHostWhoAmI
import com.example.data.sync.PapiHostSyncEntry
import com.example.data.sync.PapiHostSyncPolicy
import com.example.data.sync.SyncPlanItem

@Immutable
data class PapiHostShareLinkState(
    val fileName: String,
    val remotePath: String,
    val url: String,
    val ttlSeconds: Int,
    val expiresAt: String?,
    val isRevocableCopy: Boolean = false,
    val isServerManaged: Boolean = false,
    val shareId: String? = null,
)

@Immutable
data class PapiHostHubUiState(
    val compatibleServers: List<McpServerEntity> = emptyList(),
    val selectedServerId: Long? = null,
    val activeTab: PapiHostHubTab = PapiHostHubTab.OVERVIEW,
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val whoAmI: PapiHostWhoAmI? = null,
    val digest: PapiHostHubDigest? = null,
    val adoption: PapiHostAdoptionSummary? = null,
    val rateLimit: McpRateLimitStatus? = null,
    val standards: List<PapiHostKbStandard> = emptyList(),
    val standardsQuery: String = "",
    val standardsTrustFilter: String = "all", // all | verified | community
    val selectedStandard: PapiHostKbStandard? = null,
    val features: List<PapiHostFeatureItem> = emptyList(),
    val featuresQuery: String = "",
    val featuresStatusFilter: String = "all", // all | open | shipped
    val selectedFeature: PapiHostFeatureItem? = null,
    val syncPolicy: PapiHostSyncPolicy = PapiHostSyncPolicy(),
    val syncEntries: List<PapiHostSyncEntry> = emptyList(),
    val syncPlan: List<SyncPlanItem> = emptyList(),
    val isSyncingItem: Boolean = false,
    val activeSyncLabel: String = "",
    val lastVfsCursor: String? = null,
    val lastSyncModeLabel: String = "",
    val schemaDrift: PapiHostSchemaDriftState? = null,
    val schemaChangelog: PapiHostSchemaChangelog? = null,
    val projects: List<PapiHostProjectProfile> = emptyList(),
    val handoffs: List<PapiHostHandoffThread> = emptyList(),
    val selectedHandoff: PapiHostHandoffThread? = null,
    val inbox: PapiHostInboxSummary? = null,
    val selectedShareTtlSeconds: Int = PapiHostSyncPolicy.DEFAULT_SHARE_TTL_SECONDS,
    val activeShares: List<PapiHostActiveShare> = emptyList(),
    val pendingRevokeShare: PapiHostActiveShare? = null,
    val pendingShareLink: PapiHostShareLinkState? = null,
    val pendingUploadConfirm: SyncPlanItem? = null,
    val pendingUploadHasPotentialSecrets: Boolean = false,
    val pendingOffloadConfirm: SyncPlanItem? = null,
    val lastExportPreview: String? = null,
    val quotas: PapiHostQuotasSummary? = null,
    val syncCapabilities: PapiHostSyncCapabilities? = null,
    val projectDocs: List<PapiHostProjectDoc> = emptyList(),
    val selectedProjectDoc: PapiHostProjectDoc? = null,
    val githubManifest: PapiHostGithubManifest? = null,
    val githubTree: List<PapiHostGithubTreeEntry> = emptyList(),
    val selectedGithubFile: PapiHostGithubFileResult? = null,
    val projectKey: String = com.example.data.papihost.PapiHostParsers.normalizeProjectKey(
        com.example.data.papihost.PapiHostCollabParsers.PROJECT_NAME_MOBANT,
    ),
) {
    val selectedServer: McpServerEntity?
        get() = compatibleServers.firstOrNull { it.id == selectedServerId } ?: compatibleServers.firstOrNull()

    val shareAlerts: List<PapiHostInboxAlert>
        get() = inbox?.alerts?.filter { it.isShareAlert }.orEmpty()

    val unreadShareAlertsCount: Int
        get() = shareAlerts.count { it.unread }

    val isServantBackend: Boolean
        get() = quotas?.sourceResourceUri == com.example.data.papihost.PapiHostParsers.RESOURCE_SERVANT_QUOTAS ||
            syncCapabilities?.contentAddressedDedup == true

    val filteredStandards: List<PapiHostKbStandard>
        get() {
            val q = standardsQuery.trim().lowercase()
            return standards.filter { s ->
                val matchesTrust = standardsTrustFilter == "all" || s.trustLevel.equals(standardsTrustFilter, ignoreCase = true)
                val matchesQuery = q.isEmpty() ||
                    s.title.lowercase().contains(q) ||
                    s.slug.lowercase().contains(q) ||
                    s.summary.lowercase().contains(q) ||
                    s.tags.any { it.lowercase().contains(q) }
                matchesTrust && matchesQuery
            }
        }

    val filteredFeatures: List<PapiHostFeatureItem>
        get() {
            val q = featuresQuery.trim().lowercase()
            return features.filter { f ->
                val matchesStatus = when (featuresStatusFilter) {
                    "open" -> f.status != "shipped" && f.status != "closed" && f.status != "rejected"
                    "shipped" -> f.status == "shipped"
                    else -> true
                }
                val matchesQuery = q.isEmpty() ||
                    f.title.lowercase().contains(q) ||
                    f.id.lowercase().contains(q) ||
                    f.targetArea.lowercase().contains(q)
                matchesStatus && matchesQuery
            }
        }
}
