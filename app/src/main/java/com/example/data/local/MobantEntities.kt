package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "workspace_artifacts")
data class WorkspaceArtifactEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val folderName: String,
    val relativePath: String,
    val kind: String,
    val mimeType: String,
    val sizeBytes: Long,
    val sourceMiniApp: String,
    val metadataSummary: String = "",
    val tags: String = "",
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val updatedAtEpochMs: Long = System.currentTimeMillis(),
)

@Entity(tableName = "pinned_folders")
data class PinnedFolderEntity(
    @PrimaryKey val treeUri: String,
    val displayName: String,
    val pinnedAtEpochMs: Long = System.currentTimeMillis(),
)

@Entity(tableName = "handoff_events")
data class HandoffEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val fromMiniApp: String,
    val toMiniApp: String,
    val actionLabel: String,
    val artifactName: String,
    val timestampEpochMs: Long = System.currentTimeMillis(),
)
