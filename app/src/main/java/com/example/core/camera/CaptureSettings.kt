package com.example.core.camera

import android.graphics.Bitmap
import android.util.Size
import androidx.camera.core.AspectRatio
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import com.example.capture.PerceptualFrameHasher

enum class StreamAspectRatio(
    val label: String,
    val cameraXRatio: Int,
) {
    RATIO_16_9("16:9", AspectRatio.RATIO_16_9),
    RATIO_4_3("4:3", AspectRatio.RATIO_4_3),
}

enum class StreamResolutionPreset(
    val label: String,
    val shortLabel: String,
    val longEdgePx: Int?,
) {
    AUTO("Auto (Best)", "Auto", null),
    SD_480P("480p SD", "480p", 854),
    HD_720P("720p HD", "720p", 1280),
    FHD_1080P("1080p FHD", "1080p", 1920);

    fun targetSizeFor(aspectRatio: StreamAspectRatio): Size? {
        val longEdge = longEdgePx ?: return null
        return when (this) {
            AUTO -> null
            SD_480P -> if (aspectRatio == StreamAspectRatio.RATIO_16_9) Size(854, 480) else Size(640, 480)
            HD_720P -> if (aspectRatio == StreamAspectRatio.RATIO_16_9) Size(1280, 720) else Size(960, 720)
            FHD_1080P -> if (aspectRatio == StreamAspectRatio.RATIO_16_9) Size(1920, 1080) else Size(1440, 1080)
            else -> Size(longEdge, (longEdge * 9) / 16)
        }
    }

    fun toResolutionSelector(aspectRatio: StreamAspectRatio): ResolutionSelector {
        val builder = ResolutionSelector.Builder()
            .setAspectRatioStrategy(
                AspectRatioStrategy(
                    aspectRatio.cameraXRatio,
                    AspectRatioStrategy.FALLBACK_RULE_AUTO,
                ),
            )
        targetSizeFor(aspectRatio)?.let { target ->
            builder.setResolutionStrategy(
                ResolutionStrategy(
                    target,
                    ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER,
                ),
            )
        }
        return builder.build()
    }
}

enum class VideoQualityOption(
    val label: String,
    val quality: Quality,
) {
    SD("480p SD", Quality.SD),
    HD("720p HD", Quality.HD),
    FHD("1080p FHD", Quality.FHD),
    UHD("4K UHD", Quality.UHD);

    fun toQualitySelector(): QualitySelector = QualitySelector.from(
        quality,
        FallbackStrategy.lowerQualityOrHigherThan(quality),
    )

    companion object {
        fun fromStored(raw: String?): VideoQualityOption =
            entries.firstOrNull { it.name == raw } ?: FHD
    }
}

enum class FrameSensitivity(
    val label: String,
    val description: String,
    val dHashThreshold: Int,
    val cellRatioThreshold: Double,
    val meanLumaThreshold: Double,
) {
    HIGH(
        label = "High",
        description = "Catches small UI or text updates",
        dHashThreshold = PerceptualFrameHasher.DEFAULT_DHASH_THRESHOLD,
        cellRatioThreshold = PerceptualFrameHasher.DEFAULT_CELL_RATIO_THRESHOLD,
        meanLumaThreshold = PerceptualFrameHasher.DEFAULT_MEAN_LUMA_THRESHOLD,
    ),
    BALANCED(
        label = "Balanced",
        description = "Tuned for handheld camera streams",
        dHashThreshold = PerceptualFrameHasher.CAMERA_DHASH_THRESHOLD,
        cellRatioThreshold = PerceptualFrameHasher.CAMERA_CELL_RATIO_THRESHOLD,
        meanLumaThreshold = PerceptualFrameHasher.CAMERA_MEAN_LUMA_THRESHOLD,
    ),
    LOW(
        label = "Low",
        description = "Only major page or scene changes",
        dHashThreshold = 13,
        cellRatioThreshold = 0.22,
        meanLumaThreshold = 20.0,
    );

    companion object {
        fun fromStored(raw: String?): FrameSensitivity =
            entries.firstOrNull { it.name == raw } ?: BALANCED
    }
}

enum class FrameOutputFormat(
    val label: String,
    val extension: String,
    val mimeType: String,
    val compressFormat: Bitmap.CompressFormat,
    val quality: Int,
) {
    PNG(
        label = "PNG Lossless",
        extension = "png",
        mimeType = "image/png",
        compressFormat = Bitmap.CompressFormat.PNG,
        quality = 100,
    ),
    JPEG_92(
        label = "JPEG 92%",
        extension = "jpg",
        mimeType = "image/jpeg",
        compressFormat = Bitmap.CompressFormat.JPEG,
        quality = 92,
    ),
    JPEG_80(
        label = "JPEG 80%",
        extension = "jpg",
        mimeType = "image/jpeg",
        compressFormat = Bitmap.CompressFormat.JPEG,
        quality = 80,
    );

    companion object {
        fun fromStored(raw: String?): FrameOutputFormat =
            entries.firstOrNull { it.name == raw } ?: PNG
    }
}

enum class VideoMaxResolution(
    val label: String,
    val maxDimensionPx: Int,
) {
    P720("720p", 1280),
    P1080("1080p", 1920),
    ORIGINAL("Original", 0);

    companion object {
        fun fromStored(raw: String?): VideoMaxResolution =
            entries.firstOrNull { it.name == raw } ?: P1080
    }
}

data class CameraStreamSettings(
    val resolution: StreamResolutionPreset = StreamResolutionPreset.HD_720P,
    val aspectRatio: StreamAspectRatio = StreamAspectRatio.RATIO_16_9,
    val sensitivity: FrameSensitivity = FrameSensitivity.BALANCED,
    val outputFormat: FrameOutputFormat = FrameOutputFormat.PNG,
    val mirrorFrontCamera: Boolean = true,
) {
    val summaryLabel: String
        get() = "${resolution.shortLabel} • ${aspectRatio.label} • ${outputFormat.extension.uppercase()}"
}

data class VideoExtractorSettings(
    val maxResolution: VideoMaxResolution = VideoMaxResolution.P1080,
    val outputFormat: FrameOutputFormat = FrameOutputFormat.PNG,
    val sensitivity: FrameSensitivity = FrameSensitivity.BALANCED,
    val intervalMs: Long = 2_000L,
    val maxFrames: Int = 30,
) {
    val summaryLabel: String
        get() = "${maxResolution.label} • ${outputFormat.extension.uppercase()} • max $maxFrames"
}
