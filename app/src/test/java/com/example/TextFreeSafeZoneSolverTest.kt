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

    @Test
    fun multiBandSlide_findsThreeLargestNonOverlappingZonesOrderedLargestFirst() {
        // Two horizontal text bands divide the screen into 3 clean horizontal bands:
        // top (small), middle (largest), bottom (medium).
        val words = listOf(
            NormalizedRect(0.0f, 0.22f, 1.0f, 0.26f),
            NormalizedRect(0.0f, 0.64f, 1.0f, 0.68f),
        )
        val outcome = TextFreeSafeZoneSolver.solve(
            wordRects = words,
            imageAspectRatio = 9f / 16f,
            ignoreSystemBars = true,
        )
        assertTrue(outcome is SafeZoneSolveOutcome.Found)
        val found = outcome as SafeZoneSolveOutcome.Found
        assertTrue("Expected 3 zones, got ${found.allRects.size}", found.allRects.size == 3)
        assertTrue("Expected 2 additional rects, got ${found.additionalRects.size}", found.additionalRects.size == 2)

        val areas = found.allRects.map { TextFreeSafeZoneSolver.computeAreaFraction(it) }
        assertTrue("Zones should be sorted largest-first: $areas", areas[0] >= areas[1] && areas[1] >= areas[2])
        assertTrue(
            "largestAreaFraction must equal biggest zone area",
            kotlin.math.abs(found.largestAreaFraction - areas[0]) < 1e-4f,
        )
        assertTrue(
            "areaFraction must match primary rect area",
            kotlin.math.abs(found.areaFraction - areas[0]) < 1e-4f,
        )

        // Strict pairwise non-overlap across all 3 zones and all OCR words.
        for (i in found.allRects.indices) {
            for (j in i + 1 until found.allRects.size) {
                assertFalse(
                    "Zones $i (${found.allRects[i]}) and $j (${found.allRects[j]}) must not overlap",
                    TextFreeSafeZoneSolver.hasOverlap(found.allRects[i], found.allRects[j]),
                )
            }
            for (word in words) {
                assertFalse(
                    "Zone $i (${found.allRects[i]}) must not overlap word $word",
                    TextFreeSafeZoneSolver.hasOverlap(found.allRects[i], word),
                )
            }
        }
    }

    @Test
    fun encodeAndDecodeExtraZones_roundTripsAndSkipsMalformedEntries() {
        val extras = listOf(
            com.example.ui.tutorials.NormalizedFocusRect(0.05f, 0.08f, 0.40f, 0.16f),
            com.example.ui.tutorials.NormalizedFocusRect(0.10f, 0.72f, 0.80f, 0.20f),
        )
        val encoded = TextFreeSafeZoneSolver.encodeExtraZones(extras)
        val decoded = TextFreeSafeZoneSolver.decodeExtraZones(encoded)
        assertTrue("Expected 2 decoded zones, got ${decoded.size}", decoded.size == 2)
        for (i in extras.indices) {
            assertTrue(kotlin.math.abs(extras[i].x - decoded[i].x) < 1e-4f)
            assertTrue(kotlin.math.abs(extras[i].y - decoded[i].y) < 1e-4f)
            assertTrue(kotlin.math.abs(extras[i].width - decoded[i].width) < 1e-4f)
            assertTrue(kotlin.math.abs(extras[i].height - decoded[i].height) < 1e-4f)
        }

        val mixedMalformed = "bad;0.1,0.2;NaN,0.1,0.2,0.2;0.20,0.30,0.40,0.25;"
        val parsed = TextFreeSafeZoneSolver.decodeExtraZones(mixedMalformed)
        assertTrue("Expected only 1 valid entry, got ${parsed.size}", parsed.size == 1)
        assertTrue(TextFreeSafeZoneSolver.decodeExtraZones("").isEmpty())
    }
}
