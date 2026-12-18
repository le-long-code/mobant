package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface WorkspaceArtifactDao {
    @Query("SELECT * FROM workspace_artifacts ORDER BY updatedAtEpochMs DESC")
    fun observeAll(): Flow<List<WorkspaceArtifactEntity>>

    @Query("SELECT * FROM workspace_artifacts WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): WorkspaceArtifactEntity?

    @Query("SELECT * FROM workspace_artifacts WHERE relativePath = :relativePath LIMIT 1")
    suspend fun getByRelativePath(relativePath: String): WorkspaceArtifactEntity?

    @Query("SELECT COUNT(*) FROM workspace_artifacts")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(artifact: WorkspaceArtifactEntity): Long

    @Update
    suspend fun update(artifact: WorkspaceArtifactEntity)

    @Query("DELETE FROM workspace_artifacts WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface PinnedFolderDao {
    @Query("SELECT * FROM pinned_folders ORDER BY pinnedAtEpochMs DESC")
    fun observeAll(): Flow<List<PinnedFolderEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(folder: PinnedFolderEntity)

    @Query("DELETE FROM pinned_folders WHERE treeUri = :treeUri")
    suspend fun deleteByUri(treeUri: String)
}

@Dao
interface HandoffEventDao {
    @Query("SELECT * FROM handoff_events ORDER BY timestampEpochMs DESC LIMIT 25")
    fun observeRecent(): Flow<List<HandoffEventEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(event: HandoffEventEntity)

    @Query("DELETE FROM handoff_events")
    suspend fun clearAll()
}
