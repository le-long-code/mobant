package com.example.data.pdf

import android.content.Context
import com.example.data.export.PdfRepoCodec
import com.example.data.export.TutorialRepoManifest
import com.example.ui.pdfeditor.ByteBreakdownBucket
import com.example.ui.pdfeditor.PdfEmbeddedFileInfo
import com.example.ui.pdfeditor.PdfInspectionReport
import com.example.ui.pdfeditor.PdfPageAnatomy
import com.example.ui.pdfeditor.PrivacyFinding
import com.example.ui.pdfeditor.PrivacySeverity
import com.tom_roush.pdfbox.cos.COSBase
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.File
import java.util.Collections
import java.util.IdentityHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Read-only forensic PDF inspector backed by PDFBox-Android.
 * Enforces stream preview caps (16 KB) and visited-set cycle detection for COS traversal.
 */
object PdfInspectionEngine {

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
        val eofCount = PdfCosTreeInspector.countEofMarkers(pdfFile)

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
                    ?: PdfCosTreeInspector.formatCosScalar(infoCos.getDictionaryObject(key))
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
                    PdfCosTreeInspector.readBoundedUtf8(stream.readBytes(), PdfCosTreeInspector.MAX_PREVIEW_BYTES)
                }
            }.getOrNull()

            // Embedded Files (/Names -> /EmbeddedFiles)
            val embeddedFiles = PdfEmbeddedAndPageInspector.extractEmbeddedFilesInfo(doc)

            // Per-page anatomy & text extraction
            val stripper = runCatching { PDFTextStripper() }.getOrNull()
            val pages = (0 until doc.numberOfPages).map { idx ->
                val page = doc.getPage(idx)
                PdfEmbeddedAndPageInspector.inspectPage(page, idx, doc, stripper)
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
            val cosRoot = PdfCosTreeInspector.buildCosNode(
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
}
