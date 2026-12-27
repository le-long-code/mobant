package com.example.data.remote

import android.content.Context
import com.example.core.session.SessionDefaults
import com.example.core.session.SessionManager
import com.example.data.local.HttpsPresetEntity
import com.example.data.local.MobantDatabase
import com.example.data.local.RemoteActivityLogEntity
import com.example.data.local.RemoteServerEntity
import com.example.data.local.SshSnippetEntity
import com.example.data.local.TrustedHostKeyEntity
import java.util.UUID
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map

@OptIn(ExperimentalCoroutinesApi::class)
class RemoteRepository(
    context: Context,
    private val sessionManager: SessionManager? = null,
) {

    private val db = MobantDatabase.getInstance(context)
    private val serverDao = db.remoteServerDao()
    private val hostKeyDao = db.trustedHostKeyDao()
    private val snippetDao = db.sshSnippetDao()
    private val httpsPresetDao = db.httpsPresetDao()
    private val activityLogDao = db.remoteActivityLogDao()

    val secretVault = RemoteSecretVault(context)

    private fun activeWorkspaceId(): Long =
        sessionManager?.activeSession?.value?.activeWorkspace?.id ?: SessionDefaults.DEFAULT_WORKSPACE_ID

    private fun activeUserId(): Long =
        sessionManager?.activeSession?.value?.activeUser?.id ?: SessionDefaults.DEFAULT_USER_ID

    val servers: Flow<List<RemoteServerEntity>> = if (sessionManager == null) {
        serverDao.observeAll()
    } else {
        sessionManager.activeSession
            .map { it.activeWorkspace?.id ?: SessionDefaults.DEFAULT_WORKSPACE_ID }
            .distinctUntilChanged()
            .flatMapLatest { workspaceId -> serverDao.observeForWorkspace(workspaceId) }
    }
    val trustedHostKeys: Flow<List<TrustedHostKeyEntity>> = hostKeyDao.observeAll()
    val allSnippets: Flow<List<SshSnippetEntity>> = snippetDao.observeAll()
    val allHttpsPresets: Flow<List<HttpsPresetEntity>> = httpsPresetDao.observeAll()
    val recentLogs: Flow<List<RemoteActivityLogEntity>> = activityLogDao.observeRecent()

    suspend fun ensureDefaultSnippets() {
        if (snippetDao.count() > 0) return
        snippetDao.insertAll(
            listOf(
                SshSnippetEntity(
                    serverId = null,
                    label = "Disk Usage",
                    category = "Health",
                    commandTemplate = "df -h",
                    confirmBeforeRun = false,
                ),
                SshSnippetEntity(
                    serverId = null,
                    label = "Uptime & Load",
                    category = "Health",
                    commandTemplate = "uptime && free -h",
                    confirmBeforeRun = false,
                ),
                SshSnippetEntity(
                    serverId = null,
                    label = "Running Containers",
                    category = "Docker",
                    commandTemplate = "docker ps --format \"table {{.Names}}\\t{{.Status}}\\t{{.Ports}}\"",
                    confirmBeforeRun = false,
                ),
                SshSnippetEntity(
                    serverId = null,
                    label = "Failed Services",
                    category = "System",
                    commandTemplate = "systemctl --failed --no-pager",
                    confirmBeforeRun = false,
                ),
                SshSnippetEntity(
                    serverId = null,
                    label = "Tail Recent Journal",
                    category = "Logs",
                    commandTemplate = "journalctl -n 80 --no-pager",
                    confirmBeforeRun = false,
                ),
            ),
        )
    }

    suspend fun saveServer(draft: RemoteServerDraft): RemoteServerEntity {
        val now = System.currentTimeMillis()
        val workspaceId = activeWorkspaceId()
        val userId = activeUserId()
        val existingServer = draft.existingId?.takeIf { it > 0L }?.let { serverDao.getById(it) }
        val alias = draft.existingSecretAlias.ifBlank {
            RemoteSecretVault.scopedAlias(
                userId = existingServer?.ownerUserId ?: userId,
                workspaceId = existingServer?.workspaceId ?: workspaceId,
                entryUid = UUID.randomUUID().toString(),
            )
        }
        val shouldWriteSecret = !draft.keepExistingSecret && draft.authMethod != RemoteAuthMethod.NONE
        val storedAlias = if (shouldWriteSecret) {
            val payload = RemoteSecretPayload(
                password = if (draft.authMethod == RemoteAuthMethod.PASSWORD) draft.passwordInput else "",
                privateKeyPem = if (draft.authMethod == RemoteAuthMethod.SSH_KEY) draft.privateKeyPemInput.trim() else "",
                keyPassphrase = if (draft.authMethod == RemoteAuthMethod.SSH_KEY) draft.keyPassphraseInput else "",
                bearerToken = if (draft.authMethod == RemoteAuthMethod.BEARER_TOKEN) draft.bearerTokenInput.trim() else "",
                basicPassword = if (draft.authMethod == RemoteAuthMethod.BASIC_AUTH) draft.basicPasswordInput else "",
            )
            if (payload.hasAnySecret()) {
                secretVault.saveSecret(alias, payload)
            } else {
                ""
            }
        } else if (draft.authMethod == RemoteAuthMethod.NONE) {
            if (draft.existingSecretAlias.isNotBlank()) {
                secretVault.deleteSecret(draft.existingSecretAlias)
            }
            ""
        } else {
            draft.existingSecretAlias
        }

        val entity = RemoteServerEntity(
            id = draft.existingId ?: 0L,
            workspaceId = existingServer?.workspaceId ?: workspaceId,
            ownerUserId = existingServer?.ownerUserId ?: userId,
            name = draft.name.trim(),
            host = draft.host.trim(),
            sshPort = draft.sshPortText.trim().toIntOrNull()?.coerceIn(1, 65535) ?: 22,
            protocolMode = draft.protocolMode.name,
            username = draft.username.trim(),
            authMethod = draft.authMethod.name,
            baseRemotePath = RemoteValidationAndSecurity.sanitizeRemotePath(draft.baseRemotePath),
            httpsBaseUrl = draft.httpsBaseUrl.trim().trimEnd('/'),
            allowCleartextHttp = draft.allowCleartextHttp,
            requireBiometric = draft.requireBiometric,
            isPinned = draft.isPinned,
            secretKeyAlias = storedAlias,
            updatedAtEpochMs = now,
        )

        val savedId = if (draft.existingId != null && draft.existingId > 0L) {
            serverDao.update(entity)
            draft.existingId
        } else {
            serverDao.insert(entity)
        }

        // Seed a helpful HTTPS health preset for newly created HTTPS-capable servers
        if (draft.existingId == null && draft.protocolMode.supportsHttps && draft.httpsBaseUrl.isNotBlank()) {
            httpsPresetDao.insert(
                HttpsPresetEntity(
                    serverId = savedId,
                    label = "Health Check",
                    method = "GET",
                    relativePath = "/health",
                ),
            )
        }
        return entity.copy(id = savedId)
    }

    suspend fun deleteServerAndSecrets(server: RemoteServerEntity) {
        if (server.secretKeyAlias.isNotBlank()) {
            secretVault.deleteSecret(server.secretKeyAlias)
        }
        activityLogDao.clearForServer(server.id)
        serverDao.deleteById(server.id)
    }

    suspend fun togglePinned(server: RemoteServerEntity) {
        serverDao.updatePinned(server.id, !server.isPinned, System.currentTimeMillis())
    }

    suspend fun updateConnectionStatus(serverId: Long, status: String, latencyMs: Long?) {
        serverDao.updateConnectionStatus(serverId, status, latencyMs, System.currentTimeMillis())
    }

    suspend fun getHostKey(host: String, port: Int): TrustedHostKeyEntity? {
        return hostKeyDao.getByHostPort(RemoteValidationAndSecurity.hostPortKey(host, port))
    }

    suspend fun pinHostKey(info: RemoteHostKeyInfo) {
        val now = System.currentTimeMillis()
        hostKeyDao.upsert(
            TrustedHostKeyEntity(
                hostPortKey = info.hostPortKey,
                algorithm = info.algorithm,
                fingerprintSha256 = info.fingerprintSha256,
                publicKeyBase64 = info.publicKeyBase64,
                trustedAtEpochMs = now,
                lastVerifiedAtEpochMs = now,
            ),
        )
    }

    suspend fun markHostKeyVerified(hostPortKey: String) {
        hostKeyDao.markVerified(hostPortKey, System.currentTimeMillis())
    }

    suspend fun revokeHostKey(hostPortKey: String) {
        hostKeyDao.deleteByHostPort(hostPortKey)
    }

    suspend fun saveSnippet(snippet: SshSnippetEntity): Long = snippetDao.insert(snippet)
    suspend fun deleteSnippet(id: Long) = snippetDao.deleteById(id)
    suspend fun markSnippetRun(id: Long) = snippetDao.markRun(id, System.currentTimeMillis())

    suspend fun saveHttpsPreset(preset: HttpsPresetEntity): Long = httpsPresetDao.insert(preset)
    suspend fun deleteHttpsPreset(id: Long) = httpsPresetDao.deleteById(id)
    suspend fun markHttpsPresetRun(id: Long) = httpsPresetDao.markRun(id, System.currentTimeMillis())

    suspend fun logActivity(
        server: RemoteServerEntity,
        kind: String,
        summary: String,
        targetPathOrUrl: String,
        status: String,
        bytesTransferred: Long = 0L,
        durationMs: Long = 0L,
        savedArtifactId: Long? = null,
    ) {
        activityLogDao.insert(
            RemoteActivityLogEntity(
                serverId = server.id,
                serverName = server.name,
                kind = kind,
                summary = summary,
                targetPathOrUrl = targetPathOrUrl,
                status = status,
                bytesTransferred = bytesTransferred,
                durationMs = durationMs,
                savedArtifactId = savedArtifactId,
            ),
        )
    }

    suspend fun clearLogs() = activityLogDao.clearAll()

    fun getSecret(alias: String): RemoteSecretPayload? = secretVault.getSecret(alias)

    fun hasSecret(alias: String): Boolean = secretVault.hasSecret(alias)
}
