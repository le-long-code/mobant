package com.example.data.export

import android.content.Context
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
        val includedSteps = allSteps
            .filter { it.isIncluded }
            .sortedBy { it.orderIndex }

        require(includedSteps.isNotEmpty()) {
            "At least one included step is required to export a slideshow."
        }

        val timestamp = System.currentTimeMillis()
        val slug = storageEngine.sanitizeFolderName(
            project.title.lowercase(Locale.US).replace(' ', '_'),
        ).take(28)
        val suffix = timestamp.toString().takeLast(5)
        val bundleBaseName = "${slug}_$suffix"

        val pdfFileName = "$bundleBaseName.pdf"
        val mdFileName = "$bundleBaseName.md"
        val zipFileName = "$bundleBaseName.zip"

        val saveStandaloneFiles = options.exportFormat != TutorialExportFormat.ZIP_ARCHIVE
        val createZipArchive = options.exportFormat == TutorialExportFormat.ZIP_ARCHIVE ||
            options.exportFormat == TutorialExportFormat.PDF_MD_AND_ZIP

        val modeSummary = "${options.contentMode.label}, ${options.pageSizePreset.label}, ${options.orientation.label}"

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
                )
                val mdFile = storageEngine.writeTextFile(
                    WorkspaceStorageEngine.FOLDER_TUTORIALS,
                    mdFileName,
                    markdownContent,
                )

                val repoSuffix = if (repoVerified) ", Repo v$repoRevision" else ""
                val repoTag = if (repoVerified) ",mobant_repo,v$repoRevision" else ""
                val pdfEntity = WorkspaceArtifactEntity(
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
                )

                val zipEntity = WorkspaceArtifactEntity(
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
        val handoffActionLabel = when (options.exportFormat) {
            TutorialExportFormat.PDF_AND_MD -> "Export PDF ($modeSummary, ${includedSteps.size} slides)"
            TutorialExportFormat.ZIP_ARCHIVE -> "Export ZIP ($modeSummary, ${includedSteps.size} slides)"
            TutorialExportFormat.PDF_MD_AND_ZIP -> "Export PDF, MD & ZIP ($modeSummary, ${includedSteps.size} slides)"
        }
        handoffEventDao.insert(
            HandoffEventEntity(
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
            options = options,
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
            appendLine("- **Exported:** $dateText")
            appendLine("- **Printable PDF Companion:** `$pdfFileName`")
            appendLine()
            appendLine("---")
            appendLine()

            steps.forEachIndexed { slideIdx, step ->
                val slideNumber = slideIdx + 1
                appendLine("## Step $slideNumber: ${step.stepTitle}")
                appendLine()
                appendLine("![Step $slideNumber - ${step.stepTitle}](${imagePathResolver(slideIdx, step)})")
                appendLine()
                if (step.actionInstruction.isNotBlank()) {
                    appendLine(step.actionInstruction.trim())
                    appendLine()
                } else {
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
