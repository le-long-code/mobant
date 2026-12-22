package com.example.data.remote

import com.example.data.local.RemoteServerEntity
import com.example.data.local.TrustedHostKeyEntity
import com.jcraft.jsch.ChannelExec
import com.jcraft.jsch.HostKey
import com.jcraft.jsch.HostKeyRepository
import com.jcraft.jsch.JSchException
import com.jcraft.jsch.Session
import com.jcraft.jsch.SftpProgressMonitor
import com.jcraft.jsch.UserInfo
import java.io.ByteArrayOutputStream
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import org.bouncycastle.util.encoders.Base64

internal fun createTofuHostKeyRepository(
    server: RemoteServerEntity,
    pinnedHostKey: TrustedHostKeyEntity?,
    hostPortKey: String,
    onPrompt: (TofuPromptState) -> Unit,
): HostKeyRepository = object : HostKeyRepository {
    override fun check(host: String, key: ByteArray): Int {
        val fingerprint = RemoteValidationAndSecurity.formatSha256Fingerprint(key)
        val algorithm = runCatching { HostKey(host, key).type }.getOrDefault("ssh-key")
        val status = RemoteValidationAndSecurity.evaluateTofuStatus(pinnedHostKey, fingerprint)
        return when (status) {
            TofuStatus.MATCH -> HostKeyRepository.OK
            TofuStatus.NEW_HOST -> {
                onPrompt(
                    TofuPromptState(
                        serverId = server.id,
                        serverName = server.name,
                        status = TofuStatus.NEW_HOST,
                        incoming = RemoteHostKeyInfo(
                            hostPortKey = hostPortKey,
                            host = server.host,
                            port = server.sshPort,
                            algorithm = algorithm,
                            fingerprintSha256 = fingerprint,
                            publicKeyBase64 = Base64.toBase64String(key),
                        ),
                    ),
                )
                HostKeyRepository.NOT_INCLUDED
            }
            TofuStatus.MISMATCH -> {
                onPrompt(
                    TofuPromptState(
                        serverId = server.id,
                        serverName = server.name,
                        status = TofuStatus.MISMATCH,
                        incoming = RemoteHostKeyInfo(
                            hostPortKey = hostPortKey,
                            host = server.host,
                            port = server.sshPort,
                            algorithm = algorithm,
                            fingerprintSha256 = fingerprint,
                            publicKeyBase64 = Base64.toBase64String(key),
                        ),
                        pinnedFingerprint = pinnedHostKey?.fingerprintSha256,
                        pinnedAlgorithm = pinnedHostKey?.algorithm,
                    ),
                )
                HostKeyRepository.CHANGED
            }
        }
    }

    override fun add(hostkey: HostKey?, ui: UserInfo?) = Unit
    override fun remove(host: String?, type: String?) = Unit
    override fun remove(host: String?, type: String?, key: ByteArray?) = Unit
    override fun getKnownHostsRepositoryID(): String = "mobant_room_tofu"
    override fun getHostKey(): Array<HostKey> = emptyArray()
    override fun getHostKey(host: String?, type: String?): Array<HostKey> = emptyArray()
}

internal fun mapJSchException(
    e: JSchException,
    server: RemoteServerEntity,
    secret: RemoteSecretPayload,
    capturedPrompt: TofuPromptState?,
): RemoteConnectOutcome<Nothing> {
    capturedPrompt?.let { return RemoteConnectOutcome.HostKeyPrompt(it) }
    val msg = e.message.orEmpty()
    val isAuth = msg.contains("Auth fail", ignoreCase = true) ||
        msg.contains("Auth cancel", ignoreCase = true) ||
        msg.contains("invalid privatekey", ignoreCase = true)
    val sanitized = RemoteValidationAndSecurity.redactSecretsInText(
        msg.ifBlank { "SSH connection failed." },
        listOf(secret.password, secret.keyPassphrase, secret.bearerToken),
    )
    return RemoteConnectOutcome.Failure(
        message = when {
            msg.contains("Auth fail", ignoreCase = true) ->
                "Authentication failed for ${server.username}@${server.host}. Check your key or password."
            msg.contains("invalid privatekey", ignoreCase = true) ->
                "Could not read SSH private key. Verify format and passphrase."
            msg.contains("UnknownHostException", ignoreCase = true) ->
                "Host not found: ${server.host}"
            msg.contains("ECONNREFUSED", ignoreCase = true) || msg.contains("Connection refused", ignoreCase = true) ->
                "Connection refused on ${server.host}:${server.sshPort}."
            msg.contains("timed out", ignoreCase = true) ->
                "Connection timed out reaching ${server.host}:${server.sshPort}."
            else -> sanitized
        },
        isAuthError = isAuth,
    )
}

internal class CancellableSftpProgressMonitor(
    private val coroutineCtx: CoroutineContext,
    private val totalBytes: Long,
    private val onProgress: (Long, Long) -> Unit,
    private val endUsesTransferred: Boolean = false,
) : SftpProgressMonitor {
    var transferred: Long = 0L
        private set

    override fun init(op: Int, src: String?, dest: String?, max: Long) {
        onProgress(0L, totalBytes)
    }

    override fun count(count: Long): Boolean {
        transferred += count
        onProgress(transferred, totalBytes)
        return try {
            coroutineCtx.ensureActive()
            true
        } catch (_: CancellationException) {
            false
        }
    }

    override fun end() {
        if (endUsesTransferred) {
            onProgress(transferred, maxOf(totalBytes, transferred))
        } else {
            onProgress(totalBytes, totalBytes)
        }
    }
}

internal fun executeSshChannelCommand(
    session: Session,
    command: String,
    effectiveCommand: String,
    timeoutSeconds: Int,
    maxOutputBytes: Int,
    secret: RemoteSecretPayload,
    coroutineCtx: CoroutineContext,
    startMs: Long,
): SshExecutionResult {
    val channel = session.openChannel("exec") as ChannelExec
    try {
        channel.setCommand(effectiveCommand)
        channel.inputStream = null
        val stdoutStream = channel.inputStream
        val stderrStream = channel.errStream
        val stdoutBuf = ByteArrayOutputStream()
        val stderrBuf = ByteArrayOutputStream()
        var truncated = false

        channel.connect(12_000)

        val tmp = ByteArray(4096)
        val deadlineMs = System.currentTimeMillis() + (timeoutSeconds.coerceIn(5, 180) * 1000L)

        while (true) {
            coroutineCtx.ensureActive()

            while (stdoutStream.available() > 0) {
                val read = stdoutStream.read(tmp)
                if (read <= 0) break
                if (stdoutBuf.size() < maxOutputBytes) {
                    val allowed = minOf(read, maxOutputBytes - stdoutBuf.size())
                    stdoutBuf.write(tmp, 0, allowed)
                    if (allowed < read) truncated = true
                } else {
                    truncated = true
                }
            }

            while (stderrStream.available() > 0) {
                val read = stderrStream.read(tmp)
                if (read <= 0) break
                if (stderrBuf.size() < maxOutputBytes / 2) {
                    val allowed = minOf(read, (maxOutputBytes / 2) - stderrBuf.size())
                    stderrBuf.write(tmp, 0, allowed)
                    if (allowed < read) truncated = true
                } else {
                    truncated = true
                }
            }

            if (channel.isClosed) {
                if (stdoutStream.available() > 0 || stderrStream.available() > 0) continue
                break
            }

            if (System.currentTimeMillis() > deadlineMs) {
                runCatching { channel.disconnect() }
                return SshExecutionResult(
                    command = command,
                    exitStatus = -1,
                    stdout = RemoteValidationAndSecurity.redactSecretsInText(
                        stdoutBuf.toString(Charsets.UTF_8.name()),
                        listOf(secret.password, secret.keyPassphrase, secret.bearerToken),
                    ),
                    stderr = "Command timed out after ${timeoutSeconds}s.",
                    durationMs = System.currentTimeMillis() - startMs,
                    truncated = true,
                )
            }

            Thread.sleep(60L)
        }

        val secretsToMask = listOf(secret.password, secret.keyPassphrase, secret.bearerToken)
        return SshExecutionResult(
            command = command,
            exitStatus = channel.exitStatus,
            stdout = RemoteValidationAndSecurity.redactSecretsInText(
                stdoutBuf.toString(Charsets.UTF_8.name()),
                secretsToMask,
            ),
            stderr = RemoteValidationAndSecurity.redactSecretsInText(
                stderrBuf.toString(Charsets.UTF_8.name()),
                secretsToMask,
            ),
            durationMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L),
            truncated = truncated,
        )
    } finally {
        runCatching { channel.disconnect() }
    }
}
