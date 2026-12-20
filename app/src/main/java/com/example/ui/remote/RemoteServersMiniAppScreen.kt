package com.example.ui.remote

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import com.example.data.local.RemoteServerEntity
import com.example.data.remote.BiometricAuthHelper
import com.example.data.remote.BiometricGateResult
import com.example.data.remote.RemoteProtocolMode
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusSuccess
import com.example.ui.theme.StatusWarning
import com.example.ui.viewmodel.MobantUiState
import com.example.ui.viewmodel.MobantViewModel

@Composable
fun RemoteServersMiniAppScreen(
    uiState: MobantUiState,
    viewModel: MobantViewModel,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val activity = context as? FragmentActivity
    val controller = viewModel.remoteServersController
    val remoteState = uiState.remoteServers

    var showServerEditor by remember { mutableStateOf(false) }
    var serverToEdit by remember { mutableStateOf<RemoteServerEntity?>(null) }
    var compactShowingDetail by remember { mutableStateOf(false) }

    fun withUnlock(server: RemoteServerEntity, action: () -> Unit) {
        if (remoteState.isServerUnlocked(server)) {
            action()
            return
        }
        if (activity == null) {
            controller.markServerUnlocked(server.id)
            action()
            return
        }
        BiometricAuthHelper.authenticate(
            activity = activity,
            title = "Unlock ${server.name}",
            subtitle = "Confirm identity to decrypt credentials for this session",
        ) { result ->
            when (result) {
                BiometricGateResult.Success, BiometricGateResult.UnavailableFallbackAllowed -> {
                    controller.markServerUnlocked(server.id)
                    action()
                }
                is BiometricGateResult.CancelledOrFailed -> {
                    viewModel.showNotice(result.message)
                }
            }
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val isSplitPane = maxWidth >= 720.dp

            if (remoteState.servers.isEmpty()) {
                RemoteEmptyState(
                    onAddServer = {
                        serverToEdit = null
                        showServerEditor = true
                    },
                )
            } else if (isSplitPane) {
                Row(
                    modifier = Modifier.fillMaxSize().padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    ServerListPane(
                        servers = remoteState.servers,
                        selectedId = remoteState.selectedServer?.id,
                        onSelect = { controller.selectServer(it) },
                        onTogglePin = { controller.togglePinned(it) },
                        onAddServer = {
                            serverToEdit = null
                            showServerEditor = true
                        },
                        onLockAll = { controller.lockAllSessions() },
                        modifier = Modifier.width(300.dp),
                    )
                    remoteState.selectedServer?.let { server ->
                        ServerDetailPane(
                            server = server,
                            state = remoteState,
                            uiState = uiState,
                            showBackButton = false,
                            onBack = {},
                            onEditServer = {
                                serverToEdit = server
                                showServerEditor = true
                            },
                            onTestConnection = { withUnlock(server) { controller.testConnection(server) } },
                            onSelectTab = { controller.selectTab(it) },
                            onBrowse = { path -> withUnlock(server) { controller.browseDirectory(server, path) } },
                            onCreateFolder = { name -> withUnlock(server) { controller.createRemoteFolder(server, name) } },
                            onRenameEntry = { e, name -> withUnlock(server) { controller.renameRemoteEntry(server, e, name) } },
                            onDeleteEntry = { e -> withUnlock(server) { controller.deleteRemoteEntry(server, e) } },
                            onDownloadEntry = { e -> withUnlock(server) { controller.downloadRemoteFile(server, e) } },
                            onUploadArtifact = { a -> withUnlock(server) { controller.uploadWorkspaceArtifact(server, a) } },
                            onSelectLocalFolder = { controller.setLocalTargetFolder(it) },
                            onCancelTransfer = { controller.cancelActiveTransfer() },
                            onOpenDownloaded = { id, folder, mime ->
                                viewModel.handoffOpenDownloadedRemoteArtifact(id, folder, mime)
                            },
                            onDismissDownloaded = { controller.dismissDownloadedBanner() },
                            onRunSnippet = { s -> withUnlock(server) { controller.runSshSnippet(server, s) } },
                            onRunCustomCmd = { cmd, dir -> withUnlock(server) { controller.runCustomSshCommand(server, cmd, dir) } },
                            onSaveSnippet = { controller.saveSnippet(it) },
                            onDeleteSnippet = { controller.deleteSnippet(it) },
                            onSaveSshLog = { controller.saveSshOutputToNotes(server) },
                            onRunHttpsRequest = { m, p, b -> withUnlock(server) { controller.runHttpsRequest(server, m, p, "{}", b) } },
                            onRunHttpsPreset = { p -> withUnlock(server) { controller.runHttpsPreset(server, p) } },
                            onSaveHttpsPreset = { controller.saveHttpsPreset(it) },
                            onDeleteHttpsPreset = { controller.deleteHttpsPreset(it) },
                            onSaveHttpsResponse = { controller.saveHttpsResponseToNotes(server) },
                            onRevokeHostKey = { controller.revokeHostKey(it) },
                            onDeleteServer = { controller.deleteServer(server) },
                            onClearLogs = { controller.clearLogs() },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            } else {
                if (compactShowingDetail && remoteState.selectedServer != null) {
                    BackHandler { compactShowingDetail = false }
                    val server = remoteState.selectedServer!!
                    ServerDetailPane(
                        server = server,
                        state = remoteState,
                        uiState = uiState,
                        showBackButton = true,
                        onBack = { compactShowingDetail = false },
                        onEditServer = {
                            serverToEdit = server
                            showServerEditor = true
                        },
                        onTestConnection = { withUnlock(server) { controller.testConnection(server) } },
                        onSelectTab = { controller.selectTab(it) },
                        onBrowse = { path -> withUnlock(server) { controller.browseDirectory(server, path) } },
                        onCreateFolder = { name -> withUnlock(server) { controller.createRemoteFolder(server, name) } },
                        onRenameEntry = { e, name -> withUnlock(server) { controller.renameRemoteEntry(server, e, name) } },
                        onDeleteEntry = { e -> withUnlock(server) { controller.deleteRemoteEntry(server, e) } },
                        onDownloadEntry = { e -> withUnlock(server) { controller.downloadRemoteFile(server, e) } },
                        onUploadArtifact = { a -> withUnlock(server) { controller.uploadWorkspaceArtifact(server, a) } },
                        onSelectLocalFolder = { controller.setLocalTargetFolder(it) },
                        onCancelTransfer = { controller.cancelActiveTransfer() },
                        onOpenDownloaded = { id, folder, mime ->
                            viewModel.handoffOpenDownloadedRemoteArtifact(id, folder, mime)
                        },
                        onDismissDownloaded = { controller.dismissDownloadedBanner() },
                        onRunSnippet = { s -> withUnlock(server) { controller.runSshSnippet(server, s) } },
                        onRunCustomCmd = { cmd, dir -> withUnlock(server) { controller.runCustomSshCommand(server, cmd, dir) } },
                        onSaveSnippet = { controller.saveSnippet(it) },
                        onDeleteSnippet = { controller.deleteSnippet(it) },
                        onSaveSshLog = { controller.saveSshOutputToNotes(server) },
                        onRunHttpsRequest = { m, p, b -> withUnlock(server) { controller.runHttpsRequest(server, m, p, "{}", b) } },
                        onRunHttpsPreset = { p -> withUnlock(server) { controller.runHttpsPreset(server, p) } },
                        onSaveHttpsPreset = { controller.saveHttpsPreset(it) },
                        onDeleteHttpsPreset = { controller.deleteHttpsPreset(it) },
                        onSaveHttpsResponse = { controller.saveHttpsResponseToNotes(server) },
                        onRevokeHostKey = { controller.revokeHostKey(it) },
                        onDeleteServer = {
                            controller.deleteServer(server)
                            compactShowingDetail = false
                        },
                        onClearLogs = { controller.clearLogs() },
                        modifier = Modifier.fillMaxSize().padding(12.dp),
                    )
                } else {
                    ServerListPane(
                        servers = remoteState.servers,
                        selectedId = remoteState.selectedServer?.id,
                        onSelect = {
                            controller.selectServer(it)
                            compactShowingDetail = true
                        },
                        onTogglePin = { controller.togglePinned(it) },
                        onAddServer = {
                            serverToEdit = null
                            showServerEditor = true
                        },
                        onLockAll = { controller.lockAllSessions() },
                        modifier = Modifier.fillMaxSize().padding(12.dp),
                    )
                }
            }
        }

        if (remoteState.servers.isNotEmpty()) {
            FloatingActionButton(
                onClick = {
                    serverToEdit = null
                    showServerEditor = true
                },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(18.dp)
                    .testTag("remote_add_server_fab"),
            ) {
                Icon(Icons.Filled.Add, contentDescription = "Add remote server")
            }
        }
    }

    if (showServerEditor) {
        ServerEditorDialog(
            initialServer = serverToEdit,
            hasExistingSecret = serverToEdit?.let { controller.hasStoredSecret(it.secretKeyAlias) } ?: false,
            generatedKeyPair = remoteState.generatedKeyPair,
            onGenerateKey = { controller.generateEd25519Key(it) },
            onClearGeneratedKey = { controller.clearGeneratedKeyPair() },
            onSave = { draft ->
                controller.saveServer(draft) {
                    showServerEditor = false
                    serverToEdit = null
                }
            },
            onDismiss = {
                showServerEditor = false
                serverToEdit = null
            },
        )
    }

    remoteState.pendingTofuPrompt?.let { prompt ->
        TofuHostKeyDialog(
            prompt = prompt,
            onTrustAndPin = { controller.acceptTofuPromptAndRetry() },
            onCancel = { controller.dismissTofuPrompt() },
        )
    }
}

@Composable
private fun RemoteEmptyState(onAddServer: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(28.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Surface(
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier.size(72.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    Icons.Filled.Dns,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(36.dp),
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        Text("Connect Remote Servers", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(8.dp))
        Text(
            "Browse SFTP files, publish tutorials and PDFs straight from MOBANT, run saved SSH snippets, and test HTTPS endpoints with hardware-encrypted credentials.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(20.dp))
        Button(onClick = onAddServer, modifier = Modifier.testTag("remote_empty_add_button")) {
            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Add First Server")
        }
    }
}

@Composable
private fun ServerListPane(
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
private fun ServerDetailPane(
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
    onRenameEntry: (com.example.data.remote.RemoteFileEntry, String) -> Unit,
    onDeleteEntry: (com.example.data.remote.RemoteFileEntry) -> Unit,
    onDownloadEntry: (com.example.data.remote.RemoteFileEntry) -> Unit,
    onUploadArtifact: (com.example.data.local.WorkspaceArtifactEntity) -> Unit,
    onSelectLocalFolder: (String) -> Unit,
    onCancelTransfer: () -> Unit,
    onOpenDownloaded: (Long, String, String?) -> Unit,
    onDismissDownloaded: () -> Unit,
    onRunSnippet: (com.example.data.local.SshSnippetEntity) -> Unit,
    onRunCustomCmd: (String, String) -> Unit,
    onSaveSnippet: (com.example.data.local.SshSnippetEntity) -> Unit,
    onDeleteSnippet: (Long) -> Unit,
    onSaveSshLog: () -> Unit,
    onRunHttpsRequest: (com.example.data.remote.RemoteHttpsMethod, String, String) -> Unit,
    onRunHttpsPreset: (com.example.data.local.HttpsPresetEntity) -> Unit,
    onSaveHttpsPreset: (com.example.data.local.HttpsPresetEntity) -> Unit,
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
