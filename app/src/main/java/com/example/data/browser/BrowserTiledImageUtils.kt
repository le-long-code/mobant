package com.example.data.browser

import java.net.URI
import java.util.Locale

enum class TileAxisOrder(val label: String, val shortLabel: String) {
    ROW_X_COL("Row × Col", "R×C"),
    COL_X_ROW("Col × Row", "C×R"),
    ;

    fun toggle(): TileAxisOrder = when (this) {
        ROW_X_COL -> COL_X_ROW
        COL_X_ROW -> ROW_X_COL
    }
}

data class BrowserTileEntry(
    val url: String,
    val baseDirUrl: String,
    val fileName: String,
    val firstCoord: Int,
    val secondCoord: Int,
    val suffixDigits: String,
    val extension: String,
    val source: BrowserMediaSource = BrowserMediaSource.DOM,
    val discoveredAtMs: Long = 0L,
) {
    val rawCoordPair: Pair<Int, Int> get() = firstCoord to secondCoord
}

data class BrowserTiledImageGroup(
    val groupId: String,
    val displayTitle: String,
    val baseDirUrl: String,
    val extension: String,
    val tiles: List<BrowserTileEntry>,
    val axisOrder: TileAxisOrder = TileAxisOrder.ROW_X_COL,
    val nominalTileSizePx: Int = BrowserTiledImageUtils.DEFAULT_TILE_SIZE_PX,
    val source: BrowserMediaSource = BrowserMediaSource.DOM,
    val suffixHint: String = "",
    val firstDiscoveredAtMs: Long = 0L,
    val lastUpdatedAtMs: Long = 0L,
) {
    fun rowOf(tile: BrowserTileEntry): Int = when (axisOrder) {
        TileAxisOrder.ROW_X_COL -> tile.firstCoord
        TileAxisOrder.COL_X_ROW -> tile.secondCoord
    }

    fun colOf(tile: BrowserTileEntry): Int = when (axisOrder) {
        TileAxisOrder.ROW_X_COL -> tile.secondCoord
        TileAxisOrder.COL_X_ROW -> tile.firstCoord
    }

    val minRow: Int get() = tiles.minOfOrNull { rowOf(it) } ?: 0
    val maxRow: Int get() = tiles.maxOfOrNull { rowOf(it) } ?: 0
    val minCol: Int get() = tiles.minOfOrNull { colOf(it) } ?: 0
    val maxCol: Int get() = tiles.maxOfOrNull { colOf(it) } ?: 0

    val gridRows: Int get() = if (tiles.isEmpty()) 0 else (maxRow - minRow + 1).coerceAtLeast(1)
    val gridCols: Int get() = if (tiles.isEmpty()) 0 else (maxCol - minCol + 1).coerceAtLeast(1)

    val uniqueCellCount: Int
        get() = tiles.asSequence().map { rowOf(it) to colOf(it) }.distinct().count()

    val expectedTileCount: Int get() = gridRows * gridCols
    val missingTileCount: Int get() = (expectedTileCount - uniqueCellCount).coerceAtLeast(0)
    val isComplete: Boolean get() = tiles.isNotEmpty() && missingTileCount == 0

    val estimatedWidthPx: Long get() = gridCols.toLong() * nominalTileSizePx.toLong()
    val estimatedHeightPx: Long get() = gridRows.toLong() * nominalTileSizePx.toLong()

    val representativeTileUrl: String
        get() = tiles.minWithOrNull(compareBy<BrowserTileEntry> { rowOf(it) }.thenBy { colOf(it) })?.url.orEmpty()

    val sortedTiles: List<BrowserTileEntry>
        get() = tiles.sortedWith(compareBy<BrowserTileEntry> { rowOf(it) }.thenBy { colOf(it) })
}

/**
 * Pure-Kotlin parser, grouper, and grid-geometry helper for tiled browser images matching
 * `tile_NNxNN_NNNNN.jpeg` (or `.jpg`/`.png`/`.webp`/`.avif`).
 */
object BrowserTiledImageUtils {
    const val DEFAULT_TILE_SIZE_PX = 700
    const val MAX_TILES_PER_GROUP = 1024
    const val MAX_TILE_GROUPS = 24
    const val MAX_TOTAL_BUFFERED_TILES = 4096
    const val MAX_STITCHED_DIMENSION_PX = 16_384
    const val MAX_STITCHED_PIXELS = 48_000_000L

    private val TILE_FILENAME_REGEX = Regex(
        pattern = """^tile_(\d+)x(\d+)_(\d+)\.(jpe?g|png|webp|avif)$""",
        options = setOf(RegexOption.IGNORE_CASE),
    )

    fun isLikelyTileUrl(url: String): Boolean =
        url.contains("tile_", ignoreCase = true) && parseTileUrl(url) != null

    fun parseTileUrl(
        url: String,
        source: BrowserMediaSource = BrowserMediaSource.DOM,
        nowMs: Long = System.currentTimeMillis(),
    ): BrowserTileEntry? {
        val trimmed = url.trim()
        if (!BrowserUrlAndMediaUtils.isSafeWebScheme(trimmed)) return null

        val parsedUri = runCatching { URI(trimmed) }.getOrNull() ?: return null
        val path = parsedUri.rawPath.orEmpty()
        val slashIndex = path.lastIndexOf('/')
        val fileName = if (slashIndex >= 0) path.substring(slashIndex + 1) else path
        val match = TILE_FILENAME_REGEX.matchEntire(fileName) ?: return null

        val firstCoord = match.groupValues[1].toIntOrNull() ?: return null
        val secondCoord = match.groupValues[2].toIntOrNull() ?: return null
        val suffixDigits = match.groupValues[3]
        val extension = match.groupValues[4].lowercase(Locale.ROOT)

        val dirPath = if (slashIndex >= 0) path.substring(0, slashIndex + 1) else "/"
        val scheme = parsedUri.scheme?.lowercase(Locale.ROOT) ?: return null
        val authority = parsedUri.rawAuthority ?: return null
        val baseDirUrl = "$scheme://$authority$dirPath"

        return BrowserTileEntry(
            url = trimmed,
            baseDirUrl = baseDirUrl,
            fileName = fileName,
            firstCoord = firstCoord,
            secondCoord = secondCoord,
            suffixDigits = suffixDigits,
            extension = extension,
            source = source,
            discoveredAtMs = nowMs,
        )
    }

    /**
     * Merges incoming parsed tiles into existing groups.
     *
     * Grouping strategy:
     * - Tiles in the same directory/extension with unique `(firstCoord, secondCoord)` pairs are
     *   grouped together — supporting both constant `NNNNN` IDs and sequential per-tile indexes.
     * - If multiple tiles share the same `(firstCoord, secondCoord)` with different `NNNNN`
     *   suffixes (e.g., multiple images or zoom levels in one folder), they are automatically
     *   separated by `suffixDigits`.
     */
    fun mergeTilesIntoGroups(
        existingGroups: List<BrowserTiledImageGroup>,
        incomingTiles: List<BrowserTileEntry>,
        previousAxisOrders: Map<String, TileAxisOrder> = emptyMap(),
        maxGroups: Int = MAX_TILE_GROUPS,
        maxTilesPerGroup: Int = MAX_TILES_PER_GROUP,
    ): List<BrowserTiledImageGroup> {
        if (incomingTiles.isEmpty()) return existingGroups

        val existingAxisByGroupId = LinkedHashMap<String, TileAxisOrder>()
        existingGroups.forEach { existingAxisByGroupId[it.groupId] = it.axisOrder }
        previousAxisOrders.forEach { (id, order) -> existingAxisByGroupId.putIfAbsent(id, order) }

        val tilesByUrl = LinkedHashMap<String, BrowserTileEntry>()
        existingGroups.forEach { group ->
            group.tiles.forEach { tile -> tilesByUrl[tile.url] = tile }
        }
        for (incoming in incomingTiles) {
            val prev = tilesByUrl[incoming.url]
            if (prev == null) {
                tilesByUrl[incoming.url] = incoming
            } else {
                val mergedSource = when {
                    prev.source == BrowserMediaSource.BOTH || incoming.source == BrowserMediaSource.BOTH -> BrowserMediaSource.BOTH
                    prev.source != incoming.source -> BrowserMediaSource.BOTH
                    else -> prev.source
                }
                val earliest = listOf(prev.discoveredAtMs, incoming.discoveredAtMs)
                    .filter { it > 0L }
                    .minOrNull() ?: 0L
                tilesByUrl[incoming.url] = prev.copy(
                    source = mergedSource,
                    discoveredAtMs = earliest,
                )
            }
        }

        // Bucket first by directory + normalized extension.
        val buckets = LinkedHashMap<String, MutableList<BrowserTileEntry>>()
        for (tile in tilesByUrl.values) {
            val extKey = if (tile.extension == "jpg") "jpeg" else tile.extension
            val bucketKey = "${tile.baseDirUrl}|$extKey"
            buckets.getOrPut(bucketKey) { mutableListOf() }.add(tile)
        }

        val result = mutableListOf<BrowserTiledImageGroup>()
        for ((bucketKey, bucketTiles) in buckets) {
            val hasCoordCollision = hasDuplicateCoordinatesWithDifferentSuffix(bucketTiles)
            if (hasCoordCollision) {
                val bySuffix = bucketTiles.groupBy { it.suffixDigits }
                for ((suffix, subTiles) in bySuffix) {
                    val groupId = "$bucketKey|suffix:$suffix"
                    result.add(
                        buildGroup(
                            groupId = groupId,
                            rawTiles = subTiles.take(maxTilesPerGroup),
                            axisOrder = existingAxisByGroupId[groupId] ?: TileAxisOrder.ROW_X_COL,
                            explicitSuffix = suffix,
                        ),
                    )
                }
            } else {
                result.add(
                    buildGroup(
                        groupId = bucketKey,
                        rawTiles = bucketTiles.take(maxTilesPerGroup),
                        axisOrder = existingAxisByGroupId[bucketKey] ?: TileAxisOrder.ROW_X_COL,
                        explicitSuffix = null,
                    ),
                )
            }
        }

        return result
            .sortedByDescending { it.lastUpdatedAtMs }
            .take(maxGroups)
    }

    private fun hasDuplicateCoordinatesWithDifferentSuffix(tiles: List<BrowserTileEntry>): Boolean {
        val suffixByCoord = HashMap<Pair<Int, Int>, String>(tiles.size)
        for (tile in tiles) {
            val existingSuffix = suffixByCoord.putIfAbsent(tile.rawCoordPair, tile.suffixDigits)
            if (existingSuffix != null && existingSuffix != tile.suffixDigits) {
                return true
            }
        }
        return false
    }

    private fun buildGroup(
        groupId: String,
        rawTiles: List<BrowserTileEntry>,
        axisOrder: TileAxisOrder,
        explicitSuffix: String?,
    ): BrowserTiledImageGroup {
        val first = rawTiles.first()
        val distinctSuffixes = rawTiles.asSequence().map { it.suffixDigits }.distinct().toList()
        val suffixHint = explicitSuffix ?: if (distinctSuffixes.size == 1) distinctSuffixes.first() else ""
        val combinedSource = when {
            rawTiles.any { it.source == BrowserMediaSource.BOTH } -> BrowserMediaSource.BOTH
            rawTiles.any { it.source == BrowserMediaSource.DOM } &&
                rawTiles.any { it.source == BrowserMediaSource.LIVE } -> BrowserMediaSource.BOTH
            rawTiles.any { it.source == BrowserMediaSource.LIVE } -> BrowserMediaSource.LIVE
            else -> BrowserMediaSource.DOM
        }
        val firstTs = rawTiles.mapNotNull { it.discoveredAtMs.takeIf { ts -> ts > 0L } }.minOrNull() ?: 0L
        val lastTs = rawTiles.mapNotNull { it.discoveredAtMs.takeIf { ts -> ts > 0L } }.maxOrNull() ?: firstTs

        val folderName = runCatching {
            URI(first.baseDirUrl).path.orEmpty()
                .trimEnd('/')
                .substringAfterLast('/', "")
        }.getOrDefault("")
            .takeIf { it.isNotBlank() }
            ?: BrowserUrlAndMediaUtils.displayHostFor(first.baseDirUrl)

        val displayTitle = when {
            suffixHint.isNotEmpty() -> "$folderName (#$suffixHint)"
            else -> "$folderName (tiled)"
        }

        return BrowserTiledImageGroup(
            groupId = groupId,
            displayTitle = displayTitle.take(80),
            baseDirUrl = first.baseDirUrl,
            extension = first.extension,
            tiles = rawTiles,
            axisOrder = axisOrder,
            nominalTileSizePx = DEFAULT_TILE_SIZE_PX,
            source = combinedSource,
            suffixHint = suffixHint,
            firstDiscoveredAtMs = firstTs,
            lastUpdatedAtMs = lastTs,
        )
    }

    /**
     * Computes a safe uniform scale factor (<= 1f) so the assembled canvas fits within
     * [maxDimensionPx] per side and [maxPixels] total area without risking OOM.
     */
    fun computeSafeScale(
        fullWidth: Int,
        fullHeight: Int,
        maxDimensionPx: Int = MAX_STITCHED_DIMENSION_PX,
        maxPixels: Long = MAX_STITCHED_PIXELS,
    ): Float {
        if (fullWidth <= 0 || fullHeight <= 0) return 1f
        var scale = 1.0
        val maxSide = maxOf(fullWidth, fullHeight).toDouble()
        if (maxSide > maxDimensionPx) {
            scale = minOf(scale, maxDimensionPx.toDouble() / maxSide)
        }
        val area = fullWidth.toDouble() * fullHeight.toDouble()
        if (area > maxPixels.toDouble()) {
            scale = minOf(scale, kotlin.math.sqrt(maxPixels.toDouble() / area))
        }
        return scale.toFloat().coerceIn(0.05f, 1f)
    }

    fun buildOutputFileName(group: BrowserTiledImageGroup, widthPx: Int, heightPx: Int): String {
        val rawStem = group.displayTitle
            .replace(Regex("""[^A-Za-z0-9._-]+"""), "_")
            .trim('_', '.')
            .ifBlank { "tiled_image" }
            .take(48)
        return "${rawStem}_${group.gridCols}x${group.gridRows}_${widthPx}x${heightPx}.jpg"
    }

    fun formatUrlsForCopy(group: BrowserTiledImageGroup): String =
        group.sortedTiles.joinToString("\n") { it.url }

    /**
     * Read-only one-shot DOM scanner that inspects only `<img>` and CSS `background-image`
     * URLs matching `tile_NNxNN_NNNNN.<ext>` so auto-scan on page updates stays lightweight.
     */
    const val TILE_SCAN_JAVASCRIPT = """
(function() {
  var results = [];
  var seen = {};
  var tileRe = /tile_\d+x\d+_\d+\.(jpe?g|png|webp|avif)(\?|#|$)/i;
  function addUrl(raw) {
    if (!raw || typeof raw !== 'string') return;
    var trimmed = raw.trim();
    if (!/^https?:\/\//i.test(trimmed)) return;
    if (!tileRe.test(trimmed)) return;
    if (seen[trimmed]) return;
    seen[trimmed] = true;
    results.push({ url: trimmed, label: '', kind: 'IMAGE', mime: 'image/jpeg', w: 0, h: 0 });
  }
  function extractCssUrls(bg) {
    if (!bg || bg === 'none' || bg.indexOf('tile_') === -1) return;
    var re = /url\((['"]?)(.*?)\1\)/gi;
    var m;
    while ((m = re.exec(bg)) !== null) {
      try {
        var resolved = new URL(m[2], window.location.href).href;
        addUrl(resolved);
      } catch (e) {}
    }
  }
  document.querySelectorAll('img').forEach(function(el) {
    addUrl(el.currentSrc || el.getAttribute('src') || el.getAttribute('data-src') || el.getAttribute('data-original'));
  });
  var bgNodes = document.querySelectorAll('[style*="tile_"], [style*="background"], [style*="url("]');
  for (var i = 0; i < bgNodes.length && i < 1500; i++) {
    extractCssUrls(bgNodes[i].style && bgNodes[i].style.backgroundImage);
    if (results.length >= 1024) break;
  }
  if (results.length === 0) {
    var candidates = document.querySelectorAll('div, span, figure, section, a');
    for (var j = 0; j < candidates.length && j < 400; j++) {
      var bg = window.getComputedStyle(candidates[j]).backgroundImage;
      if (bg && bg !== 'none') extractCssUrls(bg);
      if (results.length >= 1024) break;
    }
  }
  return JSON.stringify(results.slice(0, 1024));
})();
"""
}
