package com.example.data.repository

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import com.example.core.miniapp.ArtifactKind
import com.example.data.export.AndroidPdfDocumentWriter
import com.example.data.export.PdfDocumentWriter
import com.example.data.export.PdfImportConflictResolution
import com.example.data.export.PdfImportInspection
import com.example.data.export.PdfRepoCodec
import com.example.data.export.PdfRepoEntry
import com.example.data.export.TutorialExportResult
import com.example.data.export.TutorialExporter
import com.example.data.export.TutorialPdfExportOptions
import com.example.data.export.TutorialPdfImporter
import com.example.data.local.MobantDatabase
import com.example.data.local.TutorialProjectEntity
import com.example.data.local.TutorialStepEntity
import com.example.data.local.WorkspaceArtifactEntity
import com.example.core.session.SessionDefaults
import com.example.core.session.SessionManager
import com.example.data.storage.WorkspaceStorageEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

data class TutorialPdfImportResult(
    val project: TutorialProjectEntity,
    val importedStepCount: Int,
    val firstStepId: Long?,
    val resolutionApplied: PdfImportConflictResolution,
    val wasRoundTripRepo: Boolean,
)

@OptIn(ExperimentalCoroutinesApi::class)
class TutorialRepository(
    private val context: Context,
    private val database: MobantDatabase = MobantDatabase.getInstance(context),
    private val sessionManager: SessionManager? = null,
    val storageEngine: WorkspaceStorageEngine = WorkspaceStorageEngine(context) {
        sessionManager?.activeSession?.value?.activeWorkspace?.storageSubdir.orEmpty()
    },
    pdfWriter: PdfDocumentWriter = AndroidPdfDocumentWriter,
) {
    private val tutorialDao = database.tutorialDao()
    private val artifactDao = database.artifactDao()
    private val handoffEventDao = database.handoffEventDao()

    private fun activeWorkspaceId(): Long =
        sessionManager?.activeSession?.value?.activeWorkspace?.id ?: SessionDefaults.DEFAULT_WORKSPACE_ID

    private fun activeUserId(): Long =
        sessionManager?.activeSession?.value?.activeUser?.id ?: SessionDefaults.DEFAULT_USER_ID

    val pdfImporter = TutorialPdfImporter(context)
    private val exporter = TutorialExporter(
        context = context,
        storageEngine = storageEngine,
        artifactDao = artifactDao,
        handoffEventDao = handoffEventDao,
        pdfWriter = pdfWriter,
    )
    private val pdfRepoDelegate = TutorialPdfRepoDelegate(
        context = context,
        tutorialDao = tutorialDao,
        artifactDao = artifactDao,
        handoffEventDao = handoffEventDao,
        storageEngine = storageEngine,
        workspaceIdProvider = ::activeWorkspaceId,
        ownerUserIdProvider = ::activeUserId,
    )
    private val benchmarkDelegate = TutorialBenchmarkDelegate(
        tutorialDao = tutorialDao,
        artifactDao = artifactDao,
        handoffEventDao = handoffEventDao,
        storageEngine = storageEngine,
        workspaceIdProvider = ::activeWorkspaceId,
        ownerUserIdProvider = ::activeUserId,
    )
    private val stepOpsDelegate = TutorialStepOperationsDelegate(
        tutorialDao = tutorialDao,
        artifactDao = artifactDao,
        storageEngine = storageEngine,
    )

    val projects: Flow<List<TutorialProjectEntity>> = if (sessionManager == null) {
        tutorialDao.observeAllProjects()
    } else {
        sessionManager.activeSession
            .map { it.activeWorkspace?.id ?: SessionDefaults.DEFAULT_WORKSPACE_ID }
            .distinctUntilChanged()
            .flatMapLatest { workspaceId -> tutorialDao.observeProjectsForWorkspace(workspaceId) }
    }
    val steps: Flow<List<TutorialStepEntity>> = if (sessionManager == null) {
        tutorialDao.observeAllSteps()
    } else {
        sessionManager.activeSession
            .map { it.activeWorkspace?.id ?: SessionDefaults.DEFAULT_WORKSPACE_ID }
            .distinctUntilChanged()
            .flatMapLatest { workspaceId -> tutorialDao.observeStepsForWorkspace(workspaceId) }
    }

    suspend fun createProject(
        title: String,
        targetAppName: String = "",
        captureIntervalMs: Long = TutorialProjectEntity.DEFAULT_CAPTURE_INTERVAL_MS,
    ): TutorialProjectEntity = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val cleanTitle = title.trim().ifEmpty { "Untitled Tutorial" }
        val slugBase = storageEngine.sanitizeFolderName(cleanTitle.lowercase().replace(' ', '_')).take(24)
        val sessionFolder = "${slugBase}_${now.toString().takeLast(6)}"
        storageEngine.ensureTutorialSessionDir(sessionFolder)

        val entity = TutorialProjectEntity(
            workspaceId = activeWorkspaceId(),
            ownerUserId = activeUserId(),
            title = cleanTitle,
            targetAppName = targetAppName.trim(),
            sessionFolder = sessionFolder,
            status = "DRAFT",
            captureIntervalMs = TutorialProjectEntity.clampIntervalMs(captureIntervalMs),
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
        )
        val id = tutorialDao.insertProject(entity)
        entity.copy(id = id)
    }

    suspend fun updateProjectMeta(
        project: TutorialProjectEntity,
        title: String,
        targetAppName: String,
        captureIntervalMs: Long = project.captureIntervalMs,
    ): TutorialProjectEntity = withContext(Dispatchers.IO) {
        val updated = project.copy(
            title = title.trim().ifEmpty { project.title },
            targetAppName = targetAppName.trim(),
            captureIntervalMs = TutorialProjectEntity.clampIntervalMs(captureIntervalMs),
            updatedAtEpochMs = System.currentTimeMillis(),
        )
        tutorialDao.updateProject(updated)
        updated
    }

    suspend fun updateProjectCaptureInterval(
        tutorialId: Long,
        captureIntervalMs: Long,
    ): TutorialProjectEntity? = withContext(Dispatchers.IO) {
        val project = tutorialDao.getProjectById(tutorialId) ?: return@withContext null
        val updated = project.copy(
            captureIntervalMs = TutorialProjectEntity.clampIntervalMs(captureIntervalMs),
            updatedAtEpochMs = System.currentTimeMillis(),
        )
        tutorialDao.updateProject(updated)
        updated
    }

    suspend fun deleteProject(project: TutorialProjectEntity) = withContext(Dispatchers.IO) {
        tutorialDao.deleteProjectById(project.id)
        storageEngine.deleteTutorialSessionDir(project.sessionFolder)
    }

    suspend fun importScreenshots(
        tutorialId: Long,
        uris: List<Uri>,
        sourceMiniApp: String = "TUTORIALS",
        sourceTag: String = "screenshot",
        sourceSummaryLabel: String = "Tutorial step",
        cropBorders: Boolean = com.example.capture.TutorialCaptureController.state.value.smartConfig.recursiveCropBorders,
    ): List<TutorialStepEntity> = withContext(Dispatchers.IO) {
        val project = tutorialDao.getProjectById(tutorialId) ?: return@withContext emptyList()
        val existingSteps = tutorialDao.getStepsForProjectSync(tutorialId)
        var nextIndex = (existingSteps.maxOfOrNull { it.orderIndex } ?: -1) + 1
        val createdSteps = mutableListOf<TutorialStepEntity>()

        for (uri in uris) {
            val copied = storageEngine.copyFromUriToTutorialSession(uri, project.sessionFolder) ?: continue
            var finalRelPath = copied.relativePath
            var finalName = copied.displayName
            var finalMime = copied.mimeType
            var finalSize = copied.sizeBytes
            if (cropBorders) {
                val srcFile = storageEngine.resolveFile(copied.relativePath)
                val decoded = runCatching { android.graphics.BitmapFactory.decodeFile(srcFile.absolutePath) }.getOrNull()
                if (decoded != null) {
                    val cropped = com.example.capture.BorderCropFilter.cropBordersOrNull(decoded)
                    if (cropped != null) {
                        val savedCropped = storageEngine.saveBitmapToTutorialSession(
                            bitmap = cropped,
                            sessionSlug = project.sessionFolder,
                            desiredName = "${srcFile.nameWithoutExtension}_crop.png",
                            compressFormat = Bitmap.CompressFormat.PNG,
                            quality = 100,
                            mimeType = "image/png",
                        )
                        if (!cropped.isRecycled) cropped.recycle()
                        if (savedCropped != null) {
                            runCatching { srcFile.delete() }
                            finalRelPath = savedCropped.relativePath
                            finalName = savedCropped.displayName
                            finalMime = savedCropped.mimeType
                            finalSize = savedCropped.sizeBytes
                        }
                    }
                    if (!decoded.isRecycled) decoded.recycle()
                }
            }
            val artifactId = artifactDao.insert(
                WorkspaceArtifactEntity(
                    workspaceId = project.workspaceId,
                    ownerUserId = project.ownerUserId,
                    name = finalName,
                    folderName = WorkspaceStorageEngine.FOLDER_TUTORIALS,
                    relativePath = finalRelPath,
                    kind = ArtifactKind.PHOTO.name,
                    mimeType = finalMime,
                    sizeBytes = finalSize,
                    sourceMiniApp = sourceMiniApp,
                    metadataSummary = "$sourceSummaryLabel for ${project.title}",
                    tags = "tutorial,$sourceTag",
                ),
            )
            val step = TutorialStepEntity(
                tutorialId = tutorialId,
                orderIndex = nextIndex,
                artifactId = artifactId,
                imageRelativePath = finalRelPath,
                stepTitle = "Step ${nextIndex + 1}",
                actionInstruction = "",
            )
            val stepId = tutorialDao.insertStep(step)
            createdSteps.add(step.copy(id = stepId))
            nextIndex++
        }

        if (createdSteps.isNotEmpty()) {
            tutorialDao.updateProject(project.copy(updatedAtEpochMs = System.currentTimeMillis()))
        }
        createdSteps
    }

    suspend fun addWorkspacePhotoStep(
        tutorialId: Long,
        artifact: WorkspaceArtifactEntity,
    ): TutorialStepEntity? = withContext(Dispatchers.IO) {
        val project = tutorialDao.getProjectById(tutorialId) ?: return@withContext null
        if (!artifact.mimeType.startsWith("image/") && artifact.kind != ArtifactKind.PHOTO.name) {
            return@withContext null
        }
        val existingSteps = tutorialDao.getStepsForProjectSync(tutorialId)
        val nextIndex = (existingSteps.maxOfOrNull { it.orderIndex } ?: -1) + 1
        val step = TutorialStepEntity(
            tutorialId = tutorialId,
            orderIndex = nextIndex,
            artifactId = artifact.id,
            imageRelativePath = artifact.relativePath,
            stepTitle = "Step ${nextIndex + 1}",
            actionInstruction = "",
        )
        val stepId = tutorialDao.insertStep(step)
        tutorialDao.updateProject(project.copy(updatedAtEpochMs = System.currentTimeMillis()))
        step.copy(id = stepId)
    }

    suspend fun getOrCreateLiveCaptureProject(
        preferredTutorialId: Long?,
        defaultIntervalMs: Long = TutorialProjectEntity.DEFAULT_CAPTURE_INTERVAL_MS,
    ): TutorialProjectEntity =
        withContext(Dispatchers.IO) {
            if (preferredTutorialId != null) {
                tutorialDao.getProjectById(preferredTutorialId)?.let { return@withContext it }
            }
            tutorialDao.getMostRecentProjectForWorkspaceSync(activeWorkspaceId())?.let { return@withContext it }
            createProject(
                title = "Live Screen Tutorial",
                targetAppName = "Tablet Screen",
                captureIntervalMs = defaultIntervalMs,
            )
        }

    suspend fun setProjectStatus(tutorialId: Long, status: String) = withContext(Dispatchers.IO) {
        tutorialDao.getProjectById(tutorialId)?.let { project ->
            tutorialDao.updateProject(
                project.copy(
                    status = status,
                    updatedAtEpochMs = System.currentTimeMillis(),
                ),
            )
        }
    }

    suspend fun addCapturedFrameStep(
        tutorialId: Long,
        bitmap: Bitmap,
        captureNote: String = "",
        sourceMiniApp: String = "SCREEN_CAPTURE",
        sourceTag: String = "screen_capture",
        metadataLabel: String = "Live screen capture",
        filePrefix: String = "frame",
        customStepTitle: String? = null,
        outputFormat: com.example.core.camera.FrameOutputFormat = com.example.core.camera.FrameOutputFormat.PNG,
        focusX: Float? = null,
        focusY: Float? = null,
        focusWidth: Float? = null,
        focusHeight: Float? = null,
        outlineLevel: Int = 0,
        isDivider: Boolean = false,
    ): TutorialStepEntity? = withContext(Dispatchers.IO) {
        val project = tutorialDao.getProjectById(tutorialId) ?: return@withContext null
        val saved = storageEngine.saveBitmapToTutorialSession(
            bitmap = bitmap,
            sessionSlug = project.sessionFolder,
            desiredName = "${filePrefix}_${System.currentTimeMillis()}.${outputFormat.extension}",
            compressFormat = outputFormat.compressFormat,
            quality = outputFormat.quality,
            mimeType = outputFormat.mimeType,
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
                sourceMiniApp = sourceMiniApp,
                metadataSummary = "$metadataLabel for ${project.title}",
                tags = "tutorial,$sourceTag",
            ),
        )
        val existingSteps = tutorialDao.getStepsForProjectSync(tutorialId)
        val nextIndex = (existingSteps.maxOfOrNull { it.orderIndex } ?: -1) + 1
        val step = TutorialStepEntity(
            tutorialId = tutorialId,
            orderIndex = nextIndex,
            artifactId = artifactId,
            imageRelativePath = saved.relativePath,
            stepTitle = customStepTitle?.trim()?.takeIf { it.isNotEmpty() } ?: "Step ${nextIndex + 1}",
            actionInstruction = captureNote,
            focusX = focusX,
            focusY = focusY,
            focusWidth = focusWidth,
            focusHeight = focusHeight,
            outlineLevel = com.example.capture.SlideOutline.clamp(outlineLevel),
            isDivider = isDivider,
        )
        val stepId = tutorialDao.insertStep(step)
        tutorialDao.updateProject(project.copy(updatedAtEpochMs = System.currentTimeMillis()))
        step.copy(id = stepId)
    }

    suspend fun addTitleCardStep(
        tutorialId: Long,
        headline: String,
        body: String,
        badgeLabel: String,
        style: com.example.capture.TitleCardStyle,
        outlineLevel: Int = 0,
        isDivider: Boolean = false,
    ): TutorialStepEntity? = withContext(Dispatchers.IO) {
        val bitmap = com.example.capture.TitleCardGenerator.render(
            headline = headline,
            body = body,
            badgeLabel = badgeLabel,
            style = style,
        )
        try {
            addCapturedFrameStep(
                tutorialId = tutorialId,
                bitmap = bitmap,
                captureNote = body.trim(),
                sourceMiniApp = "TITLE_CARD",
                sourceTag = "title_card",
                metadataLabel = "Generated section card",
                filePrefix = "card",
                customStepTitle = headline.trim().ifEmpty { "Section Card" },
                outlineLevel = outlineLevel,
                isDivider = isDivider,
            )
        } finally {
            if (!bitmap.isRecycled) {
                bitmap.recycle()
            }
        }
    }

    suspend fun updateStep(
        step: TutorialStepEntity,
        stepTitle: String,
        actionInstruction: String,
        isIncluded: Boolean,
        focusX: Float? = step.focusX,
        focusY: Float? = step.focusY,
        focusWidth: Float? = step.focusWidth,
        focusHeight: Float? = step.focusHeight,
        level: Int = step.level,
        outlineLevel: Int = step.outlineLevel,
        isDivider: Boolean = step.isDivider,
        spatialDx: Int = step.spatialDx,
        spatialDy: Int = step.spatialDy,
        spatialDz: Int = step.spatialDz,
    ): TutorialStepEntity = withContext(Dispatchers.IO) {
        val updated = step.copy(
            stepTitle = stepTitle.trim().ifEmpty { "Step ${step.orderIndex + 1}" },
            actionInstruction = actionInstruction.trim(),
            isIncluded = isIncluded,
            focusX = focusX,
            focusY = focusY,
            focusWidth = focusWidth,
            focusHeight = focusHeight,
            level = com.example.capture.SlideLevel.clamp(level),
            outlineLevel = com.example.capture.SlideOutline.clamp(outlineLevel),
            isDivider = isDivider,
            spatialDx = com.example.capture.SlideSpatial.clamp(spatialDx),
            spatialDy = com.example.capture.SlideSpatial.clamp(spatialDy),
            spatialDz = com.example.capture.SlideSpatial.clamp(spatialDz),
        )
        tutorialDao.updateStep(updated)
        tutorialDao.getProjectById(step.tutorialId)?.let { project ->
            tutorialDao.updateProject(project.copy(updatedAtEpochMs = System.currentTimeMillis()))
        }
        updated
    }

    suspend fun updateStepFocus(
        step: TutorialStepEntity,
        focusX: Float?,
        focusY: Float?,
        focusWidth: Float?,
        focusHeight: Float?,
    ): TutorialStepEntity = withContext(Dispatchers.IO) {
        val updated = step.copy(
            focusX = focusX,
            focusY = focusY,
            focusWidth = focusWidth,
            focusHeight = focusHeight,
        )
        tutorialDao.updateStep(updated)
        tutorialDao.getProjectById(step.tutorialId)?.let { project ->
            tutorialDao.updateProject(project.copy(updatedAtEpochMs = System.currentTimeMillis()))
        }
        updated
    }

    suspend fun exportSlideshow(
        project: TutorialProjectEntity,
        options: TutorialPdfExportOptions = TutorialPdfExportOptions(),
    ): TutorialExportResult =
        withContext(Dispatchers.IO) {
            val steps = tutorialDao.getStepsForProjectSync(project.id)
            val result = exporter.exportSlideshow(project = project, allSteps = steps, options = options)
            if (result.repoVerified) {
                val updatedProject = project.copy(
                    revision = result.repoRevision,
                    lastSyncedHash = result.repoContentHash,
                    lastSyncedRevision = result.repoRevision,
                    lastSyncedPdfPath = result.pdfArtifact?.relativePath ?: project.lastSyncedPdfPath,
                    updatedAtEpochMs = System.currentTimeMillis(),
                )
                tutorialDao.updateProject(updatedProject)
            }
            result
        }

    suspend fun runPatchBenchmark(
        project: TutorialProjectEntity,
        onProgress: (String) -> Unit = {},
    ): com.example.data.export.TutorialPatchBenchmarkReport =
        benchmarkDelegate.runPatchBenchmark(project = project, onProgress = onProgress)

    suspend fun savePatchBenchmarkReport(
        report: com.example.data.export.TutorialPatchBenchmarkReport,
        format: String,
    ): WorkspaceArtifactEntity =
        benchmarkDelegate.savePatchBenchmarkReport(report = report, format = format)

    suspend fun getProjectByUid(tutorialUid: String): TutorialProjectEntity? =
        withContext(Dispatchers.IO) {
            tutorialDao.getProjectByUid(tutorialUid)
        }

    suspend fun getStepsForProjectSync(tutorialId: Long): List<TutorialStepEntity> =
        withContext(Dispatchers.IO) {
            tutorialDao.getStepsForProjectSync(tutorialId)
        }

    suspend fun computeLocalProjectHash(project: TutorialProjectEntity): String =
        withContext(Dispatchers.IO) {
            val steps = tutorialDao.getStepsForProjectSync(project.id)
            PdfRepoCodec.computeLocalProjectHash(
                project = project,
                steps = steps,
                resolveFile = { rel -> runCatching { storageEngine.resolveFile(rel) }.getOrNull() },
            )
        }

    suspend fun commitPdfImport(
        inspection: PdfImportInspection,
        selectedItemIds: Set<String>,
        targetTitle: String,
        targetAppName: String,
        resolution: PdfImportConflictResolution,
    ): TutorialPdfImportResult = pdfRepoDelegate.commitPdfImport(
        inspection = inspection,
        selectedItemIds = selectedItemIds,
        targetTitle = targetTitle,
        targetAppName = targetAppName,
        resolution = resolution,
    )

    suspend fun scanWorkspacePdfRepo(allArtifacts: List<WorkspaceArtifactEntity>): List<PdfRepoEntry> =
        pdfRepoDelegate.scanWorkspacePdfRepo(allArtifacts)

    suspend fun scanSafPdfRepo(treeUriString: String, folderDisplayName: String): List<PdfRepoEntry> =
        pdfRepoDelegate.scanSafPdfRepo(treeUriString, folderDisplayName)

    suspend fun moveStep(
        tutorialId: Long,
        stepId: Long,
        delta: Int,
    ): List<TutorialStepEntity> = stepOpsDelegate.moveStep(tutorialId, stepId, delta)

    suspend fun deleteStep(step: TutorialStepEntity): List<TutorialStepEntity> =
        stepOpsDelegate.deleteStep(step)

    suspend fun setStepsIncluded(
        tutorialId: Long,
        stepIds: List<Long>,
        isIncluded: Boolean,
    ): Int = stepOpsDelegate.setStepsIncluded(tutorialId, stepIds, isIncluded)

    suspend fun deleteStepsByIds(
        tutorialId: Long,
        stepIds: List<Long>,
    ): List<TutorialStepEntity> = stepOpsDelegate.deleteStepsByIds(tutorialId, stepIds)

    suspend fun updateStepOcr(
        stepId: Long,
        ocrText: String,
        ocrStatus: String,
    ) = stepOpsDelegate.updateStepOcr(stepId, ocrText, ocrStatus)

    suspend fun updateStepSafeZone(
        tutorialId: Long,
        stepId: Long,
        safeZone: com.example.ui.tutorials.NormalizedFocusRect?,
        status: String,
        touchParentProject: Boolean = true,
        extraSafeZones: List<com.example.ui.tutorials.NormalizedFocusRect> = emptyList(),
    ) = stepOpsDelegate.updateStepSafeZone(
        tutorialId = tutorialId,
        stepId = stepId,
        safeZone = safeZone,
        status = status,
        touchParentProject = touchParentProject,
        extraSafeZones = extraSafeZones,
    )

    suspend fun updateStepSafeZoneAndLevel(
        tutorialId: Long,
        stepId: Long,
        safeZone: com.example.ui.tutorials.NormalizedFocusRect?,
        status: String,
        level: Int,
        touchParentProject: Boolean = true,
        extraSafeZones: List<com.example.ui.tutorials.NormalizedFocusRect> = emptyList(),
    ) = stepOpsDelegate.updateStepSafeZoneAndLevel(
        tutorialId = tutorialId,
        stepId = stepId,
        safeZone = safeZone,
        status = status,
        level = level,
        touchParentProject = touchParentProject,
        extraSafeZones = extraSafeZones,
    )

    suspend fun updateStepLevel(
        tutorialId: Long,
        stepId: Long,
        level: Int,
        touchParentProject: Boolean = true,
    ) = stepOpsDelegate.updateStepLevel(
        tutorialId = tutorialId,
        stepId = stepId,
        level = level,
        touchParentProject = touchParentProject,
    )

    suspend fun updateStepOutline(
        tutorialId: Long,
        stepId: Long,
        outlineLevel: Int,
        isDivider: Boolean,
        touchParentProject: Boolean = true,
    ) = stepOpsDelegate.updateStepOutline(
        tutorialId = tutorialId,
        stepId = stepId,
        outlineLevel = outlineLevel,
        isDivider = isDivider,
        touchParentProject = touchParentProject,
    )

    suspend fun updateStepSpatialOffset(
        tutorialId: Long,
        stepId: Long,
        dx: Int,
        dy: Int,
        dz: Int,
        touchParentProject: Boolean = true,
    ) = stepOpsDelegate.updateStepSpatialOffset(
        tutorialId = tutorialId,
        stepId = stepId,
        dx = dx,
        dy = dy,
        dz = dz,
        touchParentProject = touchParentProject,
    )

    suspend fun resetProjectSpatialOffsets(
        tutorialId: Long,
    ) = stepOpsDelegate.resetProjectSpatialOffsets(tutorialId)

    suspend fun moveStepSubtree(
        tutorialId: Long,
        stepId: Long,
        delta: Int,
    ): List<TutorialStepEntity> = stepOpsDelegate.moveStepSubtree(tutorialId, stepId, delta)

    suspend fun deleteHeadingKeepSlides(step: TutorialStepEntity): List<TutorialStepEntity> =
        stepOpsDelegate.deleteHeadingKeepSlides(step)

    suspend fun deleteSubtree(step: TutorialStepEntity): List<TutorialStepEntity> =
        stepOpsDelegate.deleteSubtree(step)

    suspend fun setSubtreeIncluded(
        tutorialId: Long,
        rootStepId: Long,
        isIncluded: Boolean,
    ): Int = stepOpsDelegate.setSubtreeIncluded(tutorialId, rootStepId, isIncluded)

    suspend fun shiftSubtreeOutlineLevel(
        tutorialId: Long,
        rootStepId: Long,
        delta: Int,
    ): Int = stepOpsDelegate.shiftSubtreeOutlineLevel(tutorialId, rootStepId, delta)

    suspend fun applyAutoFocusSuggestions(
        tutorialId: Long,
        suggestions: Map<Long, com.example.ui.tutorials.NormalizedFocusRect>,
    ): Int = stepOpsDelegate.applyAutoFocusSuggestions(tutorialId, suggestions)

    suspend fun replaceStepWithRedactedBitmap(
        step: TutorialStepEntity,
        redactedBitmap: Bitmap,
        redactedCount: Int,
    ): TutorialStepEntity? = stepOpsDelegate.replaceStepWithRedactedBitmap(step, redactedBitmap, redactedCount)

    suspend fun cropStepBordersIfNeeded(
        step: TutorialStepEntity,
        touchParentProject: Boolean = true,
    ): BorderCropStepOutcome = stepOpsDelegate.cropStepBordersIfNeeded(step, touchParentProject)

    suspend fun getProjectSessionFolder(tutorialId: Long): String? = withContext(Dispatchers.IO) {
        tutorialDao.getProjectById(tutorialId)?.sessionFolder
    }

    suspend fun saveCutoutWebpBytes(
        sessionFolder: String,
        fileName: String,
        bytes: ByteArray,
    ): String? = withContext(Dispatchers.IO) {
        storageEngine.saveBytesToTutorialCutouts(sessionFolder, fileName, bytes)
    }

    suspend fun updateStepSubjectCutouts(
        tutorialId: Long,
        stepId: Long,
        cutouts: List<com.example.capture.SubjectCutoutRecord>,
        status: String,
        previousCutoutsToDelete: List<com.example.capture.SubjectCutoutRecord> = emptyList(),
        touchParentProject: Boolean = false,
    ) = stepOpsDelegate.updateStepSubjectCutouts(
        tutorialId = tutorialId,
        stepId = stepId,
        cutouts = cutouts,
        status = status,
        previousCutoutsToDelete = previousCutoutsToDelete,
        touchParentProject = touchParentProject,
    )
}
