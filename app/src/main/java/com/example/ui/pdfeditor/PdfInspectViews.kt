package com.example.ui.pdfeditor

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Attachment
import androidx.compose.material.icons.filled.CompareArrows
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.profile.EffectiveProfileFeatures
import com.example.data.local.WorkspaceArtifactEntity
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
private fun EmbeddedFilesSection(report: PdfInspectionReport) {
    val clipboard = LocalClipboardManager.current
    if (report.embeddedFiles.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("No embedded files found in /Names/EmbeddedFiles.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items(report.embeddedFiles) { ef ->
            var expanded by remember { mutableStateOf(ef.name.endsWith(".json", true)) }
            Surface(
                shape = MaterialTheme.shapes.medium,
                tonalElevation = 2.dp,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth().clickable { expanded = !expanded },
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
                            Icon(Icons.Filled.Attachment, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                            Column {
                                Text(ef.name, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "${ef.mimeType} · ${formatBytes(ef.uncompressedBytes)} raw / ${formatBytes(ef.compressedBytes)} stream",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        Icon(if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, contentDescription = "Toggle attachment details")
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Text("SHA-256: ${ef.sha256.take(24)}…", style = MaterialTheme.typography.labelSmall, fontFamily = JetBrainsMonoFontFamily)
                        IconButton(onClick = { clipboard.setText(AnnotatedString(ef.sha256)) }) {
                            Icon(Icons.Filled.ContentCopy, contentDescription = "Copy SHA-256", modifier = Modifier.size(16.dp))
                        }
                    }
                    if (expanded) {
                        if (!ef.textPreview.isNullOrBlank()) {
                            Text(
                                text = ef.textPreview.take(4000),
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = JetBrainsMonoFontFamily,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                                    .horizontalScroll(rememberScrollState())
                                    .padding(10.dp),
                            )
                        }
                        if (ef.zipEntries.isNotEmpty()) {
                            Text("ZIP Entries (${ef.zipEntries.size})", style = MaterialTheme.typography.labelLarge)
                            ef.zipEntries.take(40).forEach { ze ->
                                Row(
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(ze.name, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                    Spacer(Modifier.width(8.dp))
                                    Text("${formatBytes(ze.uncompressedBytes)} · ${ze.sha256.take(8)}", style = MaterialTheme.typography.labelSmall, fontFamily = JetBrainsMonoFontFamily)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PageAnatomySection(report: PdfInspectionReport) {
    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items(report.pages) { p ->
            var showStream by remember { mutableStateOf(false) }
            Surface(
                shape = MaterialTheme.shapes.medium,
                tonalElevation = 1.dp,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Page ${p.pageIndex + 1}", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "${p.mediaBox.widthPt.toInt()}×${p.mediaBox.heightPt.toInt()} pt · ${p.rotationDeg}°",
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                    Text(
                        "MediaBox: ${String.format(Locale.US, "%.1f×%.1f mm", p.mediaBox.widthMm, p.mediaBox.heightMm)} · Stream: ${formatBytes(p.contentStreamBytes)} · Images: ${p.images.size} · Fonts: ${p.fonts.size} · Annots: ${p.annotationCount}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (p.hasDarkFillOperators && p.extractedText.isNotBlank()) {
                        Text(
                            "⚠ Dark fill rect + extractable text on this page",
                            style = MaterialTheme.typography.labelSmall,
                            color = StatusError,
                        )
                    }
                    p.images.forEach { img ->
                        Text(
                            "  Image ${img.name}: ${img.widthPx}×${img.heightPx}px · ${img.colorSpace} ${img.bitsPerComponent}b · ${img.filters}",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = JetBrainsMonoFontFamily,
                        )
                    }
                    p.fonts.forEach { f ->
                        Text(
                            "  Font ${f.name} (${f.subType}) · embedded=${f.isEmbedded}, subset=${f.isSubset}",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = JetBrainsMonoFontFamily,
                        )
                    }
                    if (p.extractedText.isNotBlank()) {
                        Text(
                            text = "Extracted text (${p.extractedText.length} chars): ${p.extractedText.take(260)}",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .padding(8.dp),
                        )
                    } else {
                        Text("No selectable text stream (raster/image-only).", style = MaterialTheme.typography.labelSmall, color = StatusSuccess)
                    }
                    if (p.contentStreamSnippet.isNotBlank()) {
                        TextButton(onClick = { showStream = !showStream }) {
                            Text(if (showStream) "Hide Content Stream Ops" else "Preview Content Stream Ops")
                        }
                        if (showStream) {
                            Text(
                                text = p.contentStreamSnippet,
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = JetBrainsMonoFontFamily,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                                    .padding(8.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CosTreeSection(root: PdfCosNode?) {
    if (root == null) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("COS Catalog tree unavailable.", style = MaterialTheme.typography.bodyMedium)
        }
        return
    }
    Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        CosNodeRow(node = root, depth = 0)
    }
}

@Composable
private fun CosNodeRow(node: PdfCosNode, depth: Int) {
    var expanded by remember(node.path) { mutableStateOf(depth < 1) }
    Column(modifier = Modifier.fillMaxWidth().padding(start = (depth * 14).dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .clickable(enabled = node.children.isNotEmpty() || !node.streamPreview.isNullOrBlank()) {
                    expanded = !expanded
                }
                .padding(vertical = 6.dp, horizontal = 4.dp),
        ) {
            if (node.children.isNotEmpty() || !node.streamPreview.isNullOrBlank()) {
                Icon(
                    if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = "Expand COS node",
                    modifier = Modifier.size(16.dp),
                )
            } else {
                Spacer(Modifier.width(16.dp))
            }
            Text(
                text = node.key,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = "${node.typeLabel} · ${node.summary}" + if (node.objectRef.isNotBlank()) " [${node.objectRef}]" else "",
                style = MaterialTheme.typography.labelSmall,
                fontFamily = JetBrainsMonoFontFamily,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (expanded) {
            node.streamPreview?.takeIf { it.isNotBlank() }?.let { prev ->
                Text(
                    text = prev,
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = JetBrainsMonoFontFamily,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 18.dp, bottom = 6.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(8.dp),
                )
            }
            node.children.forEach { child ->
                CosNodeRow(node = child, depth = depth + 1)
            }
        }
    }
}

@Composable
private fun DiffSection(
    diff: PdfDiffResult?,
    workspacePdfs: List<WorkspaceArtifactEntity>,
    isDiffing: Boolean,
    onDiffWorkspace: (WorkspaceArtifactEntity) -> Unit,
    onPickDiffSaf: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Compare Against Another PDF", style = MaterialTheme.typography.titleSmall)
        Button(onClick = onPickDiffSaf, enabled = !isDiffing, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Filled.CompareArrows, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(if (isDiffing) "Comparing…" else "Pick Second PDF (SAF)")
        }
        if (workspacePdfs.isNotEmpty()) {
            Text("Or pick from Workspace:", style = MaterialTheme.typography.labelMedium)
            workspacePdfs.take(6).forEach { art ->
                OutlinedButton(
                    onClick = { onDiffWorkspace(art) },
                    enabled = !isDiffing,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(art.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        if (diff != null) {
            HorizontalDivider()
            Surface(
                shape = MaterialTheme.shapes.medium,
                tonalElevation = 2.dp,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${diff.leftName} ↔ ${diff.rightName}", style = MaterialTheme.typography.titleSmall)
                    Text("Pages: ${diff.leftPages} → ${diff.rightPages}", style = MaterialTheme.typography.labelMedium)
                    Text(
                        "Size: ${formatBytes(diff.leftSizeBytes)} → ${formatBytes(diff.rightSizeBytes)} (Δ ${if (diff.byteDelta >= 0) "+" else ""}${formatBytes(diff.byteDelta)})",
                        style = MaterialTheme.typography.labelMedium,
                    )
                    diff.manifestDiffSummary?.let {
                        Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.secondary)
                    }
                    if (diff.infoDiffs.isNotEmpty()) {
                        Text("Info Key Differences (${diff.infoDiffs.size})", style = MaterialTheme.typography.labelLarge)
                        diff.infoDiffs.forEach { (k, l, r) ->
                            Text("• $k: '$l' → '$r'", style = MaterialTheme.typography.labelSmall, fontFamily = JetBrainsMonoFontFamily)
                        }
                    }
                    if (diff.embeddedDiffs.isNotEmpty()) {
                        Text("Embedded File Differences (${diff.embeddedDiffs.size})", style = MaterialTheme.typography.labelLarge)
                        diff.embeddedDiffs.forEach { (k, l, r) ->
                            Text("• $k: $l → $r", style = MaterialTheme.typography.labelSmall, fontFamily = JetBrainsMonoFontFamily)
                        }
                    }
                    if (diff.infoDiffs.isEmpty() && diff.embeddedDiffs.isEmpty() && diff.byteDelta == 0L) {
                        Text("Documents match structurally across Info keys and embedded files.", style = MaterialTheme.typography.bodySmall, color = StatusSuccess)
                    }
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
