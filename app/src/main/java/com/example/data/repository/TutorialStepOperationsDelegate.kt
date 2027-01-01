package com.example.data.repository

import android.graphics.Bitmap
import com.example.capture.SlideLevel
import com.example.capture.SlideOutline
import com.example.capture.SlideOutlineItem
import com.example.capture.SlideOutlineTree
import com.example.capture.SlideSpatial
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
        extraSafeZones: List<NormalizedFocusRect> = emptyList(),
    ) = withContext(Dispatchers.IO) {
        val encodedExtras = if (safeZone != null) {
            com.example.capture.TextFreeSafeZoneSolver.encodeExtraZones(extraSafeZones)
        } else {
            ""
        }
        tutorialDao.updateStepSafeZone(
            stepId = stepId,
            safeZoneX = safeZone?.x,
            safeZoneY = safeZone?.y,
            safeZoneWidth = safeZone?.width,
            safeZoneHeight = safeZone?.height,
            safeZoneStatus = status,
            extraSafeZonesJson = encodedExtras,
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
        extraSafeZones: List<NormalizedFocusRect> = emptyList(),
    ) = withContext(Dispatchers.IO) {
        val encodedExtras = if (safeZone != null) {
            com.example.capture.TextFreeSafeZoneSolver.encodeExtraZones(extraSafeZones)
        } else {
            ""
        }
        tutorialDao.updateStepSafeZoneAndLevel(
            stepId = stepId,
            safeZoneX = safeZone?.x,
            safeZoneY = safeZone?.y,
            safeZoneWidth = safeZone?.width,
            safeZoneHeight = safeZone?.height,
            safeZoneStatus = status,
            level = SlideLevel.clamp(level),
            extraSafeZonesJson = encodedExtras,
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

    suspend fun updateStepOutline(
        tutorialId: Long,
        stepId: Long,
        outlineLevel: Int,
        isDivider: Boolean,
        touchParentProject: Boolean = true,
    ) = withContext(Dispatchers.IO) {
        tutorialDao.updateStepOutline(
            stepId = stepId,
            outlineLevel = SlideOutline.clamp(outlineLevel),
            isDivider = isDivider,
        )
        if (touchParentProject) {
            touchProject(tutorialId)
        }
    }

    suspend fun updateStepSpatialOffset(
        tutorialId: Long,
        stepId: Long,
        dx: Int,
        dy: Int,
        dz: Int,
        touchParentProject: Boolean = true,
    ) = withContext(Dispatchers.IO) {
        tutorialDao.updateStepSpatialOffset(
            stepId = stepId,
            dx = SlideSpatial.clamp(dx),
            dy = SlideSpatial.clamp(dy),
            dz = SlideSpatial.clamp(dz),
        )
        if (touchParentProject) {
            touchProject(tutorialId)
        }
    }

    suspend fun resetProjectSpatialOffsets(
        tutorialId: Long,
    ) = withContext(Dispatchers.IO) {
        tutorialDao.resetProjectSpatialOffsets(tutorialId)
        touchProject(tutorialId)
    }

    suspend fun updateStepSubjectCutouts(
        tutorialId: Long,
        stepId: Long,
        cutouts: List<com.example.capture.SubjectCutoutRecord>,
        status: String,
        previousCutoutsToDelete: List<com.example.capture.SubjectCutoutRecord> = emptyList(),
        touchParentProject: Boolean = false,
    ) = withContext(Dispatchers.IO) {
        val keptPaths = cutouts.map { it.imageRelativePath }.toSet()
        previousCutoutsToDelete.forEach { old ->
            if (old.imageRelativePath.isNotBlank() && old.imageRelativePath !in keptPaths) {
                runCatching { storageEngine.deleteFile(old.imageRelativePath) }
            }
        }
        val encoded = com.example.capture.SubjectCutoutMath.encodeCutoutRecords(cutouts)
        tutorialDao.updateStepSubjectCutouts(
            stepId = stepId,
            cutoutsJson = encoded,
            status = status,
        )
        if (touchParentProject) {
            touchProject(tutorialId)
        }
    }

    suspend fun moveStepSubtree(
        tutorialId: Long,
        stepId: Long,
        delta: Int,
    ): List<TutorialStepEntity> = withContext(Dispatchers.IO) {
        val steps = tutorialDao.getStepsForProjectSync(tutorialId)
        val outlineItems = steps.toOutlineItems()
        val reorderedIds = SlideOutlineTree.computeMoveSubtreeOrder(outlineItems, stepId, delta)
        val byId = steps.associateBy { it.id }
        val currentIds = steps.map { it.id }
        if (reorderedIds == currentIds) return@withContext steps

        val reindexed = reorderedIds.mapIndexedNotNull { idx, id ->
            byId[id]?.copy(orderIndex = idx)
        }
        tutorialDao.updateSteps(reindexed)
        touchProject(tutorialId)
        reindexed
    }

    suspend fun deleteHeadingKeepSlides(step: TutorialStepEntity): List<TutorialStepEntity> =
        withContext(Dispatchers.IO) {
            val steps = tutorialDao.getStepsForProjectSync(step.tutorialId)
            val promotedLevels = SlideOutlineTree.computePromoteLevelsOnDelete(steps.toOutlineItems(), step.id)
            tutorialDao.deleteStepById(step.id)
            val remaining = tutorialDao.getStepsForProjectSync(step.tutorialId)
                .mapIndexed { idx, item ->
                    val nextOutline = promotedLevels[item.id] ?: item.outlineLevel
                    item.copy(orderIndex = idx, outlineLevel = nextOutline)
                }
            if (remaining.isNotEmpty()) {
                tutorialDao.updateSteps(remaining)
            }
            touchProject(step.tutorialId)
            remaining
        }

    suspend fun deleteSubtree(step: TutorialStepEntity): List<TutorialStepEntity> =
        withContext(Dispatchers.IO) {
            val steps = tutorialDao.getStepsForProjectSync(step.tutorialId)
            val range = SlideOutlineTree.subtreeIndices(steps.toOutlineItems(), step.id)
                ?: return@withContext deleteStep(step)
            val idsToDelete = steps.slice(range).map { it.id }
            if (idsToDelete.isNotEmpty()) {
                tutorialDao.deleteStepsByIds(idsToDelete)
            }
            val remaining = tutorialDao.getStepsForProjectSync(step.tutorialId)
                .mapIndexed { idx, item -> item.copy(orderIndex = idx) }
            if (remaining.isNotEmpty()) {
                tutorialDao.updateSteps(remaining)
            }
            touchProject(step.tutorialId)
            remaining
        }

    suspend fun setSubtreeIncluded(
        tutorialId: Long,
        rootStepId: Long,
        isIncluded: Boolean,
    ): Int = withContext(Dispatchers.IO) {
        val steps = tutorialDao.getStepsForProjectSync(tutorialId)
        val range = SlideOutlineTree.subtreeIndices(steps.toOutlineItems(), rootStepId)
            ?: return@withContext 0
        val targetIds = steps.slice(range).map { it.id }
        if (targetIds.isEmpty()) return@withContext 0
        tutorialDao.updateStepsIncluded(targetIds, isIncluded)
        touchProject(tutorialId)
        targetIds.size
    }

    suspend fun shiftSubtreeOutlineLevel(
        tutorialId: Long,
        rootStepId: Long,
        delta: Int,
    ): Int = withContext(Dispatchers.IO) {
        val steps = tutorialDao.getStepsForProjectSync(tutorialId)
        val shift = SlideOutlineTree.computeShiftSubtreeLevels(steps.toOutlineItems(), rootStepId, delta)
        if (shift.updatedLevels.isEmpty()) return@withContext 0
        val updates = steps.mapNotNull { item ->
            val nextLevel = shift.updatedLevels[item.id] ?: return@mapNotNull null
            item.copy(outlineLevel = nextLevel)
        }
        if (updates.isNotEmpty()) {
            tutorialDao.updateSteps(updates)
            touchProject(tutorialId)
        }
        updates.size
    }

    private fun List<TutorialStepEntity>.toOutlineItems(): List<SlideOutlineItem> =
        map {
            SlideOutlineItem(
                id = it.id,
                uid = it.stepUid,
                title = it.stepTitle,
                outlineLevel = it.outlineLevel,
                isDivider = it.isDivider,
            )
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
                workspaceId = project.workspaceId,
                ownerUserId = project.ownerUserId,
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
            extraSafeZonesJson = "",
            level = SlideLevel.DEFAULT,
        )
        tutorialDao.updateStep(updated)
        tutorialDao.updateProject(project.copy(updatedAtEpochMs = System.currentTimeMillis()))
        updated
    }

    suspend fun cropStepBordersIfNeeded(
        step: TutorialStepEntity,
        touchParentProject: Boolean = true,
    ): BorderCropStepOutcome = withContext(Dispatchers.IO) {
        val existingArtifact = step.artifactId?.let { artifactDao.getById(it) }
        if (existingArtifact?.sourceMiniApp == "TITLE_CARD") {
            return@withContext BorderCropStepOutcome.SKIPPED_TITLE_CARD
        }

        val sourceFile = runCatching { storageEngine.resolveFile(step.imageRelativePath) }.getOrNull()
            ?: return@withContext BorderCropStepOutcome.FAILED
        if (!sourceFile.exists() || !sourceFile.isFile) {
            return@withContext BorderCropStepOutcome.FAILED
        }

        val sourceBitmap = runCatching { android.graphics.BitmapFactory.decodeFile(sourceFile.absolutePath) }.getOrNull()
            ?: return@withContext BorderCropStepOutcome.FAILED
        var croppedBitmap: Bitmap? = null
        try {
            val w = sourceBitmap.width
            val h = sourceBitmap.height
            if (w <= 0 || h <= 0) return@withContext BorderCropStepOutcome.FAILED

            val pixels = IntArray(w * h)
            sourceBitmap.getPixels(pixels, 0, w, 0, 0, w, h)
            val bounds = com.example.capture.BorderCropFilter.findContentBounds(pixels, w, h)
                ?: return@withContext BorderCropStepOutcome.UNCHANGED

            croppedBitmap = Bitmap.createBitmap(sourceBitmap, bounds.left, bounds.top, bounds.width, bounds.height)
            val project = tutorialDao.getProjectById(step.tutorialId)
                ?: return@withContext BorderCropStepOutcome.FAILED
            val saved = storageEngine.saveBitmapToTutorialSession(
                bitmap = croppedBitmap,
                sessionSlug = project.sessionFolder,
                desiredName = "bordercrop_${step.id}_${System.currentTimeMillis()}.png",
                compressFormat = Bitmap.CompressFormat.PNG,
                quality = 100,
                mimeType = "image/png",
            ) ?: return@withContext BorderCropStepOutcome.FAILED

            val artifactId = artifactDao.insert(
                WorkspaceArtifactEntity(
                    workspaceId = project.workspaceId,
                    ownerUserId = project.ownerUserId,
                    name = saved.displayName,
                    folderName = WorkspaceStorageEngine.FOLDER_TUTORIALS,
                    relativePath = saved.relativePath,
                    kind = ArtifactKind.PHOTO.name,
                    mimeType = saved.mimeType,
                    sizeBytes = saved.sizeBytes,
                    sourceMiniApp = existingArtifact?.sourceMiniApp ?: "TUTORIALS",
                    metadataSummary = "Border-cropped ${w}x$h → ${bounds.width}x${bounds.height} (${step.stepTitle})",
                    tags = "tutorial,border_cropped",
                ),
            )

            val remappedFocus = NormalizedFocusRect.fromStep(step)?.let {
                com.example.capture.BorderCropFilter.remapNormalizedRect(it, bounds, w, h)
            }
            val remappedZonesRaw = NormalizedFocusRect.allSafeZonesFromStep(step).mapNotNull {
                com.example.capture.BorderCropFilter.remapNormalizedRect(it, bounds, w, h)
            }
            val remappedZones = com.example.capture.FreeZoneManager.removeOverlapsKeepingLargest(remappedZonesRaw)
            val newPrimary = remappedZones.firstOrNull()
            val newExtras = if (remappedZones.size > 1) remappedZones.drop(1) else emptyList()
            val newStatus = if (newPrimary != null) step.safeZoneStatus else ""
            val newLevel = if (newPrimary != null) {
                SlideLevel.fromAreaFraction(com.example.capture.TextFreeSafeZoneSolver.computeAreaFraction(newPrimary))
            } else {
                SlideLevel.DEFAULT
            }

            val updated = step.copy(
                artifactId = artifactId,
                imageRelativePath = saved.relativePath,
                focusX = remappedFocus?.x,
                focusY = remappedFocus?.y,
                focusWidth = remappedFocus?.width,
                focusHeight = remappedFocus?.height,
                safeZoneX = newPrimary?.x,
                safeZoneY = newPrimary?.y,
                safeZoneWidth = newPrimary?.width,
                safeZoneHeight = newPrimary?.height,
                safeZoneStatus = newStatus,
                extraSafeZonesJson = com.example.capture.TextFreeSafeZoneSolver.encodeExtraZones(newExtras),
                level = if (step.safeZoneX != null) newLevel else step.level,
            )
            tutorialDao.updateStep(updated)
            if (touchParentProject) {
                tutorialDao.updateProject(project.copy(updatedAtEpochMs = System.currentTimeMillis()))
            }
            BorderCropStepOutcome.CROPPED
        } catch (_: Throwable) {
            BorderCropStepOutcome.FAILED
        } finally {
            if (croppedBitmap != null && croppedBitmap !== sourceBitmap && !croppedBitmap.isRecycled) {
                croppedBitmap.recycle()
            }
            if (!sourceBitmap.isRecycled) {
                sourceBitmap.recycle()
            }
        }
    }

    private suspend fun touchProject(tutorialId: Long) {
        tutorialDao.getProjectById(tutorialId)?.let { project ->
            tutorialDao.updateProject(project.copy(updatedAtEpochMs = System.currentTimeMillis()))
        }
    }
}

enum class BorderCropStepOutcome {
    CROPPED,
    UNCHANGED,
    SKIPPED_TITLE_CARD,
    FAILED,
}
