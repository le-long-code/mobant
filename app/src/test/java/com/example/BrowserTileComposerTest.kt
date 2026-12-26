package com.example

import com.example.data.browser.BrowserTileReferenceMatcher
import com.example.data.browser.ComposerSourceTile
import com.example.data.browser.ManualTileComposerSession
import com.example.data.browser.RgbPatch
import com.example.data.browser.TileComposerMath
import com.example.data.browser.TileFillDirection
import com.example.data.browser.TileOrientation
import com.example.data.browser.TileSortMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BrowserTileComposerTest {

    private fun sampleTiles(count: Int = 6): List<ComposerSourceTile> =
        (0 until count).map { idx ->
            val r = idx / 3
            val c = idx % 3
            ComposerSourceTile(
                url = "https://example.com/t/$idx.jpeg",
                fileName = "tile_0${r}x0${c}_0000${count - idx}.jpeg",
                firstCoord = r,
                secondCoord = c,
                suffixNumeric = (count - idx).toLong(),
                originalIndex = idx,
            )
        }

    @Test
    fun computeSlotMapping_coversFillDirectionsAndFlips() {
        val ordered = listOf(0, 1, 2, 3, 4, 5)

        assertEquals(
            listOf(0, 1, 2, 3, 4, 5),
            TileComposerMath.computeSlotMapping(ordered, 3, 2, TileFillDirection.ROW_MAJOR, false, false),
        )
        assertEquals(
            listOf(0, 2, 4, 1, 3, 5),
            TileComposerMath.computeSlotMapping(ordered, 3, 2, TileFillDirection.COL_MAJOR, false, false),
        )
        assertEquals(
            listOf(2, 1, 0, 5, 4, 3),
            TileComposerMath.computeSlotMapping(ordered, 3, 2, TileFillDirection.ROW_MAJOR_RTL, false, false),
        )
        assertEquals(
            listOf(3, 4, 5, 0, 1, 2),
            TileComposerMath.computeSlotMapping(ordered, 3, 2, TileFillDirection.ROW_MAJOR_BTT, false, false),
        )
        assertEquals(
            listOf(0, 1, 2, 5, 4, 3),
            TileComposerMath.computeSlotMapping(ordered, 3, 2, TileFillDirection.SERPENTINE_ROWS, false, false),
        )
        assertEquals(
            listOf(5, 4, 3, 2, 1, 0),
            TileComposerMath.computeSlotMapping(ordered, 3, 2, TileFillDirection.ROW_MAJOR, true, true),
        )
    }

    @Test
    fun orderedTileIndices_sortsByCoordsSuffixAndFilename() {
        val tiles = sampleTiles(4)
        // Suffix values are 4, 3, 2, 1 for indices 0, 1, 2, 3
        assertEquals(
            listOf(3, 2, 1, 0),
            TileComposerMath.orderedTileIndices(tiles, TileSortMode.SUFFIX_NUMERIC, reverseSequence = false),
        )
        assertEquals(
            listOf(0, 1, 2, 3),
            TileComposerMath.orderedTileIndices(tiles, TileSortMode.COORDS_ROW_COL, reverseSequence = false),
        )
        assertEquals(
            listOf(3, 2, 1, 0),
            TileComposerMath.orderedTileIndices(tiles, TileSortMode.COORDS_ROW_COL, reverseSequence = true),
        )
    }

    @Test
    fun saveAndReplayPattern_preservesExactManualSwapPermutationAndOverlap() {
        val tiles = sampleTiles(4)
        val initial = TileComposerMath.recomputeCells(
            ManualTileComposerSession(
                sessionId = "s1",
                title = "test_grid",
                hostHint = "example.com",
                sourcePageUrl = "https://example.com/page1",
                sourceTiles = tiles,
                gridCols = 2,
                gridRows = 2,
                sortMode = TileSortMode.COORDS_ROW_COL,
                fillDirection = TileFillDirection.ROW_MAJOR,
                tileWidthPx = 700,
                tileHeightPx = 700,
                gapOrOverlapPx = -2,
                cellToTileIndex = emptyList(),
            ),
        )
        // Manually swap slot 0 and slot 3, producing [3, 1, 2, 0]
        val swapped = TileComposerMath.swapCells(initial, 0, 3)
        assertEquals(listOf(3, 1, 2, 0), swapped.cellToTileIndex)
        assertEquals(TileSortMode.CUSTOM_ORDER, swapped.sortMode)
        // 2*700 + (2-1)*(-2) = 1398
        assertEquals(1398, swapped.estimatedWidthPx)
        assertEquals(1398, swapped.estimatedHeightPx)

        val pattern = TileComposerMath.buildPatternFromSession(
            session = swapped,
            name = "MySite 2x2",
            hostHint = "www.example.com",
            saveExactSlotOrder = true,
            id = "pat_test",
        )
        assertEquals("example.com", pattern.hostHint)

        val encoded = TileComposerMath.encodePatterns(listOf(pattern))
        val decoded = TileComposerMath.decodePatterns(encoded)
        assertEquals(1, decoded.size)
        val restored = decoded.first()
        assertEquals(listOf(3, 1, 2, 0), restored.slotPermutation)
        assertEquals(-2, restored.gapOrOverlapPx)

        // Apply saved pattern to a fresh session with 4 tiles
        val freshTiles = (0 until 4).map { idx ->
            ComposerSourceTile(url = "https://example.com/page2/$idx.jpeg", fileName = "p2_$idx.jpeg", originalIndex = idx)
        }
        val freshSession = TileComposerMath.recomputeCells(
            ManualTileComposerSession(
                sessionId = "s2",
                title = "page2",
                hostHint = "example.com",
                sourcePageUrl = "https://example.com/page2",
                sourceTiles = freshTiles,
                gridCols = 4,
                gridRows = 1,
                sortMode = TileSortMode.DOM_ORDER,
                fillDirection = TileFillDirection.ROW_MAJOR,
                cellToTileIndex = emptyList(),
            ),
        )
        val applied = TileComposerMath.applyPattern(freshSession, restored)
        assertEquals(2, applied.gridCols)
        assertEquals(2, applied.gridRows)
        assertEquals(listOf(3, 1, 2, 0), applied.cellToTileIndex)
        assertEquals(-2, applied.gapOrOverlapPx)
        assertTrue(applied.activePatternName == "MySite 2x2")
    }

    @Test
    fun rotationHelpers_normalizeSwapAndPersistInPatterns() {
        assertEquals(0, TileComposerMath.normalizeQuarterTurnDeg(0))
        assertEquals(90, TileComposerMath.normalizeQuarterTurnDeg(90))
        assertEquals(270, TileComposerMath.normalizeQuarterTurnDeg(-90))
        assertEquals(180, TileComposerMath.normalizeQuarterTurnDeg(540))

        val tiles = sampleTiles(4)
        val initial = TileComposerMath.recomputeCells(
            ManualTileComposerSession(
                sessionId = "rot_s1",
                title = "rot_test",
                hostHint = "example.com",
                sourcePageUrl = "https://example.com/r1",
                sourceTiles = tiles,
                gridCols = 2,
                gridRows = 2,
                sortMode = TileSortMode.COORDS_ROW_COL,
                fillDirection = TileFillDirection.ROW_MAJOR,
                tileWidthPx = 400,
                tileHeightPx = 300,
                cellToTileIndex = emptyList(),
            ),
        )
        assertEquals(800, initial.estimatedWidthPx)
        assertEquals(600, initial.estimatedHeightPx)

        // Rotate all tiles 90° (each tile becomes 300x400 -> 2x2 grid is 600x800)
        val tilesRotated = TileComposerMath.rotateAllTiles(initial, 90)
        assertEquals(90, tilesRotated.globalTileRotationDeg)
        assertEquals(600, tilesRotated.estimatedWidthPx)
        assertEquals(800, tilesRotated.estimatedHeightPx)

        // Rotate whole output 90° -> swaps back to 800x600
        val gridRotated = TileComposerMath.rotateOutput(tilesRotated, 90)
        assertEquals(90, gridRotated.outputRotationDeg)
        assertEquals(800, gridRotated.estimatedWidthPx)
        assertEquals(600, gridRotated.estimatedHeightPx)

        // Rotate slot 0 individually by +90° (total effective = 180°) and swap with slot 2
        val slotRotated = TileComposerMath.rotateCell(gridRotated, 0, 90)
        assertEquals(180, slotRotated.effectiveCellRotationDeg(0))
        assertEquals(90, slotRotated.effectiveCellRotationDeg(2))
        val swapped = TileComposerMath.swapCells(slotRotated, 0, 2)
        assertEquals(90, swapped.effectiveCellRotationDeg(0))
        assertEquals(180, swapped.effectiveCellRotationDeg(2))
        assertTrue(swapped.hasCustomSlotPermutation())

        // Save, encode, decode, and replay onto a fresh session
        val preset = TileComposerMath.buildPatternFromSession(
            session = swapped,
            name = "Rotated 2x2",
            hostHint = "example.com",
            saveExactSlotOrder = true,
            id = "pat_rot",
        )
        val decoded = TileComposerMath.decodePatterns(TileComposerMath.encodePatterns(listOf(preset))).first()
        assertEquals(90, decoded.globalTileRotationDeg)
        assertEquals(90, decoded.outputRotationDeg)
        assertEquals(listOf(0, 0, 90, 0), decoded.slotRotationsDeg)

        val replayed = TileComposerMath.applyPattern(initial, decoded)
        assertEquals(90, replayed.globalTileRotationDeg)
        assertEquals(90, replayed.outputRotationDeg)
        assertEquals(90, replayed.effectiveCellRotationDeg(0))
        assertEquals(180, replayed.effectiveCellRotationDeg(2))

        // Older JSON without rotation keys still decodes cleanly to 0 / empty
        val legacyJson = """[{"id":"old","name":"Old","host":"","cols":2,"rows":2,"sort":"COORDS_ROW_COL","fill":"ROW_MAJOR","flipH":false,"flipV":false,"rev":false,"tw":700,"th":700,"gap":0,"ts":1,"perm":[]}]"""
        val legacy = TileComposerMath.decodePatterns(legacyJson).first()
        assertEquals(0, legacy.globalTileRotationDeg)
        assertEquals(0, legacy.outputRotationDeg)
        assertTrue(legacy.slotRotationsDeg.isEmpty())
        assertTrue(legacy.slotFlipH.isEmpty())
        assertTrue(legacy.slotFlipV.isEmpty())
    }

    @Test
    fun flipHelpers_toggleSwapAndPersistInPatterns() {
        val tiles = sampleTiles(4)
        val initial = TileComposerMath.recomputeCells(
            ManualTileComposerSession(
                sessionId = "flip_s1",
                title = "flip_test",
                hostHint = "example.com",
                sourcePageUrl = "https://example.com/f1",
                sourceTiles = tiles,
                gridCols = 2,
                gridRows = 2,
                sortMode = TileSortMode.COORDS_ROW_COL,
                fillDirection = TileFillDirection.ROW_MAJOR,
                cellToTileIndex = emptyList(),
            ),
        )

        val fh = TileComposerMath.toggleCellFlipH(initial, 0)
        val fhv = TileComposerMath.toggleCellFlipV(fh, 3)
        assertTrue(fhv.isCellFlippedH(0))
        assertTrue(!fhv.isCellFlippedV(0))
        assertTrue(!fhv.isCellFlippedH(3))
        assertTrue(fhv.isCellFlippedV(3))
        assertTrue(fhv.hasPerCellFlip)
        assertTrue(fhv.hasCustomSlotPermutation())

        // Swapping slots 0 and 3 moves each tile's flip flags along with it
        val swapped = TileComposerMath.swapCells(fhv, 0, 3)
        assertTrue(swapped.isCellFlippedV(0))
        assertTrue(!swapped.isCellFlippedH(0))
        assertTrue(swapped.isCellFlippedH(3))
        assertTrue(!swapped.isCellFlippedV(3))

        val preset = TileComposerMath.buildPatternFromSession(
            session = swapped,
            name = "Flipped 2x2",
            hostHint = "example.com",
            saveExactSlotOrder = true,
            id = "pat_flip",
        )
        val decoded = TileComposerMath.decodePatterns(TileComposerMath.encodePatterns(listOf(preset))).first()
        assertEquals(listOf(false, false, false, true), decoded.slotFlipH)
        assertEquals(listOf(true, false, false, false), decoded.slotFlipV)

        val replayed = TileComposerMath.applyPattern(initial, decoded)
        assertTrue(replayed.isCellFlippedV(0))
        assertTrue(replayed.isCellFlippedH(3))
    }

    private fun makeAsymmetricPatch(size: Int, seed: Int): RgbPatch {
        val r = FloatArray(size * size)
        val g = FloatArray(size * size)
        val b = FloatArray(size * size)
        for (y in 0 until size) {
            for (x in 0 until size) {
                val i = y * size + x
                val cornerPulse = if (x < 2 && y < 3) 240f else 0f
                val diagStripe = if ((x * 3 + y * 5 + seed * 7) % 11 < 4) 180f else 20f
                r[i] = ((x * 29 + seed * 53 + cornerPulse.toInt()) % 256).toFloat()
                g[i] = ((y * 37 + seed * 41 + diagStripe.toInt()) % 256).toFloat()
                b[i] = (((x + 2 * y) * 19 + seed * 89) % 256).toFloat()
            }
        }
        return RgbPatch(size, r, g, b)
    }

    @Test
    fun referenceMatcher_recoversScrambledRotatedAndFlippedTiles() {
        val sz = 8
        val refCells = List(4) { idx -> makeAsymmetricPatch(sz, idx + 1) }

        // Inverse orientations so transforming source -> refCells yields exact matches.
        // Slot 0 holds tile 2 rotated 90° CW; Slot 1 holds tile 0 flipped H;
        // Slot 2 holds tile 3 rotated 180°; Slot 3 holds tile 1 flipped H + rotated 270° CW.
        val expectedTiles = listOf(2, 0, 3, 1)
        val expectedOrientations = listOf(
            TileOrientation(rotationDeg = 90, flipH = false),
            TileOrientation(rotationDeg = 0, flipH = true),
            TileOrientation(rotationDeg = 180, flipH = false),
            TileOrientation(rotationDeg = 270, flipH = true),
        )
        // Build inverse patches for each tile so transform(sourceTile, expectedOrient) == refCell.
        val sourceTiles = arrayOfNulls<RgbPatch>(4)
        for (cell in 0 until 4) {
            val targetRef = refCells[cell]
            val targetOrient = expectedOrientations[cell]
            // Find the orientation in ALL_8 whose application followed by targetOrient is identity.
            val inverse = TileOrientation.ALL_8.first { inv ->
                val roundTrip = BrowserTileReferenceMatcher.transformPatch(
                    BrowserTileReferenceMatcher.transformPatch(targetRef, inv),
                    targetOrient,
                )
                BrowserTileReferenceMatcher.patchMatchCost(targetRef, roundTrip) < 1e-6
            }
            val rawTile = BrowserTileReferenceMatcher.transformPatch(targetRef, inverse)
            // Slightly brighten tile to simulate PNG render vs JPEG source difference.
            sourceTiles[expectedTiles[cell]] = RgbPatch(
                sz,
                FloatArray(sz * sz) { (rawTile.r[it] + 8f).coerceAtMost(255f) },
                FloatArray(sz * sz) { (rawTile.g[it] + 5f).coerceAtMost(255f) },
                FloatArray(sz * sz) { (rawTile.b[it] - 4f).coerceAtLeast(0f) },
            )
        }

        val result = BrowserTileReferenceMatcher.solveBestAssignment(
            refCells = refCells,
            tilePatches = sourceTiles.map { it!! },
        )
        assertEquals(4, result.matchedCells)
        assertEquals(expectedTiles, result.cellToTileIndex)
        assertEquals(expectedOrientations.map { it.rotationDeg }, result.cellRotationDeg)
        assertEquals(expectedOrientations.map { it.flipH }, result.cellFlipH)
        assertTrue("Expected high confidence, got ${result.averageConfidence}", result.averageConfidence > 0.95f)
    }
}
