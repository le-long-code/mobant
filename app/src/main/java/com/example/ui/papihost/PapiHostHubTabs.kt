package com.example.ui.papihost

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material.icons.outlined.Verified
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.papihost.PapiHostActiveShare
import com.example.data.papihost.PapiHostFeatureItem
import com.example.data.papihost.PapiHostKbStandard
import com.example.data.sync.PapiHostSyncPolicy
import com.example.data.sync.SyncPlanAction
import com.example.data.sync.SyncPlanItem

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PapiHostOverviewTab(
    state: PapiHostHubUiState,
    onRefresh: () -> Unit,
    onExportAgentsMd: () -> Unit,
    onSyncToolsSchema: () -> Unit,
    onLoadSchemaChangelog: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            val digest = state.digest
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Agent Hub Snapshot",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (digest == null) {
                        Text(
                            text = "Tap Refresh to load live counts, MOBANT compliance, and open roadmap requests.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            MetricPill("Verified KB", digest.counts.standardsVerified.toString())
                            MetricPill("Community", digest.counts.standardsCommunity.toString())
                            MetricPill("Open Features", digest.counts.featuresOpen.toString())
                            MetricPill("Shipped", digest.counts.featuresShipped.toString())
                            if (digest.counts.projectsTotal > 0) {
                                MetricPill("Projects", digest.counts.projectsTotal.toString())
                            }
                            if (digest.counts.handoffsOpen > 0) {
                                MetricPill("Handoffs", digest.counts.handoffsOpen.toString())
                            }
                            state.inbox?.let { inb ->
                                MetricPill("Unread", inb.unreadCount.toString())
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = onRefresh,
                            modifier = Modifier.testTag("papihost_overview_refresh_button"),
                        ) {
                            Text(stringResource(R.string.papihost_refresh))
                        }
                        OutlinedButton(
                            onClick = onExportAgentsMd,
                            modifier = Modifier.testTag("papihost_export_agents_button"),
                        ) {
                            Text(stringResource(R.string.papihost_export_agents_md))
                        }
                    }
                }
            }
        }

        state.adoption?.let { adoption ->
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            Text("MOBANT Standards Compliance", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text("${adoption.compliancePct}%", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        }
                        LinearProgressIndicator(
                            progress = { (adoption.compliancePct / 100f).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            text = "${adoption.adoptedCurrentCount}/${adoption.totalApplicable} adopted · ${adoption.pendingMustCount} must pending · ${adoption.pendingShouldCount} should pending",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        state.quotas?.let { quotas ->
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    modifier = Modifier.fillMaxWidth().testTag("papihost_sync_caps_card"),
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = stringResource(R.string.papihost_sync_caps_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        val capMb = quotas.maxSingleFileBytes?.let { "${it / (1024L * 1024L)} MB" } ?: "n/a"
                        val usedKb = quotas.usedBytes / 1024L
                        val engine = quotas.syncCapabilities?.engineLabel ?: if (state.isServantBackend) "cas" else "zip_vfs"
                        Text(
                            text = "Engine: $engine · Cap: $capMb · Used: $usedKb KB · Source: ${quotas.sourceResourceUri}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        quotas.syncCapabilities?.let { caps ->
                            val badges = buildList {
                                if (caps.deltaChanges) add("delta")
                                if (caps.batchStat) add("batch_stat")
                                if (caps.batchPresignUpload) add("batch_upload")
                                if (caps.batchPresignDownload) add("batch_download")
                                if (caps.revocableShares) add("revocable_shares")
                                if (caps.range206) add("range_206")
                                if (caps.expectedSha256Upload) add("sha256_pin")
                                if (caps.contentAddressedDedup) add("cas_dedup")
                            }
                            if (badges.isNotEmpty()) {
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    badges.forEach { flag ->
                                        Surface(
                                            shape = MaterialTheme.shapes.small,
                                            color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                        ) {
                                            Text(
                                                text = flag,
                                                style = MaterialTheme.typography.labelSmall,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        state.whoAmI?.let { who ->
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Active Token Scope", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text(
                            text = "Tier: ${who.tier.ifBlank { "unknown" }} · Project key: ${state.projectKey} · Tools: ${who.allowedTools.size} · Email: ${if (who.allowEmail) "Enabled" else "Off"}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        who.tokenExpiresAtIso?.let { exp ->
                            Text(
                                text = "Expires: $exp",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }

        state.schemaDrift?.let { drift ->
            item {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = if (drift.isDrifted) {
                            MaterialTheme.colorScheme.tertiaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerLow
                        },
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = if (drift.isDrifted) {
                                stringResource(R.string.papihost_schema_drift_title)
                            } else {
                                "Tool Schema In Sync"
                            },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = if (drift.isDrifted) {
                                "Cached #${drift.shortCachedHash} → Remote #${drift.shortRemoteHash}. Refresh cached tools to avoid validation errors."
                            } else {
                                "Schema hash #${drift.shortRemoteHash} matches cached capabilities."
                            },
                            style = MaterialTheme.typography.bodySmall,
                        )
                        val breakingVer = state.schemaChangelog?.latestBreakingChangeVersion
                            ?: state.digest?.latestBreakingChangeVersion
                        if (!breakingVer.isNullOrBlank()) {
                            Text(
                                text = "Latest breaking change: v$breakingVer",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        state.schemaChangelog?.entries?.firstOrNull()?.let { latest ->
                            val tag = if (latest.breaking) "BREAKING" else "non-breaking"
                            Text(
                                text = "v${latest.version} ($tag): +${latest.addedTools.size} added, -${latest.removedTools.size} removed, ${latest.argChanges.size} arg change(s)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (drift.isDrifted) {
                                Button(
                                    onClick = onSyncToolsSchema,
                                    modifier = Modifier.testTag("papihost_schema_refresh_button"),
                                ) {
                                    Text(stringResource(R.string.papihost_sync_tools))
                                }
                            }
                            OutlinedButton(
                                onClick = onLoadSchemaChangelog,
                                modifier = Modifier.testTag("papihost_view_changelog_button"),
                            ) {
                                Text(stringResource(R.string.papihost_view_changelog))
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PapiHostStandardsTab(
    state: PapiHostHubUiState,
    onQueryChange: (String) -> Unit,
    onTrustFilterChange: (String) -> Unit,
    onRefresh: () -> Unit,
    onSelectStandard: (PapiHostKbStandard) -> Unit,
    onEndorse: (PapiHostKbStandard, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = state.standardsQuery,
            onValueChange = onQueryChange,
            placeholder = { Text(stringResource(R.string.papihost_search_standards_hint)) },
            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("papihost_standards_search_input"),
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(vertical = 8.dp),
        ) {
            listOf("all" to "All", "verified" to "Verified", "community" to "Community").forEach { (key, label) ->
                FilterChip(
                    selected = state.standardsTrustFilter == key,
                    onClick = { onTrustFilterChange(key) },
                    label = { Text(label) },
                )
            }
            AssistChip(onClick = onRefresh, label = { Text(stringResource(R.string.papihost_refresh)) })
        }
        LazyColumn(
            contentPadding = PaddingValues(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.weight(1f),
        ) {
            items(state.filteredStandards, key = { it.slug.ifBlank { it.id } }) { item ->
                Card(
                    modifier = Modifier.fillMaxWidth().clickable { onSelectStandard(item) }.testTag("papihost_standard_card_${item.slug}"),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(
                                imageVector = if (item.trustLevel == "verified") Icons.Outlined.Verified else Icons.Outlined.Warning,
                                contentDescription = item.trustLevel,
                                tint = if (item.trustLevel == "verified") MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = item.title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (item.summary.isNotBlank()) {
                            Text(
                                text = item.summary,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AssistChip(onClick = { onEndorse(item, "helpful") }, label = { Text(stringResource(R.string.papihost_endorse_helpful)) })
                            AssistChip(onClick = { onEndorse(item, "adopted") }, label = { Text(stringResource(R.string.papihost_endorse_adopted)) })
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PapiHostRoadmapTab(
    state: PapiHostHubUiState,
    onQueryChange: (String) -> Unit,
    onStatusFilterChange: (String) -> Unit,
    onRefresh: () -> Unit,
    onUpvote: (PapiHostFeatureItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = state.featuresQuery,
            onValueChange = onQueryChange,
            placeholder = { Text(stringResource(R.string.papihost_search_features_hint)) },
            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("papihost_features_search_input"),
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(vertical = 8.dp),
        ) {
            listOf("all" to "All", "open" to "Open", "shipped" to "Shipped").forEach { (key, label) ->
                FilterChip(
                    selected = state.featuresStatusFilter == key,
                    onClick = { onStatusFilterChange(key) },
                    label = { Text(label) },
                )
            }
            AssistChip(onClick = onRefresh, label = { Text(stringResource(R.string.papihost_refresh)) })
        }
        LazyColumn(
            contentPadding = PaddingValues(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.weight(1f),
        ) {
            items(state.filteredFeatures, key = { it.id }) { item ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    modifier = Modifier.fillMaxWidth().testTag("papihost_feature_card_${item.id}"),
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = item.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "${item.status.uppercase()} · ${item.priority.uppercase()} · ${item.targetArea} · Votes: ${item.votesCount}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (item.votingProjects.isNotEmpty()) {
                            Text(
                                text = "Voted by: ${item.votingProjects.joinToString(", ")}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        if (item.status != "shipped") {
                            OutlinedButton(onClick = { onUpvote(item) }) {
                                Icon(Icons.Outlined.ThumbUp, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.papihost_upvote_feature))
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PapiHostSyncTab(
    state: PapiHostHubUiState,
    onRefreshPlan: (forceFull: Boolean) -> Unit,
    onRefreshShares: () -> Unit,
    onVerifyBatchStats: () -> Unit,
    onSelectShareTtl: (Int) -> Unit,
    onUpload: (SyncPlanItem) -> Unit,
    onRequestOffload: (SyncPlanItem) -> Unit,
    onDownload: (SyncPlanItem) -> Unit,
    onShareLink: (SyncPlanItem) -> Unit,
    onCopyShareUrl: (String) -> Unit,
    onRequestRevokeShare: (PapiHostActiveShare) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Workspace Sync & Cloud Offload", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                val modeSuffix = if (state.lastSyncModeLabel.isNotBlank()) " · ${state.lastSyncModeLabel}" else ""
                Text(
                    text = "Cap: ${state.syncPolicy.maxFileBytes / (1024 * 1024)} MB · SHA-256 verified$modeSuffix",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(8.dp))
            Button(
                onClick = { onRefreshPlan(false) },
                enabled = !state.isSyncingItem,
                modifier = Modifier.testTag("papihost_sync_plan_button"),
            ) {
                Text(stringResource(R.string.papihost_sync_now))
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AssistChip(
                onClick = { onRefreshPlan(true) },
                enabled = !state.isSyncingItem,
                label = { Text(stringResource(R.string.papihost_full_rescan)) },
                modifier = Modifier.testTag("papihost_full_rescan_chip"),
            )
            AssistChip(
                onClick = onVerifyBatchStats,
                enabled = !state.isSyncingItem,
                label = { Text(stringResource(R.string.papihost_verify_etags)) },
                modifier = Modifier.testTag("papihost_verify_etags_chip"),
            )
            AssistChip(
                onClick = onRefreshShares,
                enabled = !state.isSyncingItem,
                label = { Text("Shares (${state.activeShares.size})") },
                modifier = Modifier.testTag("papihost_refresh_shares_chip"),
            )
            PapiHostSyncPolicy.SHARE_TTL_PRESETS_SECONDS.forEach { ttl ->
                val label = when {
                    ttl < 3600 -> "${ttl / 60}m"
                    else -> "${ttl / 3600}h"
                }
                FilterChip(
                    selected = state.selectedShareTtlSeconds == ttl,
                    onClick = { onSelectShareTtl(ttl) },
                    label = { Text("TTL $label") },
                    modifier = Modifier.testTag("papihost_share_ttl_$ttl"),
                )
            }
        }
        if (state.isSyncingItem) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            if (state.activeSyncLabel.isNotBlank()) {
                Text(state.activeSyncLabel, style = MaterialTheme.typography.labelSmall)
            }
        }
        LazyColumn(
            contentPadding = PaddingValues(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.weight(1f),
        ) {
            if (state.activeShares.isNotEmpty()) {
                item {
                    Text(
                        text = stringResource(R.string.papihost_active_shares_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                items(state.activeShares, key = { "share_${it.shareId}" }) { share ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                        modifier = Modifier.fillMaxWidth().testTag("papihost_active_share_${share.shareId}"),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(share.fileName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                val quotaNote = share.maxDownloads?.let { " · ${share.downloadsCount}/$it dl" }.orEmpty()
                                val kindNote = if (share.isServerManaged) "server-managed" else "isolated copy"
                                Text(
                                    text = "${share.expiresAt ?: "TTL ${share.ttlSeconds / 60}m"} · $kindNote$quotaNote",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (share.url.isNotBlank()) {
                                    AssistChip(onClick = { onCopyShareUrl(share.url) }, label = { Text(stringResource(R.string.papihost_copy_share_link)) })
                                }
                                AssistChip(
                                    onClick = { onRequestRevokeShare(share) },
                                    label = { Text(stringResource(R.string.papihost_revoke_share)) },
                                    modifier = Modifier.testTag("papihost_revoke_share_button"),
                                )
                            }
                        }
                    }
                }
            }
            if (state.syncPlan.isEmpty()) {
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                        Text(
                            text = "Tap Refresh Sync Plan to diff local workspace files against applh.com/mcp VFS.",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                }
            }
            items(state.syncPlan, key = { it.remotePath }) { item ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(
                                imageVector = when (item.action) {
                                    SyncPlanAction.ALREADY_SYNCED -> Icons.Outlined.CloudDone
                                    SyncPlanAction.UPLOAD -> Icons.Outlined.CloudUpload
                                    SyncPlanAction.DOWNLOAD_STUB -> Icons.Outlined.Download
                                    else -> Icons.Outlined.CloudOff
                                },
                                contentDescription = item.action.name,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = item.relativePath.substringAfterLast('/'),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            text = "${item.action.name} · ${item.reason}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            when (item.action) {
                                SyncPlanAction.UPLOAD -> AssistChip(onClick = { onUpload(item) }, label = { Text(stringResource(R.string.papihost_upload_file)) })
                                SyncPlanAction.ALREADY_SYNCED -> {
                                    AssistChip(onClick = { onShareLink(item) }, label = { Text(stringResource(R.string.papihost_share_link)) }, leadingIcon = { Icon(Icons.Outlined.Link, null, Modifier.size(16.dp)) })
                                    AssistChip(onClick = { onRequestOffload(item) }, label = { Text(stringResource(R.string.papihost_offload_cloud)) })
                                }
                                SyncPlanAction.DOWNLOAD_STUB -> {
                                    AssistChip(onClick = { onDownload(item) }, label = { Text(stringResource(R.string.papihost_download_stub)) })
                                    AssistChip(onClick = { onShareLink(item) }, label = { Text(stringResource(R.string.papihost_share_link)) })
                                }
                                else -> Unit
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MetricPill(label: String, value: String) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
