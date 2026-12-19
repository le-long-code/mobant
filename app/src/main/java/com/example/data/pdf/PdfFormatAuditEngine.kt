package com.example.data.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import com.example.data.export.DecodedPixelFrame
import com.example.data.export.PdfRepoCodec
import com.example.data.export.StepAssetEncoding
import com.example.data.export.TutorialPatchCodec
import com.example.data.export.TutorialRepoManifest
import com.example.ui.pdfeditor.FormatAuditResult
import com.example.ui.pdfeditor.IntegrityCheckItem
import com.example.ui.pdfeditor.IntegrityStatus
import com.example.ui.pdfeditor.PatchVisualMode
import com.example.ui.pdfeditor.PdfDiffResult
import com.example.ui.pdfeditor.PdfInspectionReport
import com.example.ui.pdfeditor.StepPatchAudit
import com.example.ui.pdfeditor.XRayLayerInfo
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDDocumentNameDictionary
import java.io.ByteArrayInputStream
import java.io.File
import java.util.zip.ZipInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject

data class PatchVisualDebugFrames(
    val stepTitle: String,
    val baseKeyframe: Bitmap?,
    val reconstructed: Bitmap?,
    val bboxOverlay: Bitmap?,
    val alphaMaskCheckerboard: Bitmap?,
    val caption: String,
)

/**
 * Ground-truth Format Lab auditor reusing [PdfRepoCodec] and [TutorialPatchCodec].
 * Audits MOBANT tutorial Repo PDFs (v1/v2), maps live payloads onto the 3-layer X-Ray diagram,
 * decodes 4-way visual patch-frame comparisons, diffs two PDFs, and exports forensic reports.
 */
object PdfFormatAuditEngine {

    suspend fun auditPdfFormat(
        context: Context,
        pdfFile: File,
        report: PdfInspectionReport,
        verifyChecksums: Boolean = true,
        onProgress: (String) -> Unit = {},
    ): FormatAuditResult = withContext(Dispatchers.IO) {
        PdfRepoCodec.ensurePdfBoxInit(context)

        val manifestEntry = report.embeddedFiles.firstOrNull {
            it.name.equals(TutorialRepoManifest.MANIFEST_ENTRY_NAME, ignoreCase = true)
        }
        val manifestSchema = manifestEntry?.textPreview?.let { raw ->
            runCatching { JSONObject(raw).optString("schemaVersion").ifBlank { null } }.getOrNull()
        }
        val detected = PdfFormatDetectorRegistry.detectAll(
            infoStandard = report.infoStandard,
            infoCustom = report.infoCustom,
            embeddedFileNames = report.embeddedFiles.map { it.name },
            manifestSchema = manifestSchema,
        )

        var manifest: TutorialRepoManifest? = null
        var rawManifestPretty: String? = manifestEntry?.textPreview
        val assetBytesMap = LinkedHashMap<String, ByteArray>()

        PDDocument.load(pdfFile).use { doc ->
            manifest = PdfRepoCodec.readManifestFromDoc(doc)
            if (manifest != null) {
                rawManifestPretty = runCatching {
                    JSONObject(PdfRepoCodec.encodeManifest(manifest!!)).toString(2)
                }.getOrDefault(rawManifestPretty)
            }
            if (verifyChecksums && manifest != null) {
                onProgress("Reading embedded mobant_assets.zip…")
                val namesDict = PDDocumentNameDictionary(doc.documentCatalog)
                val efTree = namesDict.embeddedFiles
                val spec = efTree?.names?.get(TutorialRepoManifest.ASSETS_ZIP_ENTRY_NAME)
                    ?: efTree?.kids?.firstNotNullOfOrNull { it.names?.get(TutorialRepoManifest.ASSETS_ZIP_ENTRY_NAME) }
                val zipBytes = spec?.embeddedFile?.toByteArray()
                if (zipBytes != null) {
                    ZipInputStream(ByteArrayInputStream(zipBytes)).use { zis ->
                        var entry = zis.nextEntry
                        while (entry != null) {
                            if (!entry.isDirectory) {
                                assetBytesMap[entry.name] = zis.readBytes()
                            }
                            zis.closeEntry()
                            entry = zis.nextEntry
                        }
                    }
                }
            }
        }

        val headerMobant = report.infoCustom.filterKeys { it.startsWith("MOBANT-") }
        val checks = mutableListOf<IntegrityCheckItem>()
        val stepAudits = mutableListOf<StepPatchAudit>()
        var keyframeCount = 0
        var patchCount = 0
        var totalAssetBytes = 0L

        val m = manifest
        if (m != null) {
            // Header vs Manifest cross-checks
            val hdrHash = headerMobant[TutorialRepoManifest.INFO_KEY_HASH].orEmpty()
            checks.add(
                IntegrityCheckItem(
                    label = "MOBANT-ContentHash ↔ manifest.contentHash",
                    expected = m.contentHash.take(16).ifBlank { "—" },
                    actual = hdrHash.take(16).ifBlank { "missing" },
                    status = when {
                        hdrHash.isBlank() -> IntegrityStatus.WARN
                        hdrHash == m.contentHash -> IntegrityStatus.PASS
                        else -> IntegrityStatus.MISMATCH
                    },
                    note = "Fast Info header lets MOBANT detect sync changes without unzipping assets.",
                ),
            )

            val hdrRev = headerMobant[TutorialRepoManifest.INFO_KEY_REVISION].orEmpty()
            checks.add(
                IntegrityCheckItem(
                    label = "MOBANT-Revision ↔ manifest.revision",
                    expected = m.revision.toString(),
                    actual = hdrRev.ifBlank { "missing" },
                    status = when {
                        hdrRev.isBlank() -> IntegrityStatus.WARN
                        hdrRev == m.revision.toString() -> IntegrityStatus.PASS
                        else -> IntegrityStatus.MISMATCH
                    },
                ),
            )

            val hdrSlides = headerMobant[TutorialRepoManifest.INFO_KEY_SLIDE_COUNT].orEmpty()
            checks.add(
                IntegrityCheckItem(
                    label = "Slide count ↔ PDF pageCount",
                    expected = "${m.renderedSlideCount} slides",
                    actual = "${report.pageCount} pages (hdr: ${hdrSlides.ifBlank { "—" }})",
                    status = if (m.renderedSlideCount == report.pageCount) IntegrityStatus.PASS else IntegrityStatus.WARN,
                    note = "Differs if pages were manually added/deleted/merged outside Tutorials.",
                ),
            )

            val decodedKeyframes = LinkedHashMap<String, DecodedPixelFrame>()
            m.steps.forEachIndexed { i, step ->
                coroutineContext.ensureActive()
                val rawBytes = assetBytesMap[step.assetEntryName]
                val enc = step.assetEncoding
                val isKeyframe = enc == StepAssetEncoding.FULL.name || step.baseStepUid.isNullOrBlank()
                if (isKeyframe) keyframeCount++ else patchCount++

                val zipInfo = report.embeddedFiles
                    .flatMap { it.zipEntries }
                    .firstOrNull { it.name == step.assetEntryName }
                val storedBytes = rawBytes?.size?.toLong() ?: zipInfo?.compressedBytes ?: 0L
                val uncompBytes = rawBytes?.size?.toLong() ?: zipInfo?.uncompressedBytes ?: 0L
                totalAssetBytes += storedBytes

                var assetShaStatus = IntegrityStatus.WARN
                var assetShaActual = "not verified"
                var pixelShaStatus = IntegrityStatus.WARN
                var pixelShaActual = "not verified"

                if (verifyChecksums) {
                    onProgress("Verifying step ${i + 1} of ${m.steps.size}…")
                    if (rawBytes == null) {
                        assetShaStatus = IntegrityStatus.MISSING
                        assetShaActual = "entry missing"
                        pixelShaStatus = IntegrityStatus.MISSING
                        pixelShaActual = "entry missing"
                    } else {
                        assetShaActual = PdfRepoCodec.sha256Bytes(rawBytes)
                        assetShaStatus = if (step.assetSha256.isBlank() || assetShaActual == step.assetSha256) {
                            IntegrityStatus.PASS
                        } else {
                            IntegrityStatus.MISMATCH
                        }

                        val decoded = TutorialPatchCodec.decodeRawPixelFrame(rawBytes)
                        val reconstructed: DecodedPixelFrame? = when {
                            decoded == null -> null
                            enc == StepAssetEncoding.FULL.name -> {
                                decodedKeyframes[step.stepUid] = decoded
                                decoded
                            }
                            else -> {
                                val base = step.baseStepUid?.let { decodedKeyframes[it] }
                                val px = step.patchX
                                val py = step.patchY
                                val pw = step.patchW
                                val ph = step.patchH
                                if (base != null && px != null && py != null && pw != null && ph != null) {
                                    runCatching {
                                        TutorialPatchCodec.reconstructPatchFrame(
                                            baseFrame = base,
                                            patchFrame = decoded,
                                            encoding = if (enc == StepAssetEncoding.ALPHA_PATCH.name) {
                                                StepAssetEncoding.ALPHA_PATCH
                                            } else {
                                                StepAssetEncoding.DIRTY_RECT
                                            },
                                            patchX = px,
                                            patchY = py,
                                            patchW = pw,
                                            patchH = ph,
                                        )
                                    }.getOrNull()
                                } else {
                                    null
                                }
                            }
                        }

                        if (step.pixelSha256.isBlank()) {
                            pixelShaStatus = IntegrityStatus.WARN
                            pixelShaActual = "v1 (no pixelSha256)"
                        } else if (reconstructed == null) {
                            pixelShaStatus = IntegrityStatus.MISSING
                            pixelShaActual = "base/patch decode failed"
                        } else {
                            pixelShaActual = TutorialPatchCodec.computePixelSha256(
                                reconstructed.width,
                                reconstructed.height,
                                reconstructed.pixels,
                            )
                            pixelShaStatus = if (pixelShaActual == step.pixelSha256) {
                                IntegrityStatus.PASS
                            } else {
                                IntegrityStatus.MISMATCH
                            }
                        }
                    }
                }

                val fallbackHint = when {
                    !isKeyframe -> "Patch → ${step.baseStepUid?.take(8)}"
                    i == 0 -> "Initial Keyframe"
                    i % maxOf(1, m.keyframeInterval) == 0 -> "Interval Keyframe"
                    m.repoAssetEncoding.contains("PATCH") -> "Fallback/New Keyframe"
                    else -> "Full Asset"
                }

                stepAudits.add(
                    StepPatchAudit(
                        stepUid = step.stepUid,
                        orderIndex = step.orderIndex,
                        stepTitle = step.stepTitle,
                        assetEntryName = step.assetEntryName,
                        encoding = enc,
                        baseStepUid = step.baseStepUid,
                        patchX = step.patchX,
                        patchY = step.patchY,
                        patchW = step.patchW,
                        patchH = step.patchH,
                        pixelWidth = step.pixelWidth,
                        pixelHeight = step.pixelHeight,
                        storedBytes = storedBytes,
                        uncompressedBytes = uncompBytes,
                        assetSha256Status = assetShaStatus,
                        assetSha256Actual = assetShaActual,
                        pixelSha256Status = pixelShaStatus,
                        pixelSha256Actual = pixelShaActual,
                        fallbackHint = fallbackHint,
                        isKeyframe = isKeyframe,
                    ),
                )
            }

            if (verifyChecksums) {
                val assetMismatches = stepAudits.count { it.assetSha256Status == IntegrityStatus.MISMATCH || it.assetSha256Status == IntegrityStatus.MISSING }
                val pixelMismatches = stepAudits.count { it.pixelSha256Status == IntegrityStatus.MISMATCH || it.pixelSha256Status == IntegrityStatus.MISSING }
                checks.add(
                    IntegrityCheckItem(
                        label = "Embedded asset SHA-256 (${stepAudits.size} entries)",
                        expected = "0 mismatches",
                        actual = if (assetMismatches == 0) "All PASS" else "$assetMismatches failed",
                        status = if (assetMismatches == 0) IntegrityStatus.PASS else IntegrityStatus.MISMATCH,
                    ),
                )
                checks.add(
                    IntegrityCheckItem(
                        label = "Canonical pixelSha256 reconstruction",
                        expected = "Bit-exact IntArray match",
                        actual = if (pixelMismatches == 0) "All verified" else "$pixelMismatches failed",
                        status = when {
                            stepAudits.all { it.pixelSha256Status == IntegrityStatus.WARN } -> IntegrityStatus.WARN
                            pixelMismatches == 0 -> IntegrityStatus.PASS
                            else -> IntegrityStatus.MISMATCH
                        },
                        note = "Proves lossless patch reconstruction independent of PNG/WebP zlib metadata.",
                    ),
                )
            }
        } else {
            checks.add(
                IntegrityCheckItem(
                    label = "MOBANT tutorial manifest",
                    expected = "mobant_manifest.json",
                    actual = "Not present",
                    status = IntegrityStatus.WARN,
                    note = "This PDF is a standard PDF or uses a custom non-MOBANT format.",
                ),
            )
        }

        // Build 3-Layer Visual X-Ray Data
        val visibleBytes = report.byteBreakdown
            .filter { it.label.startsWith("Visible") || it.label.startsWith("Page Content") }
            .sumOf { it.bytes }
        val manifestBytes = report.embeddedFiles
            .filter { it.name.equals(TutorialRepoManifest.MANIFEST_ENTRY_NAME, true) }
            .sumOf { it.compressedBytes }
        val zipBytes = report.embeddedFiles
            .filter { it.name.equals(TutorialRepoManifest.ASSETS_ZIP_ENTRY_NAME, true) }
            .sumOf { it.compressedBytes }

        val layers = listOf(
            XRayLayerInfo(
                layerNumber = 1,
                title = "Visible Slides Layer",
                subtitle = "Standard ISO 32000 pages rendered by any PDF viewer",
                pdfLocation = "/Root → /Pages → /Kids[0..${(report.pageCount - 1).coerceAtLeast(0)}]",
                byteEstimate = visibleBytes,
                keyDetails = listOf(
                    "Pages" to report.pageCount.toString(),
                    "Embedded Images" to report.pages.sumOf { it.images.size }.toString(),
                    "Extractable Text" to "${report.pages.sumOf { it.extractedText.length }} chars",
                ),
                sampleSnippet = report.pages.firstOrNull()?.contentStreamSnippet?.take(220)
                    ?: "No content stream sample available.",
                isPresent = report.pageCount > 0,
            ),
            XRayLayerInfo(
                layerNumber = 2,
                title = "Fast-Scan Header Layer",
                subtitle = "Custom Info dictionary keys for instant scanning without unzipping",
                pdfLocation = "Trailer → /Info dictionary (MOBANT-* keys)",
                byteEstimate = headerMobant.entries.sumOf { (it.key.length + it.value.length).toLong() },
                keyDetails = if (headerMobant.isNotEmpty()) {
                    headerMobant.entries.map { it.key to it.value }
                } else {
                    listOf("Status" to "No MOBANT-* keys in /Info")
                },
                sampleSnippet = if (headerMobant.isNotEmpty()) {
                    headerMobant.entries.joinToString("\n") { "/${it.key} (${it.value})" }
                } else {
                    report.infoCustom.entries.joinToString("\n") { "/${it.key} (${it.value})" }
                        .ifBlank { "No custom Info keys present." }
                },
                isPresent = headerMobant.isNotEmpty() || report.infoCustom.isNotEmpty(),
            ),
            XRayLayerInfo(
                layerNumber = 3,
                title = "Round-Trip Payload Layer",
                subtitle = "Hidden lossless assets & JSON manifest inside /Names/EmbeddedFiles",
                pdfLocation = "/Root → /Names → /EmbeddedFiles",
                byteEstimate = manifestBytes + zipBytes,
                keyDetails = listOf(
                    "Manifest" to (m?.schemaVersion ?: "Not found"),
                    "Encoding" to (m?.repoAssetEncoding ?: "—"),
                    "Keyframes / Patches" to "$keyframeCount / $patchCount",
                    "Attachments" to report.embeddedFiles.size.toString(),
                ),
                sampleSnippet = rawManifestPretty?.take(360)
                    ?: report.embeddedFiles.joinToString("\n") { "${it.name} (${it.mimeType}, ${it.uncompressedBytes} B)" }
                        .ifBlank { "No embedded files found." },
                isPresent = report.embeddedFiles.isNotEmpty(),
            ),
        )

        FormatAuditResult(
            detectedFormats = detected,
            layers = layers,
            checks = checks,
            manifestJsonPretty = rawManifestPretty,
            schemaVersion = m?.schemaVersion,
            repoAssetEncoding = m?.repoAssetEncoding,
            keyframeInterval = m?.keyframeInterval ?: TutorialPatchCodec.DEFAULT_KEYFRAME_INTERVAL,
            totalEmbeddedAssetBytes = totalAssetBytes,
            keyframeCount = keyframeCount,
            patchCount = patchCount,
            stepAudits = stepAudits,
            checksumsVerified = verifyChecksums && m != null,
        )
    }

    /**
     * Decodes a 4-way visual comparator for any step in a MOBANT Repo PDF:
     * Base Keyframe, Reconstructed Final Frame, Dirty-Rect Bounding Box Overlay,
     * and Checkerboard Alpha-Mask Sparse Patch View.
     */
    suspend fun decodePatchDebugFrames(
        context: Context,
        pdfFile: File,
        targetStepUid: String,
    ): PatchVisualDebugFrames? = withContext(Dispatchers.IO) {
        PdfRepoCodec.ensurePdfBoxInit(context)
        PDDocument.load(pdfFile).use { doc ->
            val manifest = PdfRepoCodec.readManifestFromDoc(doc) ?: return@withContext null
            val step = manifest.steps.firstOrNull { it.stepUid == targetStepUid } ?: return@withContext null
            val namesDict = PDDocumentNameDictionary(doc.documentCatalog)
            val efTree = namesDict.embeddedFiles
            val spec = efTree?.names?.get(TutorialRepoManifest.ASSETS_ZIP_ENTRY_NAME)
                ?: efTree?.kids?.firstNotNullOfOrNull { it.names?.get(TutorialRepoManifest.ASSETS_ZIP_ENTRY_NAME) }
                ?: return@withContext null
            val zipBytes = spec.embeddedFile?.toByteArray() ?: return@withContext null

            val entries = mutableMapOf<String, ByteArray>()
            ZipInputStream(ByteArrayInputStream(zipBytes)).use { zis ->
                var e = zis.nextEntry
                while (e != null) {
                    if (!e.isDirectory) {
                        val needed = e.name == step.assetEntryName ||
                            (step.baseStepUid != null && manifest.steps.any {
                                it.stepUid == step.baseStepUid && it.assetEntryName == e.name
                            })
                        if (needed) entries[e.name] = zis.readBytes()
                    }
                    zis.closeEntry()
                    e = zis.nextEntry
                }
            }

            val stepBytes = entries[step.assetEntryName] ?: return@withContext null
            val stepFrame = TutorialPatchCodec.decodeRawPixelFrame(stepBytes) ?: return@withContext null

            if (step.assetEncoding == StepAssetEncoding.FULL.name || step.baseStepUid.isNullOrBlank()) {
                val fullBmp = TutorialPatchCodec.pixelFrameToBitmap(stepFrame)
                return@withContext PatchVisualDebugFrames(
                    stepTitle = step.stepTitle,
                    baseKeyframe = fullBmp,
                    reconstructed = fullBmp,
                    bboxOverlay = fullBmp,
                    alphaMaskCheckerboard = fullBmp,
                    caption = "Keyframe (${step.assetEncoding}) — stored as a complete lossless image (${stepBytes.size} B).",
                )
            }

            val baseStep = manifest.steps.firstOrNull { it.stepUid == step.baseStepUid } ?: return@withContext null
            val baseBytes = entries[baseStep.assetEntryName] ?: return@withContext null
            val baseFrame = TutorialPatchCodec.decodeRawPixelFrame(baseBytes) ?: return@withContext null

            val px = step.patchX ?: return@withContext null
            val py = step.patchY ?: return@withContext null
            val pw = step.patchW ?: return@withContext null
            val ph = step.patchH ?: return@withContext null
            val enc = if (step.assetEncoding == StepAssetEncoding.ALPHA_PATCH.name) {
                StepAssetEncoding.ALPHA_PATCH
            } else {
                StepAssetEncoding.DIRTY_RECT
            }

            val reconFrame = TutorialPatchCodec.reconstructPatchFrame(baseFrame, stepFrame, enc, px, py, pw, ph)
            val baseBmp = TutorialPatchCodec.pixelFrameToBitmap(baseFrame)
            val reconBmp = TutorialPatchCodec.pixelFrameToBitmap(reconFrame)

            // Dirty-Rect Bounding Box Overlay
            val bboxBmp = reconBmp.copy(Bitmap.Config.ARGB_8888, true).also { bmp ->
                val c = Canvas(bmp)
                val shade = Paint().apply { color = Color.argb(95, 14, 20, 27) }
                // Shade outside bbox slightly to emphasize changed region
                c.drawRect(0f, 0f, bmp.width.toFloat(), py.toFloat(), shade)
                c.drawRect(0f, (py + ph).toFloat(), bmp.width.toFloat(), bmp.height.toFloat(), shade)
                c.drawRect(0f, py.toFloat(), px.toFloat(), (py + ph).toFloat(), shade)
                c.drawRect((px + pw).toFloat(), py.toFloat(), bmp.width.toFloat(), (py + ph).toFloat(), shade)
                val stroke = Paint().apply {
                    style = Paint.Style.STROKE
                    color = Color.rgb(255, 202, 40)
                    strokeWidth = (maxOf(bmp.width, bmp.height) * 0.006f).coerceAtLeast(3f)
                }
                c.drawRect(px.toFloat(), py.toFloat(), (px + pw).toFloat(), (py + ph).toFloat(), stroke)
            }

            // Checkerboard Alpha-Mask view showing transparent sentinel pixels vs changed ARGB pixels
            val alphaBmp = Bitmap.createBitmap(stepFrame.width, stepFrame.height, Bitmap.Config.ARGB_8888)
            val tile = maxOf(8, minOf(stepFrame.width, stepFrame.height) / 16)
            val outPx = IntArray(stepFrame.width * stepFrame.height)
            var idx = 0
            var transparentCount = 0
            for (y in 0 until stepFrame.height) {
                for (x in 0 until stepFrame.width) {
                    val p = stepFrame.pixels[idx]
                    if (enc == StepAssetEncoding.ALPHA_PATCH && p == TutorialPatchCodec.TRANSPARENT_SENTINEL) {
                        transparentCount++
                        val checker = ((x / tile) + (y / tile)) % 2 == 0
                        outPx[idx] = if (checker) Color.rgb(34, 46, 60) else Color.rgb(20, 28, 38)
                    } else {
                        outPx[idx] = p
                    }
                    idx++
                }
            }
            alphaBmp.setPixels(outPx, 0, stepFrame.width, 0, 0, stepFrame.width, stepFrame.height)
            val sparsePct = if (outPx.isNotEmpty()) (transparentCount * 100) / outPx.size else 0

            PatchVisualDebugFrames(
                stepTitle = step.stepTitle,
                baseKeyframe = baseBmp,
                reconstructed = reconBmp,
                bboxOverlay = bboxBmp,
                alphaMaskCheckerboard = alphaBmp,
                caption = "${enc.name}: bbox ($px,$py) ${pw}×${ph}px · ${stepBytes.size} B · $sparsePct% transparent sentinel",
            )
        }
    }

    fun diffReports(
        left: PdfInspectionReport,
        right: PdfInspectionReport,
        leftManifest: TutorialRepoManifest? = null,
        rightManifest: TutorialRepoManifest? = null,
    ): PdfDiffResult {
        val allInfoKeys = (left.infoStandard.keys + left.infoCustom.keys + right.infoStandard.keys + right.infoCustom.keys)
            .toSortedSet()
        val infoDiffs = allInfoKeys.mapNotNull { k ->
            val lv = left.infoStandard[k] ?: left.infoCustom[k] ?: "—"
            val rv = right.infoStandard[k] ?: right.infoCustom[k] ?: "—"
            if (lv != rv) Triple(k, lv, rv) else null
        }

        val leftEf = left.embeddedFiles.associateBy { it.name }
        val rightEf = right.embeddedFiles.associateBy { it.name }
        val efKeys = (leftEf.keys + rightEf.keys).toSortedSet()
        val efDiffs = efKeys.mapNotNull { k ->
            val lf = leftEf[k]
            val rf = rightEf[k]
            val lv = if (lf != null) "${lf.compressedBytes} B (${lf.sha256.take(8)})" else "missing"
            val rv = if (rf != null) "${rf.compressedBytes} B (${rf.sha256.take(8)})" else "missing"
            if (lv != rv) Triple(k, lv, rv) else null
        }

        var added = 0
        var modified = 0
        var removed = 0
        var unchanged = 0
        var summary: String? = null
        if (leftManifest != null && rightManifest != null) {
            val lMap = leftManifest.steps.associateBy { it.stepUid }
            val rMap = rightManifest.steps.associateBy { it.stepUid }
            rMap.forEach { (uid, rs) ->
                val ls = lMap[uid]
                when {
                    ls == null -> added++
                    ls.stepHash != rs.stepHash || ls.pixelSha256 != rs.pixelSha256 -> modified++
                    else -> unchanged++
                }
            }
            removed = lMap.keys.count { it !in rMap }
            summary = "v${leftManifest.revision} → v${rightManifest.revision}: +$added ~$modified -$removed =$unchanged steps"
        }

        return PdfDiffResult(
            leftName = left.fileName,
            rightName = right.fileName,
            leftSizeBytes = left.fileSizeBytes,
            rightSizeBytes = right.fileSizeBytes,
            leftPages = left.pageCount,
            rightPages = right.pageCount,
            leftFormat = left.detectedFormatIds.joinToString(", "),
            rightFormat = right.detectedFormatIds.joinToString(", "),
            infoDiffs = infoDiffs,
            embeddedDiffs = efDiffs,
            manifestDiffSummary = summary,
            addedSteps = added,
            modifiedSteps = modified,
            removedSteps = removed,
            unchangedSteps = unchanged,
        )
    }

    fun formatMarkdownReport(
        report: PdfInspectionReport,
        audit: FormatAuditResult?,
    ): String = buildString {
        appendLine("# PDF Inspection Report: ${report.fileName}")
        appendLine()
        appendLine("- **Version:** ${report.pdfVersion}")
        appendLine("- **Pages:** ${report.pageCount}")
        appendLine("- **Size:** ${report.fileSizeBytes} bytes")
        appendLine("- **Encrypted:** ${report.isEncrypted} (${report.permissionSummary})")
        appendLine("- **EOF Markers:** ${report.eofMarkerCount} (Incremental updates: ${report.hasIncrementalUpdates})")
        appendLine("- **Detected Formats:** ${report.detectedFormatIds.joinToString(", ")}")
        appendLine()

        appendLine("## Privacy & Redaction Audit")
        if (report.privacyFindings.isEmpty()) {
            appendLine("- No issues detected.")
        } else {
            report.privacyFindings.forEach { f ->
                appendLine("- **[${f.severity}] ${f.title}** — ${f.detail}")
            }
        }
        appendLine()

        if (report.infoCustom.isNotEmpty()) {
            appendLine("## Custom / MOBANT-* Info Keys")
            report.infoCustom.forEach { (k, v) -> appendLine("- `$k`: `$v`") }
            appendLine()
        }

        appendLine("## Embedded Files (${report.embeddedFiles.size})")
        report.embeddedFiles.forEach { ef ->
            appendLine("- `${ef.name}` (${ef.mimeType}) — ${ef.uncompressedBytes} B raw / ${ef.compressedBytes} B stream · SHA-256 `${ef.sha256.take(16)}…`")
        }
        appendLine()

        if (audit != null && audit.checks.isNotEmpty()) {
            appendLine("## Format Lab Integrity Checks")
            audit.checks.forEach { c ->
                appendLine("- **[${c.status.label}]** ${c.label}: expected `${c.expected}`, actual `${c.actual}`")
            }
            appendLine()
        }

        appendLine("## Byte Breakdown")
        report.byteBreakdown.forEach { b ->
            appendLine("- ${b.label}: ${b.bytes} bytes")
        }
    }

    fun formatJsonReport(
        report: PdfInspectionReport,
        audit: FormatAuditResult?,
    ): String {
        val root = JSONObject()
            .put("fileName", report.fileName)
            .put("fileSizeBytes", report.fileSizeBytes)
            .put("pdfVersion", report.pdfVersion)
            .put("pageCount", report.pageCount)
            .put("isEncrypted", report.isEncrypted)
            .put("eofMarkerCount", report.eofMarkerCount)
            .put("hasIncrementalUpdates", report.hasIncrementalUpdates)
            .put("infoStandard", JSONObject(report.infoStandard))
            .put("infoCustom", JSONObject(report.infoCustom))
            .put("detectedFormats", report.detectedFormatIds)
        if (audit != null) {
            root.put("formatSchema", audit.schemaVersion ?: JSONObject.NULL)
            root.put("repoAssetEncoding", audit.repoAssetEncoding ?: JSONObject.NULL)
            root.put("keyframeCount", audit.keyframeCount)
            root.put("patchCount", audit.patchCount)
            root.put("checksumsVerified", audit.checksumsVerified)
        }
        return root.toString(2)
    }

    fun pickBitmapForMode(frames: PatchVisualDebugFrames, mode: PatchVisualMode): Bitmap? = when (mode) {
        PatchVisualMode.RECONSTRUCTED -> frames.reconstructed
        PatchVisualMode.BASE_KEYFRAME -> frames.baseKeyframe
        PatchVisualMode.BBOX_OVERLAY -> frames.bboxOverlay
        PatchVisualMode.ALPHA_MASK -> frames.alphaMaskCheckerboard
    }
}
