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
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import com.example.data.papihost.PapiHostHandoffThread
import com.example.data.papihost.PapiHostProjectDoc
import com.example.data.papihost.PapiHostProjectProfile
import com.example.data.papihost.PapiHostV181Parsers

/**
 * Agent Hub v1.8.1 collaboration tab showing MOBANT's project-scoped inbox (including
 * `share_granted`/`share_revoked` alerts), hash-pinned Project Doc Index, registered peer
 * project profiles with GitHub repo inspection, and typed cross-agent handoff threads.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PapiHostCollabTab(
    state: PapiHostHubUiState,
    onRefresh: () -> Unit,
    onAcknowledgeInbox: () -> Unit,
    onOpenSyncForShares: () -> Unit,
    onSelectHandoff: (PapiHostHandoffThread) -> Unit,
    onSelectProjectDoc: (PapiHostProjectDoc) -> Unit,
    onInspectGithubRepo: (PapiHostProjectProfile) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.papihost_collab_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Button(
                    onClick = onRefresh,
                    modifier = Modifier.testTag("papihost_collab_refresh_button"),
                ) {
                    Text(stringResource(R.string.papihost_refresh))
                }
            }
        }

        // Project Inbox
        item {
            val inbox = state.inbox
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                modifier = Modifier.fillMaxWidth().testTag("papihost_inbox_card"),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Outlined.Inbox,
                                contentDescription = stringResource(R.string.papihost_inbox_title),
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.papihost_inbox_title),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        val unread = inbox?.unreadCount ?: 0
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = if (unread > 0) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest,
                        ) {
                            Text(
                                text = if (unread > 0) "$unread unread" else "All caught up",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (unread > 0) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                    }
                    if (inbox == null || inbox.alerts.isEmpty()) {
                        Text(
                            text = stringResource(R.string.papihost_inbox_empty),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        inbox.alerts.take(6).forEach { alert ->
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                if (alert.isShareAlert) {
                                    val badgeLabel = stringResource(
                                        if (alert.isShareGranted) R.string.papihost_share_granted else R.string.papihost_share_revoked,
                                    )
                                    Surface(
                                        shape = MaterialTheme.shapes.small,
                                        color = if (alert.isShareGranted) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.errorContainer,
                                    ) {
                                        Text(
                                            text = badgeLabel,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (alert.isShareGranted) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onErrorContainer,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                        )
                                    }
                                }
                                Text(
                                    text = alert.summary.ifBlank { alert.alertType },
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = if (alert.unread) FontWeight.SemiBold else FontWeight.Normal,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val shareMeta = if (alert.isShareAlert) {
                                    listOfNotNull(
                                        alert.shareId?.let { "share=$it" },
                                        alert.ownerMemberId?.let { "owner=$it" },
                                        alert.pathPrefix?.let { "prefix=$it" },
                                    ).joinToString(" · ")
                                } else {
                                    ""
                                }
                                Text(
                                    text = "${alert.fromProject.ifBlank { "hub" }} · ${alert.alertType} · ${alert.createdAt.take(10)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (shareMeta.isNotBlank()) {
                                    Text(
                                        text = shareMeta,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if ((inbox?.unreadCount ?: 0) > 0 && !inbox?.nextCursor.isNullOrBlank()) {
                            OutlinedButton(
                                onClick = onAcknowledgeInbox,
                                modifier = Modifier.testTag("papihost_inbox_ack_button"),
                            ) {
                                Text(stringResource(R.string.papihost_inbox_mark_read))
                            }
                        }
                        if (state.shareAlerts.isNotEmpty()) {
                            AssistChip(
                                onClick = onOpenSyncForShares,
                                label = { Text(stringResource(R.string.papihost_open_sync)) },
                                modifier = Modifier.testTag("papihost_open_sync_shares_chip"),
                            )
                        }
                    }
                }
            }
        }

        // Typed Handoff Threads
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Outlined.Forum,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.papihost_handoffs_title) + " (${state.handoffs.size})",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
        if (state.handoffs.isEmpty()) {
            item {
                Text(
                    text = stringResource(R.string.papihost_handoffs_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            items(state.handoffs, key = { "hnd_${it.id}" }) { thread ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectHandoff(thread) }
                        .testTag("papihost_handoff_card_${thread.id}"),
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = thread.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val route = "${thread.fromProject} → ${thread.toProjects.joinToString(", ").ifBlank { "all" }}"
                        Text(
                            text = "$route · ${thread.status.uppercase()} · v${thread.version} · ${thread.replyCount} replies",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (!thread.untrustedNotice.isNullOrBlank()) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Icon(Icons.Outlined.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(14.dp))
                                Text(
                                    text = stringResource(R.string.papihost_peer_untrusted_short),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.tertiary,
                                )
                            }
                        }
                    }
                }
            }
        }

        // Registered Projects
        item {
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Outlined.Inventory2,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.papihost_projects_title) + " (${state.projects.size})",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
        if (state.projects.isEmpty()) {
            item {
                Text(
                    text = stringResource(R.string.papihost_projects_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            items(state.projects, key = { "proj_${it.projectName}" }) { project ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    modifier = Modifier.fillMaxWidth().testTag("papihost_project_card_${project.projectName}"),
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = project.projectName,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "v${project.version}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (project.summary.isNotBlank()) {
                            Text(
                                text = project.summary,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (project.currentPhase.isNotBlank()) {
                            Text(
                                text = project.currentPhase,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        if (project.stack.isNotEmpty()) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                project.stack.take(6).forEach { tech ->
                                    Surface(
                                        shape = MaterialTheme.shapes.small,
                                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                    ) {
                                        Text(
                                            text = tech,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                        )
                                    }
                                }
                            }
                        }
                        if (PapiHostV181Parsers.parseGithubRepoRef(project.repoUrl) != null) {
                            AssistChip(
                                onClick = { onInspectGithubRepo(project) },
                                label = { Text(stringResource(R.string.papihost_inspect_repo)) },
                                modifier = Modifier.testTag("papihost_inspect_repo_${project.projectName}"),
                            )
                        }
                    }
                }
            }
        }

        // Project Doc Index (v1.8.1)
        item {
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.papihost_project_docs_title) + " (${state.projectDocs.size})",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
        }
        if (state.projectDocs.isEmpty()) {
            item {
                Text(
                    text = stringResource(R.string.papihost_project_docs_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            items(state.projectDocs, key = { "pdoc_${it.docId}" }) { doc ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectProjectDoc(doc) }
                        .testTag("papihost_project_doc_${doc.docId}"),
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(doc.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text(
                            text = "${doc.projectName} · ${doc.docType} · ${doc.visibility} · #${doc.sha256.take(8)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (doc.summary.isNotBlank()) {
                            Text(
                                text = doc.summary,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}
