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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Attachment
import androidx.compose.material.icons.filled.CompareArrows
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Button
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.WorkspaceArtifactEntity
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusSuccess
import java.util.Locale

@Composable
internal fun EmbeddedFilesSection(report: PdfInspectionReport) {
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
internal fun PageAnatomySection(report: PdfInspectionReport) {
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
internal fun CosTreeSection(root: PdfCosNode?) {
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
internal fun DiffSection(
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
