package com.example.capture

import android.graphics.Bitmap
import kotlin.math.abs
import kotlin.math.sqrt

data class PerceptualSignature(
    val dHash: Long,
    val lumaGrid: IntArray,
    val sourceWidth: Int,
    val sourceHeight: Int,
    val contentTopFraction: Float = 0f,
    val contentBottomFraction: Float = 1f,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is PerceptualSignature) return false
        return dHash == other.dHash &&
            sourceWidth == other.sourceWidth &&
            sourceHeight == other.sourceHeight &&
            contentTopFraction == other.contentTopFraction &&
            contentBottomFraction == other.contentBottomFraction &&
            lumaGrid.contentEquals(other.lumaGrid)
    }

    override fun hashCode(): Int {
        var result = dHash.hashCode()
        result = 31 * result + lumaGrid.contentHashCode()
        result = 31 * result + sourceWidth
        result = 31 * result + sourceHeight
        result = 31 * result + contentTopFraction.hashCode()
        result = 31 * result + contentBottomFraction.hashCode()
        return result
    }
}

data class FrameChangeResult(
    val hasChanged: Boolean,
    val hammingDistance: Int,
    val meanLumaDiff: Double,
    val changedCellRatio: Double,
)

data class ChangedRegion(
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
    val changedCellRatio: Double,
)

data class RevisitMatch(
    val matchedIndexFromNewest: Int,
    val comparison: FrameChangeResult,
)

/**
 * Bounded ring buffer of recently accepted perceptual signatures used to detect
 * A -> B -> A screen revisits without storing full bitmaps in memory.
 */
class RollingSignatureWindow(
    private val capacity: Int = PerceptualFrameHasher.DEFAULT_REVISIT_WINDOW,
) {
    private val items = ArrayDeque<PerceptualSignature>()

    val size: Int
        get() = items.size

    fun clear() {
        items.clear()
    }

    fun record(signature: PerceptualSignature) {
        if (capacity <= 0) return
        items.addLast(signature)
        while (items.size > capacity) {
            items.removeFirst()
        }
    }

    fun findMatch(
        candidate: PerceptualSignature,
        dHashThreshold: Int = PerceptualFrameHasher.DEFAULT_DHASH_THRESHOLD,
        cellRatioThreshold: Double = PerceptualFrameHasher.DEFAULT_CELL_RATIO_THRESHOLD,
        meanLumaThreshold: Double = PerceptualFrameHasher.DEFAULT_MEAN_LUMA_THRESHOLD,
    ): RevisitMatch? {
        for (i in items.indices.reversed()) {
            val prev = items[i]
            val result = PerceptualFrameHasher.compare(
                previous = prev,
                current = candidate,
                dHashThreshold = dHashThreshold,
                cellRatioThreshold = cellRatioThreshold,
                meanLumaThreshold = meanLumaThreshold,
            )
            if (!result.hasChanged) {
                val fromNewest = (items.size - 1) - i
                return RevisitMatch(matchedIndexFromNewest = fromNewest, comparison = result)
            }
        }
        return null
    }
}

object PerceptualFrameHasher {

    private const val GRID_SIZE = 16
    private const val DHASH_WIDTH = 9
    private const val DHASH_HEIGHT = 8

    const val DEFAULT_DHASH_THRESHOLD = 5
    const val DEFAULT_CELL_RATIO_THRESHOLD = 0.04
    const val DEFAULT_MEAN_LUMA_THRESHOLD = 6.0
    const val CELL_LUMA_DELTA_CUTOFF = 14

    // Relaxed thresholds for handheld camera video frames to ignore sensor grain & micro-jitter.
    const val CAMERA_DHASH_THRESHOLD = 8
    const val CAMERA_CELL_RATIO_THRESHOLD = 0.12
    const val CAMERA_MEAN_LUMA_THRESHOLD = 12.0

    // Smart capture masking & filtering defaults.
    const val SYSTEM_STATUS_BAR_FRACTION = 0.06f
    const val SYSTEM_NAV_BAR_FRACTION = 0.04f
    const val DEFAULT_REVISIT_WINDOW = 12
    const val BLANK_LUMA_STD_DEV_THRESHOLD = 5.5
    const val SETTLE_CELL_RATIO_THRESHOLD = 0.03
    const val SETTLE_MEAN_LUMA_THRESHOLD = 5.0
    const val SETTLE_DHASH_THRESHOLD = 4

    fun computeSignature(
        bitmap: Bitmap,
        ignoreSystemBars: Boolean = false,
    ): PerceptualSignature {
        val topFrac = if (ignoreSystemBars && bitmap.height >= 80) SYSTEM_STATUS_BAR_FRACTION else 0f
        val bottomFrac = if (ignoreSystemBars && bitmap.height >= 80) 1f - SYSTEM_NAV_BAR_FRACTION else 1f
        val cropTop = (bitmap.height * topFrac).toInt().coerceIn(0, (bitmap.height - 2).coerceAtLeast(0))
        val cropBottom = (bitmap.height * bottomFrac).toInt().coerceIn(cropTop + 2, bitmap.height)
        val cropHeight = (cropBottom - cropTop).coerceAtLeast(1)

        val workingBitmap = if (cropTop > 0 || cropBottom < bitmap.height) {
            Bitmap.createBitmap(bitmap, 0, cropTop, bitmap.width.coerceAtLeast(1), cropHeight)
        } else {
            bitmap
        }

        val gridBitmap = Bitmap.createScaledBitmap(workingBitmap, GRID_SIZE, GRID_SIZE, true)
        val gridPixels = IntArray(GRID_SIZE * GRID_SIZE)
        gridBitmap.getPixels(gridPixels, 0, GRID_SIZE, 0, 0, GRID_SIZE, GRID_SIZE)
        if (gridBitmap !== workingBitmap && gridBitmap !== bitmap) {
            gridBitmap.recycle()
        }

        val lumaGrid = IntArray(gridPixels.size) { idx -> rgbToLuma(gridPixels[idx]) }

        val dHashBitmap = Bitmap.createScaledBitmap(workingBitmap, DHASH_WIDTH, DHASH_HEIGHT, true)
        val dHashPixels = IntArray(DHASH_WIDTH * DHASH_HEIGHT)
        dHashBitmap.getPixels(dHashPixels, 0, DHASH_WIDTH, 0, 0, DHASH_WIDTH, DHASH_HEIGHT)
        if (dHashBitmap !== workingBitmap && dHashBitmap !== bitmap) {
            dHashBitmap.recycle()
        }

        if (workingBitmap !== bitmap && !workingBitmap.isRecycled) {
            workingBitmap.recycle()
        }

        var hash = 0L
        var bit = 0
        for (y in 0 until DHASH_HEIGHT) {
            val rowOffset = y * DHASH_WIDTH
            for (x in 0 until DHASH_HEIGHT) {
                val left = rgbToLuma(dHashPixels[rowOffset + x])
                val right = rgbToLuma(dHashPixels[rowOffset + x + 1])
                if (left > right) {
                    hash = hash or (1L shl bit)
                }
                bit++
            }
        }

        return PerceptualSignature(
            dHash = hash,
            lumaGrid = lumaGrid,
            sourceWidth = bitmap.width,
            sourceHeight = bitmap.height,
            contentTopFraction = cropTop.toFloat() / bitmap.height.coerceAtLeast(1),
            contentBottomFraction = cropBottom.toFloat() / bitmap.height.coerceAtLeast(1),
        )
    }

    fun compare(
        previous: PerceptualSignature?,
        current: PerceptualSignature,
        dHashThreshold: Int = DEFAULT_DHASH_THRESHOLD,
        cellRatioThreshold: Double = DEFAULT_CELL_RATIO_THRESHOLD,
        meanLumaThreshold: Double = DEFAULT_MEAN_LUMA_THRESHOLD,
    ): FrameChangeResult {
        if (previous == null) {
            return FrameChangeResult(
                hasChanged = true,
                hammingDistance = 64,
                meanLumaDiff = 255.0,
                changedCellRatio = 1.0,
            )
        }

        val hamming = java.lang.Long.bitCount(previous.dHash xor current.dHash)
        val dimensionsChanged =
            previous.sourceWidth != current.sourceWidth || previous.sourceHeight != current.sourceHeight

        val count = minOf(previous.lumaGrid.size, current.lumaGrid.size).coerceAtLeast(1)
        var totalDiff = 0L
        var changedCells = 0
        for (i in 0 until count) {
            val delta = abs(previous.lumaGrid[i] - current.lumaGrid[i])
            totalDiff += delta
            if (delta >= CELL_LUMA_DELTA_CUTOFF) {
                changedCells++
            }
        }

        val meanDiff = totalDiff.toDouble() / count
        val changedRatio = changedCells.toDouble() / count

        val changed = dimensionsChanged ||
            hamming >= dHashThreshold ||
            changedRatio >= cellRatioThreshold ||
            meanDiff >= meanLumaThreshold

        return FrameChangeResult(
            hasChanged = changed,
            hammingDistance = hamming,
            meanLumaDiff = meanDiff,
            changedCellRatio = changedRatio,
        )
    }

    /**
     * Returns true for near-solid black, white, or flat loading-screen frames
     * with minimal luminance variation across the 16x16 grid.
     */
    fun isBlankOrSolidFrame(
        signature: PerceptualSignature,
        stdDevThreshold: Double = BLANK_LUMA_STD_DEV_THRESHOLD,
    ): Boolean {
        val grid = signature.lumaGrid
        if (grid.isEmpty()) return true
        var sum = 0.0
        for (v in grid) sum += v
        val mean = sum / grid.size
        var sq = 0.0
        for (v in grid) {
            val d = v - mean
            sq += d * d
        }
        val stdDev = sqrt(sq / grid.size)
        return stdDev < stdDevThreshold
    }

    /**
     * Returns true when two consecutive raw frames have settled (not mid-scroll or mid-animation).
     */
    fun isStableTransition(
        previousRaw: PerceptualSignature?,
        currentRaw: PerceptualSignature,
    ): Boolean {
        if (previousRaw == null) return false
        val diff = compare(
            previous = previousRaw,
            current = currentRaw,
            dHashThreshold = SETTLE_DHASH_THRESHOLD,
            cellRatioThreshold = SETTLE_CELL_RATIO_THRESHOLD,
            meanLumaThreshold = SETTLE_MEAN_LUMA_THRESHOLD,
        )
        return !diff.hasChanged
    }

    /**
     * Computes a normalized bounding box enclosing the UI region that changed most
     * between [previous] and [current] on the 16x16 luma grid.
     * Returns null if nothing changed meaningfully or if almost the entire screen changed.
     */
    fun computeChangedRegion(
        previous: PerceptualSignature?,
        current: PerceptualSignature,
        cellDeltaCutoff: Int = CELL_LUMA_DELTA_CUTOFF + 4,
        maxAreaFraction: Float = 0.78f,
    ): ChangedRegion? {
        if (previous == null) return null
        if (previous.lumaGrid.size != GRID_SIZE * GRID_SIZE ||
            current.lumaGrid.size != GRID_SIZE * GRID_SIZE
        ) {
            return null
        }
        if (previous.sourceWidth != current.sourceWidth ||
            previous.sourceHeight != current.sourceHeight
        ) {
            return null
        }

        var minX = GRID_SIZE
        var minY = GRID_SIZE
        var maxX = -1
        var maxY = -1
        var changedCount = 0

        for (y in 0 until GRID_SIZE) {
            val rowOffset = y * GRID_SIZE
            for (x in 0 until GRID_SIZE) {
                val idx = rowOffset + x
                val delta = abs(previous.lumaGrid[idx] - current.lumaGrid[idx])
                if (delta >= cellDeltaCutoff) {
                    changedCount++
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }

        if (changedCount == 0 || maxX < minX || maxY < minY) return null

        val changedRatio = changedCount.toDouble() / (GRID_SIZE * GRID_SIZE)
        if (changedRatio < 0.004) return null

        val rawX = minX.toFloat() / GRID_SIZE
        val rawRight = (maxX + 1).toFloat() / GRID_SIZE
        val rawYGrid = minY.toFloat() / GRID_SIZE
        val rawBottomGrid = (maxY + 1).toFloat() / GRID_SIZE

        val contentSpan = (current.contentBottomFraction - current.contentTopFraction).coerceAtLeast(0.1f)
        val rawY = current.contentTopFraction + rawYGrid * contentSpan
        val rawBottom = current.contentTopFraction + rawBottomGrid * contentSpan

        // Add subtle padding so spotlight frame breathes nicely around changed UI elements.
        val padX = 0.025f
        val padY = 0.025f
        val x = (rawX - padX).coerceIn(0f, 0.90f)
        val y = (rawY - padY).coerceIn(0f, 0.90f)
        val right = (rawRight + padX).coerceIn(x + 0.10f, 1f)
        val bottom = (rawBottom + padY).coerceIn(y + 0.10f, 1f)
        val w = (right - x).coerceIn(0.10f, 1f - x)
        val h = (bottom - y).coerceIn(0.10f, 1f - y)

        // If the entire screen replaced (e.g., navigation to a completely new screen),
        // don't drop a giant unhelpful spotlight box over everything.
        if (w * h > maxAreaFraction) return null

        return ChangedRegion(
            x = x,
            y = y,
            width = w,
            height = h,
            changedCellRatio = changedRatio,
        )
    }

    private fun rgbToLuma(argb: Int): Int {
        val r = (argb ushr 16) and 0xFF
        val g = (argb ushr 8) and 0xFF
        val b = argb and 0xFF
        return (299 * r + 587 * g + 114 * b) / 1000
    }
}
