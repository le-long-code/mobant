package com.example.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "mcp_servers",
    indices = [
        Index(value = ["serverUid"], unique = true),
        Index(value = ["workspaceId"]),
        Index(value = ["ownerUserId"]),
    ],
)
data class McpServerEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val serverUid: String,
    /**
     * Null denotes a personal/global MCP server owned by [ownerUserId] that follows them
     * across workspaces. Non-null scopes the server to a single workspace.
     */
    val workspaceId: Long?,
    val ownerUserId: Long,
    val name: String,
    val transportType: String,
    val endpointUrl: String,
    val allowCleartextHttp: Boolean = false,
    val linkedRemoteServerId: Long? = null,
    val stdioCommand: String = "",
    val stdioArgsJson: String = "[]",
    val authMode: String = "NONE",
    val secretKeyAlias: String = "",
    val customHeadersJson: String = "{}",
    val safeModeEnabled: Boolean = true,
    val timeoutSeconds: Int = 30,
    val status: String = "IDLE",
    val lastLatencyMs: Long? = null,
    val lastConnectedAtEpochMs: Long? = null,
    val serverInfoJson: String = "",
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val updatedAtEpochMs: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "mcp_cached_capabilities",
    foreignKeys = [
        ForeignKey(
            entity = McpServerEntity::class,
            parentColumns = ["id"],
            childColumns = ["serverId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["serverId"]),
        Index(value = ["serverId", "kind"]),
    ],
)
data class McpCachedCapabilityEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val serverId: Long,
    val kind: String,
    val name: String,
    val title: String,
    val description: String,
    val schemaJson: String,
    val annotationsJson: String,
    val cachedAtEpochMs: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "mcp_activity_logs",
    indices = [
        Index(value = ["workspaceId"]),
        Index(value = ["serverId"]),
        Index(value = ["timestampEpochMs"]),
    ],
)
data class McpActivityLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val workspaceId: Long,
    val userId: Long,
    val serverId: Long,
    val serverName: String,
    val kind: String,
    val targetName: String,
    val status: String,
    val durationMs: Long,
    val payloadSizeBytes: Long,
    val redactedSummary: String,
    val timestampEpochMs: Long = System.currentTimeMillis(),
)
