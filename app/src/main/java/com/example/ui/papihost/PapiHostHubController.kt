package com.example.ui.papihost

import com.example.core.miniapp.MiniAppController
import com.example.core.session.SessionManager
import com.example.data.local.McpServerEntity
import com.example.data.local.WorkspaceArtifactEntity
import com.example.data.mcp.McpCapabilityKind
import com.example.data.mcp.McpEmailHelper
import com.example.data.mcp.McpJsonRpcCodec
import com.example.data.mcp.McpToolRisk
import com.example.data.papihost.PapiHostFeatureItem
import com.example.data.papihost.PapiHostHubTab
import com.example.data.papihost.PapiHostKbStandard
import com.example.data.papihost.PapiHostParsers
import com.example.data.repository.McpRepoResult
import com.example.data.repository.McpRepository
import com.example.data.sync.LocalSyncCandidate
import com.example.data.sync.OffloadEligibility
import com.example.data.sync.PapiHostSyncEngine
import com.example.data.sync.PapiHostSyncEntry
import com.example.data.sync.PapiHostSyncIndexStore
import com.example.data.sync.SyncItemState
import com.example.data.sync.SyncPlanItem
import com.example.ui.mcp.McpServersController
import java.io.File
import java.util.UUID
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
 * Delegates all transport, auth tokens, RBAC, Safe Mode confirmations, and redacted
 * activity logs to [McpServersController] and [McpRepository].
 */
class PapiHostHubController(
    private val scope: CoroutineScope,
    private val mcpServersController: McpServersController,
    private val mcpRepository: McpRepository,
    private val sessionManager: SessionManager,
    private val artifactsProvider: () -> List<WorkspaceArtifactEntity>,
    private val onNotify: (String) -> Unit,
    private val onOpenArtifactInTextStudio: (WorkspaceArtifactEntity) -> Unit,
    private val onOpenUrlInBrowser: (String) -> Unit,
    private val onShareLinkViaEmail: (fileName: String, url: String, ttlSeconds: Int) -> Unit,
    private val onNavigateToMcp: () -> Unit,
    private val lockedRelativePathsProvider: () -> Set<String> = { emptySet() },
) : MiniAppController<PapiHostHubUiState> {

    private val _state = MutableStateFlow(PapiHostHubUiState())
    val state: StateFlow<PapiHostHubUiState> = _state.asStateFlow()
    override val uiState: StateFlow<PapiHostHubUiState> get() = state

    private val indexStore = PapiHostSyncIndexStore(
        workspaceRootProvider = { mcpRepository.storageEngine.rootDir },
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
        reloadLocalSyncIndex()
    }

    fun selectTab(tab: PapiHostHubTab) {
        _state.update { it.copy(activeTab = tab) }
        if (tab == PapiHostHubTab.STANDARDS && _state.value.standards.isEmpty()) refreshStandards()
        if (tab == PapiHostHubTab.ROADMAP && _state.value.features.isEmpty()) refreshFeatures()
        if (tab == PapiHostHubTab.SYNC && _state.value.syncPlan.isEmpty()) reloadLocalSyncIndex()
    }

    fun selectServer(server: McpServerEntity) {
        _state.update {
            it.copy(
                selectedServerId = server.id,
                whoAmI = null,
                digest = null,
                adoption = null,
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

    fun dismissShareLink() = _state.update { it.copy(pendingShareLink = null) }
    fun dismissUploadConfirm() = _state.update { it.copy(pendingUploadConfirm = null, pendingUploadHasPotentialSecrets = false) }
    fun dismissOffloadConfirm() = _state.update { it.copy(pendingOffloadConfirm = null) }
    fun openUrlInBrowser(url: String) = onOpenUrlInBrowser(url)
    fun shareLinkViaEmail(state: PapiHostShareLinkState) = onShareLinkViaEmail(state.fileName, state.url, state.ttlSeconds)

    fun refreshOverview() {
        val server = _state.value.selectedServer ?: return
        scope.launch {
            _state.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                val whoRes = mcpServersController.invokeToolDirect(server, PapiHostParsers.TOOL_WHOAMI, "{}")
                val who = (whoRes as? McpRepoResult.Success)?.value?.combinedText()?.let(PapiHostParsers::parseWhoAmI)

                val digestRes = mcpServersController.invokeToolDirect(
                    server,
                    PapiHostParsers.TOOL_HUB_DIGEST,
                    "{}",
                )
                val digest = (digestRes as? McpRepoResult.Success)?.value?.combinedText()?.let(PapiHostParsers::parseHubDigest)

                val adoptRes = mcpServersController.invokeToolDirect(
                    server,
                    PapiHostParsers.TOOL_KB_ADOPTION_STATUS,
                    McpJsonRpcCodec.toJson(mapOf("project_name" to "MOBANT")),
                )
                val adoption = (adoptRes as? McpRepoResult.Success)?.value?.combinedText()?.let(PapiHostParsers::parseAdoptionStatus)

                val firstError = listOf(whoRes, digestRes)
                    .filterIsInstance<McpRepoResult.Error>()
                    .firstOrNull()
                    ?.message

                _state.update {
                    it.copy(
                        whoAmI = who ?: it.whoAmI,
                        digest = digest ?: it.digest,
                        adoption = adoption ?: it.adoption,
                        errorMessage = firstError,
                    )
                }
            } finally {
                _state.update { it.copy(isLoading = false) }
            }
        }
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

    // --- Cloud Sync, Safe Offload & Sharing (Phase 1-2) ---

    private fun workspaceUid(): String =
        sessionManager.activeSession.value.activeWorkspace?.workspaceUid?.ifBlank { "default" } ?: "default"

    fun reloadLocalSyncIndex() {
        scope.launch {
            val saved = withContext(Dispatchers.IO) { indexStore.load() }
            _state.update { it.copy(syncEntries = saved.values.toList()) }
        }
    }

    fun refreshSyncPlan() {
        val server = _state.value.selectedServer ?: run {
            onNotify("Connect a PapiHost MCP server first.")
            return
        }
        val memberId = _state.value.whoAmI?.memberId
        scope.launch {
            _state.update { it.copy(isSyncingItem = true, activeSyncLabel = "Scanning workspace & remote VFS…") }
            try {
                val remoteArgs = if (!memberId.isNullOrBlank()) {
                    mapOf("member_id" to memberId, "prefix" to "mobant/workspaces/${workspaceUid()}/")
                } else {
                    mapOf("prefix" to "mobant/workspaces/${workspaceUid()}/")
                }
                val vfsRes = mcpServersController.invokeToolDirect(
                    server,
                    PapiHostParsers.TOOL_VFS_LIST,
                    McpJsonRpcCodec.toJson(remoteArgs),
                )
                val remoteEntries = if (vfsRes is McpRepoResult.Success) {
                    PapiHostParsers.parseVfsList(vfsRes.value.combinedText())
                } else {
                    emptyList()
                }
                if (vfsRes is McpRepoResult.Error && memberId.isNullOrBlank()) {
                    onNotify("Note: vfs_list requires a member-scoped token or member_id (${vfsRes.message}).")
                }
                val plan = withContext(Dispatchers.IO) {
                    val prev = indexStore.load()
                    val locals = artifactsProvider().mapNotNull { art ->
                        val file = resolveWorkspaceFile(art.relativePath) ?: return@mapNotNull null
                        if (!file.exists() || !file.isFile) return@mapNotNull null
                        val sha = if (file.length() <= _state.value.syncPolicy.maxFileBytes) {
                            runCatching { PapiHostSyncEngine.computeSha256Hex(file) }.getOrDefault("")
                        } else {
                            ""
                        }
                        LocalSyncCandidate(
                            relativePath = art.relativePath,
                            name = art.name,
                            mimeType = art.mimeType,
                            sizeBytes = file.length(),
                            localSha256 = sha,
                        )
                    }
                    PapiHostSyncEngine.computeSyncPlan(
                        workspaceUid = workspaceUid(),
                        localItems = locals,
                        remoteEntries = remoteEntries,
                        previousIndex = prev,
                        policy = _state.value.syncPolicy,
                    )
                }
                _state.update { it.copy(syncPlan = plan) }
                onNotify("Sync plan ready (${plan.size} item(s)).")
            } finally {
                _state.update { it.copy(isSyncingItem = false, activeSyncLabel = "") }
            }
        }
    }

    fun uploadPlanItem(item: SyncPlanItem) {
        val server = _state.value.selectedServer ?: return
        val denial = mcpRepository.toolInvocationDenialReason(McpToolRisk.MUTATING)
        if (denial != null) {
            onNotify(denial)
            return
        }
        val policy = _state.value.syncPolicy
        scope.launch {
            val file = resolveWorkspaceFile(item.relativePath) ?: run {
                onNotify("Blocked invalid workspace path.")
                return@launch
            }
            if (!file.exists() || !file.isFile) {
                onNotify("Local file not found.")
                return@launch
            }
            if (PapiHostSyncEngine.isExcludedSensitivePath(item.relativePath)) {
                onNotify("Sensitive/vault files cannot be uploaded.")
                return@launch
            }
            if (PapiHostSyncEngine.isDisallowedExtension(item.relativePath, policy.disallowedExtensions)) {
                onNotify("File extension is blocked by server upload policy.")
                return@launch
            }
            if (file.length() > policy.maxFileBytes) {
                onNotify("File exceeds ${policy.maxFileBytes / (1024 * 1024)} MB cap.")
                return@launch
            }
            val hasPotentialSecrets = if (policy.promptPiiCheckBeforeUpload && file.length() <= 512L * 1024L && isScannableTextFile(file.name)) {
                withContext(Dispatchers.IO) {
                    runCatching { McpEmailHelper.detectPotentialSecrets(file.readText(Charsets.UTF_8)).isNotEmpty() }
                        .getOrDefault(false)
                }
            } else {
                false
            }
            if (server.safeModeEnabled || hasPotentialSecrets) {
                _state.update {
                    it.copy(
                        pendingUploadConfirm = item,
                        pendingUploadHasPotentialSecrets = hasPotentialSecrets,
                    )
                }
                return@launch
            }
            executeUploadPlanItem(item)
        }
    }

    fun confirmUpload() {
        val item = _state.value.pendingUploadConfirm ?: return
        _state.update { it.copy(pendingUploadConfirm = null, pendingUploadHasPotentialSecrets = false) }
        executeUploadPlanItem(item)
    }

    private fun executeUploadPlanItem(item: SyncPlanItem) {
        val server = _state.value.selectedServer ?: return
        val policy = _state.value.syncPolicy
        val memberId = _state.value.whoAmI?.memberId
        scope.launch {
            _state.update { it.copy(isSyncingItem = true, activeSyncLabel = "Uploading ${item.relativePath.substringAfterLast('/')}…") }
            try {
                val file = resolveWorkspaceFile(item.relativePath) ?: run {
                    onNotify("Blocked invalid workspace path.")
                    return@launch
                }
                if (!file.exists()) {
                    onNotify("Local file not found.")
                    return@launch
                }
                if (file.length() > policy.maxFileBytes) {
                    onNotify("File exceeds ${policy.maxFileBytes / (1024 * 1024)} MB cap.")
                    return@launch
                }
                val sha = withContext(Dispatchers.IO) { PapiHostSyncEngine.computeSha256Hex(file) }
                val presignArgs = buildMap<String, Any?> {
                    if (!memberId.isNullOrBlank()) put("member_id", memberId)
                    put("path", item.remotePath)
                    put("max_bytes", policy.maxFileBytes)
                    put("expected_sha256", sha)
                    put("expires_in_seconds", 900)
                    put("overwrite", true)
                }
                val presignRes = mcpServersController.invokeToolDirect(
                    server,
                    PapiHostParsers.TOOL_VFS_PRESIGN_UPLOAD,
                    McpJsonRpcCodec.toJson(presignArgs),
                    isMutating = true,
                )
                val presign = when (presignRes) {
                    is McpRepoResult.Success -> PapiHostParsers.parsePresignResult(presignRes.value.combinedText(), "PUT")
                    is McpRepoResult.Denied -> {
                        onNotify(presignRes.reason); return@launch
                    }
                    is McpRepoResult.Error -> {
                        onNotify(presignRes.message); return@launch
                    }
                } ?: run {
                    onNotify("Server did not return a presigned upload URL.")
                    return@launch
                }

                val uploadResult = PapiHostSyncEngine.uploadToPresignedUrl(
                    presignedUrl = presign.url,
                    file = file,
                    mimeType = "application/octet-stream",
                    maxBytes = policy.maxFileBytes,
                    method = presign.method,
                )
                if (uploadResult.isFailure) {
                    onNotify(uploadResult.exceptionOrNull()?.message ?: "Upload failed.")
                    return@launch
                }

                withContext(Dispatchers.IO) {
                    val map = indexStore.load().toMutableMap()
                    map[item.relativePath] = PapiHostSyncEntry(
                        relativePath = item.relativePath,
                        remotePath = item.remotePath,
                        name = file.name,
                        sizeBytes = file.length(),
                        localSha256 = sha,
                        remoteEtag = sha,
                        state = SyncItemState.SYNCED,
                        isOffloaded = false,
                        lastSyncedAtEpochMs = System.currentTimeMillis(),
                    )
                    indexStore.save(map)
                    _state.update { it.copy(syncEntries = map.values.toList()) }
                }
                onNotify("Synced ${file.name} (SHA-256 verified).")
                refreshSyncPlan()
            } finally {
                _state.update { it.copy(isSyncingItem = false, activeSyncLabel = "") }
            }
        }
    }

    fun requestOffload(item: SyncPlanItem) {
        _state.update { it.copy(pendingOffloadConfirm = item) }
    }

    fun confirmOffload() {
        val item = _state.value.pendingOffloadConfirm ?: return
        _state.update { it.copy(pendingOffloadConfirm = null) }
        val server = _state.value.selectedServer ?: return
        val memberId = _state.value.whoAmI?.memberId
        scope.launch {
            _state.update { it.copy(isSyncingItem = true, activeSyncLabel = "Verifying ETag before offload…") }
            try {
                val file = resolveWorkspaceFile(item.relativePath) ?: run {
                    onNotify("Blocked invalid workspace path.")
                    return@launch
                }
                if (!file.exists()) {
                    onNotify("File already offloaded or missing.")
                    return@launch
                }
                val localSha = withContext(Dispatchers.IO) { PapiHostSyncEngine.computeSha256Hex(file) }
                val statArgs = buildMap<String, Any?> {
                    if (!memberId.isNullOrBlank()) put("member_id", memberId)
                    put("path", item.remotePath)
                }
                val statRes = mcpServersController.invokeToolDirect(
                    server,
                    PapiHostParsers.TOOL_VFS_STAT,
                    McpJsonRpcCodec.toJson(statArgs),
                )
                val remoteStat = (statRes as? McpRepoResult.Success)?.value?.combinedText()?.let(PapiHostParsers::parseVfsStat)
                val isLocked = item.relativePath in lockedRelativePathsProvider()
                when (val eligibility = PapiHostSyncEngine.checkOffloadEligibility(localSha, remoteStat, isLocked, item.relativePath)) {
                    is OffloadEligibility.Denied -> {
                        onNotify(eligibility.reason)
                        return@launch
                    }
                    OffloadEligibility.Eligible -> {
                        val size = file.length()
                        val deleted = withContext(Dispatchers.IO) { file.delete() }
                        if (!deleted) {
                            onNotify("Could not remove local copy.")
                            return@launch
                        }
                        withContext(Dispatchers.IO) {
                            val map = indexStore.load().toMutableMap()
                            map[item.relativePath] = PapiHostSyncEntry(
                                relativePath = item.relativePath,
                                remotePath = item.remotePath,
                                name = file.name,
                                sizeBytes = size,
                                localSha256 = localSha,
                                remoteEtag = remoteStat?.sha256.orEmpty(),
                                state = SyncItemState.OFFLOADED_STUB,
                                isOffloaded = true,
                                lastSyncedAtEpochMs = System.currentTimeMillis(),
                            )
                            indexStore.save(map)
                            _state.update { it.copy(syncEntries = map.values.toList()) }
                        }
                        onNotify("Freed ${size / 1024} KB — cloud copy verified.")
                        refreshSyncPlan()
                    }
                }
            } finally {
                _state.update { it.copy(isSyncingItem = false, activeSyncLabel = "") }
            }
        }
    }

    fun createShareLink(item: SyncPlanItem, ttlSeconds: Int = _state.value.syncPolicy.defaultShareTtlSeconds) {
        val server = _state.value.selectedServer ?: return
        val memberId = _state.value.whoAmI?.memberId
        scope.launch {
            _state.update { it.copy(isSyncingItem = true, activeSyncLabel = "Generating signed link…") }
            try {
                val args = buildMap<String, Any?> {
                    if (!memberId.isNullOrBlank()) put("member_id", memberId)
                    put("path", item.remotePath)
                    put("expires_in_seconds", ttlSeconds.coerceIn(30, 86400))
                }
                val res = mcpServersController.invokeToolDirect(
                    server,
                    PapiHostParsers.TOOL_VFS_PRESIGN_DOWNLOAD,
                    McpJsonRpcCodec.toJson(args),
                )
                when (res) {
                    is McpRepoResult.Success -> {
                        val presign = PapiHostParsers.parsePresignResult(res.value.combinedText(), "GET")
                        if (presign != null) {
                            _state.update {
                                it.copy(
                                    pendingShareLink = PapiHostShareLinkState(
                                        fileName = item.relativePath.substringAfterLast('/'),
                                        remotePath = item.remotePath,
                                        url = presign.url,
                                        ttlSeconds = ttlSeconds,
                                        expiresAt = presign.expiresAt,
                                    ),
                                )
                            }
                        } else {
                            onNotify("Server did not return a download URL.")
                        }
                    }
                    is McpRepoResult.Denied -> onNotify(res.reason)
                    is McpRepoResult.Error -> onNotify(res.message)
                }
            } finally {
                _state.update { it.copy(isSyncingItem = false, activeSyncLabel = "") }
            }
        }
    }

    fun downloadStub(item: SyncPlanItem) {
        val server = _state.value.selectedServer ?: return
        val memberId = _state.value.whoAmI?.memberId
        val maxBytes = _state.value.syncPolicy.maxFileBytes
        scope.launch {
            _state.update { it.copy(isSyncingItem = true, activeSyncLabel = "Downloading ${item.relativePath.substringAfterLast('/')}…") }
            try {
                val args = buildMap<String, Any?> {
                    if (!memberId.isNullOrBlank()) put("member_id", memberId)
                    put("path", item.remotePath)
                    put("expires_in_seconds", 600)
                }
                val res = mcpServersController.invokeToolDirect(
                    server,
                    PapiHostParsers.TOOL_VFS_PRESIGN_DOWNLOAD,
                    McpJsonRpcCodec.toJson(args),
                )
                val presign = (res as? McpRepoResult.Success)?.value?.combinedText()?.let {
                    PapiHostParsers.parsePresignResult(it, "GET")
                } ?: run {
                    onNotify("Could not create download link.")
                    return@launch
                }
                val baseDir = mcpRepository.storageEngine.storageRootDir
                val dest = resolveWorkspaceFile(item.relativePath) ?: run {
                    onNotify("Blocked invalid workspace destination path.")
                    return@launch
                }
                val dl = PapiHostSyncEngine.downloadFromPresignedUrl(
                    presignedUrl = presign.url,
                    destinationFile = dest,
                    expectedBaseDir = baseDir,
                    maxBytes = maxBytes,
                )
                if (dl.isSuccess) {
                    val sha = dl.getOrThrow()
                    withContext(Dispatchers.IO) {
                        val map = indexStore.load().toMutableMap()
                        map[item.relativePath] = PapiHostSyncEntry(
                            relativePath = item.relativePath,
                            remotePath = item.remotePath,
                            name = dest.name,
                            sizeBytes = dest.length(),
                            localSha256 = sha,
                            remoteEtag = sha,
                            state = SyncItemState.SYNCED,
                            isOffloaded = false,
                            lastSyncedAtEpochMs = System.currentTimeMillis(),
                        )
                        indexStore.save(map)
                        _state.update { it.copy(syncEntries = map.values.toList()) }
                    }
                    onNotify("Restored ${dest.name}.")
                    refreshSyncPlan()
                } else {
                    onNotify(dl.exceptionOrNull()?.message ?: "Download failed.")
                }
            } finally {
                _state.update { it.copy(isSyncingItem = false, activeSyncLabel = "") }
            }
        }
    }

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

    private fun resolveWorkspaceFile(relativePath: String): File? =
        runCatching { mcpRepository.storageEngine.resolveFile(relativePath) }.getOrNull()

    private fun isScannableTextFile(fileName: String): Boolean {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        return ext in setOf("txt", "md", "markdown", "json", "csv", "yaml", "yml", "xml", "log", "ini", "toml")
    }
}
