package com.example.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.core.session.SessionDefaults
import java.util.UUID

@Entity(
    tableName = "workspace_artifacts",
    indices = [Index(value = ["workspaceId"])],
)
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
    @ColumnInfo(defaultValue = "1") val workspaceId: Long = SessionDefaults.DEFAULT_WORKSPACE_ID,
    @ColumnInfo(defaultValue = "1") val ownerUserId: Long = SessionDefaults.DEFAULT_USER_ID,
)

@Entity(
    tableName = "pinned_folders",
    indices = [Index(value = ["workspaceId"])],
)
data class PinnedFolderEntity(
    @PrimaryKey val treeUri: String,
    val displayName: String,
    val pinnedAtEpochMs: Long = System.currentTimeMillis(),
    @ColumnInfo(defaultValue = "1") val workspaceId: Long = SessionDefaults.DEFAULT_WORKSPACE_ID,
)

@Entity(
    tableName = "handoff_events",
    indices = [Index(value = ["workspaceId"])],
)
data class HandoffEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val fromMiniApp: String,
    val toMiniApp: String,
    val actionLabel: String,
    val artifactName: String,
    val timestampEpochMs: Long = System.currentTimeMillis(),
    @ColumnInfo(defaultValue = "1") val workspaceId: Long = SessionDefaults.DEFAULT_WORKSPACE_ID,
    @ColumnInfo(defaultValue = "1") val ownerUserId: Long = SessionDefaults.DEFAULT_USER_ID,
)

@Entity(
    tableName = "tutorial_projects",
    indices = [Index(value = ["workspaceId"])],
)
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
    @ColumnInfo(defaultValue = "1") val workspaceId: Long = SessionDefaults.DEFAULT_WORKSPACE_ID,
    @ColumnInfo(defaultValue = "1") val ownerUserId: Long = SessionDefaults.DEFAULT_USER_ID,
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
    val safeZoneX: Float? = null,
    val safeZoneY: Float? = null,
    val safeZoneWidth: Float? = null,
    val safeZoneHeight: Float? = null,
    val safeZoneStatus: String = "",
    val extraSafeZonesJson: String = "",
    val level: Int = 0,
    val outlineLevel: Int = 0,
    val isDivider: Boolean = false,
    val spatialDx: Int = 0,
    val spatialDy: Int = 0,
    val spatialDz: Int = 0,
    val stepUid: String = UUID.randomUUID().toString(),
    val sourceContentHash: String = "",
    val subjectCutoutsJson: String = "",
    val subjectCutoutStatus: String = "",
    val createdAtEpochMs: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "image_edit_recipes",
    indices = [Index(value = ["workspaceId"])],
)
data class ImageEditRecipeEntity(
    @PrimaryKey val sourceKey: String,
    val displayName: String,
    val recipeJson: String,
    val exportFormat: String = "PNG",
    val exportQuality: Int = 92,
    val exportResize: String = "ORIGINAL",
    val updatedAtEpochMs: Long = System.currentTimeMillis(),
    @ColumnInfo(defaultValue = "1") val workspaceId: Long = SessionDefaults.DEFAULT_WORKSPACE_ID,
)

@Entity(
    tableName = "pdf_edit_recipes",
    indices = [Index(value = ["workspaceId"])],
)
data class PdfEditRecipeEntity(
    @PrimaryKey val sourceKey: String,
    val displayName: String,
    val recipeJson: String,
    val exportPreset: String = "HYBRID_REDACT",
    val hasEmbeddedManifest: Boolean = false,
    val pageCount: Int = 0,
    val updatedAtEpochMs: Long = System.currentTimeMillis(),
    @ColumnInfo(defaultValue = "1") val workspaceId: Long = SessionDefaults.DEFAULT_WORKSPACE_ID,
)

@Entity(
    tableName = "text_documents",
    indices = [Index(value = ["workspaceId"])],
)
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
    @ColumnInfo(defaultValue = "1") val workspaceId: Long = SessionDefaults.DEFAULT_WORKSPACE_ID,
    @ColumnInfo(defaultValue = "1") val ownerUserId: Long = SessionDefaults.DEFAULT_USER_ID,
)

@Entity(
    tableName = "remote_servers",
    indices = [Index(value = ["workspaceId"])],
)
data class RemoteServerEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val host: String,
    val sshPort: Int = 22,
    val protocolMode: String = "COMBINED", // SSH_SFTP | HTTPS | COMBINED
    val username: String = "",
    val authMethod: String = "SSH_KEY", // SSH_KEY | PASSWORD | BEARER_TOKEN | BASIC_AUTH | NONE
    val baseRemotePath: String = "/",
    val httpsBaseUrl: String = "",
    val allowCleartextHttp: Boolean = false,
    val requireBiometric: Boolean = true,
    val isPinned: Boolean = false,
    val lastStatus: String = "IDLE", // IDLE | OK | FAILED | HOST_MISMATCH
    val lastLatencyMs: Long? = null,
    val lastConnectedAtEpochMs: Long? = null,
    val secretKeyAlias: String = "",
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val updatedAtEpochMs: Long = System.currentTimeMillis(),
    @ColumnInfo(defaultValue = "1") val workspaceId: Long = SessionDefaults.DEFAULT_WORKSPACE_ID,
    @ColumnInfo(defaultValue = "1") val ownerUserId: Long = SessionDefaults.DEFAULT_USER_ID,
)

@Entity(tableName = "remote_host_keys")
data class TrustedHostKeyEntity(
    @PrimaryKey val hostPortKey: String,
    val algorithm: String,
    val fingerprintSha256: String,
    val publicKeyBase64: String,
    val trustedAtEpochMs: Long = System.currentTimeMillis(),
    val lastVerifiedAtEpochMs: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "remote_ssh_snippets",
    foreignKeys = [
        ForeignKey(
            entity = RemoteServerEntity::class,
            parentColumns = ["id"],
            childColumns = ["serverId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["serverId"])],
)
data class SshSnippetEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val serverId: Long? = null,
    val label: String,
    val category: String = "Health",
    val commandTemplate: String,
    val workingDir: String = "",
    val confirmBeforeRun: Boolean = false,
    val timeoutSeconds: Int = 30,
    val lastRunAtEpochMs: Long? = null,
    val createdAtEpochMs: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "remote_https_presets",
    foreignKeys = [
        ForeignKey(
            entity = RemoteServerEntity::class,
            parentColumns = ["id"],
            childColumns = ["serverId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["serverId"])],
)
data class HttpsPresetEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val serverId: Long,
    val label: String,
    val method: String = "GET", // GET | POST | PUT | HEAD
    val relativePath: String = "/health",
    val headersJson: String = "{}",
    val bodyTemplate: String = "",
    val timeoutSeconds: Int = 20,
    val lastRunAtEpochMs: Long? = null,
    val createdAtEpochMs: Long = System.currentTimeMillis(),
)

@Entity(tableName = "remote_activity_logs")
data class RemoteActivityLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val serverId: Long,
    val serverName: String,
    val kind: String, // UPLOAD | DOWNLOAD | SSH_EXEC | HTTPS_REQ | HEALTH_CHECK | HOST_PIN
    val summary: String,
    val targetPathOrUrl: String,
    val status: String, // SUCCESS | FAILED | CANCELLED
    val bytesTransferred: Long = 0L,
    val durationMs: Long = 0L,
    val savedArtifactId: Long? = null,
    val timestampEpochMs: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "browser_bookmarks",
    indices = [
        Index(value = ["workspaceId", "url"], unique = true),
        Index(value = ["workspaceId"]),
    ],
)
data class BrowserBookmarkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val url: String,
    val title: String,
    val folder: String = "General",
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val updatedAtEpochMs: Long = System.currentTimeMillis(),
    @ColumnInfo(defaultValue = "1") val workspaceId: Long = SessionDefaults.DEFAULT_WORKSPACE_ID,
    @ColumnInfo(defaultValue = "1") val ownerUserId: Long = SessionDefaults.DEFAULT_USER_ID,
)

@Entity(
    tableName = "browser_downloads",
    indices = [Index(value = ["workspaceId"])],
)
data class BrowserDownloadEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val url: String,
    val fileName: String,
    val mimeType: String,
    val sizeBytes: Long = 0L,
    val status: String = "DOWNLOADING",
    val errorMessage: String = "",
    val artifactId: Long? = null,
    val relativePath: String = "",
    val sourcePageUrl: String = "",
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val completedAtEpochMs: Long? = null,
    @ColumnInfo(defaultValue = "1") val workspaceId: Long = SessionDefaults.DEFAULT_WORKSPACE_ID,
    @ColumnInfo(defaultValue = "1") val ownerUserId: Long = SessionDefaults.DEFAULT_USER_ID,
)


