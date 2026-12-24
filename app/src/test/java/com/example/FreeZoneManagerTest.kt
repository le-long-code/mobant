package com.example

import com.example.capture.FreeZoneManager
import com.example.capture.TextFreeSafeZoneSolver
import com.example.ui.tutorials.NormalizedFocusRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FreeZoneManagerTest {

    @Test
    fun sortByAreaDescending_ordersLargestFirstAndTracksActiveIndex() {
        val small = NormalizedFocusRect(0.05f, 0.05f, 0.15f, 0.15f)
        val large = NormalizedFocusRect(0.50f, 0.50f, 0.40f, 0.40f)
        val medium = NormalizedFocusRect(0.05f, 0.55f, 0.30f, 0.25f)

        val (sorted, newActive) = FreeZoneManager.sortByAreaDescending(
            zones = listOf(small, large, medium),
            activeIndex = 2, // medium
        )

        assertEquals(listOf(large, medium, small), sorted)
        assertEquals(1, newActive)
    }

    @Test
    fun overlappingIndicesAndRemoveOverlapsKeepingLargest_workAccurately() {
        val big = NormalizedFocusRect(0.10f, 0.10f, 0.45f, 0.45f)
        val overlappingSmall = NormalizedFocusRect(0.30f, 0.30f, 0.25f, 0.25f)
        val disjoint = NormalizedFocusRect(0.65f, 0.60f, 0.25f, 0.25f)

        val overlapping = FreeZoneManager.overlappingIndices(listOf(big, overlappingSmall, disjoint))
        assertEquals(setOf(0, 1), overlapping)

        val resolved = FreeZoneManager.removeOverlapsKeepingLargest(listOf(overlappingSmall, disjoint, big))
        assertEquals(listOf(big, disjoint), resolved)
        assertTrue(FreeZoneManager.overlappingIndices(resolved).isEmpty())
    }

    @Test
    fun removeZoneAt_promotesSecondaryAndClampsActiveIndex() {
        val first = NormalizedFocusRect(0.05f, 0.05f, 0.40f, 0.40f)
        val second = NormalizedFocusRect(0.55f, 0.55f, 0.30f, 0.30f)

        val (afterRemoveFirst, activeAfterFirst) = FreeZoneManager.removeZoneAt(listOf(first, second), 0)
        assertEquals(listOf(second), afterRemoveFirst)
        assertEquals(0, activeAfterFirst)

        val (afterRemoveLast, activeAfterLast) = FreeZoneManager.removeZoneAt(listOf(first, second), 1)
        assertEquals(listOf(first), afterRemoveLast)
        assertEquals(0, activeAfterLast)

        val (empty, activeEmpty) = FreeZoneManager.removeZoneAt(listOf(first), 0)
        assertTrue(empty.isEmpty())
        assertEquals(0, activeEmpty)
    }

    @Test
    fun scaleAroundCenter_clampsBoundsAndEnforcesMinSize() {
        val edge = NormalizedFocusRect(0.0f, 0.0f, 0.20f, 0.20f)
        val grown = FreeZoneManager.scaleAroundCenter(edge, 1.5f)
        assertTrue(grown.x >= 0f && grown.y >= 0f && grown.right <= 1f && grown.bottom <= 1f)
        assertTrue(grown.width > edge.width && grown.height > edge.height)

        val tiny = NormalizedFocusRect(0.50f, 0.50f, 0.08f, 0.08f)
        val shrunk = FreeZoneManager.scaleAroundCenter(tiny, 0.5f)
        assertTrue(shrunk.width >= NormalizedFocusRect.MIN_SIZE)
        assertTrue(shrunk.height >= NormalizedFocusRect.MIN_SIZE)
    }

    @Test
    fun findNextNonOverlappingZone_placesDisjointZoneAndStopsAtMax() {
        val existing = listOf(NormalizedFocusRect(0.36f, 0.41f, 0.28f, 0.18f))
        val added = FreeZoneManager.findNextNonOverlappingZone(existing)
        assertNotNull(added)
        assertFalse(TextFreeSafeZoneSolver.hasOverlap(existing.first(), added!!))

        val fullCount = List(FreeZoneManager.MAX_MANUAL_ZONES) { i ->
            NormalizedFocusRect((i % 3) * 0.30f + 0.02f, (i / 3) * 0.40f + 0.02f, 0.24f, 0.24f)
        }
        assertNull(FreeZoneManager.findNextNonOverlappingZone(fullCount))
    }

    @Test
    fun largestAreaFraction_matchesBiggestRectangle() {
        val small = NormalizedFocusRect(0.0f, 0.0f, 0.20f, 0.20f) // 0.04
        val big = NormalizedFocusRect(0.50f, 0.50f, 0.40f, 0.50f) // 0.20
        assertEquals(0.20f, FreeZoneManager.largestAreaFraction(listOf(small, big))!!, 0.0001f)
        assertNull(FreeZoneManager.largestAreaFraction(emptyList()))
    }
}
