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

@Dao
interface TutorialDao {
    @Query("SELECT * FROM tutorial_projects ORDER BY updatedAtEpochMs DESC")
    fun observeAllProjects(): Flow<List<TutorialProjectEntity>>

    @Query("SELECT * FROM tutorial_projects ORDER BY updatedAtEpochMs DESC")
    suspend fun getAllProjectsSync(): List<TutorialProjectEntity>

    @Query("SELECT * FROM tutorial_projects WHERE id = :id LIMIT 1")
    suspend fun getProjectById(id: Long): TutorialProjectEntity?

    @Query("SELECT * FROM tutorial_projects WHERE tutorialUid = :tutorialUid LIMIT 1")
    suspend fun getProjectByUid(tutorialUid: String): TutorialProjectEntity?

    @Query("SELECT * FROM tutorial_projects ORDER BY updatedAtEpochMs DESC LIMIT 1")
    suspend fun getMostRecentProjectSync(): TutorialProjectEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertProject(project: TutorialProjectEntity): Long

    @Update
    suspend fun updateProject(project: TutorialProjectEntity)

    @Query("DELETE FROM tutorial_projects WHERE id = :id")
    suspend fun deleteProjectById(id: Long)

    @Query("SELECT * FROM tutorial_steps ORDER BY tutorialId ASC, orderIndex ASC")
    fun observeAllSteps(): Flow<List<TutorialStepEntity>>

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
}

@Dao
interface ImageEditRecipeDao {
    @Query("SELECT * FROM image_edit_recipes WHERE sourceKey = :sourceKey LIMIT 1")
    suspend fun getBySourceKey(sourceKey: String): ImageEditRecipeEntity?

    @Query("SELECT * FROM image_edit_recipes ORDER BY updatedAtEpochMs DESC")
    fun observeAll(): Flow<List<ImageEditRecipeEntity>>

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

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: PdfEditRecipeEntity)

    @Query("DELETE FROM pdf_edit_recipes WHERE sourceKey = :sourceKey")
    suspend fun deleteBySourceKey(sourceKey: String)
}

@Dao
interface TextDocumentDao {
    @Query("SELECT * FROM text_documents ORDER BY isPinned DESC, lastOpenedAtEpochMs DESC")
    fun observeAll(): Flow<List<TextDocumentEntity>>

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

