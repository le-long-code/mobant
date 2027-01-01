package com.example.data.repository

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.example.capture.SlideLevel
import com.example.capture.SlideOutline
import com.example.core.miniapp.ArtifactKind
import com.example.data.export.PdfImportConflictResolution
import com.example.data.export.PdfImportInspection
import com.example.data.export.PdfRepoCodec
import com.example.data.export.PdfRepoEntry
import com.example.data.export.RepoSourceKind
import com.example.data.local.HandoffEventDao
import com.example.data.local.HandoffEventEntity
import com.example.data.local.TutorialDao
import com.example.data.local.TutorialProjectEntity
import com.example.data.local.TutorialStepEntity
import com.example.data.local.WorkspaceArtifactDao
import com.example.data.local.WorkspaceArtifactEntity
import com.example.data.storage.WorkspaceStorageEngine
import com.example.core.session.SessionDefaults
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal class TutorialPdfRepoDelegate(
    private val context: Context,
    private val tutorialDao: TutorialDao,
    private val artifactDao: WorkspaceArtifactDao,
    private val handoffEventDao: HandoffEventDao,
    private val storageEngine: WorkspaceStorageEngine,
    private val workspaceIdProvider: () -> Long = { SessionDefaults.DEFAULT_WORKSPACE_ID },
    private val ownerUserIdProvider: () -> Long = { SessionDefaults.DEFAULT_USER_ID },
) {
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
                    workspaceId = workspaceIdProvider(),
                    ownerUserId = ownerUserIdProvider(),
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
                        level = SlideLevel.clamp(item.level),
                        outlineLevel = SlideOutline.clamp(item.outlineLevel),
                        isDivider = item.isDivider,
                        spatialDx = com.example.capture.SlideSpatial.clamp(item.spatialDx),
                        spatialDy = com.example.capture.SlideSpatial.clamp(item.spatialDy),
                        spatialDz = com.example.capture.SlideSpatial.clamp(item.spatialDz),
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
                        level = SlideLevel.clamp(item.level),
                        outlineLevel = SlideOutline.clamp(item.outlineLevel),
                        isDivider = item.isDivider,
                        spatialDx = com.example.capture.SlideSpatial.clamp(item.spatialDx),
                        spatialDy = com.example.capture.SlideSpatial.clamp(item.spatialDy),
                        spatialDz = com.example.capture.SlideSpatial.clamp(item.spatialDz),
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
                    level = SlideLevel.clamp(item.level),
                    outlineLevel = SlideOutline.clamp(item.outlineLevel),
                    isDivider = item.isDivider,
                    spatialDx = com.example.capture.SlideSpatial.clamp(item.spatialDx),
                    spatialDy = com.example.capture.SlideSpatial.clamp(item.spatialDy),
                    spatialDz = com.example.capture.SlideSpatial.clamp(item.spatialDz),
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
            HandoffEventEntity(
                workspaceId = targetProject.workspaceId,
                ownerUserId = targetProject.ownerUserId,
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
                workspaceId = workspaceIdProvider(),
                ownerUserId = ownerUserIdProvider(),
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
}
