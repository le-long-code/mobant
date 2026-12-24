package com.example.capture

import android.graphics.Bitmap
import kotlin.math.abs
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
    /** Per-channel RGB tolerance for near-identical pixels (handles JPEG noise and neutral grays). */
    val rgbTolerance: Int = 22,
    /** Pixels with RGB chroma (`max - min`) <= this are treated as neutral (white, black, gray). */
    val neutralChromaThreshold: Int = 28,
    /** Maximum circular hue difference (degrees, `0..180`) for chromatic nearly-constant-hue borders. */
    val maxHueDiffDegrees: Float = 14f,
    /** Maximum HSV saturation difference (`0..1`) relative to the edge's dominant reference color. */
    val maxSatDiff: Float = 0.28f,
    /** Maximum HSV value/brightness difference (`0..1`) relative to the edge's dominant reference color. */
    val maxValDiff: Float = 0.26f,
    /** Minimum fraction of a row/column that must match the dominant hue/tone to trim it. */
    val uniformRatio: Float = 0.96f,
    /** Maximum recursive peel passes (handles nested borders of different colors or hues). */
    val maxRecursionDepth: Int = 12,
    /** Safety floor: never crop below this dimension in pixels. */
    val minRemainingPx: Int = 16,
    /** Safety floor: never keep less than this fraction of the original image area. */
    val minRetainedAreaFraction: Float = 0.05f,
)

/**
 * Recursively detects and trims uniform or nearly-constant-hue outer borders from
 * screenshots and captured frames (white, black, gray, tinted surfaces, and colored frames,
 * including nested borders of different colors).
 */
object BorderCropFilter {

    private const val TRANSPARENT_ALPHA_THRESHOLD = 16
    private const val MAX_EDGE_SAMPLES = 32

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
        val sampleBuf = IntArray(MAX_EDGE_SAMPLES)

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
            sampleBuf = sampleBuf,
            config = config,
        ) ?: return null

        if (result.isFullImage(width, height)) return null
        if (result.width < minDim || result.height < minDim) return null
        if (result.width.toLong() * result.height.toLong() < minArea) return null
        return result
    }

    /**
     * Crops uniform or nearly-constant-hue borders from [source] recursively.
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
        sampleBuf: IntArray,
        config: BorderCropConfig,
    ): ContentBounds? {
        if (pass >= config.maxRecursionDepth.coerceAtLeast(1)) {
            return ContentBounds(left, top, right, bottom, recursionPasses = pass)
        }

        // Stop before peeling into a solid/constant-hue core (e.g., uniform card or blank slide).
        if (isUniformRegion(pixels, stride, left, top, right, bottom, config)) {
            return ContentBounds(left, top, right, bottom, recursionPasses = pass)
        }

        var nextLeft = left
        var nextTop = top
        var nextRight = right
        var nextBottom = bottom

        // Trim contiguous rows matching the top edge's dominant hue/tone.
        val topRef = if (nextBottom - nextTop > minDim) {
            pickRowReference(pixels, stride, nextTop, nextLeft, nextRight, sampleBuf, config)
        } else {
            null
        }
        if (topRef != null) {
            while (nextBottom - nextTop > minDim &&
                rowMatchesRef(pixels, stride, nextTop, nextLeft, nextRight, topRef, config)
            ) {
                nextTop++
            }
        }

        // Trim contiguous rows matching the bottom edge's dominant hue/tone.
        val bottomRef = if (nextBottom - nextTop > minDim) {
            pickRowReference(pixels, stride, nextBottom - 1, nextLeft, nextRight, sampleBuf, config)
        } else {
            null
        }
        if (bottomRef != null) {
            while (nextBottom - nextTop > minDim &&
                rowMatchesRef(pixels, stride, nextBottom - 1, nextLeft, nextRight, bottomRef, config)
            ) {
                nextBottom--
            }
        }

        if (nextBottom - nextTop <= minDim &&
            isUniformRegion(pixels, stride, nextLeft, nextTop, nextRight, nextBottom, config)
        ) {
            return null
        }

        // If top/bottom trimming already revealed a uniform core, stop before collapsing it horizontally.
        if (isUniformRegion(pixels, stride, nextLeft, nextTop, nextRight, nextBottom, config)) {
            return ContentBounds(nextLeft, nextTop, nextRight, nextBottom, recursionPasses = pass + 1)
        }

        // Trim contiguous columns matching the left edge's dominant hue/tone.
        val leftRef = if (nextRight - nextLeft > minDim) {
            pickColReference(pixels, stride, nextLeft, nextTop, nextBottom, sampleBuf, config)
        } else {
            null
        }
        if (leftRef != null) {
            while (nextRight - nextLeft > minDim &&
                colMatchesRef(pixels, stride, nextLeft, nextTop, nextBottom, leftRef, config)
            ) {
                nextLeft++
            }
        }

        // Trim contiguous columns matching the right edge's dominant hue/tone.
        val rightRef = if (nextRight - nextLeft > minDim) {
            pickColReference(pixels, stride, nextRight - 1, nextTop, nextBottom, sampleBuf, config)
        } else {
            null
        }
        if (rightRef != null) {
            while (nextRight - nextLeft > minDim &&
                colMatchesRef(pixels, stride, nextRight - 1, nextTop, nextBottom, rightRef, config)
            ) {
                nextRight--
            }
        }

        if (nextRight - nextLeft <= minDim &&
            isUniformRegion(pixels, stride, nextLeft, nextTop, nextRight, nextBottom, config)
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
            // Roll back if peeling collapsed the frame (e.g., solid-color blank slide).
            return null
        }

        // Recurse because trimming one pair of edges may expose nested borders of another hue/color.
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
            sampleBuf = sampleBuf,
            config = config,
        )
    }

    private fun isUniformRegion(
        pixels: IntArray,
        stride: Int,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
        config: BorderCropConfig,
    ): Boolean {
        val w = right - left
        val h = bottom - top
        if (w <= 0 || h <= 0) return true

        val refColor = pixels[((top + bottom) / 2) * stride + (left + right) / 2]
        if (((refColor ushr 24) and 0xFF) < TRANSPARENT_ALPHA_THRESHOLD) return false

        val refR = (refColor ushr 16) and 0xFF
        val refG = (refColor ushr 8) and 0xFF
        val refB = refColor and 0xFF
        val refMax = maxOf(refR, refG, refB)
        val refMin = minOf(refR, refG, refB)
        val refChroma = refMax - refMin
        val refIsChromatic = refChroma > config.neutralChromaThreshold
        val refHue = if (refIsChromatic) computeHueDegrees(refR, refG, refB, refMax, refChroma) else 0f
        val refSat = if (refMax == 0) 0f else refChroma.toFloat() / refMax.toFloat()
        val refVal = refMax.toFloat() / 255f

        // Fast reject on a coarse grid before scanning the full interior.
        val stepX = (w / 10).coerceAtLeast(1)
        val stepY = (h / 10).coerceAtLeast(1)
        var y = top
        while (y < bottom) {
            val rowOffset = y * stride
            var x = left
            while (x < right) {
                if (!matchesReference(
                        argb = pixels[rowOffset + x],
                        refR = refR,
                        refG = refG,
                        refB = refB,
                        refIsChromatic = refIsChromatic,
                        refHue = refHue,
                        refSat = refSat,
                        refVal = refVal,
                        config = config,
                    )
                ) {
                    return false
                }
                x += stepX
            }
            y += stepY
        }

        // Confirm every pixel in the remaining rectangle matches so thin edges/text are never missed.
        for (ry in top until bottom) {
            val rowOffset = ry * stride
            for (rx in left until right) {
                if (!matchesReference(
                        argb = pixels[rowOffset + rx],
                        refR = refR,
                        refG = refG,
                        refB = refB,
                        refIsChromatic = refIsChromatic,
                        refHue = refHue,
                        refSat = refSat,
                        refVal = refVal,
                        config = config,
                    )
                ) {
                    return false
                }
            }
        }
        return true
    }

    private fun pickRowReference(
        pixels: IntArray,
        stride: Int,
        row: Int,
        left: Int,
        right: Int,
        sampleBuf: IntArray,
        config: BorderCropConfig,
    ): Int? {
        val len = right - left
        if (len <= 0) return null
        val sampleCount = collectRowSamples(pixels, row * stride, left, len, sampleBuf)
        val refColor = pickDominantSample(sampleBuf, sampleCount, config) ?: return null
        return if (rowMatchesRef(pixels, stride, row, left, right, refColor, config)) refColor else null
    }

    private fun pickColReference(
        pixels: IntArray,
        stride: Int,
        col: Int,
        top: Int,
        bottom: Int,
        sampleBuf: IntArray,
        config: BorderCropConfig,
    ): Int? {
        val len = bottom - top
        if (len <= 0) return null
        val sampleCount = collectColSamples(pixels, stride, col, top, len, sampleBuf)
        val refColor = pickDominantSample(sampleBuf, sampleCount, config) ?: return null
        return if (colMatchesRef(pixels, stride, col, top, bottom, refColor, config)) refColor else null
    }

    private fun rowMatchesRef(
        pixels: IntArray,
        stride: Int,
        row: Int,
        left: Int,
        right: Int,
        refColor: Int,
        config: BorderCropConfig,
    ): Boolean {
        val len = right - left
        if (len <= 0) return false
        val rowOffset = row * stride

        val refR = (refColor ushr 16) and 0xFF
        val refG = (refColor ushr 8) and 0xFF
        val refB = refColor and 0xFF
        val refMax = maxOf(refR, refG, refB)
        val refMin = minOf(refR, refG, refB)
        val refChroma = refMax - refMin
        val refIsChromatic = refChroma > config.neutralChromaThreshold
        val refHue = if (refIsChromatic) computeHueDegrees(refR, refG, refB, refMax, refChroma) else 0f
        val refSat = if (refMax == 0) 0f else refChroma.toFloat() / refMax.toFloat()
        val refVal = refMax.toFloat() / 255f

        val required = ceil(len * config.uniformRatio.coerceIn(0.75f, 1f)).toInt()
        val maxAllowedOther = len - required
        var otherCount = 0

        for (x in left until right) {
            if (!matchesReference(
                    argb = pixels[rowOffset + x],
                    refR = refR,
                    refG = refG,
                    refB = refB,
                    refIsChromatic = refIsChromatic,
                    refHue = refHue,
                    refSat = refSat,
                    refVal = refVal,
                    config = config,
                )
            ) {
                otherCount++
                if (otherCount > maxAllowedOther) return false
            }
        }
        return true
    }

    private fun colMatchesRef(
        pixels: IntArray,
        stride: Int,
        col: Int,
        top: Int,
        bottom: Int,
        refColor: Int,
        config: BorderCropConfig,
    ): Boolean {
        val len = bottom - top
        if (len <= 0) return false

        val refR = (refColor ushr 16) and 0xFF
        val refG = (refColor ushr 8) and 0xFF
        val refB = refColor and 0xFF
        val refMax = maxOf(refR, refG, refB)
        val refMin = minOf(refR, refG, refB)
        val refChroma = refMax - refMin
        val refIsChromatic = refChroma > config.neutralChromaThreshold
        val refHue = if (refIsChromatic) computeHueDegrees(refR, refG, refB, refMax, refChroma) else 0f
        val refSat = if (refMax == 0) 0f else refChroma.toFloat() / refMax.toFloat()
        val refVal = refMax.toFloat() / 255f

        val required = ceil(len * config.uniformRatio.coerceIn(0.75f, 1f)).toInt()
        val maxAllowedOther = len - required
        var otherCount = 0

        for (y in top until bottom) {
            if (!matchesReference(
                    argb = pixels[y * stride + col],
                    refR = refR,
                    refG = refG,
                    refB = refB,
                    refIsChromatic = refIsChromatic,
                    refHue = refHue,
                    refSat = refSat,
                    refVal = refVal,
                    config = config,
                )
            ) {
                otherCount++
                if (otherCount > maxAllowedOther) return false
            }
        }
        return true
    }

    private fun collectRowSamples(
        pixels: IntArray,
        rowOffset: Int,
        left: Int,
        len: Int,
        out: IntArray,
    ): Int {
        val count = minOf(len, out.size)
        if (count == 1) {
            out[0] = pixels[rowOffset + left]
            return 1
        }
        val last = len - 1
        val denom = count - 1
        for (i in 0 until count) {
            out[i] = pixels[rowOffset + left + (i * last) / denom]
        }
        return count
    }

    private fun collectColSamples(
        pixels: IntArray,
        stride: Int,
        col: Int,
        top: Int,
        len: Int,
        out: IntArray,
    ): Int {
        val count = minOf(len, out.size)
        if (count == 1) {
            out[0] = pixels[top * stride + col]
            return 1
        }
        val last = len - 1
        val denom = count - 1
        for (i in 0 until count) {
            out[i] = pixels[(top + (i * last) / denom) * stride + col]
        }
        return count
    }

    /**
     * Picks a dominant opaque sample color representing at least half of the sampled line.
     * Checks the middle sample first as a fast path for clean uniform borders.
     */
    private fun pickDominantSample(
        samples: IntArray,
        count: Int,
        config: BorderCropConfig,
    ): Int? {
        if (count <= 0) return null
        val majority = count / 2 + 1

        // Fast path: center sample wins immediately on uniform borders.
        val midIdx = count / 2
        val midColor = samples[midIdx]
        if (((midColor ushr 24) and 0xFF) >= TRANSPARENT_ALPHA_THRESHOLD) {
            if (countMatchingSamples(midColor, samples, count, config) >= majority) {
                return midColor
            }
        }

        // Check a few spread anchors (quarter/three-quarter/edges) to tolerate corner artifacts.
        var bestColor: Int? = null
        var bestCount = 0
        for (i in 0 until count step 2) {
            val candidate = samples[i]
            if (((candidate ushr 24) and 0xFF) < TRANSPARENT_ALPHA_THRESHOLD) continue
            val hits = countMatchingSamples(candidate, samples, count, config)
            if (hits >= majority) return candidate
            if (hits > bestCount) {
                bestCount = hits
                bestColor = candidate
            }
        }
        return if (bestCount >= majority) bestColor else null
    }

    private fun countMatchingSamples(
        refColor: Int,
        samples: IntArray,
        count: Int,
        config: BorderCropConfig,
    ): Int {
        val refR = (refColor ushr 16) and 0xFF
        val refG = (refColor ushr 8) and 0xFF
        val refB = refColor and 0xFF
        val refMax = maxOf(refR, refG, refB)
        val refMin = minOf(refR, refG, refB)
        val refChroma = refMax - refMin
        val refIsChromatic = refChroma > config.neutralChromaThreshold
        val refHue = if (refIsChromatic) computeHueDegrees(refR, refG, refB, refMax, refChroma) else 0f
        val refSat = if (refMax == 0) 0f else refChroma.toFloat() / refMax.toFloat()
        val refVal = refMax.toFloat() / 255f

        var hits = 0
        for (i in 0 until count) {
            if (matchesReference(
                    argb = samples[i],
                    refR = refR,
                    refG = refG,
                    refB = refB,
                    refIsChromatic = refIsChromatic,
                    refHue = refHue,
                    refSat = refSat,
                    refVal = refVal,
                    config = config,
                )
            ) {
                hits++
            }
        }
        return hits
    }

    private fun matchesReference(
        argb: Int,
        refR: Int,
        refG: Int,
        refB: Int,
        refIsChromatic: Boolean,
        refHue: Float,
        refSat: Float,
        refVal: Float,
        config: BorderCropConfig,
    ): Boolean {
        val a = (argb ushr 24) and 0xFF
        if (a < TRANSPARENT_ALPHA_THRESHOLD) return false

        val r = (argb ushr 16) and 0xFF
        val g = (argb ushr 8) and 0xFF
        val b = argb and 0xFF

        // Fast path: close in RGB (handles solid colors, JPEG noise, white/black/gray & tinted neutrals).
        val tol = config.rgbTolerance.coerceAtLeast(0)
        if (abs(r - refR) <= tol && abs(g - refG) <= tol && abs(b - refB) <= tol) {
            return true
        }

        // Nearly-constant-hue path for chromatic borders (tolerates gentle shading/gradients).
        if (!refIsChromatic) return false
        val pxMax = maxOf(r, g, b)
        val pxMin = minOf(r, g, b)
        val pxChroma = pxMax - pxMin
        if (pxChroma <= config.neutralChromaThreshold) return false

        val pxVal = pxMax.toFloat() / 255f
        if (abs(pxVal - refVal) > config.maxValDiff) return false

        val pxSat = if (pxMax == 0) 0f else pxChroma.toFloat() / pxMax.toFloat()
        if (abs(pxSat - refSat) > config.maxSatDiff) return false

        val pxHue = computeHueDegrees(r, g, b, pxMax, pxChroma)
        val rawDiff = abs(pxHue - refHue)
        val hueDiff = if (rawDiff > 180f) 360f - rawDiff else rawDiff
        return hueDiff <= config.maxHueDiffDegrees
    }

    private fun computeHueDegrees(r: Int, g: Int, b: Int, cMax: Int, delta: Int): Float {
        if (delta <= 0) return 0f
        val d = delta.toFloat()
        val raw = when (cMax) {
            r -> 60f * (((g - b).toFloat() / d) % 6f)
            g -> 60f * (((b - r).toFloat() / d) + 2f)
            else -> 60f * (((r - g).toFloat() / d) + 4f)
        }
        return if (raw < 0f) raw + 360f else raw
    }
}
