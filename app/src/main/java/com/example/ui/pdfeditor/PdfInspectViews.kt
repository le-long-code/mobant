package com.example.ui.pdfeditor

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.example.core.profile.EffectiveProfileFeatures
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusSuccess
import com.example.ui.theme.StatusWarning
import java.util.Locale

@Composable
fun PdfInspectPane(
    state: PdfEditorUiState,
    features: EffectiveProfileFeatures,
    controller: PdfEditorController,
    onPickDiffSafClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val report = state.inspectionReport
    val availableSections = remember(features.pdfFormatLabDeepTools) {
        if (features.pdfFormatLabDeepTools) {
            PdfInspectSection.entries
        } else {
            listOf(PdfInspectSection.OVERVIEW, PdfInspectSection.EMBEDDED, PdfInspectSection.PAGES)
        }
    }

    Column(modifier = modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // Section bar + actions
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth(),
        ) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f)) {
                items(availableSections) { sec ->
                    FilterChip(
                        selected = state.activeInspectSection == sec,
                        onClick = { controller.setInspectSection(sec) },
                        label = { Text(sec.label, maxLines = 1) },
                        modifier = Modifier.testTag("pdf_inspect_sec_${sec.name.lowercase()}"),
                    )
                }
            }
            IconButton(
                onClick = controller::runInspection,
                enabled = !state.isInspecting,
                modifier = Modifier.testTag("pdf_inspect_refresh"),
            ) {
                Icon(Icons.Filled.Refresh, contentDescription = "Re-run PDF inspection")
            }
        }

        if (state.isInspecting) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(8.dp))
                    Text(state.statusText.ifBlank { "Scanning PDF structure…" }, style = MaterialTheme.typography.bodySmall)
                }
            }
            return@Column
        }

        if (report == null) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Button(onClick = controller::runInspection) {
                    Text("Run Full PDF Inspection")
                }
            }
            return@Column
        }

        when (state.activeInspectSection) {
            PdfInspectSection.OVERVIEW -> OverviewSection(
                report = report,
                showReportExport = features.pdfFormatLabDeepTools,
                onExportMd = { controller.exportInspectionReport(asJson = false) },
                onExportJson = { controller.exportInspectionReport(asJson = true) },
            )
            PdfInspectSection.EMBEDDED -> EmbeddedFilesSection(report = report)
            PdfInspectSection.PAGES -> PageAnatomySection(report = report)
            PdfInspectSection.COS_TREE -> CosTreeSection(root = report.cosRoot)
            PdfInspectSection.DIFF -> DiffSection(
                diff = state.diffResult,
                workspacePdfs = state.workspacePdfArtifacts,
                isDiffing = state.isDiffing,
                onDiffWorkspace = controller::diffWithWorkspacePdf,
                onPickDiffSaf = onPickDiffSafClick,
            )
        }
    }
}

@Composable
private fun OverviewSection(
    report: PdfInspectionReport,
    showReportExport: Boolean,
    onExportMd: () -> Unit,
    onExportJson: () -> Unit,
) {
    val clipboard = LocalClipboardManager.current
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Core telemetry grid
        Surface(
            shape = MaterialTheme.shapes.medium,
            tonalElevation = 2.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Document Signature", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                    StatCell("Spec", report.pdfVersion, Modifier.weight(1f))
                    StatCell("Pages", report.pageCount.toString(), Modifier.weight(1f))
                    StatCell("Size", formatBytes(report.fileSizeBytes), Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                    StatCell("%%EOF Count", report.eofMarkerCount.toString(), Modifier.weight(1f))
                    StatCell("Incremental", if (report.hasIncrementalUpdates) "Yes" else "No", Modifier.weight(1f))
                    StatCell("Encrypted", if (report.isEncrypted) "Yes" else "No", Modifier.weight(1f))
                }
                Text("Permissions: ${report.permissionSummary}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        // Byte Breakdown Stacked Bar
        ByteBreakdownCard(buckets = report.byteBreakdown, totalBytes = report.fileSizeBytes)

        // Privacy & Redaction Leak Audit
        Surface(
            shape = MaterialTheme.shapes.medium,
            tonalElevation = 2.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Filled.Security, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text("Privacy & Redaction Audit", style = MaterialTheme.typography.titleSmall)
                }
                report.privacyFindings.forEach { finding ->
                    val badgeColor = when (finding.severity) {
                        PrivacySeverity.HIGH -> StatusError
                        PrivacySeverity.WARN -> StatusWarning
                        PrivacySeverity.INFO -> MaterialTheme.colorScheme.primary
                    }
                    Surface(
                        color = badgeColor.copy(alpha = 0.12f),
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Text("[${finding.severity}] ${finding.title}", style = MaterialTheme.typography.labelLarge, color = badgeColor)
                            Text(finding.detail, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }

        // Custom MOBANT-* / Non-Standard Info Keys
        KeyValueCard(
            title = "Custom / MOBANT-* Info Keys (${report.infoCustom.size})",
            entries = report.infoCustom,
            highlightKeyColor = MaterialTheme.colorScheme.secondary,
            emptyHint = "No custom non-standard keys in the /Info dictionary.",
            onCopy = { clipboard.setText(AnnotatedString(it)) },
        )

        // Standard Info Dictionary Keys
        KeyValueCard(
            title = "Standard Info Dictionary (${report.infoStandard.size})",
            entries = report.infoStandard,
            highlightKeyColor = MaterialTheme.colorScheme.primary,
            emptyHint = "Standard /Info dictionary is empty.",
            onCopy = { clipboard.setText(AnnotatedString(it)) },
        )

        // XMP XML preview
        if (!report.xmpMetadataXml.isNullOrBlank()) {
            Surface(
                shape = MaterialTheme.shapes.medium,
                tonalElevation = 1.dp,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("XMP XML Metadata", style = MaterialTheme.typography.titleSmall)
                        IconButton(onClick = { clipboard.setText(AnnotatedString(report.xmpMetadataXml)) }) {
                            Icon(Icons.Filled.ContentCopy, contentDescription = "Copy XMP XML", modifier = Modifier.size(18.dp))
                        }
                    }
                    Text(
                        text = report.xmpMetadataXml.take(1800),
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .padding(10.dp),
                    )
                }
            }
        }

        if (showReportExport) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = onExportMd, modifier = Modifier.weight(1f).testTag("pdf_export_report_md")) {
                    Icon(Icons.Filled.Description, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Export MD Report")
                }
                OutlinedButton(onClick = onExportJson, modifier = Modifier.weight(1f).testTag("pdf_export_report_json")) {
                    Text("Export JSON")
                }
            }
        }
    }
}

@Composable
fun ByteBreakdownCard(
    buckets: List<ByteBreakdownBucket>,
    totalBytes: Long,
    modifier: Modifier = Modifier,
) {
    val palette = listOf(
        MaterialTheme.colorScheme.primary,
        MaterialTheme.colorScheme.tertiary,
        MaterialTheme.colorScheme.secondary,
        StatusSuccess,
        MaterialTheme.colorScheme.outline,
    )
    val safeTotal = totalBytes.coerceAtLeast(buckets.sumOf { it.bytes }).coerceAtLeast(1L)

    Surface(
        shape = MaterialTheme.shapes.medium,
        tonalElevation = 2.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Storage Anatomy (${formatBytes(totalBytes)})", style = MaterialTheme.typography.titleSmall)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(14.dp)
                    .clip(RoundedCornerShape(7.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
            ) {
                buckets.forEachIndexed { idx, bucket ->
                    val weight = (bucket.bytes.toFloat() / safeTotal.toFloat()).coerceAtLeast(0.01f)
                    if (bucket.bytes > 0L) {
                        Box(
                            modifier = Modifier
                                .weight(weight)
                                .height(14.dp)
                                .background(palette[idx % palette.size]),
                        )
                    }
                }
            }
            buckets.forEachIndexed { idx, bucket ->
                val pct = (bucket.bytes * 100.0 / safeTotal.toDouble())
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(palette[idx % palette.size]),
                        )
                        Text(bucket.label, style = MaterialTheme.typography.bodySmall)
                    }
                    Text(
                        text = "${formatBytes(bucket.bytes)} (${String.format(Locale.US, "%.1f%%", pct)})",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                    )
                }
            }
        }
    }
}


@Composable
private fun KeyValueCard(
    title: String,
    entries: Map<String, String>,
    highlightKeyColor: Color,
    emptyHint: String,
    onCopy: (String) -> Unit,
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        tonalElevation = 1.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            if (entries.isEmpty()) {
                Text(emptyHint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                entries.forEach { (k, v) ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(k, style = MaterialTheme.typography.labelMedium, color = highlightKeyColor)
                            Text(v, style = MaterialTheme.typography.bodySmall, fontFamily = JetBrainsMonoFontFamily)
                        }
                        IconButton(onClick = { onCopy("$k: $v") }) {
                            Icon(Icons.Filled.ContentCopy, contentDescription = "Copy $k", modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatCell(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.labelLarge, fontFamily = JetBrainsMonoFontFamily)
    }
}

fun formatBytes(bytes: Long): String {
    val abs = kotlin.math.abs(bytes)
    val sign = if (bytes < 0) "-" else ""
    return when {
        abs >= 1024 * 1024 -> String.format(Locale.US, "%s%.2f MB", sign, abs / (1024.0 * 1024.0))
        abs >= 1024 -> String.format(Locale.US, "%s%.1f KB", sign, abs / 1024.0)
        else -> "$sign$abs B"
    }
}
