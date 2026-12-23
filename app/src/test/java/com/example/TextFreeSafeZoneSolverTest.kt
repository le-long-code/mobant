package com.example

import com.example.capture.NormalizedRect
import com.example.capture.SafeZoneSolveOutcome
import com.example.capture.TextFreeSafeZoneSolver
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TextFreeSafeZoneSolverTest {

    @Test
    fun blankScreen_returnsCenteredFullSafeArea() {
        val outcome = TextFreeSafeZoneSolver.solve(
            wordRects = emptyList(),
            imageAspectRatio = 9f / 16f,
            ignoreSystemBars = true,
        )
        assertTrue(outcome is SafeZoneSolveOutcome.Found)
        val found = outcome as SafeZoneSolveOutcome.Found
        assertTrue(found.containsCenter)
        assertTrue(found.rect.y >= 0.03f)
        assertTrue(found.rect.bottom <= 0.97f)
        assertTrue(found.areaFraction > 0.70f)
        assertFalse(found.usedTightPadding)
    }

    @Test
    fun centerCoveredByText_picksLargestOpenAreaBiasedTowardCenter() {
        // Horizontal text band blocking the exact center (0.45..0.55)
        val centerWords = listOf(
            NormalizedRect(0.05f, 0.46f, 0.45f, 0.54f),
            NormalizedRect(0.47f, 0.46f, 0.95f, 0.54f),
        )
        val outcome = TextFreeSafeZoneSolver.solve(
            wordRects = centerWords,
            imageAspectRatio = 9f / 16f,
            ignoreSystemBars = true,
        )
        assertTrue(outcome is SafeZoneSolveOutcome.Found)
        val found = outcome as SafeZoneSolveOutcome.Found
        assertFalse(found.containsCenter)
        for (word in centerWords) {
            assertFalse(
                "Safe zone ${found.rect} must not overlap word $word",
                TextFreeSafeZoneSolver.hasOverlap(found.rect, word),
            )
        }
        assertTrue(found.areaFraction > 0.25f)
    }

    @Test
    fun wordLevelGapBetweenLeftAndRightLabels_remainsUsable() {
        // Two words near left and right edges, leaving a large open middle area
        val words = listOf(
            NormalizedRect(0.04f, 0.48f, 0.14f, 0.53f),
            NormalizedRect(0.86f, 0.48f, 0.96f, 0.53f),
        )
        val outcome = TextFreeSafeZoneSolver.solve(
            wordRects = words,
            imageAspectRatio = 9f / 16f,
            ignoreSystemBars = true,
        )
        assertTrue(outcome is SafeZoneSolveOutcome.Found)
        val found = outcome as SafeZoneSolveOutcome.Found
        assertTrue(found.containsCenter)
        assertTrue(found.rect.width > 0.50f)
        for (word in words) {
            assertFalse(TextFreeSafeZoneSolver.hasOverlap(found.rect, word))
        }
    }

    @Test
    fun denselyCoveredScreenshot_reportsCrowded() {
        val denseGrid = mutableListOf<NormalizedRect>()
        for (r in 0..10) {
            for (c in 0..5) {
                val left = c * 0.165f + 0.01f
                val top = r * 0.09f + 0.01f
                denseGrid.add(NormalizedRect(left, top, (left + 0.13f).coerceAtMost(0.99f), (top + 0.06f).coerceAtMost(0.99f)))
            }
        }
        val outcome = TextFreeSafeZoneSolver.solve(
            wordRects = denseGrid,
            imageAspectRatio = 9f / 16f,
            ignoreSystemBars = true,
        )
        assertTrue(outcome is SafeZoneSolveOutcome.Crowded)
    }

    @Test
    fun tallScreenshot_rejectsExtremeHorizontalSliverAndRespectsAspectBounds() {
        // Thin gap across the middle, plus a balanced open lower half
        val words = listOf(
            NormalizedRect(0.0f, 0.05f, 1.0f, 0.30f),
            NormalizedRect(0.0f, 0.37f, 1.0f, 0.48f),
        )
        val aspect = 9f / 20f
        val outcome = TextFreeSafeZoneSolver.solve(
            wordRects = words,
            imageAspectRatio = aspect,
            ignoreSystemBars = true,
        )
        assertTrue(outcome is SafeZoneSolveOutcome.Found)
        val found = outcome as SafeZoneSolveOutcome.Found
        val realAspect = (found.rect.width * aspect) / found.rect.height
        assertTrue("Expected balanced aspect ratio, got $realAspect", realAspect in 0.30f..3.25f)
        assertTrue("Should choose larger lower half over narrow gap", found.rect.y >= 0.48f)
    }

    @Test
    fun centerBias_prefersCentralRegionOverSlightlyLargerFarEdgeStrip() {
        // Small divider near top and bottom so middle band is clearly centered
        val words = listOf(
            NormalizedRect(0.0f, 0.25f, 1.0f, 0.28f),
            NormalizedRect(0.0f, 0.72f, 1.0f, 0.75f),
        )
        val outcome = TextFreeSafeZoneSolver.solve(
            wordRects = words,
            imageAspectRatio = 9f / 16f,
            ignoreSystemBars = true,
        )
        assertTrue(outcome is SafeZoneSolveOutcome.Found)
        val found = outcome as SafeZoneSolveOutcome.Found
        assertTrue(found.containsCenter)
        assertTrue(found.rect.y >= 0.27f && found.rect.bottom <= 0.73f)
    }
}
