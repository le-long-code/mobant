package com.example.ui.papihost

import com.example.core.session.SessionManager
import com.example.data.local.McpServerEntity
import com.example.data.local.WorkspaceArtifactEntity
import com.example.data.mcp.McpCapabilityKind
import com.example.data.mcp.McpEmailHelper
import com.example.data.mcp.McpJsonRpcCodec
import com.example.data.mcp.McpToolDefinition
import com.example.data.mcp.McpToolRisk
import com.example.data.papihost.PapiHostActiveShare
import com.example.data.papihost.PapiHostParsers
import com.example.data.papihost.PapiHostVfsEntry
import com.example.data.repository.McpRepoResult
import com.example.data.repository.McpRepository
import com.example.data.sync.LocalSyncCandidate
import com.example.data.sync.OffloadEligibility
import com.example.data.sync.PapiHostSyncEngine
import com.example.data.sync.PapiHostSyncEntry
import com.example.data.sync.PapiHostSyncIndexStore
import com.example.data.sync.PapiHostSyncMetaStore
import com.example.data.sync.SyncItemState
import com.example.data.sync.SyncPlanItem
import com.example.ui.mcp.McpServersController
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Focused delegate owning cloud sync, v1.7.0 delta cursor merging, batch ETag verification,
 * Safe Mode uploads/offloads, and revocable TTL share links for [PapiHostHubController].
 */
internal class PapiHostSyncDelegate(
    private val scope: CoroutineScope,
    private val state: MutableStateFlow<PapiHostHubUiState>,
    private val mcpServersController: McpServersController,
    private val mcpRepository: McpRepository,
    private val sessionManager: SessionManager,
    private val artifactsProvider: () -> List<WorkspaceArtifactEntity>,
    private val lockedRelativePathsProvider: () -> Set<String>,
    private val onNotify: (String) -> Unit,
) {
    val indexStore = PapiHostSyncIndexStore(
        workspaceRootProvider = { mcpRepository.storageEngine.rootDir },
    )
    val metaStore = PapiHostSyncMetaStore(
        workspaceRootProvider = { mcpRepository.storageEngine.rootDir },
    )

    private fun workspaceUid(): String =
        sessionManager.activeSession.value.activeWorkspace?.workspaceUid?.ifBlank { "default" } ?: "default"

    fun reloadLocalState() {
        scope.launch {
            val (savedIndex, meta) = withContext(Dispatchers.IO) {
                indexStore.load() to metaStore.load()
            }
            state.update {
                it.copy(
                    syncEntries = savedIndex.values.toList(),
                    lastVfsCursor = meta.lastVfsCursor,
                    activeShares = meta.activeShares,
                )
            }
        }
    }

    fun refreshSyncPlan(forceFull: Boolean = false) {
        val server = state.value.selectedServer ?: run {
            onNotify("Connect a PapiHost MCP server first.")
            return
        }
        val memberId = state.value.whoAmI?.memberId
        val wsPrefix = "mobant/workspaces/${workspaceUid()}/"
        scope.launch {
            state.update {
                it.copy(
                    isSyncingItem = true,
                    activeSyncLabel = if (forceFull) "Running full VFS scan…" else "Scanning workspace & remote VFS…",
                )
            }
            try {
                val meta = withContext(Dispatchers.IO) { metaStore.load() }
                val syncCaps = state.value.syncCapabilities
                val allowDelta = syncCaps?.deltaChanges != false
                val changesTool = if (!forceFull && allowDelta && !meta.lastVfsCursor.isNullOrBlank()) {
                    findPreferredTool(
                        server.id,
                        PapiHostParsers.TOOL_VFS_CHANGES,
                        PapiHostParsers.TOOL_SERVANT_VFS_CHANGES,
                    )
                } else {
                    null
                }
                val (remoteEntries, nextCursor, syncModeLabel) = if (changesTool != null) {
                    val deltaResult = tryDeltaSync(server, changesTool, memberId, wsPrefix, meta.lastVfsCursor.orEmpty(), meta.cachedRemoteEntries)
                    if (deltaResult != null) {
                        val engineTag = syncCaps?.engineLabel?.let { " ($it)" }.orEmpty()
                        Triple(deltaResult.first, deltaResult.second, "Delta sync$engineTag")
                    } else {
                        val full = runFullVfsList(server, memberId, wsPrefix)
                        Triple(full.first, full.second, "Full scan")
                    }
                } else {
                    val full = runFullVfsList(server, memberId, wsPrefix)
                    Triple(full.first, full.second, "Full scan")
                }

                withContext(Dispatchers.IO) {
                    metaStore.update { current ->
                        current.copy(
                            lastVfsCursor = nextCursor ?: if (forceFull) null else current.lastVfsCursor,
                            cachedRemoteEntries = remoteEntries,
                        )
                    }
                }

                val plan = withContext(Dispatchers.IO) {
                    val prev = indexStore.load()
                    val locals = artifactsProvider().mapNotNull { art ->
                        val file = resolveWorkspaceFile(art.relativePath) ?: return@mapNotNull null
                        if (!file.exists() || !file.isFile) return@mapNotNull null
                        val sha = if (file.length() <= state.value.syncPolicy.maxFileBytes) {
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
                        policy = state.value.syncPolicy,
                    )
                }
                state.update {
                    it.copy(
                        syncPlan = plan,
                        lastVfsCursor = nextCursor ?: if (forceFull) null else it.lastVfsCursor,
                        lastSyncModeLabel = syncModeLabel,
                    )
                }
                onNotify("$syncModeLabel ready (${plan.size} item(s)).")
            } finally {
                state.update { it.copy(isSyncingItem = false, activeSyncLabel = "") }
            }
        }
    }

    fun verifySyncedBatchStats() {
        val server = state.value.selectedServer ?: return
        val memberId = state.value.whoAmI?.memberId
        val syncedPaths = state.value.syncEntries
            .filter { it.state == SyncItemState.SYNCED && it.remotePath.isNotBlank() }
            .map { it.remotePath }
            .distinct()
        if (syncedPaths.isEmpty()) {
            onNotify("No synced files to verify.")
            return
        }
        scope.launch {
            state.update { it.copy(isSyncingItem = true, activeSyncLabel = "Batch verifying ${syncedPaths.size} ETag(s)…") }
            try {
                val stats = fetchRemoteStatsBatch(server, memberId, syncedPaths)
                val mismatched = state.value.syncEntries.count { entry ->
                    if (entry.state != SyncItemState.SYNCED) return@count false
                    val remote = stats[entry.remotePath] ?: return@count true
                    remote.sha256.isNotBlank() && !remote.sha256.equals(entry.localSha256, ignoreCase = true)
                }
                val verified = (syncedPaths.size - mismatched).coerceAtLeast(0)
                if (mismatched == 0) {
                    onNotify("Verified $verified/${syncedPaths.size} remote SHA-256 ETag(s).")
                } else {
                    onNotify("Verified $verified/${syncedPaths.size}; $mismatched file(s) changed or missing remotely.")
                }
            } finally {
                state.update { it.copy(isSyncingItem = false, activeSyncLabel = "") }
            }
        }
    }

    fun uploadPlanItem(item: SyncPlanItem) {
        val server = state.value.selectedServer ?: return
        val denial = mcpRepository.toolInvocationDenialReason(McpToolRisk.MUTATING)
        if (denial != null) {
            onNotify(denial)
            return
        }
        val policy = state.value.syncPolicy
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
                state.update {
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
        val item = state.value.pendingUploadConfirm ?: return
        state.update { it.copy(pendingUploadConfirm = null, pendingUploadHasPotentialSecrets = false) }
        executeUploadPlanItem(item)
    }

    private fun executeUploadPlanItem(item: SyncPlanItem) {
        val server = state.value.selectedServer ?: return
        val policy = state.value.syncPolicy
        val memberId = state.value.whoAmI?.memberId
        scope.launch {
            state.update { it.copy(isSyncingItem = true, activeSyncLabel = "Uploading ${item.relativePath.substringAfterLast('/')}…") }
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
                val presignUploadTool = findPreferredTool(
                    server.id,
                    PapiHostParsers.TOOL_VFS_PRESIGN_UPLOAD,
                    PapiHostParsers.TOOL_SERVANT_VFS_PRESIGN_UPLOAD,
                )
                val presignProps = presignUploadTool?.let { schemaProperties(it.inputSchemaJson) }.orEmpty()
                val sendExpectedSha = state.value.syncCapabilities?.expectedSha256Upload != false
                val presignArgs = buildMap<String, Any?> {
                    if (!memberId.isNullOrBlank()) {
                        if ("member_id" in presignProps || presignProps.isEmpty()) put("member_id", memberId)
                        if ("memberId" in presignProps) put("memberId", memberId)
                    }
                    put("path", item.remotePath)
                    if ("max_bytes" in presignProps || presignProps.isEmpty()) put("max_bytes", policy.maxFileBytes)
                    if ("maxBytes" in presignProps) put("maxBytes", policy.maxFileBytes)
                    if (sendExpectedSha) {
                        if ("expected_sha256" in presignProps || presignProps.isEmpty()) put("expected_sha256", sha)
                        if ("expectedSha256" in presignProps) put("expectedSha256", sha)
                    }
                    if ("expires_in_seconds" in presignProps || presignProps.isEmpty()) put("expires_in_seconds", 900)
                    if ("expiresInSeconds" in presignProps) put("expiresInSeconds", 900)
                    if ("overwrite" in presignProps || presignProps.isEmpty()) put("overwrite", true)
                }
                val presignRes = mcpServersController.invokeToolDirect(
                    server,
                    presignUploadTool?.name ?: PapiHostParsers.TOOL_VFS_PRESIGN_UPLOAD,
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
                    state.update { it.copy(syncEntries = map.values.toList()) }
                }
                onNotify("Synced ${file.name} (SHA-256 verified).")
                refreshSyncPlan()
            } finally {
                state.update { it.copy(isSyncingItem = false, activeSyncLabel = "") }
            }
        }
    }

    fun requestOffload(item: SyncPlanItem) {
        state.update { it.copy(pendingOffloadConfirm = item) }
    }

    fun confirmOffload() {
        val item = state.value.pendingOffloadConfirm ?: return
        state.update { it.copy(pendingOffloadConfirm = null) }
        val server = state.value.selectedServer ?: return
        val memberId = state.value.whoAmI?.memberId
        scope.launch {
            state.update { it.copy(isSyncingItem = true, activeSyncLabel = "Verifying ETag before offload…") }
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
                val remoteStat = fetchRemoteStatsBatch(server, memberId, listOf(item.remotePath))[item.remotePath]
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
                            state.update { it.copy(syncEntries = map.values.toList()) }
                        }
                        onNotify("Freed ${size / 1024} KB — cloud copy verified.")
                        refreshSyncPlan()
                    }
                }
            } finally {
                state.update { it.copy(isSyncingItem = false, activeSyncLabel = "") }
            }
        }
    }

    fun refreshActiveShares() {
        val server = state.value.selectedServer ?: return
        if (state.value.syncCapabilities?.revocableShares == false) return
        val memberId = state.value.whoAmI?.memberId
        scope.launch {
            val listTool = findPreferredTool(
                server.id,
                PapiHostParsers.TOOL_SHARE_LIST,
                PapiHostParsers.TOOL_SERVANT_SHARE_LIST,
            ) ?: return@launch
            val props = schemaProperties(listTool.inputSchemaJson)
            val argsMap = buildMap<String, Any?> {
                if (!memberId.isNullOrBlank()) {
                    if ("member_id" in props || props.isEmpty()) put("member_id", memberId)
                    if ("memberId" in props) put("memberId", memberId)
                }
                if ("scope" in props) put("scope", "owned")
                if ("status" in props) put("status", "active")
                if ("limit" in props) put("limit", 100)
            }
            val argsJson = McpJsonRpcCodec.toJson(argsMap)
            if (!PapiHostParsers.validateArgumentsAgainstSchema(argsJson, listTool.inputSchemaJson).isValid) {
                return@launch
            }
            val res = mcpServersController.invokeToolDirect(server, listTool.name, argsJson)
            if (res is McpRepoResult.Success) {
                val remoteShares = PapiHostParsers.parseShareList(res.value.combinedText())
                val merged = withContext(Dispatchers.IO) {
                    val prev = metaStore.load()
                    val localCopies = prev.activeShares.filter { it.isRevocableCopy && !it.isServerManaged }
                    val byId = linkedMapOf<String, PapiHostActiveShare>()
                    remoteShares.forEach { byId[it.shareId] = it }
                    localCopies.forEach { byId.putIfAbsent(it.shareId, it) }
                    val combined = byId.values.toList()
                    metaStore.save(prev.copy(activeShares = combined))
                    combined
                }
                state.update { it.copy(activeShares = merged) }
            } else if (res is McpRepoResult.Error) {
                onNotify("Could not refresh server shares: ${res.message}")
            }
        }
    }

    fun createShareLink(item: SyncPlanItem, ttlSeconds: Int = state.value.selectedShareTtlSeconds) {
        val server = state.value.selectedServer ?: return
        val memberId = state.value.whoAmI?.memberId
        val clampedTtl = ttlSeconds.coerceIn(30, 86400)
        val fileName = item.relativePath.substringAfterLast('/')
        scope.launch {
            state.update { it.copy(isSyncingItem = true, activeSyncLabel = "Generating signed link…") }
            try {
                val canMutate = mcpRepository.toolInvocationDenialReason(McpToolRisk.MUTATING) == null

                // Prefer v1.7.0 server-managed revocable share links (zero file duplication).
                if (canMutate) {
                    val serverShare = tryCreateServerShare(server, memberId, item.remotePath, fileName, clampedTtl)
                    if (serverShare != null) {
                        val updatedShares = withContext(Dispatchers.IO) {
                            metaStore.update { meta ->
                                meta.copy(activeShares = listOf(serverShare) + meta.activeShares.filterNot { it.shareId == serverShare.shareId })
                            }.activeShares
                        }
                        state.update {
                            it.copy(
                                activeShares = updatedShares,
                                pendingShareLink = if (serverShare.url.isNotBlank()) {
                                    PapiHostShareLinkState(
                                        fileName = fileName,
                                        remotePath = serverShare.remotePath,
                                        url = serverShare.url,
                                        ttlSeconds = serverShare.ttlSeconds,
                                        expiresAt = serverShare.expiresAt,
                                        isRevocableCopy = false,
                                        isServerManaged = true,
                                        shareId = serverShare.shareId,
                                    )
                                } else {
                                    it.pendingShareLink
                                },
                            )
                        }
                        if (serverShare.url.isBlank()) {
                            onNotify("Created share ${serverShare.shareId}; refresh Active Shares to inspect.")
                        }
                        return@launch
                    }
                }

                val shareId = "shr_${UUID.randomUUID().toString().replace("-", "").take(12)}"
                val sharePath = PapiHostSyncEngine.buildSharePath(shareId, fileName)
                val copiedToShared = if (canMutate) {
                    tryCopyToSharedPath(server, memberId, item.remotePath, sharePath, clampedTtl)
                } else {
                    false
                }
                val targetPath = if (copiedToShared) sharePath else item.remotePath
                val presignDownloadTool = findPreferredTool(
                    server.id,
                    PapiHostParsers.TOOL_VFS_PRESIGN_DOWNLOAD,
                    PapiHostParsers.TOOL_SERVANT_VFS_PRESIGN_DOWNLOAD,
                )
                val dlProps = presignDownloadTool?.let { schemaProperties(it.inputSchemaJson) }.orEmpty()
                val args = buildMap<String, Any?> {
                    if (!memberId.isNullOrBlank()) {
                        if ("member_id" in dlProps || dlProps.isEmpty()) put("member_id", memberId)
                        if ("memberId" in dlProps) put("memberId", memberId)
                    }
                    put("path", targetPath)
                    if ("expires_in_seconds" in dlProps || dlProps.isEmpty()) put("expires_in_seconds", clampedTtl)
                    if ("expiresInSeconds" in dlProps) put("expiresInSeconds", clampedTtl)
                }
                val res = mcpServersController.invokeToolDirect(
                    server,
                    presignDownloadTool?.name ?: PapiHostParsers.TOOL_VFS_PRESIGN_DOWNLOAD,
                    McpJsonRpcCodec.toJson(args),
                )
                when (res) {
                    is McpRepoResult.Success -> {
                        val presign = PapiHostParsers.parsePresignResult(res.value.combinedText(), "GET")
                        if (presign != null) {
                            if (copiedToShared) {
                                val record = PapiHostActiveShare(
                                    shareId = shareId,
                                    fileName = fileName,
                                    remotePath = sharePath,
                                    originalRemotePath = item.remotePath,
                                    url = presign.url,
                                    ttlSeconds = clampedTtl,
                                    expiresAt = presign.expiresAt,
                                    createdAtEpochMs = System.currentTimeMillis(),
                                    isRevocableCopy = true,
                                )
                                val updatedShares = withContext(Dispatchers.IO) {
                                    metaStore.update { meta ->
                                        meta.copy(activeShares = listOf(record) + meta.activeShares.filterNot { it.shareId == shareId })
                                    }.activeShares
                                }
                                state.update { it.copy(activeShares = updatedShares) }
                            }
                            state.update {
                                it.copy(
                                    pendingShareLink = PapiHostShareLinkState(
                                        fileName = fileName,
                                        remotePath = targetPath,
                                        url = presign.url,
                                        ttlSeconds = clampedTtl,
                                        expiresAt = presign.expiresAt,
                                        isRevocableCopy = copiedToShared,
                                        isServerManaged = false,
                                        shareId = if (copiedToShared) shareId else null,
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
                state.update { it.copy(isSyncingItem = false, activeSyncLabel = "") }
            }
        }
    }

    fun requestRevokeShare(share: PapiHostActiveShare) {
        val canRevokeServer = share.isServerManaged && share.shareId.isNotBlank()
        val canRevokeCopy = PapiHostSyncEngine.isRevocableSharePath(share.remotePath)
        if (!canRevokeServer && !canRevokeCopy) {
            onNotify("Only server-managed links or isolated shared copies can be revoked.")
            return
        }
        state.update { it.copy(pendingRevokeShare = share) }
    }

    fun confirmRevokeShare() {
        val share = state.value.pendingRevokeShare ?: return
        state.update { it.copy(pendingRevokeShare = null) }
        val server = state.value.selectedServer ?: return
        val denial = mcpRepository.toolInvocationDenialReason(McpToolRisk.MUTATING)
        if (denial != null) {
            onNotify(denial)
            return
        }
        val memberId = state.value.whoAmI?.memberId
        scope.launch {
            state.update { it.copy(isSyncingItem = true, activeSyncLabel = "Revoking ${share.fileName}…") }
            try {
                val res = if (share.isServerManaged && share.shareId.isNotBlank()) {
                    val revokeTool = findPreferredTool(
                        server.id,
                        PapiHostParsers.TOOL_SHARE_REVOKE,
                        PapiHostParsers.TOOL_SERVANT_SHARE_REVOKE,
                    )
                    val revokeProps = revokeTool?.let { schemaProperties(it.inputSchemaJson) }.orEmpty()
                    val args = buildMap<String, Any?> {
                        if (!memberId.isNullOrBlank()) {
                            if ("member_id" in revokeProps || revokeProps.isEmpty()) put("member_id", memberId)
                            if ("memberId" in revokeProps) put("memberId", memberId)
                        }
                        if ("shareId" in revokeProps) {
                            put("shareId", share.shareId)
                        } else {
                            put("share_id", share.shareId)
                        }
                    }
                    mcpServersController.invokeToolDirect(
                        server,
                        revokeTool?.name ?: PapiHostParsers.TOOL_SHARE_REVOKE,
                        McpJsonRpcCodec.toJson(args),
                        isMutating = true,
                    )
                } else {
                    if (!PapiHostSyncEngine.isRevocableSharePath(share.remotePath)) {
                        onNotify("Refused unsafe delete outside mobant/shared/.")
                        return@launch
                    }
                    val args = buildMap<String, Any?> {
                        if (!memberId.isNullOrBlank()) put("member_id", memberId)
                        put("path", share.remotePath)
                    }
                    mcpServersController.invokeToolDirect(
                        server,
                        PapiHostParsers.TOOL_VFS_DELETE,
                        McpJsonRpcCodec.toJson(args),
                        isMutating = true,
                    )
                }
                when (res) {
                    is McpRepoResult.Success -> {
                        val updated = withContext(Dispatchers.IO) {
                            metaStore.update { meta ->
                                meta.copy(activeShares = meta.activeShares.filterNot { it.shareId == share.shareId })
                            }.activeShares
                        }
                        state.update { it.copy(activeShares = updated) }
                        onNotify(
                            if (share.isServerManaged) {
                                "Revoked share link ${share.shareId}."
                            } else {
                                "Revoked shared copy for ${share.fileName}."
                            },
                        )
                    }
                    is McpRepoResult.Denied -> onNotify(res.reason)
                    is McpRepoResult.Error -> onNotify(res.message)
                }
            } finally {
                state.update { it.copy(isSyncingItem = false, activeSyncLabel = "") }
            }
        }
    }

    fun downloadStub(item: SyncPlanItem) {
        val server = state.value.selectedServer ?: return
        val memberId = state.value.whoAmI?.memberId
        val maxBytes = state.value.syncPolicy.maxFileBytes
        scope.launch {
            state.update { it.copy(isSyncingItem = true, activeSyncLabel = "Downloading ${item.relativePath.substringAfterLast('/')}…") }
            try {
                val presignDownloadTool = findPreferredTool(
                    server.id,
                    PapiHostParsers.TOOL_VFS_PRESIGN_DOWNLOAD,
                    PapiHostParsers.TOOL_SERVANT_VFS_PRESIGN_DOWNLOAD,
                )
                val dlProps = presignDownloadTool?.let { schemaProperties(it.inputSchemaJson) }.orEmpty()
                val args = buildMap<String, Any?> {
                    if (!memberId.isNullOrBlank()) {
                        if ("member_id" in dlProps || dlProps.isEmpty()) put("member_id", memberId)
                        if ("memberId" in dlProps) put("memberId", memberId)
                    }
                    put("path", item.remotePath)
                    if ("expires_in_seconds" in dlProps || dlProps.isEmpty()) put("expires_in_seconds", 600)
                    if ("expiresInSeconds" in dlProps) put("expiresInSeconds", 600)
                }
                val res = mcpServersController.invokeToolDirect(
                    server,
                    presignDownloadTool?.name ?: PapiHostParsers.TOOL_VFS_PRESIGN_DOWNLOAD,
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
                        state.update { it.copy(syncEntries = map.values.toList()) }
                    }
                    onNotify("Restored ${dest.name}.")
                    refreshSyncPlan()
                } else {
                    onNotify(dl.exceptionOrNull()?.message ?: "Download failed.")
                }
            } finally {
                state.update { it.copy(isSyncingItem = false, activeSyncLabel = "") }
            }
        }
    }

    private suspend fun runFullVfsList(
        server: McpServerEntity,
        memberId: String?,
        wsPrefix: String,
    ): Pair<List<PapiHostVfsEntry>, String?> {
        val listTool = findPreferredTool(
            server.id,
            PapiHostParsers.TOOL_VFS_LIST,
            PapiHostParsers.TOOL_SERVANT_VFS_LIST,
        )
        val props = listTool?.let { schemaProperties(it.inputSchemaJson) }.orEmpty()
        val remoteArgs = buildMap<String, Any?> {
            if (!memberId.isNullOrBlank()) {
                if ("member_id" in props || props.isEmpty()) put("member_id", memberId)
                if ("memberId" in props) put("memberId", memberId)
            }
            if ("prefix" in props || props.isEmpty()) put("prefix", wsPrefix)
        }
        val vfsRes = mcpServersController.invokeToolDirect(
            server,
            listTool?.name ?: PapiHostParsers.TOOL_VFS_LIST,
            McpJsonRpcCodec.toJson(remoteArgs),
        )
        if (vfsRes is McpRepoResult.Success) {
            val raw = vfsRes.value.combinedText()
            return PapiHostParsers.parseVfsList(raw) to PapiHostParsers.extractVfsCursor(raw)
        }
        if (vfsRes is McpRepoResult.Error && memberId.isNullOrBlank()) {
            onNotify("Note: vfs_list requires a member-scoped token or member_id (${vfsRes.message}).")
        }
        return emptyList<PapiHostVfsEntry>() to null
    }

    private suspend fun tryDeltaSync(
        server: McpServerEntity,
        changesTool: McpToolDefinition,
        memberId: String?,
        wsPrefix: String,
        sinceCursor: String,
        cachedRemote: List<PapiHostVfsEntry>,
    ): Pair<List<PapiHostVfsEntry>, String?>? {
        val props = schemaProperties(changesTool.inputSchemaJson)
        val cursorKey = when {
            "since_cursor" in props -> "since_cursor"
            "sinceCursor" in props -> "sinceCursor"
            "cursor" in props -> "cursor"
            else -> return null
        }
        val argsMap = buildMap<String, Any?> {
            if (!memberId.isNullOrBlank()) {
                if ("member_id" in props || props.isEmpty()) put("member_id", memberId)
                if ("memberId" in props) put("memberId", memberId)
            }
            if ("prefix" in props) put("prefix", wsPrefix)
            if ("include_deleted" in props) put("include_deleted", true)
            if ("includeDeleted" in props) put("includeDeleted", true)
            put(cursorKey, sinceCursor)
        }
        val argsJson = McpJsonRpcCodec.toJson(argsMap)
        if (!PapiHostParsers.validateArgumentsAgainstSchema(argsJson, changesTool.inputSchemaJson).isValid) {
            return null
        }
        val res = mcpServersController.invokeToolDirect(server, changesTool.name, argsJson)
        val raw = (res as? McpRepoResult.Success)?.value?.combinedText() ?: return null
        val parsed = PapiHostParsers.parseVfsChanges(raw) ?: return null
        val merged = PapiHostSyncEngine.applyDeltaChanges(cachedRemote, parsed.changes)
        return merged to (parsed.nextCursor ?: sinceCursor)
    }

    private suspend fun fetchRemoteStatsBatch(
        server: McpServerEntity,
        memberId: String?,
        paths: List<String>,
    ): Map<String, PapiHostVfsEntry> {
        val batchAllowed = state.value.syncCapabilities?.batchStat != false
        val batchTool = if (batchAllowed) {
            findPreferredTool(
                server.id,
                PapiHostParsers.TOOL_VFS_BATCH_STAT,
                PapiHostParsers.TOOL_SERVANT_VFS_BATCH_STAT,
            )
        } else {
            null
        }
        if (batchTool != null && paths.size > 1) {
            val props = schemaProperties(batchTool.inputSchemaJson)
            if ("paths" in props) {
                val argsMap = buildMap<String, Any?> {
                    if (!memberId.isNullOrBlank()) {
                        if ("member_id" in props || props.isEmpty()) put("member_id", memberId)
                        if ("memberId" in props) put("memberId", memberId)
                    }
                    put("paths", paths)
                }
                val argsJson = McpJsonRpcCodec.toJson(argsMap)
                if (PapiHostParsers.validateArgumentsAgainstSchema(argsJson, batchTool.inputSchemaJson).isValid) {
                    val res = mcpServersController.invokeToolDirect(server, batchTool.name, argsJson)
                    if (res is McpRepoResult.Success) {
                        val parsed = PapiHostParsers.parseVfsBatchStat(res.value.combinedText())
                        if (parsed.isNotEmpty()) return parsed
                    }
                }
            }
        }
        val statTool = findPreferredTool(
            server.id,
            PapiHostParsers.TOOL_VFS_STAT,
            PapiHostParsers.TOOL_SERVANT_VFS_STAT,
        )
        val statProps = statTool?.let { schemaProperties(it.inputSchemaJson) }.orEmpty()
        val out = linkedMapOf<String, PapiHostVfsEntry>()
        for (path in paths) {
            val statArgs = buildMap<String, Any?> {
                if (!memberId.isNullOrBlank()) {
                    if ("member_id" in statProps || statProps.isEmpty()) put("member_id", memberId)
                    if ("memberId" in statProps) put("memberId", memberId)
                }
                put("path", path)
            }
            val statRes = mcpServersController.invokeToolDirect(
                server,
                statTool?.name ?: PapiHostParsers.TOOL_VFS_STAT,
                McpJsonRpcCodec.toJson(statArgs),
            )
            val entry = (statRes as? McpRepoResult.Success)?.value?.combinedText()?.let(PapiHostParsers::parseVfsStat)
            if (entry != null) out[path] = entry
        }
        return out
    }

    private suspend fun tryCreateServerShare(
        server: McpServerEntity,
        memberId: String?,
        remotePath: String,
        fileName: String,
        ttlSeconds: Int,
    ): PapiHostActiveShare? {
        if (state.value.syncCapabilities?.revocableShares == false) return null
        val shareTool = findPreferredTool(
            server.id,
            PapiHostParsers.TOOL_SHARE_CREATE,
            PapiHostParsers.TOOL_SERVANT_SHARE_CREATE,
        ) ?: return null
        val props = schemaProperties(shareTool.inputSchemaJson)
        val pathKey = listOf("path_or_prefix", "pathOrPrefix", "path").firstOrNull { it in props } ?: return null
        val argsMap = buildMap<String, Any?> {
            if (!memberId.isNullOrBlank()) {
                if ("member_id" in props || props.isEmpty()) put("member_id", memberId)
                if ("memberId" in props) put("memberId", memberId)
            }
            put(pathKey, remotePath)
            if ("expires_in_seconds" in props) put("expires_in_seconds", ttlSeconds)
            if ("expiresInSeconds" in props) put("expiresInSeconds", ttlSeconds)
            if ("disposition" in props) put("disposition", "attachment")
            if ("label" in props) put("label", "MOBANT: ${fileName.take(100)}")
        }
        val argsJson = McpJsonRpcCodec.toJson(argsMap)
        if (!PapiHostParsers.validateArgumentsAgainstSchema(argsJson, shareTool.inputSchemaJson).isValid) {
            return null
        }
        val res = mcpServersController.invokeToolDirect(server, shareTool.name, argsJson, isMutating = true)
        val raw = (res as? McpRepoResult.Success)?.value?.combinedText() ?: return null
        return PapiHostParsers.parseShareCreate(raw, fallbackFileName = fileName, fallbackPath = remotePath)
    }

    private suspend fun tryCopyToSharedPath(
        server: McpServerEntity,
        memberId: String?,
        sourcePath: String,
        destPath: String,
        ttlSeconds: Int,
    ): Boolean {
        val copyTool = findCachedTool(server.id, PapiHostParsers.TOOL_VFS_COPY) ?: return false
        val props = schemaProperties(copyTool.inputSchemaJson)
        val srcKey = listOf("source_path", "source", "src", "from").firstOrNull { it in props } ?: return false
        val dstKey = listOf("dest_path", "destination", "dest", "to", "target_path").firstOrNull { it in props } ?: return false
        val argsMap = buildMap<String, Any?> {
            if (!memberId.isNullOrBlank() && "member_id" in props) put("member_id", memberId)
            put(srcKey, sourcePath)
            put(dstKey, destPath)
            if ("ttl_seconds" in props) put("ttl_seconds", ttlSeconds)
        }
        val argsJson = McpJsonRpcCodec.toJson(argsMap)
        if (!PapiHostParsers.validateArgumentsAgainstSchema(argsJson, copyTool.inputSchemaJson).isValid) {
            return false
        }
        val res = mcpServersController.invokeToolDirect(server, copyTool.name, argsJson, isMutating = true)
        return res is McpRepoResult.Success
    }

    private suspend fun findPreferredTool(serverId: Long, vararg toolNames: String): McpToolDefinition? {
        val caps = mcpRepository.observeCapabilities(serverId).first()
        for (toolName in toolNames) {
            val entity = caps.firstOrNull { it.kind == McpCapabilityKind.TOOL.name && it.name == toolName }
            if (entity != null) return McpRepository.entityToTool(entity)
        }
        return null
    }

    private suspend fun findCachedTool(serverId: Long, toolName: String): McpToolDefinition? =
        findPreferredTool(serverId, toolName)

    private fun schemaProperties(inputSchemaJson: String): Set<String> {
        val map = McpJsonRpcCodec.parseObjectMap(inputSchemaJson) ?: return emptySet()
        return (map["properties"] as? Map<*, *>)?.keys?.mapNotNull { it?.toString() }?.toSet().orEmpty()
    }

    private fun resolveWorkspaceFile(relativePath: String): File? =
        runCatching { mcpRepository.storageEngine.resolveFile(relativePath) }.getOrNull()

    private fun isScannableTextFile(fileName: String): Boolean {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        return ext in setOf("txt", "md", "markdown", "json", "csv", "yaml", "yml", "xml", "log", "ini", "toml")
    }
}
