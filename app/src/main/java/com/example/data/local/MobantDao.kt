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

    @Query("SELECT * FROM workspace_artifacts WHERE workspaceId = :workspaceId ORDER BY updatedAtEpochMs DESC")
    fun observeForWorkspace(workspaceId: Long): Flow<List<WorkspaceArtifactEntity>>

    @Query("SELECT * FROM workspace_artifacts WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): WorkspaceArtifactEntity?

    @Query("SELECT * FROM workspace_artifacts WHERE relativePath = :relativePath LIMIT 1")
    suspend fun getByRelativePath(relativePath: String): WorkspaceArtifactEntity?

    @Query("SELECT * FROM workspace_artifacts WHERE workspaceId = :workspaceId AND relativePath = :relativePath LIMIT 1")
    suspend fun getByWorkspaceAndRelativePath(workspaceId: Long, relativePath: String): WorkspaceArtifactEntity?

    @Query("SELECT COUNT(*) FROM workspace_artifacts")
    suspend fun count(): Int

    @Query("SELECT COUNT(*) FROM workspace_artifacts WHERE workspaceId = :workspaceId")
    suspend fun countForWorkspace(workspaceId: Long): Int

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

    @Query("SELECT * FROM pinned_folders WHERE workspaceId = :workspaceId ORDER BY pinnedAtEpochMs DESC")
    fun observeForWorkspace(workspaceId: Long): Flow<List<PinnedFolderEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(folder: PinnedFolderEntity)

    @Query("DELETE FROM pinned_folders WHERE treeUri = :treeUri")
    suspend fun deleteByUri(treeUri: String)
}

@Dao
interface HandoffEventDao {
    @Query("SELECT * FROM handoff_events ORDER BY timestampEpochMs DESC LIMIT 25")
    fun observeRecent(): Flow<List<HandoffEventEntity>>

    @Query("SELECT * FROM handoff_events WHERE workspaceId = :workspaceId ORDER BY timestampEpochMs DESC LIMIT 25")
    fun observeRecentForWorkspace(workspaceId: Long): Flow<List<HandoffEventEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(event: HandoffEventEntity)

    @Query("DELETE FROM handoff_events")
    suspend fun clearAll()

    @Query("DELETE FROM handoff_events WHERE workspaceId = :workspaceId")
    suspend fun clearForWorkspace(workspaceId: Long)
}

@Dao
interface TutorialDao {
    @Query("SELECT * FROM tutorial_projects ORDER BY updatedAtEpochMs DESC")
    fun observeAllProjects(): Flow<List<TutorialProjectEntity>>

    @Query("SELECT * FROM tutorial_projects WHERE workspaceId = :workspaceId ORDER BY updatedAtEpochMs DESC")
    fun observeProjectsForWorkspace(workspaceId: Long): Flow<List<TutorialProjectEntity>>

    @Query("SELECT * FROM tutorial_projects ORDER BY updatedAtEpochMs DESC")
    suspend fun getAllProjectsSync(): List<TutorialProjectEntity>

    @Query("SELECT * FROM tutorial_projects WHERE workspaceId = :workspaceId ORDER BY updatedAtEpochMs DESC")
    suspend fun getAllProjectsForWorkspaceSync(workspaceId: Long): List<TutorialProjectEntity>

    @Query("SELECT * FROM tutorial_projects WHERE id = :id LIMIT 1")
    suspend fun getProjectById(id: Long): TutorialProjectEntity?

    @Query("SELECT * FROM tutorial_projects WHERE tutorialUid = :tutorialUid LIMIT 1")
    suspend fun getProjectByUid(tutorialUid: String): TutorialProjectEntity?

    @Query("SELECT * FROM tutorial_projects ORDER BY updatedAtEpochMs DESC LIMIT 1")
    suspend fun getMostRecentProjectSync(): TutorialProjectEntity?

    @Query("SELECT * FROM tutorial_projects WHERE workspaceId = :workspaceId ORDER BY updatedAtEpochMs DESC LIMIT 1")
    suspend fun getMostRecentProjectForWorkspaceSync(workspaceId: Long): TutorialProjectEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertProject(project: TutorialProjectEntity): Long

    @Update
    suspend fun updateProject(project: TutorialProjectEntity)

    @Query("DELETE FROM tutorial_projects WHERE id = :id")
    suspend fun deleteProjectById(id: Long)

    @Query("SELECT * FROM tutorial_steps ORDER BY tutorialId ASC, orderIndex ASC")
    fun observeAllSteps(): Flow<List<TutorialStepEntity>>

    @Query(
        """
        SELECT ts.* FROM tutorial_steps ts
        INNER JOIN tutorial_projects tp ON ts.tutorialId = tp.id
        WHERE tp.workspaceId = :workspaceId
        ORDER BY ts.tutorialId ASC, ts.orderIndex ASC
        """,
    )
    fun observeStepsForWorkspace(workspaceId: Long): Flow<List<TutorialStepEntity>>

    @Query("SELECT * FROM tutorial_steps WHERE tutorialId = :tutorialId ORDER BY orderIndex ASC")
    suspend fun getStepsForProjectSync(tutorialId: Long): List<TutorialStepEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertStep(step: TutorialStepEntity): Long

    @Update
    suspend fun updateStep(step: TutorialStepEntity)

    @Update
    suspend fun updateSteps(steps: List<TutorialStepEntity>)

    @Query("DELETE FROM tutorial_steps WHERE id = :stepId")
    suspend fun deleteStepById(stepId: Long)

    @Query("DELETE FROM tutorial_steps WHERE id IN (:stepIds)")
    suspend fun deleteStepsByIds(stepIds: List<Long>)

    @Query("UPDATE tutorial_steps SET isIncluded = :isIncluded WHERE id IN (:stepIds)")
    suspend fun updateStepsIncluded(stepIds: List<Long>, isIncluded: Boolean)

    @Query("UPDATE tutorial_steps SET ocrText = :ocrText, ocrStatus = :ocrStatus WHERE id = :stepId")
    suspend fun updateStepOcr(stepId: Long, ocrText: String, ocrStatus: String)

    @Query(
        """
        UPDATE tutorial_steps
        SET safeZoneX = :safeZoneX,
            safeZoneY = :safeZoneY,
            safeZoneWidth = :safeZoneWidth,
            safeZoneHeight = :safeZoneHeight,
            safeZoneStatus = :safeZoneStatus,
            extraSafeZonesJson = :extraSafeZonesJson
        WHERE id = :stepId
        """,
    )
    suspend fun updateStepSafeZone(
        stepId: Long,
        safeZoneX: Float?,
        safeZoneY: Float?,
        safeZoneWidth: Float?,
        safeZoneHeight: Float?,
        safeZoneStatus: String,
        extraSafeZonesJson: String = "",
    )

    @Query(
        """
        UPDATE tutorial_steps
        SET safeZoneX = :safeZoneX,
            safeZoneY = :safeZoneY,
            safeZoneWidth = :safeZoneWidth,
            safeZoneHeight = :safeZoneHeight,
            safeZoneStatus = :safeZoneStatus,
            extraSafeZonesJson = :extraSafeZonesJson,
            level = :level
        WHERE id = :stepId
        """,
    )
    suspend fun updateStepSafeZoneAndLevel(
        stepId: Long,
        safeZoneX: Float?,
        safeZoneY: Float?,
        safeZoneWidth: Float?,
        safeZoneHeight: Float?,
        safeZoneStatus: String,
        level: Int,
        extraSafeZonesJson: String = "",
    )

    @Query("UPDATE tutorial_steps SET level = :level WHERE id = :stepId")
    suspend fun updateStepLevel(stepId: Long, level: Int)

    @Query("UPDATE tutorial_steps SET outlineLevel = :outlineLevel, isDivider = :isDivider WHERE id = :stepId")
    suspend fun updateStepOutline(stepId: Long, outlineLevel: Int, isDivider: Boolean)

    @Query("UPDATE tutorial_steps SET spatialDx = :dx, spatialDy = :dy, spatialDz = :dz WHERE id = :stepId")
    suspend fun updateStepSpatialOffset(stepId: Long, dx: Int, dy: Int, dz: Int)

    @Query("UPDATE tutorial_steps SET spatialDx = 0, spatialDy = 0, spatialDz = 0 WHERE tutorialId = :tutorialId")
    suspend fun resetProjectSpatialOffsets(tutorialId: Long)

    @Query("UPDATE tutorial_steps SET subjectCutoutsJson = :cutoutsJson, subjectCutoutStatus = :status WHERE id = :stepId")
    suspend fun updateStepSubjectCutouts(stepId: Long, cutoutsJson: String, status: String)
}

@Dao
interface ImageEditRecipeDao {
    @Query("SELECT * FROM image_edit_recipes WHERE sourceKey = :sourceKey LIMIT 1")
    suspend fun getBySourceKey(sourceKey: String): ImageEditRecipeEntity?

    @Query("SELECT * FROM image_edit_recipes ORDER BY updatedAtEpochMs DESC")
    fun observeAll(): Flow<List<ImageEditRecipeEntity>>

    @Query("SELECT * FROM image_edit_recipes WHERE workspaceId = :workspaceId ORDER BY updatedAtEpochMs DESC")
    fun observeForWorkspace(workspaceId: Long): Flow<List<ImageEditRecipeEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ImageEditRecipeEntity)

    @Query("DELETE FROM image_edit_recipes WHERE sourceKey = :sourceKey")
    suspend fun deleteBySourceKey(sourceKey: String)
}

@Dao
interface PdfEditRecipeDao {
    @Query("SELECT * FROM pdf_edit_recipes WHERE sourceKey = :sourceKey LIMIT 1")
    suspend fun getBySourceKey(sourceKey: String): PdfEditRecipeEntity?

    @Query("SELECT * FROM pdf_edit_recipes ORDER BY updatedAtEpochMs DESC")
    fun observeAll(): Flow<List<PdfEditRecipeEntity>>

    @Query("SELECT * FROM pdf_edit_recipes WHERE workspaceId = :workspaceId ORDER BY updatedAtEpochMs DESC")
    fun observeForWorkspace(workspaceId: Long): Flow<List<PdfEditRecipeEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: PdfEditRecipeEntity)

    @Query("DELETE FROM pdf_edit_recipes WHERE sourceKey = :sourceKey")
    suspend fun deleteBySourceKey(sourceKey: String)
}

@Dao
interface TextDocumentDao {
    @Query("SELECT * FROM text_documents ORDER BY isPinned DESC, lastOpenedAtEpochMs DESC")
    fun observeAll(): Flow<List<TextDocumentEntity>>

    @Query("SELECT * FROM text_documents WHERE workspaceId = :workspaceId ORDER BY isPinned DESC, lastOpenedAtEpochMs DESC")
    fun observeForWorkspace(workspaceId: Long): Flow<List<TextDocumentEntity>>

    @Query("SELECT * FROM text_documents WHERE sourceKey = :sourceKey LIMIT 1")
    suspend fun getBySourceKey(sourceKey: String): TextDocumentEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: TextDocumentEntity)

    @Query("UPDATE text_documents SET draftText = :draftText, lastCursorIndex = :cursorIndex, updatedAtEpochMs = :updatedAtMs WHERE sourceKey = :sourceKey")
    suspend fun updateDraft(sourceKey: String, draftText: String?, cursorIndex: Int, updatedAtMs: Long)

    @Query("UPDATE text_documents SET isPinned = :isPinned, updatedAtEpochMs = :updatedAtMs WHERE sourceKey = :sourceKey")
    suspend fun updatePinned(sourceKey: String, isPinned: Boolean, updatedAtMs: Long)

    @Query("DELETE FROM text_documents WHERE sourceKey = :sourceKey")
    suspend fun deleteBySourceKey(sourceKey: String)
}

@Dao
interface RemoteServerDao {
    @Query("SELECT * FROM remote_servers ORDER BY isPinned DESC, updatedAtEpochMs DESC")
    fun observeAll(): Flow<List<RemoteServerEntity>>

    @Query("SELECT * FROM remote_servers WHERE workspaceId = :workspaceId ORDER BY isPinned DESC, updatedAtEpochMs DESC")
    fun observeForWorkspace(workspaceId: Long): Flow<List<RemoteServerEntity>>

    @Query("SELECT * FROM remote_servers WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): RemoteServerEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(server: RemoteServerEntity): Long

    @Update
    suspend fun update(server: RemoteServerEntity)

    @Query("UPDATE remote_servers SET lastStatus = :status, lastLatencyMs = :latencyMs, lastConnectedAtEpochMs = :connectedAtMs, updatedAtEpochMs = :connectedAtMs WHERE id = :id")
    suspend fun updateConnectionStatus(id: Long, status: String, latencyMs: Long?, connectedAtMs: Long)

    @Query("UPDATE remote_servers SET isPinned = :pinned, updatedAtEpochMs = :updatedAtMs WHERE id = :id")
    suspend fun updatePinned(id: Long, pinned: Boolean, updatedAtMs: Long)

    @Query("DELETE FROM remote_servers WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface TrustedHostKeyDao {
    @Query("SELECT * FROM remote_host_keys ORDER BY trustedAtEpochMs DESC")
    fun observeAll(): Flow<List<TrustedHostKeyEntity>>

    @Query("SELECT * FROM remote_host_keys WHERE hostPortKey = :hostPortKey LIMIT 1")
    suspend fun getByHostPort(hostPortKey: String): TrustedHostKeyEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(key: TrustedHostKeyEntity)

    @Query("UPDATE remote_host_keys SET lastVerifiedAtEpochMs = :verifiedAtMs WHERE hostPortKey = :hostPortKey")
    suspend fun markVerified(hostPortKey: String, verifiedAtMs: Long)

    @Query("DELETE FROM remote_host_keys WHERE hostPortKey = :hostPortKey")
    suspend fun deleteByHostPort(hostPortKey: String)
}

@Dao
interface SshSnippetDao {
    @Query("SELECT * FROM remote_ssh_snippets WHERE serverId IS NULL OR serverId = :serverId ORDER BY category ASC, label ASC")
    fun observeForServer(serverId: Long): Flow<List<SshSnippetEntity>>

    @Query("SELECT * FROM remote_ssh_snippets ORDER BY category ASC, label ASC")
    fun observeAll(): Flow<List<SshSnippetEntity>>

    @Query("SELECT COUNT(*) FROM remote_ssh_snippets")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(snippet: SshSnippetEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(snippets: List<SshSnippetEntity>)

    @Update
    suspend fun update(snippet: SshSnippetEntity)

    @Query("UPDATE remote_ssh_snippets SET lastRunAtEpochMs = :runAtMs WHERE id = :id")
    suspend fun markRun(id: Long, runAtMs: Long)

    @Query("DELETE FROM remote_ssh_snippets WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface HttpsPresetDao {
    @Query("SELECT * FROM remote_https_presets WHERE serverId = :serverId ORDER BY label ASC")
    fun observeForServer(serverId: Long): Flow<List<HttpsPresetEntity>>

    @Query("SELECT * FROM remote_https_presets ORDER BY label ASC")
    fun observeAll(): Flow<List<HttpsPresetEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(preset: HttpsPresetEntity): Long

    @Update
    suspend fun update(preset: HttpsPresetEntity)

    @Query("UPDATE remote_https_presets SET lastRunAtEpochMs = :runAtMs WHERE id = :id")
    suspend fun markRun(id: Long, runAtMs: Long)

    @Query("DELETE FROM remote_https_presets WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface RemoteActivityLogDao {
    @Query("SELECT * FROM remote_activity_logs ORDER BY timestampEpochMs DESC LIMIT 200")
    fun observeRecent(): Flow<List<RemoteActivityLogEntity>>

    @Query("SELECT * FROM remote_activity_logs WHERE serverId = :serverId ORDER BY timestampEpochMs DESC LIMIT 100")
    fun observeForServer(serverId: Long): Flow<List<RemoteActivityLogEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(log: RemoteActivityLogEntity): Long

    @Query("DELETE FROM remote_activity_logs WHERE serverId = :serverId")
    suspend fun clearForServer(serverId: Long)

    @Query("DELETE FROM remote_activity_logs")
    suspend fun clearAll()
}

@Dao
interface BrowserBookmarkDao {
    @Query("SELECT * FROM browser_bookmarks ORDER BY updatedAtEpochMs DESC")
    fun observeAll(): Flow<List<BrowserBookmarkEntity>>

    @Query("SELECT * FROM browser_bookmarks WHERE workspaceId = :workspaceId ORDER BY updatedAtEpochMs DESC")
    fun observeForWorkspace(workspaceId: Long): Flow<List<BrowserBookmarkEntity>>

    @Query("SELECT * FROM browser_bookmarks WHERE url = :url LIMIT 1")
    suspend fun getByUrl(url: String): BrowserBookmarkEntity?

    @Query("SELECT * FROM browser_bookmarks WHERE workspaceId = :workspaceId AND url = :url LIMIT 1")
    suspend fun getByUrlInWorkspace(workspaceId: Long, url: String): BrowserBookmarkEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(bookmark: BrowserBookmarkEntity): Long

    @Query("DELETE FROM browser_bookmarks WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM browser_bookmarks WHERE url = :url")
    suspend fun deleteByUrl(url: String)

    @Query("DELETE FROM browser_bookmarks WHERE workspaceId = :workspaceId AND url = :url")
    suspend fun deleteByUrlInWorkspace(workspaceId: Long, url: String)
}

@Dao
interface BrowserDownloadDao {
    @Query("SELECT * FROM browser_downloads ORDER BY createdAtEpochMs DESC LIMIT 200")
    fun observeAll(): Flow<List<BrowserDownloadEntity>>

    @Query("SELECT * FROM browser_downloads WHERE workspaceId = :workspaceId ORDER BY createdAtEpochMs DESC LIMIT 200")
    fun observeForWorkspace(workspaceId: Long): Flow<List<BrowserDownloadEntity>>

    @Query("SELECT * FROM browser_downloads WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): BrowserDownloadEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(download: BrowserDownloadEntity): Long

    @Update
    suspend fun update(download: BrowserDownloadEntity)

    @Query(
        """
        UPDATE browser_downloads
        SET status = :status,
            sizeBytes = :sizeBytes,
            mimeType = :mimeType,
            fileName = :fileName,
            artifactId = :artifactId,
            relativePath = :relativePath,
            errorMessage = :errorMessage,
            completedAtEpochMs = :completedAtEpochMs
        WHERE id = :id
        """,
    )
    suspend fun updateCompletion(
        id: Long,
        status: String,
        sizeBytes: Long,
        mimeType: String,
        fileName: String,
        artifactId: Long?,
        relativePath: String,
        errorMessage: String,
        completedAtEpochMs: Long?,
    )

    @Query("DELETE FROM browser_downloads WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM browser_downloads WHERE status != 'DOWNLOADING'")
    suspend fun clearCompleted()

    @Query("DELETE FROM browser_downloads WHERE workspaceId = :workspaceId AND status != 'DOWNLOADING'")
    suspend fun clearCompletedForWorkspace(workspaceId: Long)
}


