package com.example.ui.remote

import android.webkit.MimeTypeMap
import com.example.core.miniapp.ArtifactKind
import com.example.data.local.RemoteServerEntity
import com.example.data.local.WorkspaceArtifactEntity
import com.example.data.remote.HttpsClientEngine
import com.example.data.remote.RemoteConnectOutcome
import com.example.data.remote.RemoteFileEntry
import com.example.data.remote.RemoteRepository
import com.example.data.remote.RemoteSecretPayload
import com.example.data.remote.RemoteTransferProgress
import com.example.data.remote.RemoteValidationAndSecurity
import com.example.data.remote.SshSftpEngine
import com.example.data.repository.MobantRepository
import com.example.data.storage.WorkspaceStorageEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Internal delegate owning SFTP/HTTPS upload, download, Send-to-Server, and transfer cancellation
 * workflows for [RemoteServersController].
 */
internal class RemoteTransferDelegate(
    private val scope: CoroutineScope,
    private val repository: RemoteRepository,
    private val mobantRepository: MobantRepository,
    private val sshEngine: SshSftpEngine,
    private val httpsEngine: HttpsClientEngine,
    private val state: MutableStateFlow<RemoteServersUiState>,
    private val onNotify: (String) -> Unit,
    private val onHandoffLogged: suspend (from: String, to: String, action: String, artifactName: String) -> Unit,
    private val resolveSecret: (RemoteServerEntity) -> RemoteSecretPayload?,
    private val setPendingRetry: (() -> Unit) -> Unit,
    private val browseDirectory: (RemoteServerEntity, String) -> Unit,
) {
    private var activeTransferJob: Job? = null

    fun cancelActiveTransfer() {
        activeTransferJob?.cancel()
        activeTransferJob = null
        state.update { it.copy(transferProgress = null, isSendingArtifact = false) }
        onNotify("Transfer cancelled.")
    }

    fun uploadWorkspaceArtifact(
        server: RemoteServerEntity,
        artifact: WorkspaceArtifactEntity,
        remoteDir: String = state.value.currentRemotePath,
    ) {
        val localFile = mobantRepository.storageEngine.resolveFile(artifact.relativePath)
        if (!localFile.exists()) {
            onNotify("Local file missing: ${artifact.name}")
            return
        }
        activeTransferJob?.cancel()
        activeTransferJob = scope.launch {
            state.update {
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
                        onProgress = ::updateTransferProgress,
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
                        if (state.value.selectedServerId == server.id && state.value.activeTab == RemoteDetailTab.FILES) {
                            browseDirectory(server, remoteDir)
                        }
                    }
                    is RemoteConnectOutcome.HostKeyPrompt -> {
                        setPendingRetry { uploadWorkspaceArtifact(server, artifact, remoteDir) }
                        state.update { it.copy(pendingTofuPrompt = outcome.prompt) }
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
                state.update { it.copy(transferProgress = null) }
            }
        }
    }

    fun downloadRemoteFile(server: RemoteServerEntity, entry: RemoteFileEntry) {
        if (entry.isDirectory) return
        val folderName = state.value.localTargetFolder.ifBlank { WorkspaceStorageEngine.FOLDER_IMPORTS }
        val safeName = RemoteValidationAndSecurity.sanitizeDownloadFilename(entry.name)
        val targetFile = mobantRepository.storageEngine.createTargetFile(folderName, safeName)

        activeTransferJob?.cancel()
        activeTransferJob = scope.launch {
            state.update {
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
                        onProgress = ::updateTransferProgress,
                    )
                }
                when (outcome) {
                    is RemoteConnectOutcome.Success -> {
                        val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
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
                        state.update {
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
                        setPendingRetry { downloadRemoteFile(server, entry) }
                        state.update { it.copy(pendingTofuPrompt = outcome.prompt) }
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
                state.update { it.copy(transferProgress = null) }
            }
        }
    }

    fun executeSendToServer(
        server: RemoteServerEntity,
        useHttps: Boolean,
        remoteDirOrPath: String,
        useMultipartPost: Boolean = true,
    ) {
        val request = state.value.sendToServerRequest ?: return
        val localFile = runCatching {
            mobantRepository.storageEngine.resolveFile(request.localRelativePath)
        }.getOrNull()
        if (localFile == null || !localFile.exists()) {
            state.update { it.copy(sendError = "Source file is no longer available in Workspace.") }
            return
        }

        activeTransferJob?.cancel()
        activeTransferJob = scope.launch {
            state.update {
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
                        onProgress = ::updateTransferProgress,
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
                                state.update { it.copy(sendToServerRequest = null, isSendingArtifact = false, transferProgress = null) }
                            } else {
                                state.update {
                                    it.copy(
                                        isSendingArtifact = false,
                                        transferProgress = null,
                                        sendError = "Server returned HTTP ${res.statusCode} ${res.statusMessage}.",
                                    )
                                }
                            }
                        }
                        is RemoteConnectOutcome.Failure -> {
                            state.update { it.copy(isSendingArtifact = false, transferProgress = null, sendError = outcome.message) }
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
                            onProgress = ::updateTransferProgress,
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
                            state.update { it.copy(sendToServerRequest = null, isSendingArtifact = false, transferProgress = null) }
                        }
                        is RemoteConnectOutcome.HostKeyPrompt -> {
                            setPendingRetry { executeSendToServer(server, false, targetDir, useMultipartPost) }
                            state.update {
                                it.copy(
                                    isSendingArtifact = false,
                                    transferProgress = null,
                                    pendingTofuPrompt = outcome.prompt,
                                )
                            }
                        }
                        is RemoteConnectOutcome.Failure -> {
                            state.update { it.copy(isSendingArtifact = false, transferProgress = null, sendError = outcome.message) }
                        }
                    }
                }
            } catch (_: CancellationException) {
                state.update { it.copy(isSendingArtifact = false, transferProgress = null, sendError = "Upload cancelled.") }
            }
        }
    }

    private fun updateTransferProgress(transferred: Long, total: Long) {
        state.update { current ->
            current.copy(
                transferProgress = current.transferProgress?.copy(
                    bytesTransferred = transferred,
                    totalBytes = total,
                ),
            )
        }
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
}
