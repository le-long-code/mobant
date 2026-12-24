package com.example.capture

import java.util.Locale
import kotlin.math.roundToInt

/**
 * Pure Kotlin helpers for the 0..100 tutorial slide open-surface level.
 * Centralizes rounding, clamping, range normalization, and inclusive matching
 * across batch safe-zone analysis, UI filters, and export pipelines.
 */
object SlideLevel {
    const val MIN = 0
    const val MAX = 100
    const val DEFAULT = 0

    fun clamp(value: Int): Int = value.coerceIn(MIN, MAX)

    fun normalizeRange(minLevel: Int, maxLevel: Int): Pair<Int, Int> {
        val lo = clamp(minLevel)
        val hi = clamp(maxLevel)
        return if (lo <= hi) lo to hi else hi to lo
    }

    /**
     * Converts a normalized area fraction in `[0f..1f]` into a rounded `0..100` integer level.
     * Uses rounding rather than truncation so e.g. `0.499f` maps to `50`.
     */
    fun fromAreaFraction(areaFraction: Float): Int {
        if (!areaFraction.isFinite()) return DEFAULT
        return (areaFraction.coerceIn(0f, 1f) * 100f).roundToInt().coerceIn(MIN, MAX)
    }

    fun matchesRange(level: Int, minLevel: Int, maxLevel: Int): Boolean {
        val (lo, hi) = normalizeRange(minLevel, maxLevel)
        return clamp(level) in lo..hi
    }

    fun isRangeActive(minLevel: Int, maxLevel: Int): Boolean {
        val (lo, hi) = normalizeRange(minLevel, maxLevel)
        return lo > MIN || hi < MAX
    }

    fun formatRangeLabel(minLevel: Int, maxLevel: Int): String {
        val (lo, hi) = normalizeRange(minLevel, maxLevel)
        return when {
            lo == MIN && hi == MAX -> "All ($MIN–$MAX)"
            lo == hi -> "Lvl $lo"
            else -> "Lvl $lo–$hi"
        }
    }
}

/**
 * Strictly in-bounds pixel crop rectangle (`width >= 1`, `height >= 1`,
 * `left + width <= bitmapWidth`, `top + height <= bitmapHeight`).
 */
data class PixelCropRect(
    val left: Int,
    val top: Int,
    val width: Int,
    val height: Int,
) {
    val right: Int get() = left + width
    val bottom: Int get() = top + height
}

/**
 * Pure Kotlin math for converting normalized safe-zone rectangles into safe,
 * EXIF-oriented bitmap pixel crop bounds and sanitized ZIP entry names.
 */
object FreeZoneCropMath {
    fun computeSafePixelCropRect(
        normX: Float,
        normY: Float,
        normWidth: Float,
        normHeight: Float,
        bitmapWidth: Int,
        bitmapHeight: Int,
    ): PixelCropRect? {
        if (bitmapWidth <= 0 || bitmapHeight <= 0) return null
        if (!normX.isFinite() || !normY.isFinite() || !normWidth.isFinite() || !normHeight.isFinite()) return null
        if (normWidth <= 0f || normHeight <= 0f) return null

        val clampedX = normX.coerceIn(0f, 1f)
        val clampedY = normY.coerceIn(0f, 1f)
        val clampedRight = (normX + normWidth).coerceIn(clampedX, 1f)
        val clampedBottom = (normY + normHeight).coerceIn(clampedY, 1f)

        var left = (clampedX * bitmapWidth).roundToInt().coerceIn(0, bitmapWidth - 1)
        var top = (clampedY * bitmapHeight).roundToInt().coerceIn(0, bitmapHeight - 1)
        var right = (clampedRight * bitmapWidth).roundToInt().coerceIn(left + 1, bitmapWidth)
        var bottom = (clampedBottom * bitmapHeight).roundToInt().coerceIn(top + 1, bitmapHeight)

        if (right <= left) {
            left = left.coerceIn(0, bitmapWidth - 1)
            right = (left + 1).coerceAtMost(bitmapWidth)
        }
        if (bottom <= top) {
            top = top.coerceIn(0, bitmapHeight - 1)
            bottom = (top + 1).coerceAtMost(bitmapHeight)
        }

        val width = (right - left).coerceAtLeast(1)
        val height = (bottom - top).coerceAtLeast(1)
        if (left + width > bitmapWidth || top + height > bitmapHeight) return null

        return PixelCropRect(
            left = left,
            top = top,
            width = width,
            height = height,
        )
    }

    fun sanitizeCropEntryName(
        displayNumber: Int,
        sourceNameWithoutExtension: String,
        extension: String,
        isCropped: Boolean,
        zoneIndex: Int? = null,
    ): String {
        val cleanBase = sourceNameWithoutExtension
            .replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
            .replace(Regex("_+"), "_")
            .trim('_')
            .take(36)
            .ifEmpty { "slide" }
        val cleanExt = extension.lowercase(Locale.US).replace(Regex("[^a-z0-9]"), "").ifEmpty { "png" }
        val prefix = String.format(Locale.US, "step_%02d", displayNumber.coerceAtLeast(1))
        val zonePart = if (zoneIndex != null && zoneIndex > 0) "_z$zoneIndex" else ""
        val suffix = if (isCropped) "_crop" else "_full"
        return "images/${prefix}${zonePart}_${cleanBase}${suffix}.$cleanExt"
    }
}
