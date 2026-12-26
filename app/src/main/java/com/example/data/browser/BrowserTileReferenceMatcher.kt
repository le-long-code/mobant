package com.example.data.browser

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.coroutineContext
import kotlin.math.abs
import kotlin.math.sqrt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

data class SavedDomRenderReference(
    val absolutePath: String,
    val relativePath: String,
    val fileName: String,
    val widthPx: Int,
    val heightPx: Int,
    val sourcePageUrl: String,
    val capturedAtMs: Long = System.currentTimeMillis(),
)

data class ReferenceMatchProgress(
    val completed: Int,
    val total: Int,
    val stageLabel: String,
)

data class TileOrientation(
    val rotationDeg: Int,
    val flipH: Boolean,
) {
    companion object {
        /**
         * Canonical 8 dihedral (D4) orientations covering every combination of
         * 0/90/180/270 rotation with horizontal and/or vertical flips (since flipV = flipH + 180°).
         */
        val ALL_8: List<TileOrientation> = listOf(
            TileOrientation(0, false),
            TileOrientation(90, false),
            TileOrientation(180, false),
            TileOrientation(270, false),
            TileOrientation(0, true),
            TileOrientation(90, true),
            TileOrientation(180, true),
            TileOrientation(270, true),
        )
    }
}

class RgbPatch(
    val size: Int,
    val r: FloatArray,
    val g: FloatArray,
    val b: FloatArray,
)

data class TileMatchAssignment(
    val cellToTileIndex: List<Int>,
    val cellRotationDeg: List<Int>,
    val cellFlipH: List<Boolean>,
    val averageConfidence: Float,
    val matchedCells: Int,
)

data class ReferenceMatchResult(
    val assignment: TileMatchAssignment?,
    val errorMessage: String = "",
)

/**
 * On-device visual tile matcher that compares downloaded tiles across all 8 dihedral
 * orientations (0/90/180/270 rotation + mirror) against a saved DOM node render image.
 */
object BrowserTileReferenceMatcher {
    const val PATCH_SIZE = 16
    private const val MAX_REF_DECODE_DIM = 1600
    private const val MAX_CONCURRENT_FETCHES = 4
    private const val MAX_SINGLE_TILE_BYTES = 16L * 1024L * 1024L

    private val defaultClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    /**
     * Transforms a square [RgbPatch] by applying horizontal flip first (in local image space),
     * then clockwise rotation by [TileOrientation.rotationDeg] — matching Compose `graphicsLayer`
     * and [BrowserManualComposerStitcher] `Matrix` order identically.
     */
    fun transformPatch(patch: RgbPatch, orientation: TileOrientation): RgbPatch {
        val n = patch.size
        val rot = TileComposerMath.normalizeQuarterTurnDeg(orientation.rotationDeg)
        if (rot == 0 && !orientation.flipH) return patch

        val outR = FloatArray(n * n)
        val outG = FloatArray(n * n)
        val outB = FloatArray(n * n)
        for (sy in 0 until n) {
            for (sx in 0 until n) {
                val srcX = if (orientation.flipH) (n - 1 - sx) else sx
                val srcIdx = sy * n + srcX
                val (dx, dy) = when (rot) {
                    90 -> (n - 1 - sy) to sx
                    180 -> (n - 1 - sx) to (n - 1 - sy)
                    270 -> sy to (n - 1 - sx)
                    else -> sx to sy
                }
                val dstIdx = dy * n + dx
                outR[dstIdx] = patch.r[srcIdx]
                outG[dstIdx] = patch.g[srcIdx]
                outB[dstIdx] = patch.b[srcIdx]
            }
        }
        return RgbPatch(n, outR, outG, outB)
    }

    /**
     * Computes a normalized visual difference cost in `[0.0, 1.0]` (0 = identical) combining
     * mean absolute RGB error with zero-mean normalized cross-correlation (robust against
     * browser rendering gamma/contrast shifts while distinguishing flat solid-color tiles).
     */
    fun patchMatchCost(ref: RgbPatch, candidate: RgbPatch): Double {
        val len = ref.r.size
        if (len == 0 || len != candidate.r.size) return 1.0

        var sumAbsDiff = 0.0
        var meanRR = 0.0
        var meanRG = 0.0
        var meanRB = 0.0
        var meanCR = 0.0
        var meanCG = 0.0
        var meanCB = 0.0

        for (i in 0 until len) {
            val rr = ref.r[i].toDouble()
            val rg = ref.g[i].toDouble()
            val rb = ref.b[i].toDouble()
            val cr = candidate.r[i].toDouble()
            val cg = candidate.g[i].toDouble()
            val cb = candidate.b[i].toDouble()
            sumAbsDiff += abs(rr - cr) + abs(rg - cg) + abs(rb - cb)
            meanRR += rr
            meanRG += rg
            meanRB += rb
            meanCR += cr
            meanCG += cg
            meanCB += cb
        }

        val maeNorm = (sumAbsDiff / (len * 3.0 * 255.0)).coerceIn(0.0, 1.0)
        meanRR /= len
        meanRG /= len
        meanRB /= len
        meanCR /= len
        meanCG /= len
        meanCB /= len

        var varR = 0.0
        var varC = 0.0
        var cov = 0.0
        for (i in 0 until len) {
            val drR = ref.r[i] - meanRR
            val drG = ref.g[i] - meanRG
            val drB = ref.b[i] - meanRB
            val dcR = candidate.r[i] - meanCR
            val dcG = candidate.g[i] - meanCG
            val dcB = candidate.b[i] - meanCB
            varR += drR * drR + drG * drG + drB * drB
            varC += dcR * dcR + dcG * dcG + dcB * dcB
            cov += drR * dcR + drG * dcG + drB * dcB
        }

        val minVariance = len * 3.0 * 24.0
        if (varR < minVariance || varC < minVariance) {
            return maeNorm
        }
        val ncc = (cov / sqrt(varR * varC)).coerceIn(-1.0, 1.0)
        val nccCost = (1.0 - ncc) * 0.5
        return (0.55 * nccCost + 0.45 * maeNorm).coerceIn(0.0, 1.0)
    }

    /**
     * Solves a 1-to-1 assignment of [tilePatches] into [refCells] across [orientations] using
     * global minimum-cost greedy pairing followed by pairwise 2-opt swap refinement.
     */
    fun solveBestAssignment(
        refCells: List<RgbPatch>,
        tilePatches: List<RgbPatch>,
        orientations: List<TileOrientation> = TileOrientation.ALL_8,
    ): TileMatchAssignment {
        val cellCount = refCells.size
        val tileCount = tilePatches.size
        if (cellCount == 0 || tileCount == 0) {
            return TileMatchAssignment(
                cellToTileIndex = List(cellCount) { -1 },
                cellRotationDeg = List(cellCount) { 0 },
                cellFlipH = List(cellCount) { false },
                averageConfidence = 0f,
                matchedCells = 0,
            )
        }

        // Precompute transformed variants once per tile for fast matching.
        val variantsByTile = Array(tileCount) { tIdx ->
            val src = tilePatches[tIdx]
            Array(orientations.size) { oIdx -> transformPatch(src, orientations[oIdx]) }
        }

        val bestCost = Array(cellCount) { DoubleArray(tileCount) { 1.0 } }
        val bestOrient = Array(cellCount) { IntArray(tileCount) }

        data class CandidateEdge(val cellIdx: Int, val tileIdx: Int, val cost: Double)

        val edges = ArrayList<CandidateEdge>(cellCount * tileCount)
        for (cIdx in 0 until cellCount) {
            val ref = refCells[cIdx]
            for (tIdx in 0 until tileCount) {
                var minCost = Double.MAX_VALUE
                var minO = 0
                val variants = variantsByTile[tIdx]
                for (oIdx in variants.indices) {
                    val cost = patchMatchCost(ref, variants[oIdx])
                    if (cost < minCost) {
                        minCost = cost
                        minO = oIdx
                    }
                }
                bestCost[cIdx][tIdx] = minCost
                bestOrient[cIdx][tIdx] = minO
                edges.add(CandidateEdge(cIdx, tIdx, minCost))
            }
        }

        edges.sortBy { it.cost }

        val assignedTile = IntArray(cellCount) { -1 }
        val tileUsed = BooleanArray(tileCount)
        for (edge in edges) {
            if (assignedTile[edge.cellIdx] == -1 && !tileUsed[edge.tileIdx]) {
                assignedTile[edge.cellIdx] = edge.tileIdx
                tileUsed[edge.tileIdx] = true
            }
        }

        // 2-opt refinement swaps paired tiles whenever total matching cost improves.
        val maxPasses = 4
        for (pass in 0 until maxPasses) {
            var improved = false
            for (a in 0 until cellCount) {
                val ta = assignedTile[a]
                if (ta == -1) continue
                for (b in (a + 1) until cellCount) {
                    val tb = assignedTile[b]
                    if (tb == -1) continue
                    val currentSum = bestCost[a][ta] + bestCost[b][tb]
                    val swappedSum = bestCost[a][tb] + bestCost[b][ta]
                    if (swappedSum + 1e-4 < currentSum) {
                        assignedTile[a] = tb
                        assignedTile[b] = ta
                        improved = true
                    }
                }
            }
            if (!improved) break
        }

        // Also check if any unassigned tile improves an assigned cell.
        val usedAfter = BooleanArray(tileCount)
        for (t in assignedTile) {
            if (t >= 0) usedAfter[t] = true
        }
        for (c in 0 until cellCount) {
            val curTile = assignedTile[c]
            val curCost = if (curTile >= 0) bestCost[c][curTile] else Double.MAX_VALUE
            var pick = -1
            var pickCost = curCost
            for (t in 0 until tileCount) {
                if (!usedAfter[t] && bestCost[c][t] + 1e-4 < pickCost) {
                    pick = t
                    pickCost = bestCost[c][t]
                }
            }
            if (pick >= 0) {
                if (curTile >= 0) usedAfter[curTile] = false
                assignedTile[c] = pick
                usedAfter[pick] = true
            }
        }

        var sumCost = 0.0
        var matched = 0
        val outRot = IntArray(cellCount)
        val outFlipH = BooleanArray(cellCount)
        for (c in 0 until cellCount) {
            val t = assignedTile[c]
            if (t >= 0) {
                val o = orientations[bestOrient[c][t]]
                outRot[c] = TileComposerMath.normalizeQuarterTurnDeg(o.rotationDeg)
                outFlipH[c] = o.flipH
                sumCost += bestCost[c][t]
                matched++
            }
        }

        val avgConf = if (matched > 0) (1.0 - sumCost / matched).coerceIn(0.0, 1.0).toFloat() else 0f
        return TileMatchAssignment(
            cellToTileIndex = assignedTile.toList(),
            cellRotationDeg = outRot.toList(),
            cellFlipH = outFlipH.toList(),
            averageConfidence = avgConf,
            matchedCells = matched,
        )
    }

    /**
     * Downloads each source tile in [session], compares all 8 orientations against the sliced
     * [referenceFile], and returns the optimal 1-to-1 layout assignment.
     */
    suspend fun matchSessionToReference(
        session: ManualTileComposerSession,
        referenceFile: File,
        cacheParentDir: File,
        cookieHeader: String?,
        userAgent: String?,
        client: OkHttpClient = defaultClient,
        onProgress: (ReferenceMatchProgress) -> Unit = {},
    ): ReferenceMatchResult = withContext(Dispatchers.IO) {
        if (!referenceFile.exists() || !referenceFile.isFile) {
            return@withContext ReferenceMatchResult(null, "Reference render image was not found.")
        }
        val cols = session.gridCols.coerceAtLeast(1)
        val rows = session.gridRows.coerceAtLeast(1)
        val sourceTiles = session.sourceTiles
        if (sourceTiles.isEmpty()) {
            return@withContext ReferenceMatchResult(null, "No tiles available to match.")
        }

        val tempDir = File(cacheParentDir, "tile_match_${System.nanoTime()}").apply { mkdirs() }
        var refBitmap: Bitmap? = null
        try {
            onProgress(ReferenceMatchProgress(0, sourceTiles.size, "Reading reference render…"))
            refBitmap = decodeBoundedBitmap(referenceFile, MAX_REF_DECODE_DIM)
                ?: return@withContext ReferenceMatchResult(null, "Could not decode reference render image.")

            val refCells = sliceBitmapIntoPatches(refBitmap, cols, rows, PATCH_SIZE)
            refBitmap.recycle()
            refBitmap = null

            val totalTiles = sourceTiles.size
            val doneCount = AtomicInteger(0)
            val semaphore = Semaphore(MAX_CONCURRENT_FETCHES)
            onProgress(ReferenceMatchProgress(0, totalTiles, "Fetching 0/$totalTiles tiles…"))

            val tilePatches = coroutineScope {
                sourceTiles.mapIndexed { idx, tile ->
                    async {
                        semaphore.withPermit {
                            coroutineContext.ensureActive()
                            val outFile = File(tempDir, "m_$idx.img")
                            val ok = downloadTileToFile(
                                url = tile.url,
                                targetFile = outFile,
                                cookieHeader = cookieHeader,
                                userAgent = userAgent,
                                refererUrl = session.sourcePageUrl,
                                client = client,
                            )
                            val done = doneCount.incrementAndGet()
                            onProgress(ReferenceMatchProgress(done, totalTiles, "Fetching $done/$totalTiles tiles…"))
                            if (!ok) {
                                null
                            } else {
                                val bmp = decodeBoundedBitmap(outFile, PATCH_SIZE * 4)
                                outFile.delete()
                                if (bmp == null) {
                                    null
                                } else {
                                    try {
                                        bitmapToPatch(bmp, PATCH_SIZE)
                                    } finally {
                                        if (!bmp.isRecycled) bmp.recycle()
                                    }
                                }
                            }
                        }
                    }
                }.awaitAll()
            }

            val validIndices = tilePatches.indices.filter { tilePatches[it] != null }
            if (validIndices.isEmpty()) {
                return@withContext ReferenceMatchResult(null, "Could not download any tiles to compare.")
            }

            onProgress(ReferenceMatchProgress(totalTiles, totalTiles, "Matching ${validIndices.size} tiles against render…"))

            val compactPatches = validIndices.map { tilePatches[it]!! }
            val rawAssignment = solveBestAssignment(
                refCells = refCells,
                tilePatches = compactPatches,
                orientations = TileOrientation.ALL_8,
            )
            // Map compact tile indices back to original sourceTiles indices.
            val remapped = rawAssignment.cellToTileIndex.map { cIdx ->
                if (cIdx in validIndices.indices) validIndices[cIdx] else -1
            }
            ReferenceMatchResult(
                assignment = rawAssignment.copy(cellToTileIndex = remapped),
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            ReferenceMatchResult(null, t.message?.take(160).orEmpty().ifBlank { "Reference matching failed." })
        } finally {
            refBitmap?.let { if (!it.isRecycled) it.recycle() }
            runCatching { tempDir.deleteRecursively() }
        }
    }

    private fun sliceBitmapIntoPatches(
        bitmap: Bitmap,
        cols: Int,
        rows: Int,
        patchSize: Int,
    ): List<RgbPatch> {
        val w = bitmap.width
        val h = bitmap.height
        val out = ArrayList<RgbPatch>(rows * cols)
        for (r in 0 until rows) {
            val y0 = (r * h) / rows
            val y1 = ((r + 1) * h) / rows
            val ch = (y1 - y0).coerceAtLeast(1)
            for (c in 0 until cols) {
                val x0 = (c * w) / cols
                val x1 = ((c + 1) * w) / cols
                val cw = (x1 - x0).coerceAtLeast(1)
                val cellBmp = Bitmap.createBitmap(bitmap, x0, y0, cw, ch)
                try {
                    out.add(bitmapToPatch(cellBmp, patchSize))
                } finally {
                    if (cellBmp !== bitmap && !cellBmp.isRecycled) cellBmp.recycle()
                }
            }
        }
        return out
    }

    private fun bitmapToPatch(source: Bitmap, patchSize: Int): RgbPatch {
        val scaled = if (source.width == patchSize && source.height == patchSize) {
            source
        } else {
            Bitmap.createScaledBitmap(source, patchSize, patchSize, true)
        }
        val pixels = IntArray(patchSize * patchSize)
        scaled.getPixels(pixels, 0, patchSize, 0, 0, patchSize, patchSize)
        if (scaled !== source && !scaled.isRecycled) scaled.recycle()

        val r = FloatArray(pixels.size)
        val g = FloatArray(pixels.size)
        val b = FloatArray(pixels.size)
        for (i in pixels.indices) {
            val px = pixels[i]
            r[i] = ((px shr 16) and 0xFF).toFloat()
            g[i] = ((px shr 8) and 0xFF).toFloat()
            b[i] = (px and 0xFF).toFloat()
        }
        return RgbPatch(patchSize, r, g, b)
    }

    private fun decodeBoundedBitmap(file: File, maxDimensionPx: Int): Bitmap? {
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, boundsOpts)
        val w = boundsOpts.outWidth
        val h = boundsOpts.outHeight
        if (w <= 0 || h <= 0) return null

        var sample = 1
        while (maxOf(w / sample, h / sample) > maxDimensionPx && sample < 32) {
            sample *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return runCatching { BitmapFactory.decodeFile(file.absolutePath, decodeOpts) }.getOrNull()
    }

    private fun downloadTileToFile(
        url: String,
        targetFile: File,
        cookieHeader: String?,
        userAgent: String?,
        refererUrl: String,
        client: OkHttpClient,
    ): Boolean {
        if (!BrowserUrlAndMediaUtils.isSafeWebScheme(url)) return false
        val request = Request.Builder()
            .url(url)
            .apply {
                if (!userAgent.isNullOrBlank()) header("User-Agent", userAgent)
                if (!cookieHeader.isNullOrBlank()) header("Cookie", cookieHeader)
                if (BrowserUrlAndMediaUtils.isSafeWebScheme(refererUrl)) {
                    header("Referer", refererUrl)
                }
            }
            .build()

        return runCatching {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use false
                val body = response.body ?: return@use false
                if (body.contentLength() > MAX_SINGLE_TILE_BYTES) return@use false
                var written = 0L
                val buf = ByteArray(16 * 1024)
                body.byteStream().use { input ->
                    targetFile.outputStream().use { output ->
                        while (true) {
                            val read = input.read(buf)
                            if (read < 0) break
                            written += read
                            if (written > MAX_SINGLE_TILE_BYTES) return@use false
                            output.write(buf, 0, read)
                        }
                        output.flush()
                    }
                }
                written > 0L
            }
        }.getOrElse {
            targetFile.delete()
            false
        }
    }
}
