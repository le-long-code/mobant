package com.example.data.browser

import kotlin.math.ceil
import kotlin.math.sqrt
import org.json.JSONArray
import org.json.JSONObject

enum class TileFillDirection(val label: String, val shortLabel: String) {
    ROW_MAJOR("Row by Row (L→R, T→B)", "L→R T→B"),
    COL_MAJOR("Column by Column (T→B, L→R)", "T→B L→R"),
    ROW_MAJOR_RTL("Row by Row (R→L, T→B)", "R→L T→B"),
    ROW_MAJOR_BTT("Row by Row (L→R, B→T)", "L→R B→T"),
    SERPENTINE_ROWS("Zigzag Rows", "Zigzag"),
    ;

    companion object {
        fun fromStored(raw: String?): TileFillDirection =
            entries.firstOrNull { it.name == raw } ?: ROW_MAJOR
    }
}

enum class TileSortMode(val label: String, val shortLabel: String) {
    COORDS_ROW_COL("Coords (A×B)", "A×B"),
    COORDS_COL_ROW("Coords (B×A)", "B×A"),
    SUFFIX_NUMERIC("Trailing ID (NNNNN)", "ID #"),
    FILENAME_ASC("Filename A→Z", "Name"),
    DOM_ORDER("DOM / Capture Order", "DOM"),
    CUSTOM_ORDER("Manual Slot Order", "Manual"),
    ;

    companion object {
        fun fromStored(raw: String?): TileSortMode =
            entries.firstOrNull { it.name == raw } ?: COORDS_ROW_COL
    }
}

/**
 * Reusable tile composition preset persisted locally in DataStore so users can apply
 * a known layout (including flips, fill direction, overlap, and exact manual slot swaps)
 * across future tiled images from the same site.
 */
data class TilePatternPreset(
    val id: String,
    val name: String,
    val hostHint: String = "",
    val gridCols: Int = 0, // 0 = auto
    val gridRows: Int = 0, // 0 = auto
    val sortMode: TileSortMode = TileSortMode.COORDS_ROW_COL,
    val fillDirection: TileFillDirection = TileFillDirection.ROW_MAJOR,
    val flipHorizontal: Boolean = false,
    val flipVertical: Boolean = false,
    val reverseSequence: Boolean = false,
    val tileWidthPx: Int = BrowserTiledImageUtils.DEFAULT_TILE_SIZE_PX,
    val tileHeightPx: Int = BrowserTiledImageUtils.DEFAULT_TILE_SIZE_PX,
    val gapOrOverlapPx: Int = 0,
    val globalTileRotationDeg: Int = 0,
    val outputRotationDeg: Int = 0,
    val slotPermutation: List<Int> = emptyList(),
    val slotRotationsDeg: List<Int> = emptyList(),
    val slotFlipH: List<Boolean> = emptyList(),
    val slotFlipV: List<Boolean> = emptyList(),
    val createdAtMs: Long = System.currentTimeMillis(),
)

data class ComposerSourceTile(
    val url: String,
    val fileName: String,
    val firstCoord: Int? = null,
    val secondCoord: Int? = null,
    val suffixNumeric: Long? = null,
    val originalIndex: Int = 0,
)

data class ManualTileComposerSession(
    val sessionId: String,
    val title: String,
    val hostHint: String,
    val sourcePageUrl: String,
    val sourceTiles: List<ComposerSourceTile>,
    val gridCols: Int,
    val gridRows: Int,
    val sortMode: TileSortMode,
    val fillDirection: TileFillDirection,
    val flipHorizontal: Boolean = false,
    val flipVertical: Boolean = false,
    val reverseSequence: Boolean = false,
    val tileWidthPx: Int = BrowserTiledImageUtils.DEFAULT_TILE_SIZE_PX,
    val tileHeightPx: Int = BrowserTiledImageUtils.DEFAULT_TILE_SIZE_PX,
    val gapOrOverlapPx: Int = 0,
    val globalTileRotationDeg: Int = 0,
    val outputRotationDeg: Int = 0,
    /**
     * Maps each visual grid cell `r * gridCols + c` to an index in [sourceTiles], or `-1` for empty.
     */
    val cellToTileIndex: List<Int>,
    /**
     * Optional per-cell extra clockwise rotation (0, 90, 180, 270) applied on top of [globalTileRotationDeg].
     */
    val cellRotationDeg: List<Int> = emptyList(),
    /**
     * Optional per-cell horizontal/vertical image mirror flags applied to the tile content itself.
     */
    val cellFlipH: List<Boolean> = emptyList(),
    val cellFlipV: List<Boolean> = emptyList(),
    val selectedCellIndex: Int? = null,
    val activePatternId: String? = null,
    val activePatternName: String? = null,
    val referenceImagePath: String? = null,
    val referenceImageLabel: String? = null,
    val referenceWidthPx: Int = 0,
    val referenceHeightPx: Int = 0,
    val lastMatchConfidence: Float? = null,
) {
    private val preRotationWidthPx: Int
        get() {
            var total = 0
            val cols = gridCols.coerceAtLeast(1)
            val rows = gridRows.coerceAtLeast(1)
            for (c in 0 until cols) {
                var maxW = tileWidthPx.coerceAtLeast(1)
                var hasTile = false
                for (r in 0 until rows) {
                    val idx = r * cols + c
                    if ((cellToTileIndex.getOrNull(idx) ?: -1) in sourceTiles.indices) {
                        val w = effectiveCellTileWidthPx(idx)
                        if (!hasTile || w > maxW) {
                            maxW = w
                            hasTile = true
                        }
                    }
                }
                total += maxW
                if (c < cols - 1) total = (total + gapOrOverlapPx).coerceAtLeast(1)
            }
            return total.coerceAtLeast(1)
        }

    private val preRotationHeightPx: Int
        get() {
            var total = 0
            val cols = gridCols.coerceAtLeast(1)
            val rows = gridRows.coerceAtLeast(1)
            for (r in 0 until rows) {
                var maxH = tileHeightPx.coerceAtLeast(1)
                var hasTile = false
                for (c in 0 until cols) {
                    val idx = r * cols + c
                    if ((cellToTileIndex.getOrNull(idx) ?: -1) in sourceTiles.indices) {
                        val h = effectiveCellTileHeightPx(idx)
                        if (!hasTile || h > maxH) {
                            maxH = h
                            hasTile = true
                        }
                    }
                }
                total += maxH
                if (r < rows - 1) total = (total + gapOrOverlapPx).coerceAtLeast(1)
            }
            return total.coerceAtLeast(1)
        }

    val estimatedWidthPx: Int
        get() = if (TileComposerMath.normalizeQuarterTurnDeg(outputRotationDeg) % 180 != 0) {
            preRotationHeightPx
        } else {
            preRotationWidthPx
        }

    val estimatedHeightPx: Int
        get() = if (TileComposerMath.normalizeQuarterTurnDeg(outputRotationDeg) % 180 != 0) {
            preRotationWidthPx
        } else {
            preRotationHeightPx
        }

    val assignedTileCount: Int
        get() = cellToTileIndex.count { it in sourceTiles.indices }

    val hasPerCellRotation: Boolean
        get() = cellRotationDeg.any { TileComposerMath.normalizeQuarterTurnDeg(it) != 0 }

    val hasPerCellFlip: Boolean
        get() = cellFlipH.any { it } || cellFlipV.any { it }

    val hasAnyRotation: Boolean
        get() = TileComposerMath.normalizeQuarterTurnDeg(globalTileRotationDeg) != 0 ||
            TileComposerMath.normalizeQuarterTurnDeg(outputRotationDeg) != 0 ||
            hasPerCellRotation

    fun effectiveCellRotationDeg(cellIndex: Int): Int =
        TileComposerMath.normalizeQuarterTurnDeg(globalTileRotationDeg + (cellRotationDeg.getOrNull(cellIndex) ?: 0))

    fun isCellFlippedH(cellIndex: Int): Boolean = cellFlipH.getOrNull(cellIndex) == true

    fun isCellFlippedV(cellIndex: Int): Boolean = cellFlipV.getOrNull(cellIndex) == true

    fun effectiveCellTileWidthPx(cellIndex: Int): Int =
        if (effectiveCellRotationDeg(cellIndex) % 180 != 0) tileHeightPx else tileWidthPx

    fun effectiveCellTileHeightPx(cellIndex: Int): Int =
        if (effectiveCellRotationDeg(cellIndex) % 180 != 0) tileWidthPx else tileHeightPx

    fun toOutputFileName(widthPx: Int = estimatedWidthPx, heightPx: Int = estimatedHeightPx): String {
        val stem = title
            .replace(Regex("""[^A-Za-z0-9._-]+"""), "_")
            .trim('_', '.')
            .ifBlank { "composed_tiles" }
            .take(40)
        return "${stem}_${gridCols}x${gridRows}_${widthPx}x${heightPx}.jpg"
    }

    fun resolveCellUrls(): List<String?> =
        cellToTileIndex.map { idx -> sourceTiles.getOrNull(idx)?.url }

    fun hasCustomSlotPermutation(): Boolean =
        sortMode == TileSortMode.CUSTOM_ORDER || hasPerCellRotation || hasPerCellFlip
}

object TileComposerMath {
    const val MIN_GRID_SIDE = 1
    const val MAX_GRID_SIDE = 40
    const val MAX_SAVED_PATTERNS = 40

    fun normalizeQuarterTurnDeg(degrees: Int): Int {
        val mod = ((degrees % 360) + 360) % 360
        val steps = ((mod + 45) / 90) % 4
        return steps * 90
    }

    fun fromTiledImageGroup(group: BrowserTiledImageGroup, sourcePageUrl: String): ManualTileComposerSession {
        val tiles = group.sortedTiles.mapIndexed { idx, tile ->
            ComposerSourceTile(
                url = tile.url,
                fileName = tile.fileName,
                firstCoord = tile.firstCoord,
                secondCoord = tile.secondCoord,
                suffixNumeric = tile.suffixDigits.toLongOrNull(),
                originalIndex = idx,
            )
        }
        val initialSort = if (group.axisOrder == TileAxisOrder.ROW_X_COL) {
            TileSortMode.COORDS_ROW_COL
        } else {
            TileSortMode.COORDS_COL_ROW
        }
        val cols = group.gridCols.coerceIn(MIN_GRID_SIDE, MAX_GRID_SIDE)
        val rows = group.gridRows.coerceIn(MIN_GRID_SIDE, MAX_GRID_SIDE)
        val baseSession = ManualTileComposerSession(
            sessionId = "tiled_${group.groupId}",
            title = group.displayTitle,
            hostHint = BrowserUrlAndMediaUtils.displayHostFor(sourcePageUrl.ifBlank { group.baseDirUrl }),
            sourcePageUrl = sourcePageUrl,
            sourceTiles = tiles,
            gridCols = cols,
            gridRows = rows,
            sortMode = initialSort,
            fillDirection = TileFillDirection.ROW_MAJOR,
            tileWidthPx = group.nominalTileSizePx,
            tileHeightPx = group.nominalTileSizePx,
            cellToTileIndex = emptyList(),
        )
        return recomputeCells(baseSession)
    }

    fun fromDomComposition(composition: DomContainerComposition, sourcePageUrl: String): ManualTileComposerSession {
        val tiles = composition.tiles.mapIndexed { idx, tile ->
            val parsed = BrowserTiledImageUtils.parseTileUrl(tile.url)
            val fallbackName = BrowserUrlAndMediaUtils.sanitizeDownloadFileName(rawName = null, url = tile.url)
            ComposerSourceTile(
                url = tile.url,
                fileName = parsed?.fileName ?: fallbackName,
                firstCoord = parsed?.firstCoord,
                secondCoord = parsed?.secondCoord,
                suffixNumeric = parsed?.suffixDigits?.toLongOrNull(),
                originalIndex = idx,
            )
        }
        val cols = composition.derivedGridCols.coerceIn(MIN_GRID_SIDE, MAX_GRID_SIDE)
        val rows = composition.derivedGridRows.coerceIn(MIN_GRID_SIDE, MAX_GRID_SIDE)
        val baseSession = ManualTileComposerSession(
            sessionId = "dom_${composition.containerSelector}_${tiles.size}",
            title = composition.containerLabel,
            hostHint = BrowserUrlAndMediaUtils.displayHostFor(sourcePageUrl.ifBlank { composition.representativeTileUrl }),
            sourcePageUrl = sourcePageUrl,
            sourceTiles = tiles,
            gridCols = cols,
            gridRows = rows,
            sortMode = TileSortMode.DOM_ORDER,
            fillDirection = TileFillDirection.ROW_MAJOR,
            tileWidthPx = composition.nominalTileWidthPx.coerceIn(16, 4096),
            tileHeightPx = composition.nominalTileHeightPx.coerceIn(16, 4096),
            cellToTileIndex = emptyList(),
        )
        return recomputeCells(baseSession)
    }

    fun fromMediaCandidates(candidates: List<BrowserMediaCandidate>, sourcePageUrl: String): ManualTileComposerSession {
        val tiles = candidates.mapIndexed { idx, item ->
            val parsed = BrowserTiledImageUtils.parseTileUrl(item.url)
            val fallbackName = BrowserUrlAndMediaUtils.sanitizeDownloadFileName(rawName = null, url = item.url)
            ComposerSourceTile(
                url = item.url,
                fileName = parsed?.fileName ?: fallbackName,
                firstCoord = parsed?.firstCoord,
                secondCoord = parsed?.secondCoord,
                suffixNumeric = parsed?.suffixDigits?.toLongOrNull(),
                originalIndex = idx,
            )
        }
        val (cols, rows) = resolveGridDimensions(tiles.size, 0, 0)
        val nominalW = candidates.mapNotNull { it.widthPx.takeIf { w -> w >= 32 } }.firstOrNull()
            ?: BrowserTiledImageUtils.DEFAULT_TILE_SIZE_PX
        val nominalH = candidates.mapNotNull { it.heightPx.takeIf { h -> h >= 32 } }.firstOrNull()
            ?: BrowserTiledImageUtils.DEFAULT_TILE_SIZE_PX
        val baseSession = ManualTileComposerSession(
            sessionId = "media_${tiles.size}_${System.currentTimeMillis()}",
            title = "selected_tiles",
            hostHint = BrowserUrlAndMediaUtils.displayHostFor(sourcePageUrl),
            sourcePageUrl = sourcePageUrl,
            sourceTiles = tiles,
            gridCols = cols,
            gridRows = rows,
            sortMode = if (tiles.any { it.firstCoord != null }) TileSortMode.COORDS_ROW_COL else TileSortMode.DOM_ORDER,
            fillDirection = TileFillDirection.ROW_MAJOR,
            tileWidthPx = nominalW,
            tileHeightPx = nominalH,
            cellToTileIndex = emptyList(),
        )
        return recomputeCells(baseSession)
    }

    fun resolveGridDimensions(tileCount: Int, explicitCols: Int, explicitRows: Int): Pair<Int, Int> {
        val safeCount = tileCount.coerceAtLeast(1)
        return when {
            explicitCols > 0 && explicitRows > 0 ->
                explicitCols.coerceIn(MIN_GRID_SIDE, MAX_GRID_SIDE) to
                    explicitRows.coerceIn(MIN_GRID_SIDE, MAX_GRID_SIDE)
            explicitCols > 0 -> {
                val c = explicitCols.coerceIn(MIN_GRID_SIDE, MAX_GRID_SIDE)
                val r = ceil(safeCount.toDouble() / c.toDouble()).toInt().coerceIn(MIN_GRID_SIDE, MAX_GRID_SIDE)
                c to r
            }
            explicitRows > 0 -> {
                val r = explicitRows.coerceIn(MIN_GRID_SIDE, MAX_GRID_SIDE)
                val c = ceil(safeCount.toDouble() / r.toDouble()).toInt().coerceIn(MIN_GRID_SIDE, MAX_GRID_SIDE)
                c to r
            }
            else -> {
                val c = ceil(sqrt(safeCount.toDouble())).toInt().coerceIn(MIN_GRID_SIDE, MAX_GRID_SIDE)
                val r = ceil(safeCount.toDouble() / c.toDouble()).toInt().coerceIn(MIN_GRID_SIDE, MAX_GRID_SIDE)
                c to r
            }
        }
    }

    fun orderedTileIndices(
        sourceTiles: List<ComposerSourceTile>,
        sortMode: TileSortMode,
        reverseSequence: Boolean,
    ): List<Int> {
        val indices = sourceTiles.indices.toList()
        val sorted = when (sortMode) {
            TileSortMode.COORDS_ROW_COL -> indices.sortedWith(
                compareBy<Int> { sourceTiles[it].firstCoord ?: Int.MAX_VALUE }
                    .thenBy { sourceTiles[it].secondCoord ?: Int.MAX_VALUE }
                    .thenBy { sourceTiles[it].suffixNumeric ?: Long.MAX_VALUE }
                    .thenBy { sourceTiles[it].originalIndex },
            )
            TileSortMode.COORDS_COL_ROW -> indices.sortedWith(
                compareBy<Int> { sourceTiles[it].secondCoord ?: Int.MAX_VALUE }
                    .thenBy { sourceTiles[it].firstCoord ?: Int.MAX_VALUE }
                    .thenBy { sourceTiles[it].suffixNumeric ?: Long.MAX_VALUE }
                    .thenBy { sourceTiles[it].originalIndex },
            )
            TileSortMode.SUFFIX_NUMERIC -> indices.sortedWith(
                compareBy<Int> { sourceTiles[it].suffixNumeric ?: Long.MAX_VALUE }
                    .thenBy { sourceTiles[it].fileName.lowercase() }
                    .thenBy { sourceTiles[it].originalIndex },
            )
            TileSortMode.FILENAME_ASC -> indices.sortedWith(
                compareBy<Int> { sourceTiles[it].fileName.lowercase() }
                    .thenBy { sourceTiles[it].originalIndex },
            )
            TileSortMode.DOM_ORDER,
            TileSortMode.CUSTOM_ORDER,
            -> indices.sortedBy { sourceTiles[it].originalIndex }
        }
        return if (reverseSequence) sorted.reversed() else sorted
    }

    fun computeSlotMapping(
        orderedIndices: List<Int>,
        cols: Int,
        rows: Int,
        fillDirection: TileFillDirection,
        flipHorizontal: Boolean,
        flipVertical: Boolean,
    ): List<Int> {
        val totalCells = (cols * rows).coerceAtLeast(1)
        val grid = MutableList(totalCells) { -1 }

        for (seqPos in orderedIndices.indices) {
            if (seqPos >= totalCells) break
            val tileIndex = orderedIndices[seqPos]
            val (baseRow, baseCol) = when (fillDirection) {
                TileFillDirection.ROW_MAJOR -> (seqPos / cols) to (seqPos % cols)
                TileFillDirection.COL_MAJOR -> (seqPos % rows) to (seqPos / rows)
                TileFillDirection.ROW_MAJOR_RTL -> (seqPos / cols) to (cols - 1 - (seqPos % cols))
                TileFillDirection.ROW_MAJOR_BTT -> (rows - 1 - (seqPos / cols)) to (seqPos % cols)
                TileFillDirection.SERPENTINE_ROWS -> {
                    val r = seqPos / cols
                    val cInRow = seqPos % cols
                    val c = if (r % 2 == 1) cols - 1 - cInRow else cInRow
                    r to c
                }
            }
            val finalRow = if (flipVertical) (rows - 1 - baseRow) else baseRow
            val finalCol = if (flipHorizontal) (cols - 1 - baseCol) else baseCol
            if (finalRow in 0 until rows && finalCol in 0 until cols) {
                grid[finalRow * cols + finalCol] = tileIndex
            }
        }
        return grid
    }

    fun recomputeCells(
        session: ManualTileComposerSession,
        preserveCellRotations: Boolean = false,
        preserveCellFlips: Boolean = false,
    ): ManualTileComposerSession {
        val cols = session.gridCols.coerceIn(MIN_GRID_SIDE, MAX_GRID_SIDE)
        val rows = session.gridRows.coerceIn(MIN_GRID_SIDE, MAX_GRID_SIDE)
        val ordered = orderedTileIndices(session.sourceTiles, session.sortMode, session.reverseSequence)
        val mapping = computeSlotMapping(
            orderedIndices = ordered,
            cols = cols,
            rows = rows,
            fillDirection = session.fillDirection,
            flipHorizontal = session.flipHorizontal,
            flipVertical = session.flipVertical,
        )
        val nextRotations = if (preserveCellRotations && session.cellRotationDeg.size == mapping.size) {
            session.cellRotationDeg.map(::normalizeQuarterTurnDeg)
        } else {
            List(mapping.size) { 0 }
        }
        val nextFlipH = if (preserveCellFlips && session.cellFlipH.size == mapping.size) {
            session.cellFlipH
        } else {
            List(mapping.size) { false }
        }
        val nextFlipV = if (preserveCellFlips && session.cellFlipV.size == mapping.size) {
            session.cellFlipV
        } else {
            List(mapping.size) { false }
        }
        return session.copy(
            gridCols = cols,
            gridRows = rows,
            globalTileRotationDeg = normalizeQuarterTurnDeg(session.globalTileRotationDeg),
            outputRotationDeg = normalizeQuarterTurnDeg(session.outputRotationDeg),
            cellToTileIndex = mapping,
            cellRotationDeg = nextRotations,
            cellFlipH = nextFlipH,
            cellFlipV = nextFlipV,
            selectedCellIndex = null,
        )
    }

    fun swapCells(session: ManualTileComposerSession, cellA: Int, cellB: Int): ManualTileComposerSession {
        if (cellA == cellB) return session.copy(selectedCellIndex = null)
        if (cellA !in session.cellToTileIndex.indices || cellB !in session.cellToTileIndex.indices) {
            return session.copy(selectedCellIndex = null)
        }
        val next = session.cellToTileIndex.toMutableList()
        val tmp = next[cellA]
        next[cellA] = next[cellB]
        next[cellB] = tmp

        val nextRot = ensureCellRotationSize(session).toMutableList()
        val tmpRot = nextRot[cellA]
        nextRot[cellA] = nextRot[cellB]
        nextRot[cellB] = tmpRot

        val nextFlipH = ensureCellFlagSize(session.cellFlipH, session.cellToTileIndex.size).toMutableList()
        val tmpFH = nextFlipH[cellA]
        nextFlipH[cellA] = nextFlipH[cellB]
        nextFlipH[cellB] = tmpFH

        val nextFlipV = ensureCellFlagSize(session.cellFlipV, session.cellToTileIndex.size).toMutableList()
        val tmpFV = nextFlipV[cellA]
        nextFlipV[cellA] = nextFlipV[cellB]
        nextFlipV[cellB] = tmpFV

        return session.copy(
            cellToTileIndex = next,
            cellRotationDeg = nextRot,
            cellFlipH = nextFlipH,
            cellFlipV = nextFlipV,
            sortMode = TileSortMode.CUSTOM_ORDER,
            selectedCellIndex = null,
            activePatternId = null,
            activePatternName = null,
        )
    }

    fun rotateCell(
        session: ManualTileComposerSession,
        cellIndex: Int,
        deltaDeg: Int = 90,
    ): ManualTileComposerSession {
        if (cellIndex !in session.cellToTileIndex.indices) return session
        val nextRot = ensureCellRotationSize(session).toMutableList()
        nextRot[cellIndex] = normalizeQuarterTurnDeg(nextRot[cellIndex] + deltaDeg)
        return session.copy(
            cellRotationDeg = nextRot,
            activePatternId = null,
            activePatternName = null,
        )
    }

    fun toggleCellFlipH(
        session: ManualTileComposerSession,
        cellIndex: Int,
    ): ManualTileComposerSession {
        if (cellIndex !in session.cellToTileIndex.indices) return session
        val nextFlipH = ensureCellFlagSize(session.cellFlipH, session.cellToTileIndex.size).toMutableList()
        nextFlipH[cellIndex] = !nextFlipH[cellIndex]
        return session.copy(
            cellFlipH = nextFlipH,
            activePatternId = null,
            activePatternName = null,
        )
    }

    fun toggleCellFlipV(
        session: ManualTileComposerSession,
        cellIndex: Int,
    ): ManualTileComposerSession {
        if (cellIndex !in session.cellToTileIndex.indices) return session
        val nextFlipV = ensureCellFlagSize(session.cellFlipV, session.cellToTileIndex.size).toMutableList()
        nextFlipV[cellIndex] = !nextFlipV[cellIndex]
        return session.copy(
            cellFlipV = nextFlipV,
            activePatternId = null,
            activePatternName = null,
        )
    }

    fun rotateAllTiles(
        session: ManualTileComposerSession,
        deltaDeg: Int = 90,
    ): ManualTileComposerSession = session.copy(
        globalTileRotationDeg = normalizeQuarterTurnDeg(session.globalTileRotationDeg + deltaDeg),
        activePatternId = null,
        activePatternName = null,
    )

    fun rotateOutput(
        session: ManualTileComposerSession,
        deltaDeg: Int = 90,
    ): ManualTileComposerSession = session.copy(
        outputRotationDeg = normalizeQuarterTurnDeg(session.outputRotationDeg + deltaDeg),
        activePatternId = null,
        activePatternName = null,
    )

    private fun ensureCellRotationSize(session: ManualTileComposerSession): List<Int> {
        val size = session.cellToTileIndex.size
        return if (session.cellRotationDeg.size == size) {
            session.cellRotationDeg.map(::normalizeQuarterTurnDeg)
        } else {
            List(size) { idx -> normalizeQuarterTurnDeg(session.cellRotationDeg.getOrNull(idx) ?: 0) }
        }
    }

    private fun ensureCellFlagSize(flags: List<Boolean>, size: Int): List<Boolean> =
        if (flags.size == size) flags else List(size) { idx -> flags.getOrNull(idx) == true }

    fun applyPattern(session: ManualTileComposerSession, pattern: TilePatternPreset): ManualTileComposerSession {
        val (resolvedCols, resolvedRows) = resolveGridDimensions(
            tileCount = session.sourceTiles.size,
            explicitCols = pattern.gridCols,
            explicitRows = pattern.gridRows,
        )
        val totalCells = resolvedCols * resolvedRows
        val normGlobalRot = normalizeQuarterTurnDeg(pattern.globalTileRotationDeg)
        val normOutputRot = normalizeQuarterTurnDeg(pattern.outputRotationDeg)
        val normalizedSlotRotations = if (pattern.slotRotationsDeg.size == totalCells) {
            pattern.slotRotationsDeg.map(::normalizeQuarterTurnDeg)
        } else {
            List(totalCells) { 0 }
        }
        val normalizedFlipH = if (pattern.slotFlipH.size == totalCells) {
            pattern.slotFlipH
        } else {
            List(totalCells) { false }
        }
        val normalizedFlipV = if (pattern.slotFlipV.size == totalCells) {
            pattern.slotFlipV
        } else {
            List(totalCells) { false }
        }
        val canReplayExactPermutation =
            pattern.sortMode == TileSortMode.CUSTOM_ORDER &&
                pattern.slotPermutation.size == totalCells &&
                pattern.slotPermutation.all { it == -1 || it in session.sourceTiles.indices }

        return if (canReplayExactPermutation) {
            session.copy(
                gridCols = resolvedCols,
                gridRows = resolvedRows,
                sortMode = TileSortMode.CUSTOM_ORDER,
                fillDirection = pattern.fillDirection,
                flipHorizontal = pattern.flipHorizontal,
                flipVertical = pattern.flipVertical,
                reverseSequence = pattern.reverseSequence,
                tileWidthPx = pattern.tileWidthPx.coerceIn(16, 4096),
                tileHeightPx = pattern.tileHeightPx.coerceIn(16, 4096),
                gapOrOverlapPx = pattern.gapOrOverlapPx.coerceIn(-100, 100),
                globalTileRotationDeg = normGlobalRot,
                outputRotationDeg = normOutputRot,
                cellToTileIndex = pattern.slotPermutation,
                cellRotationDeg = normalizedSlotRotations,
                cellFlipH = normalizedFlipH,
                cellFlipV = normalizedFlipV,
                selectedCellIndex = null,
                activePatternId = pattern.id,
                activePatternName = pattern.name,
            )
        } else {
            val baseSort = if (pattern.sortMode == TileSortMode.CUSTOM_ORDER) {
                TileSortMode.COORDS_ROW_COL
            } else {
                pattern.sortMode
            }
            val applySlotRotations = pattern.slotRotationsDeg.size == totalCells
            val applySlotFlips = pattern.slotFlipH.size == totalCells || pattern.slotFlipV.size == totalCells
            recomputeCells(
                session.copy(
                    gridCols = resolvedCols,
                    gridRows = resolvedRows,
                    sortMode = baseSort,
                    fillDirection = pattern.fillDirection,
                    flipHorizontal = pattern.flipHorizontal,
                    flipVertical = pattern.flipVertical,
                    reverseSequence = pattern.reverseSequence,
                    tileWidthPx = pattern.tileWidthPx.coerceIn(16, 4096),
                    tileHeightPx = pattern.tileHeightPx.coerceIn(16, 4096),
                    gapOrOverlapPx = pattern.gapOrOverlapPx.coerceIn(-100, 100),
                    globalTileRotationDeg = normGlobalRot,
                    outputRotationDeg = normOutputRot,
                    cellRotationDeg = if (applySlotRotations) normalizedSlotRotations else emptyList(),
                    cellFlipH = if (applySlotFlips) normalizedFlipH else emptyList(),
                    cellFlipV = if (applySlotFlips) normalizedFlipV else emptyList(),
                    activePatternId = pattern.id,
                    activePatternName = pattern.name,
                ),
                preserveCellRotations = applySlotRotations,
                preserveCellFlips = applySlotFlips,
            )
        }
    }

    fun buildPatternFromSession(
        session: ManualTileComposerSession,
        name: String,
        hostHint: String,
        saveExactSlotOrder: Boolean,
        id: String = "pat_${System.currentTimeMillis()}",
    ): TilePatternPreset = TilePatternPreset(
        id = id,
        name = name.trim().ifBlank { "${session.gridCols}×${session.gridRows} Pattern" }.take(48),
        hostHint = hostHint.trim().removePrefix("www.").take(64),
        gridCols = session.gridCols,
        gridRows = session.gridRows,
        sortMode = if (saveExactSlotOrder) TileSortMode.CUSTOM_ORDER else session.sortMode,
        fillDirection = session.fillDirection,
        flipHorizontal = session.flipHorizontal,
        flipVertical = session.flipVertical,
        reverseSequence = session.reverseSequence,
        tileWidthPx = session.tileWidthPx.coerceIn(16, 4096),
        tileHeightPx = session.tileHeightPx.coerceIn(16, 4096),
        gapOrOverlapPx = session.gapOrOverlapPx.coerceIn(-100, 100),
        globalTileRotationDeg = normalizeQuarterTurnDeg(session.globalTileRotationDeg),
        outputRotationDeg = normalizeQuarterTurnDeg(session.outputRotationDeg),
        slotPermutation = if (saveExactSlotOrder) session.cellToTileIndex else emptyList(),
        slotRotationsDeg = if (saveExactSlotOrder && session.hasPerCellRotation) {
            ensureCellRotationSize(session)
        } else {
            emptyList()
        },
        slotFlipH = if (saveExactSlotOrder && session.cellFlipH.any { it }) {
            ensureCellFlagSize(session.cellFlipH, session.cellToTileIndex.size)
        } else {
            emptyList()
        },
        slotFlipV = if (saveExactSlotOrder && session.cellFlipV.any { it }) {
            ensureCellFlagSize(session.cellFlipV, session.cellToTileIndex.size)
        } else {
            emptyList()
        },
        createdAtMs = System.currentTimeMillis(),
    )

    fun encodePatterns(patterns: List<TilePatternPreset>): String {
        val arr = JSONArray()
        patterns.take(MAX_SAVED_PATTERNS).forEach { p ->
            val obj = JSONObject()
            obj.put("id", p.id)
            obj.put("name", p.name)
            obj.put("host", p.hostHint)
            obj.put("cols", p.gridCols)
            obj.put("rows", p.gridRows)
            obj.put("sort", p.sortMode.name)
            obj.put("fill", p.fillDirection.name)
            obj.put("flipH", p.flipHorizontal)
            obj.put("flipV", p.flipVertical)
            obj.put("rev", p.reverseSequence)
            obj.put("tw", p.tileWidthPx)
            obj.put("th", p.tileHeightPx)
            obj.put("gap", p.gapOrOverlapPx)
            obj.put("gRot", normalizeQuarterTurnDeg(p.globalTileRotationDeg))
            obj.put("oRot", normalizeQuarterTurnDeg(p.outputRotationDeg))
            obj.put("ts", p.createdAtMs)
            val perm = JSONArray()
            p.slotPermutation.forEach { perm.put(it) }
            obj.put("perm", perm)
            if (p.slotRotationsDeg.isNotEmpty()) {
                val cRot = JSONArray()
                p.slotRotationsDeg.forEach { cRot.put(normalizeQuarterTurnDeg(it)) }
                obj.put("cRot", cRot)
            }
            if (p.slotFlipH.isNotEmpty()) {
                val cFH = JSONArray()
                p.slotFlipH.forEach { cFH.put(if (it) 1 else 0) }
                obj.put("cFlipH", cFH)
            }
            if (p.slotFlipV.isNotEmpty()) {
                val cFV = JSONArray()
                p.slotFlipV.forEach { cFV.put(if (it) 1 else 0) }
                obj.put("cFlipV", cFV)
            }
            arr.put(obj)
        }
        return arr.toString()
    }

    fun decodePatterns(raw: String?): List<TilePatternPreset> {
        if (raw.isNullOrBlank()) return emptyList()
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        val out = mutableListOf<TilePatternPreset>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val id = obj.optString("id").trim().ifBlank { continue }
            val name = obj.optString("name").trim().ifBlank { continue }
            val permArr = obj.optJSONArray("perm")
            val perm = if (permArr != null) {
                List(permArr.length()) { idx -> permArr.optInt(idx, -1) }
            } else {
                emptyList()
            }
            val cRotArr = obj.optJSONArray("cRot")
            val cRot = if (cRotArr != null) {
                List(cRotArr.length()) { idx -> normalizeQuarterTurnDeg(cRotArr.optInt(idx, 0)) }
            } else {
                emptyList()
            }
            val cFHArr = obj.optJSONArray("cFlipH")
            val cFH = if (cFHArr != null) {
                List(cFHArr.length()) { idx -> cFHArr.optInt(idx, 0) != 0 }
            } else {
                emptyList()
            }
            val cFVArr = obj.optJSONArray("cFlipV")
            val cFV = if (cFVArr != null) {
                List(cFVArr.length()) { idx -> cFVArr.optInt(idx, 0) != 0 }
            } else {
                emptyList()
            }
            out.add(
                TilePatternPreset(
                    id = id,
                    name = name.take(48),
                    hostHint = obj.optString("host").trim().take(64),
                    gridCols = obj.optInt("cols", 0).coerceIn(0, MAX_GRID_SIDE),
                    gridRows = obj.optInt("rows", 0).coerceIn(0, MAX_GRID_SIDE),
                    sortMode = TileSortMode.fromStored(obj.optString("sort")),
                    fillDirection = TileFillDirection.fromStored(obj.optString("fill")),
                    flipHorizontal = obj.optBoolean("flipH", false),
                    flipVertical = obj.optBoolean("flipV", false),
                    reverseSequence = obj.optBoolean("rev", false),
                    tileWidthPx = obj.optInt("tw", BrowserTiledImageUtils.DEFAULT_TILE_SIZE_PX).coerceIn(16, 4096),
                    tileHeightPx = obj.optInt("th", BrowserTiledImageUtils.DEFAULT_TILE_SIZE_PX).coerceIn(16, 4096),
                    gapOrOverlapPx = obj.optInt("gap", 0).coerceIn(-100, 100),
                    globalTileRotationDeg = normalizeQuarterTurnDeg(obj.optInt("gRot", 0)),
                    outputRotationDeg = normalizeQuarterTurnDeg(obj.optInt("oRot", 0)),
                    slotPermutation = perm,
                    slotRotationsDeg = cRot,
                    slotFlipH = cFH,
                    slotFlipV = cFV,
                    createdAtMs = obj.optLong("ts", 0L),
                ),
            )
        }
        return out
    }
}
