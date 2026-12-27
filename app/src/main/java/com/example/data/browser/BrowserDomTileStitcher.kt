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
import com.example.core.session.SessionDefaults
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.coroutineContext
import kotlin.math.roundToInt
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

data class DomStitchProgress(
    val downloadedTiles: Int,
    val totalTiles: Int,
    val stageLabel: String,
)

/**
 * Recomposes a [DomContainerComposition] at full native tile resolution using each tile's exact
 * DOM-relative coordinates scaled by the measured `median(naturalPx / renderedCssPx)` ratio.
 * Also persists direct WebView node render PNG snapshots to `/imports/downloads`.
 */
class BrowserDomTileStitcher(
    private val storageEngine: WorkspaceStorageEngine,
    private val artifactDao: WorkspaceArtifactDao,
    private val downloadDao: BrowserDownloadDao,
    private val client: OkHttpClient = defaultClient(),
    private val workspaceIdProvider: () -> Long = { SessionDefaults.DEFAULT_WORKSPACE_ID },
    private val ownerUserIdProvider: () -> Long = { SessionDefaults.DEFAULT_USER_ID },
) {
    suspend fun stitchComposition(
        downloadId: Long,
        composition: DomContainerComposition,
        cookieHeader: String?,
        userAgent: String?,
        sourcePageUrl: String,
        onProgress: (DomStitchProgress) -> Unit = {},
    ): TileStitchOutcome = withContext(Dispatchers.IO) {
        val tiles = composition.tiles
        if (tiles.isEmpty()) {
            return@withContext failOutcome(downloadId, composition, "No tile URLs found inside this DOM container.")
        }

        val importsRoot = File(storageEngine.rootDir, BrowserUrlAndMediaUtils.DOWNLOAD_FOLDER_NAME)
        val downloadsDir = File(importsRoot, BrowserUrlAndMediaUtils.DOWNLOAD_SUBFOLDER_NAME)
        if (!downloadsDir.exists()) downloadsDir.mkdirs()

        val tempDir = File(downloadsDir, ".dom_tile_tmp_${downloadId}_${System.nanoTime()}")
        if (!tempDir.mkdirs()) {
            return@withContext failOutcome(downloadId, composition, "Could not create temporary workspace folder.")
        }

        var outputBitmap: Bitmap? = null
        var tempOutputFile: File? = null

        try {
            val totalTiles = tiles.size
            val completedCount = AtomicInteger(0)
            val semaphore = Semaphore(MAX_CONCURRENT_FETCHES)

            onProgress(DomStitchProgress(0, totalTiles, "Fetching 0/$totalTiles DOM tiles…"))

            data class FetchedDomTile(
                val item: DomTileItem,
                val file: File,
                val pixelWidth: Int,
                val pixelHeight: Int,
            )

            val fetched = coroutineScope {
                tiles.mapIndexed { idx, tile ->
                    async {
                        semaphore.withPermit {
                            coroutineContext.ensureActive()
                            val outFile = File(tempDir, "dom_tile_$idx.img")
                            val ok = downloadTileToFile(
                                url = tile.url,
                                targetFile = outFile,
                                cookieHeader = cookieHeader,
                                userAgent = userAgent,
                                refererUrl = sourcePageUrl,
                            )
                            val done = completedCount.incrementAndGet()
                            onProgress(DomStitchProgress(done, totalTiles, "Fetching $done/$totalTiles DOM tiles…"))
                            if (!ok) {
                                null
                            } else {
                                val bounds = decodeImageBounds(outFile)
                                if (bounds == null || bounds.first <= 0 || bounds.second <= 0) {
                                    outFile.delete()
                                    null
                                } else {
                                    FetchedDomTile(tile, outFile, bounds.first, bounds.second)
                                }
                            }
                        }
                    }
                }.awaitAll()
            }.filterNotNull()

            if (fetched.isEmpty()) {
                return@withContext failOutcome(downloadId, composition, "Failed to download any valid tile images.")
            }

            // Compute exact native-to-DOM scale factor from real decoded pixel sizes.
            val measuredRatios = fetched.mapNotNull { t ->
                val domW = t.item.width
                val domH = t.item.height
                when {
                    domW > 1.0 -> t.pixelWidth.toDouble() / domW
                    domH > 1.0 -> t.pixelHeight.toDouble() / domH
                    else -> null
                }
            }.filter { it.isFinite() && it > 0.05 && it < 20.0 }

            val nativeScale = BrowserDomInspectorUtils.computeMedian(measuredRatios)
                ?: composition.estimatedScaleToNative.coerceAtLeast(0.1)

            val fullW = (composition.spanWidth * nativeScale).roundToInt().coerceAtLeast(1)
            val fullH = (composition.spanHeight * nativeScale).roundToInt().coerceAtLeast(1)

            val safetyScale = BrowserTiledImageUtils.computeSafeScale(fullW, fullH)
            val wasScaled = safetyScale < 0.999f
            val totalScale = nativeScale * safetyScale.toDouble()
            val outW = (composition.spanWidth * totalScale).roundToInt().coerceAtLeast(1)
            val outH = (composition.spanHeight * totalScale).roundToInt().coerceAtLeast(1)

            onProgress(DomStitchProgress(fetched.size, totalTiles, "Recomposing ${outW}×${outH}…"))

            val canvasBitmap = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
            outputBitmap = canvasBitmap
            val canvas = Canvas(canvasBitmap)
            canvas.drawColor(Color.WHITE)
            val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)

            val sampleSize = computeInSampleSize(safetyScale)
            val destRect = RectF()

            for ((idx, tile) in fetched.withIndex()) {
                coroutineContext.ensureActive()
                val opts = BitmapFactory.Options().apply {
                    inSampleSize = sampleSize
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                val bmp = BitmapFactory.decodeFile(tile.file.absolutePath, opts)
                if (bmp != null) {
                    try {
                        val left = ((tile.item.relX - composition.originX) * totalScale).toFloat()
                        val top = ((tile.item.relY - composition.originY) * totalScale).toFloat()
                        val drawW = (tile.item.width * totalScale).toFloat()
                        val drawH = (tile.item.height * totalScale).toFloat()
                        // Tiny 0.5px bleed prevents subpixel white seams between adjacent CSS-positioned tiles.
                        destRect.set(left, top, left + drawW + 0.5f, top + drawH + 0.5f)
                        canvas.drawBitmap(bmp, null, destRect, paint)
                    } finally {
                        if (!bmp.isRecycled) bmp.recycle()
                    }
                }
                if (idx % 8 == 0) {
                    onProgress(DomStitchProgress(fetched.size, totalTiles, "Drawing tile ${idx + 1}/${fetched.size}…"))
                }
            }

            onProgress(DomStitchProgress(fetched.size, totalTiles, "Saving JPEG…"))

            val safeName = BrowserUrlAndMediaUtils.sanitizeDownloadFileName(
                rawName = BrowserDomInspectorUtils.buildOutputFileName(composition, outW, outH),
                mimeType = "image/jpeg",
            )
            val targetFile = uniqueFileIn(downloadsDir, safeName)
            val canonicalRoot = storageEngine.rootDir.canonicalFile
            require(targetFile.canonicalFile.path.startsWith(canonicalRoot.path + File.separator)) {
                "Output path escaped workspace root."
            }

            tempOutputFile = File(downloadsDir, ".${targetFile.name}.${System.nanoTime()}.part")
            tempOutputFile.outputStream().buffered().use { out ->
                if (!canvasBitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)) {
                    throw IOException("Failed to encode recomposed JPEG image.")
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
            val hostLabel = BrowserUrlAndMediaUtils.displayHostFor(sourcePageUrl)
            val scaledNote = if (wasScaled) " (capped from ${fullW}×${fullH})" else ""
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
                    metadataSummary = "DOM recomposed ${fetched.size}/${totalTiles} tiles (${composition.derivedGridCols}×${composition.derivedGridRows}, ${outW}×${outH} px)$scaledNote from $hostLabel",
                    tags = "browser,download,dom_tiles,photo",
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
                widthPx = outW,
                heightPx = outH,
                stitchedTiles = fetched.size,
                totalTiles = totalTiles,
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
                fileName = composition.containerLabel,
                artifactId = null,
                relativePath = "",
                errorMessage = "Cancelled by user",
                completedAtEpochMs = System.currentTimeMillis(),
            )
            throw ce
        } catch (oom: OutOfMemoryError) {
            tempOutputFile?.delete()
            failOutcome(downloadId, composition, "Not enough memory to recompose this DOM container.")
        } catch (t: Throwable) {
            tempOutputFile?.delete()
            failOutcome(downloadId, composition, t.message?.take(180).orEmpty().ifBlank { "DOM tile recomposition failed." })
        } finally {
            outputBitmap?.let { if (!it.isRecycled) it.recycle() }
            runCatching { tempDir.deleteRecursively() }
        }
    }

    suspend fun saveNodeRenderBitmap(
        downloadId: Long,
        bitmap: Bitmap,
        nodeLabel: String,
        sourcePageUrl: String,
    ): TileStitchOutcome = withContext(Dispatchers.IO) {
        var tempOutputFile: File? = null
        try {
            val importsRoot = File(storageEngine.rootDir, BrowserUrlAndMediaUtils.DOWNLOAD_FOLDER_NAME)
            val downloadsDir = File(importsRoot, BrowserUrlAndMediaUtils.DOWNLOAD_SUBFOLDER_NAME)
            if (!downloadsDir.exists()) downloadsDir.mkdirs()

            val stem = nodeLabel.replace(Regex("""[^A-Za-z0-9._-]+"""), "_").trim('_', '.').ifBlank { "dom_node" }.take(40)
            val safeName = BrowserUrlAndMediaUtils.sanitizeDownloadFileName(
                rawName = "${stem}_${bitmap.width}x${bitmap.height}.png",
                mimeType = "image/png",
            )
            val targetFile = uniqueFileIn(downloadsDir, safeName)
            val canonicalRoot = storageEngine.rootDir.canonicalFile
            require(targetFile.canonicalFile.path.startsWith(canonicalRoot.path + File.separator)) {
                "Output path escaped workspace root."
            }

            tempOutputFile = File(downloadsDir, ".${targetFile.name}.${System.nanoTime()}.part")
            tempOutputFile.outputStream().buffered().use { out ->
                if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                    throw IOException("Failed to encode DOM node render PNG.")
                }
                out.flush()
            }
            if (!tempOutputFile.renameTo(targetFile)) {
                tempOutputFile.copyTo(targetFile, overwrite = true)
                tempOutputFile.delete()
            }
            val size = targetFile.length()
            tempOutputFile = null

            val relPath = storageEngine.relativePathFor(targetFile)
            val hostLabel = BrowserUrlAndMediaUtils.displayHostFor(sourcePageUrl)
            val artifactId = artifactDao.insert(
                WorkspaceArtifactEntity(
                    workspaceId = workspaceIdProvider(),
                    ownerUserId = ownerUserIdProvider(),
                    name = targetFile.name,
                    folderName = BrowserUrlAndMediaUtils.DOWNLOAD_FOLDER_NAME,
                    relativePath = relPath,
                    kind = ArtifactKind.PHOTO.name,
                    mimeType = "image/png",
                    sizeBytes = size,
                    sourceMiniApp = "BROWSER",
                    metadataSummary = "DOM node render (${bitmap.width}×${bitmap.height} px) from $hostLabel",
                    tags = "browser,download,dom_render,photo",
                ),
            )
            downloadDao.updateCompletion(
                id = downloadId,
                status = BrowserDownloadEngine.STATUS_COMPLETED,
                sizeBytes = size,
                mimeType = "image/png",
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
                mimeType = "image/png",
                sizeBytes = size,
                widthPx = bitmap.width,
                heightPx = bitmap.height,
                stitchedTiles = 1,
                totalTiles = 1,
                wasScaled = false,
                artifactId = artifactId,
                relativePath = relPath,
            )
        } catch (t: Throwable) {
            tempOutputFile?.delete()
            val msg = t.message?.take(180).orEmpty().ifBlank { "Failed to save DOM node render." }
            downloadDao.updateCompletion(
                id = downloadId,
                status = BrowserDownloadEngine.STATUS_FAILED,
                sizeBytes = 0L,
                mimeType = "image/png",
                fileName = nodeLabel,
                artifactId = null,
                relativePath = "",
                errorMessage = msg,
                completedAtEpochMs = System.currentTimeMillis(),
            )
            TileStitchOutcome(
                downloadId = downloadId,
                status = BrowserDownloadEngine.STATUS_FAILED,
                fileName = nodeLabel,
                mimeType = "image/png",
                sizeBytes = 0L,
                widthPx = 0,
                heightPx = 0,
                stitchedTiles = 0,
                totalTiles = 1,
                wasScaled = false,
                artifactId = null,
                relativePath = "",
                errorMessage = msg,
            )
        }
    }

    suspend fun saveTextArtifact(
        downloadId: Long,
        fileName: String,
        content: String,
        mimeType: String = "application/json",
        tags: String = "browser,automation,trace,json",
        metadataSummary: String,
    ): TileStitchOutcome = withContext(Dispatchers.IO) {
        var tempOutputFile: File? = null
        try {
            val importsRoot = File(storageEngine.rootDir, BrowserUrlAndMediaUtils.DOWNLOAD_FOLDER_NAME)
            val downloadsDir = File(importsRoot, BrowserUrlAndMediaUtils.DOWNLOAD_SUBFOLDER_NAME)
            if (!downloadsDir.exists()) downloadsDir.mkdirs()

            val safeName = BrowserUrlAndMediaUtils.sanitizeDownloadFileName(
                rawName = fileName,
                mimeType = mimeType,
            )
            val targetFile = uniqueFileIn(downloadsDir, safeName)
            val canonicalRoot = storageEngine.rootDir.canonicalFile
            require(targetFile.canonicalFile.path.startsWith(canonicalRoot.path + File.separator)) {
                "Output path escaped workspace root."
            }

            tempOutputFile = File(downloadsDir, ".${targetFile.name}.${System.nanoTime()}.part")
            tempOutputFile.writeText(content, Charsets.UTF_8)
            if (!tempOutputFile.renameTo(targetFile)) {
                tempOutputFile.copyTo(targetFile, overwrite = true)
                tempOutputFile.delete()
            }
            val size = targetFile.length()
            tempOutputFile = null

            val relPath = storageEngine.relativePathFor(targetFile)
            val artifactId = artifactDao.insert(
                WorkspaceArtifactEntity(
                    workspaceId = workspaceIdProvider(),
                    ownerUserId = ownerUserIdProvider(),
                    name = targetFile.name,
                    folderName = BrowserUrlAndMediaUtils.DOWNLOAD_FOLDER_NAME,
                    relativePath = relPath,
                    kind = ArtifactKind.DOCUMENT.name,
                    mimeType = mimeType,
                    sizeBytes = size,
                    sourceMiniApp = "BROWSER",
                    metadataSummary = metadataSummary.take(180),
                    tags = tags,
                ),
            )
            downloadDao.updateCompletion(
                id = downloadId,
                status = BrowserDownloadEngine.STATUS_COMPLETED,
                sizeBytes = size,
                mimeType = mimeType,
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
                mimeType = mimeType,
                sizeBytes = size,
                widthPx = 0,
                heightPx = 0,
                stitchedTiles = 1,
                totalTiles = 1,
                wasScaled = false,
                artifactId = artifactId,
                relativePath = relPath,
            )
        } catch (t: Throwable) {
            tempOutputFile?.delete()
            val msg = t.message?.take(180).orEmpty().ifBlank { "Failed to save trace artifact." }
            downloadDao.updateCompletion(
                id = downloadId,
                status = BrowserDownloadEngine.STATUS_FAILED,
                sizeBytes = 0L,
                mimeType = mimeType,
                fileName = fileName,
                artifactId = null,
                relativePath = "",
                errorMessage = msg,
                completedAtEpochMs = System.currentTimeMillis(),
            )
            TileStitchOutcome(
                downloadId = downloadId,
                status = BrowserDownloadEngine.STATUS_FAILED,
                fileName = fileName,
                mimeType = mimeType,
                sizeBytes = 0L,
                widthPx = 0,
                heightPx = 0,
                stitchedTiles = 0,
                totalTiles = 1,
                wasScaled = false,
                artifactId = null,
                relativePath = "",
                errorMessage = msg,
            )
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
        composition: DomContainerComposition,
        message: String,
    ): TileStitchOutcome {
        downloadDao.updateCompletion(
            id = downloadId,
            status = BrowserDownloadEngine.STATUS_FAILED,
            sizeBytes = 0L,
            mimeType = "image/jpeg",
            fileName = composition.containerLabel,
            artifactId = null,
            relativePath = "",
            errorMessage = message,
            completedAtEpochMs = System.currentTimeMillis(),
        )
        return TileStitchOutcome(
            downloadId = downloadId,
            status = BrowserDownloadEngine.STATUS_FAILED,
            fileName = composition.containerLabel,
            mimeType = "image/jpeg",
            sizeBytes = 0L,
            widthPx = 0,
            heightPx = 0,
            stitchedTiles = 0,
            totalTiles = composition.tiles.size,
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
