package com.example.ui.mcp

import android.content.Context
import android.content.Intent
import com.example.core.miniapp.MiniAppController
import com.example.core.session.SessionManager
import com.example.data.local.McpServerEntity
import com.example.data.local.WorkspaceArtifactEntity
import com.example.data.mcp.McpActivityKind
import com.example.data.mcp.McpActivityStatus
import com.example.data.mcp.McpAuthMode
import com.example.data.mcp.McpCapabilityKind
import com.example.data.mcp.McpEmailDraft
import com.example.data.mcp.McpEmailHelper
import com.example.data.mcp.McpJsonRpcCodec
import com.example.data.mcp.McpOAuthPkceHelper
import com.example.data.mcp.McpPresetStore
import com.example.data.mcp.McpPresetsCodec
import com.example.data.mcp.McpServerConfigDraft
import com.example.data.mcp.McpServerStatus
import com.example.data.mcp.McpSchemaFormModel
import com.example.data.mcp.McpTokenExpiryLevel
import com.example.data.mcp.McpToolDefinition
import com.example.data.mcp.McpToolPreset
import com.example.data.mcp.McpToolRiskFilter
import com.example.data.mcp.McpTransport
import com.example.data.mcp.McpTransportException
import com.example.data.mcp.McpTransportType
import com.example.data.mcp.McpUrlAndSecurityValidator
import com.example.data.mcp.PkcePair
import com.example.data.mcp.SendToMcpRequest
import com.example.data.mcp.SshStdioMcpTransport
import com.example.data.mcp.StreamableHttpMcpTransport
import com.example.data.remote.RemoteRepository
import com.example.data.remote.RemoteSecretPayload
import com.example.data.repository.McpRepoResult
import com.example.data.repository.McpRepository
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

/**
 * Controller for the standalone MCP Servers mini-app.
 * Manages Streamable HTTP and SSH-tunneled stdio transports, capability discovery,
 * OAuth 2.1 PKCE S256 sign-in, TOFU host-key pinning, Safe Mode confirmations,
 * cancellation, redacted activity logs, and workspace `/mcp` handoffs.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class McpServersController(
    private val context: Context,
    private val scope: CoroutineScope,
    val repository: McpRepository,
    private val remoteRepository: RemoteRepository,
    private val sessionManager: SessionManager,
    private val onNotify: (String) -> Unit,
    private val onHandoffLogged: suspend (from: String, to: String, action: String, artifactName: String) -> Unit,
    private val onOpenArtifactInTextStudio: (WorkspaceArtifactEntity) -> Unit,
    private val onNavigateToMcp: () -> Unit = {},
    private val presetStore: McpPresetStore = McpPresetStore(context),
) : MiniAppController<McpServersUiState> {

    private val _state = MutableStateFlow(McpServersUiState())
    val state: StateFlow<McpServersUiState> = _state.asStateFlow()
    override val uiState: StateFlow<McpServersUiState> get() = state

    private val activeTransports = ConcurrentHashMap<Long, McpTransport>()
    private val oauthHttpClient = OkHttpClient.Builder().followRedirects(false).build()

    private var activeRequestJob: Job? = null
    private var pendingTofuRetry: (() -> Unit)? = null
    private var pendingOAuthSession: PendingOAuthSession? = null

    private data class PendingOAuthSession(
        val server: McpServerEntity,
        val clientId: String,
        val tokenEndpoint: String,
        val pkce: PkcePair,
        val state: String,
        val canonicalResourceUrl: String,
    )

    init {
        scope.launch {
            repository.accessibleServers.collect { servers ->
                _state.update { current ->
                    val resolvedId = if (servers.any { it.id == current.selectedServerId }) {
                        current.selectedServerId
                    } else {
                        servers.firstOrNull()?.id
                    }
                    current.copy(servers = servers, selectedServerId = resolvedId)
                }
            }
        }
        scope.launch {
            remoteRepository.servers.collect { remotes ->
                _state.update { it.copy(remoteSshServers = remotes) }
            }
        }
        scope.launch {
            _state.map { it.selectedServerId }
                .distinctUntilChanged()
                .flatMapLatest { serverId ->
                    if (serverId == null) flowOf(emptyList()) else repository.observeCapabilities(serverId)
                }
                .collect { caps ->
                    _state.update { it.copy(capabilities = caps) }
                }
        }
        scope.launch {
            _state.map { it.selectedServerId }
                .distinctUntilChanged()
                .flatMapLatest { serverId ->
                    if (serverId == null) flowOf(emptyList()) else repository.observeServerLogs(serverId)
                }
                .collect { logs ->
                    _state.update { it.copy(activityLogs = logs) }
                }
        }
        // Tear down active transports and reload workspace-scoped presets on user/workspace switch.
        scope.launch {
            sessionManager.activeSession
                .map { (it.activeWorkspace?.id ?: 0L) to it.activeUserId }
                .distinctUntilChanged()
                .collect { (workspaceId, _) ->
                    disconnectAll()
                    val wsId = workspaceId.takeIf { it > 0L }
                    _state.update { it.copy(presets = presetStore.loadForWorkspace(wsId)) }
                }
        }
    }

    fun selectServer(server: McpServerEntity) {
        _state.update {
            it.copy(
                selectedServerId = server.id,
                connectionError = null,
                lastOutput = null,
                selectedToolName = null,
                selectedResourceUri = null,
                selectedPromptName = null,
                searchQuery = "",
                toolRiskFilter = McpToolRiskFilter.ALL,
                toolPrefixFilter = null,
            )
        }
    }

    fun selectTab(tab: McpDetailTab) {
        _state.update { it.copy(activeTab = tab) }
    }

    fun selectTool(name: String) {
        _state.update { it.copy(selectedToolName = name, lastOutput = null) }
    }

    fun selectResource(uri: String) {
        _state.update { it.copy(selectedResourceUri = uri, lastOutput = null) }
    }

    fun selectPrompt(name: String) {
        _state.update { it.copy(selectedPromptName = name, lastOutput = null) }
    }

    fun updateSearchQuery(query: String) {
        _state.update { it.copy(searchQuery = query) }
    }

    fun updateToolRiskFilter(filter: McpToolRiskFilter) {
        _state.update { it.copy(toolRiskFilter = filter) }
    }

    fun updateToolPrefixFilter(prefix: String?) {
        _state.update { current ->
            val toggled = if (current.toolPrefixFilter == prefix) null else prefix
            current.copy(toolPrefixFilter = toggled)
        }
    }

    fun clearToolFilters() {
        _state.update {
            it.copy(
                searchQuery = "",
                toolRiskFilter = McpToolRiskFilter.ALL,
                toolPrefixFilter = null,
            )
        }
    }

    fun hasStoredToken(server: McpServerEntity): Boolean = repository.hasStoredToken(server)

    fun saveServer(draft: McpServerConfigDraft, onSaved: (McpServerEntity) -> Unit = {}) {
        scope.launch {
            when (val result = repository.saveServer(draft)) {
                is McpRepoResult.Success -> {
                    // Close stale transport if config changed
                    closeTransport(result.value.id)
                    _state.update {
                        it.copy(
                            selectedServerId = result.value.id,
                            connectionError = null,
                        )
                    }
                    onNotify(if (draft.id == 0L) "Added ${result.value.name}" else "Updated ${result.value.name}")
                    onSaved(result.value)
                }
                is McpRepoResult.Denied -> onNotify(result.reason)
                is McpRepoResult.Error -> onNotify(result.message)
            }
        }
    }

    fun deleteServer(server: McpServerEntity) {
        scope.launch {
            closeTransport(server.id)
            when (val result = repository.deleteServer(server)) {
                is McpRepoResult.Success -> {
                    presetStore.deleteForServer(server.id)
                    refreshPresetsState()
                    _state.update { it.copy(lastOutput = null, connectionError = null) }
                    onNotify("Deleted ${server.name} and wiped its stored tokens.")
                }
                is McpRepoResult.Denied -> onNotify(result.reason)
                is McpRepoResult.Error -> onNotify(result.message)
            }
        }
    }

    // --- Saved Tool Presets (Sprint 8C) ---

    private fun currentWorkspaceIdOrNull(): Long? =
        sessionManager.activeSession.value.activeWorkspace?.id?.takeIf { it > 0L }

    private fun refreshPresetsState() {
        _state.update { it.copy(presets = presetStore.loadForWorkspace(currentWorkspaceIdOrNull())) }
    }

    fun saveToolPreset(
        server: McpServerEntity,
        tool: McpToolDefinition,
        title: String,
        rawArgsJson: String,
        pinToHub: Boolean,
    ) {
        val cleanTitle = title.trim().ifBlank { tool.title.ifBlank { tool.name } }
        val sanitizedArgs = McpPresetsCodec.sanitizePresetArgsJson(rawArgsJson)
        val preset = McpToolPreset(
            workspaceId = server.workspaceId ?: currentWorkspaceIdOrNull(),
            serverId = server.id,
            serverName = server.name,
            toolName = tool.name,
            title = cleanTitle,
            defaultArgsJson = sanitizedArgs,
            pinToHub = pinToHub,
            isReadOnly = !tool.risk.isMutating,
        )
        presetStore.upsert(preset)
        refreshPresetsState()
        onNotify(if (pinToHub) "Saved & pinned \"$cleanTitle\" to Hub." else "Saved preset \"$cleanTitle\".")
    }

    fun deleteToolPreset(presetId: String) {
        presetStore.delete(presetId)
        refreshPresetsState()
        onNotify("Removed MCP preset.")
    }

    fun togglePresetPinToHub(presetId: String) {
        presetStore.togglePinToHub(presetId)
        refreshPresetsState()
    }

    fun loadPresetIntoRunner(preset: McpToolPreset) {
        val server = _state.value.servers.firstOrNull { it.id == preset.serverId }
        if (server == null) {
            onNotify("Server \"${preset.serverName}\" is no longer available in this workspace.")
            return
        }
        _state.update {
            it.copy(
                selectedServerId = server.id,
                activeTab = McpDetailTab.TOOLS,
                selectedToolName = preset.toolName,
                pendingToolPrefill = preset.toolName to preset.defaultArgsJson,
                connectionError = null,
            )
        }
        onNavigateToMcp()
    }

    fun runToolPreset(preset: McpToolPreset, navigateToMcp: Boolean = true) {
        val server = _state.value.servers.firstOrNull { it.id == preset.serverId }
        if (server == null) {
            onNotify("Server \"${preset.serverName}\" is no longer available in this workspace.")
            return
        }
        scope.launch {
            val caps = repository.observeCapabilities(server.id).first()
            val toolEntity = caps.firstOrNull {
                it.kind == McpCapabilityKind.TOOL.name && it.name == preset.toolName
            }
            val tool = toolEntity?.let(McpRepository::entityToTool)
            if (tool == null) {
                _state.update {
                    it.copy(
                        selectedServerId = server.id,
                        activeTab = McpDetailTab.TOOLS,
                        selectedToolName = preset.toolName,
                    )
                }
                if (navigateToMcp) onNavigateToMcp()
                onNotify("Refresh ${server.name} to rediscover tool \"${preset.toolName}\".")
                return@launch
            }
            presetStore.markLastRun(preset.id)
            refreshPresetsState()
            _state.update {
                it.copy(
                    selectedServerId = server.id,
                    activeTab = McpDetailTab.TOOLS,
                    selectedToolName = tool.name,
                    pendingToolPrefill = tool.name to preset.defaultArgsJson,
                    lastOutput = null,
                    connectionError = null,
                )
            }
            if (navigateToMcp) onNavigateToMcp()
            requestToolInvocation(server, tool, preset.defaultArgsJson)
        }
    }

    fun consumePendingToolPrefill() {
        _state.update { it.copy(pendingToolPrefill = null) }
    }

    // --- Cross-App "Send to MCP" Handoff Picker (Sprint 8C) ---

    fun openSendToMcp(request: SendToMcpRequest) {
        val targetId = _state.value.selectedServerId ?: _state.value.servers.firstOrNull()?.id
        _state.update {
            it.copy(
                pendingSendToMcp = request,
                sendToMcpTargetServerId = targetId,
                sendToMcpTools = emptyList(),
            )
        }
        if (targetId != null) {
            loadSendToMcpTools(targetId)
        }
    }

    fun selectSendToMcpServer(serverId: Long) {
        _state.update { it.copy(sendToMcpTargetServerId = serverId, sendToMcpTools = emptyList()) }
        loadSendToMcpTools(serverId)
    }

    private fun loadSendToMcpTools(serverId: Long) {
        scope.launch {
            val caps = repository.observeCapabilities(serverId).first()
            val tools = caps
                .filter { it.kind == McpCapabilityKind.TOOL.name }
                .map(McpRepository::entityToTool)
            _state.update { current ->
                if (current.sendToMcpTargetServerId == serverId) {
                    current.copy(sendToMcpTools = tools)
                } else {
                    current
                }
            }
        }
    }

    fun dismissSendToMcp() {
        _state.update {
            it.copy(
                pendingSendToMcp = null,
                sendToMcpTargetServerId = null,
                sendToMcpTools = emptyList(),
            )
        }
    }

    fun openSendToMcpInRunner(server: McpServerEntity, tool: McpToolDefinition, prefilledArgsJson: String) {
        _state.update {
            it.copy(
                pendingSendToMcp = null,
                sendToMcpTargetServerId = null,
                sendToMcpTools = emptyList(),
                selectedServerId = server.id,
                activeTab = McpDetailTab.TOOLS,
                selectedToolName = tool.name,
                pendingToolPrefill = tool.name to prefilledArgsJson,
                lastOutput = null,
                connectionError = null,
            )
        }
        onNavigateToMcp()
    }

    fun runSendToMcpNow(server: McpServerEntity, tool: McpToolDefinition, prefilledArgsJson: String) {
        openSendToMcpInRunner(server, tool, prefilledArgsJson)
        requestToolInvocation(server, tool, prefilledArgsJson)
    }

    // --- Schema-Driven "Send Email via MCP" Composer (Sprint 8D) ---

    fun openEmailComposer(draft: McpEmailDraft = McpEmailDraft()) {
        val targetId = _state.value.selectedServerId ?: _state.value.servers.firstOrNull()?.id
        _state.update {
            it.copy(
                pendingEmailDraft = draft,
                emailTargetServerId = targetId,
                emailToolsForServer = emptyList(),
            )
        }
        if (targetId != null) {
            loadEmailTools(targetId)
        }
    }

    fun selectEmailServer(serverId: Long) {
        _state.update { it.copy(emailTargetServerId = serverId, emailToolsForServer = emptyList()) }
        loadEmailTools(serverId)
    }

    private fun loadEmailTools(serverId: Long) {
        scope.launch {
            val caps = repository.observeCapabilities(serverId).first()
            val tools = caps
                .filter { it.kind == McpCapabilityKind.TOOL.name }
                .map(McpRepository::entityToTool)
            val emailTools = McpEmailHelper.findEmailTools(tools)
            _state.update { current ->
                if (current.emailTargetServerId == serverId) {
                    current.copy(emailToolsForServer = emailTools)
                } else {
                    current
                }
            }
        }
    }

    fun dismissEmailComposer() {
        _state.update {
            it.copy(
                pendingEmailDraft = null,
                emailTargetServerId = null,
                emailToolsForServer = emptyList(),
            )
        }
    }

    fun sendEmailFromComposer(
        server: McpServerEntity,
        tool: McpToolDefinition,
        argsJson: String,
    ) {
        _state.update {
            it.copy(
                pendingEmailDraft = null,
                emailTargetServerId = null,
                emailToolsForServer = emptyList(),
                selectedServerId = server.id,
                activeTab = McpDetailTab.TOOLS,
                selectedToolName = tool.name,
                pendingToolPrefill = tool.name to argsJson,
                lastOutput = null,
                connectionError = null,
            )
        }
        onNavigateToMcp()
        // Always delegate to requestToolInvocation so VIEWER RBAC and Safe Mode cannot be bypassed.
        requestToolInvocation(server, tool, argsJson)
    }

    fun saveEmailTemplatePreset(
        server: McpServerEntity,
        tool: McpToolDefinition,
        title: String,
        argsJson: String,
        pinToHub: Boolean,
    ) {
        saveToolPreset(server, tool, title, argsJson, pinToHub)
    }

    fun connectAndDiscover(server: McpServerEntity) {
        activeRequestJob?.cancel()
        activeRequestJob = scope.launch {
            val startMs = System.currentTimeMillis()
            _state.update {
                it.copy(
                    isConnecting = true,
                    isRefreshing = true,
                    connectionError = null,
                    pendingOAuthPrompt = null,
                )
            }
            try {
                closeTransport(server.id)
                val transport = createTransport(server)
                val info = transport.initialize()
                val latencyMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
                activeTransports[server.id] = transport
                repository.updateServerStatus(server.id, McpServerStatus.CONNECTED, latencyMs, info)
                _state.update { it.copy(connectedServerIds = it.connectedServerIds + server.id) }

                val tools = if (info.supportsTools) {
                    runCatching { transport.listTools() }.getOrDefault(emptyList())
                } else {
                    emptyList()
                }
                val resources = if (info.supportsResources) {
                    runCatching { transport.listResources() }.getOrDefault(emptyList())
                } else {
                    emptyList()
                }
                val prompts = if (info.supportsPrompts) {
                    runCatching { transport.listPrompts() }.getOrDefault(emptyList())
                } else {
                    emptyList()
                }
                repository.cacheTools(server.id, tools)
                repository.cacheResources(server.id, resources)
                repository.cachePrompts(server.id, prompts)
                repository.recordActivity(
                    server = server,
                    kind = McpActivityKind.CONNECT,
                    targetName = info.name,
                    status = McpActivityStatus.SUCCESS,
                    durationMs = latencyMs,
                    payloadSizeBytes = 0L,
                    summaryOrJson = "Connected (${info.protocolVersion}) • ${tools.size} tools, ${resources.size} resources, ${prompts.size} prompts",
                )
                _state.update {
                    it.copy(
                        isConnecting = false,
                        isRefreshing = false,
                        selectedToolName = it.selectedToolName ?: tools.firstOrNull()?.name,
                    )
                }
                val expiry = McpJsonRpcCodec.evaluateTokenExpiry(info.tokenExpiresAtIso)
                val notice = when (expiry?.level) {
                    McpTokenExpiryLevel.EXPIRED -> "Connected to ${server.name}, but token appears expired."
                    McpTokenExpiryLevel.EXPIRING_SOON -> "Connected to ${server.name} (${expiry.label})"
                    else -> "Connected to ${server.name} (${latencyMs} ms)"
                }
                onNotify(notice)
            } catch (ce: CancellationException) {
                throw ce
            } catch (ex: Exception) {
                handleTransportError(server, McpActivityKind.CONNECT, server.name, System.currentTimeMillis() - startMs, ex) {
                    connectAndDiscover(server)
                }
            } finally {
                _state.update { it.copy(isConnecting = false, isRefreshing = false) }
            }
        }
    }

    fun disconnectServer(server: McpServerEntity) {
        closeTransport(server.id)
        scope.launch {
            repository.updateServerStatus(server.id, McpServerStatus.IDLE, null, null)
        }
        onNotify("Disconnected from ${server.name}")
    }

    fun disconnectAll() {
        val ids = activeTransports.keys.toList()
        ids.forEach { closeTransport(it) }
    }

    fun cancelActiveRequest() {
        activeRequestJob?.cancel()
        activeRequestJob = null
        _state.update {
            it.copy(
                isConnecting = false,
                isRefreshing = false,
                isRunningRequest = false,
                activeRequestLabel = "",
            )
        }
        onNotify("Cancelled MCP request.")
    }

    fun requestToolInvocation(server: McpServerEntity, tool: McpToolDefinition, argumentsJson: String) {
        val denial = repository.toolInvocationDenialReason(tool.risk)
        if (denial != null) {
            scope.launch {
                repository.recordActivity(
                    server = server,
                    kind = McpActivityKind.TOOL_CALL,
                    targetName = tool.name,
                    status = McpActivityStatus.DENIED,
                    durationMs = 0L,
                    payloadSizeBytes = argumentsJson.length.toLong(),
                    summaryOrJson = denial,
                )
            }
            onNotify(denial)
            return
        }

        if (server.safeModeEnabled && tool.risk.isMutating) {
            val activeSession = sessionManager.activeSession.value
            val preview = McpUrlAndSecurityValidator.prettyRedactedJsonForPreview(argumentsJson)
            _state.update {
                it.copy(
                    pendingSafeModeConfirm = McpSafeModeConfirmRequest(
                        server = server,
                        tool = tool,
                        rawArgumentsJson = argumentsJson,
                        prettyRedactedArgs = preview,
                        workspaceName = activeSession.activeWorkspace?.name ?: "Personal",
                        userName = activeSession.activeUser?.displayName ?: "Default Operator",
                    ),
                )
            }
            return
        }

        executeToolInvocation(server, tool, argumentsJson)
    }

    fun confirmSafeModeInvocation() {
        val req = _state.value.pendingSafeModeConfirm ?: return
        _state.update { it.copy(pendingSafeModeConfirm = null) }
        executeToolInvocation(req.server, req.tool, req.rawArgumentsJson)
    }

    fun runDryRunFromSafeMode() {
        val req = _state.value.pendingSafeModeConfirm ?: return
        _state.update { it.copy(pendingSafeModeConfirm = null) }
        val previewArgs = McpSchemaFormModel.injectDryRunFlag(req.rawArgumentsJson, enabled = true)
        executeToolInvocation(req.server, req.tool, previewArgs)
    }

    fun dismissSafeModeConfirm() {
        _state.update { it.copy(pendingSafeModeConfirm = null) }
    }

    /**
     * Reusable direct tool invocation for companion mini-apps (e.g., PapiHost Hub).
     * Reuses the active transport pool, enforces VIEWER RBAC, and records redacted logs.
     */
    suspend fun invokeToolDirect(
        server: McpServerEntity,
        toolName: String,
        argumentsJson: String,
        isMutating: Boolean = false,
    ): McpRepoResult<com.example.data.mcp.McpToolCallResult> {
        val risk = if (isMutating) {
            com.example.data.mcp.McpToolRisk.MUTATING
        } else {
            com.example.data.mcp.McpToolRisk.READ_ONLY
        }
        val denial = repository.toolInvocationDenialReason(risk)
        if (denial != null) {
            repository.recordActivity(
                server = server,
                kind = McpActivityKind.TOOL_CALL,
                targetName = toolName,
                status = McpActivityStatus.DENIED,
                durationMs = 0L,
                payloadSizeBytes = argumentsJson.length.toLong(),
                summaryOrJson = denial,
            )
            return McpRepoResult.Denied(denial)
        }
        val startMs = System.currentTimeMillis()
        return try {
            val transport = getOrCreateConnectedTransport(server)
            val result = transport.callTool(toolName, argumentsJson)
            val durationMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
            repository.recordActivity(
                server = server,
                kind = McpActivityKind.TOOL_CALL,
                targetName = toolName,
                status = if (result.isError) McpActivityStatus.FAILED else McpActivityStatus.SUCCESS,
                durationMs = durationMs,
                payloadSizeBytes = result.rawJson.toByteArray(StandardCharsets.UTF_8).size.toLong(),
                summaryOrJson = "Args: ${McpUrlAndSecurityValidator.redactJsonForLog(argumentsJson, 220)}",
            )
            if (result.isError) {
                McpRepoResult.Error(result.combinedText().ifBlank { "$toolName returned an error." })
            } else {
                McpRepoResult.Success(result)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (ex: Exception) {
            val safeMsg = McpUrlAndSecurityValidator.redactSensitiveText(ex.message ?: "$toolName failed.")
            repository.recordActivity(
                server = server,
                kind = McpActivityKind.TOOL_CALL,
                targetName = toolName,
                status = McpActivityStatus.FAILED,
                durationMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L),
                payloadSizeBytes = 0L,
                summaryOrJson = safeMsg,
            )
            McpRepoResult.Error(safeMsg)
        }
    }

    /**
     * Reusable direct resource read for companion mini-apps (e.g., reading `mcp://health`
     * to check `tools_schema_hash`). Reuses active transport, RBAC, and redacted logging.
     */
    suspend fun readResourceDirect(
        server: McpServerEntity,
        uri: String,
    ): McpRepoResult<List<com.example.data.mcp.McpResourceContent>> {
        val denial = repository.toolInvocationDenialReason(com.example.data.mcp.McpToolRisk.READ_ONLY)
        if (denial != null) {
            return McpRepoResult.Denied(denial)
        }
        val startMs = System.currentTimeMillis()
        return try {
            val transport = getOrCreateConnectedTransport(server)
            val contents = transport.readResource(uri)
            val durationMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
            val totalBytes = contents.sumOf { (it.text?.toByteArray(StandardCharsets.UTF_8)?.size ?: 0).toLong() }
            repository.recordActivity(
                server = server,
                kind = McpActivityKind.RESOURCE_READ,
                targetName = uri,
                status = McpActivityStatus.SUCCESS,
                durationMs = durationMs,
                payloadSizeBytes = totalBytes,
                summaryOrJson = "Read ${contents.size} item(s)",
            )
            McpRepoResult.Success(contents)
        } catch (ce: CancellationException) {
            throw ce
        } catch (ex: Exception) {
            val safeMsg = McpUrlAndSecurityValidator.redactSensitiveText(ex.message ?: "Failed to read $uri.")
            repository.recordActivity(
                server = server,
                kind = McpActivityKind.RESOURCE_READ,
                targetName = uri,
                status = McpActivityStatus.FAILED,
                durationMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L),
                payloadSizeBytes = 0L,
                summaryOrJson = safeMsg,
            )
            McpRepoResult.Error(safeMsg)
        }
    }

    private fun executeToolInvocation(server: McpServerEntity, tool: McpToolDefinition, argumentsJson: String) {
        activeRequestJob?.cancel()
        activeRequestJob = scope.launch {
            val startMs = System.currentTimeMillis()
            _state.update {
                it.copy(
                    isRunningRequest = true,
                    activeRequestLabel = "Running ${tool.name}…",
                    connectionError = null,
                )
            }
            try {
                val transport = getOrCreateConnectedTransport(server)
                val result = transport.callTool(tool.name, argumentsJson)
                val durationMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
                val output = _state.value.formatToolResult(tool.name, result, durationMs)
                repository.recordActivity(
                    server = server,
                    kind = McpActivityKind.TOOL_CALL,
                    targetName = tool.name,
                    status = if (result.isError) McpActivityStatus.FAILED else McpActivityStatus.SUCCESS,
                    durationMs = durationMs,
                    payloadSizeBytes = result.rawJson.toByteArray(StandardCharsets.UTF_8).size.toLong(),
                    summaryOrJson = "Args: ${McpUrlAndSecurityValidator.redactJsonForLog(argumentsJson, 220)}",
                )
                _state.update { it.copy(lastOutput = output) }
            } catch (ce: CancellationException) {
                repository.recordActivity(
                    server = server,
                    kind = McpActivityKind.TOOL_CALL,
                    targetName = tool.name,
                    status = McpActivityStatus.CANCELLED,
                    durationMs = System.currentTimeMillis() - startMs,
                    payloadSizeBytes = 0L,
                    summaryOrJson = "Cancelled by user",
                )
                throw ce
            } catch (ex: Exception) {
                handleTransportError(server, McpActivityKind.TOOL_CALL, tool.name, System.currentTimeMillis() - startMs, ex) {
                    executeToolInvocation(server, tool, argumentsJson)
                }
            } finally {
                _state.update { it.copy(isRunningRequest = false, activeRequestLabel = "") }
            }
        }
    }

    fun readResource(server: McpServerEntity, uri: String) {
        activeRequestJob?.cancel()
        activeRequestJob = scope.launch {
            val startMs = System.currentTimeMillis()
            _state.update {
                it.copy(
                    isRunningRequest = true,
                    activeRequestLabel = "Reading resource…",
                    selectedResourceUri = uri,
                    connectionError = null,
                )
            }
            try {
                val transport = getOrCreateConnectedTransport(server)
                val contents = transport.readResource(uri)
                val durationMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
                val output = _state.value.formatResourceContents(uri, contents, durationMs)
                repository.recordActivity(
                    server = server,
                    kind = McpActivityKind.RESOURCE_READ,
                    targetName = uri,
                    status = McpActivityStatus.SUCCESS,
                    durationMs = durationMs,
                    payloadSizeBytes = output.text.toByteArray(StandardCharsets.UTF_8).size.toLong(),
                    summaryOrJson = "Read ${contents.size} item(s)",
                )
                _state.update { it.copy(lastOutput = output) }
            } catch (ce: CancellationException) {
                throw ce
            } catch (ex: Exception) {
                handleTransportError(server, McpActivityKind.RESOURCE_READ, uri, System.currentTimeMillis() - startMs, ex) {
                    readResource(server, uri)
                }
            } finally {
                _state.update { it.copy(isRunningRequest = false, activeRequestLabel = "") }
            }
        }
    }

    fun fetchPrompt(server: McpServerEntity, promptName: String, arguments: Map<String, String>) {
        activeRequestJob?.cancel()
        activeRequestJob = scope.launch {
            val startMs = System.currentTimeMillis()
            _state.update {
                it.copy(
                    isRunningRequest = true,
                    activeRequestLabel = "Fetching prompt $promptName…",
                    selectedPromptName = promptName,
                    connectionError = null,
                )
            }
            try {
                val transport = getOrCreateConnectedTransport(server)
                val result = transport.getPrompt(promptName, arguments)
                val durationMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
                val output = _state.value.formatPromptResult(promptName, result, durationMs)
                repository.recordActivity(
                    server = server,
                    kind = McpActivityKind.PROMPT_GET,
                    targetName = promptName,
                    status = McpActivityStatus.SUCCESS,
                    durationMs = durationMs,
                    payloadSizeBytes = output.text.toByteArray(StandardCharsets.UTF_8).size.toLong(),
                    summaryOrJson = "Loaded ${result.messages.size} message(s)",
                )
                _state.update { it.copy(lastOutput = output) }
            } catch (ce: CancellationException) {
                throw ce
            } catch (ex: Exception) {
                handleTransportError(server, McpActivityKind.PROMPT_GET, promptName, System.currentTimeMillis() - startMs, ex) {
                    fetchPrompt(server, promptName, arguments)
                }
            } finally {
                _state.update { it.copy(isRunningRequest = false, activeRequestLabel = "") }
            }
        }
    }

    fun saveOutputToWorkspace(output: McpOutputPayload, openInTextStudio: Boolean = false) {
        val server = _state.value.selectedServer ?: return
        scope.launch {
            when (
                val result = repository.saveOutputToWorkspace(
                    suggestedFileName = output.suggestedFileName,
                    contentBytes = output.text.toByteArray(StandardCharsets.UTF_8),
                    mimeType = output.mimeType,
                    sourceServerName = server.name,
                    targetLabel = output.targetLabel,
                )
            ) {
                is McpRepoResult.Success -> {
                    onHandoffLogged("MCP_SERVERS", "FILES", "Saved MCP output", result.value.name)
                    if (openInTextStudio) {
                        onOpenArtifactInTextStudio(result.value)
                    } else {
                        onNotify("Saved ${result.value.name} to /${result.value.folderName}")
                    }
                }
                is McpRepoResult.Denied -> onNotify(result.reason)
                is McpRepoResult.Error -> onNotify(result.message)
            }
        }
    }

    fun clearActivityLogs() {
        scope.launch {
            repository.clearWorkspaceLogs()
            onNotify("Cleared MCP activity logs.")
        }
    }

    // --- TOFU Host Key Prompt Handling ---

    fun acceptTofuPromptAndRetry() {
        val prompt = _state.value.pendingTofuPrompt ?: return
        val retry = pendingTofuRetry
        pendingTofuRetry = null
        scope.launch {
            remoteRepository.pinHostKey(prompt.incoming)
            _state.update { it.copy(pendingTofuPrompt = null) }
            onNotify("Pinned SSH host key for ${prompt.incoming.hostPortKey}.")
            retry?.invoke()
        }
    }

    fun dismissTofuPrompt() {
        pendingTofuRetry = null
        _state.update { it.copy(pendingTofuPrompt = null) }
    }

    // --- OAuth 2.1 PKCE S256 Sign-In Flow ---

    fun dismissOAuthPrompt() {
        _state.update { it.copy(pendingOAuthPrompt = null) }
    }

    fun startOAuthSignIn(server: McpServerEntity, clientIdInput: String) {
        val clientId = clientIdInput.trim().ifBlank { "mobant-android" }
        val prompt = _state.value.pendingOAuthPrompt
        scope.launch {
            _state.update {
                it.copy(
                    pendingOAuthPrompt = McpOAuthPromptState(
                        server = server,
                        resourceMetadataUrl = prompt?.resourceMetadataUrl,
                        wwwAuthenticateHeader = prompt?.wwwAuthenticateHeader,
                        isInProgress = true,
                    ),
                )
            }
            try {
                val baseUri = java.net.URI(server.endpointUrl)
                val origin = "${baseUri.scheme}://${baseUri.authority}"
                val protectedUrl = prompt?.resourceMetadataUrl
                    ?: "$origin/.well-known/oauth-protected-resource"
                val protectedRaw = McpOAuthPkceHelper.fetchMetadataJson(
                    client = oauthHttpClient,
                    url = protectedUrl,
                    allowCleartextHttp = server.allowCleartextHttp,
                )
                val protectedMeta = McpOAuthPkceHelper.parseProtectedResourceMetadata(protectedRaw)
                val authServerIssuer = protectedMeta?.authorizationServers?.firstOrNull() ?: origin
                val authMetaUrl = "${authServerIssuer.trimEnd('/')}/.well-known/oauth-authorization-server"
                val authMetaRaw = McpOAuthPkceHelper.fetchMetadataJson(
                    client = oauthHttpClient,
                    url = authMetaUrl,
                    allowCleartextHttp = server.allowCleartextHttp,
                )
                val authMeta = McpOAuthPkceHelper.parseAuthorizationServerMetadata(authMetaRaw)
                    ?: throw McpTransportException.ProtocolError(null, "Authorization server metadata is invalid.")

                val pkce = McpOAuthPkceHelper.generatePkcePair()
                val csrfState = McpOAuthPkceHelper.generateState()
                val canonicalResource = protectedMeta?.resource?.ifBlank { server.endpointUrl } ?: server.endpointUrl
                val authUrl = McpOAuthPkceHelper.buildAuthorizationUrl(
                    metadata = authMeta,
                    clientId = clientId,
                    redirectUri = OAUTH_REDIRECT_URI,
                    pkce = pkce,
                    state = csrfState,
                    canonicalResourceUrl = canonicalResource,
                    scopes = protectedMeta?.scopesSupported.orEmpty(),
                )
                pendingOAuthSession = PendingOAuthSession(
                    server = server,
                    clientId = clientId,
                    tokenEndpoint = authMeta.tokenEndpoint,
                    pkce = pkce,
                    state = csrfState,
                    canonicalResourceUrl = canonicalResource,
                )
                val launched = McpOAuthPkceHelper.openAuthorizationInBrowser(context, authUrl)
                if (!launched) {
                    pendingOAuthSession = null
                    _state.update { it.copy(pendingOAuthPrompt = null) }
                    onNotify("No browser app available to open OAuth sign-in.")
                }
            } catch (ex: Exception) {
                pendingOAuthSession = null
                _state.update {
                    it.copy(
                        pendingOAuthPrompt = null,
                        connectionError = McpUrlAndSecurityValidator.redactSensitiveText(
                            ex.message ?: "OAuth discovery failed.",
                        ),
                    )
                }
                onNotify(ex.message ?: "OAuth sign-in failed.")
            }
        }
    }

    /**
     * Handles `mobant://oauth/callback` redirect intents delivered to `MainActivity`.
     * Returns `true` if the intent was an MCP OAuth callback.
     */
    fun handleOAuthRedirect(intent: Intent?): Boolean {
        val data = intent?.data ?: return false
        if (data.scheme != "mobant" || data.host != "oauth" || data.path?.startsWith("/callback") != true) {
            return false
        }
        val active = pendingOAuthSession ?: run {
            onNotify("Ignored unexpected OAuth redirect.")
            return true
        }
        pendingOAuthSession = null

        val result = McpOAuthPkceHelper.parseRedirectCallback(data.toString(), expectedState = active.state)
        val code = result.code
        if (result.error != null || code.isNullOrBlank()) {
            _state.update {
                it.copy(
                    pendingOAuthPrompt = null,
                    connectionError = result.errorDescription ?: result.error ?: "OAuth sign-in denied.",
                )
            }
            onNotify(result.errorDescription ?: result.error ?: "OAuth sign-in failed.")
            return true
        }

        scope.launch {
            try {
                val tokenResult = McpOAuthPkceHelper.exchangeCodeForTokens(
                    client = oauthHttpClient,
                    tokenEndpoint = active.tokenEndpoint,
                    clientId = active.clientId,
                    redirectUri = OAUTH_REDIRECT_URI,
                    authorizationCode = code,
                    codeVerifier = active.pkce.codeVerifier,
                    canonicalResourceUrl = active.canonicalResourceUrl,
                    allowCleartextHttp = active.server.allowCleartextHttp,
                )
                val updatedAlias = repository.saveOAuthTokens(
                    server = active.server,
                    accessToken = tokenResult.accessToken,
                    refreshToken = tokenResult.refreshToken,
                )
                val updatedDraft = McpServerConfigDraft(
                    id = active.server.id,
                    name = active.server.name,
                    isPersonalGlobal = active.server.workspaceId == null,
                    transportType = McpTransportType.fromStored(active.server.transportType),
                    endpointUrl = active.server.endpointUrl,
                    allowCleartextHttp = active.server.allowCleartextHttp,
                    linkedRemoteServerId = active.server.linkedRemoteServerId,
                    stdioCommand = active.server.stdioCommand,
                    stdioArgs = McpJsonRpcCodec.parseSshArgs(active.server.stdioArgsJson),
                    authMode = McpAuthMode.OAUTH_PKCE,
                    bearerTokenInput = null,
                    customHeaders = McpJsonRpcCodec.parseCustomHeaders(active.server.customHeadersJson),
                    safeModeEnabled = active.server.safeModeEnabled,
                    timeoutSeconds = active.server.timeoutSeconds,
                )
                repository.saveServer(updatedDraft)
                _state.update { it.copy(pendingOAuthPrompt = null) }
                onNotify("OAuth token saved securely for ${active.server.name}.")
                connectAndDiscover(active.server.copy(secretKeyAlias = updatedAlias, authMode = McpAuthMode.OAUTH_PKCE.name))
            } catch (ex: Exception) {
                _state.update {
                    it.copy(
                        pendingOAuthPrompt = null,
                        connectionError = McpUrlAndSecurityValidator.redactSensitiveText(
                            ex.message ?: "OAuth token exchange failed.",
                        ),
                    )
                }
                onNotify(ex.message ?: "OAuth token exchange failed.")
            }
        }
        return true
    }

    // --- Transport Factory & Helpers ---

    private suspend fun getOrCreateConnectedTransport(server: McpServerEntity): McpTransport {
        activeTransports[server.id]?.let { return it }
        val transport = createTransport(server)
        val info = transport.initialize()
        activeTransports[server.id] = transport
        repository.updateServerStatus(server.id, McpServerStatus.CONNECTED, null, info)
        _state.update { it.copy(connectedServerIds = it.connectedServerIds + server.id) }
        return transport
    }

    private suspend fun createTransport(server: McpServerEntity): McpTransport {
        return when (McpTransportType.fromStored(server.transportType)) {
            McpTransportType.STREAMABLE_HTTP -> {
                StreamableHttpMcpTransport(
                    endpointUrl = server.endpointUrl,
                    allowCleartextHttp = server.allowCleartextHttp,
                    customHeaders = McpJsonRpcCodec.parseCustomHeaders(server.customHeadersJson),
                    bearerTokenProvider = { repository.getBearerToken(server) },
                    timeoutSeconds = server.timeoutSeconds,
                    onRateLimitUpdated = { status ->
                        _state.update { current ->
                            current.copy(
                                rateLimitsByServerId = current.rateLimitsByServerId + (server.id to status),
                            )
                        }
                    },
                )
            }
            McpTransportType.SSH_STDIO -> {
                val remoteId = server.linkedRemoteServerId
                    ?: throw McpTransportException.NetworkError("No SSH Remote Server linked.")
                val remoteServer = _state.value.remoteSshServers.firstOrNull { it.id == remoteId }
                    ?: throw McpTransportException.NetworkError("Linked SSH Remote Server not found in this workspace.")
                val secret = if (remoteServer.secretKeyAlias.isNotBlank()) {
                    remoteRepository.getSecret(remoteServer.secretKeyAlias) ?: RemoteSecretPayload()
                } else {
                    RemoteSecretPayload()
                }
                val pinned = remoteRepository.getHostKey(remoteServer.host, remoteServer.sshPort)
                SshStdioMcpTransport(
                    remoteServer = remoteServer,
                    secret = secret,
                    pinnedHostKey = pinned,
                    executable = server.stdioCommand,
                    args = McpJsonRpcCodec.parseSshArgs(server.stdioArgsJson),
                    timeoutSeconds = server.timeoutSeconds,
                )
            }
        }
    }

    private fun closeTransport(serverId: Long) {
        activeTransports.remove(serverId)?.let { transport ->
            runCatching { transport.close() }
        }
        _state.update { it.copy(connectedServerIds = it.connectedServerIds - serverId) }
    }

    private suspend fun handleTransportError(
        server: McpServerEntity,
        kind: McpActivityKind,
        targetName: String,
        durationMs: Long,
        ex: Exception,
        retryAction: () -> Unit,
    ) {
        when (ex) {
            is McpTransportException.HostKeyVerificationRequired -> {
                pendingTofuRetry = retryAction
                _state.update { it.copy(pendingTofuPrompt = ex.prompt) }
                repository.recordActivity(
                    server, kind, targetName, McpActivityStatus.DENIED, durationMs, 0L,
                    "SSH host key verification required for ${ex.prompt.incoming.hostPortKey}",
                )
            }
            is McpTransportException.AuthRequired -> {
                repository.updateServerStatus(server.id, McpServerStatus.AUTH_REQUIRED, null, null)
                _state.update {
                    it.copy(
                        pendingOAuthPrompt = McpOAuthPromptState(
                            server = server,
                            resourceMetadataUrl = ex.resourceMetadataUrl,
                            wwwAuthenticateHeader = ex.wwwAuthenticateHeader,
                        ),
                        connectionError = ex.message,
                    )
                }
                repository.recordActivity(
                    server, kind, targetName, McpActivityStatus.FAILED, durationMs, 0L,
                    "HTTP 401 — authentication required",
                )
            }
            else -> {
                val safeMsg = McpUrlAndSecurityValidator.redactSensitiveText(
                    ex.message ?: "MCP operation failed.",
                )
                if (kind == McpActivityKind.CONNECT) {
                    repository.updateServerStatus(server.id, McpServerStatus.FAILED, null, null)
                    closeTransport(server.id)
                }
                _state.update { it.copy(connectionError = safeMsg) }
                repository.recordActivity(
                    server, kind, targetName, McpActivityStatus.FAILED, durationMs, 0L,
                    safeMsg,
                )
                onNotify(safeMsg)
            }
        }
    }

    companion object {
        const val OAUTH_REDIRECT_URI = "mobant://oauth/callback"
    }
}
