package com.example.data.repository

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.example.core.miniapp.ArtifactKind
import com.example.data.export.AndroidPdfDocumentWriter
import com.example.data.export.PdfDocumentWriter
import com.example.data.export.PdfImportConflictResolution
import com.example.data.export.PdfImportInspection
import com.example.data.export.PdfRepoCodec
import com.example.data.export.PdfRepoEntry
import com.example.data.export.RepoSourceKind
import com.example.data.export.TutorialExportResult
import com.example.data.export.TutorialExporter
import com.example.data.export.TutorialPdfExportOptions
import com.example.data.export.TutorialPdfImporter
import com.example.data.local.MobantDatabase
import com.example.data.local.TutorialProjectEntity
import com.example.data.local.TutorialStepEntity
import com.example.data.local.WorkspaceArtifactEntity
import com.example.data.storage.WorkspaceStorageEngine
import java.io.File
import java.util.UUID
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
        withContext(Dispatchers.IO) {
            val steps = tutorialDao.getStepsForProjectSync(project.id)
            com.example.data.export.TutorialPatchBenchmark.runBenchmark(
                project = project,
                allSteps = steps,
                resolveFile = { rel -> runCatching { storageEngine.resolveFile(rel) }.getOrNull() },
                onProgress = onProgress,
            )
        }

    suspend fun savePatchBenchmarkReport(
        report: com.example.data.export.TutorialPatchBenchmarkReport,
        format: String,
    ): com.example.data.local.WorkspaceArtifactEntity =
        withContext(Dispatchers.IO) {
            val normalizedFormat = format.lowercase(java.util.Locale.US)
            val isJson = normalizedFormat == "json"
            val ext = if (isJson) "json" else "csv"
            val mime = if (isJson) "application/json" else "text/csv"
            val slug = storageEngine.sanitizeFolderName(
                report.projectTitle.lowercase(java.util.Locale.US).replace(' ', '_'),
            ).take(24)
            val suffix = report.generatedAtEpochMs.toString().takeLast(5)
            val fileName = "patch_benchmark_${slug}_$suffix.$ext"
            val content = if (isJson) {
                com.example.data.export.TutorialPatchBenchmark.toJson(report)
            } else {
                com.example.data.export.TutorialPatchBenchmark.toCsv(report)
            }
            val file = storageEngine.writeTextFile(
                com.example.data.storage.WorkspaceStorageEngine.FOLDER_TUTORIALS,
                fileName,
                content,
            )
            val winner = report.winningStrategy
            val winnerSummary = winner?.let {
                "winner ${it.strategy.shortLabel} (${String.format(java.util.Locale.US, "%.1f%%", it.savingsPercentVsPng)} vs PNG)"
            } ?: "no winner"
            val now = System.currentTimeMillis()
            val entity = com.example.data.local.WorkspaceArtifactEntity(
                name = file.name,
                folderName = com.example.data.storage.WorkspaceStorageEngine.FOLDER_TUTORIALS,
                relativePath = storageEngine.relativePathFor(file),
                kind = com.example.core.miniapp.ArtifactKind.DOCUMENT.name,
                mimeType = mime,
                sizeBytes = file.length(),
                sourceMiniApp = "TUTORIALS",
                metadataSummary = "Patch benchmark ${ext.uppercase(java.util.Locale.US)} (${report.totalSteps} steps, $winnerSummary)",
                tags = "tutorial,benchmark,patch,$ext,$slug",
                createdAtEpochMs = now,
                updatedAtEpochMs = now,
            )
            val id = artifactDao.insert(entity)
            handoffEventDao.insert(
                com.example.data.local.HandoffEventEntity(
                    fromMiniApp = "Tutorials",
                    toMiniApp = "File Manager",
                    actionLabel = "Export Patch Benchmark (${ext.uppercase(java.util.Locale.US)})",
                    artifactName = file.name,
                    timestampEpochMs = now,
                ),
            )
            entity.copy(id = id)
        }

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
    ): TutorialPdfImportResult = withContext(Dispatchers.IO) {
        val chosenItems = inspection.items.filter { it.id in selectedItemIds }
        require(chosenItems.isNotEmpty()) { "Select at least one slide or page to import." }

        val now = System.currentTimeMillis()
        val manifest = inspection.manifest
        val existingMatch = inspection.matchedLocalProject
        val cleanTitle = targetTitle.trim().ifEmpty { inspection.suggestedTitle.ifEmpty { "Imported PDF Tutorial" } }
        val cleanTargetApp = targetAppName.trim()

        // Decide whether we mutate existingMatch or create a new project
        val isReplaceExisting = existingMatch != null && resolution == PdfImportConflictResolution.REPLACE
        val isMergeExisting = existingMatch != null && resolution == PdfImportConflictResolution.MERGE
        val isBranchNewCopy = existingMatch != null && resolution == PdfImportConflictResolution.NEW_COPY

        val targetProject: TutorialProjectEntity = when {
            isReplaceExisting -> {
                val updated = existingMatch.copy(
                    title = cleanTitle,
                    targetAppName = cleanTargetApp,
                    captureIntervalMs = manifest?.captureIntervalMs
                        ?.let(TutorialProjectEntity::clampIntervalMs)
                        ?: existingMatch.captureIntervalMs,
                    revision = manifest?.revision ?: existingMatch.revision,
                    lastSyncedHash = manifest?.contentHash ?: existingMatch.lastSyncedHash,
                    lastSyncedRevision = manifest?.revision ?: existingMatch.lastSyncedRevision,
                    lastSyncedPdfPath = inspection.sourceRelativePath ?: existingMatch.lastSyncedPdfPath,
                    updatedAtEpochMs = now,
                )
                tutorialDao.updateProject(updated)
                updated
            }
            isMergeExisting -> {
                val updated = existingMatch.copy(
                    title = cleanTitle,
                    targetAppName = cleanTargetApp,
                    revision = maxOf(existingMatch.revision, manifest?.revision ?: existingMatch.revision),
                    lastSyncedRevision = manifest?.revision ?: existingMatch.lastSyncedRevision,
                    lastSyncedPdfPath = inspection.sourceRelativePath ?: existingMatch.lastSyncedPdfPath,
                    updatedAtEpochMs = now,
                )
                tutorialDao.updateProject(updated)
                updated
            }
            else -> {
                // First-time repo import preserves manifest UID/revision/hash so Repo shows IN_SYNC.
                // Explicit NEW_COPY branch generates a fresh UID so it never collides with local original.
                val slugBase = storageEngine.sanitizeFolderName(cleanTitle.lowercase().replace(' ', '_')).take(24)
                val sessionFolder = "${slugBase}_${now.toString().takeLast(6)}"
                storageEngine.ensureTutorialSessionDir(sessionFolder)
                val preserveManifestIdentity = manifest != null && !isBranchNewCopy
                val newEntity = TutorialProjectEntity(
                    title = cleanTitle,
                    targetAppName = cleanTargetApp,
                    sessionFolder = sessionFolder,
                    status = "DRAFT",
                    captureIntervalMs = manifest?.captureIntervalMs
                        ?.let(TutorialProjectEntity::clampIntervalMs)
                        ?: TutorialProjectEntity.DEFAULT_CAPTURE_INTERVAL_MS,
                    tutorialUid = if (preserveManifestIdentity) manifest.tutorialUid else UUID.randomUUID().toString(),
                    revision = if (preserveManifestIdentity) manifest.revision else 1,
                    lastSyncedHash = if (preserveManifestIdentity) manifest.contentHash else "",
                    lastSyncedRevision = if (preserveManifestIdentity) manifest.revision else 0,
                    lastSyncedPdfPath = if (preserveManifestIdentity) inspection.sourceRelativePath.orEmpty() else "",
                    createdAtEpochMs = now,
                    updatedAtEpochMs = now,
                )
                val id = tutorialDao.insertProject(newEntity)
                newEntity.copy(id = id)
            }
        }

        val sessionDir = storageEngine.ensureTutorialSessionDir(targetProject.sessionFolder)
        var importedStepCount = 0
        var firstStepId: Long? = null

        suspend fun copyAsset(assetPath: String, preferredMime: String, stepIndex: Int, stepUid: String): Pair<Long, String> =
            copyPdfAssetIntoSession(
                sessionDir = sessionDir,
                sourceDisplayName = inspection.sourceDisplayName,
                isMobantRepoPdf = inspection.isMobantRepoPdf,
                assetPath = assetPath,
                preferredMime = preferredMime,
                stepIndex = stepIndex,
                stepUid = stepUid,
            )

        if (isReplaceExisting) {
            val oldSteps = tutorialDao.getStepsForProjectSync(targetProject.id)
            if (oldSteps.isNotEmpty()) {
                tutorialDao.deleteStepsByIds(oldSteps.map { it.id })
            }
        }

        if (isMergeExisting) {
            val existingSteps = tutorialDao.getStepsForProjectSync(targetProject.id)
            val existingByUid = existingSteps.associateBy { it.stepUid }
            val mergedOrder = mutableListOf<TutorialStepEntity>()
            val consumedLocalIds = mutableSetOf<Long>()

            chosenItems.forEachIndexed { idx, item ->
                val local = existingByUid[item.stepUid]
                if (local != null) {
                    consumedLocalIds.add(local.id)
                    val localFile = runCatching { storageEngine.resolveFile(local.imageRelativePath) }.getOrNull()
                    val localHash = if (localFile != null && localFile.exists()) PdfRepoCodec.sha256File(localFile) else ""
                    val (artifactId, relPath) = if (item.assetSha256.isNotEmpty() && localHash == item.assetSha256) {
                        (local.artifactId ?: 0L) to local.imageRelativePath
                    } else {
                        copyAsset(item.assetFilePath, item.assetMimeType, idx, item.stepUid)
                    }
                    val updated = local.copy(
                        orderIndex = mergedOrder.size,
                        artifactId = if (artifactId == 0L) local.artifactId else artifactId,
                        imageRelativePath = relPath,
                        stepTitle = item.title.trim().ifEmpty { "Step ${idx + 1}" },
                        actionInstruction = item.instruction.trim(),
                        focusX = item.focusX,
                        focusY = item.focusY,
                        focusWidth = item.focusWidth,
                        focusHeight = item.focusHeight,
                        isIncluded = item.isIncluded,
                        ocrText = item.ocrText,
                        ocrStatus = item.ocrStatus,
                        sourceContentHash = item.assetSha256,
                    )
                    tutorialDao.updateStep(updated)
                    mergedOrder.add(updated)
                    if (firstStepId == null) firstStepId = updated.id
                    importedStepCount++
                } else {
                    val (artifactId, relPath) = copyAsset(item.assetFilePath, item.assetMimeType, idx, item.stepUid)
                    val newStep = TutorialStepEntity(
                        tutorialId = targetProject.id,
                        orderIndex = mergedOrder.size,
                        artifactId = artifactId,
                        imageRelativePath = relPath,
                        stepTitle = item.title.trim().ifEmpty { "Step ${idx + 1}" },
                        actionInstruction = item.instruction.trim(),
                        focusX = item.focusX,
                        focusY = item.focusY,
                        focusWidth = item.focusWidth,
                        focusHeight = item.focusHeight,
                        isIncluded = item.isIncluded,
                        ocrText = item.ocrText,
                        ocrStatus = item.ocrStatus,
                        stepUid = item.stepUid,
                        sourceContentHash = item.assetSha256,
                    )
                    val newId = tutorialDao.insertStep(newStep)
                    mergedOrder.add(newStep.copy(id = newId))
                    if (firstStepId == null) firstStepId = newId
                    importedStepCount++
                }
            }

            // Preserve local-only steps after merged incoming steps
            existingSteps
                .filter { it.id !in consumedLocalIds }
                .sortedBy { it.orderIndex }
                .forEach { localOnly ->
                    val reindexed = localOnly.copy(orderIndex = mergedOrder.size)
                    tutorialDao.updateStep(reindexed)
                    mergedOrder.add(reindexed)
                }

            val postHash = PdfRepoCodec.computeLocalProjectHash(
                project = targetProject,
                steps = mergedOrder,
                resolveFile = { rel -> runCatching { storageEngine.resolveFile(rel) }.getOrNull() },
            )
            if (manifest != null && postHash == manifest.contentHash) {
                tutorialDao.updateProject(targetProject.copy(lastSyncedHash = postHash, updatedAtEpochMs = now))
            }
        } else {
            chosenItems.forEachIndexed { idx, item ->
                val stepUidToUse = if (isBranchNewCopy) UUID.randomUUID().toString() else item.stepUid
                val (artifactId, relPath) = copyAsset(item.assetFilePath, item.assetMimeType, idx, stepUidToUse)
                val step = TutorialStepEntity(
                    tutorialId = targetProject.id,
                    orderIndex = idx,
                    artifactId = artifactId,
                    imageRelativePath = relPath,
                    stepTitle = item.title.trim().ifEmpty { "Step ${idx + 1}" },
                    actionInstruction = item.instruction.trim(),
                    focusX = item.focusX,
                    focusY = item.focusY,
                    focusWidth = item.focusWidth,
                    focusHeight = item.focusHeight,
                    isIncluded = item.isIncluded,
                    ocrText = item.ocrText,
                    ocrStatus = item.ocrStatus,
                    stepUid = stepUidToUse,
                    sourceContentHash = item.assetSha256,
                )
                val stepId = tutorialDao.insertStep(step)
                if (firstStepId == null) firstStepId = stepId
                importedStepCount++
            }
        }

        val actionDesc = when {
            isReplaceExisting -> "Replaced tutorial from PDF ($importedStepCount slides)"
            isMergeExisting -> "Merged PDF into tutorial ($importedStepCount slides)"
            inspection.isMobantRepoPdf -> "Imported round-trip PDF ($importedStepCount slides)"
            else -> "Extracted PDF into tutorial ($importedStepCount slides)"
        }
        handoffEventDao.insert(
            com.example.data.local.HandoffEventEntity(
                fromMiniApp = if (inspection.isMobantRepoPdf) "PDF Repo" else "PDF Import",
                toMiniApp = "Tutorials",
                actionLabel = actionDesc,
                artifactName = inspection.sourceDisplayName,
                timestampEpochMs = now,
            ),
        )

        TutorialPdfImportResult(
            project = targetProject,
            importedStepCount = importedStepCount,
            firstStepId = firstStepId,
            resolutionApplied = if (existingMatch != null) resolution else PdfImportConflictResolution.NEW_COPY,
            wasRoundTripRepo = inspection.isMobantRepoPdf,
        )
    }

    private suspend fun copyPdfAssetIntoSession(
        sessionDir: File,
        sourceDisplayName: String,
        isMobantRepoPdf: Boolean,
        assetPath: String,
        preferredMime: String,
        stepIndex: Int,
        stepUid: String,
    ): Pair<Long, String> {
        val src = File(assetPath)
        val ext = src.extension.lowercase().ifEmpty {
            when (preferredMime) {
                "image/jpeg" -> "jpg"
                "image/webp" -> "webp"
                else -> "png"
            }
        }
        val desiredName = "pdf_s${String.format("%02d", stepIndex + 1)}_${stepUid.take(6)}.$ext"
        var dest = File(sessionDir, storageEngine.sanitizeFileName(desiredName))
        if (dest.exists()) {
            val suffix = System.currentTimeMillis().toString().takeLast(4)
            dest = File(sessionDir, "pdf_s${String.format("%02d", stepIndex + 1)}_${stepUid.take(6)}_$suffix.$ext")
        }
        src.copyTo(dest, overwrite = true)
        val relPath = storageEngine.relativePathFor(dest)
        val mime = when (ext) {
            "jpg", "jpeg" -> "image/jpeg"
            "webp" -> "image/webp"
            else -> "image/png"
        }
        val artifactId = artifactDao.insert(
            WorkspaceArtifactEntity(
                name = dest.name,
                folderName = WorkspaceStorageEngine.FOLDER_TUTORIALS,
                relativePath = relPath,
                kind = ArtifactKind.PHOTO.name,
                mimeType = mime,
                sizeBytes = dest.length(),
                sourceMiniApp = if (isMobantRepoPdf) "PDF_REPO" else "PDF_IMPORT",
                metadataSummary = "Slide ${stepIndex + 1} from $sourceDisplayName",
                tags = if (isMobantRepoPdf) "tutorial,pdf,repo" else "tutorial,pdf,import",
            ),
        )
        return artifactId to relPath
    }

    suspend fun scanWorkspacePdfRepo(allArtifacts: List<WorkspaceArtifactEntity>): List<PdfRepoEntry> =
        withContext(Dispatchers.IO) {
            val pdfArtifacts = allArtifacts.filter {
                it.mimeType.equals("application/pdf", ignoreCase = true) ||
                    it.name.lowercase().endsWith(".pdf")
            }.sortedByDescending { it.updatedAtEpochMs }

            val localProjects = tutorialDao.getAllProjectsSync()
            val localByUid = localProjects.associateBy { it.tutorialUid }
            val localHashCache = mutableMapOf<String, String>()

            pdfArtifacts.mapNotNull { artifact ->
                val file = runCatching { storageEngine.resolveFile(artifact.relativePath) }.getOrNull()
                    ?: return@mapNotNull null
                if (!file.exists() || !file.isFile) return@mapNotNull null

                val header = PdfRepoCodec.peekHeader(context, file)
                val matched = header?.tutorialUid?.let { localByUid[it] }
                val localHash = if (matched != null) {
                    localHashCache.getOrPut(matched.tutorialUid) {
                        val steps = tutorialDao.getStepsForProjectSync(matched.id)
                        PdfRepoCodec.computeLocalProjectHash(
                            project = matched,
                            steps = steps,
                            resolveFile = { rel -> runCatching { storageEngine.resolveFile(rel) }.getOrNull() },
                        )
                    }
                } else null

                val status = PdfRepoCodec.computeSyncStatus(header, matched, localHash)
                PdfRepoEntry(
                    id = "ws_${artifact.id}",
                    sourceKind = RepoSourceKind.WORKSPACE,
                    displayName = artifact.name,
                    locationLabel = "/${artifact.folderName}",
                    relativePath = artifact.relativePath,
                    artifactId = artifact.id,
                    sizeBytes = file.length(),
                    lastModifiedMs = file.lastModified().takeIf { it > 0L } ?: artifact.updatedAtEpochMs,
                    header = header,
                    matchedProjectId = matched?.id,
                    matchedProjectTitle = matched?.title,
                    syncStatus = status,
                    localRevision = matched?.revision,
                )
            }
        }

    suspend fun scanSafPdfRepo(treeUriString: String, folderDisplayName: String): List<PdfRepoEntry> =
        withContext(Dispatchers.IO) {
            val treeUri = Uri.parse(treeUriString)
            val rootDoc = DocumentFile.fromTreeUri(context, treeUri)
                ?: throw IllegalStateException("Cannot access linked folder. Re-mount it in File Manager.")
            if (!rootDoc.canRead()) {
                throw IllegalStateException("Read permission missing for $folderDisplayName.")
            }

            val localProjects = tutorialDao.getAllProjectsSync()
            val localByUid = localProjects.associateBy { it.tutorialUid }
            val localHashCache = mutableMapOf<String, String>()

            val pdfDocs = rootDoc.listFiles()
                .filter { doc ->
                    doc.isFile && (
                        doc.type.equals("application/pdf", ignoreCase = true) ||
                            doc.name.orEmpty().lowercase().endsWith(".pdf")
                        )
                }
                .sortedByDescending { it.lastModified() }

            pdfDocs.map { doc ->
                val name = doc.name ?: "document.pdf"
                val header = runCatching {
                    context.contentResolver.openInputStream(doc.uri)?.use { stream ->
                        PdfRepoCodec.peekHeaderFromStream(context, stream)
                    }
                }.getOrNull()

                val matched = header?.tutorialUid?.let { localByUid[it] }
                val localHash = if (matched != null) {
                    localHashCache.getOrPut(matched.tutorialUid) {
                        val steps = tutorialDao.getStepsForProjectSync(matched.id)
                        PdfRepoCodec.computeLocalProjectHash(
                            project = matched,
                            steps = steps,
                            resolveFile = { rel -> runCatching { storageEngine.resolveFile(rel) }.getOrNull() },
                        )
                    }
                } else null

                val status = PdfRepoCodec.computeSyncStatus(header, matched, localHash)
                PdfRepoEntry(
                    id = "saf_${doc.uri}",
                    sourceKind = RepoSourceKind.SAF,
                    displayName = name,
                    locationLabel = folderDisplayName,
                    uriString = doc.uri.toString(),
                    sizeBytes = doc.length(),
                    lastModifiedMs = doc.lastModified(),
                    header = header,
                    matchedProjectId = matched?.id,
                    matchedProjectTitle = matched?.title,
                    syncStatus = status,
                    localRevision = matched?.revision,
                )
            }
        }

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
