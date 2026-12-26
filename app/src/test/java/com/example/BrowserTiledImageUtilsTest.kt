package com.example

import com.example.data.browser.BrowserMediaSource
import com.example.data.browser.BrowserTiledImageUtils
import com.example.data.browser.TileAxisOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserTiledImageUtilsTest {

    @Test
    fun parseTileUrl_matchesExpectedPatternAndIgnoresNonTiles() {
        val parsed = BrowserTiledImageUtils.parseTileUrl(
            url = "https://cdn.example.com/gallery/42/tile_02x05_00123.jpeg?token=abc",
            source = BrowserMediaSource.LIVE,
            nowMs = 1000L,
        )
        assertNotNull(parsed)
        parsed!!
        assertEquals(2, parsed.firstCoord)
        assertEquals(5, parsed.secondCoord)
        assertEquals("00123", parsed.suffixDigits)
        assertEquals("jpeg", parsed.extension)
        assertEquals("https://cdn.example.com/gallery/42/", parsed.baseDirUrl)
        assertEquals(BrowserMediaSource.LIVE, parsed.source)

        assertNull(BrowserTiledImageUtils.parseTileUrl("https://cdn.example.com/photo_02x05_00123.jpeg"))
        assertNull(BrowserTiledImageUtils.parseTileUrl("javascript:alert(1)/tile_00x00_00001.jpeg"))
    }

    @Test
    fun mergeTilesIntoGroups_handlesConstantSuffixAsSingleGroupWith700PxEstimate() {
        val tiles = listOf(
            "https://example.com/book1/tile_00x00_00099.jpeg",
            "https://example.com/book1/tile_00x01_00099.jpeg",
            "https://example.com/book1/tile_01x00_00099.jpeg",
            "https://example.com/book1/tile_01x01_00099.jpeg",
            "https://example.com/book1/tile_02x00_00099.jpeg",
            "https://example.com/book1/tile_02x01_00099.jpeg",
        ).mapNotNull { BrowserTiledImageUtils.parseTileUrl(it, BrowserMediaSource.DOM, 500L) }

        val groups = BrowserTiledImageUtils.mergeTilesIntoGroups(emptyList(), tiles)
        assertEquals(1, groups.size)
        val group = groups.first()
        assertTrue(group.isComplete)
        assertEquals(3, group.gridRows)
        assertEquals(2, group.gridCols)
        assertEquals(6, group.uniqueCellCount)
        assertEquals(1400L, group.estimatedWidthPx)
        assertEquals(2100L, group.estimatedHeightPx)
        assertEquals("00099", group.suffixHint)

        val swapped = group.copy(axisOrder = TileAxisOrder.COL_X_ROW)
        assertEquals(2, swapped.gridRows)
        assertEquals(3, swapped.gridCols)
        assertEquals(2100L, swapped.estimatedWidthPx)
        assertEquals(1400L, swapped.estimatedHeightPx)
    }

    @Test
    fun mergeTilesIntoGroups_keepsSequentialPerTileSuffixInSingleGroup() {
        val tiles = listOf(
            "https://example.com/scan/tile_00x00_00001.jpeg",
            "https://example.com/scan/tile_00x01_00002.jpeg",
            "https://example.com/scan/tile_01x00_00003.jpeg",
            "https://example.com/scan/tile_01x01_00004.jpeg",
        ).mapNotNull { BrowserTiledImageUtils.parseTileUrl(it, BrowserMediaSource.LIVE, 900L) }

        val groups = BrowserTiledImageUtils.mergeTilesIntoGroups(emptyList(), tiles)
        assertEquals(1, groups.size)
        assertTrue(groups.first().isComplete)
        assertEquals(4, groups.first().tiles.size)
        assertEquals("", groups.first().suffixHint)
    }

    @Test
    fun mergeTilesIntoGroups_splitsMultipleImagesInSameFolderWhenCoordsCollide() {
        val tiles = listOf(
            "https://example.com/album/tile_00x00_00001.jpeg",
            "https://example.com/album/tile_00x01_00001.jpeg",
            "https://example.com/album/tile_00x00_00002.jpeg",
            "https://example.com/album/tile_00x01_00002.jpeg",
        ).mapNotNull { BrowserTiledImageUtils.parseTileUrl(it, BrowserMediaSource.DOM, 100L) }

        val groups = BrowserTiledImageUtils.mergeTilesIntoGroups(emptyList(), tiles)
        assertEquals(2, groups.size)
        assertEquals(setOf("00001", "00002"), groups.map { it.suffixHint }.toSet())
    }

    @Test
    fun mergeTilesIntoGroups_tracksMissingTilesAndMergesDomPlusLiveSource() {
        val dom = listOfNotNull(
            BrowserTiledImageUtils.parseTileUrl(
                "https://example.com/map/tile_00x00_00001.jpeg",
                BrowserMediaSource.DOM,
                100L,
            ),
        )
        val initial = BrowserTiledImageUtils.mergeTilesIntoGroups(emptyList(), dom)
        val live = listOfNotNull(
            BrowserTiledImageUtils.parseTileUrl(
                "https://example.com/map/tile_00x00_00001.jpeg",
                BrowserMediaSource.LIVE,
                200L,
            ),
            BrowserTiledImageUtils.parseTileUrl(
                "https://example.com/map/tile_01x01_00001.jpeg",
                BrowserMediaSource.LIVE,
                300L,
            ),
        )
        val merged = BrowserTiledImageUtils.mergeTilesIntoGroups(initial, live)
        assertEquals(1, merged.size)
        val group = merged.first()
        assertEquals(BrowserMediaSource.BOTH, group.source)
        assertFalse(group.isComplete)
        assertEquals(4, group.expectedTileCount)
        assertEquals(2, group.missingTileCount)
    }

    @Test
    fun computeSafeScale_capsOversizedCanvases() {
        assertEquals(1f, BrowserTiledImageUtils.computeSafeScale(2800, 2100), 0.001f)
        val scaledLarge = BrowserTiledImageUtils.computeSafeScale(20_000, 10_000)
        assertTrue(scaledLarge < 0.6f)
        assertTrue(20_000 * scaledLarge <= BrowserTiledImageUtils.MAX_STITCHED_DIMENSION_PX + 1f)
        val areaAfterScale = (20_000f * scaledLarge) * (10_000f * scaledLarge)
        assertTrue(areaAfterScale <= BrowserTiledImageUtils.MAX_STITCHED_PIXELS + 1_000f)
    }
}
