package com.example.data.browser

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import com.example.core.miniapp.ArtifactKind
import com.example.data.local.BrowserDownloadDao
import com.example.data.local.WorkspaceArtifactDao
import com.example.data.local.WorkspaceArtifactEntity
import com.example.data.storage.WorkspaceStorageEngine
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import com.example.core.session.SessionDefaults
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

data class TileStitchProgress(
    val groupId: String,
    val downloadedTiles: Int,
    val totalTiles: Int,
    val stageLabel: String,
)

data class TileStitchOutcome(
    val downloadId: Long,
    val status: String,
    val fileName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val widthPx: Int,
    val heightPx: Int,
    val stitchedTiles: Int,
    val totalTiles: Int,
    val wasScaled: Boolean,
    val artifactId: Long?,
    val relativePath: String,
    val errorMessage: String = "",
)

/**
 * Downloads all tiles in a [BrowserTiledImageGroup] to a temporary directory, inspects real tile
 * bounds (defaulting missing/interior slots to 700×700 px), stitches one tile at a time onto a
 * memory-safe Canvas, writes a JPEG into `/imports/downloads`, and registers it in Room.
 */
class BrowserTiledImageStitcher(
    private val storageEngine: WorkspaceStorageEngine,
    private val artifactDao: WorkspaceArtifactDao,
    private val downloadDao: BrowserDownloadDao,
    private val client: OkHttpClient = defaultClient(),
    private val workspaceIdProvider: () -> Long = { SessionDefaults.DEFAULT_WORKSPACE_ID },
    private val ownerUserIdProvider: () -> Long = { SessionDefaults.DEFAULT_USER_ID },
) {
    suspend fun stitchAndSave(
        downloadId: Long,
        group: BrowserTiledImageGroup,
        cookieHeader: String?,
        userAgent: String?,
        sourcePageUrl: String,
        onProgress: (TileStitchProgress) -> Unit = {},
    ): TileStitchOutcome = withContext(Dispatchers.IO) {
        val sortedTiles = group.sortedTiles
        if (sortedTiles.isEmpty()) {
            return@withContext failOutcome(downloadId, group, "No tiles available to stitch.")
        }

        val importsRoot = File(storageEngine.rootDir, BrowserUrlAndMediaUtils.DOWNLOAD_FOLDER_NAME)
        val downloadsDir = File(importsRoot, BrowserUrlAndMediaUtils.DOWNLOAD_SUBFOLDER_NAME)
        if (!downloadsDir.exists()) downloadsDir.mkdirs()

        val tempDir = File(downloadsDir, ".tile_tmp_${downloadId}_${System.nanoTime()}")
        if (!tempDir.mkdirs()) {
            return@withContext failOutcome(downloadId, group, "Could not create temporary workspace folder.")
        }

        var outputBitmap: Bitmap? = null
        var tempOutputFile: File? = null

        try {
            val totalTiles = sortedTiles.size
            val completedCount = AtomicInteger(0)
            val semaphore = Semaphore(MAX_CONCURRENT_TILE_FETCHES)

            onProgress(
                TileStitchProgress(
                    groupId = group.groupId,
                    downloadedTiles = 0,
                    totalTiles = totalTiles,
                    stageLabel = "Fetching 0/$totalTiles tiles…",
                ),
            )

            data class FetchedTile(
                val entry: BrowserTileEntry,
                val rowIndex: Int,
                val colIndex: Int,
                val file: File,
                val width: Int,
                val height: Int,
            )

            val minRow = group.minRow
            val minCol = group.minCol

            val fetchedResults = coroutineScope {
                sortedTiles.mapIndexed { idx, tile ->
                    async {
                        semaphore.withPermit {
                            coroutineContext.ensureActive()
                            val rowIdx = (group.rowOf(tile) - minRow).coerceAtLeast(0)
                            val colIdx = (group.colOf(tile) - minCol).coerceAtLeast(0)
                            val outFile = File(tempDir, "tile_${idx}.img")
                            val downloaded = downloadTileToFile(
                                url = tile.url,
                                targetFile = outFile,
                                cookieHeader = cookieHeader,
                                userAgent = userAgent,
                                refererUrl = sourcePageUrl,
                            )
                            val done = completedCount.incrementAndGet()
                            onProgress(
                                TileStitchProgress(
                                    groupId = group.groupId,
                                    downloadedTiles = done,
                                    totalTiles = totalTiles,
                                    stageLabel = "Fetching $done/$totalTiles tiles…",
                                ),
                            )
                            if (!downloaded) {
                                null
                            } else {
                                val bounds = decodeImageBounds(outFile)
                                if (bounds == null || bounds.first <= 0 || bounds.second <= 0) {
                                    outFile.delete()
                                    null
                                } else {
                                    FetchedTile(
                                        entry = tile,
                                        rowIndex = rowIdx,
                                        colIndex = colIdx,
                                        file = outFile,
                                        width = bounds.first,
                                        height = bounds.second,
                                    )
                                }
                            }
                        }
                    }
                }.awaitAll()
            }

            val validTiles = fetchedResults.filterNotNull()
            if (validTiles.isEmpty()) {
                return@withContext failOutcome(downloadId, group, "Failed to download any valid image tiles.")
            }

            val gridRows = group.gridRows.coerceAtLeast(1)
            val gridCols = group.gridCols.coerceAtLeast(1)

            // Infer nominal interior tile size (defaulting to the user's 700×700).
            val fallbackWidth = group.nominalTileSizePx.coerceAtLeast(1)
            val fallbackHeight = group.nominalTileSizePx.coerceAtLeast(1)

            val colWidths = IntArray(gridCols) { fallbackWidth }
            val rowHeights = IntArray(gridRows) { fallbackHeight }

            // Measure actual width per column and height per row so edge tiles smaller than 700×700 fit tightly.
            for (c in 0 until gridCols) {
                val maxW = validTiles.filter { it.colIndex == c }.maxOfOrNull { it.width }
                if (maxW != null && maxW > 0) colWidths[c] = maxW
            }
            for (r in 0 until gridRows) {
                val maxH = validTiles.filter { it.rowIndex == r }.maxOfOrNull { it.height }
                if (maxH != null && maxH > 0) rowHeights[r] = maxH
            }

            val colOffsets = IntArray(gridCols)
            var fullWidth = 0
            for (c in 0 until gridCols) {
                colOffsets[c] = fullWidth
                fullWidth += colWidths[c]
            }

            val rowOffsets = IntArray(gridRows)
            var fullHeight = 0
            for (r in 0 until gridRows) {
                rowOffsets[r] = fullHeight
                fullHeight += rowHeights[r]
            }

            val scale = BrowserTiledImageUtils.computeSafeScale(fullWidth, fullHeight)
            val wasScaled = scale < 0.999f
            val outWidth = (fullWidth * scale).toInt().coerceAtLeast(1)
            val outHeight = (fullHeight * scale).toInt().coerceAtLeast(1)

            onProgress(
                TileStitchProgress(
                    groupId = group.groupId,
                    downloadedTiles = validTiles.size,
                    totalTiles = totalTiles,
                    stageLabel = "Stitching ${outWidth}×${outHeight}…",
                ),
            )

            val canvasBitmap = Bitmap.createBitmap(outWidth, outHeight, Bitmap.Config.ARGB_8888)
            outputBitmap = canvasBitmap
            val canvas = Canvas(canvasBitmap)
            canvas.drawColor(Color.WHITE)
            val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)

            val sampleSize = computeInSampleSize(scale)
            val destRect = RectF()

            for ((index, tile) in validTiles.withIndex()) {
                coroutineContext.ensureActive()
                val decodeOpts = BitmapFactory.Options().apply {
                    inSampleSize = sampleSize
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                val tileBmp = BitmapFactory.decodeFile(tile.file.absolutePath, decodeOpts)
                if (tileBmp != null) {
                    try {
                        val left = colOffsets[tile.colIndex] * scale
                        val top = rowOffsets[tile.rowIndex] * scale
                        val right = left + tile.width * scale
                        val bottom = top + tile.height * scale
                        destRect.set(left, top, right, bottom)
                        canvas.drawBitmap(tileBmp, null, destRect, paint)
                    } finally {
                        if (!tileBmp.isRecycled) tileBmp.recycle()
                    }
                }
                if (index % 8 == 0) {
                    onProgress(
                        TileStitchProgress(
                            groupId = group.groupId,
                            downloadedTiles = validTiles.size,
                            totalTiles = totalTiles,
                            stageLabel = "Stitching tile ${index + 1}/${validTiles.size}…",
                        ),
                    )
                }
            }

            onProgress(
                TileStitchProgress(
                    groupId = group.groupId,
                    downloadedTiles = validTiles.size,
                    totalTiles = totalTiles,
                    stageLabel = "Saving JPEG…",
                ),
            )

            val safeName = BrowserUrlAndMediaUtils.sanitizeDownloadFileName(
                rawName = BrowserTiledImageUtils.buildOutputFileName(group, outWidth, outHeight),
                mimeType = "image/jpeg",
            )
            val targetFile = uniqueFileIn(downloadsDir, safeName)
            val canonicalRoot = storageEngine.rootDir.canonicalFile
            require(targetFile.canonicalFile.path.startsWith(canonicalRoot.path + File.separator)) {
                "Stitched output path escaped workspace root."
            }

            tempOutputFile = File(downloadsDir, ".${targetFile.name}.${System.nanoTime()}.part")
            tempOutputFile.outputStream().buffered().use { out ->
                if (!canvasBitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)) {
                    throw IOException("Failed to encode stitched JPEG image.")
                }
                out.flush()
            }

            if (!tempOutputFile.renameTo(targetFile)) {
                tempOutputFile.copyTo(targetFile, overwrite = true)
                tempOutputFile.delete()
            }
            val finalSize = targetFile.length()
            tempOutputFile = null

            val relPath = storageEngine.relativePathFor(targetFile)
            val hostLabel = BrowserUrlAndMediaUtils.displayHostFor(sourcePageUrl.ifBlank { group.baseDirUrl })
            val scaledNote = if (wasScaled) " (scaled from ${fullWidth}×${fullHeight})" else ""
            val artifactId = artifactDao.insert(
                WorkspaceArtifactEntity(
                    workspaceId = workspaceIdProvider(),
                    ownerUserId = ownerUserIdProvider(),
                    name = targetFile.name,
                    folderName = BrowserUrlAndMediaUtils.DOWNLOAD_FOLDER_NAME,
                    relativePath = relPath,
                    kind = ArtifactKind.PHOTO.name,
                    mimeType = "image/jpeg",
                    sizeBytes = finalSize,
                    sourceMiniApp = "BROWSER",
                    metadataSummary = "Stitched ${validTiles.size}/${group.expectedTileCount} tiles (${gridCols}×${gridRows}, ${outWidth}×${outHeight} px)$scaledNote from $hostLabel",
                    tags = "browser,download,tiled_image,photo",
                ),
            )

            downloadDao.updateCompletion(
                id = downloadId,
                status = BrowserDownloadEngine.STATUS_COMPLETED,
                sizeBytes = finalSize,
                mimeType = "image/jpeg",
                fileName = targetFile.name,
                artifactId = artifactId,
                relativePath = relPath,
                errorMessage = "",
                completedAtEpochMs = System.currentTimeMillis(),
            )

            TileStitchOutcome(
                downloadId = downloadId,
                status = BrowserDownloadEngine.STATUS_COMPLETED,
                fileName = targetFile.name,
                mimeType = "image/jpeg",
                sizeBytes = finalSize,
                widthPx = outWidth,
                heightPx = outHeight,
                stitchedTiles = validTiles.size,
                totalTiles = group.expectedTileCount,
                wasScaled = wasScaled,
                artifactId = artifactId,
                relativePath = relPath,
            )
        } catch (ce: CancellationException) {
            tempOutputFile?.delete()
            downloadDao.updateCompletion(
                id = downloadId,
                status = BrowserDownloadEngine.STATUS_CANCELLED,
                sizeBytes = 0L,
                mimeType = "image/jpeg",
                fileName = BrowserTiledImageUtils.buildOutputFileName(group, 0, 0),
                artifactId = null,
                relativePath = "",
                errorMessage = "Cancelled by user",
                completedAtEpochMs = System.currentTimeMillis(),
            )
            throw ce
        } catch (oom: OutOfMemoryError) {
            tempOutputFile?.delete()
            val msg = "Not enough memory to stitch this image size."
            failOutcome(downloadId, group, msg)
        } catch (t: Throwable) {
            tempOutputFile?.delete()
            val msg = t.message?.take(180).orEmpty().ifBlank { "Tile stitching failed." }
            failOutcome(downloadId, group, msg)
        } finally {
            outputBitmap?.let { if (!it.isRecycled) it.recycle() }
            runCatching { tempDir.deleteRecursively() }
        }
    }

    private fun downloadTileToFile(
        url: String,
        targetFile: File,
        cookieHeader: String?,
        userAgent: String?,
        refererUrl: String,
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
                val contentLength = body.contentLength()
                if (contentLength > MAX_SINGLE_TILE_BYTES) return@use false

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

    private fun decodeImageBounds(file: File): Pair<Int, Int>? {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, opts)
        return if (opts.outWidth > 0 && opts.outHeight > 0) {
            opts.outWidth to opts.outHeight
        } else {
            null
        }
    }

    private fun computeInSampleSize(scale: Float): Int {
        if (scale > 0.5f) return 1
        var sample = 1
        while (1f / (sample * 2) >= scale && sample < 8) {
            sample *= 2
        }
        return sample
    }

    private suspend fun failOutcome(
        downloadId: Long,
        group: BrowserTiledImageGroup,
        message: String,
    ): TileStitchOutcome {
        downloadDao.updateCompletion(
            id = downloadId,
            status = BrowserDownloadEngine.STATUS_FAILED,
            sizeBytes = 0L,
            mimeType = "image/jpeg",
            fileName = group.displayTitle,
            artifactId = null,
            relativePath = "",
            errorMessage = message,
            completedAtEpochMs = System.currentTimeMillis(),
        )
        return TileStitchOutcome(
            downloadId = downloadId,
            status = BrowserDownloadEngine.STATUS_FAILED,
            fileName = group.displayTitle,
            mimeType = "image/jpeg",
            sizeBytes = 0L,
            widthPx = 0,
            heightPx = 0,
            stitchedTiles = 0,
            totalTiles = group.expectedTileCount,
            wasScaled = false,
            artifactId = null,
            relativePath = "",
            errorMessage = message,
        )
    }

    private fun uniqueFileIn(dir: File, safeName: String): File {
        var candidate = File(dir, safeName)
        if (!candidate.exists()) return candidate
        val stem = safeName.substringBeforeLast('.', safeName)
        val ext = safeName.substringAfterLast('.', "")
        val suffix = System.currentTimeMillis().toString().takeLast(5)
        val nextName = if (ext.isNotEmpty() && stem != safeName) "${stem}_$suffix.$ext" else "${safeName}_$suffix"
        candidate = File(dir, nextName)
        return candidate
    }

    companion object {
        private const val MAX_CONCURRENT_TILE_FETCHES = 4
        private const val MAX_SINGLE_TILE_BYTES = 16L * 1024L * 1024L // 16 MB per tile safety cap
        private const val JPEG_QUALITY = 92

        private fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }
}
