package com.example.ui.editor

import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import com.example.data.local.TutorialStepEntity
import com.example.data.local.WorkspaceArtifactEntity
import com.example.data.storage.SafEntry
import java.io.File

enum class EditorToolTab(val label: String) {
    ADJUST("Adjust"),
    FILTERS("Filters"),
    CROP("Crop"),
    TRANSFORM("Transform"),
    MARKUP("Markup"),
    EXPORT("Export"),
}

enum class ImageFilterPreset(val label: String) {
    ORIGINAL("Original"),
    VIVID("Vivid"),
    NOIR("Noir"),
    WARM_FILM("Warm Film"),
    COOL_CYBER("Cool Cyber"),
    CRISP_BW("Crisp B&W"),
    CINEMA("Cinema"),
    FADED("Faded"),
    GOLDEN("Golden"),
    SLATE("Slate"),
}

enum class CropAspectRatio(val label: String, val ratio: Float?) {
    FREE("Free", null),
    SQUARE_1_1("1:1", 1f),
    RATIO_4_3("4:3", 4f / 3f),
    RATIO_16_9("16:9", 16f / 9f),
    RATIO_3_2("3:2", 3f / 2f),
    RATIO_4_5("4:5", 4f / 5f),
    RATIO_9_16("9:16", 9f / 16f),
}

enum class MarkupTool(val label: String) {
    PEN("Pen"),
    HIGHLIGHTER("Highlight"),
    ARROW("Arrow"),
    RECT("Rect"),
    OVAL("Oval"),
    REDACT("Redact"),
    TEXT("Text"),
}

enum class ImageExportFormat(
    val label: String,
    val extension: String,
    val mimeType: String,
    val supportsQuality: Boolean,
) {
    PNG("PNG", "png", "image/png", false),
    JPEG("JPEG", "jpg", "image/jpeg", true),
    WEBP("WEBP", "webp", "image/webp", true);

    fun toCompressFormat(): Bitmap.CompressFormat = when (this) {
        PNG -> Bitmap.CompressFormat.PNG
        JPEG -> Bitmap.CompressFormat.JPEG
        WEBP -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Bitmap.CompressFormat.WEBP_LOSSY
        } else {
            @Suppress("DEPRECATION")
            Bitmap.CompressFormat.WEBP
        }
    }
}

enum class ExportResizePreset(val label: String, val maxLongEdge: Int?) {
    ORIGINAL("Original", null),
    PX_2048("2048 px", 2048),
    PX_1920("1920 px", 1920),
    PX_1280("1280 px", 1280),
    PX_800("800 px", 800),
}

data class NormalizedCropRect(
    val left: Float = 0f,
    val top: Float = 0f,
    val right: Float = 1f,
    val bottom: Float = 1f,
) {
    val width: Float get() = (right - left).coerceAtLeast(0.05f)
    val height: Float get() = (bottom - top).coerceAtLeast(0.05f)
    val isFullFrame: Boolean
        get() = left <= 0.002f && top <= 0.002f && right >= 0.998f && bottom >= 0.998f

    fun clamped(minSize: Float = 0.08f): NormalizedCropRect {
        val l = left.coerceIn(0f, 1f - minSize)
        val t = top.coerceIn(0f, 1f - minSize)
        val r = right.coerceIn(l + minSize, 1f)
        val b = bottom.coerceIn(t + minSize, 1f)
        return NormalizedCropRect(l, t, r, b)
    }

    fun fitAspectRatio(targetRatio: Float, imageAspectRatio: Float): NormalizedCropRect {
        // normalizedWidth / normalizedHeight * imageAspectRatio = targetRatio
        val desiredNormRatio = targetRatio / imageAspectRatio.coerceAtLeast(0.1f)
        val centerX = ((left + right) / 2f).coerceIn(0.1f, 0.9f)
        val centerY = ((top + bottom) / 2f).coerceIn(0.1f, 0.9f)
        var w = width
        var h = height
        if (w / h > desiredNormRatio) {
            w = h * desiredNormRatio
        } else {
            h = w / desiredNormRatio
        }
        val halfW = (w / 2f).coerceAtMost(0.5f)
        val halfH = (h / 2f).coerceAtMost(0.5f)
        val nl = (centerX - halfW).coerceIn(0f, 1f - 2f * halfW)
        val nt = (centerY - halfH).coerceIn(0f, 1f - 2f * halfH)
        return NormalizedCropRect(nl, nt, nl + 2f * halfW, nt + 2f * halfH).clamped()
    }
}

data class NormalizedPoint(
    val x: Float,
    val y: Float,
)

data class MarkupStroke(
    val id: Long,
    val tool: MarkupTool,
    val colorArgb: Int,
    val strokeWidthFraction: Float, // Fraction of min(width, height)
    val points: List<NormalizedPoint>,
)

data class TextOverlayItem(
    val id: Long,
    val text: String,
    val x: Float, // normalized 0..1 center X
    val y: Float, // normalized 0..1 center Y
    val colorArgb: Int,
    val sizeFraction: Float, // text height as fraction of min(width, height)
    val withBackground: Boolean = true,
)

data class ImageAdjustments(
    val exposure: Float = 0f,     // -100..100
    val brightness: Float = 0f,   // -100..100
    val contrast: Float = 0f,     // -100..100
    val saturation: Float = 0f,   // -100..100
    val vibrance: Float = 0f,     // -100..100
    val warmth: Float = 0f,       // -100..100
    val tint: Float = 0f,         // -100..100
    val highlights: Float = 0f,   // -100..100
    val shadows: Float = 0f,      // -100..100
    val sharpen: Float = 0f,      // 0..100
    val blur: Float = 0f,         // 0..100
    val vignette: Float = 0f,     // 0..100
    val fade: Float = 0f,         // 0..100
    val grain: Float = 0f,        // 0..100
) {
    val isDefault: Boolean
        get() = exposure == 0f && brightness == 0f && contrast == 0f &&
            saturation == 0f && vibrance == 0f && warmth == 0f && tint == 0f &&
            highlights == 0f && shadows == 0f && sharpen == 0f && blur == 0f &&
            vignette == 0f && fade == 0f && grain == 0f

    val needsPixelPass: Boolean
        get() = vibrance != 0f || highlights != 0f || shadows != 0f || vignette > 0f || grain > 0f
}

data class ImageTransformState(
    val rotationQuarterTurns: Int = 0, // 0, 1, 2, 3
    val straightenDegrees: Float = 0f, // -45..45
    val flipHorizontal: Boolean = false,
    val flipVertical: Boolean = false,
) {
    val isDefault: Boolean
        get() = rotationQuarterTurns % 4 == 0 && straightenDegrees == 0f &&
            !flipHorizontal && !flipVertical
}

data class ImageEditRecipe(
    val adjustments: ImageAdjustments = ImageAdjustments(),
    val filterPreset: ImageFilterPreset = ImageFilterPreset.ORIGINAL,
    val filterIntensity: Float = 1f, // 0..1
    val transform: ImageTransformState = ImageTransformState(),
    val cropRect: NormalizedCropRect = NormalizedCropRect(),
    val cropAspectRatio: CropAspectRatio = CropAspectRatio.FREE,
    val strokes: List<MarkupStroke> = emptyList(),
    val textOverlays: List<TextOverlayItem> = emptyList(),
) {
    val isPristine: Boolean
        get() = adjustments.isDefault &&
            (filterPreset == ImageFilterPreset.ORIGINAL || filterIntensity <= 0.001f) &&
            transform.isDefault &&
            cropRect.isFullFrame &&
            strokes.isEmpty() &&
            textOverlays.isEmpty()
}

data class ImageHistogram(
    val red: FloatArray,
    val green: FloatArray,
    val blue: FloatArray,
    val luma: FloatArray,
) {
    override fun equals(other: Any?): Boolean =
        this === other || (other is ImageHistogram &&
            red.contentEquals(other.red) &&
            green.contentEquals(other.green) &&
            blue.contentEquals(other.blue) &&
            luma.contentEquals(other.luma))

    override fun hashCode(): Int = red.contentHashCode()
}

sealed interface ImageEditorSource {
    val displayName: String
    val originLabel: String
    val canOverwrite: Boolean

    data class WorkspaceArtifact(
        val artifact: WorkspaceArtifactEntity,
        val file: File,
    ) : ImageEditorSource {
        override val displayName: String get() = artifact.name
        override val originLabel: String get() = "/${artifact.folderName}"
        override val canOverwrite: Boolean get() = true
    }

    data class TutorialStep(
        val step: TutorialStepEntity,
        val file: File,
    ) : ImageEditorSource {
        override val displayName: String get() = step.stepTitle.ifBlank { file.name }
        override val originLabel: String get() = "Tutorial Step #${step.orderIndex + 1}"
        override val canOverwrite: Boolean get() = true
    }

    data class SafImage(
        val entry: SafEntry,
    ) : ImageEditorSource {
        override val displayName: String get() = entry.name
        override val originLabel: String get() = "Tablet Storage"
        override val canOverwrite: Boolean get() = entry.canWrite
    }

    data class ExternalUri(
        val uri: Uri,
        override val displayName: String,
        override val originLabel: String = "Photo Picker",
    ) : ImageEditorSource {
        override val canOverwrite: Boolean get() = false
    }

    data class LocalFile(
        val file: File,
        override val displayName: String = file.name,
        override val originLabel: String = "Extracted Frame",
    ) : ImageEditorSource {
        override val canOverwrite: Boolean get() = false
    }
}

data class ImageEditorUiState(
    val source: ImageEditorSource? = null,
    val originalWidth: Int = 0,
    val originalHeight: Int = 0,
    val outputWidth: Int = 0,
    val outputHeight: Int = 0,
    val recipe: ImageEditRecipe = ImageEditRecipe(),
    val undoStack: List<ImageEditRecipe> = emptyList(),
    val redoStack: List<ImageEditRecipe> = emptyList(),
    val activeTab: EditorToolTab = EditorToolTab.ADJUST,
    val activeMarkupTool: MarkupTool = MarkupTool.PEN,
    val activeMarkupColorArgb: Int = 0xFFEF5350.toInt(),
    val activeStrokeWidthFraction: Float = 0.014f,
    val exportFormat: ImageExportFormat = ImageExportFormat.PNG,
    val exportQuality: Int = 92,
    val exportResize: ExportResizePreset = ExportResizePreset.ORIGINAL,
    val showHistogram: Boolean = false,
    val compareOriginal: Boolean = false,
    val isLoadingSource: Boolean = false,
    val isProcessingPreview: Boolean = false,
    val isSaving: Boolean = false,
    val errorMessage: String? = null,
    val histogram: ImageHistogram? = null,
    val cacheBustToken: Long = 0L,
    val hasSavedRecipe: Boolean = false,
    val recipeSavedAtEpochMs: Long? = null,
) {
    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()
    val isDirty: Boolean get() = source != null && !recipe.isPristine
}

fun isEditableImageFile(mimeType: String, name: String): Boolean {
    val lowerMime = mimeType.lowercase()
    if (lowerMime.startsWith("image/") && !lowerMime.contains("svg")) return true
    val lowerName = name.lowercase()
    return lowerName.endsWith(".jpg") ||
        lowerName.endsWith(".jpeg") ||
        lowerName.endsWith(".png") ||
        lowerName.endsWith(".webp") ||
        lowerName.endsWith(".bmp")
}
