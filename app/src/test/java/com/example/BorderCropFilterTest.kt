package com.example

import com.example.capture.BorderCropConfig
import com.example.capture.BorderCropFilter
import com.example.capture.ContentBounds
import com.example.ui.tutorials.NormalizedFocusRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BorderCropFilterTest {

    private fun rgb(r: Int, g: Int, b: Int): Int =
        (0xFF shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)

    private val white = rgb(255, 255, 255)
    private val black = rgb(0, 0, 0)
    private val contentBlue = rgb(36, 98, 178)
    private val contentGreen = rgb(40, 160, 90)

    private fun fillRect(
        pixels: IntArray,
        width: Int,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
        color: Int,
    ) {
        for (y in top until bottom) {
            val row = y * width
            for (x in left until right) {
                pixels[row + x] = color
            }
        }
    }

    @Test
    fun whiteOuterBorder_isTrimmedToContent() {
        val w = 100
        val h = 80
        val pixels = IntArray(w * h) { white }
        fillRect(pixels, w, left = 12, top = 8, right = 88, bottom = 72, color = contentBlue)

        val bounds = BorderCropFilter.findContentBounds(pixels, w, h)
        assertNotNull(bounds)
        bounds!!
        assertEquals(12, bounds.left)
        assertEquals(8, bounds.top)
        assertEquals(88, bounds.right)
        assertEquals(72, bounds.bottom)
    }

    @Test
    fun blackLetterboxBorder_isTrimmedToContent() {
        val w = 120
        val h = 100
        val pixels = IntArray(w * h) { black }
        fillRect(pixels, w, left = 10, top = 16, right = 110, bottom = 84, color = contentGreen)

        val bounds = BorderCropFilter.findContentBounds(pixels, w, h)
        assertNotNull(bounds)
        bounds!!
        assertEquals(10, bounds.left)
        assertEquals(16, bounds.top)
        assertEquals(110, bounds.right)
        assertEquals(84, bounds.bottom)
    }

    @Test
    fun nestedWhiteAroundBlackAroundContent_isRecursivelyCropped() {
        val w = 120
        val h = 100
        val pixels = IntArray(w * h) { white }
        // Inner black frame
        fillRect(pixels, w, left = 10, top = 10, right = 110, bottom = 90, color = black)
        // Actual content
        fillRect(pixels, w, left = 22, top = 18, right = 98, bottom = 82, color = contentBlue)

        val bounds = BorderCropFilter.findContentBounds(pixels, w, h)
        assertNotNull(bounds)
        bounds!!
        assertEquals(22, bounds.left)
        assertEquals(18, bounds.top)
        assertEquals(98, bounds.right)
        assertEquals(82, bounds.bottom)
        assertTrue("Expected recursive peel passes >= 1, got ${bounds.recursionPasses}", bounds.recursionPasses >= 1)
    }

    @Test
    fun alternatingEdges_revealAndTrimInnerBorderInLaterPass() {
        val w = 100
        val h = 100
        val pixels = IntArray(w * h) { contentBlue }
        // Top/bottom have white outer frame extending across full width.
        fillRect(pixels, w, left = 0, top = 0, right = 100, bottom = 10, color = white)
        fillRect(pixels, w, left = 0, top = 90, right = 100, bottom = 100, color = white)
        // Left/right have black pillars inside top..bottom.
        fillRect(pixels, w, left = 0, top = 10, right = 15, bottom = 90, color = black)
        fillRect(pixels, w, left = 85, top = 10, right = 100, bottom = 90, color = black)
        // Add a second inner white frame only inside [15..85) x [10..90) so pass 2 peels it.
        fillRect(pixels, w, left = 15, top = 10, right = 85, bottom = 16, color = white)
        fillRect(pixels, w, left = 15, top = 84, right = 85, bottom = 90, color = white)

        val bounds = BorderCropFilter.findContentBounds(pixels, w, h)
        assertNotNull(bounds)
        bounds!!
        assertEquals(15, bounds.left)
        assertEquals(16, bounds.top)
        assertEquals(85, bounds.right)
        assertEquals(84, bounds.bottom)
        assertTrue("Expected at least 2 recursion passes, got ${bounds.recursionPasses}", bounds.recursionPasses >= 2)
    }

    @Test
    fun mixedBlackAndWhiteStripedRow_isNotCropped() {
        val w = 80
        val h = 80
        val pixels = IntArray(w * h) { idx ->
            val x = idx % w
            val y = idx / w
            // Textured interior/edges so only the top zebra border is tested.
            if ((x / 8 + y / 8) % 2 == 0) contentBlue else contentGreen
        }
        // Alternating black/white zebra border at top (50% black, 50% white).
        for (y in 0 until 8) {
            for (x in 0 until w) {
                pixels[y * w + x] = if (x % 2 == 0) black else white
            }
        }
        val bounds = BorderCropFilter.findContentBounds(pixels, w, h)
        assertNull("Mixed black/white row must not be treated as uniform border", bounds)
    }

    @Test
    fun solidWhiteOrBlackImage_returnsNull() {
        val w = 64
        val h = 64
        val allWhite = IntArray(w * h) { white }
        val allBlack = IntArray(w * h) { black }

        assertNull(BorderCropFilter.findContentBounds(allWhite, w, h))
        assertNull(BorderCropFilter.findContentBounds(allBlack, w, h))
    }

    @Test
    fun noBorders_returnsNull() {
        val w = 60
        val h = 60
        val pixels = IntArray(w * h) { contentGreen }
        assertNull(BorderCropFilter.findContentBounds(pixels, w, h, BorderCropConfig()))
    }

    @Test
    fun remapNormalizedRect_handlesInteriorPartialAndTrimmedAwayRects() {
        val bounds = ContentBounds(left = 100, top = 50, right = 900, bottom = 450) // 800 x 400 inside 1000 x 500

        // Fully interior rect: [200..600) x [150..350) -> in cropped [100..500) x [100..300)
        val interior = NormalizedFocusRect(0.2f, 0.3f, 0.4f, 0.4f)
        val remappedInterior = BorderCropFilter.remapNormalizedRect(interior, bounds, 1000, 500)
        assertNotNull(remappedInterior)
        assertEquals(0.125f, remappedInterior!!.x, 0.001f)
        assertEquals(0.25f, remappedInterior.y, 0.001f)
        assertEquals(0.50f, remappedInterior.width, 0.001f)
        assertEquals(0.50f, remappedInterior.height, 0.001f)

        // Partially trimmed rect overlapping left border: [0..300) x [150..350) -> [100..300) x [150..350)
        val partial = NormalizedFocusRect(0.0f, 0.3f, 0.3f, 0.4f)
        val remappedPartial = BorderCropFilter.remapNormalizedRect(partial, bounds, 1000, 500)
        assertNotNull(remappedPartial)
        assertEquals(0.0f, remappedPartial!!.x, 0.001f)
        assertEquals(0.25f, remappedPartial.width, 0.001f)

        // Entirely inside trimmed top border
        val trimmedOut = NormalizedFocusRect(0.2f, 0.0f, 0.3f, 0.08f)
        assertNull(BorderCropFilter.remapNormalizedRect(trimmedOut, bounds, 1000, 500))
    }

    @Test
    fun tintedGrayAndNearlyConstantHueBorders_areTrimmed() {
        val w = 120
        val h = 100
        // Subtle charcoal/slate border with slight gradient inside neutral/RGB tolerance
        val pixels = IntArray(w * h) { idx ->
            val x = idx % w
            val y = idx / w
            val shade = 34 + ((x + y) % 12)
            rgb(shade, shade + 4, shade + 10)
        }
        fillRect(pixels, w, left = 14, top = 12, right = 106, bottom = 88, color = rgb(245, 210, 40))

        val grayBounds = BorderCropFilter.findContentBounds(pixels, w, h)
        assertNotNull(grayBounds)
        assertEquals(14, grayBounds!!.left)
        assertEquals(12, grayBounds.top)
        assertEquals(106, grayBounds.right)
        assertEquals(88, grayBounds.bottom)

        // Nearly-constant blue hue border with gentle shading (two blues within ~8 degrees hue & ~0.16 value)
        val bluePixels = IntArray(w * h) { idx ->
            val x = idx % w
            if (x < w / 2) rgb(36, 98, 178) else rgb(54, 128, 206)
        }
        fillRect(bluePixels, w, left = 16, top = 14, right = 104, bottom = 86, color = rgb(220, 70, 50))

        val hueBounds = BorderCropFilter.findContentBounds(bluePixels, w, h)
        assertNotNull(hueBounds)
        assertEquals(16, hueBounds!!.left)
        assertEquals(14, hueBounds.top)
        assertEquals(104, hueBounds.right)
        assertEquals(86, hueBounds.bottom)
    }

    @Test
    fun redHueWraparoundAndNestedColoredBorders_areRecursivelyTrimmed() {
        val w = 120
        val h = 100
        // Outer border mixes red near 356° (210, 36, 48) and 6° (210, 52, 36)
        val pixels = IntArray(w * h) { idx ->
            if ((idx % w) % 2 == 0) rgb(210, 36, 48) else rgb(210, 52, 36)
        }
        // Inner dark-slate frame
        fillRect(pixels, w, left = 8, top = 8, right = 112, bottom = 92, color = rgb(40, 48, 58))
        // Actual content
        fillRect(pixels, w, left = 20, top = 16, right = 100, bottom = 84, color = contentGreen)

        val bounds = BorderCropFilter.findContentBounds(pixels, w, h)
        assertNotNull(bounds)
        assertEquals(20, bounds!!.left)
        assertEquals(16, bounds.top)
        assertEquals(100, bounds.right)
        assertEquals(84, bounds.bottom)
        assertTrue("Expected recursive peel passes >= 1", bounds.recursionPasses >= 1)
    }

    @Test
    fun solidColoredSlideAndMixedColorStripes_areNotCropped() {
        val w = 64
        val h = 64
        val solidTeal = IntArray(w * h) { rgb(30, 140, 150) }
        assertNull(BorderCropFilter.findContentBounds(solidTeal, w, h))

        val striped = IntArray(w * h) { idx ->
            val x = idx % w
            val y = idx / w
            if ((x / 8 + y / 8) % 2 == 0) contentGreen else contentBlue
        }
        for (y in 0 until 10) {
            for (x in 0 until w) {
                striped[y * w + x] = if (x % 2 == 0) rgb(220, 40, 40) else rgb(40, 80, 220)
            }
        }
        assertNull(BorderCropFilter.findContentBounds(striped, w, h))
    }
}
