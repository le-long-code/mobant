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
import com.example.data.storage.WorkspaceStorageEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

data class TutorialPdfImportResult(
    val project: TutorialProjectEntity,
    val importedStepCount: Int,
    val firstStepId: Long?,
    val resolutionApplied: PdfImportConflictResolution,
    val wasRoundTripRepo: Boolean,
)

class TutorialRepository(
    private val context: Context,
    private val database: MobantDatabase = MobantDatabase.getInstance(context),
    val storageEngine: WorkspaceStorageEngine = WorkspaceStorageEngine(context),
    pdfWriter: PdfDocumentWriter = AndroidPdfDocumentWriter,
) {
    private val tutorialDao = database.tutorialDao()
    private val artifactDao = database.artifactDao()
    private val handoffEventDao = database.handoffEventDao()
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
    )
    private val benchmarkDelegate = TutorialBenchmarkDelegate(
        tutorialDao = tutorialDao,
        artifactDao = artifactDao,
        handoffEventDao = handoffEventDao,
        storageEngine = storageEngine,
    )

    val projects: Flow<List<TutorialProjectEntity>> = tutorialDao.observeAllProjects()
    val steps: Flow<List<TutorialStepEntity>> = tutorialDao.observeAllSteps()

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
    ): List<TutorialStepEntity> = withContext(Dispatchers.IO) {
        val project = tutorialDao.getProjectById(tutorialId) ?: return@withContext emptyList()
        val existingSteps = tutorialDao.getStepsForProjectSync(tutorialId)
        var nextIndex = (existingSteps.maxOfOrNull { it.orderIndex } ?: -1) + 1
        val createdSteps = mutableListOf<TutorialStepEntity>()

        for (uri in uris) {
            val copied = storageEngine.copyFromUriToTutorialSession(uri, project.sessionFolder) ?: continue
            val artifactId = artifactDao.insert(
                WorkspaceArtifactEntity(
                    name = copied.displayName,
                    folderName = WorkspaceStorageEngine.FOLDER_TUTORIALS,
                    relativePath = copied.relativePath,
                    kind = ArtifactKind.PHOTO.name,
                    mimeType = copied.mimeType,
                    sizeBytes = copied.sizeBytes,
                    sourceMiniApp = sourceMiniApp,
                    metadataSummary = "$sourceSummaryLabel for ${project.title}",
                    tags = "tutorial,$sourceTag",
                ),
            )
            val step = TutorialStepEntity(
                tutorialId = tutorialId,
                orderIndex = nextIndex,
                artifactId = artifactId,
                imageRelativePath = copied.relativePath,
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
            tutorialDao.getMostRecentProjectSync()?.let { return@withContext it }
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
    ): TutorialStepEntity = withContext(Dispatchers.IO) {
        val updated = step.copy(
            stepTitle = stepTitle.trim().ifEmpty { "Step ${step.orderIndex + 1}" },
            actionInstruction = actionInstruction.trim(),
            isIncluded = isIncluded,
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
        tutorialDao.getProjectById(tutorialId)?.let { project ->
            tutorialDao.updateProject(project.copy(updatedAtEpochMs = System.currentTimeMillis()))
        }
        reindexed
    }

    suspend fun deleteStep(step: TutorialStepEntity): List<TutorialStepEntity> = withContext(Dispatchers.IO) {
        tutorialDao.deleteStepById(step.id)
        val remaining = tutorialDao.getStepsForProjectSync(step.tutorialId)
            .mapIndexed { idx, item -> item.copy(orderIndex = idx) }
        if (remaining.isNotEmpty()) {
            tutorialDao.updateSteps(remaining)
        }
        tutorialDao.getProjectById(step.tutorialId)?.let { project ->
            tutorialDao.updateProject(project.copy(updatedAtEpochMs = System.currentTimeMillis()))
        }
        remaining
    }

    suspend fun setStepsIncluded(
        tutorialId: Long,
        stepIds: List<Long>,
        isIncluded: Boolean,
    ): Int = withContext(Dispatchers.IO) {
        if (stepIds.isEmpty()) return@withContext 0
        tutorialDao.updateStepsIncluded(stepIds, isIncluded)
        tutorialDao.getProjectById(tutorialId)?.let { project ->
            tutorialDao.updateProject(project.copy(updatedAtEpochMs = System.currentTimeMillis()))
        }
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
        tutorialDao.getProjectById(tutorialId)?.let { project ->
            tutorialDao.updateProject(project.copy(updatedAtEpochMs = System.currentTimeMillis()))
        }
        remaining
    }

    suspend fun updateStepOcr(
        stepId: Long,
        ocrText: String,
        ocrStatus: String,
    ) = withContext(Dispatchers.IO) {
        tutorialDao.updateStepOcr(stepId = stepId, ocrText = ocrText, ocrStatus = ocrStatus)
    }

    suspend fun applyAutoFocusSuggestions(
        tutorialId: Long,
        suggestions: Map<Long, com.example.ui.tutorials.NormalizedFocusRect>,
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
            tutorialDao.getProjectById(tutorialId)?.let { project ->
                tutorialDao.updateProject(project.copy(updatedAtEpochMs = System.currentTimeMillis()))
            }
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
        )
        tutorialDao.updateStep(updated)
        tutorialDao.updateProject(project.copy(updatedAtEpochMs = System.currentTimeMillis()))
        updated
    }
}
