package com.example.ui.papihost

import com.example.core.miniapp.MiniAppController
import com.example.core.session.SessionManager
import com.example.data.local.McpServerEntity
import com.example.data.local.WorkspaceArtifactEntity
import com.example.data.mcp.McpCapabilityKind
import com.example.data.mcp.McpJsonRpcCodec
import com.example.data.papihost.PapiHostActiveShare
import com.example.data.papihost.PapiHostCollabParsers
import com.example.data.papihost.PapiHostFeatureItem
import com.example.data.papihost.PapiHostHandoffThread
import com.example.data.papihost.PapiHostHubTab
import com.example.data.papihost.PapiHostKbStandard
import com.example.data.papihost.PapiHostParsers
import com.example.data.papihost.PapiHostSchemaDriftState
import com.example.data.repository.McpRepoResult
import com.example.data.repository.McpRepository
import com.example.data.sync.SyncPlanItem
import com.example.ui.mcp.McpServersController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Companion controller for the dedicated PapiHost Hub mini-app (`applh.com/mcp` & peers).
 * Delegates transport, auth tokens, RBAC, Safe Mode confirmations, and redacted logs to
 * [McpServersController] and [McpRepository], and sync/sharing flows to [PapiHostSyncDelegate].
 */
class PapiHostHubController(
    private val scope: CoroutineScope,
    private val mcpServersController: McpServersController,
    private val mcpRepository: McpRepository,
    private val sessionManager: SessionManager,
    artifactsProvider: () -> List<WorkspaceArtifactEntity>,
    private val onNotify: (String) -> Unit,
    private val onOpenArtifactInTextStudio: (WorkspaceArtifactEntity) -> Unit,
    private val onOpenUrlInBrowser: (String) -> Unit,
    private val onShareLinkViaEmail: (fileName: String, url: String, ttlSeconds: Int) -> Unit,
    private val onNavigateToMcp: () -> Unit,
    lockedRelativePathsProvider: () -> Set<String> = { emptySet() },
) : MiniAppController<PapiHostHubUiState> {

    private val _state = MutableStateFlow(PapiHostHubUiState())
    val state: StateFlow<PapiHostHubUiState> = _state.asStateFlow()
    override val uiState: StateFlow<PapiHostHubUiState> get() = state

    private val syncDelegate = PapiHostSyncDelegate(
        scope = scope,
        state = _state,
        mcpServersController = mcpServersController,
        mcpRepository = mcpRepository,
        sessionManager = sessionManager,
        artifactsProvider = artifactsProvider,
        lockedRelativePathsProvider = lockedRelativePathsProvider,
        onNotify = onNotify,
    )

    init {
        scope.launch {
            mcpServersController.state.collect { mcpState ->
                val detected = mutableListOf<McpServerEntity>()
                for (server in mcpState.servers) {
                    val caps = withContext(Dispatchers.IO) {
                        mcpRepository.observeCapabilities(server.id).first()
                    }
                    val toolNames = caps
                        .filter { it.kind == McpCapabilityKind.TOOL.name }
                        .map { it.name }
                    val looksLikePapiHost = PapiHostParsers.isPapiHostToolSet(toolNames) ||
                        server.endpointUrl.contains("applh.com", ignoreCase = true) ||
                        server.serverInfoJson.contains("papihost", ignoreCase = true)
                    if (looksLikePapiHost) detected.add(server)
                }
                val selected = _state.value.selectedServerId
                val resolvedId = if (detected.any { it.id == selected }) selected else detected.firstOrNull()?.id
                _state.update { current ->
                    current.copy(
                        compatibleServers = detected,
                        selectedServerId = resolvedId,
                        rateLimit = resolvedId?.let { mcpState.rateLimitsByServerId[it] },
                    )
                }
            }
        }
        syncDelegate.reloadLocalState()
    }

    fun selectTab(tab: PapiHostHubTab) {
        _state.update { it.copy(activeTab = tab) }
        if (tab == PapiHostHubTab.COLLAB && _state.value.projects.isEmpty() && _state.value.handoffs.isEmpty()) {
            refreshCollaboration()
        }
        if (tab == PapiHostHubTab.STANDARDS && _state.value.standards.isEmpty()) refreshStandards()
        if (tab == PapiHostHubTab.ROADMAP && _state.value.features.isEmpty()) refreshFeatures()
        if (tab == PapiHostHubTab.SYNC) {
            if (_state.value.syncPlan.isEmpty()) syncDelegate.reloadLocalState()
            syncDelegate.refreshActiveShares()
        }
    }

    fun selectServer(server: McpServerEntity) {
        _state.update {
            it.copy(
                selectedServerId = server.id,
                whoAmI = null,
                digest = null,
                adoption = null,
                schemaDrift = null,
                schemaChangelog = null,
                projects = emptyList(),
                handoffs = emptyList(),
                selectedHandoff = null,
                inbox = null,
                standards = emptyList(),
                features = emptyList(),
                selectedStandard = null,
                selectedFeature = null,
                errorMessage = null,
            )
        }
        refreshOverview()
    }

    fun openMcpServers() = onNavigateToMcp()
    fun updateStandardsQuery(q: String) = _state.update { it.copy(standardsQuery = q) }
    fun updateStandardsTrustFilter(filter: String) = _state.update { it.copy(standardsTrustFilter = filter) }
    fun clearSelectedStandard() = _state.update { it.copy(selectedStandard = null) }
    fun updateFeaturesQuery(q: String) = _state.update { it.copy(featuresQuery = q) }
    fun updateFeaturesStatusFilter(filter: String) = _state.update { it.copy(featuresStatusFilter = filter) }
    fun selectFeature(item: PapiHostFeatureItem?) = _state.update { it.copy(selectedFeature = item) }
    fun clearSelectedHandoff() = _state.update { it.copy(selectedHandoff = null) }
    fun updateShareTtlSeconds(ttlSeconds: Int) = _state.update { it.copy(selectedShareTtlSeconds = ttlSeconds.coerceIn(30, 86400)) }
    fun dismissShareLink() = _state.update { it.copy(pendingShareLink = null) }
    fun dismissUploadConfirm() = _state.update { it.copy(pendingUploadConfirm = null, pendingUploadHasPotentialSecrets = false) }
    fun dismissOffloadConfirm() = _state.update { it.copy(pendingOffloadConfirm = null) }
    fun dismissRevokeShare() = _state.update { it.copy(pendingRevokeShare = null) }
    fun openUrlInBrowser(url: String) = onOpenUrlInBrowser(url)
    fun shareLinkViaEmail(state: PapiHostShareLinkState) = onShareLinkViaEmail(state.fileName, state.url, state.ttlSeconds)

    fun refreshOverview() {
        val server = _state.value.selectedServer ?: return
        scope.launch {
            _state.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                val whoRes = mcpServersController.invokeToolDirect(server, PapiHostParsers.TOOL_WHOAMI, "{}")
                val who = (whoRes as? McpRepoResult.Success)?.value?.combinedText()?.let(PapiHostParsers::parseWhoAmI)

                val digestWithProjectRes = mcpServersController.invokeToolDirect(
                    server,
                    PapiHostParsers.TOOL_HUB_DIGEST,
                    McpJsonRpcCodec.toJson(mapOf("for_project" to PapiHostCollabParsers.PROJECT_NAME_MOBANT)),
                )
                val digestRes = if (digestWithProjectRes is McpRepoResult.Error) {
                    mcpServersController.invokeToolDirect(server, PapiHostParsers.TOOL_HUB_DIGEST, "{}")
                } else {
                    digestWithProjectRes
                }
                val digest = (digestRes as? McpRepoResult.Success)?.value?.combinedText()?.let(PapiHostParsers::parseHubDigest)

                val adoptRes = mcpServersController.invokeToolDirect(
                    server,
                    PapiHostParsers.TOOL_KB_ADOPTION_STATUS,
                    McpJsonRpcCodec.toJson(mapOf("project_name" to PapiHostCollabParsers.PROJECT_NAME_MOBANT)),
                )
                val adoption = (adoptRes as? McpRepoResult.Success)?.value?.combinedText()?.let(PapiHostParsers::parseAdoptionStatus)

                val remoteSchemaHash = digest?.toolsSchemaHash ?: fetchHealthSchemaHash(server)
                val schemaDrift = remoteSchemaHash?.let { evaluateAndPersistSchemaHash(server, it) }
                val changelog = if (schemaDrift?.isDrifted == true) {
                    fetchSchemaChangelog(server, schemaDrift.cachedHash)
                } else {
                    null
                }

                val firstError = listOf(whoRes, digestRes)
                    .filterIsInstance<McpRepoResult.Error>()
                    .firstOrNull()
                    ?.message

                _state.update {
                    it.copy(
                        whoAmI = who ?: it.whoAmI,
                        digest = digest ?: it.digest,
                        adoption = adoption ?: it.adoption,
                        inbox = digest?.projectInbox ?: it.inbox,
                        schemaDrift = schemaDrift ?: it.schemaDrift,
                        schemaChangelog = changelog ?: it.schemaChangelog,
                        errorMessage = firstError,
                    )
                }
            } finally {
                _state.update { it.copy(isLoading = false) }
            }
        }
    }

    fun loadSchemaChangelog() {
        val server = _state.value.selectedServer ?: return
        val sinceHash = _state.value.schemaDrift?.cachedHash?.takeIf(String::isNotBlank)
        scope.launch {
            _state.update { it.copy(isLoading = true) }
            val changelog = fetchSchemaChangelog(server, sinceHash)
            if (changelog != null) {
                _state.update { it.copy(schemaChangelog = changelog, isLoading = false) }
            } else {
                _state.update { it.copy(isLoading = false) }
                onNotify("Schema changelog unavailable on this server version.")
            }
        }
    }

    fun refreshCollaboration() {
        val server = _state.value.selectedServer ?: return
        scope.launch {
            _state.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                val inboxRes = mcpServersController.invokeToolDirect(
                    server,
                    PapiHostCollabParsers.TOOL_INBOX_LIST,
                    McpJsonRpcCodec.toJson(mapOf("project_name" to PapiHostCollabParsers.PROJECT_NAME_MOBANT, "unread_only" to false, "limit" to 25)),
                )
                val inbox = (inboxRes as? McpRepoResult.Success)?.value?.combinedText()?.let(PapiHostCollabParsers::parseInbox)

                val projRes = mcpServersController.invokeToolDirect(
                    server,
                    PapiHostCollabParsers.TOOL_PROJECT_LIST,
                    McpJsonRpcCodec.toJson(mapOf("limit" to 50)),
                )
                val projects = (projRes as? McpRepoResult.Success)?.value?.combinedText()?.let(PapiHostCollabParsers::parseProjectList)

                val handoffRes = mcpServersController.invokeToolDirect(
                    server,
                    PapiHostCollabParsers.TOOL_HANDOFF_LIST,
                    McpJsonRpcCodec.toJson(mapOf("limit" to 50)),
                )
                val handoffs = (handoffRes as? McpRepoResult.Success)?.value?.combinedText()?.let(PapiHostCollabParsers::parseHandoffList)

                _state.update {
                    it.copy(
                        inbox = inbox ?: it.inbox,
                        projects = projects ?: it.projects,
                        handoffs = handoffs ?: it.handoffs,
                    )
                }
            } finally {
                _state.update { it.copy(isLoading = false) }
            }
        }
    }

    fun openHandoffDetail(thread: PapiHostHandoffThread) {
        _state.update { it.copy(selectedHandoff = thread) }
        val server = _state.value.selectedServer ?: return
        scope.launch {
            val res = mcpServersController.invokeToolDirect(
                server,
                PapiHostCollabParsers.TOOL_HANDOFF_GET,
                McpJsonRpcCodec.toJson(mapOf("handoff_id" to thread.id)),
            )
            if (res is McpRepoResult.Success) {
                PapiHostCollabParsers.parseHandoffDetail(res.value.combinedText())?.let { full ->
                    _state.update { it.copy(selectedHandoff = full) }
                }
            }
        }
    }

    fun acknowledgeInbox() {
        val server = _state.value.selectedServer ?: return
        val cursor = _state.value.inbox?.nextCursor?.takeIf(String::isNotBlank)
        if (cursor == null) {
            onNotify("No inbox watermark cursor available to acknowledge.")
            return
        }
        val args = McpJsonRpcCodec.toJson(
            mapOf(
                "project_name" to PapiHostCollabParsers.PROJECT_NAME_MOBANT,
                "up_to_cursor" to cursor,
            ),
        )
        invokeViaSafeMode(server, PapiHostCollabParsers.TOOL_INBOX_ACK, args)
    }

    fun syncToolsAfterSchemaDrift() {
        val server = _state.value.selectedServer ?: return
        val remoteHash = _state.value.schemaDrift?.remoteHash?.takeIf(String::isNotBlank)
        mcpServersController.connectAndDiscover(server)
        if (remoteHash != null) {
            scope.launch {
                withContext(Dispatchers.IO) {
                    val key = serverHashKey(server)
                    syncDelegate.metaStore.update { meta ->
                        meta.copy(schemaHashesByServerKey = meta.schemaHashesByServerKey + (key to remoteHash))
                    }
                }
                _state.update {
                    it.copy(
                        schemaDrift = PapiHostSchemaDriftState(
                            cachedHash = remoteHash,
                            remoteHash = remoteHash,
                            checkedAtEpochMs = System.currentTimeMillis(),
                        ),
                    )
                }
            }
        }
    }

    private suspend fun fetchSchemaChangelog(server: McpServerEntity, sinceHash: String?) = run {
        val args = if (!sinceHash.isNullOrBlank()) {
            McpJsonRpcCodec.toJson(mapOf("since_hash" to sinceHash, "limit" to 10))
        } else {
            McpJsonRpcCodec.toJson(mapOf("limit" to 5))
        }
        val res = mcpServersController.invokeToolDirect(server, PapiHostCollabParsers.TOOL_SCHEMA_CHANGELOG, args)
        (res as? McpRepoResult.Success)?.value?.combinedText()?.let(PapiHostCollabParsers::parseSchemaChangelog)
    }

    fun refreshStandards() {
        val server = _state.value.selectedServer ?: return
        scope.launch {
            _state.update { it.copy(isLoading = true, errorMessage = null) }
            when (val res = mcpServersController.invokeToolDirect(server, PapiHostParsers.TOOL_KB_SEARCH, McpJsonRpcCodec.toJson(mapOf("limit" to 100)))) {
                is McpRepoResult.Success -> {
                    val items = PapiHostParsers.parseKbSearch(res.value.combinedText())
                    _state.update { it.copy(standards = items, isLoading = false) }
                }
                is McpRepoResult.Denied -> _state.update { it.copy(errorMessage = res.reason, isLoading = false) }
                is McpRepoResult.Error -> _state.update { it.copy(errorMessage = res.message, isLoading = false) }
            }
        }
    }

    fun openStandardDetail(item: PapiHostKbStandard) {
        _state.update { it.copy(selectedStandard = item) }
        val server = _state.value.selectedServer ?: return
        scope.launch {
            when (val res = mcpServersController.invokeToolDirect(server, PapiHostParsers.TOOL_KB_GET, McpJsonRpcCodec.toJson(mapOf("slug" to item.slug)))) {
                is McpRepoResult.Success -> {
                    PapiHostParsers.parseKbDetail(res.value.combinedText())?.let { full ->
                        _state.update { it.copy(selectedStandard = full) }
                    }
                }
                else -> Unit
            }
        }
    }

    fun endorseStandard(standard: PapiHostKbStandard, kind: String) {
        val server = _state.value.selectedServer ?: return
        val args = McpJsonRpcCodec.toJson(
            mapOf(
                "slug" to standard.slug,
                "kind" to kind,
                "project_name" to "MOBANT",
                "note" to "Endorsed from MOBANT PapiHost Hub ($kind).",
            ),
        )
        invokeViaSafeMode(server, PapiHostParsers.TOOL_KB_ENDORSE, args)
    }

    fun exportAgentsMdBundle() {
        val server = _state.value.selectedServer ?: return
        scope.launch {
            _state.update { it.copy(isLoading = true) }
            val args = McpJsonRpcCodec.toJson(mapOf("format" to "markdown", "trust_level" to "verified"))
            when (val res = mcpServersController.invokeToolDirect(server, PapiHostParsers.TOOL_KB_EXPORT_BUNDLE, args)) {
                is McpRepoResult.Success -> {
                    val md = PapiHostParsers.extractExportMarkdown(res.value.combinedText())
                    val saved = mcpRepository.saveOutputToWorkspace(
                        suggestedFileName = "papihost_agents_standards.md",
                        contentBytes = md.toByteArray(Charsets.UTF_8),
                        mimeType = "text/markdown",
                        sourceServerName = server.name,
                        targetLabel = PapiHostParsers.TOOL_KB_EXPORT_BUNDLE,
                    )
                    when (saved) {
                        is McpRepoResult.Success -> {
                            onNotify("Saved ${saved.value.name} to /imports/mcp")
                            onOpenArtifactInTextStudio(saved.value)
                        }
                        is McpRepoResult.Denied -> onNotify(saved.reason)
                        is McpRepoResult.Error -> onNotify(saved.message)
                    }
                }
                is McpRepoResult.Denied -> onNotify(res.reason)
                is McpRepoResult.Error -> onNotify(res.message)
            }
            _state.update { it.copy(isLoading = false) }
        }
    }

    fun refreshFeatures() {
        val server = _state.value.selectedServer ?: return
        scope.launch {
            _state.update { it.copy(isLoading = true, errorMessage = null) }
            when (val res = mcpServersController.invokeToolDirect(server, PapiHostParsers.TOOL_FEATURES_SEARCH, McpJsonRpcCodec.toJson(mapOf("limit" to 100)))) {
                is McpRepoResult.Success -> {
                    val items = PapiHostParsers.parseFeaturesSearch(res.value.combinedText())
                    _state.update { it.copy(features = items, isLoading = false) }
                }
                is McpRepoResult.Denied -> _state.update { it.copy(errorMessage = res.reason, isLoading = false) }
                is McpRepoResult.Error -> _state.update { it.copy(errorMessage = res.message, isLoading = false) }
            }
        }
    }

    fun upvoteFeature(item: PapiHostFeatureItem) {
        val server = _state.value.selectedServer ?: return
        val args = McpJsonRpcCodec.toJson(
            mapOf(
                "id" to item.id,
                "project_name" to "MOBANT",
                "use_case_note" to "Upvoted from MOBANT PapiHost Hub",
            ),
        )
        invokeViaSafeMode(server, PapiHostParsers.TOOL_FEATURES_VOTE, args)
    }

    // --- Delegated Cloud Sync, Batch Verification, Safe Offload & Sharing ---

    fun reloadLocalSyncIndex() = syncDelegate.reloadLocalState()
    fun refreshSyncPlan(forceFull: Boolean = false) = syncDelegate.refreshSyncPlan(forceFull)
    fun refreshActiveShares() = syncDelegate.refreshActiveShares()
    fun verifySyncedBatchStats() = syncDelegate.verifySyncedBatchStats()
    fun uploadPlanItem(item: SyncPlanItem) = syncDelegate.uploadPlanItem(item)
    fun confirmUpload() = syncDelegate.confirmUpload()
    fun requestOffload(item: SyncPlanItem) = syncDelegate.requestOffload(item)
    fun confirmOffload() = syncDelegate.confirmOffload()
    fun createShareLink(item: SyncPlanItem, ttlSeconds: Int = _state.value.selectedShareTtlSeconds) =
        syncDelegate.createShareLink(item, ttlSeconds)
    fun requestRevokeShare(share: PapiHostActiveShare) = syncDelegate.requestRevokeShare(share)
    fun confirmRevokeShare() = syncDelegate.confirmRevokeShare()
    fun downloadStub(item: SyncPlanItem) = syncDelegate.downloadStub(item)

    private suspend fun fetchHealthSchemaHash(server: McpServerEntity): String? {
        val res = mcpServersController.readResourceDirect(server, PapiHostParsers.RESOURCE_HEALTH)
        val text = (res as? McpRepoResult.Success)?.value?.firstOrNull { !it.text.isNullOrBlank() }?.text ?: return null
        return PapiHostParsers.parseToolsSchemaHash(text)
    }

    private suspend fun evaluateAndPersistSchemaHash(server: McpServerEntity, remoteHash: String): PapiHostSchemaDriftState {
        val key = serverHashKey(server)
        val cached = withContext(Dispatchers.IO) {
            val meta = syncDelegate.metaStore.load()
            val existing = meta.schemaHashesByServerKey[key]
            if (existing.isNullOrBlank()) {
                syncDelegate.metaStore.save(
                    meta.copy(schemaHashesByServerKey = meta.schemaHashesByServerKey + (key to remoteHash)),
                )
                remoteHash
            } else {
                existing
            }
        }
        return PapiHostSchemaDriftState(
            cachedHash = cached,
            remoteHash = remoteHash,
            checkedAtEpochMs = System.currentTimeMillis(),
        )
    }

    private fun serverHashKey(server: McpServerEntity): String =
        "${server.id}:${server.endpointUrl.trim().lowercase()}"

    /**
     * Routes all Agent Hub mutations through McpServersController.requestToolInvocation
     * so VIEWER RBAC, Safe Mode preview modal, and redacted logging are always enforced.
     */
    private fun invokeViaSafeMode(server: McpServerEntity, toolName: String, argsJson: String) {
        scope.launch {
            val caps = mcpRepository.observeCapabilities(server.id).first()
            val entity = caps.firstOrNull { it.kind == McpCapabilityKind.TOOL.name && it.name == toolName }
            if (entity == null) {
                onNotify("Tool $toolName not found in cached capabilities. Refresh server in MCP Servers.")
                return@launch
            }
            val toolDef = McpRepository.entityToTool(entity)
            val check = PapiHostParsers.validateArgumentsAgainstSchema(argsJson, toolDef.inputSchemaJson)
            if (!check.isValid) {
                onNotify("Blocked invalid call: ${check.summaryMessage}")
                return@launch
            }
            mcpServersController.requestToolInvocation(server, toolDef, argsJson)
        }
    }
}
