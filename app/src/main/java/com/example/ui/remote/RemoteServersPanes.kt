package com.example.ui.remote

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.components.MobantEmptyState
import com.example.data.local.HttpsPresetEntity
import com.example.data.local.RemoteServerEntity
import com.example.data.local.SshSnippetEntity
import com.example.data.local.WorkspaceArtifactEntity
import com.example.data.remote.RemoteFileEntry
import com.example.data.remote.RemoteHttpsMethod
import com.example.data.remote.RemoteProtocolMode
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusSuccess
import com.example.ui.theme.StatusWarning
import com.example.ui.viewmodel.MobantUiState

@Composable
internal fun RemoteEmptyState(onAddServer: () -> Unit) {
    MobantEmptyState(
        icon = Icons.Filled.Dns,
        title = "Connect Remote Servers",
        description = "Browse SFTP files, publish tutorials and PDFs straight from MOBANT, run saved SSH snippets, and test HTTPS endpoints with hardware-encrypted credentials.",
        primaryActionLabel = "Add First Server",
        primaryActionIcon = Icons.Filled.Add,
        onPrimaryAction = onAddServer,
        primaryActionTestTag = "remote_empty_add_button",
        centeredInCard = false,
    )
}

@Composable
internal fun ServerListPane(
    servers: List<RemoteServerEntity>,
    selectedId: Long?,
    onSelect: (RemoteServerEntity) -> Unit,
    onTogglePin: (RemoteServerEntity) -> Unit,
    onAddServer: () -> Unit,
    onLockAll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("Remote Servers", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            IconButton(onClick = onLockAll, modifier = Modifier.testTag("remote_lock_all_button")) {
                Icon(Icons.Filled.Lock, contentDescription = "Lock all server sessions", modifier = Modifier.size(20.dp))
            }
            OutlinedButton(onClick = onAddServer, modifier = Modifier.testTag("remote_add_server_button")) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Add")
            }
        }

        LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(servers, key = { it.id }) { server ->
                val isSelected = server.id == selectedId
                val mode = RemoteProtocolMode.fromStored(server.protocolMode)
                val statusColor = when (server.lastStatus) {
                    "OK" -> StatusSuccess
                    "FAILED", "HOST_MISMATCH" -> StatusError
                    else -> StatusWarning
                }
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = if (isSelected) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f)
                        } else {
                            MaterialTheme.colorScheme.surface
                        },
                    ),
                    border = BorderStroke(
                        if (isSelected) 1.5.dp else 1.dp,
                        if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelect(server) }
                        .testTag("remote_server_card_${server.id}"),
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                server.name,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (server.requireBiometric) {
                                Icon(
                                    Icons.Filled.Fingerprint,
                                    contentDescription = "Biometric locked",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                            IconButton(onClick = { onTogglePin(server) }) {
                                Icon(
                                    imageVector = if (server.isPinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                                    contentDescription = "Pin server",
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                        val endpoint = if (mode.supportsSsh) "${server.username}@${server.host}:${server.sshPort}" else server.httpsBaseUrl
                        Text(
                            endpoint,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            StatusPill(text = mode.label, color = MaterialTheme.colorScheme.tertiary)
                            val latencyLabel = server.lastLatencyMs?.let { "$it ms" } ?: server.lastStatus
                            StatusPill(text = latencyLabel, color = statusColor)
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(72.dp)) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ServerDetailPane(
    server: RemoteServerEntity,
    state: RemoteServersUiState,
    uiState: MobantUiState,
    showBackButton: Boolean,
    onBack: () -> Unit,
    onEditServer: () -> Unit,
    onTestConnection: () -> Unit,
    onSelectTab: (RemoteDetailTab) -> Unit,
    onBrowse: (String) -> Unit,
    onCreateFolder: (String) -> Unit,
    onRenameEntry: (RemoteFileEntry, String) -> Unit,
    onDeleteEntry: (RemoteFileEntry) -> Unit,
    onDownloadEntry: (RemoteFileEntry) -> Unit,
    onUploadArtifact: (WorkspaceArtifactEntity) -> Unit,
    onSelectLocalFolder: (String) -> Unit,
    onCancelTransfer: () -> Unit,
    onOpenDownloaded: (Long, String, String?) -> Unit,
    onDismissDownloaded: () -> Unit,
    onRunSnippet: (SshSnippetEntity) -> Unit,
    onRunCustomCmd: (String, String) -> Unit,
    onSaveSnippet: (SshSnippetEntity) -> Unit,
    onDeleteSnippet: (Long) -> Unit,
    onSaveSshLog: () -> Unit,
    onRunHttpsRequest: (RemoteHttpsMethod, String, String) -> Unit,
    onRunHttpsPreset: (HttpsPresetEntity) -> Unit,
    onSaveHttpsPreset: (HttpsPresetEntity) -> Unit,
    onDeleteHttpsPreset: (Long) -> Unit,
    onSaveHttpsResponse: () -> Unit,
    onRevokeHostKey: (String) -> Unit,
    onDeleteServer: () -> Unit,
    onClearLogs: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val mode = RemoteProtocolMode.fromStored(server.protocolMode)
    val availableTabs = remember(mode) {
        buildList {
            if (mode.supportsSsh) {
                add(RemoteDetailTab.FILES)
                add(RemoteDetailTab.COMMANDS)
            }
            if (mode.supportsHttps) {
                add(RemoteDetailTab.HTTPS)
            }
            add(RemoteDetailTab.HISTORY)
        }
    }
    val currentTab = if (state.activeTab in availableTabs) state.activeTab else availableTabs.first()

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // Header bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (showBackButton) {
                IconButton(onClick = onBack, modifier = Modifier.testTag("remote_detail_back")) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to servers")
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(server.name, style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val subtitle = if (mode.supportsSsh) "${server.username}@${server.host}:${server.sshPort}" else server.httpsBaseUrl
                Text(
                    subtitle,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            OutlinedButton(
                onClick = onTestConnection,
                enabled = !state.isTestingConnection,
                modifier = Modifier.testTag("remote_test_connection_button"),
            ) {
                Icon(Icons.Filled.NetworkCheck, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(if (state.isTestingConnection) "Testing..." else "Test")
            }
            IconButton(onClick = onEditServer, modifier = Modifier.testTag("remote_edit_server_button")) {
                Icon(Icons.Filled.Edit, contentDescription = "Edit server")
            }
        }

        // Tab chips
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            availableTabs.forEach { tab ->
                FilterChip(
                    selected = currentTab == tab,
                    onClick = { onSelectTab(tab) },
                    label = { Text(tab.label) },
                    modifier = Modifier.testTag("remote_tab_${tab.name.lowercase()}"),
                )
            }
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when (currentTab) {
                RemoteDetailTab.FILES -> RemoteFilesTab(
                    server = server,
                    state = state,
                    workspaceFolders = uiState.workspaceFolders,
                    workspaceArtifacts = uiState.artifacts,
                    onBrowse = onBrowse,
                    onCreateFolder = onCreateFolder,
                    onRenameEntry = onRenameEntry,
                    onDeleteEntry = onDeleteEntry,
                    onDownloadEntry = onDownloadEntry,
                    onUploadArtifact = onUploadArtifact,
                    onSelectLocalFolder = onSelectLocalFolder,
                    onCancelTransfer = onCancelTransfer,
                    onOpenDownloadedArtifact = onOpenDownloaded,
                    onDismissDownloadedBanner = onDismissDownloaded,
                )
                RemoteDetailTab.COMMANDS -> RemoteCommandsTab(
                    server = server,
                    state = state,
                    onRunSnippet = onRunSnippet,
                    onRunCustomCommand = onRunCustomCmd,
                    onSaveSnippet = onSaveSnippet,
                    onDeleteSnippet = onDeleteSnippet,
                    onSaveOutputToNotes = onSaveSshLog,
                )
                RemoteDetailTab.HTTPS -> RemoteHttpsTab(
                    server = server,
                    state = state,
                    onRunRequest = onRunHttpsRequest,
                    onRunPreset = onRunHttpsPreset,
                    onSavePreset = onSaveHttpsPreset,
                    onDeletePreset = onDeleteHttpsPreset,
                    onSaveResponseToNotes = onSaveHttpsResponse,
                )
                RemoteDetailTab.HISTORY -> RemoteHistoryTab(
                    server = server,
                    pinnedHostKey = state.hostKeyForSelected(),
                    logs = state.logsForSelected(),
                    onRevokeHostKey = onRevokeHostKey,
                    onDeleteServer = onDeleteServer,
                    onClearLogs = onClearLogs,
                )
            }
        }
    }
}
