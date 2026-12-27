package com.example.data.mcp

import com.example.data.local.RemoteServerEntity
import com.example.data.local.TrustedHostKeyEntity
import com.example.data.remote.RemoteConnectOutcome
import com.example.data.remote.RemoteSecretPayload
import com.example.data.remote.SshTofuSessionOpener
import com.jcraft.jsch.ChannelExec
import com.jcraft.jsch.Session
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * SSH-tunneled MCP `stdio` transport reusing MOBANT's TOFU-pinned [RemoteServerEntity]
 * connections via [SshTofuSessionOpener].
 *
 * Security guarantees:
 * - Strictly enforces TOFU host-key verification (throws [McpTransportException.HostKeyVerificationRequired] on new/mismatched keys).
 * - Applies strict POSIX single-quoting via [McpUrlAndSecurityValidator.buildPosixCommand].
 * - Never interpolates tool arguments into shell strings.
 * - Cleanly closes `ChannelExec` and `Session` on [close].
 */
class SshStdioMcpTransport(
    private val remoteServer: RemoteServerEntity,
    private val secret: RemoteSecretPayload,
    private val pinnedHostKey: TrustedHostKeyEntity?,
    private val executable: String,
    private val args: List<String>,
    private val timeoutSeconds: Int = 30,
    private val clientVersion: String = "1.0.0",
) : McpTransport {

    private val connectMutex = Mutex()

    @Volatile
    private var sshSession: Session? = null

    @Volatile
    private var execChannel: ChannelExec? = null

    @Volatile
    private var rpcSession: StdioJsonRpcSession? = null

    @Volatile
    private var closed: Boolean = false

    private suspend fun ensureConnected(): StdioJsonRpcSession {
        rpcSession?.let { return it }
        return connectMutex.withLock {
            rpcSession?.let { return@withLock it }
            if (closed) throw McpTransportException.Cancelled("SSH stdio transport is closed.")

            val safeCommand = runCatching {
                McpUrlAndSecurityValidator.buildPosixCommand(executable, args)
            }.getOrElse { ex ->
                throw McpTransportException.NetworkError(ex.message ?: "Invalid SSH stdio command.")
            }

            withContext(Dispatchers.IO) {
                val timeoutMs = timeoutSeconds.coerceIn(5, 180) * 1000
                when (
                    val outcome = SshTofuSessionOpener.openVerifiedSession(
                        server = remoteServer,
                        secret = secret,
                        pinnedHostKey = pinnedHostKey,
                        connectTimeoutMs = timeoutMs.coerceAtMost(20_000),
                    )
                ) {
                    is RemoteConnectOutcome.HostKeyPrompt -> {
                        throw McpTransportException.HostKeyVerificationRequired(outcome.prompt)
                    }
                    is RemoteConnectOutcome.Failure -> {
                        throw McpTransportException.NetworkError(outcome.message)
                    }
                    is RemoteConnectOutcome.Success -> {
                        val session = outcome.value
                        var channel: ChannelExec? = null
                        try {
                            channel = session.openChannel("exec") as ChannelExec
                            channel.setCommand(safeCommand)
                            val stdout = channel.inputStream
                            val stderr = channel.errStream
                            val stdin = channel.outputStream
                            channel.connect(timeoutMs.coerceAtMost(20_000))

                            sshSession = session
                            execChannel = channel
                            val active = StdioJsonRpcSession(
                                stdoutStream = stdout,
                                stdinStream = stdin,
                                stderrStream = stderr,
                                timeoutSeconds = timeoutSeconds,
                                clientVersion = clientVersion,
                                onClose = { disconnectSsh() },
                            )
                            rpcSession = active
                            active
                        } catch (ex: Exception) {
                            runCatching { channel?.disconnect() }
                            runCatching { session.disconnect() }
                            throw McpTransportException.NetworkError(
                                McpUrlAndSecurityValidator.redactSensitiveText(
                                    ex.message ?: "Failed to start remote MCP stdio process.",
                                ),
                                ex,
                            )
                        }
                    }
                }
            }
        }
    }

    override suspend fun initialize(): McpServerInfo = ensureConnected().initialize()
    override suspend fun listTools(): List<McpToolDefinition> = ensureConnected().listTools()
    override suspend fun callTool(toolName: String, argumentsJson: String): McpToolCallResult =
        ensureConnected().callTool(toolName, argumentsJson)
    override suspend fun listResources(): List<McpResourceDefinition> = ensureConnected().listResources()
    override suspend fun readResource(uri: String): List<McpResourceContent> = ensureConnected().readResource(uri)
    override suspend fun listPrompts(): List<McpPromptDefinition> = ensureConnected().listPrompts()
    override suspend fun getPrompt(name: String, arguments: Map<String, String>): McpPromptResult =
        ensureConnected().getPrompt(name, arguments)
    override suspend fun sendNotification(method: String, params: Map<String, Any?>?) =
        ensureConnected().sendNotification(method, params)
    override suspend fun cancelRequest(requestId: String, reason: String) =
        rpcSession?.cancelRequest(requestId, reason) ?: Unit

    override fun close() {
        closed = true
        rpcSession?.close()
        rpcSession = null
        disconnectSsh()
    }

    private fun disconnectSsh() {
        runCatching { execChannel?.disconnect() }
        execChannel = null
        runCatching { sshSession?.disconnect() }
        sshSession = null
    }
}
