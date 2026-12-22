package com.example.data.export

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDResources
import com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import java.io.File

internal object TutorialPdfPageRenderer {

    fun extractPageImages(
        resources: PDResources?,
        maxCount: Int,
        maxImageEdge: Int,
    ): List<Bitmap> {
        if (resources == null || maxCount <= 0) return emptyList()
        val found = mutableListOf<Bitmap>()
        fun walk(res: PDResources?, depth: Int) {
            if (res == null || depth > 2 || found.size >= maxCount) return
            runCatching {
                for (name in res.xObjectNames) {
                    if (found.size >= maxCount) break
                    val xObj = runCatching { res.getXObject(name) }.getOrNull() ?: continue
                    when (xObj) {
                        is PDImageXObject -> {
                            // Skip tiny icons, 1px rules, or stencil masks.
                            if (xObj.width < 120 || xObj.height < 80 || xObj.isStencil) continue
                            val bmp = runCatching { xObj.image }.getOrNull() ?: continue
                            found.add(scaleDownIfNeeded(bmp, maxImageEdge))
                        }
                        is PDFormXObject -> {
                            walk(xObj.resources, depth + 1)
                        }
                    }
                }
            }
        }
        walk(resources, 0)
        return found
    }

    fun countPagesSafe(pdfFile: File): Int {
        runCatching {
            ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    return renderer.pageCount
                }
            }
        }
        return runCatching {
            PDDocument.load(pdfFile).use { it.numberOfPages }
        }.getOrDefault(0)
    }

    fun renderSinglePdfPageToPng(
        pdfFile: File,
        pageIndex: Int,
        outFile: File,
        maxImageEdge: Int,
    ) {
        ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                val safeIdx = pageIndex.coerceIn(0, (renderer.pageCount - 1).coerceAtLeast(0))
                renderer.openPage(safeIdx).use { page ->
                    val maxEdge = maxImageEdge.toFloat()
                    val longest = maxOf(page.width, page.height, 1).toFloat()
                    val scale = (maxEdge / longest).coerceIn(1f, 2.5f)
                    val targetW = (page.width * scale).toInt().coerceAtLeast(320)
                    val targetH = (page.height * scale).toInt().coerceAtLeast(320)
                    val bitmap = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                    bitmap.eraseColor(Color.WHITE)
                    try {
                        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        saveBitmapPng(bitmap, outFile)
                    } finally {
                        if (!bitmap.isRecycled) bitmap.recycle()
                    }
                }
            }
        }
    }

    fun saveBitmapPng(bitmap: Bitmap, file: File) {
        file.parentFile?.mkdirs()
        file.outputStream().buffered().use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
    }

    private fun scaleDownIfNeeded(source: Bitmap, maxEdge: Int): Bitmap {
        val longest = maxOf(source.width, source.height)
        if (longest <= maxEdge) return source
        val factor = maxEdge.toFloat() / longest.toFloat()
        val w = (source.width * factor).toInt().coerceAtLeast(1)
        val h = (source.height * factor).toInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(source, w, h, true)
        if (scaled !== source && !source.isRecycled) source.recycle()
        return scaled
    }
}
