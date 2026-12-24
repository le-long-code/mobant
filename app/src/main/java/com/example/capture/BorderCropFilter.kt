package com.example.capture

import android.graphics.Bitmap
import kotlin.math.ceil

/**
 * Pixel crop bounds in half-open coordinates `[left, right) x [top, bottom)`.
 */
data class ContentBounds(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
    val recursionPasses: Int = 0,
) {
    val width: Int get() = (right - left).coerceAtLeast(0)
    val height: Int get() = (bottom - top).coerceAtLeast(0)

    fun isFullImage(imageWidth: Int, imageHeight: Int): Boolean =
        left == 0 && top == 0 && right == imageWidth && bottom == imageHeight
}

/**
 * Tuning parameters for [BorderCropFilter].
 */
data class BorderCropConfig(
    /** Pixels with luminance <= this (and low channel values) count as near-black border. */
    val blackLumaThreshold: Int = 18,
    /** Pixels with luminance >= this (and high channel values) count as near-white border. */
    val whiteLumaThreshold: Int = 237,
    /** Minimum fraction of a row/column that must be near-black or near-white to trim it. */
    val uniformRatio: Float = 0.985f,
    /** Maximum recursive peel passes (handles alternating white/black nested borders). */
    val maxRecursionDepth: Int = 12,
    /** Safety floor: never crop below this dimension in pixels. */
    val minRemainingPx: Int = 16,
    /** Safety floor: never keep less than this fraction of the original image area. */
    val minRetainedAreaFraction: Float = 0.05f,
)

/**
 * Recursively detects and trims uniform white or black outer borders from screenshots
 * and captured frames (including nested white-around-black or black-around-white frames).
 */
object BorderCropFilter {

    private const val TRANSPARENT_ALPHA_THRESHOLD = 16

    /**
     * Pure-Kotlin border detector operating on ARGB packed pixels.
     * Returns `null` if the image is invalid, entirely uniform, or no borders are detected.
     */
    fun findContentBounds(
        pixels: IntArray,
        width: Int,
        height: Int,
        config: BorderCropConfig = BorderCropConfig(),
    ): ContentBounds? {
        if (width <= 0 || height <= 0) return null
        if (pixels.size < width * height) return null

        val minDim = config.minRemainingPx.coerceAtLeast(2)
        if (width <= minDim || height <= minDim) return null

        val initialArea = (width.toLong() * height.toLong()).coerceAtLeast(1L)
        val minArea = (initialArea * config.minRetainedAreaFraction.coerceIn(0.01f, 0.95f)).toLong()

        val result = peelRecursively(
            pixels = pixels,
            stride = width,
            left = 0,
            top = 0,
            right = width,
            bottom = height,
            pass = 0,
            minDim = minDim,
            minArea = minArea,
            config = config,
        ) ?: return null

        if (result.isFullImage(width, height)) return null
        if (result.width < minDim || result.height < minDim) return null
        if (result.width.toLong() * result.height.toLong() < minArea) return null
        return result
    }

    /**
     * Crops uniform white/black borders from [source] recursively.
     * Returns a newly allocated cropped [Bitmap] when borders are trimmed, or `null` if no
     * borders were removed (caller retains ownership of [source] in both cases).
     */
    fun cropBordersOrNull(
        source: Bitmap,
        config: BorderCropConfig = BorderCropConfig(),
    ): Bitmap? {
        val w = source.width
        val h = source.height
        val minDim = config.minRemainingPx.coerceAtLeast(2)
        if (w <= minDim || h <= minDim) return null

        val pixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)
        val bounds = findContentBounds(pixels, w, h, config) ?: return null

        return runCatching {
            Bitmap.createBitmap(source, bounds.left, bounds.top, bounds.width, bounds.height)
        }.getOrNull()
    }

    /**
     * Remaps a normalized rectangle from the original `[imageWidth x imageHeight]` frame
     * into the cropped `[bounds]` frame. Returns `null` if the region was fully trimmed away.
     */
    fun remapNormalizedRect(
        rect: com.example.ui.tutorials.NormalizedFocusRect,
        bounds: ContentBounds,
        imageWidth: Int,
        imageHeight: Int,
        minNormalizedSide: Float = 0.04f,
    ): com.example.ui.tutorials.NormalizedFocusRect? {
        if (imageWidth <= 0 || imageHeight <= 0 || bounds.width <= 0 || bounds.height <= 0) return null
        val origLeft = rect.x * imageWidth
        val origTop = rect.y * imageHeight
        val origRight = rect.right * imageWidth
        val origBottom = rect.bottom * imageHeight

        val interLeft = maxOf(origLeft, bounds.left.toFloat())
        val interTop = maxOf(origTop, bounds.top.toFloat())
        val interRight = minOf(origRight, bounds.right.toFloat())
        val interBottom = minOf(origBottom, bounds.bottom.toFloat())

        if (interRight <= interLeft || interBottom <= interTop) return null

        val newW = (interRight - interLeft) / bounds.width.toFloat()
        val newH = (interBottom - interTop) / bounds.height.toFloat()
        if (newW < minNormalizedSide || newH < minNormalizedSide) return null

        val newX = (interLeft - bounds.left) / bounds.width.toFloat()
        val newY = (interTop - bounds.top) / bounds.height.toFloat()
        return com.example.ui.tutorials.NormalizedFocusRect(newX, newY, newW, newH).clamped(minSize = minNormalizedSide)
    }

    private tailrec fun peelRecursively(
        pixels: IntArray,
        stride: Int,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
        pass: Int,
        minDim: Int,
        minArea: Long,
        config: BorderCropConfig,
    ): ContentBounds? {
        if (pass >= config.maxRecursionDepth.coerceAtLeast(1)) {
            return ContentBounds(left, top, right, bottom, recursionPasses = pass)
        }

        var nextLeft = left
        var nextTop = top
        var nextRight = right
        var nextBottom = bottom

        // Trim contiguous uniform black or white rows from the top edge.
        while (nextBottom - nextTop > minDim &&
            isUniformBorderRow(pixels, stride, nextTop, nextLeft, nextRight, config)
        ) {
            nextTop++
        }

        // Trim contiguous uniform black or white rows from the bottom edge.
        while (nextBottom - nextTop > minDim &&
            isUniformBorderRow(pixels, stride, nextBottom - 1, nextLeft, nextRight, config)
        ) {
            nextBottom--
        }

        if (nextBottom - nextTop <= minDim &&
            (nextTop until nextBottom).all { row ->
                isUniformBorderRow(pixels, stride, row, nextLeft, nextRight, config)
            }
        ) {
            return null
        }

        // Trim contiguous uniform black or white columns from the left edge.
        while (nextRight - nextLeft > minDim &&
            isUniformBorderCol(pixels, stride, nextLeft, nextTop, nextBottom, config)
        ) {
            nextLeft++
        }

        // Trim contiguous uniform black or white columns from the right edge.
        while (nextRight - nextLeft > minDim &&
            isUniformBorderCol(pixels, stride, nextRight - 1, nextTop, nextBottom, config)
        ) {
            nextRight--
        }

        if (nextRight - nextLeft <= minDim &&
            (nextLeft until nextRight).all { col ->
                isUniformBorderCol(pixels, stride, col, nextTop, nextBottom, config)
            }
        ) {
            return null
        }

        val madeProgress = nextLeft != left ||
            nextTop != top ||
            nextRight != right ||
            nextBottom != bottom

        if (!madeProgress) {
            return ContentBounds(left, top, right, bottom, recursionPasses = pass)
        }

        val newWidth = nextRight - nextLeft
        val newHeight = nextBottom - nextTop
        if (newWidth < minDim || newHeight < minDim || newWidth.toLong() * newHeight.toLong() < minArea) {
            // Roll back if peeling collapsed the frame (e.g., blank white/black slide).
            return null
        }

        // Recurse because trimming one pair of edges may expose new uniform white/black inner borders.
        return peelRecursively(
            pixels = pixels,
            stride = stride,
            left = nextLeft,
            top = nextTop,
            right = nextRight,
            bottom = nextBottom,
            pass = pass + 1,
            minDim = minDim,
            minArea = minArea,
            config = config,
        )
    }

    private fun isUniformBorderRow(
        pixels: IntArray,
        stride: Int,
        row: Int,
        left: Int,
        right: Int,
        config: BorderCropConfig,
    ): Boolean {
        val len = right - left
        if (len <= 0) return false
        val required = ceil(len * config.uniformRatio.coerceIn(0.8f, 1f)).toInt()
        val maxAllowedOther = len - required
        val rowOffset = row * stride

        var blackCount = 0
        var whiteCount = 0
        var otherCount = 0

        for (x in left until right) {
            when (classifyBorderPixel(pixels[rowOffset + x], config)) {
                BORDER_BLACK -> blackCount++
                BORDER_WHITE -> whiteCount++
                else -> {
                    otherCount++
                    if (otherCount > maxAllowedOther) return false
                }
            }
            // Also reject mixed black+white rows (e.g., UI stripes or chessboards).
            val minDominant = if (blackCount >= whiteCount) whiteCount else blackCount
            if (otherCount + minDominant > maxAllowedOther) return false
        }

        return blackCount >= required || whiteCount >= required
    }

    private fun isUniformBorderCol(
        pixels: IntArray,
        stride: Int,
        col: Int,
        top: Int,
        bottom: Int,
        config: BorderCropConfig,
    ): Boolean {
        val len = bottom - top
        if (len <= 0) return false
        val required = ceil(len * config.uniformRatio.coerceIn(0.8f, 1f)).toInt()
        val maxAllowedOther = len - required

        var blackCount = 0
        var whiteCount = 0
        var otherCount = 0

        for (y in top until bottom) {
            when (classifyBorderPixel(pixels[y * stride + col], config)) {
                BORDER_BLACK -> blackCount++
                BORDER_WHITE -> whiteCount++
                else -> {
                    otherCount++
                    if (otherCount > maxAllowedOther) return false
                }
            }
            val minDominant = if (blackCount >= whiteCount) whiteCount else blackCount
            if (otherCount + minDominant > maxAllowedOther) return false
        }

        return blackCount >= required || whiteCount >= required
    }

    private const val BORDER_OTHER = 0
    private const val BORDER_BLACK = 1
    private const val BORDER_WHITE = 2

    private fun classifyBorderPixel(argb: Int, config: BorderCropConfig): Int {
        val a = (argb ushr 24) and 0xFF
        if (a < TRANSPARENT_ALPHA_THRESHOLD) return BORDER_OTHER
        val r = (argb ushr 16) and 0xFF
        val g = (argb ushr 8) and 0xFF
        val b = argb and 0xFF
        val luma = (299 * r + 587 * g + 114 * b) / 1000
        return when {
            luma <= config.blackLumaThreshold && maxOf(r, g, b) <= config.blackLumaThreshold + 12 -> BORDER_BLACK
            luma >= config.whiteLumaThreshold && minOf(r, g, b) >= config.whiteLumaThreshold - 12 -> BORDER_WHITE
            else -> BORDER_OTHER
        }
    }
}
