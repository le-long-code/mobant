package com.example.data.image

import android.graphics.Bitmap
import android.os.Build

enum class EditorLayerType(val label: String) {
    IMAGE("Image"),
    SOLID_COLOR("Color"),
    GRADIENT("Gradient"),
    TEXT("Text"),
    MARKUP("Markup"),
}

enum class LayerBlendMode(val label: String) {
    NORMAL("Normal"),
    MULTIPLY("Multiply"),
    SCREEN("Screen"),
    OVERLAY("Overlay"),
    DARKEN("Darken"),
    LIGHTEN("Lighten"),
    SOFT_LIGHT("Soft Light"),
}

enum class CutoutToolMode(val label: String) {
    AUTO("Auto Subject"),
    KEEP("Keep Brush"),
    ERASE("Erase Brush"),
    WAND("Color Wand"),
}

enum class CutoutBackdropPreview(val label: String) {
    CHECKER("Transparent"),
    WHITE("White"),
    DARK("Dark"),
    TEAL("Studio Teal"),
}

enum class CutoutEngineStatus {
    IDLE,
    DETECTING,
    READY,
    MODEL_PENDING,
    EMPTY,
    ERROR,
}

enum class CutoutExportMode(val label: String) {
    CUTOUT_ONLY("Cutout Only (Alpha)"),
    COMPOSITE("All Visible Layers"),
}

data class CutoutBrushConfig(
    val radiusFraction: Float = 0.045f,
    val hardness: Float = 0.65f,
) {
    fun clamped(): CutoutBrushConfig = copy(
        radiusFraction = radiusFraction.coerceIn(0.01f, 0.18f),
        hardness = hardness.coerceIn(0.1f, 1f),
    )
}

data class CutoutWandConfig(
    val tolerance: Float = 0.18f, // 0.02..0.75 color distance
    val contiguous: Boolean = true,
    val feather: Float = 0.08f,
) {
    fun clamped(): CutoutWandConfig = copy(
        tolerance = tolerance.coerceIn(0.02f, 0.75f),
        feather = feather.coerceIn(0f, 0.3f),
    )
}

data class CutoutRefineConfig(
    val threshold: Float = 0.55f,
    val feather: Float = 0.08f,
    val erodeIterations: Int = 0,
    val despeckle: Boolean = true,
) {
    fun clamped(): CutoutRefineConfig = copy(
        threshold = threshold.coerceIn(0.25f, 0.90f),
        feather = feather.coerceIn(0f, 0.25f),
        erodeIterations = erodeIterations.coerceIn(0, 3),
    )
}

data class CutoutExportOptions(
    val mode: CutoutExportMode = CutoutExportMode.CUTOUT_ONLY,
    val format: ImageExportFormat = ImageExportFormat.PNG,
    val quality: Int = 95,
    val trimToBounds: Boolean = true,
    val paddingPx: Int = 8,
    val resizePreset: ExportResizePreset = ExportResizePreset.ORIGINAL,
    val matteColorArgb: Int = 0xFFFFFFFF.toInt(), // Used only when format == JPEG
) {
    val effectiveFormat: ImageExportFormat
        get() = format
}

data class CutoutSubjectCandidate(
    val rawIndex: Int,
    val label: String,
    val areaFraction: Float,
    val meanConfidence: Float,
    val selected: Boolean,
)

data class EditorLayer(
    val id: String,
    val name: String,
    val type: EditorLayerType,
    val visible: Boolean = true,
    val locked: Boolean = false,
    val opacity: Float = 1f,
    val blendMode: LayerBlendMode = LayerBlendMode.NORMAL,
    // Spatial transform (applied to IMAGE / TEXT overlays)
    val offsetX: Float = 0f,
    val offsetY: Float = 0f,
    val scale: Float = 1f,
    val rotationDegrees: Float = 0f,
    val flipHorizontal: Boolean = false,
    // Cutout mask metadata (relative path inside filesDir/editor_cutouts)
    val maskRelativePath: String? = null,
    val maskInverted: Boolean = false,
    val maskEnabled: Boolean = true,
    // Content fields depending on type
    val isBaseImage: Boolean = false,
    val sourceRelativePath: String? = null,
    val solidColorArgb: Int = 0xFFFFFFFF.toInt(),
    val gradientEndColorArgb: Int = 0xFF0E141B.toInt(),
    val gradientAngleDeg: Float = 135f,
    val textContent: String = "",
    val textColorArgb: Int = 0xFFFFFFFF.toInt(),
    val textSizeFraction: Float = 0.068f,
    val textWithBackground: Boolean = true,
) {
    val hasCutoutMask: Boolean
        get() = !maskRelativePath.isNullOrBlank() && maskEnabled

    val hasAnyTransform: Boolean
        get() = offsetX != 0f || offsetY != 0f || scale != 1f || rotationDegrees != 0f || flipHorizontal
}

fun supportsAlphaExport(format: ImageExportFormat): Boolean = when (format) {
    ImageExportFormat.PNG -> true
    ImageExportFormat.WEBP -> true
    ImageExportFormat.JPEG -> false
}

fun imageFormatLosslessWebpOrFallback(format: ImageExportFormat): Bitmap.CompressFormat = when (format) {
    ImageExportFormat.PNG -> Bitmap.CompressFormat.PNG
    ImageExportFormat.JPEG -> Bitmap.CompressFormat.JPEG
    ImageExportFormat.WEBP -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        Bitmap.CompressFormat.WEBP_LOSSLESS
    } else {
        @Suppress("DEPRECATION")
        Bitmap.CompressFormat.WEBP
    }
}
