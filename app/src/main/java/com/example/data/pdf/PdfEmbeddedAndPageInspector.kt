package com.example.data.pdf

import com.example.data.export.PdfRepoCodec
import com.example.ui.pdfeditor.PdfEmbeddedFileInfo
import com.example.ui.pdfeditor.PdfFontInfo
import com.example.ui.pdfeditor.PdfImageXObjectInfo
import com.example.ui.pdfeditor.PdfPageAnatomy
import com.example.ui.pdfeditor.PdfPageBoxInfo
import com.example.ui.pdfeditor.ZipEntryInfo
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDDocumentNameDictionary
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.common.filespecification.PDComplexFileSpecification
import com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream
import org.json.JSONObject

internal object PdfEmbeddedAndPageInspector {

    fun extractEmbeddedFilesInfo(doc: PDDocument): List<PdfEmbeddedFileInfo> {
        val out = mutableListOf<PdfEmbeddedFileInfo>()
        runCatching {
            val namesDict = PDDocumentNameDictionary(doc.documentCatalog)
            val efTree = namesDict.embeddedFiles ?: return@runCatching
            val allNames = linkedMapOf<String, PDComplexFileSpecification>()
            efTree.names?.let { allNames.putAll(it) }
            efTree.kids?.forEach { kid ->
                kid.names?.let { allNames.putAll(it) }
            }
            allNames.forEach { (key, spec) ->
                val ef = spec.embeddedFile ?: spec.embeddedFileUnicode ?: return@forEach
                val fileName = spec.fileUnicode ?: spec.file ?: key
                val mime = ef.subtype ?: "application/octet-stream"
                val uncompressedBytes = runCatching { ef.toByteArray() }.getOrElse { ByteArray(0) }
                val compressedBytes = runCatching { ef.cosObject.length }.getOrDefault(uncompressedBytes.size.toLong())
                val sha = PdfRepoCodec.sha256Bytes(uncompressedBytes)

                val textPreview = when {
                    mime.contains("json", true) ||
                        fileName.endsWith(".json", true) ||
                        mime.startsWith("text/") ||
                        fileName.endsWith(".md", true) ||
                        fileName.endsWith(".xml", true) -> {
                        val raw = PdfCosTreeInspector.readBoundedUtf8(
                            uncompressedBytes,
                            PdfCosTreeInspector.MAX_PREVIEW_BYTES,
                        )
                        if (fileName.endsWith(".json", true)) {
                            runCatching { JSONObject(raw).toString(2) }.getOrDefault(raw)
                        } else {
                            raw
                        }
                    }
                    else -> null
                }

                val zipEntries = if (fileName.endsWith(".zip", true) || mime.contains("zip", true)) {
                    inspectZipBytes(uncompressedBytes)
                } else {
                    emptyList()
                }

                out.add(
                    PdfEmbeddedFileInfo(
                        name = fileName,
                        mimeType = mime,
                        compressedBytes = compressedBytes,
                        uncompressedBytes = uncompressedBytes.size.toLong(),
                        sha256 = sha,
                        textPreview = textPreview,
                        zipEntries = zipEntries,
                    ),
                )
            }
        }
        return out
    }

    private fun inspectZipBytes(bytes: ByteArray): List<ZipEntryInfo> {
        if (bytes.isEmpty()) return emptyList()
        val entries = mutableListOf<ZipEntryInfo>()
        runCatching {
            ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
                var entry = zis.nextEntry
                while (entry != null && entries.size < 200) {
                    if (!entry.isDirectory) {
                        val data = zis.readBytes()
                        val name = entry.name
                        val isImg = name.endsWith(".png", true) ||
                            name.endsWith(".webp", true) ||
                            name.endsWith(".jpg", true) ||
                            name.endsWith(".jpeg", true)
                        entries.add(
                            ZipEntryInfo(
                                name = name,
                                compressedBytes = entry.compressedSize.coerceAtLeast(0L),
                                uncompressedBytes = data.size.toLong(),
                                sha256 = PdfRepoCodec.sha256Bytes(data),
                                isImage = isImg,
                            ),
                        )
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
        }
        return entries
    }

    fun inspectPage(
        page: PDPage,
        idx: Int,
        doc: PDDocument,
        stripper: PDFTextStripper?,
    ): PdfPageAnatomy {
        val images = mutableListOf<PdfImageXObjectInfo>()
        var formCount = 0
        val fonts = mutableListOf<PdfFontInfo>()

        val res = page.resources
        if (res != null) {
            runCatching {
                res.xObjectNames?.forEach { xName ->
                    val xObj = runCatching { res.getXObject(xName) }.getOrNull()
                    when (xObj) {
                        is PDImageXObject -> {
                            val filters = xObj.cosObject.getDictionaryObject(COSName.FILTER)?.toString() ?: "None"
                            val estBytes = runCatching { xObj.cosObject.length }.getOrDefault(0L)
                            images.add(
                                PdfImageXObjectInfo(
                                    name = xName.name,
                                    widthPx = xObj.width,
                                    heightPx = xObj.height,
                                    colorSpace = xObj.colorSpace?.name ?: "Unknown",
                                    bitsPerComponent = xObj.bitsPerComponent,
                                    filters = filters,
                                    estimatedBytes = estBytes,
                                ),
                            )
                        }
                        is PDFormXObject -> formCount++
                    }
                }
            }
            runCatching {
                res.fontNames?.forEach { fName ->
                    val font = runCatching { res.getFont(fName) }.getOrNull()
                    if (font != null) {
                        val name = font.name ?: fName.name
                        val isSubset = name.length > 7 && name[6] == '+'
                        val isEmbedded = runCatching { font.isEmbedded }.getOrDefault(false)
                        fonts.add(
                            PdfFontInfo(
                                name = name,
                                subType = font.subType ?: "Font",
                                isEmbedded = isEmbedded,
                                isSubset = isSubset,
                            ),
                        )
                    }
                }
            }
        }

        val annots = runCatching { page.annotations }.getOrDefault(emptyList())
        val annotSubtypes = annots.mapNotNull { it.subtype }.distinct()

        // Content stream bytes & snippet (bounded)
        var streamBytes = 0L
        var streamSnippet = ""
        var hasDarkFill = false
        runCatching {
            val bytes = page.contents?.readBytes() ?: ByteArray(0)
            streamBytes = bytes.size.toLong()
            val sample = PdfCosTreeInspector.readBoundedUtf8(bytes, 4096)
            streamSnippet = sample.take(1200)
            // Heuristic: dark RGB/gray non-stroking fill followed by rectangle draw ("re" + "f")
            hasDarkFill = Regex("""(0(\.0+)?\s+){1,3}(g|rg)\s+[\d.\s]+re\s+f\*?""").containsMatchIn(sample)
        }

        val text = runCatching {
            if (stripper != null) {
                stripper.startPage = idx + 1
                stripper.endPage = idx + 1
                stripper.getText(doc).trim()
            } else ""
        }.getOrDefault("")

        return PdfPageAnatomy(
            pageIndex = idx,
            rotationDeg = ((page.rotation % 360) + 360) % 360,
            mediaBox = page.mediaBox.toBoxInfo("MediaBox") ?: PdfPageBoxInfo("MediaBox", 0f, 0f, 595f, 842f),
            cropBox = page.cropBox?.takeIf { it != page.mediaBox }?.toBoxInfo("CropBox"),
            bleedBox = page.bleedBox?.takeIf { it != page.mediaBox }?.toBoxInfo("BleedBox"),
            trimBox = page.trimBox?.takeIf { it != page.mediaBox }?.toBoxInfo("TrimBox"),
            artBox = page.artBox?.takeIf { it != page.mediaBox }?.toBoxInfo("ArtBox"),
            images = images,
            fonts = fonts,
            formXObjectCount = formCount,
            annotationCount = annots.size,
            annotationSubtypes = annotSubtypes,
            contentStreamBytes = streamBytes,
            contentStreamSnippet = streamSnippet,
            extractedText = text,
            hasDarkFillOperators = hasDarkFill,
        )
    }

    private fun PDRectangle?.toBoxInfo(label: String): PdfPageBoxInfo? = this?.let {
        PdfPageBoxInfo(
            label = label,
            left = it.lowerLeftX,
            bottom = it.lowerLeftY,
            right = it.upperRightX,
            top = it.upperRightY,
        )
    }
}
