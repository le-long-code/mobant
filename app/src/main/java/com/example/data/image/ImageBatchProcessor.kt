package com.example.data.image

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.example.capture.OcrAndRedactionEngine
import com.example.capture.RedactionStyle
import com.example.core.miniapp.ArtifactKind
import com.example.data.local.WorkspaceArtifactEntity
import com.example.data.repository.MobantRepository
import com.example.data.storage.WorkspaceStorageEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class WatermarkPosition(val label: String) {
    BOTTOM_RIGHT("Bottom Right"),
    BOTTOM_LEFT("Bottom Left"),
    TOP_RIGHT("Top Right"),
    TOP_LEFT("Top Left"),
    CENTER("Center"),
}

data class BatchEditConfig(
    val applyCurrentRecipe: Boolean = false,
    val filterPreset: ImageFilterPreset = ImageFilterPreset.ORIGINAL,
    val resizePreset: ExportResizePreset = ExportResizePreset.ORIGINAL,
    val exportFormat: ImageExportFormat = ImageExportFormat.JPEG,
    val exportQuality: Int = 90,
    val watermarkEnabled: Boolean = false,
    val watermarkText: String = "",
    val watermarkPosition: WatermarkPosition = WatermarkPosition.BOTTOM_RIGHT,
    val watermarkOpacity: Float = 0.72f,
    val watermarkSizeFraction: Float = 0.042f,
    val outputFolder: String = WorkspaceStorageEngine.FOLDER_CAPTURES,
    val filenameSuffix: String = "_batch",
    val safDestinationTreeUri: Uri? = null,
    val redactSensitiveText: Boolean = false,
    val redactionStyle: RedactionStyle = RedactionStyle.PIXELATE,
)

data class BatchEditProgress(
    val completedCount: Int,
    val totalCount: Int,
    val currentFileName: String,
)

data class BatchEditResult(
    val succeededCount: Int,
    val failedCount: Int,
    val destinationLabel: String,
    val createdArtifacts: List<WorkspaceArtifactEntity>,
    val redactedItemCount: Int = 0,
)

object ImageBatchProcessor {

    suspend fun processBatch(
        context: Context,
        repository: MobantRepository,
        artifacts: List<WorkspaceArtifactEntity>,
        config: BatchEditConfig,
        currentRecipe: ImageEditRecipe? = null,
        onProgress: (BatchEditProgress) -> Unit,
    ): BatchEditResult = withContext(Dispatchers.Default) {
        val total = artifacts.size
        var succeeded = 0
        var failed = 0
        var totalRedacted = 0
        val created = mutableListOf<WorkspaceArtifactEntity>()

        val safParentDoc = config.safDestinationTreeUri?.let { treeUri ->
            DocumentFile.fromTreeUri(context, treeUri)?.takeIf { it.isDirectory && it.canWrite() }
        }
        val destLabel = safParentDoc?.name?.let { "$it (Tablet)" } ?: "/${config.outputFolder}"

        val recipeToApply = when {
            config.applyCurrentRecipe && currentRecipe != null -> currentRecipe
            config.filterPreset != ImageFilterPreset.ORIGINAL -> ImageEditRecipe(filterPreset = config.filterPreset)
            else -> ImageEditRecipe()
        }

        val cleanSuffix = config.filenameSuffix
            .trim()
            .replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
            .take(24)

        for ((index, artifact) in artifacts.withIndex()) {
            onProgress(BatchEditProgress(index, total, artifact.name))
            val outcome = runCatching {
                val file = repository.storageEngine.resolveFile(artifact.relativePath)
                if (!file.exists()) error("Missing file: ${artifact.name}")
                val source = ImageEditorSource.WorkspaceArtifact(artifact, file)
                val fullRes = ImageProcessingEngine.loadBitmap(
                    context = context,
                    source = source,
                    maxEdge = ImageProcessingEngine.EXPORT_MAX_EDGE,
                ) ?: error("Unable to decode ${artifact.name}")

                val rendered = if (recipeToApply.isPristine) {
                    fullRes
                } else {
                    ImageProcessingEngine.renderFullPipeline(
                        source = fullRes,
                        recipe = recipeToApply,
                        includeOverlays = config.applyCurrentRecipe,
                    )
                }

                val redactedResult = if (config.redactSensitiveText) {
                    val res = OcrAndRedactionEngine.detectAndRedact(
                        source = rendered,
                        style = config.redactionStyle,
                    )
                    if (res.bitmap !== rendered && rendered !== fullRes && !rendered.isRecycled) {
                        rendered.recycle()
                    }
                    res
                } else {
                    null
                }
                val afterRedaction = redactedResult?.bitmap ?: rendered
                val imageRedactionCount = redactedResult?.redactedRegions?.size ?: 0

                val watermarked = if (config.watermarkEnabled && config.watermarkText.isNotBlank()) {
                    val mutable = afterRedaction.copy(Bitmap.Config.ARGB_8888, true)
                    drawWatermark(mutable, config)
                    if (afterRedaction !== fullRes && !afterRedaction.isRecycled) afterRedaction.recycle()
                    mutable
                } else {
                    afterRedaction
                }

                val bytes = ImageProcessingEngine.encodeBitmap(
                    bitmap = watermarked,
                    format = config.exportFormat,
                    quality = config.exportQuality,
                    resizePreset = config.resizePreset,
                )

                if (watermarked !== fullRes && !watermarked.isRecycled) watermarked.recycle()
                if (!fullRes.isRecycled) fullRes.recycle()

                val baseName = artifact.name
                    .substringBeforeLast('.', artifact.name)
                    .replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
                    .take(40)
                    .ifEmpty { "image" }
                val outName = "${baseName}${cleanSuffix}.${config.exportFormat.extension}"

                val createdArt = if (safParentDoc != null) {
                    val createdDoc = safParentDoc.createFile(config.exportFormat.mimeType, outName)
                        ?: error("Could not create $outName in tablet folder")
                    val out = context.contentResolver.openOutputStream(createdDoc.uri)
                        ?: error("Unable to write $outName")
                    out.use { it.write(bytes) }
                    null
                } else {
                    val targetFile = withContext(Dispatchers.IO) {
                        val target = repository.storageEngine.createTargetFile(config.outputFolder, outName)
                        target.writeBytes(bytes)
                        target
                    }
                    repository.registerCapturedMedia(
                        file = targetFile,
                        folderName = config.outputFolder,
                        kind = ArtifactKind.PHOTO,
                        mimeType = config.exportFormat.mimeType,
                        summary = buildSummary(artifact.name, config, imageRedactionCount),
                        tags = buildTags(config, imageRedactionCount),
                    )
                }
                Pair(createdArt, imageRedactionCount)
            }

            outcome.onSuccess { (art, redactedCount) ->
                succeeded++
                totalRedacted += redactedCount
                if (art != null) created.add(art)
            }.onFailure {
                failed++
            }
        }

        onProgress(BatchEditProgress(total, total, "Done"))
        BatchEditResult(
            succeededCount = succeeded,
            failedCount = failed,
            destinationLabel = destLabel,
            createdArtifacts = created,
            redactedItemCount = totalRedacted,
        )
    }

    fun drawWatermark(bitmap: Bitmap, config: BatchEditConfig) {
        val text = config.watermarkText.trim()
        if (text.isEmpty()) return
        val canvas = Canvas(bitmap)
        val minDim = min(bitmap.width, bitmap.height).toFloat()
        val textSize = (minDim * config.watermarkSizeFraction.coerceIn(0.02f, 0.12f)).coerceAtLeast(16f)
        val alpha = (config.watermarkOpacity.coerceIn(0.1f, 1f) * 255f).roundToInt()

        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(alpha, 255, 255, 255)
            this.textSize = textSize
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            setShadowLayer(max(2f, textSize * 0.08f), 0f, max(1f, textSize * 0.05f), Color.argb((alpha * 0.7f).roundToInt(), 0, 0, 0))
        }

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb((alpha * 0.42f).roundToInt(), 12, 16, 24)
            style = Paint.Style.FILL
        }

        val padH = textSize * 0.55f
        val padV = textSize * 0.30f
        val margin = max(16f, minDim * 0.035f)
        val textWidth = textPaint.measureText(text)
        val fm = textPaint.fontMetrics
        val textHeight = fm.descent - fm.ascent

        val pillW = textWidth + padH * 2f
        val pillH = textHeight + padV * 2f

        val left = when (config.watermarkPosition) {
            WatermarkPosition.TOP_LEFT, WatermarkPosition.BOTTOM_LEFT -> margin
            WatermarkPosition.TOP_RIGHT, WatermarkPosition.BOTTOM_RIGHT -> (bitmap.width - pillW - margin).coerceAtLeast(0f)
            WatermarkPosition.CENTER -> ((bitmap.width - pillW) / 2f).coerceAtLeast(0f)
        }
        val top = when (config.watermarkPosition) {
            WatermarkPosition.TOP_LEFT, WatermarkPosition.TOP_RIGHT -> margin
            WatermarkPosition.BOTTOM_LEFT, WatermarkPosition.BOTTOM_RIGHT -> (bitmap.height - pillH - margin).coerceAtLeast(0f)
            WatermarkPosition.CENTER -> ((bitmap.height - pillH) / 2f).coerceAtLeast(0f)
        }

        val rect = RectF(left, top, left + pillW, top + pillH)
        canvas.drawRoundRect(rect, pillH * 0.3f, pillH * 0.3f, bgPaint)
        canvas.drawText(text, left + padH, top + padV - fm.ascent, textPaint)
    }

    private fun buildSummary(sourceName: String, config: BatchEditConfig, redactedCount: Int): String = buildString {
        append("Batch processed from $sourceName")
        if (config.resizePreset != ExportResizePreset.ORIGINAL) append(" • ${config.resizePreset.label}")
        append(" • ${config.exportFormat.label}")
        if (config.watermarkEnabled && config.watermarkText.isNotBlank()) append(" • Watermarked")
        if (redactedCount > 0) append(" • Redacted ($redactedCount)")
    }

    private fun buildTags(config: BatchEditConfig, redactedCount: Int): String = buildList {
        add("batch_edited")
        add(config.exportFormat.extension)
        if (config.watermarkEnabled && config.watermarkText.isNotBlank()) add("watermarked")
        if (config.applyCurrentRecipe) add("recipe_applied")
        if (redactedCount > 0) add("redacted")
    }.joinToString(",")
}
