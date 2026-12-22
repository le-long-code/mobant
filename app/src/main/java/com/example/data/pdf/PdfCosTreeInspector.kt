package com.example.data.pdf

import com.example.ui.pdfeditor.PdfCosNode
import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSBase
import com.tom_roush.pdfbox.cos.COSBoolean
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.cos.COSNull
import com.tom_roush.pdfbox.cos.COSNumber
import com.tom_roush.pdfbox.cos.COSObject
import com.tom_roush.pdfbox.cos.COSStream
import com.tom_roush.pdfbox.cos.COSString
import java.io.File

internal object PdfCosTreeInspector {

    const val MAX_PREVIEW_BYTES = 16 * 1024
    private const val MAX_COS_DEPTH = 4
    private const val MAX_COS_CHILDREN = 40

    fun buildCosNode(
        path: String,
        key: String,
        value: COSBase?,
        depth: Int,
        visited: MutableSet<COSBase>,
    ): PdfCosNode {
        var objRef = ""
        val resolved = if (value is COSObject) {
            objRef = "${value.objectNumber} ${value.generationNumber} R"
            value.`object`
        } else {
            value
        }

        return when (resolved) {
            null, is COSNull -> PdfCosNode(path, key, "null", "null", objRef)
            is COSBoolean -> PdfCosNode(path, key, "Boolean", resolved.value.toString(), objRef)
            is COSNumber -> PdfCosNode(path, key, "Number", resolved.toString(), objRef)
            is COSName -> PdfCosNode(path, key, "Name", "/${resolved.name}", objRef)
            is COSString -> PdfCosNode(path, key, "String", "\"${resolved.string.take(120)}\"", objRef)
            is COSStream -> {
                val len = runCatching { resolved.length }.getOrDefault(0L)
                val filter = resolved.getDictionaryObject(COSName.FILTER)?.toString() ?: "unfiltered"
                val preview = runCatching {
                    val raw = resolved.createRawInputStream().use { ins ->
                        val buf = ByteArray(minOf(len.toInt().coerceAtLeast(0), 2048))
                        val read = ins.read(buf)
                        if (read > 0) buf.copyOf(read) else ByteArray(0)
                    }
                    readBoundedUtf8(raw, 512)
                }.getOrNull()
                PdfCosNode(
                    path = path,
                    key = key,
                    typeLabel = "Stream",
                    summary = "$len B · filter=$filter",
                    objectRef = objRef,
                    streamBytes = len,
                    streamPreview = preview,
                )
            }
            is COSDictionary -> {
                if (!visited.add(resolved)) {
                    return PdfCosNode(
                        path = path,
                        key = key,
                        typeLabel = "Dict (ref)",
                        summary = "Already visited",
                        objectRef = objRef,
                        isTruncatedCycle = true,
                    )
                }
                val children = if (depth < MAX_COS_DEPTH) {
                    resolved.keySet().sortedBy { it.name }.take(MAX_COS_CHILDREN).map { childKey ->
                        buildCosNode(
                            path = "$path/${childKey.name}",
                            key = "/${childKey.name}",
                            value = resolved.getItem(childKey),
                            depth = depth + 1,
                            visited = visited,
                        )
                    }
                } else {
                    emptyList()
                }
                val typeHint = resolved.getNameAsString(COSName.TYPE)?.let { " /$it" } ?: ""
                PdfCosNode(
                    path = path,
                    key = key,
                    typeLabel = "Dict$typeHint",
                    summary = "${resolved.size()} entries",
                    objectRef = objRef,
                    children = children,
                )
            }
            is COSArray -> {
                val children = if (depth < MAX_COS_DEPTH) {
                    (0 until minOf(resolved.size(), MAX_COS_CHILDREN)).map { i ->
                        buildCosNode(
                            path = "$path[$i]",
                            key = "[$i]",
                            value = resolved.get(i),
                            depth = depth + 1,
                            visited = visited,
                        )
                    }
                } else {
                    emptyList()
                }
                PdfCosNode(path, key, "Array", "${resolved.size()} items", objRef, children = children)
            }
            else -> PdfCosNode(path, key, resolved::class.java.simpleName, resolved.toString().take(80), objRef)
        }
    }

    fun countEofMarkers(file: File): Int = runCatching {
        val tailBytes = if (file.length() > 256 * 1024) {
            // Read last 256 KB + scan in chunks for small-to-medium PDFs
            val total = file.length()
            file.inputStream().use { input ->
                var count = 0
                val buf = ByteArray(16 * 1024)
                var prev = ""
                var read = input.read(buf)
                var readTotal = 0L
                while (read > 0 && readTotal < 4 * 1024 * 1024L && total <= 8 * 1024 * 1024L) {
                    val chunk = prev + String(buf, 0, read, Charsets.ISO_8859_1)
                    count += Regex("%%EOF").findAll(chunk).count()
                    prev = chunk.takeLast(5)
                    readTotal += read
                    read = input.read(buf)
                }
                count.coerceAtLeast(1)
            }
        } else {
            val text = file.readText(Charsets.ISO_8859_1)
            Regex("%%EOF").findAll(text).count().coerceAtLeast(1)
        }
        tailBytes
    }.getOrDefault(1)

    fun formatCosScalar(value: COSBase?): String? = when (value) {
        is COSString -> value.string
        is COSName -> "/${value.name}"
        is COSNumber -> value.toString()
        is COSBoolean -> value.value.toString()
        else -> null
    }

    fun readBoundedUtf8(bytes: ByteArray, maxBytes: Int): String {
        if (bytes.isEmpty()) return ""
        val slice = if (bytes.size > maxBytes) bytes.copyOf(maxBytes) else bytes
        val text = String(slice, Charsets.UTF_8)
        return if (bytes.size > maxBytes) "$text\n… (truncated at ${maxBytes / 1024} KB)" else text
    }
}
