package com.example.core.session

import android.content.Context
import com.example.core.profile.UserProfileLevel
import com.example.data.local.LocalUserDao
import com.example.data.local.LocalUserEntity
import com.example.data.local.MobantDatabase
import com.example.data.local.WorkspaceDao
import com.example.data.local.WorkspaceEntity
import com.example.data.local.WorkspaceMembershipDao
import com.example.data.local.WorkspaceMembershipEntity
import com.example.data.repository.MobantPreferencesStore
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

interface SessionPreferencesAdapter {
    suspend fun readActiveUserId(): Long
    suspend fun readActiveWorkspaceId(): Long
    suspend fun readLastActivityMs(): Long
    suspend fun saveSelection(userId: Long, workspaceId: Long, activityMs: Long)
    suspend fun updateLastActivity(activityMs: Long)
}

private class DataStoreSessionPreferencesAdapter(
    private val store: MobantPreferencesStore,
) : SessionPreferencesAdapter {
    override suspend fun readActiveUserId(): Long = store.activeUserIdPreference.first()
    override suspend fun readActiveWorkspaceId(): Long = store.activeWorkspaceIdPreference.first()
    override suspend fun readLastActivityMs(): Long = store.lastSessionActivityMsPreference.first()
    override suspend fun saveSelection(userId: Long, workspaceId: Long, activityMs: Long) {
        store.saveActiveSessionSelection(userId, workspaceId, activityMs)
    }
    override suspend fun updateLastActivity(activityMs: Long) {
        store.updateLastSessionActivityMs(activityMs)
    }
}

sealed interface SessionActionResult<out T> {
    data class Success<T>(val value: T) : SessionActionResult<T>
    data class Denied(val reason: String) : SessionActionResult<Nothing>
    data class Error(val message: String) : SessionActionResult<Nothing>
}

/**
 * Local-only multi-user & multi-workspace session coordinator.
 *
 * Manages active operator selection, workspace membership/RBAC enforcement,
 * optional salted PBKDF2-SHA256 PIN locking, and idle auto-lock checks.
 */
class SessionManager(
    private val userDao: LocalUserDao,
    private val workspaceDao: WorkspaceDao,
    private val membershipDao: WorkspaceMembershipDao,
    private val prefs: SessionPreferencesAdapter,
    private val clockMs: () -> Long = System::currentTimeMillis,
) {
    constructor(context: Context, db: MobantDatabase = MobantDatabase.getInstance(context)) : this(
        userDao = db.localUserDao(),
        workspaceDao = db.workspaceDao(),
        membershipDao = db.workspaceMembershipDao(),
        prefs = DataStoreSessionPreferencesAdapter(MobantPreferencesStore(context.applicationContext)),
    )

    private val mutex = Mutex()
    private val _activeSession = MutableStateFlow(ActiveSessionState())
    val activeSession: StateFlow<ActiveSessionState> = _activeSession.asStateFlow()

    val users: Flow<List<LocalUserSummary>> = userDao.observeAll().map { list ->
        list.map { it.toSummary() }
    }

    val allWorkspaces: Flow<List<WorkspaceSummary>> = combine(
        workspaceDao.observeAll(),
        membershipDao.observeAll(),
        _activeSession,
    ) { workspaces, memberships, session ->
        val byWorkspace = memberships.groupBy { it.workspaceId }
        workspaces.map { ws ->
            val members = byWorkspace[ws.id].orEmpty()
            val role = members.firstOrNull { it.userId == session.activeUserId }?.let {
                WorkspaceRole.fromStored(it.role)
            } ?: WorkspaceRole.VIEWER
            ws.toSummary(role = role, memberCount = members.size.coerceAtLeast(1))
        }
    }

    fun observeAccessibleWorkspaces(userId: Long): Flow<List<WorkspaceSummary>> = combine(
        workspaceDao.observeForUser(userId),
        membershipDao.observeAll(),
    ) { workspaces, memberships ->
        val byWorkspace = memberships.groupBy { it.workspaceId }
        workspaces.map { ws ->
            val members = byWorkspace[ws.id].orEmpty()
            val role = members.firstOrNull { it.userId == userId }?.let {
                WorkspaceRole.fromStored(it.role)
            } ?: WorkspaceRole.VIEWER
            ws.toSummary(role = role, memberCount = members.size.coerceAtLeast(1))
        }
    }

    fun observeWorkspaceMembers(workspaceId: Long): Flow<List<WorkspaceMemberSummary>> = combine(
        membershipDao.observeForWorkspace(workspaceId),
        userDao.observeAll(),
    ) { memberships, users ->
        val userMap = users.associateBy { it.id }
        memberships.mapNotNull { member ->
            val user = userMap[member.userId] ?: return@mapNotNull null
            WorkspaceMemberSummary(
                workspaceId = member.workspaceId,
                userId = member.userId,
                displayName = user.displayName,
                avatarColorKey = user.avatarColorKey,
                role = WorkspaceRole.fromStored(member.role),
                joinedAtEpochMs = member.joinedAtEpochMs,
            )
        }
    }

    suspend fun initialize(): ActiveSessionState = mutex.withLock {
        val now = clockMs()
        ensureDefaultsLocked(now)

        val savedUserId = prefs.readActiveUserId()
        val savedWorkspaceId = prefs.readActiveWorkspaceId()
        val lastActivityMs = prefs.readLastActivityMs()

        val allUsers = userDao.getAllSync()
        val resolvedUser = allUsers.firstOrNull { it.id == savedUserId }
            ?: allUsers.firstOrNull { it.id == SessionDefaults.DEFAULT_USER_ID }
            ?: allUsers.first()

        val resolvedWorkspaceAndRole = resolveWorkspaceForUserLocked(resolvedUser.id, savedWorkspaceId)
        val shouldLock = resolvedUser.pinHashBase64.isNotBlank() &&
            resolvedUser.autoLockMinutes > 0 &&
            lastActivityMs > 0L &&
            (now - lastActivityMs) >= resolvedUser.autoLockMinutes * 60_000L

        val session = ActiveSessionState(
            isInitialized = true,
            activeUser = resolvedUser.toSummary(),
            activeWorkspace = resolvedWorkspaceAndRole.first,
            activeRole = resolvedWorkspaceAndRole.second,
            isLocked = shouldLock,
            lastActivityEpochMs = now,
        )
        _activeSession.value = session
        prefs.saveSelection(resolvedUser.id, resolvedWorkspaceAndRole.first.id, now)
        session
    }

    suspend fun switchUser(userId: Long, pin: String? = null): SessionActionResult<ActiveSessionState> = mutex.withLock {
        val now = clockMs()
        val target = userDao.getById(userId)
            ?: return@withLock SessionActionResult.Error("Selected user profile no longer exists.")

        val hasPin = target.pinHashBase64.isNotBlank()
        val verified = when {
            !hasPin -> true
            pin == null -> false
            else -> LocalAuthHasher.verifyPin(pin, target.pinHashBase64, target.pinSaltBase64)
        }

        if (hasPin && pin != null && !verified) {
            return@withLock SessionActionResult.Denied("Incorrect PIN for ${target.displayName}.")
        }

        val (workspace, role) = resolveWorkspaceForUserLocked(target.id, _activeSession.value.activeWorkspaceId)
        userDao.markActive(target.id, now)
        val session = ActiveSessionState(
            isInitialized = true,
            activeUser = target.copy(lastActiveAtEpochMs = now).toSummary(),
            activeWorkspace = workspace,
            activeRole = role,
            isLocked = hasPin && !verified,
            lastActivityEpochMs = now,
        )
        _activeSession.value = session
        prefs.saveSelection(target.id, workspace.id, now)
        SessionActionResult.Success(session)
    }

    suspend fun unlockWithPin(pin: String): SessionActionResult<ActiveSessionState> = mutex.withLock {
        val currentUser = userDao.getById(_activeSession.value.activeUserId)
            ?: return@withLock SessionActionResult.Error("Active user not found.")
        if (currentUser.pinHashBase64.isBlank()) {
            val unlocked = _activeSession.value.copy(isLocked = false, lastActivityEpochMs = clockMs())
            _activeSession.value = unlocked
            return@withLock SessionActionResult.Success(unlocked)
        }
        val ok = LocalAuthHasher.verifyPin(pin, currentUser.pinHashBase64, currentUser.pinSaltBase64)
        if (!ok) return@withLock SessionActionResult.Denied("Incorrect PIN. Please try again.")
        val now = clockMs()
        val unlocked = _activeSession.value.copy(isLocked = false, lastActivityEpochMs = now)
        _activeSession.value = unlocked
        prefs.updateLastActivity(now)
        SessionActionResult.Success(unlocked)
    }

    suspend fun unlockViaBiometric(): SessionActionResult<ActiveSessionState> = mutex.withLock {
        val currentUser = userDao.getById(_activeSession.value.activeUserId)
            ?: return@withLock SessionActionResult.Error("Active user not found.")
        if (!currentUser.biometricEnabled) {
            return@withLock SessionActionResult.Denied("Biometric unlock is not enabled for this profile.")
        }
        val now = clockMs()
        val unlocked = _activeSession.value.copy(isLocked = false, lastActivityEpochMs = now)
        _activeSession.value = unlocked
        prefs.updateLastActivity(now)
        SessionActionResult.Success(unlocked)
    }

    suspend fun lockActiveSession() = mutex.withLock {
        val current = _activeSession.value
        if (current.activeUser?.hasPin == true || current.activeUser?.biometricEnabled == true) {
            _activeSession.value = current.copy(isLocked = true)
        }
    }

    suspend fun recordActivity() = mutex.withLock {
        val now = clockMs()
        val current = _activeSession.value
        if (!current.isLocked) {
            _activeSession.value = current.copy(lastActivityEpochMs = now)
            prefs.updateLastActivity(now)
        }
    }

    suspend fun checkAutoLockIfIdle(): Boolean = mutex.withLock {
        val current = _activeSession.value
        val user = current.activeUser ?: return@withLock false
        if (current.isLocked || user.autoLockMinutes <= 0 || !user.hasPin) return@withLock false
        val elapsedMs = clockMs() - current.lastActivityEpochMs
        if (elapsedMs >= user.autoLockMinutes * 60_000L) {
            _activeSession.value = current.copy(isLocked = true)
            return@withLock true
        }
        false
    }

    suspend fun switchWorkspace(workspaceId: Long): SessionActionResult<ActiveSessionState> = mutex.withLock {
        val current = _activeSession.value
        val userId = current.activeUserId
        val workspace = workspaceDao.getById(workspaceId)
            ?: return@withLock SessionActionResult.Error("Workspace no longer exists.")
        val membership = membershipDao.getMembership(workspaceId, userId)
            ?: return@withLock SessionActionResult.Denied("Active user does not belong to ${workspace.name}.")
        val now = clockMs()
        val role = WorkspaceRole.fromStored(membership.role)
        val count = membershipDao.countMembers(workspaceId).coerceAtLeast(1)
        val updated = current.copy(
            isInitialized = true,
            activeWorkspace = workspace.toSummary(role = role, memberCount = count),
            activeRole = role,
            lastActivityEpochMs = now,
        )
        _activeSession.value = updated
        prefs.saveSelection(userId, workspaceId, now)
        SessionActionResult.Success(updated)
    }

    suspend fun createLocalUser(
        displayName: String,
        avatarColorKey: String = "indigo",
        defaultTier: UserProfileLevel = UserProfileLevel.MEMBER,
        pin: String? = null,
        biometricEnabled: Boolean = false,
        autoLockMinutes: Int = 0,
        grantDefaultWorkspaceRole: WorkspaceRole = WorkspaceRole.EDITOR,
    ): SessionActionResult<LocalUserSummary> = mutex.withLock {
        val trimmedName = displayName.trim()
        if (trimmedName.isEmpty()) {
            return@withLock SessionActionResult.Error("Display name cannot be empty.")
        }
        val pinRecord = if (!pin.isNullOrBlank()) {
            if (!LocalAuthHasher.isValidPinFormat(pin)) {
                return@withLock SessionActionResult.Error("PIN must be 4 to 8 digits.")
            }
            LocalAuthHasher.hashPin(pin)
        } else {
            null
        }
        val now = clockMs()
        val entity = LocalUserEntity(
            userUid = UUID.randomUUID().toString(),
            displayName = trimmedName.take(48),
            avatarColorKey = AvatarAndAccentPalette.normalize(avatarColorKey, "indigo"),
            roleDefaultTier = defaultTier.name,
            pinHashBase64 = pinRecord?.hashBase64.orEmpty(),
            pinSaltBase64 = pinRecord?.saltBase64.orEmpty(),
            biometricEnabled = biometricEnabled && pinRecord != null,
            isAdmin = false,
            autoLockMinutes = autoLockMinutes.coerceAtLeast(0),
            createdAtEpochMs = now,
            lastActiveAtEpochMs = now,
        )
        val newUserId = userDao.insert(entity)
        val defaultWs = workspaceDao.getById(SessionDefaults.DEFAULT_WORKSPACE_ID)
        if (defaultWs != null) {
            membershipDao.insertIgnore(
                WorkspaceMembershipEntity(
                    workspaceId = defaultWs.id,
                    userId = newUserId,
                    role = grantDefaultWorkspaceRole.name,
                    joinedAtEpochMs = now,
                ),
            )
        }
        SessionActionResult.Success(entity.copy(id = newUserId).toSummary())
    }

    suspend fun updateUserLock(
        userId: Long,
        newPin: String?,
        biometricEnabled: Boolean,
        autoLockMinutes: Int,
    ): SessionActionResult<Unit> = mutex.withLock {
        val user = userDao.getById(userId)
            ?: return@withLock SessionActionResult.Error("User not found.")
        val hash: String
        val salt: String
        when {
            newPin == null -> {
                hash = user.pinHashBase64
                salt = user.pinSaltBase64
            }
            newPin.isBlank() -> {
                hash = ""
                salt = ""
            }
            else -> {
                if (!LocalAuthHasher.isValidPinFormat(newPin)) {
                    return@withLock SessionActionResult.Error("PIN must be 4 to 8 digits.")
                }
                val record = LocalAuthHasher.hashPin(newPin)
                hash = record.hashBase64
                salt = record.saltBase64
            }
        }
        val allowBio = biometricEnabled && hash.isNotBlank()
        val safeAutoLock = if (hash.isNotBlank()) autoLockMinutes.coerceAtLeast(0) else 0
        userDao.updateLockCredentials(userId, hash, salt, allowBio)
        userDao.updateAutoLockMinutes(userId, safeAutoLock)
        if (_activeSession.value.activeUserId == userId) {
            val refreshed = userDao.getById(userId)
            if (refreshed != null) {
                _activeSession.value = _activeSession.value.copy(activeUser = refreshed.toSummary())
            }
        }
        SessionActionResult.Success(Unit)
    }

    suspend fun createWorkspace(
        name: String,
        accentColorKey: String = "sky",
    ): SessionActionResult<WorkspaceSummary> = mutex.withLock {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) {
            return@withLock SessionActionResult.Error("Workspace name cannot be empty.")
        }
        val now = clockMs()
        val existingSlugs = workspaceDao.getAllSync().map { it.slug }.toSet()
        val uid = UUID.randomUUID().toString()
        val slug = WorkspaceSlugUtil.uniqueSlug(trimmed, existingSlugs)
        val subdir = WorkspaceSlugUtil.storageSubdirFor(uid)
        val creatorId = _activeSession.value.activeUserId
        val entity = WorkspaceEntity(
            workspaceUid = uid,
            name = trimmed.take(48),
            slug = slug,
            accentColorKey = AvatarAndAccentPalette.normalize(accentColorKey, "sky"),
            isDefault = false,
            storageSubdir = subdir,
            createdByUserId = creatorId,
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
        )
        val wsId = workspaceDao.insert(entity)
        membershipDao.upsert(
            WorkspaceMembershipEntity(
                workspaceId = wsId,
                userId = creatorId,
                role = WorkspaceRole.OWNER.name,
                joinedAtEpochMs = now,
            ),
        )
        SessionActionResult.Success(entity.copy(id = wsId).toSummary(role = WorkspaceRole.OWNER, memberCount = 1))
    }

    suspend fun renameWorkspace(
        workspaceId: Long,
        newName: String,
        newAccentColorKey: String,
    ): SessionActionResult<Unit> = mutex.withLock {
        val current = _activeSession.value
        val membership = membershipDao.getMembership(workspaceId, current.activeUserId)
        val role = membership?.let { WorkspaceRole.fromStored(it.role) } ?: WorkspaceRole.VIEWER
        val denial = WorkspaceRbacPolicy.denialReason(role, WorkspaceAction.MANAGE_WORKSPACE)
        if (denial != null) return@withLock SessionActionResult.Denied(denial)

        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return@withLock SessionActionResult.Error("Workspace name cannot be empty.")
        val existing = workspaceDao.getById(workspaceId)
            ?: return@withLock SessionActionResult.Error("Workspace not found.")
        val otherSlugs = workspaceDao.getAllSync().filter { it.id != workspaceId }.map { it.slug }.toSet()
        val slug = WorkspaceSlugUtil.uniqueSlug(trimmed, otherSlugs)
        val color = AvatarAndAccentPalette.normalize(newAccentColorKey, existing.accentColorKey)
        val now = clockMs()
        workspaceDao.updateMetadata(workspaceId, trimmed.take(48), slug, color, now)
        if (current.activeWorkspaceId == workspaceId) {
            val refreshed = workspaceDao.getById(workspaceId)
            if (refreshed != null) {
                val count = membershipDao.countMembers(workspaceId).coerceAtLeast(1)
                _activeSession.value = current.copy(activeWorkspace = refreshed.toSummary(role = role, memberCount = count))
            }
        }
        SessionActionResult.Success(Unit)
    }

    suspend fun assignMemberRole(
        workspaceId: Long,
        targetUserId: Long,
        newRole: WorkspaceRole,
    ): SessionActionResult<Unit> = mutex.withLock {
        val actorMembership = membershipDao.getMembership(workspaceId, _activeSession.value.activeUserId)
        val actorRole = actorMembership?.let { WorkspaceRole.fromStored(it.role) } ?: WorkspaceRole.VIEWER
        val denial = WorkspaceRbacPolicy.denialReason(actorRole, WorkspaceAction.MANAGE_MEMBERS)
        if (denial != null) return@withLock SessionActionResult.Denied(denial)

        val existing = membershipDao.getMembership(workspaceId, targetUserId)
        if (existing != null &&
            WorkspaceRole.fromStored(existing.role) == WorkspaceRole.OWNER &&
            newRole != WorkspaceRole.OWNER &&
            membershipDao.countOwners(workspaceId) <= 1
        ) {
            return@withLock SessionActionResult.Error("Each workspace must keep at least one Owner.")
        }

        membershipDao.upsert(
            WorkspaceMembershipEntity(
                workspaceId = workspaceId,
                userId = targetUserId,
                role = newRole.name,
                joinedAtEpochMs = existing?.joinedAtEpochMs ?: clockMs(),
            ),
        )
        SessionActionResult.Success(Unit)
    }

    suspend fun removeMember(workspaceId: Long, targetUserId: Long): SessionActionResult<Unit> = mutex.withLock {
        val actorMembership = membershipDao.getMembership(workspaceId, _activeSession.value.activeUserId)
        val actorRole = actorMembership?.let { WorkspaceRole.fromStored(it.role) } ?: WorkspaceRole.VIEWER
        val denial = WorkspaceRbacPolicy.denialReason(actorRole, WorkspaceAction.MANAGE_MEMBERS)
        if (denial != null) return@withLock SessionActionResult.Denied(denial)

        val existing = membershipDao.getMembership(workspaceId, targetUserId)
            ?: return@withLock SessionActionResult.Success(Unit)
        if (WorkspaceRole.fromStored(existing.role) == WorkspaceRole.OWNER &&
            membershipDao.countOwners(workspaceId) <= 1
        ) {
            return@withLock SessionActionResult.Error("Cannot remove the last Owner of a workspace.")
        }
        membershipDao.delete(workspaceId, targetUserId)
        SessionActionResult.Success(Unit)
    }

    suspend fun deleteWorkspace(workspaceId: Long): SessionActionResult<Unit> = mutex.withLock {
        val existing = workspaceDao.getById(workspaceId)
            ?: return@withLock SessionActionResult.Error("Workspace not found.")
        if (existing.isDefault || workspaceId == SessionDefaults.DEFAULT_WORKSPACE_ID) {
            return@withLock SessionActionResult.Error("The default Personal workspace cannot be deleted.")
        }
        val actorMembership = membershipDao.getMembership(workspaceId, _activeSession.value.activeUserId)
        val actorRole = actorMembership?.let { WorkspaceRole.fromStored(it.role) } ?: WorkspaceRole.VIEWER
        val denial = WorkspaceRbacPolicy.denialReason(actorRole, WorkspaceAction.MANAGE_WORKSPACE)
        if (denial != null) return@withLock SessionActionResult.Denied(denial)

        workspaceDao.deleteById(workspaceId)
        if (_activeSession.value.activeWorkspaceId == workspaceId) {
            val (fallbackWs, fallbackRole) = resolveWorkspaceForUserLocked(
                _activeSession.value.activeUserId,
                SessionDefaults.DEFAULT_WORKSPACE_ID,
            )
            val now = clockMs()
            _activeSession.value = _activeSession.value.copy(
                activeWorkspace = fallbackWs,
                activeRole = fallbackRole,
                lastActivityEpochMs = now,
            )
            prefs.saveSelection(_activeSession.value.activeUserId, fallbackWs.id, now)
        }
        SessionActionResult.Success(Unit)
    }

    private suspend fun ensureDefaultsLocked(nowMs: Long) {
        if (userDao.count() == 0) {
            userDao.insertIgnore(
                LocalUserEntity(
                    id = SessionDefaults.DEFAULT_USER_ID,
                    userUid = "default-operator-v1",
                    displayName = SessionDefaults.DEFAULT_USER_NAME,
                    avatarColorKey = "teal",
                    roleDefaultTier = UserProfileLevel.STARTER.name,
                    isAdmin = true,
                    createdAtEpochMs = nowMs,
                    lastActiveAtEpochMs = nowMs,
                ),
            )
        }
        if (workspaceDao.count() == 0) {
            workspaceDao.insertIgnore(
                WorkspaceEntity(
                    id = SessionDefaults.DEFAULT_WORKSPACE_ID,
                    workspaceUid = "personal-workspace-v1",
                    name = SessionDefaults.DEFAULT_WORKSPACE_NAME,
                    slug = SessionDefaults.DEFAULT_WORKSPACE_SLUG,
                    accentColorKey = "teal",
                    isDefault = true,
                    storageSubdir = SessionDefaults.LEGACY_STORAGE_SUBDIR,
                    createdByUserId = SessionDefaults.DEFAULT_USER_ID,
                    createdAtEpochMs = nowMs,
                    updatedAtEpochMs = nowMs,
                ),
            )
        }
        val firstUser = userDao.getById(SessionDefaults.DEFAULT_USER_ID) ?: userDao.getAllSync().first()
        val firstWs = workspaceDao.getById(SessionDefaults.DEFAULT_WORKSPACE_ID) ?: workspaceDao.getAllSync().first()
        if (membershipDao.getMembership(firstWs.id, firstUser.id) == null) {
            membershipDao.insertIgnore(
                WorkspaceMembershipEntity(
                    workspaceId = firstWs.id,
                    userId = firstUser.id,
                    role = WorkspaceRole.OWNER.name,
                    joinedAtEpochMs = nowMs,
                ),
            )
        }
    }

    private suspend fun resolveWorkspaceForUserLocked(
        userId: Long,
        preferredWorkspaceId: Long,
    ): Pair<WorkspaceSummary, WorkspaceRole> {
        val preferredWs = workspaceDao.getById(preferredWorkspaceId)
        val preferredMembership = preferredWs?.let { membershipDao.getMembership(it.id, userId) }
        if (preferredWs != null && preferredMembership != null) {
            val role = WorkspaceRole.fromStored(preferredMembership.role)
            val count = membershipDao.countMembers(preferredWs.id).coerceAtLeast(1)
            return preferredWs.toSummary(role, count) to role
        }

        val accessible = workspaceDao.observeForUser(userId).first()
        val fallback = accessible.firstOrNull()
        if (fallback != null) {
            val membership = membershipDao.getMembership(fallback.id, userId)
            val role = WorkspaceRole.fromStored(membership?.role)
            val count = membershipDao.countMembers(fallback.id).coerceAtLeast(1)
            return fallback.toSummary(role, count) to role
        }

        val defaultWs = workspaceDao.getById(SessionDefaults.DEFAULT_WORKSPACE_ID)
            ?: workspaceDao.getAllSync().first()
        membershipDao.insertIgnore(
            WorkspaceMembershipEntity(
                workspaceId = defaultWs.id,
                userId = userId,
                role = WorkspaceRole.EDITOR.name,
                joinedAtEpochMs = clockMs(),
            ),
        )
        val membership = membershipDao.getMembership(defaultWs.id, userId)
        val role = WorkspaceRole.fromStored(membership?.role)
        val count = membershipDao.countMembers(defaultWs.id).coerceAtLeast(1)
        return defaultWs.toSummary(role, count) to role
    }

    private fun LocalUserEntity.toSummary(): LocalUserSummary = LocalUserSummary(
        id = id,
        userUid = userUid,
        displayName = displayName,
        avatarColorKey = avatarColorKey,
        roleDefaultTier = UserProfileLevel.fromStored(roleDefaultTier),
        hasPin = pinHashBase64.isNotBlank() && pinSaltBase64.isNotBlank(),
        biometricEnabled = biometricEnabled,
        isAdmin = isAdmin,
        autoLockMinutes = autoLockMinutes,
        lastActiveAtEpochMs = lastActiveAtEpochMs,
    )

    private fun WorkspaceEntity.toSummary(role: WorkspaceRole, memberCount: Int): WorkspaceSummary = WorkspaceSummary(
        id = id,
        workspaceUid = workspaceUid,
        name = name,
        slug = slug,
        accentColorKey = accentColorKey,
        isDefault = isDefault,
        storageSubdir = storageSubdir,
        role = role,
        memberCount = memberCount,
        updatedAtEpochMs = updatedAtEpochMs,
    )
}
