package com.example.ui.remote

import android.content.Context
import com.example.data.local.HttpsPresetEntity
import com.example.data.local.RemoteServerEntity
import com.example.data.local.SshSnippetEntity
import com.example.data.local.WorkspaceArtifactEntity
import com.example.data.remote.HttpsClientEngine
import com.example.data.remote.RemoteConnectOutcome
import com.example.data.remote.RemoteFileEntry
import com.example.data.remote.RemoteHttpsMethod
import com.example.data.remote.RemoteProtocolMode
import com.example.data.remote.RemoteRepository
import com.example.data.remote.RemoteSecretPayload
import com.example.data.remote.RemoteServerDraft
import com.example.data.remote.RemoteValidationAndSecurity
import com.example.data.remote.SshKeyGenerator
import com.example.data.remote.SshSftpEngine
import com.example.data.repository.MobantRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class RemoteServersController(
    private val context: Context,
    private val scope: CoroutineScope,
    private val mobantRepository: MobantRepository,
    private val onNotify: (String) -> Unit,
    private val onHandoffLogged: suspend (from: String, to: String, action: String, artifactName: String) -> Unit,
) : com.example.core.miniapp.MiniAppController<RemoteServersUiState> {
    val repository = RemoteRepository(context, sessionManager = mobantRepository.sessionManager)
    private val sshEngine = SshSftpEngine()
    private val httpsEngine = HttpsClientEngine()

    private val _state = MutableStateFlow(RemoteServersUiState())
    val state: StateFlow<RemoteServersUiState> = _state.asStateFlow()
    override val uiState: StateFlow<RemoteServersUiState> get() = state

    private var pendingRetryAction: (() -> Unit)? = null

    private val transferDelegate = RemoteTransferDelegate(
        scope = scope,
        repository = repository,
        mobantRepository = mobantRepository,
        sshEngine = sshEngine,
        httpsEngine = httpsEngine,
        state = _state,
        onNotify = onNotify,
        onHandoffLogged = onHandoffLogged,
        resolveSecret = ::resolveSecret,
        setPendingRetry = { pendingRetryAction = it },
        browseDirectory = ::browseDirectory,
    )

    private val executionDelegate = RemoteExecutionDelegate(
        scope = scope,
        repository = repository,
        mobantRepository = mobantRepository,
        sshEngine = sshEngine,
        httpsEngine = httpsEngine,
        state = _state,
        onNotify = onNotify,
        onHandoffLogged = onHandoffLogged,
        resolveSecret = ::resolveSecret,
        setPendingRetry = { pendingRetryAction = it },
    )

    init {
        scope.launch {
            repository.ensureDefaultSnippets()
        }
        scope.launch {
            combine(
                repository.servers,
                repository.trustedHostKeys,
                repository.allSnippets,
                repository.allHttpsPresets,
                repository.recentLogs,
            ) { servers, hostKeys, snippets, presets, logs ->
                Tuple5(servers, hostKeys, snippets, presets, logs)
            }.collect { (servers, hostKeys, snippets, presets, logs) ->
                _state.update { current ->
                    val resolvedId = if (servers.any { it.id == current.selectedServerId }) {
                        current.selectedServerId
                    } else {
                        servers.firstOrNull()?.id
                    }
                    val selected = servers.firstOrNull { it.id == resolvedId }
                    val newPath = if (resolvedId != current.selectedServerId && selected != null) {
                        RemoteValidationAndSecurity.sanitizeRemotePath(selected.baseRemotePath)
                    } else {
                        current.currentRemotePath
                    }
                    current.copy(
                        servers = servers,
                        selectedServerId = resolvedId,
                        trustedHostKeys = hostKeys,
                        snippets = snippets,
                        httpsPresets = presets,
                        activityLogs = logs,
                        currentRemotePath = newPath,
                    )
                }
            }
        }
    }

    fun selectServer(server: RemoteServerEntity) {
        val mode = RemoteProtocolMode.fromStored(server.protocolMode)
        val defaultTab = when {
            mode == RemoteProtocolMode.HTTPS -> RemoteDetailTab.HTTPS
            else -> RemoteDetailTab.FILES
        }
        _state.update {
            it.copy(
                selectedServerId = server.id,
                activeTab = defaultTab,
                currentRemotePath = RemoteValidationAndSecurity.sanitizeRemotePath(server.baseRemotePath),
                remoteEntries = emptyList(),
                remoteError = null,
                lastSshResult = null,
                lastSshError = null,
                lastHttpsResult = null,
                lastHttpsError = null,
            )
        }
    }

    fun selectTab(tab: RemoteDetailTab) {
        _state.update { it.copy(activeTab = tab) }
    }

    fun setLocalTargetFolder(folder: String) {
        _state.update { it.copy(localTargetFolder = folder) }
    }

    fun markServerUnlocked(serverId: Long, durationMs: Long = UNLOCK_WINDOW_MS) {
        val expiry = System.currentTimeMillis() + durationMs
        _state.update {
            it.copy(unlockedUntilByServer = it.unlockedUntilByServer + (serverId to expiry))
        }
    }

    fun lockAllSessions() {
        _state.update { it.copy(unlockedUntilByServer = emptyMap()) }
        onNotify("Locked all Remote Server sessions.")
    }

    fun saveServer(draft: RemoteServerDraft, onSaved: (RemoteServerEntity) -> Unit = {}) {
        scope.launch {
            val saved = repository.saveServer(draft)
            _state.update {
                it.copy(
                    selectedServerId = saved.id,
                    currentRemotePath = RemoteValidationAndSecurity.sanitizeRemotePath(saved.baseRemotePath),
                    generatedKeyPair = null,
                )
            }
            onNotify(if (draft.existingId == null) "Added server ${saved.name}" else "Updated ${saved.name}")
            onSaved(saved)
        }
    }

    fun deleteServer(server: RemoteServerEntity) {
        scope.launch {
            repository.deleteServerAndSecrets(server)
            _state.update {
                it.copy(
                    remoteEntries = emptyList(),
                    remoteError = null,
                    unlockedUntilByServer = it.unlockedUntilByServer - server.id,
                )
            }
            onNotify("Deleted ${server.name} and wiped encrypted credentials.")
        }
    }

    fun togglePinned(server: RemoteServerEntity) {
        scope.launch {
            repository.togglePinned(server)
        }
    }

    fun generateEd25519Key(comment: String = "mobant-tablet") {
        scope.launch {
            val keyPair = SshKeyGenerator.generateEd25519KeyPair(comment)
            _state.update { it.copy(generatedKeyPair = keyPair) }
            onNotify("Generated Ed25519 keypair (${keyPair.algorithm}).")
        }
    }

    fun clearGeneratedKeyPair() {
        _state.update { it.copy(generatedKeyPair = null) }
    }

    fun hasStoredSecret(alias: String): Boolean = repository.hasSecret(alias)

    fun dismissTofuPrompt() {
        pendingRetryAction = null
        _state.update { it.copy(pendingTofuPrompt = null) }
    }

    fun acceptTofuPromptAndRetry() {
        val prompt = _state.value.pendingTofuPrompt ?: return
        val retry = pendingRetryAction
        pendingRetryAction = null
        scope.launch {
            repository.pinHostKey(prompt.incoming)
            _state.value.servers.firstOrNull { it.id == prompt.serverId }?.let { server ->
                repository.logActivity(
                    server = server,
                    kind = "HOST_PIN",
                    summary = "Pinned ${prompt.incoming.algorithm} host key",
                    targetPathOrUrl = prompt.incoming.hostPortKey,
                    status = "SUCCESS",
                )
            }
            _state.update { it.copy(pendingTofuPrompt = null) }
            onNotify("Host key pinned for ${prompt.incoming.hostPortKey}.")
            retry?.invoke()
        }
    }

    fun revokeHostKey(hostPortKey: String) {
        scope.launch {
            repository.revokeHostKey(hostPortKey)
            onNotify("Removed pinned host key for $hostPortKey.")
        }
    }

    fun testConnection(server: RemoteServerEntity) {
        val mode = RemoteProtocolMode.fromStored(server.protocolMode)
        if (mode == RemoteProtocolMode.HTTPS) {
            runHttpsRequest(server, RemoteHttpsMethod.GET, "/health", "{}", "", 15)
            return
        }
        scope.launch {
            _state.update { it.copy(isTestingConnection = true, remoteError = null) }
            val secret = resolveSecret(server) ?: RemoteSecretPayload()
            val pinned = repository.getHostKey(server.host, server.sshPort)
            when (val outcome = sshEngine.testConnection(server, secret, pinned)) {
                is RemoteConnectOutcome.Success -> {
                    repository.updateConnectionStatus(server.id, "OK", outcome.latencyMs)
                    if (pinned != null) repository.markHostKeyVerified(pinned.hostPortKey)
                    repository.logActivity(
                        server, "HEALTH_CHECK", "SSH connected (${outcome.value})",
                        "${server.host}:${server.sshPort}", "SUCCESS", durationMs = outcome.latencyMs,
                    )
                    _state.update { it.copy(isTestingConnection = false) }
                    onNotify("Connected to ${server.name} (${outcome.latencyMs} ms).")
                    browseDirectory(server, _state.value.currentRemotePath)
                }
                is RemoteConnectOutcome.HostKeyPrompt -> {
                    val status = if (outcome.prompt.status.name == "MISMATCH") "HOST_MISMATCH" else "IDLE"
                    repository.updateConnectionStatus(server.id, status, null)
                    pendingRetryAction = { testConnection(server) }
                    _state.update {
                        it.copy(isTestingConnection = false, pendingTofuPrompt = outcome.prompt)
                    }
                }
                is RemoteConnectOutcome.Failure -> {
                    repository.updateConnectionStatus(server.id, "FAILED", null)
                    repository.logActivity(
                        server, "HEALTH_CHECK", outcome.message,
                        "${server.host}:${server.sshPort}", "FAILED",
                    )
                    _state.update { it.copy(isTestingConnection = false, remoteError = outcome.message) }
                    onNotify(outcome.message)
                }
            }
        }
    }

    fun browseDirectory(server: RemoteServerEntity, path: String) {
        val safePath = RemoteValidationAndSecurity.sanitizeRemotePath(path)
        scope.launch {
            _state.update {
                it.copy(isRemoteLoading = true, remoteError = null, currentRemotePath = safePath)
            }
            val secret = resolveSecret(server) ?: RemoteSecretPayload()
            val pinned = repository.getHostKey(server.host, server.sshPort)
            when (val outcome = sshEngine.listDirectory(server, secret, pinned, safePath)) {
                is RemoteConnectOutcome.Success -> {
                    repository.updateConnectionStatus(server.id, "OK", outcome.latencyMs)
                    if (pinned != null) repository.markHostKeyVerified(pinned.hostPortKey)
                    _state.update {
                        it.copy(
                            isRemoteLoading = false,
                            remoteEntries = outcome.value,
                            currentRemotePath = safePath,
                            remoteError = null,
                        )
                    }
                }
                is RemoteConnectOutcome.HostKeyPrompt -> {
                    pendingRetryAction = { browseDirectory(server, safePath) }
                    _state.update {
                        it.copy(isRemoteLoading = false, pendingTofuPrompt = outcome.prompt)
                    }
                }
                is RemoteConnectOutcome.Failure -> {
                    repository.updateConnectionStatus(server.id, "FAILED", null)
                    _state.update {
                        it.copy(isRemoteLoading = false, remoteError = outcome.message)
                    }
                }
            }
        }
    }

    fun createRemoteFolder(server: RemoteServerEntity, folderName: String) {
        val cleanName = RemoteValidationAndSecurity.sanitizeDownloadFilename(folderName)
        val fullPath = RemoteValidationAndSecurity.joinRemotePath(_state.value.currentRemotePath, cleanName)
        scope.launch {
            val secret = resolveSecret(server) ?: RemoteSecretPayload()
            val pinned = repository.getHostKey(server.host, server.sshPort)
            when (val outcome = sshEngine.createDirectory(server, secret, pinned, fullPath)) {
                is RemoteConnectOutcome.Success -> {
                    onNotify("Created $fullPath")
                    browseDirectory(server, _state.value.currentRemotePath)
                }
                is RemoteConnectOutcome.HostKeyPrompt -> {
                    pendingRetryAction = { createRemoteFolder(server, folderName) }
                    _state.update { it.copy(pendingTofuPrompt = outcome.prompt) }
                }
                is RemoteConnectOutcome.Failure -> onNotify(outcome.message)
            }
        }
    }

    fun renameRemoteEntry(server: RemoteServerEntity, entry: RemoteFileEntry, newName: String) {
        val parent = RemoteValidationAndSecurity.parentRemotePath(entry.fullPath)
        val safeNewName = RemoteValidationAndSecurity.sanitizeDownloadFilename(newName)
        val destPath = RemoteValidationAndSecurity.joinRemotePath(parent, safeNewName)
        scope.launch {
            val secret = resolveSecret(server) ?: RemoteSecretPayload()
            val pinned = repository.getHostKey(server.host, server.sshPort)
            when (val outcome = sshEngine.renameEntry(server, secret, pinned, entry.fullPath, destPath)) {
                is RemoteConnectOutcome.Success -> {
                    onNotify("Renamed to $safeNewName")
                    browseDirectory(server, _state.value.currentRemotePath)
                }
                is RemoteConnectOutcome.HostKeyPrompt -> {
                    pendingRetryAction = { renameRemoteEntry(server, entry, newName) }
                    _state.update { it.copy(pendingTofuPrompt = outcome.prompt) }
                }
                is RemoteConnectOutcome.Failure -> onNotify(outcome.message)
            }
        }
    }

    fun deleteRemoteEntry(server: RemoteServerEntity, entry: RemoteFileEntry) {
        scope.launch {
            val secret = resolveSecret(server) ?: RemoteSecretPayload()
            val pinned = repository.getHostKey(server.host, server.sshPort)
            when (val outcome = sshEngine.deleteEntry(server, secret, pinned, entry.fullPath, entry.isDirectory)) {
                is RemoteConnectOutcome.Success -> {
                    onNotify("Deleted ${entry.name}")
                    browseDirectory(server, _state.value.currentRemotePath)
                }
                is RemoteConnectOutcome.HostKeyPrompt -> {
                    pendingRetryAction = { deleteRemoteEntry(server, entry) }
                    _state.update { it.copy(pendingTofuPrompt = outcome.prompt) }
                }
                is RemoteConnectOutcome.Failure -> onNotify(outcome.message)
            }
        }
    }

    fun cancelActiveTransfer() = transferDelegate.cancelActiveTransfer()

    fun uploadWorkspaceArtifact(
        server: RemoteServerEntity,
        artifact: WorkspaceArtifactEntity,
        remoteDir: String = _state.value.currentRemotePath,
    ) = transferDelegate.uploadWorkspaceArtifact(server, artifact, remoteDir)

    fun downloadRemoteFile(server: RemoteServerEntity, entry: RemoteFileEntry) =
        transferDelegate.downloadRemoteFile(server, entry)

    fun dismissDownloadedBanner() {
        _state.update {
            it.copy(
                lastDownloadedArtifactId = null,
                lastDownloadedArtifactName = null,
                lastDownloadedArtifactMime = null,
                lastDownloadedArtifactFolder = null,
            )
        }
    }

    fun runSshSnippet(server: RemoteServerEntity, snippet: SshSnippetEntity) =
        executionDelegate.runSshSnippet(server, snippet)

    fun runCustomSshCommand(server: RemoteServerEntity, command: String, workingDir: String = "") =
        executionDelegate.runCustomSshCommand(server, command, workingDir)

    fun saveSnippet(snippet: SshSnippetEntity) = executionDelegate.saveSnippet(snippet)

    fun deleteSnippet(id: Long) = executionDelegate.deleteSnippet(id)

    fun saveSshOutputToNotes(server: RemoteServerEntity) = executionDelegate.saveSshOutputToNotes(server)

    fun runHttpsPreset(server: RemoteServerEntity, preset: HttpsPresetEntity) =
        executionDelegate.runHttpsPreset(server, preset)

    fun runHttpsRequest(
        server: RemoteServerEntity,
        method: RemoteHttpsMethod,
        relativePath: String,
        headersJson: String = "{}",
        bodyTemplate: String = "",
        timeoutSeconds: Int = 20,
        presetId: Long? = null,
        label: String = "${method.label} $relativePath",
    ) = executionDelegate.runHttpsRequest(
        server, method, relativePath, headersJson, bodyTemplate, timeoutSeconds, presetId, label,
    )

    fun saveHttpsPreset(preset: HttpsPresetEntity) = executionDelegate.saveHttpsPreset(preset)

    fun deleteHttpsPreset(id: Long) = executionDelegate.deleteHttpsPreset(id)

    fun saveHttpsResponseToNotes(server: RemoteServerEntity) =
        executionDelegate.saveHttpsResponseToNotes(server)

    fun clearLogs() {
        scope.launch {
            repository.clearLogs()
            onNotify("Cleared activity history.")
        }
    }

    fun openSendToServerDialog(request: SendToServerRequest) {
        _state.update {
            it.copy(sendToServerRequest = request, isSendingArtifact = false, sendError = null)
        }
    }

    fun dismissSendToServerDialog() {
        if (_state.value.isSendingArtifact) {
            cancelActiveTransfer()
        }
        _state.update {
            it.copy(sendToServerRequest = null, isSendingArtifact = false, sendError = null)
        }
    }

    fun executeSendToServer(
        server: RemoteServerEntity,
        useHttps: Boolean,
        remoteDirOrPath: String,
        useMultipartPost: Boolean = true,
    ) = transferDelegate.executeSendToServer(server, useHttps, remoteDirOrPath, useMultipartPost)

    private fun resolveSecret(server: RemoteServerEntity): RemoteSecretPayload? {
        if (server.secretKeyAlias.isBlank()) return null
        return repository.getSecret(server.secretKeyAlias)
    }

    private data class Tuple5<A, B, C, D, E>(val a: A, val b: B, val c: C, val d: D, val e: E)

    companion object {
        const val UNLOCK_WINDOW_MS = 15L * 60L * 1000L
    }
}
