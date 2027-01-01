package com.example.data.export

import android.content.Context
import com.example.capture.SlideLevel
import com.example.capture.SlideOutline
import com.example.core.miniapp.ArtifactKind
import com.example.data.local.HandoffEventDao
import com.example.data.local.HandoffEventEntity
import com.example.data.local.TutorialProjectEntity
import com.example.data.local.TutorialStepEntity
import com.example.data.local.WorkspaceArtifactDao
import com.example.data.local.WorkspaceArtifactEntity
import com.example.data.storage.WorkspaceStorageEngine
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class TutorialExporter(
    private val context: Context,
    private val storageEngine: WorkspaceStorageEngine,
    private val artifactDao: WorkspaceArtifactDao,
    private val handoffEventDao: HandoffEventDao,
    private val pdfWriter: PdfDocumentWriter = AndroidPdfDocumentWriter,
) {
    suspend fun exportSlideshow(
        project: TutorialProjectEntity,
        allSteps: List<TutorialStepEntity>,
        options: TutorialPdfExportOptions = TutorialPdfExportOptions(),
    ): TutorialExportResult = withContext(Dispatchers.IO) {
        val (minLvl, maxLvl) = SlideLevel.normalizeRange(options.minLevel, options.maxLevel)
        val normalizedOptions = options.copy(minLevel = minLvl, maxLevel = maxLvl)
        val includedSteps = allSteps
            .filter { it.isIncluded && SlideLevel.matchesRange(it.level, minLvl, maxLvl) }
            .sortedBy { it.orderIndex }

        require(includedSteps.isNotEmpty()) {
            if (normalizedOptions.isLevelFiltered) {
                "No included slides match level range $minLvl–$maxLvl."
            } else {
                "At least one included step is required to export a slideshow."
            }
        }

        val timestamp = System.currentTimeMillis()
        val slug = storageEngine.sanitizeFolderName(
            project.title.lowercase(Locale.US).replace(' ', '_'),
        ).take(28)
        val suffix = timestamp.toString().takeLast(5)
        val bundleBaseName = "${slug}_$suffix"

        if (normalizedOptions.exportFormat == TutorialExportFormat.CROPPED_IMAGES_ZIP) {
            val qualifyingCount = includedSteps.count { step ->
                com.example.ui.tutorials.NormalizedFocusRect.fromStepSafeZone(step) != null ||
                    normalizedOptions.includeUnzonedFallback
            }
            require(qualifyingCount > 0) {
                "No matching slides have a saved free-zone rectangle. Run Safe Zones first or enable full-image fallback."
            }
            val cropsBaseName = "${slug}_crops_$suffix"
            val zipFile = storageEngine.createTargetFile(
                WorkspaceStorageEngine.FOLDER_TUTORIALS,
                "$cropsBaseName.zip",
            )
            val rootFolder = storageEngine.sanitizeFolderName(cropsBaseName)
            val cropSummary = TutorialCroppedZoneZipExporter.writeCroppedZonesZip(
                project = project,
                filteredSteps = includedSteps,
                options = normalizedOptions,
                resolveFile = { rel -> runCatching { storageEngine.resolveFile(rel) }.getOrNull() },
                zipFile = zipFile,
                rootFolderName = rootFolder,
                exportedAtMs = timestamp,
            )
            val filterNote = if (normalizedOptions.isLevelFiltered) ", L$minLvl–$maxLvl" else ""
            val zipEntity = WorkspaceArtifactEntity(
                workspaceId = project.workspaceId,
                ownerUserId = project.ownerUserId,
                name = zipFile.name,
                folderName = WorkspaceStorageEngine.FOLDER_TUTORIALS,
                relativePath = storageEngine.relativePathFor(zipFile),
                kind = ArtifactKind.DOCUMENT.name,
                mimeType = "application/zip",
                sizeBytes = zipFile.length(),
                sourceMiniApp = "TUTORIALS",
                metadataSummary = "Cropped free-zone ZIP (${cropSummary.exportedCount} images$filterNote) for ${project.title}".let {
                    "Cropped free-zone ZIP (${cropSummary.croppedCount} cropped, ${cropSummary.fallbackFullImageCount} full, ${cropSummary.skippedNoZoneCount} skipped$filterNote) for ${project.title}"
                },
                tags = "tutorial,zip,cropped,safe_zone,export,$slug",
                createdAtEpochMs = timestamp,
                updatedAtEpochMs = timestamp,
            )
            val savedZip = zipEntity.copy(id = artifactDao.insert(zipEntity))
            handoffEventDao.insert(
                HandoffEventEntity(
                    workspaceId = project.workspaceId,
                    ownerUserId = project.ownerUserId,
                    fromMiniApp = "Tutorials",
                    toMiniApp = "File Manager",
                    actionLabel = "Export Cropped ZIP (${cropSummary.exportedCount} images$filterNote)",
                    artifactName = savedZip.name,
                    timestampEpochMs = timestamp,
                ),
            )
            return@withContext TutorialExportResult(
                projectId = project.id,
                projectTitle = project.title,
                slideCount = cropSummary.exportedCount,
                options = normalizedOptions,
                zipArtifact = savedZip,
                zipRootFolderName = rootFolder,
                zipImageCount = cropSummary.exportedCount,
                croppedCount = cropSummary.croppedCount,
                fallbackFullImageCount = cropSummary.fallbackFullImageCount,
                skippedNoZoneCount = cropSummary.skippedNoZoneCount,
                failedCropCount = cropSummary.failedCropCount,
            )
        }

        if (normalizedOptions.exportFormat == TutorialExportFormat.SUBJECT_CUTOUTS_ZIP) {
            val totalCutouts = includedSteps.sumOf {
                com.example.capture.SubjectCutoutMath.decodeCutoutRecords(it.subjectCutoutsJson).size
            }
            require(totalCutouts > 0) {
                "No matching slides have extracted subject cutouts yet. Run Subject Cutouts first."
            }
            val cutoutsBaseName = "${slug}_cutouts_$suffix"
            val zipFile = storageEngine.createTargetFile(
                WorkspaceStorageEngine.FOLDER_TUTORIALS,
                "$cutoutsBaseName.zip",
            )
            val rootFolder = storageEngine.sanitizeFolderName(cutoutsBaseName)
            val cutoutSummary = TutorialCutoutZipExporter.writeCutoutsZip(
                project = project,
                filteredSteps = includedSteps,
                options = normalizedOptions,
                resolveFile = { rel -> runCatching { storageEngine.resolveFile(rel) }.getOrNull() },
                zipFile = zipFile,
                rootFolderName = rootFolder,
                exportedAtMs = timestamp,
            )
            val filterNote = if (normalizedOptions.isLevelFiltered) ", L$minLvl–$maxLvl" else ""
            val zipEntity = WorkspaceArtifactEntity(
                workspaceId = project.workspaceId,
                ownerUserId = project.ownerUserId,
                name = zipFile.name,
                folderName = WorkspaceStorageEngine.FOLDER_TUTORIALS,
                relativePath = storageEngine.relativePathFor(zipFile),
                kind = ArtifactKind.DOCUMENT.name,
                mimeType = "application/zip",
                sizeBytes = zipFile.length(),
                sourceMiniApp = "TUTORIALS",
                metadataSummary = "Subject cutouts WebP ZIP (${cutoutSummary.exportedCutoutCount} cutout(s) across ${cutoutSummary.slidesWithCutouts} slide(s), ${normalizedOptions.cutoutWebpMode.shortLabel}$filterNote) for ${project.title}",
                tags = "tutorial,zip,cutouts,webp,mlkit,export,$slug",
                createdAtEpochMs = timestamp,
                updatedAtEpochMs = timestamp,
            )
            val savedZip = zipEntity.copy(id = artifactDao.insert(zipEntity))
            handoffEventDao.insert(
                HandoffEventEntity(
                    workspaceId = project.workspaceId,
                    ownerUserId = project.ownerUserId,
                    fromMiniApp = "Tutorials",
                    toMiniApp = "File Manager",
                    actionLabel = "Export Cutouts ZIP (${cutoutSummary.exportedCutoutCount} WebP$filterNote)",
                    artifactName = savedZip.name,
                    timestampEpochMs = timestamp,
                ),
            )
            return@withContext TutorialExportResult(
                projectId = project.id,
                projectTitle = project.title,
                slideCount = cutoutSummary.slidesWithCutouts,
                options = normalizedOptions,
                zipArtifact = savedZip,
                zipRootFolderName = rootFolder,
                zipImageCount = cutoutSummary.exportedCutoutCount,
                skippedNoZoneCount = cutoutSummary.skippedNoCutoutCount,
                failedCropCount = cutoutSummary.failedCount,
                cutoutCount = cutoutSummary.exportedCutoutCount,
                cutoutSlideCount = cutoutSummary.slidesWithCutouts,
            )
        }

        val pdfFileName = "$bundleBaseName.pdf"
        val mdFileName = "$bundleBaseName.md"
        val zipFileName = "$bundleBaseName.zip"

        val saveStandaloneFiles = normalizedOptions.exportFormat != TutorialExportFormat.ZIP_ARCHIVE
        val createZipArchive = normalizedOptions.exportFormat == TutorialExportFormat.ZIP_ARCHIVE ||
            normalizedOptions.exportFormat == TutorialExportFormat.PDF_MD_AND_ZIP

        val levelSummary = if (normalizedOptions.isLevelFiltered) ", Level $minLvl–$maxLvl" else ""
        val modeSummary = "${normalizedOptions.contentMode.label}, ${normalizedOptions.pageSizePreset.label}, ${normalizedOptions.orientation.label}$levelSummary"

        val pdfFile: File = if (saveStandaloneFiles) {
            storageEngine.createTargetFile(WorkspaceStorageEngine.FOLDER_TUTORIALS, pdfFileName)
        } else {
            File.createTempFile("mobant_export_", ".pdf", context.cacheDir)
        }

        var savedPdf: WorkspaceArtifactEntity? = null
        var savedMd: WorkspaceArtifactEntity? = null
        var savedZip: WorkspaceArtifactEntity? = null
        var zipRootFolderName: String? = null
        var zipImageCount = 0
        var repoVerified = false
        var repoRevision = project.revision
        var repoContentHash = ""
        var repoEmbeddedAssetCount = 0
        var repoKeyframeCount = 0
        var repoPatchCount = 0
        var repoFallbackCount = 0
        var repoAssetsBytes = 0L

        try {
            TutorialPdfRenderer.renderPdfDocument(
                storageEngine = storageEngine,
                pdfWriter = pdfWriter,
                project = project,
                steps = includedSteps,
                outputFile = pdfFile,
                exportedAtMs = timestamp,
                options = options,
            )

            if (options.embedRepoPayload) {
                val summary = embedTutorialRepoPayload(
                    context = context,
                    storageEngine = storageEngine,
                    project = project,
                    allSteps = allSteps,
                    includedStepCount = includedSteps.size,
                    pdfFile = pdfFile,
                    timestamp = timestamp,
                    modeSummary = modeSummary,
                    options = options,
                )
                repoVerified = summary.repoVerified
                repoRevision = summary.repoRevision
                repoContentHash = summary.repoContentHash
                repoEmbeddedAssetCount = summary.repoEmbeddedAssetCount
                repoKeyframeCount = summary.repoKeyframeCount
                repoPatchCount = summary.repoPatchCount
                repoFallbackCount = summary.repoFallbackCount
                repoAssetsBytes = summary.repoAssetsBytes
            }

            if (saveStandaloneFiles) {
                val markdownContent = buildMarkdownWalkthrough(
                    project = project,
                    steps = includedSteps,
                    pdfFileName = pdfFile.name,
                    exportedAtMs = timestamp,
                    levelFilterRange = if (normalizedOptions.isLevelFiltered) (minLvl to maxLvl) else null,
                )
                val mdFile = storageEngine.writeTextFile(
                    WorkspaceStorageEngine.FOLDER_TUTORIALS,
                    mdFileName,
                    markdownContent,
                )

                val repoSuffix = if (repoVerified) ", Repo v$repoRevision" else ""
                val repoTag = if (repoVerified) ",mobant_repo,v$repoRevision" else ""
                val pdfEntity = WorkspaceArtifactEntity(
                    workspaceId = project.workspaceId,
                    ownerUserId = project.ownerUserId,
                    name = pdfFile.name,
                    folderName = WorkspaceStorageEngine.FOLDER_TUTORIALS,
                    relativePath = storageEngine.relativePathFor(pdfFile),
                    kind = ArtifactKind.DOCUMENT.name,
                    mimeType = "application/pdf",
                    sizeBytes = pdfFile.length(),
                    sourceMiniApp = "TUTORIALS",
                    metadataSummary = "PDF ($modeSummary, ${includedSteps.size} slides$repoSuffix) for ${project.title}",
                    tags = "tutorial,pdf,export,$slug$repoTag",
                    createdAtEpochMs = timestamp,
                    updatedAtEpochMs = timestamp,
                )
                savedPdf = pdfEntity.copy(id = artifactDao.insert(pdfEntity))

                val mdEntity = WorkspaceArtifactEntity(
                    workspaceId = project.workspaceId,
                    ownerUserId = project.ownerUserId,
                    name = mdFile.name,
                    folderName = WorkspaceStorageEngine.FOLDER_TUTORIALS,
                    relativePath = storageEngine.relativePathFor(mdFile),
                    kind = ArtifactKind.DOCUMENT.name,
                    mimeType = "text/markdown",
                    sizeBytes = mdFile.length(),
                    sourceMiniApp = "TUTORIALS",
                    metadataSummary = "Markdown walkthrough (${includedSteps.size} steps) for ${project.title}",
                    tags = "tutorial,markdown,export,$slug",
                    createdAtEpochMs = timestamp,
                    updatedAtEpochMs = timestamp,
                )
                savedMd = mdEntity.copy(id = artifactDao.insert(mdEntity))
            }

            if (createZipArchive) {
                val zipFile = storageEngine.createTargetFile(WorkspaceStorageEngine.FOLDER_TUTORIALS, zipFileName)
                val rootFolder = storageEngine.sanitizeFolderName(zipFile.nameWithoutExtension)
                zipRootFolderName = rootFolder
                zipImageCount = writeTutorialZipArchive(
                    project = project,
                    steps = includedSteps,
                    pdfFile = pdfFile,
                    pdfEntryFileName = pdfFileName,
                    mdEntryFileName = mdFileName,
                    zipFile = zipFile,
                    rootFolderName = rootFolder,
                    exportedAtMs = timestamp,
                    levelFilterRange = if (normalizedOptions.isLevelFiltered) (minLvl to maxLvl) else null,
                )

                val zipEntity = WorkspaceArtifactEntity(
                    workspaceId = project.workspaceId,
                    ownerUserId = project.ownerUserId,
                    name = zipFile.name,
                    folderName = WorkspaceStorageEngine.FOLDER_TUTORIALS,
                    relativePath = storageEngine.relativePathFor(zipFile),
                    kind = ArtifactKind.DOCUMENT.name,
                    mimeType = "application/zip",
                    sizeBytes = zipFile.length(),
                    sourceMiniApp = "TUTORIALS",
                    metadataSummary = "ZIP archive (unzips to $rootFolder/, ${includedSteps.size} slides, $zipImageCount images) for ${project.title}",
                    tags = "tutorial,zip,archive,export,$slug",
                    createdAtEpochMs = timestamp,
                    updatedAtEpochMs = timestamp,
                )
                savedZip = zipEntity.copy(id = artifactDao.insert(zipEntity))
            }
        } finally {
            if (!saveStandaloneFiles && pdfFile.exists()) {
                pdfFile.delete()
            }
        }

        val exportedNames = listOfNotNull(savedPdf?.name, savedMd?.name, savedZip?.name).joinToString(" + ")
        val handoffActionLabel = when (normalizedOptions.exportFormat) {
            TutorialExportFormat.PDF_AND_MD -> "Export PDF ($modeSummary, ${includedSteps.size} slides)"
            TutorialExportFormat.ZIP_ARCHIVE -> "Export ZIP ($modeSummary, ${includedSteps.size} slides)"
            TutorialExportFormat.PDF_MD_AND_ZIP -> "Export PDF, MD & ZIP ($modeSummary, ${includedSteps.size} slides)"
            TutorialExportFormat.CROPPED_IMAGES_ZIP -> "Export Cropped ZIP (${includedSteps.size} slides)"
            TutorialExportFormat.SUBJECT_CUTOUTS_ZIP -> "Export Cutouts ZIP (${includedSteps.size} slides)"
        }
        handoffEventDao.insert(
            HandoffEventEntity(
                workspaceId = project.workspaceId,
                ownerUserId = project.ownerUserId,
                fromMiniApp = "Tutorials",
                toMiniApp = "File Manager",
                actionLabel = handoffActionLabel,
                artifactName = exportedNames,
                timestampEpochMs = timestamp,
            ),
        )

        TutorialExportResult(
            projectId = project.id,
            projectTitle = project.title,
            slideCount = includedSteps.size,
            pdfArtifact = savedPdf,
            markdownArtifact = savedMd,
            options = normalizedOptions,
            zipArtifact = savedZip,
            zipRootFolderName = zipRootFolderName,
            zipImageCount = zipImageCount,
            repoVerified = repoVerified,
            repoRevision = repoRevision,
            repoContentHash = repoContentHash,
            repoEmbeddedAssetCount = repoEmbeddedAssetCount,
            repoAssetEncoding = options.repoAssetEncoding,
            repoKeyframeCount = repoKeyframeCount,
            repoPatchCount = repoPatchCount,
            repoFallbackCount = repoFallbackCount,
            repoAssetsBytes = repoAssetsBytes,
        )
    }

    private fun writeTutorialZipArchive(
        project: TutorialProjectEntity,
        steps: List<TutorialStepEntity>,
        pdfFile: File,
        pdfEntryFileName: String,
        mdEntryFileName: String,
        zipFile: File,
        rootFolderName: String,
        exportedAtMs: Long,
        levelFilterRange: Pair<Int, Int>? = null,
    ): Int {
        data class PackagedImage(
            val sourceFile: File,
            val relativeZipPath: String,
        )

        val packagedImages = mutableMapOf<Int, PackagedImage>()
        steps.forEachIndexed { idx, step ->
            val sourceFile = runCatching { storageEngine.resolveFile(step.imageRelativePath) }.getOrNull()
            if (sourceFile != null && sourceFile.exists() && sourceFile.isFile) {
                val baseName = storageEngine.sanitizeFileName(sourceFile.nameWithoutExtension)
                    .replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
                    .trim('_')
                    .take(36)
                    .ifEmpty { "slide" }
                val ext = sourceFile.extension.lowercase(Locale.US).ifEmpty { "png" }
                val stepPrefix = String.format(Locale.US, "step_%02d", idx + 1)
                val entryName = "images/${stepPrefix}_${baseName}.$ext"
                packagedImages[idx] = PackagedImage(sourceFile = sourceFile, relativeZipPath = entryName)
            }
        }

        val portableMarkdown = buildMarkdownWalkthrough(
            project = project,
            steps = steps,
            pdfFileName = pdfEntryFileName,
            exportedAtMs = exportedAtMs,
            levelFilterRange = levelFilterRange,
            imagePathResolver = { idx, step ->
                packagedImages[idx]?.relativeZipPath ?: step.imageRelativePath
            },
        )

        ZipOutputStream(zipFile.outputStream().buffered()).use { zos ->
            // Explicit top-level directory entry so all extractors unpack cleanly into a subfolder.
            zos.putNextEntry(ZipEntry("$rootFolderName/"))
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("$rootFolderName/$pdfEntryFileName"))
            pdfFile.inputStream().buffered().use { it.copyTo(zos) }
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("$rootFolderName/$mdEntryFileName"))
            zos.write(portableMarkdown.toByteArray(Charsets.UTF_8))
            zos.closeEntry()

            if (packagedImages.isNotEmpty()) {
                zos.putNextEntry(ZipEntry("$rootFolderName/images/"))
                zos.closeEntry()

                packagedImages.toSortedMap().values.forEach { img ->
                    zos.putNextEntry(ZipEntry("$rootFolderName/${img.relativeZipPath}"))
                    img.sourceFile.inputStream().buffered().use { it.copyTo(zos) }
                    zos.closeEntry()
                }
            }
        }

        return packagedImages.size
    }

    fun buildMarkdownWalkthrough(
        project: TutorialProjectEntity,
        steps: List<TutorialStepEntity>,
        pdfFileName: String,
        exportedAtMs: Long,
        levelFilterRange: Pair<Int, Int>? = null,
        imagePathResolver: (stepIndex: Int, step: TutorialStepEntity) -> String = { _, step ->
            "../${step.imageRelativePath}"
        },
    ): String {
        val dateText = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(exportedAtMs))
        return buildString {
            appendLine("# ${project.title}")
            appendLine()
            if (project.targetAppName.isNotBlank()) {
                appendLine("- **Target App:** ${project.targetAppName}")
            }
            appendLine("- **Slides Included:** ${steps.size}")
            if (levelFilterRange != null) {
                appendLine("- **Level Filter:** ${levelFilterRange.first}–${levelFilterRange.second}")
            }
            appendLine("- **Exported:** $dateText")
            appendLine("- **Printable PDF Companion:** `$pdfFileName`")
            appendLine()
            appendLine("---")
            appendLine()

            steps.forEachIndexed { slideIdx, step ->
                val slideNumber = slideIdx + 1
                val outlineLevel = SlideOutline.clamp(step.outlineLevel)
                if (outlineLevel >= SlideOutline.MIN_HEADING_LEVEL) {
                    val hashes = "#".repeat(outlineLevel)
                    appendLine("$hashes ${step.stepTitle}")
                } else {
                    appendLine("## Step $slideNumber: ${step.stepTitle}")
                }
                appendLine()
                if (!step.isDivider) {
                    appendLine("![Step $slideNumber - ${step.stepTitle}](${imagePathResolver(slideIdx, step)})")
                    appendLine()
                }
                if (outlineLevel >= SlideOutline.MIN_HEADING_LEVEL) {
                    appendLine("- **Outline:** H$outlineLevel")
                }
                if (step.isDivider) {
                    appendLine("- **Role:** Chapter Divider")
                }
                appendLine("- **Level:** ${SlideLevel.clamp(step.level)}/100")
                if (!com.example.capture.SlideSpatial.isDefault(step.spatialDx, step.spatialDy, step.spatialDz)) {
                    appendLine("- **3D Offset:** `${com.example.capture.SlideSpatial.formatCompact(step.spatialDx, step.spatialDy, step.spatialDz)}`")
                }
                appendLine()
                if (step.actionInstruction.isNotBlank()) {
                    appendLine(step.actionInstruction.trim())
                    appendLine()
                } else if (!step.isDivider) {
                    appendLine("_No action instruction provided._")
                    appendLine()
                }
                val fx = step.focusX
                val fy = step.focusY
                val fw = step.focusWidth
                val fh = step.focusHeight
                if (fx != null && fy != null && fw != null && fh != null) {
                    val pctX = (fx * 100).toInt()
                    val pctY = (fy * 100).toInt()
                    val pctW = (fw * 100).toInt()
                    val pctH = (fh * 100).toInt()
                    appendLine("> **Spotlight Callout:** x=${pctX}%, y=${pctY}%, width=${pctW}%, height=${pctH}%")
                    appendLine()
                }
            }
        }
    }
}
