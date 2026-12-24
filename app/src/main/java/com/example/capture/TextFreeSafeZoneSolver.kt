package com.example.capture

import com.example.ui.tutorials.NormalizedFocusRect
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Persisted status tags for a tutorial step's safe-zone rectangle.
 */
object SafeZoneStatus {
    const val NONE = ""
    const val AUTO = "AUTO"
    const val MANUAL = "MANUAL"
    const val CROWDED = "CROWDED"
}

/**
 * Tuning parameters for [TextFreeSafeZoneSolver].
 * All fractions are normalized in [0f..1f] relative to the screenshot dimensions.
 */
data class SafeZoneSolverConfig(
    val gridBaseCols: Int = 64,
    val gridMinRows: Int = 32,
    val gridMaxRows: Int = 128,
    val padHorizontalRatio: Float = 0.012f,
    val padVerticalRatio: Float = 0.008f,
    val padHeightFactor: Float = 0.25f,
    val tightPadScale: Float = 0.35f,
    val excludeTopFraction: Float = 0.045f,
    val excludeBottomFraction: Float = 0.04f,
    val minSideNormalized: Float = 0.12f,
    val minAspectRatio: Float = 0.32f,
    val maxAspectRatio: Float = 3.2f,
    val centerBiasStrength: Float = 0.65f,
    val aspectBalanceStrength: Float = 0.20f,
    val maxZones: Int = DEFAULT_MAX_ZONES,
) {
    companion object {
        const val DEFAULT_MAX_ZONES = 3
    }
}

sealed interface SafeZoneSolveOutcome {
    data class Found(
        val rect: NormalizedFocusRect,
        val areaFraction: Float,
        val containsCenter: Boolean,
        val usedTightPadding: Boolean,
        val score: Float,
        val additionalRects: List<NormalizedFocusRect> = emptyList(),
    ) : SafeZoneSolveOutcome {
        /** All detected non-overlapping zones ordered largest-first (`rect` is always biggest). */
        val allRects: List<NormalizedFocusRect>
            get() = if (additionalRects.isEmpty()) listOf(rect) else listOf(rect) + additionalRects

        /** Largest individual zone area fraction, used for slide level calculation. */
        val largestAreaFraction: Float
            get() = allRects.maxOf { TextFreeSafeZoneSolver.computeAreaFraction(it) }
    }

    data class Crowded(
        val reason: String,
    ) : SafeZoneSolveOutcome
}

data class SafeZoneBatchSummary(
    val processedCount: Int,
    val savedCount: Int,
    val crowdedCount: Int,
    val skippedCount: Int,
    val failedCount: Int,
    val cancelled: Boolean = false,
    val averageLevel: Int? = null,
)

/**
 * Pure-Kotlin geometry solver that finds up to 3 largest non-overlapping open,
 * text-free rectangles. The primary rectangle (used for slide level calculation)
 * is the largest zone, biased toward the screenshot center `(0.5, 0.5)` on tie/near-tie.
 *
 * Uses padded word-level OCR boxes rasterized onto an aspect-corrected occupancy grid,
 * then runs iterative O(W * H) monotonic-stack largest-rectangle-in-histogram passes,
 * masking each chosen zone before extracting the next non-overlapping rectangle.
 */
object TextFreeSafeZoneSolver {

    private const val CENTER_X = 0.5f
    private const val CENTER_Y = 0.5f
    private const val MAX_CENTER_DIST = 0.70710677f // sqrt(0.5^2 + 0.5^2)

    fun solve(
        wordRects: List<NormalizedRect>,
        imageAspectRatio: Float = 9f / 16f,
        ignoreSystemBars: Boolean = true,
        config: SafeZoneSolverConfig = SafeZoneSolverConfig(),
    ): SafeZoneSolveOutcome {
        val safeAspect = imageAspectRatio.takeIf { it.isFinite() && it > 0.05f }?.coerceIn(0.25f, 4.0f) ?: (9f / 16f)
        val cols = config.gridBaseCols.coerceIn(16, 128)
        val rows = (cols / safeAspect).roundToInt().coerceIn(config.gridMinRows, config.gridMaxRows)

        val validWords = wordRects.filter { it.width > 0.0005f && it.height > 0.0005f }

        // First pass: standard protective safety padding
        val primary = solvePass(
            wordRects = validWords,
            cols = cols,
            rows = rows,
            imageAspectRatio = safeAspect,
            ignoreSystemBars = ignoreSystemBars,
            padScale = 1f,
            config = config,
        )
        if (primary != null) {
            return primary.copy(usedTightPadding = false)
        }

        // Fallback pass: tighten padding once before flagging the frame as crowded
        if (validWords.isNotEmpty()) {
            val tight = solvePass(
                wordRects = validWords,
                cols = cols,
                rows = rows,
                imageAspectRatio = safeAspect,
                ignoreSystemBars = ignoreSystemBars,
                padScale = config.tightPadScale.coerceIn(0f, 1f),
                config = config,
            )
            if (tight != null) {
                return tight.copy(usedTightPadding = true)
            }
        }

        return SafeZoneSolveOutcome.Crowded(
            reason = "No open text-free region meets the minimum size",
        )
    }

    private fun solvePass(
        wordRects: List<NormalizedRect>,
        cols: Int,
        rows: Int,
        imageAspectRatio: Float,
        ignoreSystemBars: Boolean,
        padScale: Float,
        config: SafeZoneSolverConfig,
    ): SafeZoneSolveOutcome.Found? {
        // true = occupied (text or masked system bar)
        val blocked = BooleanArray(rows * cols)

        if (ignoreSystemBars) {
            val topRows = (config.excludeTopFraction.coerceIn(0f, 0.25f) * rows).toInt()
            val bottomStart = ((1f - config.excludeBottomFraction.coerceIn(0f, 0.25f)) * rows).toInt()
            for (r in 0 until topRows.coerceAtMost(rows)) {
                val base = r * cols
                for (c in 0 until cols) blocked[base + c] = true
            }
            for (r in bottomStart.coerceAtLeast(0) until rows) {
                val base = r * cols
                for (c in 0 until cols) blocked[base + c] = true
            }
        }

        val basePadX = config.padHorizontalRatio.coerceAtLeast(0f) * padScale
        val basePadY = config.padVerticalRatio.coerceAtLeast(0f) * padScale
        val hFactor = config.padHeightFactor.coerceAtLeast(0f) * padScale

        for (box in wordRects) {
            val padX = basePadX + box.height * hFactor * (1f / imageAspectRatio).coerceIn(0.4f, 2.0f)
            val padY = basePadY + box.height * hFactor
            val left = (box.left - padX).coerceIn(0f, 1f)
            val top = (box.top - padY).coerceIn(0f, 1f)
            val right = (box.right + padX).coerceIn(left, 1f)
            val bottom = (box.bottom + padY).coerceIn(top, 1f)

            val cStart = (left * cols).toInt().coerceIn(0, cols - 1)
            val cEnd = (kotlin.math.ceil(right * cols).toInt() - 1).coerceIn(cStart, cols - 1)
            val rStart = (top * rows).toInt().coerceIn(0, rows - 1)
            val rEnd = (kotlin.math.ceil(bottom * rows).toInt() - 1).coerceIn(rStart, rows - 1)

            for (r in rStart..rEnd) {
                val rowBase = r * cols
                for (c in cStart..cEnd) {
                    blocked[rowBase + c] = true
                }
            }
        }

        val maxZones = config.maxZones.coerceIn(1, 10)
        val selected = mutableListOf<SafeZoneSolveOutcome.Found>()

        for (zoneIdx in 0 until maxZones) {
            val candidate = findBestInGrid(
                blocked = blocked,
                cols = cols,
                rows = rows,
                imageAspectRatio = imageAspectRatio,
                config = config,
                useCenterBias = (zoneIdx == 0),
                existing = selected.map { it.rect },
            ) ?: break

            selected.add(candidate)
            markRectBlocked(
                blocked = blocked,
                cols = cols,
                rows = rows,
                rect = candidate.rect,
            )
        }

        if (selected.isEmpty()) return null

        // Guarantee the biggest rectangle is first so level calculation and primary zone stay aligned.
        val ranked = selected.sortedByDescending { it.areaFraction }
        val primary = ranked.first()
        val extras = ranked.drop(1).map { it.rect }
        return primary.copy(additionalRects = extras)
    }

    private fun findBestInGrid(
        blocked: BooleanArray,
        cols: Int,
        rows: Int,
        imageAspectRatio: Float,
        config: SafeZoneSolverConfig,
        useCenterBias: Boolean,
        existing: List<NormalizedFocusRect>,
    ): SafeZoneSolveOutcome.Found? {
        val heights = IntArray(cols)
        val stack = IntArray(cols + 1)
        var best: SafeZoneSolveOutcome.Found? = null

        for (r in 0 until rows) {
            val rowBase = r * cols
            for (c in 0 until cols) {
                heights[c] = if (blocked[rowBase + c]) 0 else heights[c] + 1
            }

            // Monotonic increasing stack pass over the histogram row
            var topIdx = -1
            for (c in 0..cols) {
                val currHeight = if (c == cols) 0 else heights[c]
                while (topIdx >= 0 && heights[stack[topIdx]] >= currHeight) {
                    val hCells = heights[stack[topIdx]]
                    topIdx--
                    if (hCells <= 0) continue

                    val leftCell = if (topIdx < 0) 0 else stack[topIdx] + 1
                    val rightCellExclusive = c
                    val wCells = rightCellExclusive - leftCell
                    if (wCells <= 0) continue

                    val topCell = r - hCells + 1

                    val candidate = evaluateCandidate(
                        rawX = leftCell.toFloat() / cols,
                        rawY = topCell.toFloat() / rows,
                        rawW = wCells.toFloat() / cols,
                        rawH = hCells.toFloat() / rows,
                        imageAspectRatio = imageAspectRatio,
                        config = config,
                        useCenterBias = useCenterBias,
                    )
                    if (candidate != null &&
                        existing.none { hasOverlap(candidate.rect, it) } &&
                        (best == null || candidate.score > best.score)
                    ) {
                        best = candidate
                    }
                }
                stack[++topIdx] = c
            }
        }

        return best
    }

    private fun markRectBlocked(
        blocked: BooleanArray,
        cols: Int,
        rows: Int,
        rect: NormalizedFocusRect,
    ) {
        val cStart = (rect.x * cols).toInt().coerceIn(0, cols - 1)
        val cEnd = (kotlin.math.ceil(rect.right * cols).toInt() - 1).coerceIn(cStart, cols - 1)
        val rStart = (rect.y * rows).toInt().coerceIn(0, rows - 1)
        val rEnd = (kotlin.math.ceil(rect.bottom * rows).toInt() - 1).coerceIn(rStart, rows - 1)
        for (r in rStart..rEnd) {
            val rowBase = r * cols
            for (c in cStart..cEnd) {
                blocked[rowBase + c] = true
            }
        }
    }

    private fun evaluateCandidate(
        rawX: Float,
        rawY: Float,
        rawW: Float,
        rawH: Float,
        imageAspectRatio: Float,
        config: SafeZoneSolverConfig,
        useCenterBias: Boolean = true,
    ): SafeZoneSolveOutcome.Found? {
        val minSide = config.minSideNormalized.coerceAtLeast(NormalizedFocusRect.MIN_SIZE)
        if (rawW < minSide || rawH < minSide) return null

        // Real (aspect-corrected) box dimensions
        val realW = rawW * imageAspectRatio
        val realH = rawH
        val realAspect = realW / realH.coerceAtLeast(0.0001f)

        var x = rawX
        var y = rawY
        var w = rawW
        var h = rawH

        // If a wide/tall empty corridor violates aspect limits, trim a centered balanced window inside it.
        if (realAspect > config.maxAspectRatio) {
            val targetW = ((config.maxAspectRatio * realH) / imageAspectRatio).coerceIn(minSide, rawW)
            val idealX = (CENTER_X - targetW / 2f).coerceIn(rawX, rawX + rawW - targetW)
            x = idealX
            w = targetW
        } else if (realAspect < config.minAspectRatio) {
            val targetH = (realW / config.minAspectRatio).coerceIn(minSide, rawH)
            val idealY = (CENTER_Y - targetH / 2f).coerceIn(rawY, rawY + rawH - targetH)
            y = idealY
            h = targetH
        }

        val finalRealAspect = (w * imageAspectRatio) / h.coerceAtLeast(0.0001f)
        if (finalRealAspect < config.minAspectRatio - 0.01f || finalRealAspect > config.maxAspectRatio + 0.01f) {
            return null
        }

        val areaFraction = (w * h).coerceIn(0f, 1f)
        val rectCenterX = x + w / 2f
        val rectCenterY = y + h / 2f
        val distToCenter = hypot(
            (rectCenterX - CENTER_X) * imageAspectRatio,
            rectCenterY - CENTER_Y,
        )
        val maxScaledDist = hypot(0.5f * imageAspectRatio, 0.5f).coerceAtLeast(MAX_CENTER_DIST * 0.4f)
        val normalizedDist = (distToCenter / maxScaledDist).coerceIn(0f, 1f)

        val containsCenter = CENTER_X in x..(x + w) && CENTER_Y in y..(y + h)
        val centerWeight = if (useCenterBias) {
            val centerBonus = if (containsCenter) 1.08f else 1.0f
            (1f - config.centerBiasStrength.coerceIn(0f, 0.9f) * normalizedDist) * centerBonus
        } else {
            1.0f
        }

        // Gentle preference for balanced shapes over extreme aspect ratios
        val logDist = abs(kotlin.math.ln(finalRealAspect.coerceIn(0.1f, 10f)))
        val aspectPenalty = (1f - config.aspectBalanceStrength.coerceIn(0f, 0.5f) * (logDist / 1.5f).coerceIn(0f, 1f))

        // Score using normalized area (equivalent to realArea scaled by constant imageAspectRatio)
        val score = areaFraction * centerWeight * aspectPenalty
        val rect = NormalizedFocusRect(
            x = x.coerceIn(0f, 1f - w),
            y = y.coerceIn(0f, 1f - h),
            width = w.coerceIn(minSide, 1f),
            height = h.coerceIn(minSide, 1f),
        ).clamped(minSide)

        return SafeZoneSolveOutcome.Found(
            rect = rect,
            areaFraction = areaFraction,
            containsCenter = containsCenter,
            usedTightPadding = false,
            score = score,
        )
    }

    /**
     * Convenience helper for building a safe-zone rect from raw nullable DB coordinates.
     */
    fun rectOrNull(
        x: Float?,
        y: Float?,
        width: Float?,
        height: Float?,
    ): NormalizedFocusRect? {
        if (x == null || y == null || width == null || height == null) return null
        if (width <= 0f || height <= 0f) return null
        return NormalizedFocusRect(x, y, width, height).clamped()
    }

    fun aspectRatioFromBounds(widthPx: Int, heightPx: Int, fallback: Float = 9f / 16f): Float {
        if (widthPx <= 0 || heightPx <= 0) return fallback
        return (widthPx.toFloat() / heightPx.toFloat()).coerceIn(0.25f, 4.0f)
    }

    fun clampedSafeZoneCenter(defaultWidth: Float = 0.56f, defaultHeight: Float = 0.28f): NormalizedFocusRect {
        val w = defaultWidth.coerceIn(NormalizedFocusRect.MIN_SIZE, 1f)
        val h = defaultHeight.coerceIn(NormalizedFocusRect.MIN_SIZE, 1f)
        return NormalizedFocusRect(
            x = (CENTER_X - w / 2f).coerceIn(0f, 1f - w),
            y = (CENTER_Y - h / 2f).coerceIn(0f, 1f - h),
            width = w,
            height = h,
        )
    }

    fun computeAreaFraction(rect: NormalizedFocusRect): Float {
        return (rect.width * rect.height).coerceIn(0f, 1f)
    }

    fun hasOverlap(a: NormalizedFocusRect, b: NormalizedRect): Boolean {
        val ix = min(a.right, b.right) - max(a.x, b.left)
        val iy = min(a.bottom, b.bottom) - max(a.y, b.top)
        return ix > 0.0001f && iy > 0.0001f
    }

    fun hasOverlap(a: NormalizedFocusRect, b: NormalizedFocusRect): Boolean {
        val ix = min(a.right, b.right) - max(a.x, b.x)
        val iy = min(a.bottom, b.bottom) - max(a.y, b.y)
        return ix > 0.0001f && iy > 0.0001f
    }

    /**
     * Serializes secondary safe-zone rectangles (`#2`, `#3`, ...) into a compact,
     * locale-independent string suitable for Room storage without external JSON deps.
     */
    fun encodeExtraZones(rects: List<NormalizedFocusRect>): String {
        if (rects.isEmpty()) return ""
        return rects.joinToString(separator = ";") { r ->
            val c = r.clamped()
            String.format(java.util.Locale.US, "%.5f,%.5f,%.5f,%.5f", c.x, c.y, c.width, c.height)
        }
    }

    /**
     * Parses secondary safe-zone rectangles previously produced by [encodeExtraZones].
     */
    fun decodeExtraZones(raw: String?): List<NormalizedFocusRect> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.split(';')
            .mapNotNull { token ->
                val parts = token.trim().split(',')
                if (parts.size != 4) return@mapNotNull null
                val x = parts[0].toFloatOrNull() ?: return@mapNotNull null
                val y = parts[1].toFloatOrNull() ?: return@mapNotNull null
                val w = parts[2].toFloatOrNull() ?: return@mapNotNull null
                val h = parts[3].toFloatOrNull() ?: return@mapNotNull null
                if (!x.isFinite() || !y.isFinite() || !w.isFinite() || !h.isFinite()) return@mapNotNull null
                if (w <= 0f || h <= 0f) return@mapNotNull null
                NormalizedFocusRect(x, y, w, h).clamped()
            }
    }
}
