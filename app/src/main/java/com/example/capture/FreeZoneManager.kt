package com.example.capture

import com.example.ui.tutorials.NormalizedFocusRect

/**
 * Pure-Kotlin manager for editing, sorting, overlap-checking, and adding
 * multiple free-zone rectangles on a tutorial slide.
 */
object FreeZoneManager {
    const val AUTO_MAX_ZONES = SafeZoneSolverConfig.DEFAULT_MAX_ZONES
    const val MAX_MANUAL_ZONES = 6

    private const val DEFAULT_ADD_WIDTH = 0.28f
    private const val DEFAULT_ADD_HEIGHT = 0.18f
    private const val SMALL_ADD_WIDTH = 0.18f
    private const val SMALL_ADD_HEIGHT = 0.12f

    /**
     * Clamps all rectangles, sorts descending by area so index `0` (`#1`) is always
     * the largest rectangle (used for slide level calculation), and tracks where
     * [activeIndex] moved after sorting.
     */
    fun sortByAreaDescending(
        zones: List<NormalizedFocusRect>,
        activeIndex: Int = 0,
    ): Pair<List<NormalizedFocusRect>, Int> {
        if (zones.isEmpty()) return emptyList<NormalizedFocusRect>() to 0
        val clampedActive = activeIndex.coerceIn(0, zones.lastIndex)
        val indexed = zones.mapIndexed { idx, rect ->
            idx to rect.clamped()
        }.sortedWith(
            compareByDescending<Pair<Int, NormalizedFocusRect>> { (_, r) -> r.width * r.height }
                .thenBy { (idx, _) -> idx },
        )
        val newActive = indexed.indexOfFirst { (idx, _) -> idx == clampedActive }.coerceAtLeast(0)
        return indexed.map { it.second } to newActive
    }

    /**
     * Returns the set of zone indices that overlap at least one other zone.
     */
    fun overlappingIndices(zones: List<NormalizedFocusRect>): Set<Int> {
        if (zones.size < 2) return emptySet()
        val overlapping = mutableSetOf<Int>()
        for (i in zones.indices) {
            for (j in i + 1 until zones.size) {
                if (TextFreeSafeZoneSolver.hasOverlap(zones[i], zones[j])) {
                    overlapping.add(i)
                    overlapping.add(j)
                }
            }
        }
        return overlapping
    }

    /**
     * Greedily keeps the largest non-overlapping zones in descending area order.
     */
    fun removeOverlapsKeepingLargest(zones: List<NormalizedFocusRect>): List<NormalizedFocusRect> {
        val (sorted, _) = sortByAreaDescending(zones)
        val kept = mutableListOf<NormalizedFocusRect>()
        for (candidate in sorted) {
            if (kept.none { TextFreeSafeZoneSolver.hasOverlap(it, candidate) }) {
                kept.add(candidate)
            }
        }
        return kept
    }

    /**
     * Removes the zone at [index] and returns the remaining zones sorted largest-first
     * along with the updated active index.
     */
    fun removeZoneAt(
        zones: List<NormalizedFocusRect>,
        index: Int,
    ): Pair<List<NormalizedFocusRect>, Int> {
        if (zones.isEmpty() || index !in zones.indices) return zones to 0
        val remaining = zones.toMutableList().apply { removeAt(index) }
        if (remaining.isEmpty()) return emptyList<NormalizedFocusRect>() to 0
        val nextActive = index.coerceAtMost(remaining.lastIndex)
        return sortByAreaDescending(remaining, nextActive)
    }

    /**
     * Scales a zone around its center while keeping it clamped inside `[0f..1f]`.
     */
    fun scaleAroundCenter(
        rect: NormalizedFocusRect,
        scaleFactor: Float,
    ): NormalizedFocusRect {
        val safeScale = scaleFactor.coerceIn(0.5f, 2.0f)
        val cx = rect.x + rect.width / 2f
        val cy = rect.y + rect.height / 2f
        val newW = (rect.width * safeScale).coerceIn(NormalizedFocusRect.MIN_SIZE, 1f)
        val newH = (rect.height * safeScale).coerceIn(NormalizedFocusRect.MIN_SIZE, 1f)
        return NormalizedFocusRect(
            x = cx - newW / 2f,
            y = cy - newH / 2f,
            width = newW,
            height = newH,
        ).clamped()
    }

    /**
     * Finds a clean, non-overlapping placement for a new manual free zone.
     * Returns `null` if the slide is completely covered or already at [MAX_MANUAL_ZONES].
     */
    fun findNextNonOverlappingZone(
        existing: List<NormalizedFocusRect>,
        maxZones: Int = MAX_MANUAL_ZONES,
    ): NormalizedFocusRect? {
        if (existing.size >= maxZones) return null
        if (existing.isEmpty()) return TextFreeSafeZoneSolver.clampedSafeZoneCenter()

        val sizeAttempts = listOf(
            DEFAULT_ADD_WIDTH to DEFAULT_ADD_HEIGHT,
            SMALL_ADD_WIDTH to SMALL_ADD_HEIGHT,
            NormalizedFocusRect.MIN_SIZE to NormalizedFocusRect.MIN_SIZE,
        )
        val anchors = listOf(
            0.50f to 0.50f,
            0.50f to 0.16f,
            0.50f to 0.84f,
            0.20f to 0.50f,
            0.80f to 0.50f,
            0.20f to 0.18f,
            0.80f to 0.18f,
            0.20f to 0.82f,
            0.80f to 0.82f,
        )

        for ((w, h) in sizeAttempts) {
            for ((ax, ay) in anchors) {
                val candidate = NormalizedFocusRect(
                    x = ax - w / 2f,
                    y = ay - h / 2f,
                    width = w,
                    height = h,
                ).clamped()
                if (existing.none { TextFreeSafeZoneSolver.hasOverlap(it, candidate) }) {
                    return candidate
                }
            }

            // Coarse grid scan to catch any remaining pocket on busy slides.
            val step = 0.06f
            var y = 0.04f
            while (y + h <= 0.96f) {
                var x = 0.04f
                while (x + w <= 0.96f) {
                    val candidate = NormalizedFocusRect(x, y, w, h).clamped()
                    if (existing.none { TextFreeSafeZoneSolver.hasOverlap(it, candidate) }) {
                        return candidate
                    }
                    x += step
                }
                y += step
            }
        }
        return null
    }

    /**
     * Returns the area fraction of the largest zone in [zones], or `null` if empty.
     */
    fun largestAreaFraction(zones: List<NormalizedFocusRect>): Float? {
        if (zones.isEmpty()) return null
        return zones.maxOf { TextFreeSafeZoneSolver.computeAreaFraction(it) }
    }
}
