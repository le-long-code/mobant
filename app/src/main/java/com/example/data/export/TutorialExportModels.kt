package com.example.data.export

import android.graphics.Canvas
import android.graphics.pdf.PdfDocument
import com.example.data.local.WorkspaceArtifactEntity
import java.io.File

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

enum class CropImageFormat(
    val label: String,
    val extension: String,
    val mimeType: String,
    val quality: Int,
) {
    PNG("PNG (Lossless)", "png", "image/png", 100),
    JPEG("JPEG (Compact)", "jpg", "image/jpeg", 92),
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
    CROPPED_IMAGES_ZIP(
        label = "Cropped ZIP",
        description = "ZIP of filtered slide images cropped to each slide's text-free rectangle + index.json",
    ),
    SUBJECT_CUTOUTS_ZIP(
        label = "Cutouts ZIP",
        description = "ZIP of transparent WebP subject cutouts extracted via offline ML Kit + index.json",
    ),
}

data class TutorialPdfExportOptions(
    val contentMode: PdfContentMode = PdfContentMode.FULL_WALKTHROUGH,
    val orientation: PdfPageOrientation = PdfPageOrientation.AUTO,
    val pageSizePreset: PdfPageSizePreset = PdfPageSizePreset.A4,
    val exportFormat: TutorialExportFormat = TutorialExportFormat.PDF_AND_MD,
    val embedRepoPayload: Boolean = true,
    val repoAssetEncoding: RepoAssetEncoding = RepoAssetEncoding.FULL_PNG,
    val minLevel: Int = 0,
    val maxLevel: Int = 100,
    val cropImageFormat: CropImageFormat = CropImageFormat.PNG,
    val includeUnzonedFallback: Boolean = false,
    val cutoutWebpMode: com.example.capture.CutoutWebpMode = com.example.capture.CutoutWebpMode.LOSSLESS,
    val cutoutConfidenceThreshold: Float = com.example.capture.SubjectCutoutConfig.DEFAULT_CONFIDENCE_THRESHOLD,
    val cutoutConfig: com.example.capture.SubjectCutoutConfig = com.example.capture.SubjectCutoutConfig(),
) {
    val isLevelFiltered: Boolean
        get() = minLevel > 0 || maxLevel < 100
}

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
    val croppedCount: Int = 0,
    val fallbackFullImageCount: Int = 0,
    val skippedNoZoneCount: Int = 0,
    val failedCropCount: Int = 0,
    val cutoutCount: Int = 0,
    val cutoutSlideCount: Int = 0,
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
