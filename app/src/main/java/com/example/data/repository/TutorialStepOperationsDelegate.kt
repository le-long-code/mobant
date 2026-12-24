package com.example.data.repository

import android.graphics.Bitmap
import com.example.capture.SlideLevel
import com.example.core.miniapp.ArtifactKind
import com.example.data.local.TutorialDao
import com.example.data.local.TutorialStepEntity
import com.example.data.local.WorkspaceArtifactDao
import com.example.data.local.WorkspaceArtifactEntity
import com.example.data.storage.WorkspaceStorageEngine
import com.example.ui.tutorials.NormalizedFocusRect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Handles step ordering, bulk include/delete, OCR metadata, auto-focus suggestions,
 * and redacted bitmap replacement for TutorialRepository.
 */
internal class TutorialStepOperationsDelegate(
    private val tutorialDao: TutorialDao,
    private val artifactDao: WorkspaceArtifactDao,
    private val storageEngine: WorkspaceStorageEngine,
) {
    suspend fun moveStep(
        tutorialId: Long,
        stepId: Long,
        delta: Int,
    ): List<TutorialStepEntity> = withContext(Dispatchers.IO) {
        val steps = tutorialDao.getStepsForProjectSync(tutorialId).toMutableList()
        val currentIdx = steps.indexOfFirst { it.id == stepId }
        if (currentIdx < 0) return@withContext steps
        val targetIdx = (currentIdx + delta).coerceIn(0, steps.lastIndex)
        if (currentIdx == targetIdx) return@withContext steps

        val moved = steps.removeAt(currentIdx)
        steps.add(targetIdx, moved)
        val reindexed = steps.mapIndexed { idx, item -> item.copy(orderIndex = idx) }
        tutorialDao.updateSteps(reindexed)
        touchProject(tutorialId)
        reindexed
    }

    suspend fun deleteStep(step: TutorialStepEntity): List<TutorialStepEntity> = withContext(Dispatchers.IO) {
        tutorialDao.deleteStepById(step.id)
        val remaining = tutorialDao.getStepsForProjectSync(step.tutorialId)
            .mapIndexed { idx, item -> item.copy(orderIndex = idx) }
        if (remaining.isNotEmpty()) {
            tutorialDao.updateSteps(remaining)
        }
        touchProject(step.tutorialId)
        remaining
    }

    suspend fun setStepsIncluded(
        tutorialId: Long,
        stepIds: List<Long>,
        isIncluded: Boolean,
    ): Int = withContext(Dispatchers.IO) {
        if (stepIds.isEmpty()) return@withContext 0
        tutorialDao.updateStepsIncluded(stepIds, isIncluded)
        touchProject(tutorialId)
        stepIds.size
    }

    suspend fun deleteStepsByIds(
        tutorialId: Long,
        stepIds: List<Long>,
    ): List<TutorialStepEntity> = withContext(Dispatchers.IO) {
        if (stepIds.isNotEmpty()) {
            tutorialDao.deleteStepsByIds(stepIds)
        }
        val remaining = tutorialDao.getStepsForProjectSync(tutorialId)
            .mapIndexed { idx, item -> item.copy(orderIndex = idx) }
        if (remaining.isNotEmpty()) {
            tutorialDao.updateSteps(remaining)
        }
        touchProject(tutorialId)
        remaining
    }

    suspend fun updateStepOcr(
        stepId: Long,
        ocrText: String,
        ocrStatus: String,
    ) = withContext(Dispatchers.IO) {
        tutorialDao.updateStepOcr(stepId = stepId, ocrText = ocrText, ocrStatus = ocrStatus)
    }

    suspend fun updateStepSafeZone(
        tutorialId: Long,
        stepId: Long,
        safeZone: NormalizedFocusRect?,
        status: String,
        touchParentProject: Boolean = true,
    ) = withContext(Dispatchers.IO) {
        tutorialDao.updateStepSafeZone(
            stepId = stepId,
            safeZoneX = safeZone?.x,
            safeZoneY = safeZone?.y,
            safeZoneWidth = safeZone?.width,
            safeZoneHeight = safeZone?.height,
            safeZoneStatus = status,
        )
        if (touchParentProject) {
            touchProject(tutorialId)
        }
    }

    suspend fun updateStepSafeZoneAndLevel(
        tutorialId: Long,
        stepId: Long,
        safeZone: NormalizedFocusRect?,
        status: String,
        level: Int,
        touchParentProject: Boolean = true,
    ) = withContext(Dispatchers.IO) {
        tutorialDao.updateStepSafeZoneAndLevel(
            stepId = stepId,
            safeZoneX = safeZone?.x,
            safeZoneY = safeZone?.y,
            safeZoneWidth = safeZone?.width,
            safeZoneHeight = safeZone?.height,
            safeZoneStatus = status,
            level = SlideLevel.clamp(level),
        )
        if (touchParentProject) {
            touchProject(tutorialId)
        }
    }

    suspend fun updateStepLevel(
        tutorialId: Long,
        stepId: Long,
        level: Int,
        touchParentProject: Boolean = true,
    ) = withContext(Dispatchers.IO) {
        tutorialDao.updateStepLevel(
            stepId = stepId,
            level = SlideLevel.clamp(level),
        )
        if (touchParentProject) {
            touchProject(tutorialId)
        }
    }

    suspend fun applyAutoFocusSuggestions(
        tutorialId: Long,
        suggestions: Map<Long, NormalizedFocusRect>,
    ): Int = withContext(Dispatchers.IO) {
        if (suggestions.isEmpty()) return@withContext 0
        val currentSteps = tutorialDao.getStepsForProjectSync(tutorialId)
        val updated = currentSteps.mapNotNull { step ->
            val rect = suggestions[step.id] ?: return@mapNotNull null
            step.copy(
                focusX = rect.x,
                focusY = rect.y,
                focusWidth = rect.width,
                focusHeight = rect.height,
            )
        }
        if (updated.isNotEmpty()) {
            tutorialDao.updateSteps(updated)
            touchProject(tutorialId)
        }
        updated.size
    }

    suspend fun replaceStepWithRedactedBitmap(
        step: TutorialStepEntity,
        redactedBitmap: Bitmap,
        redactedCount: Int,
    ): TutorialStepEntity? = withContext(Dispatchers.IO) {
        val project = tutorialDao.getProjectById(step.tutorialId) ?: return@withContext null
        val saved = storageEngine.saveBitmapToTutorialSession(
            bitmap = redactedBitmap,
            sessionSlug = project.sessionFolder,
            desiredName = "redacted_${step.id}_${System.currentTimeMillis()}.png",
            compressFormat = Bitmap.CompressFormat.PNG,
            quality = 100,
            mimeType = "image/png",
        ) ?: return@withContext null
        val artifactId = artifactDao.insert(
            WorkspaceArtifactEntity(
                name = saved.displayName,
                folderName = WorkspaceStorageEngine.FOLDER_TUTORIALS,
                relativePath = saved.relativePath,
                kind = ArtifactKind.PHOTO.name,
                mimeType = saved.mimeType,
                sizeBytes = saved.sizeBytes,
                sourceMiniApp = "REDACTION",
                metadataSummary = "Redacted $redactedCount sensitive item(s) from ${step.stepTitle}",
                tags = "tutorial,redacted",
            ),
        )
        val updated = step.copy(
            artifactId = artifactId,
            imageRelativePath = saved.relativePath,
            ocrText = "",
            ocrStatus = "",
            safeZoneX = null,
            safeZoneY = null,
            safeZoneWidth = null,
            safeZoneHeight = null,
            safeZoneStatus = "",
            level = SlideLevel.DEFAULT,
        )
        tutorialDao.updateStep(updated)
        tutorialDao.updateProject(project.copy(updatedAtEpochMs = System.currentTimeMillis()))
        updated
    }

    private suspend fun touchProject(tutorialId: Long) {
        tutorialDao.getProjectById(tutorialId)?.let { project ->
            tutorialDao.updateProject(project.copy(updatedAtEpochMs = System.currentTimeMillis()))
        }
    }
}
