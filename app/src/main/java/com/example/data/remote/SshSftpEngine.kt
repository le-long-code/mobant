package com.example.data.remote

import com.example.data.local.RemoteServerEntity
import com.example.data.local.TrustedHostKeyEntity
import com.jcraft.jsch.ChannelSftp
import com.jcraft.jsch.JSch
import com.jcraft.jsch.JSchException
import com.jcraft.jsch.Session
import com.jcraft.jsch.SftpException
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

class TofuHostKeyException(val prompt: TofuPromptState) : Exception(
    when (prompt.status) {
        TofuStatus.NEW_HOST -> "Host key verification required for ${prompt.incoming.hostPortKey}"
        TofuStatus.MISMATCH -> "Host key mismatch detected for ${prompt.incoming.hostPortKey}"
        TofuStatus.MATCH -> "Host key matched"
    },
)

class SshSftpEngine {

    private suspend fun <T> withSession(
        server: RemoteServerEntity,
        secret: RemoteSecretPayload,
        pinnedHostKey: TrustedHostKeyEntity?,
        connectTimeoutMs: Int = 15_000,
        block: suspend (Session) -> T,
    ): RemoteConnectOutcome<T> = withContext(Dispatchers.IO) {
        val jsch = JSch()
        var session: Session? = null
        val startMs = System.currentTimeMillis()
        var capturedPrompt: TofuPromptState? = null

        try {
            val authMethod = RemoteAuthMethod.fromStored(server.authMethod)
            if (authMethod == RemoteAuthMethod.SSH_KEY) {
                val pemBytes = secret.privateKeyPem.trim().toByteArray(Charsets.UTF_8)
                val passphraseBytes = if (secret.keyPassphrase.isNotEmpty()) {
                    secret.keyPassphrase.toByteArray(Charsets.UTF_8)
                } else {
                    null
                }
                if (pemBytes.isEmpty()) {
                    return@withContext RemoteConnectOutcome.Failure(
                        message = "No SSH private key stored for ${server.name}.",
                        isAuthError = true,
                    )
                }
                try {
                    jsch.addIdentity("mobant-${server.id}", pemBytes, null, passphraseBytes)
                } finally {
                    pemBytes.fill(0)
                    passphraseBytes?.fill(0)
                }
            }

            val hostPortKey = RemoteValidationAndSecurity.hostPortKey(server.host, server.sshPort)
            jsch.hostKeyRepository = createTofuHostKeyRepository(
                server = server,
                pinnedHostKey = pinnedHostKey,
                hostPortKey = hostPortKey,
                onPrompt = { capturedPrompt = it },
            )

            session = jsch.getSession(server.username.trim(), server.host.trim(), server.sshPort).apply {
                setConfig("StrictHostKeyChecking", "yes")
                setConfig("PreferredAuthentications", if (authMethod == RemoteAuthMethod.SSH_KEY) "publickey" else "password,keyboard-interactive")
                setConfig("ServerAliveInterval", "15000")
                setConfig("ServerAliveCountMax", "2")
                if (authMethod == RemoteAuthMethod.PASSWORD) {
                    setPassword(secret.password)
                }
            }
            session.connect(connectTimeoutMs)
            val latencyMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
            val result = block(session)
            RemoteConnectOutcome.Success(result, latencyMs)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: TofuHostKeyException) {
            RemoteConnectOutcome.HostKeyPrompt(e.prompt)
        } catch (e: JSchException) {
            mapJSchException(e, server, secret, capturedPrompt)
        } catch (e: SftpException) {
            RemoteConnectOutcome.Failure(
                message = "SFTP error (${e.id}): ${e.message ?: "Operation failed."}",
            )
        } catch (e: Exception) {
            RemoteConnectOutcome.Failure(
                message = RemoteValidationAndSecurity.redactSecretsInText(
                    e.message ?: "Unexpected SSH/SFTP error.",
                    listOf(secret.password, secret.keyPassphrase, secret.bearerToken),
                ),
            )
        } finally {
            runCatching { session?.disconnect() }
        }
    }

    suspend fun testConnection(
        server: RemoteServerEntity,
        secret: RemoteSecretPayload,
        pinnedHostKey: TrustedHostKeyEntity?,
    ): RemoteConnectOutcome<String> {
        return withSession(server, secret, pinnedHostKey) { session ->
            session.serverVersion ?: "SSH connected"
        }
    }

    suspend fun listDirectory(
        server: RemoteServerEntity,
        secret: RemoteSecretPayload,
        pinnedHostKey: TrustedHostKeyEntity?,
        remotePath: String,
    ): RemoteConnectOutcome<List<RemoteFileEntry>> {
        val safePath = RemoteValidationAndSecurity.sanitizeRemotePath(remotePath)
        return withSession(server, secret, pinnedHostKey) { session ->
            val channel = session.openChannel("sftp") as ChannelSftp
            try {
                channel.connect(12_000)
                @Suppress("UNCHECKED_CAST")
                val entries = channel.ls(safePath) as? java.util.Vector<ChannelSftp.LsEntry>
                    ?: java.util.Vector()
                entries
                    .filter { it.filename != "." && it.filename != ".." }
                    .map { entry ->
                        val isDir = entry.attrs.isDir
                        RemoteFileEntry(
                            name = entry.filename,
                            fullPath = RemoteValidationAndSecurity.joinRemotePath(safePath, entry.filename),
                            isDirectory = isDir,
                            sizeBytes = if (isDir) 0L else entry.attrs.size.coerceAtLeast(0L),
                            modifiedAtEpochMs = entry.attrs.mTime.toLong() * 1000L,
                            permissionsString = RemoteValidationAndSecurity.formatPermissions(
                                isDir = isDir,
                                octalPermissions = entry.attrs.permissions,
                            ),
                        )
                    }
                    .sortedWith(compareByDescending<RemoteFileEntry> { it.isDirectory }.thenBy { it.name.lowercase() })
            } finally {
                runCatching { channel.disconnect() }
            }
        }
    }

    suspend fun createDirectory(
        server: RemoteServerEntity,
        secret: RemoteSecretPayload,
        pinnedHostKey: TrustedHostKeyEntity?,
        remoteDirPath: String,
    ): RemoteConnectOutcome<Unit> {
        val safePath = RemoteValidationAndSecurity.sanitizeRemotePath(remoteDirPath)
        return withSession(server, secret, pinnedHostKey) { session ->
            val channel = session.openChannel("sftp") as ChannelSftp
            try {
                channel.connect(12_000)
                channel.mkdir(safePath)
            } finally {
                runCatching { channel.disconnect() }
            }
        }
    }

    suspend fun renameEntry(
        server: RemoteServerEntity,
        secret: RemoteSecretPayload,
        pinnedHostKey: TrustedHostKeyEntity?,
        fromPath: String,
        toPath: String,
    ): RemoteConnectOutcome<Unit> {
        val safeFrom = RemoteValidationAndSecurity.sanitizeRemotePath(fromPath)
        val safeTo = RemoteValidationAndSecurity.sanitizeRemotePath(toPath)
        return withSession(server, secret, pinnedHostKey) { session ->
            val channel = session.openChannel("sftp") as ChannelSftp
            try {
                channel.connect(12_000)
                channel.rename(safeFrom, safeTo)
            } finally {
                runCatching { channel.disconnect() }
            }
        }
    }

    suspend fun deleteEntry(
        server: RemoteServerEntity,
        secret: RemoteSecretPayload,
        pinnedHostKey: TrustedHostKeyEntity?,
        remotePath: String,
        isDirectory: Boolean,
    ): RemoteConnectOutcome<Unit> {
        val safePath = RemoteValidationAndSecurity.sanitizeRemotePath(remotePath)
        require(safePath != "/") { "Refusing to delete remote root directory." }
        return withSession(server, secret, pinnedHostKey) { session ->
            val channel = session.openChannel("sftp") as ChannelSftp
            try {
                channel.connect(12_000)
                if (isDirectory) {
                    channel.rmdir(safePath)
                } else {
                    channel.rm(safePath)
                }
            } finally {
                runCatching { channel.disconnect() }
            }
        }
    }

    suspend fun uploadFile(
        server: RemoteServerEntity,
        secret: RemoteSecretPayload,
        pinnedHostKey: TrustedHostKeyEntity?,
        localFile: File,
        remoteDir: String,
        remoteFileName: String = localFile.name,
        onProgress: (Long, Long) -> Unit = { _, _ -> },
    ): RemoteConnectOutcome<String> {
        val safeName = RemoteValidationAndSecurity.sanitizeDownloadFilename(remoteFileName)
        val targetPath = RemoteValidationAndSecurity.joinRemotePath(remoteDir, safeName)
        val totalBytes = localFile.length().coerceAtLeast(0L)
        val coroutineCtx = currentCoroutineContext()

        return withSession(server, secret, pinnedHostKey) { session ->
            val channel = session.openChannel("sftp") as ChannelSftp
            try {
                channel.connect(12_000)
                localFile.inputStream().use { input ->
                    val monitor = CancellableSftpProgressMonitor(coroutineCtx, totalBytes, onProgress)
                    channel.put(input, targetPath, monitor, ChannelSftp.OVERWRITE)
                }
                coroutineCtx.ensureActive()
                targetPath
            } finally {
                runCatching { channel.disconnect() }
            }
        }
    }

    suspend fun uploadStream(
        server: RemoteServerEntity,
        secret: RemoteSecretPayload,
        pinnedHostKey: TrustedHostKeyEntity?,
        inputStreamProvider: () -> InputStream?,
        totalBytes: Long,
        remoteDir: String,
        remoteFileName: String,
        onProgress: (Long, Long) -> Unit = { _, _ -> },
    ): RemoteConnectOutcome<String> {
        val safeName = RemoteValidationAndSecurity.sanitizeDownloadFilename(remoteFileName)
        val targetPath = RemoteValidationAndSecurity.joinRemotePath(remoteDir, safeName)
        val coroutineCtx = currentCoroutineContext()

        return withSession(server, secret, pinnedHostKey) { session ->
            val channel = session.openChannel("sftp") as ChannelSftp
            try {
                channel.connect(12_000)
                val input = inputStreamProvider() ?: throw IllegalStateException("Could not open source file stream.")
                input.use { stream ->
                    val monitor = CancellableSftpProgressMonitor(coroutineCtx, totalBytes, onProgress)
                    channel.put(stream, targetPath, monitor, ChannelSftp.OVERWRITE)
                }
                coroutineCtx.ensureActive()
                targetPath
            } finally {
                runCatching { channel.disconnect() }
            }
        }
    }

    suspend fun downloadFile(
        server: RemoteServerEntity,
        secret: RemoteSecretPayload,
        pinnedHostKey: TrustedHostKeyEntity?,
        remoteFilePath: String,
        expectedSizeBytes: Long,
        outputStream: OutputStream,
        onProgress: (Long, Long) -> Unit = { _, _ -> },
    ): RemoteConnectOutcome<Long> {
        val safePath = RemoteValidationAndSecurity.sanitizeRemotePath(remoteFilePath)
        val coroutineCtx = currentCoroutineContext()

        return withSession(server, secret, pinnedHostKey) { session ->
            val channel = session.openChannel("sftp") as ChannelSftp
            try {
                channel.connect(12_000)
                val total = if (expectedSizeBytes > 0L) expectedSizeBytes else {
                    runCatching { channel.lstat(safePath).size }.getOrDefault(0L)
                }
                val monitor = CancellableSftpProgressMonitor(
                    coroutineCtx = coroutineCtx,
                    totalBytes = total,
                    onProgress = onProgress,
                    endUsesTransferred = true,
                )
                channel.get(safePath, outputStream, monitor)
                coroutineCtx.ensureActive()
                monitor.transferred
            } finally {
                runCatching { channel.disconnect() }
            }
        }
    }

    suspend fun executeCommand(
        server: RemoteServerEntity,
        secret: RemoteSecretPayload,
        pinnedHostKey: TrustedHostKeyEntity?,
        command: String,
        workingDir: String = "",
        timeoutSeconds: Int = 30,
        maxOutputBytes: Int = MAX_OUTPUT_BYTES,
    ): RemoteConnectOutcome<SshExecutionResult> {
        val startMs = System.currentTimeMillis()
        val effectiveCommand = if (workingDir.isNotBlank()) {
            val safeDir = RemoteValidationAndSecurity.sanitizeRemotePath(workingDir)
            val quotedDir = "'" + safeDir.replace("'", "'\"'\"'") + "'"
            "cd $quotedDir && $command"
        } else {
            command
        }
        val coroutineCtx = currentCoroutineContext()

        return withSession(server, secret, pinnedHostKey) { session ->
            executeSshChannelCommand(
                session = session,
                command = command,
                effectiveCommand = effectiveCommand,
                timeoutSeconds = timeoutSeconds,
                maxOutputBytes = maxOutputBytes,
                secret = secret,
                coroutineCtx = coroutineCtx,
                startMs = startMs,
            )
        }
    }

    companion object {
        const val MAX_OUTPUT_BYTES = 512 * 1024
    }
}
