package com.example.core.session

import androidx.compose.runtime.Immutable
import com.example.core.profile.UserProfileLevel

/**
 * Workspace-level RBAC roles kept intentionally separate from [UserProfileLevel]
 * (which only controls UI complexity / feature visibility).
 */
enum class WorkspaceRole(
    val displayName: String,
    val description: String,
) {
    OWNER(
        displayName = "Owner",
        description = "Full workspace control including members, settings, deletion, and MCP execution.",
    ),
    EDITOR(
        displayName = "Editor",
        description = "Create, edit, export, and delete content, and run MCP tools with Safe Mode checks.",
    ),
    VIEWER(
        displayName = "Viewer",
        description = "Read and export workspace content and run read-only MCP tools only.",
    ),
    ;

    val canWriteContent: Boolean
        get() = this == OWNER || this == EDITOR

    val canDeleteContent: Boolean
        get() = this == OWNER || this == EDITOR

    val canManageMembers: Boolean
        get() = this == OWNER

    val canManageWorkspace: Boolean
        get() = this == OWNER

    val canInvokeReadOnlyMcp: Boolean
        get() = true

    val canInvokeMutatingMcp: Boolean
        get() = this == OWNER || this == EDITOR

    companion object {
        fun fromStored(raw: String?): WorkspaceRole =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: VIEWER
    }
}

enum class WorkspaceAction {
    READ_CONTENT,
    EXPORT_CONTENT,
    WRITE_CONTENT,
    DELETE_CONTENT,
    COPY_TO_ANOTHER_WORKSPACE,
    MANAGE_MEMBERS,
    MANAGE_WORKSPACE,
    INVOKE_READ_ONLY_MCP,
    INVOKE_MUTATING_MCP,
}

object WorkspaceRbacPolicy {
    /**
     * Evaluates whether [role] permits [action].
     * UI complexity ([UserProfileLevel]) is intentionally ignored here so a MASTER user
     * assigned VIEWER in a shared workspace remains read-only.
     */
    fun isAllowed(role: WorkspaceRole, action: WorkspaceAction): Boolean = when (action) {
        WorkspaceAction.READ_CONTENT,
        WorkspaceAction.EXPORT_CONTENT,
        WorkspaceAction.COPY_TO_ANOTHER_WORKSPACE,
        WorkspaceAction.INVOKE_READ_ONLY_MCP,
        -> true
        WorkspaceAction.WRITE_CONTENT -> role.canWriteContent
        WorkspaceAction.DELETE_CONTENT -> role.canDeleteContent
        WorkspaceAction.MANAGE_MEMBERS -> role.canManageMembers
        WorkspaceAction.MANAGE_WORKSPACE -> role.canManageWorkspace
        WorkspaceAction.INVOKE_MUTATING_MCP -> role.canInvokeMutatingMcp
    }

    fun denialReason(role: WorkspaceRole, action: WorkspaceAction): String? {
        if (isAllowed(role, action)) return null
        return when (action) {
            WorkspaceAction.WRITE_CONTENT -> "${role.displayName} role is read-only in this workspace."
            WorkspaceAction.DELETE_CONTENT -> "${role.displayName} role cannot delete items in this workspace."
            WorkspaceAction.MANAGE_MEMBERS -> "Only workspace Owners can manage members and roles."
            WorkspaceAction.MANAGE_WORKSPACE -> "Only workspace Owners can rename or delete this workspace."
            WorkspaceAction.INVOKE_MUTATING_MCP -> "${role.displayName} role can only run read-only MCP tools."
            else -> null
        }
    }
}

object AvatarAndAccentPalette {
    val KEYS: List<String> = listOf(
        "teal",
        "indigo",
        "amber",
        "coral",
        "emerald",
        "slate",
        "plum",
        "sky",
    )

    fun normalize(raw: String?, fallback: String = "teal"): String {
        val cleaned = raw?.trim()?.lowercase().orEmpty()
        return if (cleaned in KEYS) cleaned else fallback
    }
}

object WorkspaceSlugUtil {
    private val INVALID_CHARS = Regex("[^a-z0-9]+")

    fun slugify(name: String, fallback: String = "workspace"): String {
        val slug = name.trim()
            .lowercase()
            .replace(INVALID_CHARS, "-")
            .trim('-')
            .take(48)
        return slug.ifEmpty { fallback }
    }

    fun uniqueSlug(baseName: String, existingSlugs: Set<String>): String {
        val base = slugify(baseName)
        if (base !in existingSlugs) return base
        var suffix = 2
        while ("$base-$suffix" in existingSlugs) {
            suffix++
        }
        return "$base-$suffix"
    }

    fun storageSubdirFor(workspaceUid: String): String {
        val safeUid = workspaceUid.trim().replace(Regex("[^a-zA-Z0-9_\\-]"), "")
        require(safeUid.isNotEmpty()) { "Workspace UID must not be blank" }
        return "workspaces/$safeUid"
    }
}

@Immutable
data class LocalUserSummary(
    val id: Long,
    val userUid: String,
    val displayName: String,
    val avatarColorKey: String,
    val roleDefaultTier: UserProfileLevel,
    val hasPin: Boolean,
    val biometricEnabled: Boolean,
    val isAdmin: Boolean,
    val autoLockMinutes: Int,
    val lastActiveAtEpochMs: Long,
) {
    val initials: String
        get() = displayName.trim()
            .split(Regex("\\s+"))
            .filter { it.isNotEmpty() }
            .take(2)
            .joinToString("") { it.first().uppercaseChar().toString() }
            .ifEmpty { "U" }
}

@Immutable
data class WorkspaceSummary(
    val id: Long,
    val workspaceUid: String,
    val name: String,
    val slug: String,
    val accentColorKey: String,
    val isDefault: Boolean,
    val storageSubdir: String,
    val role: WorkspaceRole,
    val memberCount: Int = 1,
    val updatedAtEpochMs: Long = 0L,
)

@Immutable
data class WorkspaceMemberSummary(
    val workspaceId: Long,
    val userId: Long,
    val displayName: String,
    val avatarColorKey: String,
    val role: WorkspaceRole,
    val joinedAtEpochMs: Long,
)

@Immutable
data class ActiveSessionState(
    val isInitialized: Boolean = false,
    val activeUser: LocalUserSummary? = null,
    val activeWorkspace: WorkspaceSummary? = null,
    val activeRole: WorkspaceRole = WorkspaceRole.OWNER,
    val isLocked: Boolean = false,
    val lastActivityEpochMs: Long = 0L,
) {
    val activeUserId: Long
        get() = activeUser?.id ?: SessionDefaults.DEFAULT_USER_ID

    val activeWorkspaceId: Long
        get() = activeWorkspace?.id ?: SessionDefaults.DEFAULT_WORKSPACE_ID

    fun can(action: WorkspaceAction): Boolean = WorkspaceRbacPolicy.isAllowed(activeRole, action)
}

object SessionDefaults {
    const val DEFAULT_USER_ID: Long = 1L
    const val DEFAULT_WORKSPACE_ID: Long = 1L
    const val DEFAULT_USER_NAME: String = "Default Operator"
    const val DEFAULT_WORKSPACE_NAME: String = "Personal"
    const val DEFAULT_WORKSPACE_SLUG: String = "personal"
    const val LEGACY_STORAGE_SUBDIR: String = ""
    val AUTO_LOCK_PRESETS_MINUTES: List<Int> = listOf(0, 5, 15, 30)
}
