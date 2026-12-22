package com.example.data.export

enum class RepoAssetEncoding(
    val label: String,
    val shortLabel: String,
    val description: String,
    val usesPatches: Boolean,
) {
    FULL_PNG(
        label = "Full PNG",
        shortLabel = "PNG",
        description = "Baseline lossless PNG copy per step (maximum compatibility)",
        usesPatches = false,
    ),
    FULL_WEBP_LOSSLESS(
        label = "Lossless WebP",
        shortLabel = "WebP",
        description = "Full lossless WebP per step (PNG fallback on API < 30)",
        usesPatches = false,
    ),
    DIRTY_RECT_PATCH(
        label = "Dirty-Rect Patch",
        shortLabel = "Dirty-Rect",
        description = "Single changed bounding-box crop over star keyframes",
        usesPatches = true,
    ),
    ALPHA_MASKED_PATCH(
        label = "Alpha Patch",
        shortLabel = "Alpha Patch",
        description = "Sparse alpha-masked diff over star keyframes (best for UI)",
        usesPatches = true,
    ),
}

enum class StepAssetEncoding {
    FULL,
    DIRTY_RECT,
    ALPHA_PATCH,
}

enum class PatchStepRole(val label: String) {
    KEYFRAME("Keyframe"),
    PATCH("Patch"),
    FALLBACK_DIM("Resize Fallback"),
    FALLBACK_GATE("Size-Gate Fallback"),
    FALLBACK_NOISE("High-Diff Fallback"),
    FALLBACK_ALPHA_COLLISION("Alpha Fallback"),
}

data class DecodedPixelFrame(
    val width: Int,
    val height: Int,
    val pixels: IntArray,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is DecodedPixelFrame) return false
        return width == other.width && height == other.height && pixels.contentEquals(other.pixels)
    }

    override fun hashCode(): Int {
        var result = width
        result = 31 * result + height
        result = 31 * result + pixels.contentHashCode()
        return result
    }
}

data class PatchBoundingBox(
    val x: Int,
    val y: Int,
    val width: Int,
    val height: Int,
    val dirtyPixelCount: Int,
    val totalPixelCount: Int,
    val hasTransparentBlackCollision: Boolean,
) {
    val dirtyPixelRatio: Float
        get() = if (totalPixelCount > 0) dirtyPixelCount.toFloat() / totalPixelCount.toFloat() else 0f

    val bboxAreaRatio: Float
        get() = if (totalPixelCount > 0) (width.toLong() * height.toLong()).toFloat() / totalPixelCount.toFloat() else 0f
}

data class EncodedCodecBytes(
    val bytes: ByteArray,
    val mimeType: String,
    val extension: String,
    val codecLabel: String,
)

data class PatchEncodeResult(
    val entryBytes: ByteArray,
    val mimeType: String,
    val extension: String,
    val codecLabel: String,
    val stepEncoding: StepAssetEncoding,
    val role: PatchStepRole,
    val baseStepUid: String? = null,
    val patchX: Int? = null,
    val patchY: Int? = null,
    val patchW: Int? = null,
    val patchH: Int? = null,
    val pixelWidth: Int,
    val pixelHeight: Int,
    val pixelSha256: String,
    val dirtyPixelRatio: Float = 1f,
    val bboxAreaRatio: Float = 1f,
    val fullEncodedBytes: Int,
    val patchCandidateBytes: Int? = null,
) {
    val storedBytes: Int get() = entryBytes.size
}
