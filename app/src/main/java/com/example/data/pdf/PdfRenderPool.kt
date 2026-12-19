package com.example.data.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.LruCache
import com.example.ui.pdfeditor.PdfPageEntry
import com.example.ui.pdfeditor.PdfSourceOrigin
import com.example.ui.pdfeditor.PdfSourceRef
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Thread-safe PDF rendering pool backed by Android's native [PdfRenderer].
 * Strictly enforces a single open [PdfRenderer.Page] at a time per renderer
 * via [mutex], and caches downscaled thumbnails in a bounded [LruCache].
 */
class PdfRenderPool(private val context: Context) {

    private val mutex = Mutex()
    private val openRenderers = LinkedHashMap<String, RendererHandle>()

    private val thumbnailCache = object : LruCache<String, Bitmap>(16 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    private data class RendererHandle(
        val key: String,
        val pfd: ParcelFileDescriptor,
        val renderer: PdfRenderer,
    )

    suspend fun openPageCount(source: PdfSourceRef): Result<Int> = withContext(Dispatchers.IO) {
        mutex.withLock {
            runCatching {
                val handle = getOrOpenLocked(source)
                handle.renderer.pageCount
            }
        }
    }

    suspend fun renderThumbnail(
        source: PdfSourceRef?,
        page: PdfPageEntry,
        maxLongEdgePx: Int = 260,
    ): Bitmap? = withContext(Dispatchers.IO) {
        val cacheKey = buildString {
            append(page.pageUid)
            append('|')
            append(page.sourceId)
            append('|')
            append(page.sourcePageIndex)
            append('|')
            append(page.rotationQuarterTurns)
            append('|')
            append(maxLongEdgePx)
        }
        thumbnailCache.get(cacheKey)?.takeIf { !it.isRecycled }?.let { return@withContext it }

        val bmp = renderPageInternal(source, page, maxLongEdgePx)
        if (bmp != null) {
            thumbnailCache.put(cacheKey, bmp)
        }
        bmp
    }

    suspend fun renderActivePage(
        source: PdfSourceRef?,
        page: PdfPageEntry,
        maxLongEdgePx: Int = 1800,
    ): Bitmap? = withContext(Dispatchers.IO) {
        renderPageInternal(source, page, maxLongEdgePx)
    }

    private suspend fun renderPageInternal(
        source: PdfSourceRef?,
        page: PdfPageEntry,
        maxLongEdgePx: Int,
    ): Bitmap? = mutex.withLock {
        if (page.isBlankPage) {
            return@withLock createBlankPageBitmap(page.rotationQuarterTurns, maxLongEdgePx)
        }
        val imagePath = page.insertedImagePath
        if (!imagePath.isNullOrBlank()) {
            return@withLock decodeImageBitmap(imagePath, page.rotationQuarterTurns, maxLongEdgePx)
        }
        if (source == null) return@withLock null
        return@withLock runCatching {
            val handle = getOrOpenLocked(source)
            if (page.sourcePageIndex !in 0 until handle.renderer.pageCount) return@runCatching null
            handle.renderer.openPage(page.sourcePageIndex).use { pdfPage ->
                val rawW = pdfPage.width.coerceAtLeast(1)
                val rawH = pdfPage.height.coerceAtLeast(1)
                val scale = (maxLongEdgePx.toFloat() / maxOf(rawW, rawH).toFloat()).coerceIn(0.25f, 4f)
                val outW = (rawW * scale).roundToInt().coerceIn(32, 2600)
                val outH = (rawH * scale).roundToInt().coerceIn(32, 2600)
                val baseBitmap = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
                Canvas(baseBitmap).drawColor(Color.WHITE)
                pdfPage.render(baseBitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                rotateBitmapIfNeeded(baseBitmap, page.rotationQuarterTurns)
            }
        }.getOrNull()
    }

    suspend fun renderRawPdfPageForExport(
        source: PdfSourceRef,
        sourcePageIndex: Int,
        dpi: Int,
    ): Bitmap? = withContext(Dispatchers.IO) {
        mutex.withLock {
            runCatching {
                val handle = getOrOpenLocked(source)
                if (sourcePageIndex !in 0 until handle.renderer.pageCount) return@runCatching null
                handle.renderer.openPage(sourcePageIndex).use { pdfPage ->
                    val scale = (dpi.toFloat() / 72f).coerceIn(1f, 3.5f)
                    val outW = (pdfPage.width * scale).roundToInt().coerceIn(64, 2800)
                    val outH = (pdfPage.height * scale).roundToInt().coerceIn(64, 2800)
                    val bmp = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
                    Canvas(bmp).drawColor(Color.WHITE)
                    pdfPage.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                    bmp
                }
            }.getOrNull()
        }
    }

    /**
     * Resolves a [PdfSourceRef] into a readable local File (for PDFBox / inspection).
     * For SAF URIs, caller should close/delete temp files when no longer needed.
     */
    suspend fun copySourceToTempFileIfNeeded(source: PdfSourceRef): Pair<File, Boolean> =
        withContext(Dispatchers.IO) {
            when (source.origin) {
                PdfSourceOrigin.WORKSPACE, PdfSourceOrigin.LOCAL_FILE -> {
                    val f = File(source.location)
                    if (!f.exists()) error("PDF file not found: ${source.displayName}")
                    f to false
                }
                PdfSourceOrigin.SAF -> {
                    val uri = Uri.parse(source.location)
                    val temp = File.createTempFile("mobant_pdf_src_", ".pdf", context.cacheDir)
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        temp.outputStream().use { out -> input.copyTo(out) }
                    } ?: error("Unable to open tablet PDF: ${source.displayName}")
                    temp to true
                }
            }
        }

    suspend fun clearCache() = mutex.withLock {
        thumbnailCache.evictAll()
    }

    suspend fun closeAll() = withContext(Dispatchers.IO) {
        mutex.withLock {
            thumbnailCache.evictAll()
            openRenderers.values.forEach { handle ->
                runCatching { handle.renderer.close() }
                runCatching { handle.pfd.close() }
            }
            openRenderers.clear()
        }
    }

    private fun getOrOpenLocked(source: PdfSourceRef): RendererHandle {
        val existing = openRenderers[source.sourceId]
        if (existing != null) return existing

        val pfd = when (source.origin) {
            PdfSourceOrigin.WORKSPACE, PdfSourceOrigin.LOCAL_FILE -> {
                val file = File(source.location)
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            }
            PdfSourceOrigin.SAF -> {
                val uri = Uri.parse(source.location)
                context.contentResolver.openFileDescriptor(uri, "r")
                    ?: error("Cannot open PDF descriptor for ${source.displayName}")
            }
        }
        val renderer = try {
            PdfRenderer(pfd)
        } catch (e: SecurityException) {
            runCatching { pfd.close() }
            throw IllegalStateException("PDF is password-protected or encrypted. Unlock unsupported in v1.", e)
        } catch (e: Exception) {
            runCatching { pfd.close() }
            throw IllegalStateException("Unable to open PDF (${e.message ?: "corrupt file"}).", e)
        }
        val handle = RendererHandle(source.sourceId, pfd, renderer)
        openRenderers[source.sourceId] = handle
        return handle
    }

    private fun createBlankPageBitmap(quarterTurns: Int, maxLongEdgePx: Int): Bitmap {
        val portrait = quarterTurns % 2 == 0
        val w = if (portrait) (maxLongEdgePx * 595f / 842f).roundToInt() else maxLongEdgePx
        val h = if (portrait) maxLongEdgePx else (maxLongEdgePx * 595f / 842f).roundToInt()
        return Bitmap.createBitmap(w.coerceAtLeast(32), h.coerceAtLeast(32), Bitmap.Config.ARGB_8888).apply {
            Canvas(this).drawColor(Color.WHITE)
        }
    }

    private fun decodeImageBitmap(path: String, quarterTurns: Int, maxLongEdgePx: Int): Bitmap? {
        val file = File(path)
        if (!file.exists()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        var sample = 1
        val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
        while (maxDim / sample > maxLongEdgePx * 2) sample *= 2
        val raw = BitmapFactory.decodeFile(
            file.absolutePath,
            BitmapFactory.Options().apply { inSampleSize = sample },
        ) ?: return null
        return rotateBitmapIfNeeded(raw, quarterTurns)
    }

    companion object {
        fun rotateBitmapIfNeeded(bitmap: Bitmap, quarterTurns: Int): Bitmap {
            val turns = ((quarterTurns % 4) + 4) % 4
            if (turns == 0) return bitmap
            val matrix = Matrix().apply { postRotate(turns * 90f) }
            val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
            if (rotated !== bitmap && !bitmap.isRecycled) bitmap.recycle()
            return rotated
        }
    }
}
