package com.example.ui.papihost

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.papihost.PapiHostHubTab
import com.example.ui.viewmodel.MobantUiState
import com.example.ui.viewmodel.MobantViewModel

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PapiHostHubMiniAppScreen(
    uiState: MobantUiState,
    viewModel: MobantViewModel,
    modifier: Modifier = Modifier,
) {
    val hubState = uiState.papiHostHub
    val controller = viewModel.papiHostHubController
    val context = LocalContext.current

    when {
        hubState.selectedGithubFile != null -> BackHandler { controller.clearSelectedGithubFile() }
        hubState.githubManifest != null -> BackHandler { controller.clearGithubManifest() }
        hubState.selectedProjectDoc != null -> BackHandler { controller.clearSelectedProjectDoc() }
        hubState.selectedStandard != null -> BackHandler { controller.clearSelectedStandard() }
        hubState.selectedHandoff != null -> BackHandler { controller.clearSelectedHandoff() }
    }

    Column(modifier = modifier.fillMaxSize()) {
        // Header bar
        Surface(
            tonalElevation = 2.dp,
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Icon(
                            imageVector = Icons.Outlined.Hub,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp),
                        )
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(
                                text = stringResource(R.string.papihost_title),
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = hubState.selectedServer?.name ?: stringResource(R.string.papihost_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    hubState.rateLimit?.let { rl ->
                        if (rl.remaining != null && rl.limit != null) {
                            Surface(
                                shape = MaterialTheme.shapes.small,
                                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                            ) {
                                Text(
                                    text = "Quota ${rl.remaining}/${rl.limit}",
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }
                }
                if (hubState.compatibleServers.size > 1) {
                    Spacer(Modifier.height(6.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        hubState.compatibleServers.forEach { srv ->
                            FilterChip(
                                selected = srv.id == hubState.selectedServer?.id,
                                onClick = { controller.selectServer(srv) },
                                label = { Text(srv.name) },
                                modifier = Modifier.testTag("papihost_server_chip_${srv.id}"),
                            )
                        }
                    }
                }
                if (hubState.isLoading) {
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                hubState.errorMessage?.let { err ->
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = err,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }

        if (hubState.compatibleServers.isEmpty()) {
            Column(
                modifier = Modifier.fillMaxSize().padding(28.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Extension,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(48.dp),
                )
                Spacer(Modifier.height(14.dp))
                Text(
                    text = stringResource(R.string.papihost_empty_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.papihost_empty_desc),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(16.dp))
                Button(
                    onClick = { controller.openMcpServers() },
                    modifier = Modifier.testTag("papihost_empty_open_mcp_button"),
                ) {
                    Text(stringResource(R.string.papihost_open_mcp))
                }
            }
            return@Column
        }

        ScrollableTabRow(
            selectedTabIndex = PapiHostHubTab.entries.indexOf(hubState.activeTab),
            edgePadding = 12.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            PapiHostHubTab.entries.forEach { tab ->
                val unread = hubState.inbox?.unreadCount ?: 0
                val tabLabel = if (tab == PapiHostHubTab.COLLAB && unread > 0) {
                    "${tab.label} ($unread)"
                } else {
                    tab.label
                }
                Tab(
                    selected = hubState.activeTab == tab,
                    onClick = { controller.selectTab(tab) },
                    text = { Text(tabLabel) },
                    modifier = Modifier.testTag("papihost_tab_${tab.name.lowercase()}"),
                )
            }
        }

        when (hubState.activeTab) {
            PapiHostHubTab.OVERVIEW -> PapiHostOverviewTab(
                state = hubState,
                onRefresh = { controller.refreshOverview() },
                onExportAgentsMd = { controller.exportAgentsMdBundle() },
                onSyncToolsSchema = { controller.syncToolsAfterSchemaDrift() },
                onLoadSchemaChangelog = { controller.loadSchemaChangelog() },
                modifier = Modifier.weight(1f),
            )
            PapiHostHubTab.COLLAB -> PapiHostCollabTab(
                state = hubState,
                onRefresh = controller::refreshCollaboration,
                onAcknowledgeInbox = controller::acknowledgeInbox,
                onOpenSyncForShares = controller::openSyncTabForShareAlerts,
                onSelectHandoff = controller::openHandoffDetail,
                onSelectProjectDoc = controller::openProjectDoc,
                onInspectGithubRepo = controller::inspectProjectGithubRepo,
                modifier = Modifier.weight(1f),
            )
            PapiHostHubTab.STANDARDS -> PapiHostStandardsTab(
                state = hubState,
                onQueryChange = controller::updateStandardsQuery,
                onTrustFilterChange = controller::updateStandardsTrustFilter,
                onRefresh = controller::refreshStandards,
                onSelectStandard = controller::openStandardDetail,
                onEndorse = controller::endorseStandard,
                modifier = Modifier.weight(1f),
            )
            PapiHostHubTab.ROADMAP -> PapiHostRoadmapTab(
                state = hubState,
                onQueryChange = controller::updateFeaturesQuery,
                onStatusFilterChange = controller::updateFeaturesStatusFilter,
                onRefresh = controller::refreshFeatures,
                onUpvote = controller::upvoteFeature,
                modifier = Modifier.weight(1f),
            )
            PapiHostHubTab.SYNC -> PapiHostSyncTab(
                state = hubState,
                onRefreshPlan = controller::refreshSyncPlan,
                onRefreshShares = controller::refreshActiveShares,
                onVerifyBatchStats = controller::verifySyncedBatchStats,
                onSelectShareTtl = controller::updateShareTtlSeconds,
                onUpload = controller::uploadPlanItem,
                onRequestOffload = controller::requestOffload,
                onDownload = controller::downloadStub,
                onShareLink = controller::createShareLink,
                onCopyShareUrl = { url ->
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("Share Link", url))
                },
                onRequestRevokeShare = controller::requestRevokeShare,
                modifier = Modifier.weight(1f),
            )
        }
    }

    // Standard detail dialog
    hubState.selectedStandard?.let { std ->
        AlertDialog(
            onDismissRequest = { controller.clearSelectedStandard() },
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(std.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    IconButton(onClick = { controller.clearSelectedStandard() }) {
                        Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.papihost_close_detail_cd))
                    }
                }
            },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (std.trustLevel != "verified") {
                        Text(
                            text = std.untrustedNotice ?: stringResource(R.string.papihost_community_notice),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.tertiary,
                        )
                    }
                    Text(
                        text = "v${std.version} · ${std.category} · ${std.severity.uppercase()} · ${std.trustLevel}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (std.projectsAdopted.isNotEmpty()) {
                        Text(
                            text = "Adopted by: ${std.projectsAdopted.joinToString(", ") { "${it.projectName} (${it.projectKey})" }}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    if (std.projectsHelpful.isNotEmpty()) {
                        Text(
                            text = "Helpful: ${std.projectsHelpful.joinToString(", ") { it.projectName }}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        text = std.contentMarkdown.ifBlank { std.summary },
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            },
            confirmButton = {
                Button(onClick = { controller.endorseStandard(std, "adopted") }) {
                    Text(stringResource(R.string.papihost_endorse_adopted))
                }
            },
            dismissButton = {
                TextButton(onClick = { controller.endorseStandard(std, "helpful") }) {
                    Text(stringResource(R.string.papihost_endorse_helpful))
                }
            },
        )
    }

    // Handoff detail dialog
    hubState.selectedHandoff?.let { handoff ->
        AlertDialog(
            onDismissRequest = { controller.clearSelectedHandoff() },
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(handoff.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    IconButton(onClick = { controller.clearSelectedHandoff() }) {
                        Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.papihost_close_detail_cd))
                    }
                }
            },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!handoff.untrustedNotice.isNullOrBlank()) {
                        Text(
                            text = handoff.untrustedNotice,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.tertiary,
                        )
                    }
                    Text(
                        text = "${handoff.fromProject} → ${handoff.toProjects.joinToString(", ")} · ${handoff.status.uppercase()} · v${handoff.version}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (handoff.summaryMarkdown.isNotBlank()) {
                        Text(handoff.summaryMarkdown, style = MaterialTheme.typography.bodySmall)
                    }
                    if (handoff.acceptanceCriteria.isNotEmpty()) {
                        Text(stringResource(R.string.papihost_acceptance_criteria), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                        handoff.acceptanceCriteria.forEach { criterion ->
                            Text("• $criterion", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    if (handoff.replies.isNotEmpty()) {
                        Text("Replies (${handoff.replies.size})", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                        handoff.replies.forEach { reply ->
                            Surface(
                                shape = MaterialTheme.shapes.small,
                                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        text = "${reply.fromProject} · ${reply.createdAt.take(10)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(reply.messageMarkdown, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { controller.clearSelectedHandoff() }) {
                    Text("Close")
                }
            },
        )
    }

    // Safe upload confirmation dialog
    hubState.pendingUploadConfirm?.let { item ->
        AlertDialog(
            onDismissRequest = { controller.dismissUploadConfirm() },
            title = { Text("Upload file to Cloud VFS?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Upload ${item.relativePath.substringAfterLast('/')} to ${item.remotePath} via presigned HTTPS (no Bearer header forwarded)?",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    if (hubState.pendingUploadHasPotentialSecrets) {
                        Text(
                            text = "Warning: This file appears to contain an API key, token, or password-like string. Review or redact before uploading.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = { controller.confirmUpload() },
                    modifier = Modifier.testTag("papihost_confirm_upload_button"),
                ) {
                    Text(stringResource(R.string.papihost_upload_file))
                }
            },
            dismissButton = {
                TextButton(onClick = { controller.dismissUploadConfirm() }) {
                    Text("Cancel")
                }
            },
        )
    }

    // Safe offload confirmation dialog
    hubState.pendingOffloadConfirm?.let { item ->
        AlertDialog(
            onDismissRequest = { controller.dismissOffloadConfirm() },
            title = { Text("Offload local copy to Cloud Stub?") },
            text = {
                Text(
                    "MOBANT will verify the remote SHA-256 ETag for ${item.relativePath.substringAfterLast('/')} before deleting local bytes. You can restore it anytime from Sync & Storage.",
                )
            },
            confirmButton = {
                Button(onClick = { controller.confirmOffload() }) {
                    Text(stringResource(R.string.papihost_offload_cloud))
                }
            },
            dismissButton = {
                TextButton(onClick = { controller.dismissOffloadConfirm() }) {
                    Text("Cancel")
                }
            },
        )
    }

    // Revoke share confirmation dialog
    hubState.pendingRevokeShare?.let { share ->
        AlertDialog(
            onDismissRequest = { controller.dismissRevokeShare() },
            title = { Text(stringResource(R.string.papihost_revoke_share_title)) },
            text = {
                Text(
                    if (share.isServerManaged) {
                        "Revoke server share ${share.shareId} for ${share.fileName}? Anyone with this link loses access immediately; your original file stays untouched."
                    } else {
                        "Delete the isolated shared copy ${share.remotePath}? The original workspace file stays intact."
                    },
                )
            },
            confirmButton = {
                Button(
                    onClick = { controller.confirmRevokeShare() },
                    modifier = Modifier.testTag("papihost_confirm_revoke_share_button"),
                ) {
                    Text(stringResource(R.string.papihost_revoke_share))
                }
            },
            dismissButton = {
                TextButton(onClick = { controller.dismissRevokeShare() }) {
                    Text("Cancel")
                }
            },
        )
    }

    // Signed share link dialog
    hubState.pendingShareLink?.let { share ->
        AlertDialog(
            onDismissRequest = { controller.dismissShareLink() },
            title = { Text("Signed Share Link Ready") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val modeLabel = when {
                        share.isServerManaged -> "Server-managed revocable link (${share.shareId})"
                        share.isRevocableCopy -> "Revocable shared copy"
                        else -> "Direct link (expires automatically)"
                    }
                    Text(
                        text = "${share.fileName} · Valid for ${share.ttlSeconds / 60} min · $modeLabel (no MCP token exposed).",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                        shape = MaterialTheme.shapes.small,
                    ) {
                        Text(
                            text = share.url,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { controller.openUrlInBrowser(share.url) }) {
                            Text(stringResource(R.string.papihost_open_browser))
                        }
                        OutlinedButton(onClick = {
                            controller.shareLinkViaEmail(share)
                            controller.dismissShareLink()
                        }) {
                            Text(stringResource(R.string.papihost_send_email_share))
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("Share Link", share.url))
                    controller.dismissShareLink()
                }) {
                    Text(stringResource(R.string.papihost_copy_share_link))
                }
            },
            dismissButton = {
                TextButton(onClick = { controller.dismissShareLink() }) {
                    Text("Close")
                }
            },
        )
    }

    PapiHostV181Dialogs(hubState = hubState, controller = controller)
}
