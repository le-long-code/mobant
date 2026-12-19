package com.example.data.export

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import com.example.capture.OcrAndRedactionEngine
import com.example.data.local.TutorialProjectEntity
import com.example.data.local.TutorialStepEntity
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDResources
import com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class PdfExtractionMode(val label: String, val description: String) {
    SMART_HYBRID(
        label = "Smart Hybrid",
        description = "Extracts real vector text & clean images when present; falls back to rendered page + OCR for scans",
    ),
    RENDER_AND_OCR(
        label = "Rendered Pages + OCR",
        description = "Renders every page as a faithful slide image and extracts text via offline ML Kit OCR",
    ),
    EMBEDDED_ONLY(
        label = "Embedded Text & Images",
        description = "Extracts raw embedded figures and vector text only (skips OCR fallback)",
    ),
}

enum class PdfImportConflictResolution(val label: String, val description: String) {
    REPLACE(
        label = "Replace in Place",
        description = "Sync the matching tutorial to match this PDF snapshot exactly",
    ),
    MERGE(
        label = "Merge Changes",
        description = "Update matching steps, add new ones, and keep local-only steps",
    ),
    NEW_COPY(
        label = "Save as New Copy",
        description = "Import as a separate tutorial with a fresh UID",
    ),
}

data class PdfPreviewItem(
    val id: String = UUID.randomUUID().toString(),
    val pageNumber: Int,
    val stepUid: String = UUID.randomUUID().toString(),
    val title: String,
    val instruction: String,
    val ocrText: String = "",
    val ocrStatus: String = "",
    val usedOcrFallback: Boolean = false,
    val extractedFromEmbeddedImage: Boolean = false,
    val isIncluded: Boolean = true,
    val selectedForImport: Boolean = true,
    val focusX: Float? = null,
    val focusY: Float? = null,
    val focusWidth: Float? = null,
    val focusHeight: Float? = null,
    val assetFilePath: String,
    val assetMimeType: String = "image/png",
    val assetSha256: String = "",
)

data class PdfImportInspection(
    val sourceDisplayName: String,
    val sourcePdfFilePath: String,
    val sourceRelativePath: String? = null,
    val sourceUriString: String? = null,
    val tempWorkDirPath: String,
    val isMobantRepoPdf: Boolean,
    val manifest: TutorialRepoManifest? = null,
    val pageCount: Int,
    val extractionMode: PdfExtractionMode,
    val items: List<PdfPreviewItem>,
    val matchedLocalProject: TutorialProjectEntity? = null,
    val conflictDiff: TutorialManifestDiff? = null,
    val suggestedTitle: String,
    val suggestedTargetApp: String,
    val warningMessage: String? = null,
)

class TutorialPdfImporter(private val context: Context) {

    suspend fun copyUriToTempPdf(uri: Uri): Pair<File, String> = withContext(Dispatchers.IO) {
        val displayName = queryDisplayName(uri) ?: "imported_tutorial.pdf"
        val tempDir = File(context.cacheDir, "pdf_import_${System.currentTimeMillis()}").apply { mkdirs() }
        val safeName = displayName.replace(Regex("[^a-zA-Z0-9._\\-]"), "_").ifBlank { "import.pdf" }
        val destFile = File(tempDir, if (safeName.endsWith(".pdf", true)) safeName else "$safeName.pdf")
        context.contentResolver.openInputStream(uri)?.use { input ->
            destFile.outputStream().buffered().use { output ->
                input.copyTo(output)
            }
        } ?: throw IllegalStateException("Unable to read selected PDF stream.")
        destFile to displayName
    }

    suspend fun inspectPdfFile(
        pdfFile: File,
        sourceDisplayName: String,
        sourceRelativePath: String? = null,
        sourceUriString: String? = null,
        extractionMode: PdfExtractionMode = PdfExtractionMode.SMART_HYBRID,
        existingTempWorkDir: File? = null,
        findProjectByUid: suspend (String) -> TutorialProjectEntity?,
        getStepsForProject: suspend (Long) -> List<TutorialStepEntity>,
        resolveWorkspaceFile: (String) -> File?,
        onProgress: (String) -> Unit = {},
    ): PdfImportInspection = withContext(Dispatchers.IO) {
        require(pdfFile.exists() && pdfFile.length() > 0L) {
            "PDF file is missing or empty."
        }
        PdfRepoCodec.ensurePdfBoxInit(context)

        val workDir = existingTempWorkDir?.apply { mkdirs() }
            ?: File(context.cacheDir, "pdf_work_${System.currentTimeMillis()}").apply { mkdirs() }

        onProgress("Checking embedded MOBANT manifest…")
        val manifest = PdfRepoCodec.readEmbeddedManifest(context, pdfFile)
        val totalPages = countPagesSafe(pdfFile)

        if (manifest != null) {
            return@withContext inspectMobantRepoPdf(
                pdfFile = pdfFile,
                sourceDisplayName = sourceDisplayName,
                sourceRelativePath = sourceRelativePath,
                sourceUriString = sourceUriString,
                workDir = workDir,
                manifest = manifest,
                pageCount = totalPages,
                findProjectByUid = findProjectByUid,
                getStepsForProject = getStepsForProject,
                resolveWorkspaceFile = resolveWorkspaceFile,
                onProgress = onProgress,
            )
        }

        inspectExternalPdf(
            pdfFile = pdfFile,
            sourceDisplayName = sourceDisplayName,
            sourceRelativePath = sourceRelativePath,
            sourceUriString = sourceUriString,
            workDir = workDir,
            extractionMode = extractionMode,
            pageCount = totalPages,
            onProgress = onProgress,
        )
    }

    private suspend fun inspectMobantRepoPdf(
        pdfFile: File,
        sourceDisplayName: String,
        sourceRelativePath: String?,
        sourceUriString: String?,
        workDir: File,
        manifest: TutorialRepoManifest,
        pageCount: Int,
        findProjectByUid: suspend (String) -> TutorialProjectEntity?,
        getStepsForProject: suspend (Long) -> List<TutorialStepEntity>,
        resolveWorkspaceFile: (String) -> File?,
        onProgress: (String) -> Unit,
    ): PdfImportInspection {
        onProgress("Extracting lossless slide assets (${manifest.steps.size} steps)…")
        val assetsDir = File(workDir, "assets").apply { mkdirs() }
        val extractedAssets = runCatching {
            PdfRepoCodec.extractEmbeddedAssetsToDir(context, pdfFile, assetsDir)
        }.getOrDefault(emptyMap())

        var fallbackWarnings = 0
        var patchReconstructedCount = 0
        var visiblePageCursor = 0
        val keyframePixelCache = mutableMapOf<String, DecodedPixelFrame>()
        val orderedSteps = manifest.steps.sortedBy { it.orderIndex }

        // Pre-populate keyframe cache with all FULL entries so patches can resolve regardless of order.
        orderedSteps.forEach { step ->
            val enc = runCatching { StepAssetEncoding.valueOf(step.assetEncoding) }.getOrDefault(StepAssetEncoding.FULL)
            if (enc == StepAssetEncoding.FULL) {
                val embeddedFile = extractedAssets[step.assetEntryName]
                if (embeddedFile != null && embeddedFile.exists()) {
                    TutorialPatchCodec.loadRawPixelFrame(embeddedFile)?.let { frame ->
                        keyframePixelCache[step.stepUid] = frame
                    }
                }
            }
        }

        val previewItems = orderedSteps.mapIndexed { idx, step ->
            val currentPageIdx = if (step.isIncluded) visiblePageCursor++ else (visiblePageCursor - 1).coerceAtLeast(0)
            val embeddedFile = extractedAssets[step.assetEntryName]
            val stepEncoding = runCatching { StepAssetEncoding.valueOf(step.assetEncoding) }
                .getOrDefault(StepAssetEncoding.FULL)

            val reconstructedOrVerified: Pair<File, Boolean>? = if (stepEncoding != StepAssetEncoding.FULL) {
                val baseFrame = step.baseStepUid?.let { keyframePixelCache[it] }
                val patchFrame = embeddedFile?.takeIf { it.exists() }?.let { TutorialPatchCodec.loadRawPixelFrame(it) }
                val px = step.patchX
                val py = step.patchY
                val pw = step.patchW
                val ph = step.patchH
                if (baseFrame != null && patchFrame != null && px != null && py != null && pw != null && ph != null) {
                    val rebuilt = runCatching {
                        TutorialPatchCodec.reconstructPatchFrame(
                            baseFrame = baseFrame,
                            patchFrame = patchFrame,
                            encoding = stepEncoding,
                            patchX = px,
                            patchY = py,
                            patchW = pw,
                            patchH = ph,
                        )
                    }.getOrNull()
                    val pixelHashMatches = rebuilt != null && (
                        step.pixelSha256.isBlank() ||
                            TutorialPatchCodec.computePixelSha256(rebuilt.width, rebuilt.height, rebuilt.pixels) == step.pixelSha256
                        )
                    if (rebuilt != null && pixelHashMatches) {
                        val rebuiltFile = File(assetsDir, "rebuilt_step_${idx + 1}_${step.stepUid.take(8)}.png")
                        TutorialPatchCodec.savePixelFrameToPng(rebuilt, rebuiltFile)
                        patchReconstructedCount++
                        rebuiltFile to true
                    } else {
                        null
                    }
                } else {
                    null
                }
            } else {
                val validFull = if (embeddedFile != null && embeddedFile.exists()) {
                    if (step.pixelSha256.isNotBlank()) {
                        val loaded = keyframePixelCache[step.stepUid]
                            ?: TutorialPatchCodec.loadRawPixelFrame(embeddedFile)
                        loaded != null &&
                            TutorialPatchCodec.computePixelSha256(loaded.width, loaded.height, loaded.pixels) == step.pixelSha256
                    } else {
                        step.assetSha256.isBlank() || PdfRepoCodec.sha256File(embeddedFile) == step.assetSha256
                    }
                } else {
                    false
                }
                if (validFull && embeddedFile != null) embeddedFile to true else null
            }

            val finalFile: File
            val hashValid: Boolean
            val resolvedMime: String
            val resolvedSha: String
            if (reconstructedOrVerified != null) {
                finalFile = reconstructedOrVerified.first
                hashValid = reconstructedOrVerified.second
                resolvedMime = if (stepEncoding != StepAssetEncoding.FULL) "image/png" else step.assetMimeType
                resolvedSha = if (stepEncoding != StepAssetEncoding.FULL) {
                    step.assetSha256.ifBlank { PdfRepoCodec.sha256File(finalFile) }
                } else {
                    step.assetSha256
                }
            } else {
                fallbackWarnings++
                val fallbackFile = File(assetsDir, "fallback_step_${idx + 1}.png")
                renderSinglePdfPageToPng(pdfFile, currentPageIdx.coerceIn(0, (pageCount - 1).coerceAtLeast(0)), fallbackFile)
                finalFile = fallbackFile
                hashValid = false
                resolvedMime = "image/png"
                resolvedSha = PdfRepoCodec.sha256File(finalFile)
            }

            PdfPreviewItem(
                pageNumber = idx + 1,
                stepUid = step.stepUid.ifBlank { UUID.randomUUID().toString() },
                title = step.stepTitle,
                instruction = step.actionInstruction,
                ocrText = step.ocrText,
                ocrStatus = step.ocrStatus,
                usedOcrFallback = false,
                extractedFromEmbeddedImage = hashValid,
                isIncluded = step.isIncluded,
                selectedForImport = true,
                focusX = step.focusX,
                focusY = step.focusY,
                focusWidth = step.focusWidth,
                focusHeight = step.focusHeight,
                assetFilePath = finalFile.absolutePath,
                assetMimeType = resolvedMime,
                assetSha256 = resolvedSha,
            )
        }

        val matchedProject = findProjectByUid(manifest.tutorialUid)
        val diff = if (matchedProject != null) {
            val localSteps = getStepsForProject(matchedProject.id)
            PdfRepoCodec.diffManifestAgainstLocal(
                manifest = manifest,
                localProject = matchedProject,
                localSteps = localSteps,
                resolveFile = resolveWorkspaceFile,
            )
        } else {
            null
        }

        val warning = buildList {
            if (patchReconstructedCount > 0) {
                add("Reconstructed $patchReconstructedCount step(s) from lossless patches (pixel SHA-256 verified).")
            }
            if (fallbackWarnings > 0) {
                add("$fallbackWarnings slide image(s) used PDF page render fallback (missing or modified embedded asset).")
            }
        }.joinToString(" ").ifBlank { null }

        return PdfImportInspection(
            sourceDisplayName = sourceDisplayName,
            sourcePdfFilePath = pdfFile.absolutePath,
            sourceRelativePath = sourceRelativePath,
            sourceUriString = sourceUriString,
            tempWorkDirPath = workDir.absolutePath,
            isMobantRepoPdf = true,
            manifest = manifest,
            pageCount = pageCount,
            extractionMode = PdfExtractionMode.SMART_HYBRID,
            items = previewItems,
            matchedLocalProject = matchedProject,
            conflictDiff = diff,
            suggestedTitle = manifest.title,
            suggestedTargetApp = manifest.targetAppName,
            warningMessage = warning,
        )
    }

    private suspend fun inspectExternalPdf(
        pdfFile: File,
        sourceDisplayName: String,
        sourceRelativePath: String?,
        sourceUriString: String?,
        workDir: File,
        extractionMode: PdfExtractionMode,
        pageCount: Int,
        onProgress: (String) -> Unit,
    ): PdfImportInspection {
        val pagesDir = File(workDir, "external_${extractionMode.name.lowercase()}").apply {
            deleteRecursively()
            mkdirs()
        }
        val items = mutableListOf<PdfPreviewItem>()
        var ocrFallbackCount = 0
        var embeddedImageCount = 0

        PDDocument.load(pdfFile).use { doc ->
            val stripper = PDFTextStripper()
            val actualPages = doc.numberOfPages.coerceAtLeast(pageCount)
            val maxPages = actualPages.coerceAtMost(MAX_EXTERNAL_PAGES)
            val warning = if (actualPages > MAX_EXTERNAL_PAGES) {
                "Showing first $MAX_EXTERNAL_PAGES of $actualPages pages to keep memory usage safe."
            } else {
                null
            }

            for (pageIndex in 0 until maxPages) {
                val pageNum = pageIndex + 1
                onProgress("Extracting page $pageNum of $maxPages…")
                val pdPage = doc.getPage(pageIndex)

                // 1. Extract embedded vector text via PDFBox
                stripper.startPage = pageNum
                stripper.endPage = pageNum
                val rawEmbeddedText = runCatching { stripper.getText(doc) }.getOrDefault("").trim()
                val readableChars = rawEmbeddedText.count { it.isLetterOrDigit() }

                // 2. Extract embedded raster images if mode allows
                val embeddedImages = if (extractionMode != PdfExtractionMode.RENDER_AND_OCR) {
                    extractPageImages(pdPage.resources, maxCount = 6)
                } else {
                    emptyList()
                }

                // 3. Determine image(s) + OCR fallback
                var usedOcr = false
                var ocrText = ""
                var ocrStatus = ""
                var pageTitle: String
                var pageBody: String

                val renderPageNeeded = when (extractionMode) {
                    PdfExtractionMode.RENDER_AND_OCR -> true
                    PdfExtractionMode.SMART_HYBRID -> embeddedImages.isEmpty() || (embeddedImages.size > 1 && readableChars > 80)
                    PdfExtractionMode.EMBEDDED_ONLY -> embeddedImages.isEmpty()
                }

                val primaryImageFile = File(pagesDir, "page_${String.format("%03d", pageNum)}.png")
                var primaryFromEmbedded = false

                if (extractionMode == PdfExtractionMode.EMBEDDED_ONLY && embeddedImages.isNotEmpty()) {
                    // Emit each clean extracted embedded image paired with the page's text.
                    val (title, body) = splitPageTextIntoTitleAndBody(rawEmbeddedText, pageNum)
                    embeddedImages.forEachIndexed { imgIdx, bmp ->
                        val imgFile = File(pagesDir, "page_${String.format("%03d", pageNum)}_img_${imgIdx + 1}.png")
                        saveBitmapPng(bmp, imgFile)
                        bmp.recycle()
                        embeddedImageCount++
                        val slideTitle = if (embeddedImages.size > 1) "$title (Image ${imgIdx + 1})" else title
                        items.add(
                            PdfPreviewItem(
                                pageNumber = pageNum,
                                title = slideTitle,
                                instruction = if (imgIdx == 0) body else "",
                                ocrText = if (imgIdx == 0) rawEmbeddedText else "",
                                ocrStatus = if (rawEmbeddedText.isNotBlank()) "PDF_TEXT" else "",
                                usedOcrFallback = false,
                                extractedFromEmbeddedImage = true,
                                selectedForImport = true,
                                assetFilePath = imgFile.absolutePath,
                                assetMimeType = "image/png",
                                assetSha256 = PdfRepoCodec.sha256File(imgFile),
                            ),
                        )
                    }
                    continue
                }

                if (!renderPageNeeded && embeddedImages.isNotEmpty()) {
                    val dominant = embeddedImages.maxByOrNull { it.width * it.height }!!
                    saveBitmapPng(dominant, primaryImageFile)
                    embeddedImages.forEach { if (!it.isRecycled) it.recycle() }
                    primaryFromEmbedded = true
                    embeddedImageCount++
                } else {
                    embeddedImages.forEach { if (!it.isRecycled) it.recycle() }
                    renderSinglePdfPageToPng(pdfFile, pageIndex, primaryImageFile)
                }

                // 4. OCR fallback if text is missing/sparse (scanned PDF or flattened slide)
                if (extractionMode != PdfExtractionMode.EMBEDDED_ONLY && readableChars < MIN_EMBEDDED_TEXT_CHARS) {
                    onProgress("Running OCR fallback on page $pageNum of $maxPages…")
                    val ocrResult = OcrAndRedactionEngine.recognizeFromFile(primaryImageFile, maxEdge = 1600)
                    if (ocrResult.succeeded && ocrResult.fullText.isNotBlank()) {
                        usedOcr = true
                        ocrFallbackCount++
                        ocrText = ocrResult.fullText
                        ocrStatus = "DONE"
                        val split = splitPageTextIntoTitleAndBody(ocrResult.fullText, pageNum)
                        pageTitle = ocrResult.suggestedHeadline?.take(64) ?: split.first
                        pageBody = split.second
                    } else {
                        val split = splitPageTextIntoTitleAndBody(rawEmbeddedText, pageNum)
                        pageTitle = split.first
                        pageBody = split.second
                        ocrStatus = if (ocrResult.succeeded) "EMPTY" else "FAILED"
                    }
                } else {
                    val split = splitPageTextIntoTitleAndBody(rawEmbeddedText, pageNum)
                    pageTitle = split.first
                    pageBody = split.second
                    ocrText = rawEmbeddedText
                    ocrStatus = if (rawEmbeddedText.isNotBlank()) "PDF_TEXT" else "EMPTY"
                }

                items.add(
                    PdfPreviewItem(
                        pageNumber = pageNum,
                        title = pageTitle,
                        instruction = pageBody,
                        ocrText = ocrText,
                        ocrStatus = ocrStatus,
                        usedOcrFallback = usedOcr,
                        extractedFromEmbeddedImage = primaryFromEmbedded,
                        selectedForImport = true,
                        assetFilePath = primaryImageFile.absolutePath,
                        assetMimeType = "image/png",
                        assetSha256 = PdfRepoCodec.sha256File(primaryImageFile),
                    ),
                )
            }

            val summaryNote = buildList {
                if (warning != null) add(warning)
                if (ocrFallbackCount > 0) add("Used offline OCR on $ocrFallbackCount scanned/image page(s).")
                if (embeddedImageCount > 0) add("Extracted $embeddedImageCount embedded image(s).")
            }.joinToString(" ").ifBlank { null }

            val baseTitle = sourceDisplayName
                .substringBeforeLast('.')
                .replace('_', ' ')
                .replace('-', ' ')
                .replace(Regex("\\s+"), " ")
                .trim()
                .ifBlank { "Imported PDF Tutorial" }

            return PdfImportInspection(
                sourceDisplayName = sourceDisplayName,
                sourcePdfFilePath = pdfFile.absolutePath,
                sourceRelativePath = sourceRelativePath,
                sourceUriString = sourceUriString,
                tempWorkDirPath = workDir.absolutePath,
                isMobantRepoPdf = false,
                manifest = null,
                pageCount = actualPages,
                extractionMode = extractionMode,
                items = items,
                matchedLocalProject = null,
                conflictDiff = null,
                suggestedTitle = baseTitle,
                suggestedTargetApp = "PDF Import",
                warningMessage = summaryNote,
            )
        }
    }

    private fun extractPageImages(resources: PDResources?, maxCount: Int): List<Bitmap> {
        if (resources == null || maxCount <= 0) return emptyList()
        val found = mutableListOf<Bitmap>()
        fun walk(res: PDResources?, depth: Int) {
            if (res == null || depth > 2 || found.size >= maxCount) return
            runCatching {
                for (name in res.xObjectNames) {
                    if (found.size >= maxCount) break
                    val xObj = runCatching { res.getXObject(name) }.getOrNull() ?: continue
                    when (xObj) {
                        is PDImageXObject -> {
                            // Skip tiny icons, 1px rules, or stencil masks.
                            if (xObj.width < 120 || xObj.height < 80 || xObj.isStencil) continue
                            val bmp = runCatching { xObj.image }.getOrNull() ?: continue
                            found.add(scaleDownIfNeeded(bmp, MAX_IMAGE_EDGE))
                        }
                        is PDFormXObject -> {
                            walk(xObj.resources, depth + 1)
                        }
                    }
                }
            }
        }
        walk(resources, 0)
        return found
    }

    private fun countPagesSafe(pdfFile: File): Int {
        runCatching {
            ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    return renderer.pageCount
                }
            }
        }
        return runCatching {
            PDDocument.load(pdfFile).use { it.numberOfPages }
        }.getOrDefault(0)
    }

    private fun renderSinglePdfPageToPng(pdfFile: File, pageIndex: Int, outFile: File) {
        ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                val safeIdx = pageIndex.coerceIn(0, (renderer.pageCount - 1).coerceAtLeast(0))
                renderer.openPage(safeIdx).use { page ->
                    val maxEdge = MAX_IMAGE_EDGE.toFloat()
                    val longest = maxOf(page.width, page.height, 1).toFloat()
                    val scale = (maxEdge / longest).coerceIn(1f, 2.5f)
                    val targetW = (page.width * scale).toInt().coerceAtLeast(320)
                    val targetH = (page.height * scale).toInt().coerceAtLeast(320)
                    val bitmap = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                    bitmap.eraseColor(Color.WHITE)
                    try {
                        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        saveBitmapPng(bitmap, outFile)
                    } finally {
                        if (!bitmap.isRecycled) bitmap.recycle()
                    }
                }
            }
        }
    }

    private fun saveBitmapPng(bitmap: Bitmap, file: File) {
        file.parentFile?.mkdirs()
        file.outputStream().buffered().use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
    }

    private fun scaleDownIfNeeded(source: Bitmap, maxEdge: Int): Bitmap {
        val longest = maxOf(source.width, source.height)
        if (longest <= maxEdge) return source
        val factor = maxEdge.toFloat() / longest.toFloat()
        val w = (source.width * factor).toInt().coerceAtLeast(1)
        val h = (source.height * factor).toInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(source, w, h, true)
        if (scaled !== source && !source.isRecycled) source.recycle()
        return scaled
    }

    private fun queryDisplayName(uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx) else null
                } else null
            }
        }.getOrNull()
    }

    companion object {
        const val MIN_EMBEDDED_TEXT_CHARS = 24
        const val MAX_EXTERNAL_PAGES = 60
        const val MAX_IMAGE_EDGE = 1600

        /**
         * Pure Kotlin helper turning raw page text into a concise slide title and body instruction.
         */
        fun splitPageTextIntoTitleAndBody(rawText: String, pageNumber: Int): Pair<String, String> {
            val cleanedLines = rawText
                .replace("\r\n", "\n")
                .lineSequence()
                .map { it.trim().replace(Regex("\\s+"), " ") }
                .filter { it.isNotEmpty() }
                .filter { !it.matches(Regex("^\\d+\\s*/\\s*\\d+$")) }
                .filter { !it.matches(Regex("^(?i)page\\s+\\d+(\\s+of\\s+\\d+)?$")) }
                .toList()

            if (cleanedLines.isEmpty()) {
                return "Slide $pageNumber" to ""
            }
            val titleCandidate = cleanedLines.firstOrNull { line ->
                line.length in 3..72 && line.count { it.isLetter() } >= 2
            } ?: cleanedLines.first()
            val titleIdx = cleanedLines.indexOf(titleCandidate)
            val bodyLines = cleanedLines.filterIndexed { idx, _ -> idx != titleIdx }
            val body = bodyLines.joinToString("\n").take(1500)
            return titleCandidate.take(72) to body
        }

        fun cleanupTempDir(path: String?) {
            if (path.isNullOrBlank()) return
            runCatching {
                val dir = File(path)
                if (dir.exists()) dir.deleteRecursively()
            }
        }
    }
}
