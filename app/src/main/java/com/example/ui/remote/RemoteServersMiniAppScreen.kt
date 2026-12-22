package com.example.ui.remote

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import com.example.data.local.RemoteServerEntity
import com.example.data.remote.BiometricAuthHelper
import com.example.data.remote.BiometricGateResult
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
