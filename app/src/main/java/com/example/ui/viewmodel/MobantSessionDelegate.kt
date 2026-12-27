package com.example.ui.viewmodel

import android.app.Application
import com.example.core.profile.UserProfileLevel
import com.example.core.session.ActiveSessionState
import com.example.core.session.LocalUserSummary
import com.example.core.session.SessionActionResult
import com.example.core.session.SessionManager
import com.example.core.session.WorkspaceAction
import com.example.core.session.WorkspaceMemberSummary
import com.example.core.session.WorkspaceRbacPolicy
import com.example.core.session.WorkspaceRole
import com.example.core.session.WorkspaceSummary
import com.example.data.local.WorkspaceArtifactEntity
import com.example.data.remote.RemoteSecretVault
import com.example.data.repository.MobantRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Coordinates local multi-user sessions, workspace switching, RBAC guards,
 * PIN/biometric locks, and cross-workspace copy/move operations for [MobantViewModel].
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal class MobantSessionDelegate(
    private val application: Application,
    private val scope: CoroutineScope,
    private val sessionManager: SessionManager,
    private val repository: MobantRepository,
    private val workspaceDelegate: MobantWorkspaceDelegate,
    private val onWorkspaceFoldersRefreshed: (List<String>) -> Unit,
    private val emitMessage: (UiMessage) -> Unit,
) {
    val sessionState: StateFlow<ActiveSessionState> = sessionManager.activeSession

    val localUsers: StateFlow<List<LocalUserSummary>> = sessionManager.users.stateIn(
        scope = scope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList(),
    )

    val allWorkspaces: StateFlow<List<WorkspaceSummary>> = sessionManager.allWorkspaces.stateIn(
        scope = scope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList(),
    )

    val accessibleWorkspaces: StateFlow<List<WorkspaceSummary>> = sessionManager.activeSession
        .map { it.activeUserId }
        .distinctUntilChanged()
        .flatMapLatest { userId -> sessionManager.observeAccessibleWorkspaces(userId) }
        .stateIn(
            scope = scope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList(),
        )

    @Volatile
    private var lastActivityRecordedMs: Long = 0L

    fun observeWorkspaceMembers(workspaceId: Long): Flow<List<WorkspaceMemberSummary>> =
        sessionManager.observeWorkspaceMembers(workspaceId)

    suspend fun initialize(): ActiveSessionState = sessionManager.initialize()

    fun checkPermissionOrNotify(action: WorkspaceAction): Boolean {
        val role = sessionState.value.activeRole
        val denial = WorkspaceRbacPolicy.denialReason(role, action)
        if (denial != null) {
            emitMessage(UiMessage.Snackbar(denial))
            return false
        }
        return true
    }

    fun recordSessionActivity() {
        val current = sessionState.value
        if (!current.isInitialized || current.isLocked) return
        val now = System.currentTimeMillis()
        if (now - lastActivityRecordedMs < 15_000L) return
        lastActivityRecordedMs = now
        scope.launch {
            sessionManager.recordActivity()
        }
    }

    fun checkAutoLockIfIdle() {
        if (!sessionState.value.isInitialized) return
        scope.launch {
            sessionManager.checkAutoLockIfIdle()
        }
    }

    fun lockSession() {
        scope.launch {
            val user = sessionState.value.activeUser
            if (user?.hasPin != true && user?.biometricEnabled != true) {
                emitMessage(UiMessage.Snackbar("Set a PIN on this profile to enable locking."))
                return@launch
            }
            sessionManager.lockActiveSession()
        }
    }

    fun unlockWithPin(pin: String, onResult: (String?) -> Unit = {}) {
        scope.launch {
            when (val res = sessionManager.unlockWithPin(pin)) {
                is SessionActionResult.Success -> {
                    lastActivityRecordedMs = System.currentTimeMillis()
                    onResult(null)
                }
                is SessionActionResult.Denied -> onResult(res.reason)
                is SessionActionResult.Error -> onResult(res.message)
            }
        }
    }

    fun unlockViaBiometric() {
        scope.launch {
            when (val res = sessionManager.unlockViaBiometric()) {
                is SessionActionResult.Success -> {
                    lastActivityRecordedMs = System.currentTimeMillis()
                }
                is SessionActionResult.Denied -> emitMessage(UiMessage.Snackbar(res.reason))
                is SessionActionResult.Error -> emitMessage(UiMessage.Snackbar(res.message))
            }
        }
    }

    fun switchUser(userId: Long, pin: String? = null, onResult: (String?) -> Unit = {}) {
        scope.launch {
            val previousWorkspaceId = sessionState.value.activeWorkspaceId
            when (val res = sessionManager.switchUser(userId, pin)) {
                is SessionActionResult.Success -> {
                    lastActivityRecordedMs = System.currentTimeMillis()
                    val session = res.value
                    session.activeUser?.let { user ->
                        if (!session.isLocked) {
                            repository.setBaseProfile(user.roleDefaultTier, clearOverrides = false)
                        }
                    }
                    if (session.activeWorkspaceId != previousWorkspaceId) {
                        val folders = workspaceDelegate.onWorkspaceSwitched()
                        onWorkspaceFoldersRefreshed(folders)
                    }
                    if (!session.isLocked) {
                        val name = session.activeUser?.displayName ?: "Operator"
                        emitMessage(UiMessage.Snackbar("Switched to $name"))
                    }
                    onResult(null)
                }
                is SessionActionResult.Denied -> onResult(res.reason)
                is SessionActionResult.Error -> {
                    emitMessage(UiMessage.Snackbar(res.message))
                    onResult(res.message)
                }
            }
        }
    }

    fun switchWorkspace(workspaceId: Long) {
        if (workspaceId == sessionState.value.activeWorkspaceId) return
        scope.launch {
            when (val res = sessionManager.switchWorkspace(workspaceId)) {
                is SessionActionResult.Success -> {
                    val folders = workspaceDelegate.onWorkspaceSwitched()
                    onWorkspaceFoldersRefreshed(folders)
                    val ws = res.value.activeWorkspace
                    emitMessage(UiMessage.Snackbar("Switched to ${ws?.name ?: "workspace"} (${res.value.activeRole.displayName})"))
                }
                is SessionActionResult.Denied -> emitMessage(UiMessage.Snackbar(res.reason))
                is SessionActionResult.Error -> emitMessage(UiMessage.Snackbar(res.message))
            }
        }
    }

    fun createLocalUser(
        displayName: String,
        avatarColorKey: String,
        defaultTier: UserProfileLevel,
        pin: String?,
        biometricEnabled: Boolean,
        autoLockMinutes: Int,
        grantDefaultWorkspaceRole: WorkspaceRole = WorkspaceRole.EDITOR,
        onComplete: (String?) -> Unit = {},
    ) {
        scope.launch {
            when (
                val res = sessionManager.createLocalUser(
                    displayName = displayName,
                    avatarColorKey = avatarColorKey,
                    defaultTier = defaultTier,
                    pin = pin,
                    biometricEnabled = biometricEnabled,
                    autoLockMinutes = autoLockMinutes,
                    grantDefaultWorkspaceRole = grantDefaultWorkspaceRole,
                )
            ) {
                is SessionActionResult.Success -> {
                    emitMessage(UiMessage.Snackbar("Created user ${res.value.displayName}"))
                    onComplete(null)
                }
                is SessionActionResult.Denied -> onComplete(res.reason)
                is SessionActionResult.Error -> onComplete(res.message)
            }
        }
    }

    fun updateUserLock(
        userId: Long,
        newPin: String?,
        biometricEnabled: Boolean,
        autoLockMinutes: Int,
        onComplete: (String?) -> Unit = {},
    ) {
        scope.launch {
            when (val res = sessionManager.updateUserLock(userId, newPin, biometricEnabled, autoLockMinutes)) {
                is SessionActionResult.Success -> {
                    emitMessage(UiMessage.Snackbar("Updated lock settings"))
                    onComplete(null)
                }
                is SessionActionResult.Denied -> onComplete(res.reason)
                is SessionActionResult.Error -> onComplete(res.message)
            }
        }
    }

    fun createWorkspace(
        name: String,
        accentColorKey: String,
        switchImmediately: Boolean = true,
        onComplete: (String?) -> Unit = {},
    ) {
        scope.launch {
            when (val res = sessionManager.createWorkspace(name, accentColorKey)) {
                is SessionActionResult.Success -> {
                    val created = res.value
                    if (switchImmediately) {
                        sessionManager.switchWorkspace(created.id)
                        val folders = workspaceDelegate.onWorkspaceSwitched()
                        onWorkspaceFoldersRefreshed(folders)
                    }
                    emitMessage(UiMessage.Snackbar("Created workspace ${created.name}"))
                    onComplete(null)
                }
                is SessionActionResult.Denied -> onComplete(res.reason)
                is SessionActionResult.Error -> onComplete(res.message)
            }
        }
    }

    fun renameWorkspace(
        workspaceId: Long,
        newName: String,
        newAccentColorKey: String,
        onComplete: (String?) -> Unit = {},
    ) {
        scope.launch {
            when (val res = sessionManager.renameWorkspace(workspaceId, newName, newAccentColorKey)) {
                is SessionActionResult.Success -> {
                    emitMessage(UiMessage.Snackbar("Updated workspace"))
                    onComplete(null)
                }
                is SessionActionResult.Denied -> onComplete(res.reason)
                is SessionActionResult.Error -> onComplete(res.message)
            }
        }
    }

    fun assignMemberRole(
        workspaceId: Long,
        targetUserId: Long,
        newRole: WorkspaceRole,
    ) {
        scope.launch {
            when (val res = sessionManager.assignMemberRole(workspaceId, targetUserId, newRole)) {
                is SessionActionResult.Success -> {
                    emitMessage(UiMessage.Snackbar("Updated role to ${newRole.displayName}"))
                }
                is SessionActionResult.Denied -> emitMessage(UiMessage.Snackbar(res.reason))
                is SessionActionResult.Error -> emitMessage(UiMessage.Snackbar(res.message))
            }
        }
    }

    fun removeMember(workspaceId: Long, targetUserId: Long) {
        scope.launch {
            when (val res = sessionManager.removeMember(workspaceId, targetUserId)) {
                is SessionActionResult.Success -> {
                    emitMessage(UiMessage.Snackbar("Removed member from workspace"))
                }
                is SessionActionResult.Denied -> emitMessage(UiMessage.Snackbar(res.reason))
                is SessionActionResult.Error -> emitMessage(UiMessage.Snackbar(res.message))
            }
        }
    }

    fun deleteWorkspace(workspace: WorkspaceSummary) {
        scope.launch {
            val wasActive = sessionState.value.activeWorkspaceId == workspace.id
            when (val res = sessionManager.deleteWorkspace(workspace.id)) {
                is SessionActionResult.Success -> {
                    withContext(Dispatchers.IO) {
                        if (workspace.storageSubdir.isNotBlank()) {
                            repository.storageEngine.deleteWorkspaceDir(workspace.storageSubdir)
                        }
                        runCatching {
                            val vault = RemoteSecretVault(application)
                            localUsers.value.forEach { user ->
                                vault.deleteAliasesWithPrefix(
                                    RemoteSecretVault.workspacePrefix(user.id, workspace.id),
                                )
                            }
                        }
                    }
                    if (wasActive) {
                        val folders = workspaceDelegate.onWorkspaceSwitched()
                        onWorkspaceFoldersRefreshed(folders)
                    }
                    emitMessage(UiMessage.Snackbar("Deleted workspace ${workspace.name}"))
                }
                is SessionActionResult.Denied -> emitMessage(UiMessage.Snackbar(res.reason))
                is SessionActionResult.Error -> emitMessage(UiMessage.Snackbar(res.message))
            }
        }
    }

    fun copyArtifactToWorkspace(artifact: WorkspaceArtifactEntity, targetWorkspace: WorkspaceSummary) {
        if (!checkPermissionOrNotify(WorkspaceAction.COPY_TO_ANOTHER_WORKSPACE)) return
        if (!WorkspaceRbacPolicy.isAllowed(targetWorkspace.role, WorkspaceAction.WRITE_CONTENT)) {
            emitMessage(UiMessage.Snackbar("You have read-only access in ${targetWorkspace.name}."))
            return
        }
        scope.launch {
            val copied = repository.copyArtifactToWorkspace(artifact, targetWorkspace)
            if (copied != null) {
                emitMessage(UiMessage.Snackbar("Copied ${artifact.name} to ${targetWorkspace.name}"))
            } else {
                emitMessage(UiMessage.Snackbar("Could not copy ${artifact.name} to ${targetWorkspace.name}"))
            }
        }
    }

    fun moveArtifactToWorkspace(artifact: WorkspaceArtifactEntity, targetWorkspace: WorkspaceSummary) {
        if (!checkPermissionOrNotify(WorkspaceAction.DELETE_CONTENT)) return
        if (!WorkspaceRbacPolicy.isAllowed(targetWorkspace.role, WorkspaceAction.WRITE_CONTENT)) {
            emitMessage(UiMessage.Snackbar("You have read-only access in ${targetWorkspace.name}."))
            return
        }
        scope.launch {
            val moved = repository.moveArtifactToWorkspace(artifact, targetWorkspace)
            if (moved != null) {
                emitMessage(UiMessage.Snackbar("Moved ${artifact.name} to ${targetWorkspace.name}"))
            } else {
                emitMessage(UiMessage.Snackbar("Could not move ${artifact.name} to ${targetWorkspace.name}"))
            }
        }
    }
}
