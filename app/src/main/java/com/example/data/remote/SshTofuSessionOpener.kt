package com.example.data.remote

import com.example.data.local.RemoteServerEntity
import com.example.data.local.TrustedHostKeyEntity
import com.jcraft.jsch.JSch
import com.jcraft.jsch.JSchException
import com.jcraft.jsch.Session

/**
 * Opens a strictly TOFU-verified JSch SSH [Session] reusing MOBANT's existing
 * [createTofuHostKeyRepository] and [mapJSchException] policies.
 *
 * Shared by SSH-tunneled MCP `stdio` transport so host-key verification and
 * credential zeroing stay identical across Remote Servers and MCP Servers.
 */
object SshTofuSessionOpener {

    fun openVerifiedSession(
        server: RemoteServerEntity,
        secret: RemoteSecretPayload,
        pinnedHostKey: TrustedHostKeyEntity?,
        connectTimeoutMs: Int = 15_000,
    ): RemoteConnectOutcome<Session> {
        val jsch = JSch()
        var session: Session? = null
        val startMs = System.currentTimeMillis()
        var capturedPrompt: TofuPromptState? = null

        return try {
            val authMethod = RemoteAuthMethod.fromStored(server.authMethod)
            if (authMethod == RemoteAuthMethod.SSH_KEY) {
                val pemBytes = secret.privateKeyPem.trim().toByteArray(Charsets.UTF_8)
                val passphraseBytes = if (secret.keyPassphrase.isNotEmpty()) {
                    secret.keyPassphrase.toByteArray(Charsets.UTF_8)
                } else {
                    null
                }
                if (pemBytes.isEmpty()) {
                    return RemoteConnectOutcome.Failure(
                        message = "No SSH private key stored for ${server.name}.",
                        isAuthError = true,
                    )
                }
                try {
                    jsch.addIdentity("mobant-mcp-${server.id}", pemBytes, null, passphraseBytes)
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
                setConfig(
                    "PreferredAuthentications",
                    if (authMethod == RemoteAuthMethod.SSH_KEY) "publickey" else "password,keyboard-interactive",
                )
                setConfig("ServerAliveInterval", "15000")
                setConfig("ServerAliveCountMax", "2")
                if (authMethod == RemoteAuthMethod.PASSWORD) {
                    setPassword(secret.password)
                }
            }
            session.connect(connectTimeoutMs)
            val latencyMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
            RemoteConnectOutcome.Success(session, latencyMs)
        } catch (e: TofuHostKeyException) {
            runCatching { session?.disconnect() }
            RemoteConnectOutcome.HostKeyPrompt(e.prompt)
        } catch (e: JSchException) {
            runCatching { session?.disconnect() }
            mapJSchException(e, server, secret, capturedPrompt)
        } catch (e: Exception) {
            runCatching { session?.disconnect() }
            RemoteConnectOutcome.Failure(
                message = RemoteValidationAndSecurity.redactSecretsInText(
                    e.message ?: "Unexpected SSH error.",
                    listOf(secret.password, secret.keyPassphrase, secret.bearerToken),
                ),
            )
        }
    }
}
