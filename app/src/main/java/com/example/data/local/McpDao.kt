package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface McpServerDao {
    @Query(
        """
        SELECT * FROM mcp_servers
        WHERE workspaceId = :workspaceId OR (workspaceId IS NULL AND ownerUserId = :userId)
        ORDER BY name COLLATE NOCASE ASC
        """,
    )
    fun observeAccessible(workspaceId: Long, userId: Long): Flow<List<McpServerEntity>>

    @Query("SELECT * FROM mcp_servers WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): McpServerEntity?

    @Query("SELECT * FROM mcp_servers WHERE serverUid = :serverUid LIMIT 1")
    suspend fun getByUid(serverUid: String): McpServerEntity?

    @Query("SELECT * FROM mcp_servers WHERE workspaceId = :workspaceId")
    suspend fun getForWorkspaceSync(workspaceId: Long): List<McpServerEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: McpServerEntity): Long

    @Update
    suspend fun update(entity: McpServerEntity)

    @Query(
        """
        UPDATE mcp_servers
        SET status = :status,
            lastLatencyMs = :latencyMs,
            lastConnectedAtEpochMs = :connectedAtMs,
            serverInfoJson = :serverInfoJson,
            updatedAtEpochMs = :updatedAtMs
        WHERE id = :serverId
        """,
    )
    suspend fun updateConnectionStatus(
        serverId: Long,
        status: String,
        latencyMs: Long?,
        connectedAtMs: Long?,
        serverInfoJson: String,
        updatedAtMs: Long,
    )

    @Query("DELETE FROM mcp_servers WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface McpCapabilityDao {
    @Query("SELECT * FROM mcp_cached_capabilities WHERE serverId = :serverId ORDER BY kind ASC, name COLLATE NOCASE ASC")
    fun observeForServer(serverId: Long): Flow<List<McpCachedCapabilityEntity>>

    @Query("SELECT * FROM mcp_cached_capabilities WHERE serverId = :serverId AND kind = :kind ORDER BY name COLLATE NOCASE ASC")
    suspend fun getForServerAndKind(serverId: Long, kind: String): List<McpCachedCapabilityEntity>

    @Query("DELETE FROM mcp_cached_capabilities WHERE serverId = :serverId AND kind = :kind")
    suspend fun deleteForServerAndKind(serverId: Long, kind: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<McpCachedCapabilityEntity>)

    @Transaction
    suspend fun replaceForServerAndKind(
        serverId: Long,
        kind: String,
        items: List<McpCachedCapabilityEntity>,
    ) {
        deleteForServerAndKind(serverId, kind)
        if (items.isNotEmpty()) {
            insertAll(items)
        }
    }
}

@Dao
interface McpActivityLogDao {
    @Query(
        """
        SELECT * FROM mcp_activity_logs
        WHERE workspaceId = :workspaceId
        ORDER BY timestampEpochMs DESC
        LIMIT :limit
        """,
    )
    fun observeForWorkspace(workspaceId: Long, limit: Int = 200): Flow<List<McpActivityLogEntity>>

    @Query(
        """
        SELECT * FROM mcp_activity_logs
        WHERE serverId = :serverId
        ORDER BY timestampEpochMs DESC
        LIMIT :limit
        """,
    )
    fun observeForServer(serverId: Long, limit: Int = 100): Flow<List<McpActivityLogEntity>>

    @Insert
    suspend fun insert(log: McpActivityLogEntity): Long

    @Query("DELETE FROM mcp_activity_logs WHERE workspaceId = :workspaceId")
    suspend fun clearForWorkspace(workspaceId: Long)

    @Query("DELETE FROM mcp_activity_logs WHERE serverId = :serverId")
    suspend fun clearForServer(serverId: Long)
}
