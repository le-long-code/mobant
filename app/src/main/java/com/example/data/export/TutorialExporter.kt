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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class TutorialExportResult(
    val projectId: Long,
    val projectTitle: String,
    val slideCount: Int,
    val pdfArtifact: WorkspaceArtifactEntity,
    val markdownArtifact: WorkspaceArtifactEntity,
)

fun interface PdfDocumentWriter {
    fun writePdf(
        outputFile: File,
        pageWidth: Int,
        pageHeight: Int,
        pageCount: Int,
        drawPage: (pageIndex: Int, canvas: Canvas) -> Unit,
    )
}

object AndroidPdfDocumentWriter : PdfDocumentWriter {
    override fun writePdf(
        outputFile: File,
        pageWidth: Int,
        pageHeight: Int,
        pageCount: Int,
        drawPage: (pageIndex: Int, canvas: Canvas) -> Unit,
    ) {
        val document = PdfDocument()
        try {
            for (index in 0 until pageCount) {
                val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, index + 1).create()
                val page = document.startPage(pageInfo)
                drawPage(index, page.canvas)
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

        val pdfFileName = "${slug}_${timestamp.toString().takeLast(5)}.pdf"
        val mdFileName = "${slug}_${timestamp.toString().takeLast(5)}.md"

        val pdfFile = storageEngine.createTargetFile(WorkspaceStorageEngine.FOLDER_TUTORIALS, pdfFileName)
        renderPdfDocument(
            project = project,
            steps = includedSteps,
            outputFile = pdfFile,
            exportedAtMs = timestamp,
        )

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

        val pdfEntity = WorkspaceArtifactEntity(
            name = pdfFile.name,
            folderName = WorkspaceStorageEngine.FOLDER_TUTORIALS,
            relativePath = storageEngine.relativePathFor(pdfFile),
            kind = ArtifactKind.DOCUMENT.name,
            mimeType = "application/pdf",
            sizeBytes = pdfFile.length(),
            sourceMiniApp = "TUTORIALS",
            metadataSummary = "Printable PDF slideshow (${includedSteps.size} slides) for ${project.title}",
            tags = "tutorial,pdf,export,$slug",
            createdAtEpochMs = timestamp,
            updatedAtEpochMs = timestamp,
        )
        val pdfId = artifactDao.insert(pdfEntity)
        val savedPdf = pdfEntity.copy(id = pdfId)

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
        val mdId = artifactDao.insert(mdEntity)
        val savedMd = mdEntity.copy(id = mdId)

        handoffEventDao.insert(
            HandoffEventEntity(
                fromMiniApp = "Tutorials",
                toMiniApp = "File Manager",
                actionLabel = "Export PDF & Markdown (${includedSteps.size} slides)",
                artifactName = "${savedPdf.name} + ${savedMd.name}",
                timestampEpochMs = timestamp,
            ),
        )

        TutorialExportResult(
            projectId = project.id,
            projectTitle = project.title,
            slideCount = includedSteps.size,
            pdfArtifact = savedPdf,
            markdownArtifact = savedMd,
        )
    }

    fun buildMarkdownWalkthrough(
        project: TutorialProjectEntity,
        steps: List<TutorialStepEntity>,
        pdfFileName: String,
        exportedAtMs: Long,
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
                appendLine("![Step $slideNumber - ${step.stepTitle}](../${step.imageRelativePath})")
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
    ) {
        val pageWidth = 595 // A4 portrait width in points (72 dpi)
        val pageHeight = 842 // A4 portrait height in points
        val margin = 36f
        val contentWidth = pageWidth - margin * 2f

        val headerTitlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(16, 24, 32)
            textSize = 15f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val headerMetaPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(79, 94, 110)
            textSize = 10f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        val badgeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(0, 104, 118)
        }
        val badgeTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 10f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val stepHeadlinePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(16, 24, 32)
            textSize = 17f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val instructionPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(42, 54, 66)
            textSize = 12f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(208, 218, 229)
            strokeWidth = 1f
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
            strokeWidth = 2.5f
        }

        val dateText = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(exportedAtMs))
        pdfWriter.writePdf(
            outputFile = outputFile,
            pageWidth = pageWidth,
            pageHeight = pageHeight,
            pageCount = steps.size,
        ) { index, canvas ->
            val step = steps[index]

            // White page background
            canvas.drawColor(Color.WHITE)

            // Header bar
            var cursorY = margin
            canvas.drawText(project.title, margin, cursorY + 14f, headerTitlePaint)
            val slideCounter = "Slide ${index + 1} of ${steps.size}"
            val counterWidth = headerMetaPaint.measureText(slideCounter)
            canvas.drawText(slideCounter, pageWidth - margin - counterWidth, cursorY + 14f, headerMetaPaint)

            cursorY += 22f
            val subMeta = buildString {
                if (project.targetAppName.isNotBlank()) {
                    append(project.targetAppName)
                    append("  •  ")
                }
                append("Exported $dateText")
            }
            canvas.drawText(subMeta, margin, cursorY + 10f, headerMetaPaint)
            cursorY += 18f
            canvas.drawLine(margin, cursorY, pageWidth - margin, cursorY, dividerPaint)
            cursorY += 16f

            // Screenshot region
            val imageBoxTop = cursorY
            val imageBoxMaxHeight = 470f
            val imageBoxRect = RectF(margin, imageBoxTop, pageWidth - margin, imageBoxTop + imageBoxMaxHeight)
            canvas.drawRoundRect(imageBoxRect, 10f, 10f, frameBgPaint)

            val imageFile = runCatching { storageEngine.resolveFile(step.imageRelativePath) }.getOrNull()
            val bitmap = imageFile?.takeIf { it.exists() }?.let { decodeScaledBitmap(it, 1080, 1080) }

            if (bitmap != null) {
                val drawnRect = computeFitRect(
                    srcWidth = bitmap.width.toFloat(),
                    srcHeight = bitmap.height.toFloat(),
                    bounds = RectF(
                        imageBoxRect.left + 8f,
                        imageBoxRect.top + 8f,
                        imageBoxRect.right - 8f,
                        imageBoxRect.bottom - 8f,
                    ),
                )
                canvas.drawBitmap(bitmap, null, drawnRect, null)
                drawSpotlightOnPdfCanvas(
                    canvas = canvas,
                    imageRect = drawnRect,
                    step = step,
                    scrimPaint = scrimPaint,
                    strokePaint = spotlightStrokePaint,
                )
                bitmap.recycle()
            } else {
                val missingText = "Screenshot unavailable (${step.imageRelativePath})"
                canvas.drawText(missingText, margin + 16f, imageBoxTop + 40f, headerMetaPaint)
            }

            cursorY = imageBoxRect.bottom + 20f

            // Step badge
            val badgeLabel = "STEP ${index + 1}"
            val badgeW = badgeTextPaint.measureText(badgeLabel) + 18f
            val badgeRect = RectF(margin, cursorY, margin + badgeW, cursorY + 20f)
            canvas.drawRoundRect(badgeRect, 6f, 6f, badgeBgPaint)
            canvas.drawText(badgeLabel, margin + 9f, cursorY + 13.5f, badgeTextPaint)

            cursorY += 32f

            // Headline (wrapped with StaticLayout)
            cursorY += drawStaticLayout(
                canvas = canvas,
                text = step.stepTitle,
                paint = stepHeadlinePaint,
                width = contentWidth.toInt(),
                x = margin,
                y = cursorY,
            ) + 10f

            // Instruction body (wrapped with StaticLayout)
            val instructionText = step.actionInstruction.ifBlank {
                "Follow the highlighted area on screen."
            }
            drawStaticLayout(
                canvas = canvas,
                text = instructionText,
                paint = instructionPaint,
                width = contentWidth.toInt(),
                x = margin,
                y = cursorY,
            )

            // Footer
            canvas.drawLine(margin, pageHeight - margin - 18f, pageWidth - margin, pageHeight - margin - 18f, dividerPaint)
            canvas.drawText(
                "Generated by MOBANT Tutorial Slideshow Builder",
                margin,
                pageHeight - margin - 4f,
                headerMetaPaint,
            )
        }
    }

    private fun drawSpotlightOnPdfCanvas(
        canvas: Canvas,
        imageRect: RectF,
        step: TutorialStepEntity,
        scrimPaint: Paint,
        strokePaint: Paint,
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

        // Four non-overlapping dimmed regions around the spotlight cutout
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
        canvas.drawRoundRect(spotRect, 6f, 6f, strokePaint)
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
