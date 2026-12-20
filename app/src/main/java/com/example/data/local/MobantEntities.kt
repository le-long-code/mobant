package com.example.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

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

@Entity(tableName = "tutorial_projects")
data class TutorialProjectEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val targetAppName: String = "",
    val sessionFolder: String,
    val status: String = "DRAFT",
    val captureIntervalMs: Long = DEFAULT_CAPTURE_INTERVAL_MS,
    val tutorialUid: String = UUID.randomUUID().toString(),
    val revision: Int = 1,
    val lastSyncedHash: String = "",
    val lastSyncedRevision: Int = 0,
    val lastSyncedPdfPath: String = "",
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val updatedAtEpochMs: Long = System.currentTimeMillis(),
) {
    companion object {
        const val MIN_CAPTURE_INTERVAL_MS = 100L
        const val MAX_CAPTURE_INTERVAL_MS = 60_000L
        const val DEFAULT_CAPTURE_INTERVAL_MS = 10_000L

        fun clampIntervalMs(valueMs: Long): Long =
            valueMs.coerceIn(MIN_CAPTURE_INTERVAL_MS, MAX_CAPTURE_INTERVAL_MS)
    }
}

@Entity(
    tableName = "tutorial_steps",
    foreignKeys = [
        ForeignKey(
            entity = TutorialProjectEntity::class,
            parentColumns = ["id"],
            childColumns = ["tutorialId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["tutorialId"])],
)
data class TutorialStepEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val tutorialId: Long,
    val orderIndex: Int,
    val artifactId: Long? = null,
    val imageRelativePath: String,
    val stepTitle: String,
    val actionInstruction: String = "",
    val focusX: Float? = null,
    val focusY: Float? = null,
    val focusWidth: Float? = null,
    val focusHeight: Float? = null,
    val isIncluded: Boolean = true,
    val ocrText: String = "",
    val ocrStatus: String = "",
    val stepUid: String = UUID.randomUUID().toString(),
    val sourceContentHash: String = "",
    val createdAtEpochMs: Long = System.currentTimeMillis(),
)

@Entity(tableName = "image_edit_recipes")
data class ImageEditRecipeEntity(
    @PrimaryKey val sourceKey: String,
    val displayName: String,
    val recipeJson: String,
    val exportFormat: String = "PNG",
    val exportQuality: Int = 92,
    val exportResize: String = "ORIGINAL",
    val updatedAtEpochMs: Long = System.currentTimeMillis(),
)

@Entity(tableName = "pdf_edit_recipes")
data class PdfEditRecipeEntity(
    @PrimaryKey val sourceKey: String,
    val displayName: String,
    val recipeJson: String,
    val exportPreset: String = "HYBRID_REDACT",
    val hasEmbeddedManifest: Boolean = false,
    val pageCount: Int = 0,
    val updatedAtEpochMs: Long = System.currentTimeMillis(),
)

@Entity(tableName = "text_documents")
data class TextDocumentEntity(
    @PrimaryKey val sourceKey: String,
    val sourceType: String,
    val uriOrPath: String,
    val displayName: String,
    val format: String = "MARKDOWN",
    val isPinned: Boolean = false,
    val contentHash: String = "",
    val sizeBytes: Long = 0L,
    val lineEnding: String = "LF",
    val hasBom: Boolean = false,
    val lastCursorIndex: Int = 0,
    val isReadOnly: Boolean = false,
    val lastOpenedAtEpochMs: Long = System.currentTimeMillis(),
    val draftText: String? = null,
    val updatedAtEpochMs: Long = System.currentTimeMillis(),
)

