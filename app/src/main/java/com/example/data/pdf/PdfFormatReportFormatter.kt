package com.example.data.pdf

import com.example.data.export.TutorialRepoManifest
import com.example.ui.pdfeditor.FormatAuditResult
import com.example.ui.pdfeditor.PdfDiffResult
import com.example.ui.pdfeditor.PdfInspectionReport
import org.json.JSONObject

internal object PdfFormatReportFormatter {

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
}
