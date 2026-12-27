package com.example.data.browser

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import com.example.core.session.SessionDefaults
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

data class ManualStitchProgress(
    val downloadedTiles: Int,
    val totalTiles: Int,
    val stageLabel: String,
)

/**
 * Downloads and stitches a user-arranged [ManualTileComposerSession] honoring exact grid slot
 * assignments, nominal tile width/height, gap or negative overlap pixels, and smaller edge tiles.
 */
class BrowserManualComposerStitcher(
    private val storageEngine: WorkspaceStorageEngine,
    private val artifactDao: WorkspaceArtifactDao,
    private val downloadDao: BrowserDownloadDao,
    private val client: OkHttpClient = defaultClient(),
    private val workspaceIdProvider: () -> Long = { SessionDefaults.DEFAULT_WORKSPACE_ID },
    private val ownerUserIdProvider: () -> Long = { SessionDefaults.DEFAULT_USER_ID },
) {
    suspend fun stitchSession(
        downloadId: Long,
        session: ManualTileComposerSession,
        cookieHeader: String?,
        userAgent: String?,
        onProgress: (ManualStitchProgress) -> Unit = {},
    ): TileStitchOutcome = withContext(Dispatchers.IO) {
        val cols = session.gridCols.coerceAtLeast(1)
        val rows = session.gridRows.coerceAtLeast(1)
        val cellUrls = session.resolveCellUrls()
        val uniqueUrls = cellUrls.filterNotNull().filter { BrowserUrlAndMediaUtils.isSafeWebScheme(it) }.distinct()

        if (uniqueUrls.isEmpty()) {
            return@withContext failOutcome(downloadId, session, "No valid tile URLs assigned in this grid.")
        }

        val importsRoot = File(storageEngine.rootDir, BrowserUrlAndMediaUtils.DOWNLOAD_FOLDER_NAME)
        val downloadsDir = File(importsRoot, BrowserUrlAndMediaUtils.DOWNLOAD_SUBFOLDER_NAME)
        if (!downloadsDir.exists()) downloadsDir.mkdirs()

        val tempDir = File(downloadsDir, ".manual_tile_tmp_${downloadId}_${System.nanoTime()}")
        if (!tempDir.mkdirs()) {
            return@withContext failOutcome(downloadId, session, "Could not create temporary workspace folder.")
        }

        var outputBitmap: Bitmap? = null
        var tempOutputFile: File? = null

        try {
            val totalToFetch = uniqueUrls.size
            val completedCount = AtomicInteger(0)
            val semaphore = Semaphore(MAX_CONCURRENT_FETCHES)

            onProgress(ManualStitchProgress(0, totalToFetch, "Fetching 0/$totalToFetch tiles…"))

            data class CachedTileFile(val file: File, val width: Int, val height: Int)

            val fileByUrl = coroutineScope {
                uniqueUrls.mapIndexed { idx, url ->
                    async {
                        semaphore.withPermit {
                            coroutineContext.ensureActive()
                            val outFile = File(tempDir, "tile_$idx.img")
                            val ok = downloadTileToFile(
                                url = url,
                                targetFile = outFile,
                                cookieHeader = cookieHeader,
                                userAgent = userAgent,
                                refererUrl = session.sourcePageUrl,
                            )
                            val done = completedCount.incrementAndGet()
                            onProgress(ManualStitchProgress(done, totalToFetch, "Fetching $done/$totalToFetch tiles…"))
                            if (!ok) {
                                null
                            } else {
                                val bounds = decodeImageBounds(outFile)
                                if (bounds == null || bounds.first <= 0 || bounds.second <= 0) {
                                    outFile.delete()
                                    null
                                } else {
                                    url to CachedTileFile(outFile, bounds.first, bounds.second)
                                }
                            }
                        }
                    }
                }.awaitAll()
            }.filterNotNull().toMap()

            if (fileByUrl.isEmpty()) {
                return@withContext failOutcome(downloadId, session, "Failed to download any valid tile images.")
            }

            // Compute column widths and row heights using actual decoded bounds (rotated per cell if needed).
            val colWidths = IntArray(cols) { session.tileWidthPx.coerceAtLeast(1) }
            val rowHeights = IntArray(rows) { session.tileHeightPx.coerceAtLeast(1) }
            for (c in 0 until cols) {
                var maxW = 0
                for (r in 0 until rows) {
                    val cellIdx = r * cols + c
                    val u = cellUrls.getOrNull(cellIdx) ?: continue
                    val cached = fileByUrl[u] ?: continue
                    val rotDeg = session.effectiveCellRotationDeg(cellIdx)
                    val w = if (rotDeg % 180 != 0) cached.height else cached.width
                    if (w > maxW) maxW = w
                }
                if (maxW > 0) colWidths[c] = maxW
            }
            for (r in 0 until rows) {
                var maxH = 0
                for (c in 0 until cols) {
                    val cellIdx = r * cols + c
                    val u = cellUrls.getOrNull(cellIdx) ?: continue
                    val cached = fileByUrl[u] ?: continue
                    val rotDeg = session.effectiveCellRotationDeg(cellIdx)
                    val h = if (rotDeg % 180 != 0) cached.width else cached.height
                    if (h > maxH) maxH = h
                }
                if (maxH > 0) rowHeights[r] = maxH
            }

            val gap = session.gapOrOverlapPx.coerceIn(-100, 100)
            val colOffsets = IntArray(cols)
            var curX = 0
            for (c in 0 until cols) {
                colOffsets[c] = curX
                curX += colWidths[c]
                if (c < cols - 1) curX = (curX + gap).coerceAtLeast(colOffsets[c] + 1)
            }
            val fullW = curX.coerceAtLeast(1)

            val rowOffsets = IntArray(rows)
            var curY = 0
            for (r in 0 until rows) {
                rowOffsets[r] = curY
                curY += rowHeights[r]
                if (r < rows - 1) curY = (curY + gap).coerceAtLeast(rowOffsets[r] + 1)
            }
            val fullH = curY.coerceAtLeast(1)

            val scale = BrowserTiledImageUtils.computeSafeScale(fullW, fullH)
            val wasScaled = scale < 0.999f
            val outW = (fullW * scale).toInt().coerceAtLeast(1)
            val outH = (fullH * scale).toInt().coerceAtLeast(1)

            onProgress(ManualStitchProgress(fileByUrl.size, totalToFetch, "Compositing ${outW}×${outH}…"))

            val canvasBitmap = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
            outputBitmap = canvasBitmap
            val canvas = Canvas(canvasBitmap)
            canvas.drawColor(Color.WHITE)
            val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
            val sampleSize = computeInSampleSize(scale)
            val destRect = RectF()
            val tileMatrix = Matrix()

            var placedCount = 0
            for (r in 0 until rows) {
                for (c in 0 until cols) {
                    coroutineContext.ensureActive()
                    val cellIdx = r * cols + c
                    val url = cellUrls.getOrNull(cellIdx) ?: continue
                    val cached = fileByUrl[url] ?: continue
                    val opts = BitmapFactory.Options().apply {
                        inSampleSize = sampleSize
                        inPreferredConfig = Bitmap.Config.ARGB_8888
                    }
                    val bmp = BitmapFactory.decodeFile(cached.file.absolutePath, opts)
                    if (bmp != null) {
                        try {
                            val rotDeg = session.effectiveCellRotationDeg(cellIdx)
                            val flipH = session.isCellFlippedH(cellIdx)
                            val flipV = session.isCellFlippedV(cellIdx)
                            val isQuarterTurn = rotDeg % 180 != 0
                            val placedW = (if (isQuarterTurn) cached.height else cached.width) * scale
                            val placedH = (if (isQuarterTurn) cached.width else cached.height) * scale
                            val left = colOffsets[c] * scale
                            val top = rowOffsets[r] * scale
                            if (rotDeg == 0 && !flipH && !flipV) {
                                destRect.set(left, top, left + placedW, top + placedH)
                                canvas.drawBitmap(bmp, null, destRect, paint)
                            } else {
                                val rotBmpW = if (isQuarterTurn) bmp.height.toFloat() else bmp.width.toFloat()
                                val rotBmpH = if (isQuarterTurn) bmp.width.toFloat() else bmp.height.toFloat()
                                tileMatrix.reset()
                                tileMatrix.postTranslate(-bmp.width / 2f, -bmp.height / 2f)
                                if (flipH || flipV) {
                                    tileMatrix.postScale(if (flipH) -1f else 1f, if (flipV) -1f else 1f)
                                }
                                if (rotDeg != 0) {
                                    tileMatrix.postRotate(rotDeg.toFloat())
                                }
                                tileMatrix.postScale(
                                    placedW / rotBmpW.coerceAtLeast(1f),
                                    placedH / rotBmpH.coerceAtLeast(1f),
                                )
                                tileMatrix.postTranslate(left + placedW / 2f, top + placedH / 2f)
                                canvas.drawBitmap(bmp, tileMatrix, paint)
                            }
                            placedCount++
                        } finally {
                            if (!bmp.isRecycled) bmp.recycle()
                        }
                    }
                }
            }

            val outputRotDeg = TileComposerMath.normalizeQuarterTurnDeg(session.outputRotationDeg)
            val finalBitmap = if (outputRotDeg != 0) {
                onProgress(ManualStitchProgress(fileByUrl.size, totalToFetch, "Rotating output ${outputRotDeg}°…"))
                val outMatrix = Matrix().apply { postRotate(outputRotDeg.toFloat()) }
                val rotated = Bitmap.createBitmap(
                    canvasBitmap,
                    0,
                    0,
                    canvasBitmap.width,
                    canvasBitmap.height,
                    outMatrix,
                    true,
                )
                if (rotated !== canvasBitmap) {
                    canvasBitmap.recycle()
                    outputBitmap = rotated
                }
                rotated
            } else {
                canvasBitmap
            }
            val finalOutW = finalBitmap.width
            val finalOutH = finalBitmap.height

            onProgress(ManualStitchProgress(fileByUrl.size, totalToFetch, "Saving JPEG…"))

            val safeName = BrowserUrlAndMediaUtils.sanitizeDownloadFileName(
                rawName = session.toOutputFileName(finalOutW, finalOutH),
                mimeType = "image/jpeg",
            )
            val targetFile = uniqueFileIn(downloadsDir, safeName)
            val canonicalRoot = storageEngine.rootDir.canonicalFile
            require(targetFile.canonicalFile.path.startsWith(canonicalRoot.path + File.separator)) {
                "Output path escaped workspace root."
            }

            tempOutputFile = File(downloadsDir, ".${targetFile.name}.${System.nanoTime()}.part")
            tempOutputFile.outputStream().buffered().use { out ->
                if (!finalBitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)) {
                    throw IOException("Failed to encode composed JPEG.")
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
            val hostLabel = BrowserUrlAndMediaUtils.displayHostFor(session.sourcePageUrl.ifBlank { session.hostHint })
            val scaledNote = if (wasScaled) " (scaled from ${fullW}×${fullH})" else ""
            val patternNote = session.activePatternName?.let { " • pattern: $it" }.orEmpty()
            val rotNotes = buildList {
                val gRot = TileComposerMath.normalizeQuarterTurnDeg(session.globalTileRotationDeg)
                if (gRot != 0) add("tiles ${gRot}°")
                if (session.hasPerCellRotation) add("per-slot rot")
                if (session.hasPerCellFlip) add("per-slot flip")
                if (outputRotDeg != 0) add("grid ${outputRotDeg}°")
            }
            val rotNote = if (rotNotes.isNotEmpty()) " • transforms: ${rotNotes.joinToString(", ")}" else ""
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
                    metadataSummary = "Manual composed $placedCount tiles (${cols}×${rows}, ${finalOutW}×${finalOutH} px)$scaledNote$patternNote$rotNote from $hostLabel",
                    tags = "browser,download,manual_tiles,photo",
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
                widthPx = finalOutW,
                heightPx = finalOutH,
                stitchedTiles = placedCount,
                totalTiles = cols * rows,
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
                fileName = session.title,
                artifactId = null,
                relativePath = "",
                errorMessage = "Cancelled by user",
                completedAtEpochMs = System.currentTimeMillis(),
            )
            throw ce
        } catch (oom: OutOfMemoryError) {
            tempOutputFile?.delete()
            failOutcome(downloadId, session, "Not enough memory to composite this image size.")
        } catch (t: Throwable) {
            tempOutputFile?.delete()
            failOutcome(downloadId, session, t.message?.take(180).orEmpty().ifBlank { "Manual tile stitching failed." })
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

    private fun decodeImageBounds(file: File): Pair<Int, Int>? {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, opts)
        return if (opts.outWidth > 0 && opts.outHeight > 0) opts.outWidth to opts.outHeight else null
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
        session: ManualTileComposerSession,
        message: String,
    ): TileStitchOutcome {
        downloadDao.updateCompletion(
            id = downloadId,
            status = BrowserDownloadEngine.STATUS_FAILED,
            sizeBytes = 0L,
            mimeType = "image/jpeg",
            fileName = session.title,
            artifactId = null,
            relativePath = "",
            errorMessage = message,
            completedAtEpochMs = System.currentTimeMillis(),
        )
        return TileStitchOutcome(
            downloadId = downloadId,
            status = BrowserDownloadEngine.STATUS_FAILED,
            fileName = session.title,
            mimeType = "image/jpeg",
            sizeBytes = 0L,
            widthPx = 0,
            heightPx = 0,
            stitchedTiles = 0,
            totalTiles = session.gridCols * session.gridRows,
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
        return File(dir, nextName)
    }

    companion object {
        private const val MAX_CONCURRENT_FETCHES = 4
        private const val MAX_SINGLE_TILE_BYTES = 16L * 1024L * 1024L
        private const val JPEG_QUALITY = 92

        private fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }
}
