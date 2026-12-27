package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface LocalUserDao {
    @Query("SELECT * FROM local_users ORDER BY isAdmin DESC, lastActiveAtEpochMs DESC, id ASC")
    fun observeAll(): Flow<List<LocalUserEntity>>

    @Query("SELECT * FROM local_users ORDER BY isAdmin DESC, id ASC")
    suspend fun getAllSync(): List<LocalUserEntity>

    @Query("SELECT * FROM local_users WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): LocalUserEntity?

    @Query("SELECT * FROM local_users WHERE userUid = :userUid LIMIT 1")
    suspend fun getByUid(userUid: String): LocalUserEntity?

    @Query("SELECT COUNT(*) FROM local_users")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(user: LocalUserEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(user: LocalUserEntity): Long

    @Update
    suspend fun update(user: LocalUserEntity)

    @Query("UPDATE local_users SET lastActiveAtEpochMs = :timestampMs WHERE id = :id")
    suspend fun markActive(id: Long, timestampMs: Long)

    @Query("UPDATE local_users SET pinHashBase64 = :hashBase64, pinSaltBase64 = :saltBase64, biometricEnabled = :biometricEnabled WHERE id = :id")
    suspend fun updateLockCredentials(
        id: Long,
        hashBase64: String,
        saltBase64: String,
        biometricEnabled: Boolean,
    )

    @Query("UPDATE local_users SET autoLockMinutes = :minutes WHERE id = :id")
    suspend fun updateAutoLockMinutes(id: Long, minutes: Int)

    @Query("DELETE FROM local_users WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface WorkspaceDao {
    @Query("SELECT * FROM workspaces ORDER BY isDefault DESC, updatedAtEpochMs DESC, id ASC")
    fun observeAll(): Flow<List<WorkspaceEntity>>

    @Query(
        """
        SELECT w.* FROM workspaces w
        INNER JOIN workspace_memberships m ON m.workspaceId = w.id
        WHERE m.userId = :userId
        ORDER BY w.isDefault DESC, w.updatedAtEpochMs DESC, w.id ASC
        """,
    )
    fun observeForUser(userId: Long): Flow<List<WorkspaceEntity>>

    @Query("SELECT * FROM workspaces ORDER BY isDefault DESC, id ASC")
    suspend fun getAllSync(): List<WorkspaceEntity>

    @Query("SELECT * FROM workspaces WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): WorkspaceEntity?

    @Query("SELECT * FROM workspaces WHERE workspaceUid = :workspaceUid LIMIT 1")
    suspend fun getByUid(workspaceUid: String): WorkspaceEntity?

    @Query("SELECT COUNT(*) FROM workspaces")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(workspace: WorkspaceEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(workspace: WorkspaceEntity): Long

    @Update
    suspend fun update(workspace: WorkspaceEntity)

    @Query("UPDATE workspaces SET name = :name, slug = :slug, accentColorKey = :accentColorKey, updatedAtEpochMs = :updatedAtMs WHERE id = :id")
    suspend fun updateMetadata(
        id: Long,
        name: String,
        slug: String,
        accentColorKey: String,
        updatedAtMs: Long,
    )

    @Query("DELETE FROM workspaces WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface WorkspaceMembershipDao {
    @Query("SELECT * FROM workspace_memberships WHERE workspaceId = :workspaceId ORDER BY joinedAtEpochMs ASC")
    fun observeForWorkspace(workspaceId: Long): Flow<List<WorkspaceMembershipEntity>>

    @Query("SELECT * FROM workspace_memberships WHERE userId = :userId ORDER BY joinedAtEpochMs ASC")
    fun observeForUser(userId: Long): Flow<List<WorkspaceMembershipEntity>>

    @Query("SELECT * FROM workspace_memberships ORDER BY workspaceId ASC, joinedAtEpochMs ASC")
    fun observeAll(): Flow<List<WorkspaceMembershipEntity>>

    @Query("SELECT * FROM workspace_memberships WHERE workspaceId = :workspaceId AND userId = :userId LIMIT 1")
    suspend fun getMembership(workspaceId: Long, userId: Long): WorkspaceMembershipEntity?

    @Query("SELECT COUNT(*) FROM workspace_memberships WHERE workspaceId = :workspaceId")
    suspend fun countMembers(workspaceId: Long): Int

    @Query("SELECT COUNT(*) FROM workspace_memberships WHERE workspaceId = :workspaceId AND role = 'OWNER'")
    suspend fun countOwners(workspaceId: Long): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(membership: WorkspaceMembershipEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(membership: WorkspaceMembershipEntity)

    @Query("DELETE FROM workspace_memberships WHERE workspaceId = :workspaceId AND userId = :userId")
    suspend fun delete(workspaceId: Long, userId: Long)
}
