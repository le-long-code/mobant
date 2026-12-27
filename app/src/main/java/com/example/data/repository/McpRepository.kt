package com.example.data.repository

import android.content.Context
import com.example.core.miniapp.ArtifactKind
import com.example.core.session.SessionDefaults
import com.example.core.session.SessionManager
import com.example.core.session.WorkspaceAction
import com.example.core.session.WorkspaceRbacPolicy
import com.example.core.session.WorkspaceRole
import com.example.data.local.McpActivityLogDao
import com.example.data.local.McpActivityLogEntity
import com.example.data.local.McpCachedCapabilityEntity
import com.example.data.local.McpCapabilityDao
import com.example.data.local.McpServerDao
import com.example.data.local.McpServerEntity
import com.example.data.local.MobantDatabase
import com.example.data.local.WorkspaceArtifactDao
import com.example.data.local.WorkspaceArtifactEntity
import com.example.data.mcp.McpActivityKind
import com.example.data.mcp.McpActivityStatus
import com.example.data.mcp.McpAuthMode
import com.example.data.mcp.McpCapabilityKind
import com.example.data.mcp.McpJsonRpcCodec
import com.example.data.mcp.McpPromptDefinition
import com.example.data.mcp.McpResourceDefinition
import com.example.data.mcp.McpServerConfigDraft
import com.example.data.mcp.McpServerInfo
import com.example.data.mcp.McpServerStatus
import com.example.data.mcp.McpToolAnnotations
import com.example.data.mcp.McpToolDefinition
import com.example.data.mcp.McpToolRisk
import com.example.data.mcp.McpTransportType
import com.example.data.mcp.McpUrlAndSecurityValidator
import com.example.data.mcp.McpValidationResult
import com.example.data.remote.RemoteSecretPayload
import com.example.data.remote.RemoteSecretVault
import com.example.data.storage.WorkspaceStorageEngine
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

sealed interface McpRepoResult<out T> {
    data class Success<T>(val value: T) : McpRepoResult<T>
    data class Denied(val reason: String) : McpRepoResult<Nothing>
    data class Error(val message: String) : McpRepoResult<Nothing>
}

/**
 * Workspace- and user-scoped repository for MCP servers, cached capabilities,
 * redacted activity logs, encrypted credential storage, and workspace output saves.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class McpRepository(
    private val serverDao: McpServerDao,
    private val capabilityDao: McpCapabilityDao,
    private val activityLogDao: McpActivityLogDao,
    private val artifactDao: WorkspaceArtifactDao,
    val storageEngine: WorkspaceStorageEngine,
    private val secretVault: RemoteSecretVault,
    private val sessionManager: SessionManager? = null,
    private val clockMs: () -> Long = System::currentTimeMillis,
) {
    constructor(
        context: Context,
        db: MobantDatabase = MobantDatabase.getInstance(context),
        sessionManager: SessionManager? = null,
    ) : this(
        serverDao = db.mcpServerDao(),
        capabilityDao = db.mcpCapabilityDao(),
        activityLogDao = db.mcpActivityLogDao(),
        artifactDao = db.artifactDao(),
        storageEngine = WorkspaceStorageEngine(
            context = context,
            activeSubdirProvider = {
                sessionManager?.activeSession?.value?.activeWorkspace?.storageSubdir.orEmpty()
            },
        ),
        secretVault = RemoteSecretVault(context),
        sessionManager = sessionManager,
    )

    private fun activeWorkspaceId(): Long =
        sessionManager?.activeSession?.value?.activeWorkspace?.id ?: SessionDefaults.DEFAULT_WORKSPACE_ID

    private fun activeUserId(): Long =
        sessionManager?.activeSession?.value?.activeUserId ?: SessionDefaults.DEFAULT_USER_ID

    private fun activeRole(): WorkspaceRole =
        sessionManager?.activeSession?.value?.activeRole ?: WorkspaceRole.OWNER

    private val sessionScopeFlow: Flow<Pair<Long, Long>> =
        sessionManager?.activeSession
            ?.map { (it.activeWorkspace?.id ?: SessionDefaults.DEFAULT_WORKSPACE_ID) to it.activeUserId }
            ?.distinctUntilChanged()
            ?: flowOf(SessionDefaults.DEFAULT_WORKSPACE_ID to SessionDefaults.DEFAULT_USER_ID)

    val accessibleServers: Flow<List<McpServerEntity>> = sessionScopeFlow.flatMapLatest { (wsId, userId) ->
        serverDao.observeAccessible(wsId, userId)
    }

    val workspaceActivityLogs: Flow<List<McpActivityLogEntity>> = sessionScopeFlow.flatMapLatest { (wsId, _) ->
        activityLogDao.observeForWorkspace(wsId)
    }

    fun observeCapabilities(serverId: Long): Flow<List<McpCachedCapabilityEntity>> =
        capabilityDao.observeForServer(serverId)

    fun observeServerLogs(serverId: Long, limit: Int = 100): Flow<List<McpActivityLogEntity>> =
        activityLogDao.observeForServer(serverId, limit)

    suspend fun getServerById(id: Long): McpServerEntity? = withContext(Dispatchers.IO) {
        serverDao.getById(id)
    }

    fun hasStoredToken(server: McpServerEntity): Boolean =
        server.secretKeyAlias.isNotBlank() && secretVault.hasSecret(server.secretKeyAlias)

    fun getBearerToken(server: McpServerEntity): String? {
        if (server.secretKeyAlias.isBlank()) return null
        return secretVault.getSecret(server.secretKeyAlias)?.bearerToken?.takeIf { it.isNotBlank() }
    }

    fun saveOAuthTokens(server: McpServerEntity, accessToken: String, refreshToken: String = ""): String {
        val alias = server.secretKeyAlias.ifBlank {
            McpUrlAndSecurityValidator.buildVaultAlias(
                userId = server.ownerUserId,
                workspaceId = server.workspaceId,
                serverUid = server.serverUid,
            )
        }
        return secretVault.saveSecret(
            alias = alias,
            payload = RemoteSecretPayload(
                bearerToken = accessToken,
                keyPassphrase = refreshToken, // Optional refresh token kept in encrypted vault payload
            ),
        )
    }

    fun canInvokeTool(risk: McpToolRisk): Boolean {
        val action = if (risk.isMutating) {
            WorkspaceAction.INVOKE_MUTATING_MCP
        } else {
            WorkspaceAction.INVOKE_READ_ONLY_MCP
        }
        return WorkspaceRbacPolicy.isAllowed(activeRole(), action)
    }

    fun toolInvocationDenialReason(risk: McpToolRisk): String? {
        val action = if (risk.isMutating) {
            WorkspaceAction.INVOKE_MUTATING_MCP
        } else {
            WorkspaceAction.INVOKE_READ_ONLY_MCP
        }
        return WorkspaceRbacPolicy.denialReason(activeRole(), action)
    }

    suspend fun saveServer(draft: McpServerConfigDraft): McpRepoResult<McpServerEntity> = withContext(Dispatchers.IO) {
        val role = activeRole()
        val denial = WorkspaceRbacPolicy.denialReason(role, WorkspaceAction.WRITE_CONTENT)
        if (denial != null) return@withContext McpRepoResult.Denied(denial)

        val trimmedName = draft.name.trim()
        if (trimmedName.isEmpty()) {
            return@withContext McpRepoResult.Error("Server name cannot be empty.")
        }

        when (draft.transportType) {
            McpTransportType.STREAMABLE_HTTP -> {
                val urlCheck = McpUrlAndSecurityValidator.validateEndpointUrl(
                    rawUrl = draft.endpointUrl,
                    allowCleartextHttp = draft.allowCleartextHttp,
                )
                if (urlCheck is McpValidationResult.Invalid) {
                    return@withContext McpRepoResult.Error(urlCheck.reason)
                }
            }
            McpTransportType.SSH_STDIO -> {
                if (draft.linkedRemoteServerId == null) {
                    return@withContext McpRepoResult.Error("Select an SSH Remote Server to tunnel stdio through.")
                }
                val cmdCheck = McpUrlAndSecurityValidator.validateSshStdioConfig(
                    executable = draft.stdioCommand,
                    args = draft.stdioArgs,
                )
                if (cmdCheck is McpValidationResult.Invalid) {
                    return@withContext McpRepoResult.Error(cmdCheck.reason)
                }
            }
        }

        val now = clockMs()
        val existing = if (draft.id > 0L) serverDao.getById(draft.id) else null
        val userId = existing?.ownerUserId ?: activeUserId()
        val workspaceId: Long? = if (draft.isPersonalGlobal) null else (existing?.workspaceId ?: activeWorkspaceId())
        val serverUid = existing?.serverUid ?: UUID.randomUUID().toString()
        val safeHeadersJson = McpJsonRpcCodec.encodeCustomHeaders(draft.customHeaders)
        val safeArgsJson = McpJsonRpcCodec.encodeSshArgs(draft.stdioArgs)

        val computedAlias = McpUrlAndSecurityValidator.buildVaultAlias(
            userId = userId,
            workspaceId = workspaceId,
            serverUid = serverUid,
        )
        var resolvedAlias = existing?.secretKeyAlias.orEmpty()
        when (draft.authMode) {
            McpAuthMode.NONE -> {
                if (resolvedAlias.isNotBlank()) {
                    secretVault.deleteSecret(resolvedAlias)
                    resolvedAlias = ""
                }
            }
            McpAuthMode.BEARER -> {
                val incomingToken = draft.bearerTokenInput
                if (incomingToken != null) {
                    if (incomingToken.isBlank()) {
                        if (resolvedAlias.isNotBlank()) secretVault.deleteSecret(resolvedAlias)
                        resolvedAlias = ""
                    } else {
                        resolvedAlias = secretVault.saveSecret(
                            alias = computedAlias,
                            payload = RemoteSecretPayload(bearerToken = incomingToken.trim()),
                        )
                    }
                } else if (resolvedAlias.isBlank()) {
                    resolvedAlias = computedAlias
                }
            }
            McpAuthMode.OAUTH_PKCE -> {
                if (resolvedAlias.isBlank()) {
                    resolvedAlias = computedAlias
                }
            }
        }

        val safeTimeout = draft.timeoutSeconds.coerceIn(5, 180)
        val entity = (existing ?: McpServerEntity(
            serverUid = serverUid,
            workspaceId = workspaceId,
            ownerUserId = userId,
            name = trimmedName.take(64),
            transportType = draft.transportType.name,
            endpointUrl = draft.endpointUrl.trim(),
            createdAtEpochMs = now,
        )).copy(
            workspaceId = workspaceId,
            name = trimmedName.take(64),
            transportType = draft.transportType.name,
            endpointUrl = draft.endpointUrl.trim(),
            allowCleartextHttp = draft.allowCleartextHttp,
            linkedRemoteServerId = draft.linkedRemoteServerId,
            stdioCommand = draft.stdioCommand.trim(),
            stdioArgsJson = safeArgsJson,
            authMode = draft.authMode.name,
            secretKeyAlias = resolvedAlias,
            customHeadersJson = safeHeadersJson,
            safeModeEnabled = draft.safeModeEnabled,
            timeoutSeconds = safeTimeout,
            updatedAtEpochMs = now,
        )

        val saved = if (existing == null) {
            val id = serverDao.insert(entity)
            entity.copy(id = id)
        } else {
            serverDao.update(entity)
            entity
        }
        McpRepoResult.Success(saved)
    }

    suspend fun deleteServer(server: McpServerEntity): McpRepoResult<Unit> = withContext(Dispatchers.IO) {
        val denial = WorkspaceRbacPolicy.denialReason(activeRole(), WorkspaceAction.DELETE_CONTENT)
        if (denial != null) return@withContext McpRepoResult.Denied(denial)

        if (server.secretKeyAlias.isNotBlank()) {
            secretVault.deleteSecret(server.secretKeyAlias)
        }
        serverDao.deleteById(server.id)
        McpRepoResult.Success(Unit)
    }

    suspend fun updateServerStatus(
        serverId: Long,
        status: McpServerStatus,
        latencyMs: Long? = null,
        serverInfo: McpServerInfo? = null,
    ) = withContext(Dispatchers.IO) {
        val now = clockMs()
        val infoJson = serverInfo?.let {
            McpJsonRpcCodec.toJson(
                mapOf(
                    "name" to it.name,
                    "version" to it.version,
                    "protocolVersion" to it.protocolVersion,
                    "supportsTools" to it.supportsTools,
                    "supportsResources" to it.supportsResources,
                    "supportsPrompts" to it.supportsPrompts,
                ),
            )
        } ?: ""
        serverDao.updateConnectionStatus(
            serverId = serverId,
            status = status.name,
            latencyMs = latencyMs,
            connectedAtMs = if (status == McpServerStatus.CONNECTED) now else null,
            serverInfoJson = infoJson,
            updatedAtMs = now,
        )
    }

    suspend fun cacheTools(serverId: Long, tools: List<McpToolDefinition>) = withContext(Dispatchers.IO) {
        val now = clockMs()
        val entities = tools.map { tool ->
            McpCachedCapabilityEntity(
                serverId = serverId,
                kind = McpCapabilityKind.TOOL.name,
                name = tool.name,
                title = tool.title,
                description = tool.description,
                schemaJson = tool.inputSchemaJson,
                annotationsJson = McpJsonRpcCodec.encodeToolAnnotationsJson(tool.annotations),
                cachedAtEpochMs = now,
            )
        }
        capabilityDao.replaceForServerAndKind(serverId, McpCapabilityKind.TOOL.name, entities)
    }

    suspend fun cacheResources(serverId: Long, resources: List<McpResourceDefinition>) = withContext(Dispatchers.IO) {
        val now = clockMs()
        val entities = resources.map { res ->
            McpCachedCapabilityEntity(
                serverId = serverId,
                kind = McpCapabilityKind.RESOURCE.name,
                name = res.uri,
                title = res.name,
                description = res.description,
                schemaJson = res.mimeType,
                annotationsJson = "{}",
                cachedAtEpochMs = now,
            )
        }
        capabilityDao.replaceForServerAndKind(serverId, McpCapabilityKind.RESOURCE.name, entities)
    }

    suspend fun cachePrompts(serverId: Long, prompts: List<McpPromptDefinition>) = withContext(Dispatchers.IO) {
        val now = clockMs()
        val entities = prompts.map { prompt ->
            val argsJson = McpJsonRpcCodec.toJson(
                prompt.arguments.map { arg ->
                    mapOf(
                        "name" to arg.name,
                        "description" to arg.description,
                        "required" to arg.required,
                    )
                },
            )
            McpCachedCapabilityEntity(
                serverId = serverId,
                kind = McpCapabilityKind.PROMPT.name,
                name = prompt.name,
                title = prompt.name,
                description = prompt.description,
                schemaJson = argsJson,
                annotationsJson = "{}",
                cachedAtEpochMs = now,
            )
        }
        capabilityDao.replaceForServerAndKind(serverId, McpCapabilityKind.PROMPT.name, entities)
    }

    suspend fun recordActivity(
        server: McpServerEntity,
        kind: McpActivityKind,
        targetName: String,
        status: McpActivityStatus,
        durationMs: Long,
        payloadSizeBytes: Long,
        summaryOrJson: String,
    ) = withContext(Dispatchers.IO) {
        val redacted = McpUrlAndSecurityValidator.redactJsonForLog(summaryOrJson, maxChars = 1024)
        activityLogDao.insert(
            McpActivityLogEntity(
                workspaceId = activeWorkspaceId(),
                userId = activeUserId(),
                serverId = server.id,
                serverName = server.name,
                kind = kind.name,
                targetName = targetName.take(160),
                status = status.name,
                durationMs = durationMs.coerceAtLeast(0L),
                payloadSizeBytes = payloadSizeBytes.coerceAtLeast(0L),
                redactedSummary = redacted,
                timestampEpochMs = clockMs(),
            ),
        )
    }

    suspend fun clearWorkspaceLogs() = withContext(Dispatchers.IO) {
        activityLogDao.clearForWorkspace(activeWorkspaceId())
    }

    /**
     * Saves an MCP tool output or resource content into the active workspace's
     * `/imports/mcp` folder and indexes it in `workspace_artifacts`.
     */
    suspend fun saveOutputToWorkspace(
        suggestedFileName: String,
        contentBytes: ByteArray,
        mimeType: String,
        sourceServerName: String,
        targetLabel: String,
    ): McpRepoResult<WorkspaceArtifactEntity> = withContext(Dispatchers.IO) {
        val denial = WorkspaceRbacPolicy.denialReason(activeRole(), WorkspaceAction.WRITE_CONTENT)
        if (denial != null) return@withContext McpRepoResult.Denied(denial)

        val folder = storageEngine.createFolder("mcp")
        val cleanName = suggestedFileName.trim()
            .replace(Regex("[^a-zA-Z0-9._\\-]"), "_")
            .trim('.')
            .ifBlank { "mcp_output_${clockMs()}.txt" }
            .take(96)
        val file: File = storageEngine.createTargetFile(folder, cleanName)
        file.parentFile?.mkdirs()
        file.writeBytes(contentBytes)

        val now = clockMs()
        val artifact = WorkspaceArtifactEntity(
            workspaceId = activeWorkspaceId(),
            ownerUserId = activeUserId(),
            name = file.name,
            folderName = folder,
            relativePath = storageEngine.relativePathFor(file),
            kind = ArtifactKind.DOCUMENT.name,
            mimeType = mimeType.ifBlank { "text/plain" },
            sizeBytes = file.length(),
            sourceMiniApp = "MCP_SERVERS",
            metadataSummary = "Saved from MCP server $sourceServerName ($targetLabel)",
            tags = "mcp,$sourceServerName",
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
        )
        val id = artifactDao.insert(artifact)
        McpRepoResult.Success(artifact.copy(id = id))
    }

    companion object {
        fun entityToTool(entity: McpCachedCapabilityEntity): McpToolDefinition = McpToolDefinition(
            name = entity.name,
            title = entity.title.ifBlank { entity.name },
            description = entity.description,
            inputSchemaJson = entity.schemaJson,
            annotations = McpJsonRpcCodec.parseToolAnnotationsJson(entity.annotationsJson),
        )

        fun entityToResource(entity: McpCachedCapabilityEntity): McpResourceDefinition = McpResourceDefinition(
            uri = entity.name,
            name = entity.title.ifBlank { entity.name },
            description = entity.description,
            mimeType = entity.schemaJson,
        )

        fun entityToAnnotations(entity: McpCachedCapabilityEntity): McpToolAnnotations =
            McpJsonRpcCodec.parseToolAnnotationsJson(entity.annotationsJson)
    }
}
