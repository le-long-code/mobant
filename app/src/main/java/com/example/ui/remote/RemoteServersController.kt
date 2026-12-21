package com.example.ui.remote

import android.content.Context
import android.webkit.MimeTypeMap
import com.example.core.miniapp.ArtifactKind
import com.example.data.local.HttpsPresetEntity
import com.example.data.local.RemoteServerEntity
import com.example.data.local.SshSnippetEntity
import com.example.data.local.WorkspaceArtifactEntity
import com.example.data.remote.HttpsClientEngine
import com.example.data.remote.RemoteAuthMethod
import com.example.data.remote.RemoteConnectOutcome
import com.example.data.remote.RemoteFileEntry
import com.example.data.remote.RemoteHttpsMethod
import com.example.data.remote.RemoteProtocolMode
import com.example.data.remote.RemoteRepository
import com.example.data.remote.RemoteSecretPayload
import com.example.data.remote.RemoteServerDraft
import com.example.data.remote.RemoteTransferProgress
import com.example.data.remote.RemoteValidationAndSecurity
import com.example.data.remote.SshKeyGenerator
import com.example.data.remote.SshSftpEngine
import com.example.data.repository.MobantRepository
import com.example.data.storage.WorkspaceStorageEngine
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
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
    val repository = RemoteRepository(context)
    private val sshEngine = SshSftpEngine()
    private val httpsEngine = HttpsClientEngine()

    private val _state = MutableStateFlow(RemoteServersUiState())
    val state: StateFlow<RemoteServersUiState> = _state.asStateFlow()
    override val uiState: StateFlow<RemoteServersUiState> get() = state

    private var activeTransferJob: Job? = null
    private var pendingRetryAction: (() -> Unit)? = null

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

    fun cancelActiveTransfer() {
        activeTransferJob?.cancel()
        activeTransferJob = null
        _state.update { it.copy(transferProgress = null, isSendingArtifact = false) }
        onNotify("Transfer cancelled.")
    }

    fun uploadWorkspaceArtifact(
        server: RemoteServerEntity,
        artifact: WorkspaceArtifactEntity,
        remoteDir: String = _state.value.currentRemotePath,
    ) {
        val localFile = mobantRepository.storageEngine.resolveFile(artifact.relativePath)
        if (!localFile.exists()) {
            onNotify("Local file missing: ${artifact.name}")
            return
        }
        activeTransferJob?.cancel()
        activeTransferJob = scope.launch {
            _state.update {
                it.copy(
                    transferProgress = RemoteTransferProgress(
                        label = "Uploading to ${server.name}",
                        fileName = artifact.name,
                        bytesTransferred = 0L,
                        totalBytes = localFile.length(),
                        isUpload = true,
                    ),
                )
            }
            val startMs = System.currentTimeMillis()
            try {
                val secret = resolveSecret(server) ?: RemoteSecretPayload()
                val pinned = repository.getHostKey(server.host, server.sshPort)
                when (
                    val outcome = sshEngine.uploadFile(
                        server = server,
                        secret = secret,
                        pinnedHostKey = pinned,
                        localFile = localFile,
                        remoteDir = remoteDir,
                        remoteFileName = artifact.name,
                        onProgress = { sent, total ->
                            _state.update { current ->
                                current.copy(
                                    transferProgress = current.transferProgress?.copy(
                                        bytesTransferred = sent,
                                        totalBytes = total,
                                    ),
                                )
                            }
                        },
                    )
                ) {
                    is RemoteConnectOutcome.Success -> {
                        val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
                        repository.updateConnectionStatus(server.id, "OK", outcome.latencyMs)
                        repository.logActivity(
                            server, "UPLOAD", "Uploaded ${artifact.name}",
                            outcome.value, "SUCCESS", bytesTransferred = localFile.length(), durationMs = elapsed,
                        )
                        onHandoffLogged("FILES", "REMOTE_SERVERS", "SFTP upload to ${server.name}", artifact.name)
                        onNotify("Uploaded ${artifact.name} → ${outcome.value}")
                        if (_state.value.selectedServerId == server.id && _state.value.activeTab == RemoteDetailTab.FILES) {
                            browseDirectory(server, remoteDir)
                        }
                    }
                    is RemoteConnectOutcome.HostKeyPrompt -> {
                        pendingRetryAction = { uploadWorkspaceArtifact(server, artifact, remoteDir) }
                        _state.update { it.copy(pendingTofuPrompt = outcome.prompt) }
                    }
                    is RemoteConnectOutcome.Failure -> {
                        repository.logActivity(
                            server, "UPLOAD", outcome.message,
                            RemoteValidationAndSecurity.joinRemotePath(remoteDir, artifact.name), "FAILED",
                        )
                        onNotify(outcome.message)
                    }
                }
            } catch (_: CancellationException) {
                repository.logActivity(
                    server, "UPLOAD", "Cancelled ${artifact.name}",
                    remoteDir, "CANCELLED",
                )
            } finally {
                _state.update { it.copy(transferProgress = null) }
            }
        }
    }

    fun downloadRemoteFile(server: RemoteServerEntity, entry: RemoteFileEntry) {
        if (entry.isDirectory) return
        val folderName = _state.value.localTargetFolder.ifBlank { WorkspaceStorageEngine.FOLDER_IMPORTS }
        val safeName = RemoteValidationAndSecurity.sanitizeDownloadFilename(entry.name)
        val targetFile = mobantRepository.storageEngine.createTargetFile(folderName, safeName)

        activeTransferJob?.cancel()
        activeTransferJob = scope.launch {
            _state.update {
                it.copy(
                    transferProgress = RemoteTransferProgress(
                        label = "Downloading from ${server.name}",
                        fileName = entry.name,
                        bytesTransferred = 0L,
                        totalBytes = entry.sizeBytes,
                        isUpload = false,
                    ),
                )
            }
            val startMs = System.currentTimeMillis()
            try {
                val secret = resolveSecret(server) ?: RemoteSecretPayload()
                val pinned = repository.getHostKey(server.host, server.sshPort)
                val outcome = targetFile.outputStream().use { out ->
                    sshEngine.downloadFile(
                        server = server,
                        secret = secret,
                        pinnedHostKey = pinned,
                        remoteFilePath = entry.fullPath,
                        expectedSizeBytes = entry.sizeBytes,
                        outputStream = out,
                        onProgress = { got, total ->
                            _state.update { current ->
                                current.copy(
                                    transferProgress = current.transferProgress?.copy(
                                        bytesTransferred = got,
                                        totalBytes = total,
                                    ),
                                )
                            }
                        },
                    )
                }
                when (outcome) {
                    is RemoteConnectOutcome.Success -> {
                        val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
                        val relPath = mobantRepository.storageEngine.relativePathFor(targetFile)
                        val mime = inferMimeType(targetFile.name)
                        val kind = inferArtifactKind(mime, targetFile.name)
                        val artifact = mobantRepository.registerExistingWorkspaceFile(
                            file = targetFile,
                            folderName = folderName,
                            kind = kind,
                            mimeType = mime,
                            sourceMiniApp = "REMOTE_SERVERS",
                            metadataSummary = "Downloaded from ${server.name}:${entry.fullPath}",
                            tags = "remote,sftp",
                        )
                        repository.logActivity(
                            server, "DOWNLOAD", "Downloaded ${entry.name}",
                            entry.fullPath, "SUCCESS", bytesTransferred = targetFile.length(),
                            durationMs = elapsed, savedArtifactId = artifact.id,
                        )
                        onHandoffLogged("REMOTE_SERVERS", "FILES", "SFTP download from ${server.name}", artifact.name)
                        _state.update {
                            it.copy(
                                lastDownloadedArtifactId = artifact.id,
                                lastDownloadedArtifactName = artifact.name,
                                lastDownloadedArtifactMime = artifact.mimeType,
                                lastDownloadedArtifactFolder = artifact.folderName,
                            )
                        }
                        onNotify("Saved ${artifact.name} to /$folderName")
                    }
                    is RemoteConnectOutcome.HostKeyPrompt -> {
                        targetFile.delete()
                        pendingRetryAction = { downloadRemoteFile(server, entry) }
                        _state.update { it.copy(pendingTofuPrompt = outcome.prompt) }
                    }
                    is RemoteConnectOutcome.Failure -> {
                        targetFile.delete()
                        repository.logActivity(server, "DOWNLOAD", outcome.message, entry.fullPath, "FAILED")
                        onNotify(outcome.message)
                    }
                }
            } catch (_: CancellationException) {
                targetFile.delete()
                repository.logActivity(server, "DOWNLOAD", "Cancelled ${entry.name}", entry.fullPath, "CANCELLED")
            } catch (e: Exception) {
                targetFile.delete()
                onNotify("Download failed: ${e.message ?: "Unknown error"}")
            } finally {
                _state.update { it.copy(transferProgress = null) }
            }
        }
    }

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

    fun runSshSnippet(server: RemoteServerEntity, snippet: SshSnippetEntity) {
        scope.launch {
            _state.update { it.copy(isRunningCommand = true, lastSshError = null) }
            val secret = resolveSecret(server) ?: RemoteSecretPayload()
            val pinned = repository.getHostKey(server.host, server.sshPort)
            when (
                val outcome = sshEngine.executeCommand(
                    server = server,
                    secret = secret,
                    pinnedHostKey = pinned,
                    command = snippet.commandTemplate,
                    workingDir = snippet.workingDir,
                    timeoutSeconds = snippet.timeoutSeconds,
                )
            ) {
                is RemoteConnectOutcome.Success -> {
                    val res = outcome.value
                    repository.markSnippetRun(snippet.id)
                    repository.updateConnectionStatus(server.id, "OK", outcome.latencyMs)
                    repository.logActivity(
                        server = server,
                        kind = "SSH_EXEC",
                        summary = "${snippet.label} (exit ${res.exitStatus})",
                        targetPathOrUrl = snippet.commandTemplate.take(120),
                        status = if (res.exitStatus == 0) "SUCCESS" else "FAILED",
                        durationMs = res.durationMs,
                    )
                    _state.update {
                        it.copy(isRunningCommand = false, lastSshResult = res, lastSshError = null)
                    }
                }
                is RemoteConnectOutcome.HostKeyPrompt -> {
                    pendingRetryAction = { runSshSnippet(server, snippet) }
                    _state.update {
                        it.copy(isRunningCommand = false, pendingTofuPrompt = outcome.prompt)
                    }
                }
                is RemoteConnectOutcome.Failure -> {
                    repository.logActivity(
                        server, "SSH_EXEC", outcome.message,
                        snippet.commandTemplate.take(120), "FAILED",
                    )
                    _state.update {
                        it.copy(isRunningCommand = false, lastSshError = outcome.message)
                    }
                }
            }
        }
    }

    fun runCustomSshCommand(server: RemoteServerEntity, command: String, workingDir: String = "") {
        val trimmed = command.trim()
        if (trimmed.isEmpty()) return
        runSshSnippet(
            server,
            SshSnippetEntity(
                serverId = server.id,
                label = "Ad-hoc Command",
                category = "Custom",
                commandTemplate = trimmed,
                workingDir = workingDir,
            ),
        )
    }

    fun saveSnippet(snippet: SshSnippetEntity) {
        scope.launch {
            repository.saveSnippet(snippet)
            onNotify("Saved SSH snippet \"${snippet.label}\".")
        }
    }

    fun deleteSnippet(id: Long) {
        scope.launch {
            repository.deleteSnippet(id)
            onNotify("Deleted SSH snippet.")
        }
    }

    fun saveSshOutputToNotes(server: RemoteServerEntity) {
        val result = _state.value.lastSshResult ?: return
        scope.launch {
            val safeServer = server.name.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').ifEmpty { "server" }
            val fileName = "ssh_${safeServer}_${System.currentTimeMillis() % 100000}.log"
            val content = buildString {
                appendLine("# SSH Output — ${server.name} (${server.host}:${server.sshPort})")
                appendLine("# Command: ${result.command}")
                appendLine("# Exit Status: ${result.exitStatus} | Duration: ${result.durationMs} ms")
                appendLine()
                if (result.stdout.isNotBlank()) {
                    appendLine("--- STDOUT ---")
                    appendLine(result.stdout)
                }
                if (result.stderr.isNotBlank()) {
                    appendLine("--- STDERR ---")
                    appendLine(result.stderr)
                }
            }
            val artifact = mobantRepository.createTextArtifact(
                folderName = WorkspaceStorageEngine.FOLDER_NOTES,
                fileName = fileName,
                content = content,
            )
            onHandoffLogged("REMOTE_SERVERS", "FILES", "Saved SSH output log", artifact.name)
            onNotify("Saved ${artifact.name} to /notes")
        }
    }

    fun runHttpsPreset(server: RemoteServerEntity, preset: HttpsPresetEntity) {
        runHttpsRequest(
            server = server,
            method = RemoteHttpsMethod.fromStored(preset.method),
            relativePath = preset.relativePath,
            headersJson = preset.headersJson,
            bodyTemplate = preset.bodyTemplate,
            timeoutSeconds = preset.timeoutSeconds,
            presetId = preset.id,
            label = preset.label,
        )
    }

    fun runHttpsRequest(
        server: RemoteServerEntity,
        method: RemoteHttpsMethod,
        relativePath: String,
        headersJson: String = "{}",
        bodyTemplate: String = "",
        timeoutSeconds: Int = 20,
        presetId: Long? = null,
        label: String = "${method.label} $relativePath",
    ) {
        scope.launch {
            _state.update { it.copy(isRunningHttps = true, lastHttpsError = null) }
            val secret = resolveSecret(server)
            when (
                val outcome = httpsEngine.executeRequest(
                    server = server,
                    secret = secret,
                    method = method,
                    relativePath = relativePath,
                    headersJson = headersJson,
                    bodyTemplate = bodyTemplate,
                    timeoutSeconds = timeoutSeconds,
                )
            ) {
                is RemoteConnectOutcome.Success -> {
                    val res = outcome.value
                    if (presetId != null) repository.markHttpsPresetRun(presetId)
                    repository.updateConnectionStatus(server.id, if (res.isSuccess) "OK" else "FAILED", res.durationMs)
                    repository.logActivity(
                        server, "HTTPS_REQ", "${res.statusCode} ${res.statusMessage} • $label",
                        res.url, if (res.isSuccess) "SUCCESS" else "FAILED", durationMs = res.durationMs,
                    )
                    _state.update {
                        it.copy(isRunningHttps = false, lastHttpsResult = res, lastHttpsError = null)
                    }
                }
                is RemoteConnectOutcome.Failure -> {
                    repository.updateConnectionStatus(server.id, "FAILED", null)
                    repository.logActivity(server, "HTTPS_REQ", outcome.message, relativePath, "FAILED")
                    _state.update { it.copy(isRunningHttps = false, lastHttpsError = outcome.message) }
                }
                is RemoteConnectOutcome.HostKeyPrompt -> Unit
            }
        }
    }

    fun saveHttpsPreset(preset: HttpsPresetEntity) {
        scope.launch {
            repository.saveHttpsPreset(preset)
            onNotify("Saved HTTPS preset \"${preset.label}\".")
        }
    }

    fun deleteHttpsPreset(id: Long) {
        scope.launch {
            repository.deleteHttpsPreset(id)
            onNotify("Deleted HTTPS preset.")
        }
    }

    fun saveHttpsResponseToNotes(server: RemoteServerEntity) {
        val result = _state.value.lastHttpsResult ?: return
        scope.launch {
            val isJson = result.body.trimStart().let { it.startsWith("{") || it.startsWith("[") }
            val ext = if (isJson) "json" else "txt"
            val safeServer = server.name.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').ifEmpty { "server" }
            val fileName = "https_${safeServer}_${System.currentTimeMillis() % 100000}.$ext"
            val content = result.body.ifBlank { "// HTTP ${result.statusCode} ${result.statusMessage} (${result.durationMs} ms)" }
            val artifact = mobantRepository.createTextArtifact(
                folderName = WorkspaceStorageEngine.FOLDER_NOTES,
                fileName = fileName,
                content = content,
            )
            onHandoffLogged("REMOTE_SERVERS", "FILES", "Saved HTTPS response", artifact.name)
            onNotify("Saved ${artifact.name} to /notes")
        }
    }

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
    ) {
        val request = _state.value.sendToServerRequest ?: return
        val localFile = runCatching {
            mobantRepository.storageEngine.resolveFile(request.localRelativePath)
        }.getOrNull()
        if (localFile == null || !localFile.exists()) {
            _state.update { it.copy(sendError = "Source file is no longer available in Workspace.") }
            return
        }

        activeTransferJob?.cancel()
        activeTransferJob = scope.launch {
            _state.update {
                it.copy(
                    isSendingArtifact = true,
                    sendError = null,
                    transferProgress = RemoteTransferProgress(
                        label = "Sending to ${server.name}",
                        fileName = request.fileName,
                        bytesTransferred = 0L,
                        totalBytes = localFile.length(),
                        isUpload = true,
                    ),
                )
            }
            val startMs = System.currentTimeMillis()
            val secret = resolveSecret(server) ?: RemoteSecretPayload()
            try {
                if (useHttps) {
                    val outcome = httpsEngine.uploadFile(
                        server = server,
                        secret = secret,
                        file = localFile,
                        mimeType = request.mimeType,
                        relativePath = remoteDirOrPath.ifBlank { "/upload" },
                        useMultipartPost = useMultipartPost,
                        onProgress = { sent, total ->
                            _state.update { current ->
                                current.copy(
                                    transferProgress = current.transferProgress?.copy(
                                        bytesTransferred = sent,
                                        totalBytes = total,
                                    ),
                                )
                            }
                        },
                    )
                    when (outcome) {
                        is RemoteConnectOutcome.Success -> {
                            val res = outcome.value
                            if (res.isSuccess) {
                                repository.logActivity(
                                    server, "UPLOAD", "HTTPS ${res.statusCode}: ${request.fileName}",
                                    res.url, "SUCCESS", bytesTransferred = localFile.length(),
                                    durationMs = System.currentTimeMillis() - startMs,
                                )
                                onHandoffLogged(request.sourceMiniApp, "REMOTE_SERVERS", "HTTPS upload to ${server.name}", request.fileName)
                                onNotify("Sent ${request.fileName} to ${server.name} (HTTP ${res.statusCode}).")
                                _state.update { it.copy(sendToServerRequest = null, isSendingArtifact = false, transferProgress = null) }
                            } else {
                                _state.update {
                                    it.copy(
                                        isSendingArtifact = false,
                                        transferProgress = null,
                                        sendError = "Server returned HTTP ${res.statusCode} ${res.statusMessage}.",
                                    )
                                }
                            }
                        }
                        is RemoteConnectOutcome.Failure -> {
                            _state.update { it.copy(isSendingArtifact = false, transferProgress = null, sendError = outcome.message) }
                        }
                        is RemoteConnectOutcome.HostKeyPrompt -> Unit
                    }
                } else {
                    val pinned = repository.getHostKey(server.host, server.sshPort)
                    val targetDir = RemoteValidationAndSecurity.sanitizeRemotePath(remoteDirOrPath.ifBlank { server.baseRemotePath })
                    when (
                        val outcome = sshEngine.uploadFile(
                            server = server,
                            secret = secret,
                            pinnedHostKey = pinned,
                            localFile = localFile,
                            remoteDir = targetDir,
                            remoteFileName = request.fileName,
                            onProgress = { sent, total ->
                                _state.update { current ->
                                    current.copy(
                                        transferProgress = current.transferProgress?.copy(
                                            bytesTransferred = sent,
                                            totalBytes = total,
                                        ),
                                    )
                                }
                            },
                        )
                    ) {
                        is RemoteConnectOutcome.Success -> {
                            repository.updateConnectionStatus(server.id, "OK", outcome.latencyMs)
                            repository.logActivity(
                                server, "UPLOAD", "Sent ${request.fileName}",
                                outcome.value, "SUCCESS", bytesTransferred = localFile.length(),
                                durationMs = System.currentTimeMillis() - startMs,
                            )
                            onHandoffLogged(request.sourceMiniApp, "REMOTE_SERVERS", "SFTP send to ${server.name}", request.fileName)
                            onNotify("Sent ${request.fileName} → ${server.name}:${outcome.value}")
                            _state.update { it.copy(sendToServerRequest = null, isSendingArtifact = false, transferProgress = null) }
                        }
                        is RemoteConnectOutcome.HostKeyPrompt -> {
                            pendingRetryAction = { executeSendToServer(server, false, targetDir, useMultipartPost) }
                            _state.update {
                                it.copy(
                                    isSendingArtifact = false,
                                    transferProgress = null,
                                    pendingTofuPrompt = outcome.prompt,
                                )
                            }
                        }
                        is RemoteConnectOutcome.Failure -> {
                            _state.update { it.copy(isSendingArtifact = false, transferProgress = null, sendError = outcome.message) }
                        }
                    }
                }
            } catch (_: CancellationException) {
                _state.update { it.copy(isSendingArtifact = false, transferProgress = null, sendError = "Upload cancelled.") }
            }
        }
    }

    private fun resolveSecret(server: RemoteServerEntity): RemoteSecretPayload? {
        if (server.secretKeyAlias.isBlank()) return null
        return repository.getSecret(server.secretKeyAlias)
    }

    private fun inferMimeType(fileName: String): String {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        return when (ext) {
            "md", "markdown" -> "text/markdown"
            "log" -> "text/plain"
            "json" -> "application/json"
            "pdf" -> "application/pdf"
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            "webp" -> "image/webp"
            "zip" -> "application/zip"
            else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
        }
    }

    private fun inferArtifactKind(mimeType: String, fileName: String): ArtifactKind {
        return when {
            mimeType.startsWith("image/") -> ArtifactKind.PHOTO
            mimeType.startsWith("video/") -> ArtifactKind.VIDEO
            mimeType == "application/pdf" ||
                mimeType.startsWith("text/") ||
                mimeType == "application/json" ||
                fileName.endsWith(".md", ignoreCase = true) ||
                fileName.endsWith(".log", ignoreCase = true) -> ArtifactKind.DOCUMENT
            else -> ArtifactKind.OTHER
        }
    }

    private data class Tuple5<A, B, C, D, E>(val a: A, val b: B, val c: C, val d: D, val e: E)

    companion object {
        const val UNLOCK_WINDOW_MS = 15L * 60L * 1000L
    }
}
