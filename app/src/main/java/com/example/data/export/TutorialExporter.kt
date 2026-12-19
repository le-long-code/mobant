package com.example.data.export

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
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

enum class PdfContentMode(val label: String, val description: String) {
    FULL_WALKTHROUGH(
        label = "Full Walkthrough",
        description = "Screenshot, spotlight, title, instructions, header & footer",
    ),
    IMAGES_ONLY(
        label = "Images Only",
        description = "Clean screenshots only — no text, header, or footer",
    ),
}

enum class PdfPageOrientation(val label: String) {
    AUTO("Auto"),
    PORTRAIT("Portrait"),
    LANDSCAPE("Landscape"),
}

enum class PdfPageSizePreset(
    val label: String,
    val detail: String,
    val shortEdgePt: Int,
    val longEdgePt: Int,
) {
    A4("A4", "595×842 pt", 595, 842),
    LETTER("US Letter", "612×792 pt", 612, 792),
    SCREEN_1080P("1080p Slide", "1080×1920 px", 1080, 1920),
    NATIVE_IMAGE("Native Image", "Exact image size", 0, 0),
}

enum class TutorialExportFormat(val label: String, val description: String) {
    PDF_AND_MD(
        label = "PDF & MD",
        description = "Saves standalone PDF and Markdown files in /tutorials",
    ),
    ZIP_ARCHIVE(
        label = "ZIP Archive",
        description = "Single .zip that unzips into a subfolder with PDF, MD & images",
    ),
    PDF_MD_AND_ZIP(
        label = "PDF, MD & ZIP",
        description = "Saves standalone PDF & MD plus a subfolder .zip archive",
    ),
}

data class TutorialPdfExportOptions(
    val contentMode: PdfContentMode = PdfContentMode.FULL_WALKTHROUGH,
    val orientation: PdfPageOrientation = PdfPageOrientation.AUTO,
    val pageSizePreset: PdfPageSizePreset = PdfPageSizePreset.A4,
    val exportFormat: TutorialExportFormat = TutorialExportFormat.PDF_AND_MD,
    val embedRepoPayload: Boolean = true,
    val repoAssetEncoding: RepoAssetEncoding = RepoAssetEncoding.FULL_PNG,
)

data class TutorialExportResult(
    val projectId: Long,
    val projectTitle: String,
    val slideCount: Int,
    val pdfArtifact: WorkspaceArtifactEntity? = null,
    val markdownArtifact: WorkspaceArtifactEntity? = null,
    val options: TutorialPdfExportOptions = TutorialPdfExportOptions(),
    val zipArtifact: WorkspaceArtifactEntity? = null,
    val zipRootFolderName: String? = null,
    val zipImageCount: Int = 0,
    val repoVerified: Boolean = false,
    val repoRevision: Int = 0,
    val repoContentHash: String = "",
    val repoEmbeddedAssetCount: Int = 0,
    val repoAssetEncoding: RepoAssetEncoding = RepoAssetEncoding.FULL_PNG,
    val repoKeyframeCount: Int = 0,
    val repoPatchCount: Int = 0,
    val repoFallbackCount: Int = 0,
    val repoAssetsBytes: Long = 0L,
) {
    val primaryArtifact: WorkspaceArtifactEntity
        get() = zipArtifact ?: pdfArtifact ?: markdownArtifact
            ?: error("Export result contains no artifacts.")
}

fun interface PdfDocumentWriter {
    fun writePdf(
        outputFile: File,
        pageWidth: Int,
        pageHeight: Int,
        pageCount: Int,
        drawPage: (pageIndex: Int, canvas: Canvas) -> Unit,
    )

    fun writePdfWithPageSizes(
        outputFile: File,
        pageSizes: List<Pair<Int, Int>>,
        drawPage: (pageIndex: Int, pageWidth: Int, pageHeight: Int, canvas: Canvas) -> Unit,
    ) {
        val first = pageSizes.firstOrNull() ?: (595 to 842)
        writePdf(
            outputFile = outputFile,
            pageWidth = first.first,
            pageHeight = first.second,
            pageCount = pageSizes.size,
        ) { pageIndex, canvas ->
            val (w, h) = pageSizes.getOrElse(pageIndex) { first }
            drawPage(pageIndex, w, h, canvas)
        }
    }
}

object AndroidPdfDocumentWriter : PdfDocumentWriter {
    override fun writePdf(
        outputFile: File,
        pageWidth: Int,
        pageHeight: Int,
        pageCount: Int,
        drawPage: (pageIndex: Int, canvas: Canvas) -> Unit,
    ) {
        val sizes = List(pageCount) { pageWidth to pageHeight }
        writePdfWithPageSizes(outputFile, sizes) { index, _, _, canvas ->
            drawPage(index, canvas)
        }
    }

    override fun writePdfWithPageSizes(
        outputFile: File,
        pageSizes: List<Pair<Int, Int>>,
        drawPage: (pageIndex: Int, pageWidth: Int, pageHeight: Int, canvas: Canvas) -> Unit,
    ) {
        val document = PdfDocument()
        try {
            pageSizes.forEachIndexed { index, (w, h) ->
                val safeW = w.coerceAtLeast(1)
                val safeH = h.coerceAtLeast(1)
                val pageInfo = PdfDocument.PageInfo.Builder(safeW, safeH, index + 1).create()
                val page = document.startPage(pageInfo)
                drawPage(index, safeW, safeH, page.canvas)
                document.finishPage(page)
            }
            outputFile.outputStream().use { out ->
                document.writeTo(out)
            }
        } finally {
            document.close()
        }
    }
}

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
            renderPdfDocument(
                project = project,
                steps = includedSteps,
                outputFile = pdfFile,
                exportedAtMs = timestamp,
                options = options,
            )

            if (options.embedRepoPayload) {
                val orderedAllSteps = allSteps.sortedBy { it.orderIndex }
                val useV2Encoding = options.repoAssetEncoding != RepoAssetEncoding.FULL_PNG
                val tempPatchDir = if (useV2Encoding) {
                    File(context.cacheDir, "mobant_patch_export_$timestamp").apply { mkdirs() }
                } else {
                    null
                }
                val assetFilesByEntry = linkedMapOf<String, File>()
                var activeKeyframe: DecodedPixelFrame? = null
                var activeKeyframeUid: String? = null
                var stepsSinceKeyframe = 0

                val stepManifests = try {
                    orderedAllSteps.mapIndexed { idx, step ->
                        val sourceFile = runCatching { storageEngine.resolveFile(step.imageRelativePath) }.getOrNull()
                        val exists = sourceFile != null && sourceFile.exists() && sourceFile.isFile
                        val sourceExt = sourceFile?.extension?.lowercase(Locale.US)?.ifEmpty { "png" } ?: "png"
                        val sourceHash = if (exists && sourceFile != null) {
                            PdfRepoCodec.sha256File(sourceFile)
                        } else {
                            step.sourceContentHash
                        }

                        var entryName = String.format(Locale.US, "step_%03d_%s.%s", idx + 1, step.stepUid.take(8), sourceExt)
                        var mime = when (sourceExt) {
                            "jpg", "jpeg" -> "image/jpeg"
                            "webp" -> "image/webp"
                            else -> "image/png"
                        }
                        var stepEncoding = StepAssetEncoding.FULL.name
                        var baseStepUid: String? = null
                        var patchX: Int? = null
                        var patchY: Int? = null
                        var patchW: Int? = null
                        var patchH: Int? = null
                        var pixelWidth: Int? = null
                        var pixelHeight: Int? = null
                        var pixelSha256 = ""

                        if (useV2Encoding && exists && sourceFile != null && tempPatchDir != null) {
                            val rawFrame = TutorialPatchCodec.loadRawPixelFrame(sourceFile)
                            if (rawFrame != null) {
                                pixelSha256 = TutorialPatchCodec.computePixelSha256(
                                    rawFrame.width,
                                    rawFrame.height,
                                    rawFrame.pixels,
                                )
                                pixelWidth = rawFrame.width
                                pixelHeight = rawFrame.height
                                val encoded = TutorialPatchCodec.encodeStepAsset(
                                    strategy = options.repoAssetEncoding,
                                    currentFrame = rawFrame,
                                    currentPixelSha256 = pixelSha256,
                                    activeKeyframe = activeKeyframe,
                                    activeKeyframeStepUid = activeKeyframeUid,
                                    stepsSinceKeyframe = stepsSinceKeyframe,
                                )
                                val tag = when (encoded.stepEncoding) {
                                    StepAssetEncoding.ALPHA_PATCH -> "_alpha"
                                    StepAssetEncoding.DIRTY_RECT -> "_rect"
                                    StepAssetEncoding.FULL -> ""
                                }
                                entryName = String.format(
                                    Locale.US,
                                    "step_%03d_%s%s.%s",
                                    idx + 1,
                                    step.stepUid.take(8),
                                    tag,
                                    encoded.extension,
                                )
                                val outAssetFile = File(tempPatchDir, entryName)
                                outAssetFile.writeBytes(encoded.entryBytes)
                                assetFilesByEntry[entryName] = outAssetFile
                                repoAssetsBytes += encoded.entryBytes.size.toLong()
                                mime = encoded.mimeType
                                stepEncoding = encoded.stepEncoding.name
                                baseStepUid = encoded.baseStepUid
                                patchX = encoded.patchX
                                patchY = encoded.patchY
                                patchW = encoded.patchW
                                patchH = encoded.patchH

                                when (encoded.role) {
                                    PatchStepRole.KEYFRAME -> repoKeyframeCount++
                                    PatchStepRole.PATCH -> repoPatchCount++
                                    PatchStepRole.FALLBACK_DIM,
                                    PatchStepRole.FALLBACK_GATE,
                                    PatchStepRole.FALLBACK_NOISE,
                                    PatchStepRole.FALLBACK_ALPHA_COLLISION,
                                    -> repoFallbackCount++
                                }

                                if (encoded.stepEncoding == StepAssetEncoding.FULL) {
                                    activeKeyframe = rawFrame
                                    activeKeyframeUid = step.stepUid
                                    stepsSinceKeyframe = 1
                                } else {
                                    stepsSinceKeyframe++
                                }
                            } else {
                                assetFilesByEntry[entryName] = sourceFile
                                repoAssetsBytes += sourceFile.length()
                                repoKeyframeCount++
                            }
                        } else if (exists && sourceFile != null) {
                            assetFilesByEntry[entryName] = sourceFile
                            repoAssetsBytes += sourceFile.length()
                            repoKeyframeCount++
                        }

                        val stepHash = PdfRepoCodec.computeStepHash(
                            stepUid = step.stepUid,
                            orderIndex = idx,
                            stepTitle = step.stepTitle,
                            actionInstruction = step.actionInstruction,
                            focusX = step.focusX,
                            focusY = step.focusY,
                            focusWidth = step.focusWidth,
                            focusHeight = step.focusHeight,
                            isIncluded = step.isIncluded,
                            ocrText = step.ocrText,
                            assetSha256 = sourceHash,
                        )
                        TutorialRepoStepManifest(
                            stepUid = step.stepUid,
                            orderIndex = idx,
                            stepTitle = step.stepTitle,
                            actionInstruction = step.actionInstruction,
                            focusX = step.focusX,
                            focusY = step.focusY,
                            focusWidth = step.focusWidth,
                            focusHeight = step.focusHeight,
                            isIncluded = step.isIncluded,
                            ocrText = step.ocrText,
                            ocrStatus = step.ocrStatus,
                            assetEntryName = entryName,
                            assetSha256 = sourceHash,
                            assetMimeType = mime,
                            stepHash = stepHash,
                            assetEncoding = stepEncoding,
                            baseStepUid = baseStepUid,
                            patchX = patchX,
                            patchY = patchY,
                            patchW = patchW,
                            patchH = patchH,
                            pixelWidth = pixelWidth,
                            pixelHeight = pixelHeight,
                            pixelSha256 = pixelSha256,
                        )
                    }
                } finally {
                    // Clean up after embedRepoPayload below via outer finally block.
                }
                val contentHash = PdfRepoCodec.computeProjectContentHash(
                    title = project.title,
                    targetAppName = project.targetAppName,
                    captureIntervalMs = project.captureIntervalMs,
                    stepHashesInOrder = stepManifests.map { it.stepHash },
                )
                val nextRevision = if (project.lastSyncedHash.isNotBlank() && contentHash != project.lastSyncedHash) {
                    maxOf(project.revision, project.lastSyncedRevision) + 1
                } else {
                    maxOf(project.revision, 1)
                }
                val manifest = TutorialRepoManifest(
                    schemaVersion = if (useV2Encoding) {
                        TutorialRepoManifest.SCHEMA_VERSION_V2
                    } else {
                        TutorialRepoManifest.SCHEMA_VERSION
                    },
                    tutorialUid = project.tutorialUid,
                    revision = nextRevision,
                    parentRevision = project.lastSyncedRevision,
                    contentHash = contentHash,
                    title = project.title,
                    targetAppName = project.targetAppName,
                    captureIntervalMs = project.captureIntervalMs,
                    renderedSlideCount = includedSteps.size,
                    exportedAtEpochMs = timestamp,
                    exportOptionsSummary = modeSummary,
                    steps = stepManifests,
                    repoAssetEncoding = options.repoAssetEncoding.name,
                    keyframeInterval = TutorialPatchCodec.DEFAULT_KEYFRAME_INTERVAL,
                    minPatchSavingsRatio = TutorialPatchCodec.DEFAULT_MIN_SAVINGS_RATIO,
                )
                val embedOutcome = try {
                    runCatching {
                        PdfRepoCodec.embedRepoPayload(
                            context = context,
                            pdfFile = pdfFile,
                            manifest = manifest,
                            assetFilesByEntryName = assetFilesByEntry,
                        )
                    }.getOrNull()
                } finally {
                    tempPatchDir?.deleteRecursively()
                }
                if (embedOutcome != null) {
                    repoVerified = true
                    repoRevision = nextRevision
                    repoContentHash = contentHash
                    repoEmbeddedAssetCount = embedOutcome.embeddedAssetCount
                }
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

    private fun renderPdfDocument(
        project: TutorialProjectEntity,
        steps: List<TutorialStepEntity>,
        outputFile: File,
        exportedAtMs: Long,
        options: TutorialPdfExportOptions,
    ) {
        val pageSizes = steps.map { step ->
            val file = runCatching { storageEngine.resolveFile(step.imageRelativePath) }.getOrNull()
            val (imgW, imgH) = file?.takeIf { it.exists() }?.let(::readImageBounds) ?: (0 to 0)
            resolvePageSize(imgW, imgH, options)
        }

        val bitmapFilterPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val dateText = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(exportedAtMs))

        pdfWriter.writePdfWithPageSizes(
            outputFile = outputFile,
            pageSizes = pageSizes,
        ) { index, pageWidth, pageHeight, canvas ->
            val step = steps[index]
            canvas.drawColor(Color.WHITE)

            val imageFile = runCatching { storageEngine.resolveFile(step.imageRelativePath) }.getOrNull()
            val maxDecodeDim = maxOf(pageWidth, pageHeight, 1440).coerceAtMost(2048)
            val bitmap = imageFile?.takeIf { it.exists() }?.let {
                decodeScaledBitmap(it, maxDecodeDim, maxDecodeDim)
            }

            if (options.contentMode == PdfContentMode.IMAGES_ONLY) {
                val margin = if (options.pageSizePreset == PdfPageSizePreset.NATIVE_IMAGE) 0f else {
                    12f * (minOf(pageWidth, pageHeight) / 595f).coerceAtLeast(1f)
                }
                val bounds = RectF(
                    margin,
                    margin,
                    (pageWidth - margin).coerceAtLeast(margin + 1f),
                    (pageHeight - margin).coerceAtLeast(margin + 1f),
                )
                if (bitmap != null) {
                    val drawnRect = computeFitRect(
                        srcWidth = bitmap.width.toFloat(),
                        srcHeight = bitmap.height.toFloat(),
                        bounds = bounds,
                    )
                    canvas.drawBitmap(bitmap, null, drawnRect, bitmapFilterPaint)
                    bitmap.recycle()
                }
                return@writePdfWithPageSizes
            }

            // Full Walkthrough mode (responsive to both Portrait & Landscape + page resolution)
            val scale = (minOf(pageWidth, pageHeight) / 595f).coerceIn(0.85f, 2.2f)
            val margin = 36f * scale
            val contentWidth = pageWidth - margin * 2f

            val headerTitlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(16, 24, 32)
                textSize = 15f * scale
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            val headerMetaPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(79, 94, 110)
                textSize = 10f * scale
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            }
            val badgeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(0, 104, 118)
            }
            val badgeTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = 10f * scale
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            val stepHeadlinePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(16, 24, 32)
                textSize = 17f * scale
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            val instructionPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(42, 54, 66)
                textSize = 12f * scale
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            }
            val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(208, 218, 229)
                strokeWidth = 1f * scale
            }
            val frameBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(241, 245, 249)
            }
            val scrimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(145, 8, 12, 18)
            }
            val spotlightStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(77, 208, 225)
                style = Paint.Style.STROKE
                strokeWidth = 2.5f * scale
            }

            // Header bar
            var cursorY = margin
            canvas.drawText(project.title, margin, cursorY + 14f * scale, headerTitlePaint)
            val slideCounter = "Slide ${index + 1} of ${steps.size}"
            val counterWidth = headerMetaPaint.measureText(slideCounter)
            canvas.drawText(slideCounter, pageWidth - margin - counterWidth, cursorY + 14f * scale, headerMetaPaint)

            cursorY += 22f * scale
            val subMeta = buildString {
                if (project.targetAppName.isNotBlank()) {
                    append(project.targetAppName)
                    append("  •  ")
                }
                append("Exported $dateText")
            }
            canvas.drawText(subMeta, margin, cursorY + 10f * scale, headerMetaPaint)
            cursorY += 18f * scale
            canvas.drawLine(margin, cursorY, pageWidth - margin, cursorY, dividerPaint)
            cursorY += 16f * scale

            val footerTopY = pageHeight - margin - 18f * scale
            val bodyAvailableHeight = (footerTopY - cursorY - 12f * scale).coerceAtLeast(120f)
            val isLandscape = pageWidth > pageHeight

            val imageBoxRect: RectF
            val textColumnX: Float
            var textColumnY: Float
            val textColumnWidth: Int

            if (isLandscape) {
                val gap = 20f * scale
                val leftWidth = (contentWidth - gap) * 0.60f
                imageBoxRect = RectF(
                    margin,
                    cursorY,
                    margin + leftWidth,
                    cursorY + bodyAvailableHeight,
                )
                textColumnX = imageBoxRect.right + gap
                textColumnY = cursorY
                textColumnWidth = (pageWidth - margin - textColumnX).toInt().coerceAtLeast(80)
            } else {
                val imageBoxMaxHeight = (bodyAvailableHeight * 0.65f).coerceAtLeast(140f)
                imageBoxRect = RectF(
                    margin,
                    cursorY,
                    pageWidth - margin,
                    cursorY + imageBoxMaxHeight,
                )
                textColumnX = margin
                textColumnY = imageBoxRect.bottom + 18f * scale
                textColumnWidth = contentWidth.toInt().coerceAtLeast(80)
            }

            canvas.drawRoundRect(imageBoxRect, 10f * scale, 10f * scale, frameBgPaint)
            if (bitmap != null) {
                val innerPad = 8f * scale
                val drawnRect = computeFitRect(
                    srcWidth = bitmap.width.toFloat(),
                    srcHeight = bitmap.height.toFloat(),
                    bounds = RectF(
                        imageBoxRect.left + innerPad,
                        imageBoxRect.top + innerPad,
                        imageBoxRect.right - innerPad,
                        imageBoxRect.bottom - innerPad,
                    ),
                )
                canvas.drawBitmap(bitmap, null, drawnRect, bitmapFilterPaint)
                drawSpotlightOnPdfCanvas(
                    canvas = canvas,
                    imageRect = drawnRect,
                    step = step,
                    scrimPaint = scrimPaint,
                    strokePaint = spotlightStrokePaint,
                    cornerRadius = 6f * scale,
                )
                bitmap.recycle()
            } else {
                val missingText = "Screenshot unavailable (${step.imageRelativePath})"
                canvas.drawText(missingText, imageBoxRect.left + 16f * scale, imageBoxRect.top + 40f * scale, headerMetaPaint)
            }

            // Step badge
            val badgeLabel = "STEP ${index + 1}"
            val badgePadH = 9f * scale
            val badgeW = badgeTextPaint.measureText(badgeLabel) + badgePadH * 2f
            val badgeH = 20f * scale
            val badgeRect = RectF(textColumnX, textColumnY, textColumnX + badgeW, textColumnY + badgeH)
            canvas.drawRoundRect(badgeRect, 6f * scale, 6f * scale, badgeBgPaint)
            canvas.drawText(badgeLabel, textColumnX + badgePadH, textColumnY + 13.5f * scale, badgeTextPaint)

            textColumnY += 32f * scale

            // Headline
            textColumnY += drawStaticLayout(
                canvas = canvas,
                text = step.stepTitle,
                paint = stepHeadlinePaint,
                width = textColumnWidth,
                x = textColumnX,
                y = textColumnY,
            ) + 10f * scale

            // Instruction body
            val instructionText = step.actionInstruction.ifBlank {
                "Follow the highlighted area on screen."
            }
            drawStaticLayout(
                canvas = canvas,
                text = instructionText,
                paint = instructionPaint,
                width = textColumnWidth,
                x = textColumnX,
                y = textColumnY,
            )

            // Footer
            canvas.drawLine(margin, footerTopY, pageWidth - margin, footerTopY, dividerPaint)
            canvas.drawText(
                "Generated by MOBANT Tutorial Slideshow Builder",
                margin,
                pageHeight - margin - 4f * scale,
                headerMetaPaint,
            )
        }
    }

    private fun resolvePageSize(
        imageWidth: Int,
        imageHeight: Int,
        options: TutorialPdfExportOptions,
    ): Pair<Int, Int> {
        if (options.pageSizePreset == PdfPageSizePreset.NATIVE_IMAGE) {
            if (imageWidth > 0 && imageHeight > 0) {
                val maxEdge = 2048f
                val longest = maxOf(imageWidth, imageHeight).toFloat()
                val factor = if (longest > maxEdge) maxEdge / longest else 1f
                val scaledW = (imageWidth * factor).toInt().coerceAtLeast(100)
                val scaledH = (imageHeight * factor).toInt().coerceAtLeast(100)
                return when (options.orientation) {
                    PdfPageOrientation.AUTO -> scaledW to scaledH
                    PdfPageOrientation.PORTRAIT -> minOf(scaledW, scaledH) to maxOf(scaledW, scaledH)
                    PdfPageOrientation.LANDSCAPE -> maxOf(scaledW, scaledH) to minOf(scaledW, scaledH)
                }
            }
            val fallbackPortrait = options.orientation != PdfPageOrientation.LANDSCAPE
            return if (fallbackPortrait) 595 to 842 else 842 to 595
        }

        val shortEdge = options.pageSizePreset.shortEdgePt
        val longEdge = options.pageSizePreset.longEdgePt
        val useLandscape = when (options.orientation) {
            PdfPageOrientation.PORTRAIT -> false
            PdfPageOrientation.LANDSCAPE -> true
            PdfPageOrientation.AUTO -> imageWidth > imageHeight && imageWidth > 0 && imageHeight > 0
        }
        return if (useLandscape) longEdge to shortEdge else shortEdge to longEdge
    }

    private fun readImageBounds(file: File): Pair<Int, Int> {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, opts)
        return opts.outWidth.coerceAtLeast(0) to opts.outHeight.coerceAtLeast(0)
    }

    private fun drawSpotlightOnPdfCanvas(
        canvas: Canvas,
        imageRect: RectF,
        step: TutorialStepEntity,
        scrimPaint: Paint,
        strokePaint: Paint,
        cornerRadius: Float = 6f,
    ) {
        val fx = step.focusX ?: return
        val fy = step.focusY ?: return
        val fw = step.focusWidth ?: return
        val fh = step.focusHeight ?: return
        if (fw <= 0f || fh <= 0f) return

        val spotLeft = imageRect.left + fx.coerceIn(0f, 1f) * imageRect.width()
        val spotTop = imageRect.top + fy.coerceIn(0f, 1f) * imageRect.height()
        val spotRight = (spotLeft + fw.coerceIn(0f, 1f) * imageRect.width()).coerceAtMost(imageRect.right)
        val spotBottom = (spotTop + fh.coerceIn(0f, 1f) * imageRect.height()).coerceAtMost(imageRect.bottom)

        if (spotTop > imageRect.top) {
            canvas.drawRect(imageRect.left, imageRect.top, imageRect.right, spotTop, scrimPaint)
        }
        if (spotBottom < imageRect.bottom) {
            canvas.drawRect(imageRect.left, spotBottom, imageRect.right, imageRect.bottom, scrimPaint)
        }
        if (spotLeft > imageRect.left) {
            canvas.drawRect(imageRect.left, spotTop, spotLeft, spotBottom, scrimPaint)
        }
        if (spotRight < imageRect.right) {
            canvas.drawRect(spotRight, spotTop, imageRect.right, spotBottom, scrimPaint)
        }

        val spotRect = RectF(spotLeft, spotTop, spotRight, spotBottom)
        canvas.drawRoundRect(spotRect, cornerRadius, cornerRadius, strokePaint)
    }

    private fun drawStaticLayout(
        canvas: Canvas,
        text: String,
        paint: TextPaint,
        width: Int,
        x: Float,
        y: Float,
    ): Float {
        val layout = StaticLayout.Builder
            .obtain(text, 0, text.length, paint, width.coerceAtLeast(1))
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(2f, 1.12f)
            .build()
        canvas.save()
        canvas.translate(x, y)
        layout.draw(canvas)
        canvas.restore()
        return layout.height.toFloat()
    }

    private fun computeFitRect(srcWidth: Float, srcHeight: Float, bounds: RectF): RectF {
        if (srcWidth <= 0f || srcHeight <= 0f) return bounds
        val scale = minOf(bounds.width() / srcWidth, bounds.height() / srcHeight)
        val drawnW = srcWidth * scale
        val drawnH = srcHeight * scale
        val left = bounds.left + (bounds.width() - drawnW) / 2f
        val top = bounds.top + (bounds.height() - drawnH) / 2f
        return RectF(left, top, left + drawnW, top + drawnH)
    }

    private fun decodeScaledBitmap(file: File, maxDim: Int, maxHeight: Int): Bitmap? {
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, boundsOpts)
        if (boundsOpts.outWidth <= 0 || boundsOpts.outHeight <= 0) return null

        var inSampleSize = 1
        while (boundsOpts.outWidth / inSampleSize > maxDim || boundsOpts.outHeight / inSampleSize > maxHeight) {
            inSampleSize *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply { this.inSampleSize = inSampleSize }
        return BitmapFactory.decodeFile(file.absolutePath, decodeOpts)
    }
}
