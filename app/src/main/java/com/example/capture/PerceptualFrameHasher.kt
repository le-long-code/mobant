package com.example.capture

import android.graphics.Bitmap
import kotlin.math.abs

data class PerceptualSignature(
    val dHash: Long,
    val lumaGrid: IntArray,
    val sourceWidth: Int,
    val sourceHeight: Int,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is PerceptualSignature) return false
        return dHash == other.dHash &&
            sourceWidth == other.sourceWidth &&
            sourceHeight == other.sourceHeight &&
            lumaGrid.contentEquals(other.lumaGrid)
    }

    override fun hashCode(): Int {
        var result = dHash.hashCode()
        result = 31 * result + lumaGrid.contentHashCode()
        result = 31 * result + sourceWidth
        result = 31 * result + sourceHeight
        return result
    }
}

data class FrameChangeResult(
    val hasChanged: Boolean,
    val hammingDistance: Int,
    val meanLumaDiff: Double,
    val changedCellRatio: Double,
)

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

    fun computeSignature(bitmap: Bitmap): PerceptualSignature {
        val gridBitmap = Bitmap.createScaledBitmap(bitmap, GRID_SIZE, GRID_SIZE, true)
        val gridPixels = IntArray(GRID_SIZE * GRID_SIZE)
        gridBitmap.getPixels(gridPixels, 0, GRID_SIZE, 0, 0, GRID_SIZE, GRID_SIZE)
        if (gridBitmap !== bitmap) {
            gridBitmap.recycle()
        }

        val lumaGrid = IntArray(gridPixels.size) { idx -> rgbToLuma(gridPixels[idx]) }

        val dHashBitmap = Bitmap.createScaledBitmap(bitmap, DHASH_WIDTH, DHASH_HEIGHT, true)
        val dHashPixels = IntArray(DHASH_WIDTH * DHASH_HEIGHT)
        dHashBitmap.getPixels(dHashPixels, 0, DHASH_WIDTH, 0, 0, DHASH_WIDTH, DHASH_HEIGHT)
        if (dHashBitmap !== bitmap) {
            dHashBitmap.recycle()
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

    private fun rgbToLuma(argb: Int): Int {
        val r = (argb ushr 16) and 0xFF
        val g = (argb ushr 8) and 0xFF
        val b = argb and 0xFF
        return (299 * r + 587 * g + 114 * b) / 1000
    }
}
