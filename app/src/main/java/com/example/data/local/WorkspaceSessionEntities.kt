package com.example.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.core.session.SessionDefaults
import java.util.UUID

@Entity(
    tableName = "local_users",
    indices = [Index(value = ["userUid"], unique = true)],
)
data class LocalUserEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val userUid: String = UUID.randomUUID().toString(),
    val displayName: String,
    val avatarColorKey: String = "teal",
    val roleDefaultTier: String = "STARTER",
    val pinHashBase64: String = "",
    val pinSaltBase64: String = "",
    val biometricEnabled: Boolean = false,
    val isAdmin: Boolean = false,
    val autoLockMinutes: Int = 0,
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val lastActiveAtEpochMs: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "workspaces",
    indices = [
        Index(value = ["workspaceUid"], unique = true),
        Index(value = ["slug"], unique = true),
    ],
)
data class WorkspaceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val workspaceUid: String = UUID.randomUUID().toString(),
    val name: String,
    val slug: String,
    val accentColorKey: String = "teal",
    val isDefault: Boolean = false,
    val storageSubdir: String = SessionDefaults.LEGACY_STORAGE_SUBDIR,
    @ColumnInfo(defaultValue = "1") val createdByUserId: Long = SessionDefaults.DEFAULT_USER_ID,
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val updatedAtEpochMs: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "workspace_memberships",
    primaryKeys = ["workspaceId", "userId"],
    foreignKeys = [
        ForeignKey(
            entity = WorkspaceEntity::class,
            parentColumns = ["id"],
            childColumns = ["workspaceId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = LocalUserEntity::class,
            parentColumns = ["id"],
            childColumns = ["userId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["workspaceId"]),
        Index(value = ["userId"]),
    ],
)
data class WorkspaceMembershipEntity(
    val workspaceId: Long,
    val userId: Long,
    val role: String = "OWNER",
    val joinedAtEpochMs: Long = System.currentTimeMillis(),
)
