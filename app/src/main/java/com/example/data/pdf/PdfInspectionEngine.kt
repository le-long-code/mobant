package com.example.data.pdf

import android.content.Context
import com.example.data.export.PdfRepoCodec
import com.example.data.export.TutorialRepoManifest
import com.example.ui.pdfeditor.ByteBreakdownBucket
import com.example.ui.pdfeditor.PdfCosNode
import com.example.ui.pdfeditor.PdfEmbeddedFileInfo
import com.example.ui.pdfeditor.PdfFontInfo
import com.example.ui.pdfeditor.PdfImageXObjectInfo
import com.example.ui.pdfeditor.PdfInspectionReport
import com.example.ui.pdfeditor.PdfPageAnatomy
import com.example.ui.pdfeditor.PdfPageBoxInfo
import com.example.ui.pdfeditor.PrivacyFinding
import com.example.ui.pdfeditor.PrivacySeverity
import com.example.ui.pdfeditor.ZipEntryInfo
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
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDDocumentNameDictionary
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.common.filespecification.PDComplexFileSpecification
import com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.ByteArrayInputStream
import java.io.File
import java.util.Collections
import java.util.IdentityHashMap
import java.util.zip.ZipInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Read-only forensic PDF inspector backed by PDFBox-Android.
 * Enforces stream preview caps (16 KB) and visited-set cycle detection for COS traversal.
 */
object PdfInspectionEngine {

    private const val MAX_PREVIEW_BYTES = 16 * 1024
    private const val MAX_COS_DEPTH = 4
    private const val MAX_COS_CHILDREN = 40
    private val STANDARD_INFO_KEYS = setOf(
        "Title", "Author", "Subject", "Keywords", "Creator", "Producer",
        "CreationDate", "ModDate", "Trapped",
    )

    suspend fun inspectPdf(
        context: Context,
        pdfFile: File,
        displayName: String = pdfFile.name,
    ): PdfInspectionReport = withContext(Dispatchers.IO) {
        PdfRepoCodec.ensurePdfBoxInit(context)
        val fileSize = pdfFile.length()
        val eofCount = countEofMarkers(pdfFile)

        PDDocument.load(pdfFile).use { doc ->
            val version = "PDF ${doc.version}"
            val isEncrypted = doc.isEncrypted
            val perms = doc.currentAccessPermission
            val permSummary = if (!isEncrypted) {
                "Unrestricted (no encryption)"
            } else {
                buildList {
                    if (perms.canPrint()) add("Print")
                    if (perms.canExtractContent()) add("Copy")
                    if (perms.canModify()) add("Modify")
                    if (perms.canModifyAnnotations()) add("Annotate")
                    if (perms.canFillInForm()) add("Forms")
                }.joinToString(", ").ifBlank { "Restricted" }
            }

            // Split Info dictionary into Standard vs Custom (MOBANT-* and other custom keys)
            val infoStd = LinkedHashMap<String, String>()
            val infoCustom = LinkedHashMap<String, String>()
            val infoCos = doc.documentInformation?.cosObject
            infoCos?.keySet()?.sortedBy { it.name }?.forEach { key ->
                val rawValue = (doc.documentInformation.getPropertyStringValue(key.name)?.toString())
                    ?: formatCosScalar(infoCos.getDictionaryObject(key))
                if (rawValue != null) {
                    if (key.name in STANDARD_INFO_KEYS) {
                        infoStd[key.name] = rawValue
                    } else {
                        infoCustom[key.name] = rawValue
                    }
                }
            }

            // XMP metadata XML (size-capped)
            val xmpXml = runCatching {
                doc.documentCatalog.metadata?.exportXMPMetadata()?.use { stream ->
                    readBoundedUtf8(stream.readBytes(), MAX_PREVIEW_BYTES)
                }
            }.getOrNull()

            // Embedded Files (/Names -> /EmbeddedFiles)
            val embeddedFiles = extractEmbeddedFilesInfo(doc)

            // Per-page anatomy & text extraction
            val stripper = runCatching { PDFTextStripper() }.getOrNull()
            val pages = (0 until doc.numberOfPages).map { idx ->
                val page = doc.getPage(idx)
                inspectPage(page, idx, doc, stripper)
            }

            // Detect manifest schema for detector registry
            val manifestEntry = embeddedFiles.firstOrNull {
                it.name.equals(TutorialRepoManifest.MANIFEST_ENTRY_NAME, ignoreCase = true)
            }
            val manifestSchema = manifestEntry?.textPreview?.let { raw ->
                runCatching { JSONObject(raw).optString("schemaVersion").ifBlank { null } }.getOrNull()
            }
            val detected = PdfFormatDetectorRegistry.detectAll(
                infoStandard = infoStd,
                infoCustom = infoCustom,
                embeddedFileNames = embeddedFiles.map { it.name },
                manifestSchema = manifestSchema,
            )

            // Proportional byte breakdown
            val byteBreakdown = computeByteBreakdown(
                fileSize = fileSize,
                embeddedFiles = embeddedFiles,
                pages = pages,
            )

            // Privacy & Redaction Leak Audit
            val privacyFindings = evaluatePrivacyFindings(
                infoStandard = infoStd,
                infoCustom = infoCustom,
                embeddedFiles = embeddedFiles,
                pages = pages,
                xmpPresent = !xmpXml.isNullOrBlank(),
            )

            // Cycle-safe read-only COS dictionary tree
            val visited = Collections.newSetFromMap(IdentityHashMap<COSBase, Boolean>())
            val cosRoot = buildCosNode(
                path = "root",
                key = "Catalog (Trailer.Root)",
                value = doc.documentCatalog.cosObject,
                depth = 0,
                visited = visited,
            )

            PdfInspectionReport(
                fileName = displayName,
                fileSizeBytes = fileSize,
                pdfVersion = version,
                pageCount = doc.numberOfPages,
                isEncrypted = isEncrypted,
                permissionSummary = permSummary,
                eofMarkerCount = eofCount,
                hasIncrementalUpdates = eofCount > 1,
                infoStandard = infoStd,
                infoCustom = infoCustom,
                xmpMetadataXml = xmpXml,
                embeddedFiles = embeddedFiles,
                pages = pages,
                byteBreakdown = byteBreakdown,
                privacyFindings = privacyFindings,
                cosRoot = cosRoot,
                detectedFormatIds = detected.map { it.detectorId },
            )
        }
    }

    /**
     * Pure-logic privacy finding evaluator (also reused directly in JVM tests).
     */
    fun evaluatePrivacyFindings(
        infoStandard: Map<String, String>,
        infoCustom: Map<String, String>,
        embeddedFiles: List<PdfEmbeddedFileInfo>,
        pages: List<PdfPageAnatomy>,
        xmpPresent: Boolean,
    ): List<PrivacyFinding> = buildList {
        val pagesWithText = pages.count { it.extractedText.isNotBlank() }
        val suspiciousDarkBoxPages = pages.filter { it.hasDarkFillOperators && it.extractedText.isNotBlank() }

        if (suspiciousDarkBoxPages.isNotEmpty()) {
            add(
                PrivacyFinding(
                    code = "POSSIBLE_UNREDACTED_BOX",
                    title = "Dark rectangles over live text detected",
                    detail = "Page(s) ${suspiciousDarkBoxPages.joinToString { (it.pageIndex + 1).toString() }} contain solid dark fill operators AND extractable text. Verify redactions were rasterized, not just painted over.",
                    severity = PrivacySeverity.HIGH,
                ),
            )
        }
        if (embeddedFiles.isNotEmpty()) {
            add(
                PrivacyFinding(
                    code = "EMBEDDED_FILES_PRESENT",
                    title = "${embeddedFiles.size} embedded file(s) attached",
                    detail = "Hidden attachments (${embeddedFiles.joinToString { it.name }}) travel inside the PDF even when invisible in standard viewers.",
                    severity = PrivacySeverity.WARN,
                ),
            )
        }
        if (infoCustom.isNotEmpty()) {
            add(
                PrivacyFinding(
                    code = "CUSTOM_METADATA_PRESENT",
                    title = "${infoCustom.size} custom Info header key(s)",
                    detail = "Non-standard Info keys: ${infoCustom.keys.joinToString(", ")}.",
                    severity = PrivacySeverity.INFO,
                ),
            )
        }
        val sensitiveStd = listOf("Author", "Creator", "Title", "Subject", "Keywords")
            .filter { !infoStandard[it].isNullOrBlank() }
        if (sensitiveStd.isNotEmpty()) {
            add(
                PrivacyFinding(
                    code = "STANDARD_METADATA_PRESENT",
                    title = "Standard Info metadata present",
                    detail = "Contains: ${sensitiveStd.joinToString(", ")}.",
                    severity = PrivacySeverity.INFO,
                ),
            )
        }
        if (xmpPresent) {
            add(
                PrivacyFinding(
                    code = "XMP_METADATA_PRESENT",
                    title = "XMP XML metadata stream attached",
                    detail = "Inspect the XMP preview under Overview for tool history or hidden labels.",
                    severity = PrivacySeverity.INFO,
                ),
            )
        }
        if (pagesWithText == 0 && pages.isNotEmpty()) {
            add(
                PrivacyFinding(
                    code = "NO_SELECTABLE_TEXT",
                    title = "Zero extractable text streams",
                    detail = "All pages are image-only / rasterized (expected for flattened or redacted exports).",
                    severity = PrivacySeverity.INFO,
                ),
            )
        }
    }

    private fun extractEmbeddedFilesInfo(doc: PDDocument): List<PdfEmbeddedFileInfo> {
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
                        val raw = readBoundedUtf8(uncompressedBytes, MAX_PREVIEW_BYTES)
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

    private fun inspectPage(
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
            val sample = readBoundedUtf8(bytes, 4096)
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

    private fun computeByteBreakdown(
        fileSize: Long,
        embeddedFiles: List<PdfEmbeddedFileInfo>,
        pages: List<PdfPageAnatomy>,
    ): List<ByteBreakdownBucket> {
        val manifestBytes = embeddedFiles
            .filter { it.name.endsWith(".json", true) }
            .sumOf { it.compressedBytes }
        val assetsZipBytes = embeddedFiles
            .filter { !it.name.endsWith(".json", true) }
            .sumOf { it.compressedBytes }
        val visibleImageBytes = pages.sumOf { p -> p.images.sumOf { it.estimatedBytes } }
        val contentStreamBytes = pages.sumOf { it.contentStreamBytes }
        val accounted = manifestBytes + assetsZipBytes + visibleImageBytes + contentStreamBytes
        val overhead = (fileSize - accounted).coerceAtLeast(0L)

        return buildList {
            if (visibleImageBytes > 0) add(ByteBreakdownBucket("Visible Page Images", visibleImageBytes))
            if (contentStreamBytes > 0) add(ByteBreakdownBucket("Page Content Streams", contentStreamBytes))
            if (manifestBytes > 0) add(ByteBreakdownBucket("Embedded JSON Manifest", manifestBytes))
            if (assetsZipBytes > 0) add(ByteBreakdownBucket("Embedded Assets / ZIP", assetsZipBytes))
            add(ByteBreakdownBucket("Fonts, Catalog & Overhead", overhead))
        }
    }

    private fun buildCosNode(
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

    private fun countEofMarkers(file: File): Int = runCatching {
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

    private fun formatCosScalar(value: COSBase?): String? = when (value) {
        is COSString -> value.string
        is COSName -> "/${value.name}"
        is COSNumber -> value.toString()
        is COSBoolean -> value.value.toString()
        else -> null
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

    private fun readBoundedUtf8(bytes: ByteArray, maxBytes: Int): String {
        if (bytes.isEmpty()) return ""
        val slice = if (bytes.size > maxBytes) bytes.copyOf(maxBytes) else bytes
        val text = String(slice, Charsets.UTF_8)
        return if (bytes.size > maxBytes) "$text\n… (truncated at ${maxBytes / 1024} KB)" else text
    }
}
