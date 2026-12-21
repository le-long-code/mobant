package com.example.ui.pdfeditor

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.NoteAdd
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.CallSplit
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Draw
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.MergeType
import androidx.compose.material.icons.filled.PanTool
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.capture.RedactionStyle
import com.example.core.profile.EffectiveProfileFeatures
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusWarning

@Composable
fun PdfEditToolPanel(
    state: PdfEditorUiState,
    features: EffectiveProfileFeatures,
    controller: PdfEditorController,
    onMergeSafClick: () -> Unit,
    onExportSafClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val draft = state.draft ?: return
    val visibleTabs = remember(features.pdfAnnotateAndRedact) {
        if (features.pdfAnnotateAndRedact) {
            PdfEditToolTab.entries
        } else {
            listOf(PdfEditToolTab.PAGES, PdfEditToolTab.EXPORT)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Tab switcher
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            itemsIndexed(visibleTabs) { _, tab ->
                FilterChip(
                    selected = state.activeEditTab == tab,
                    onClick = { controller.setEditToolTab(tab) },
                    label = { Text(tab.label, maxLines = 1) },
                    modifier = Modifier.testTag("pdf_edit_tab_${tab.name.lowercase()}"),
                )
            }
        }

        when (state.activeEditTab) {
            PdfEditToolTab.PAGES -> {
                Text("Page Operations", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(onClick = { controller.rotateSelectedPage(1) }, modifier = Modifier.weight(1f)) {
                        Icon(Icons.AutoMirrored.Filled.RotateRight, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Rotate")
                    }
                    OutlinedButton(onClick = controller::duplicateSelectedPage, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Copy")
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(onClick = controller::insertBlankPage, modifier = Modifier.weight(1f)) {
                        Icon(Icons.AutoMirrored.Filled.NoteAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Blank")
                    }
                    OutlinedButton(onClick = controller::deleteSelectedPage, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Delete")
                    }
                }
                if (features.pdfAnnotateAndRedact) {
                    Button(
                        onClick = onMergeSafClick,
                        modifier = Modifier.fillMaxWidth().testTag("pdf_merge_saf_button"),
                    ) {
                        Icon(Icons.Filled.MergeType, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Merge Another PDF (SAF)")
                    }
                    if (state.multiSelectedPageUids.isNotEmpty()) {
                        OutlinedButton(
                            onClick = { controller.exportCopy(splitSelectedOnly = true) },
                            modifier = Modifier.fillMaxWidth().testTag("pdf_split_export_button"),
                        ) {
                            Icon(Icons.Filled.CallSplit, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Split ${state.multiSelectedPageUids.size} Selected Pages")
                        }
                    }
                    OutlinedButton(
                        onClick = controller::sendSelectedPageToImageEditor,
                        modifier = Modifier.fillMaxWidth().testTag("pdf_send_to_image_editor"),
                    ) {
                        Icon(Icons.Filled.AutoFixHigh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Send Page to Image Editor")
                    }
                }
                Text(
                    text = "Tip: Use the checkmark on thumbnails to multi-select pages for Split export, or Up/Down arrows to reorder.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            PdfEditToolTab.ANNOTATE -> {
                Text("Markup Tool", style = MaterialTheme.typography.titleSmall)
                val tools = listOf(
                    PdfMarkupTool.PAN to Icons.Filled.PanTool,
                    PdfMarkupTool.PEN to Icons.Filled.Draw,
                    PdfMarkupTool.HIGHLIGHTER to Icons.Filled.Layers,
                    PdfMarkupTool.ARROW to Icons.AutoMirrored.Filled.ArrowForward,
                    PdfMarkupTool.RECT to Icons.Filled.Add,
                    PdfMarkupTool.OVAL to Icons.Filled.CheckCircle,
                    PdfMarkupTool.TEXT to Icons.Filled.TextFields,
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    tools.chunked(3).forEach { rowTools ->
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                            rowTools.forEach { (tool, icon) ->
                                FilterChip(
                                    selected = state.activeMarkupTool == tool,
                                    onClick = { controller.setMarkupTool(tool) },
                                    leadingIcon = { Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                    label = { Text(tool.label, maxLines = 1) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
                Text("Ink Color", style = MaterialTheme.typography.labelLarge)
                val swatches = listOf(
                    0xFFEF5350.toInt(),
                    0xFFFFCA28.toInt(),
                    0xFF4DD0E1.toInt(),
                    0xFF26A69A.toInt(),
                    0xFF1E5F9B.toInt(),
                    0xFF101820.toInt(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    swatches.forEach { argb ->
                        val active = state.activeMarkupColorArgb == argb
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clickable { controller.setMarkupColor(argb) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(if (active) 34.dp else 26.dp)
                                    .clip(CircleShape)
                                    .background(Color(argb))
                                    .border(
                                        width = if (active) 2.5.dp else 1.dp,
                                        color = if (active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outlineVariant,
                                        shape = CircleShape,
                                    ),
                            )
                        }
                    }
                }
                Text(
                    "Stroke Width ${(state.activeStrokeWidthFraction * 1000).toInt() / 10f}%",
                    style = MaterialTheme.typography.labelMedium,
                )
                Slider(
                    value = state.activeStrokeWidthFraction,
                    onValueChange = controller::setStrokeWidth,
                    valueRange = 0.003f..0.024f,
                )
                OutlinedButton(
                    onClick = controller::clearAnnotationsOnSelectedPage,
                    enabled = state.selectedPage?.hasAnnotations == true,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Clear Annotations on Page")
                }
            }

            PdfEditToolTab.REDACT -> {
                Text("True Destructive Redaction", style = MaterialTheme.typography.titleSmall)
                Text(
                    "Redacted pages are rasterized on export so underlying pixels & text streams are physically destroyed (never just covered by a black box).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(
                    onClick = { controller.setMarkupTool(PdfMarkupTool.REDACT) },
                    modifier = Modifier.fillMaxWidth().testTag("pdf_redact_draw_mode"),
                ) {
                    Icon(Icons.Filled.Block, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (state.activeMarkupTool == PdfMarkupTool.REDACT) "Drawing Redact Boxes…" else "Draw Redaction Box")
                }
                if (features.pdfFormatLabDeepTools) {
                    OutlinedButton(
                        onClick = controller::scanSelectedPageForPii,
                        enabled = !state.isScanningOcr,
                        modifier = Modifier.fillMaxWidth().testTag("pdf_ocr_scan_pii"),
                    ) {
                        Icon(Icons.Filled.DocumentScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (state.isScanningOcr) "Scanning Page…" else "Scan Page for PII (Offline OCR)")
                    }
                }
                val pageReds = state.selectedPage?.redactions.orEmpty()
                if (pageReds.isNotEmpty()) {
                    Text("Queued on Page ${state.selectedPageIndex + 1} (${pageReds.size})", style = MaterialTheme.typography.labelLarge)
                    pageReds.forEach { red ->
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = red.sensitiveKind?.label ?: "Manual Box",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = StatusError,
                                    )
                                    Text(
                                        text = red.previewLabel.ifBlank { red.style.label },
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                IconButton(onClick = { controller.removeRedaction(state.selectedPageIndex, red.id) }) {
                                    Icon(Icons.Filled.Delete, contentDescription = "Remove redaction box", modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            }

            PdfEditToolTab.EXPORT -> {
                Text("Export Copy (Non-Destructive)", style = MaterialTheme.typography.titleSmall)
                OutlinedTextField(
                    value = state.exportOptions.outputName,
                    onValueChange = { name -> controller.updateExportOptions { it.copy(outputName = name) } },
                    label = { Text("Output filename") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("Flatten Strategy", style = MaterialTheme.typography.labelLarge)
                PdfExportFlattenMode.entries.forEach { mode ->
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        border = BorderStroke(
                            if (state.exportOptions.flattenMode == mode) 2.dp else 1.dp,
                            if (state.exportOptions.flattenMode == mode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { controller.updateExportOptions { it.copy(flattenMode = mode) } },
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Text(mode.label, style = MaterialTheme.typography.labelLarge)
                            Text(mode.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Add page numbers", style = MaterialTheme.typography.bodyMedium)
                    Switch(
                        checked = state.exportOptions.addPageNumbers,
                        onCheckedChange = { v -> controller.updateExportOptions { it.copy(addPageNumbers = v) } },
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Strip Info metadata if redacted", style = MaterialTheme.typography.bodyMedium)
                    Switch(
                        checked = state.exportOptions.stripMetadataOnRedact,
                        onCheckedChange = { v -> controller.updateExportOptions { it.copy(stripMetadataOnRedact = v) } },
                    )
                }
                if (draft.hasAnyRedaction) {
                    Surface(
                        color = StatusWarning.copy(alpha = 0.14f),
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "${draft.totalRedactionCount} redaction(s) queued. Affected pages will be rasterized cleanly with zero selectable text.",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }
                Button(
                    onClick = { controller.exportCopy() },
                    enabled = state.exportProgress == null,
                    modifier = Modifier.fillMaxWidth().testTag("pdf_export_workspace_button"),
                ) {
                    Icon(Icons.Filled.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Export Copy to Workspace")
                }
                OutlinedButton(
                    onClick = onExportSafClick,
                    enabled = state.exportProgress == null,
                    modifier = Modifier.fillMaxWidth().testTag("pdf_export_saf_button"),
                ) {
                    Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Save Copy to Tablet (SAF)")
                }
            }
        }
    }
}

@Composable
fun OcrPiiCandidatesDialog(
    candidates: List<OcrCandidateRedaction>,
    onToggle: (String) -> Unit,
    onApply: (RedactionStyle) -> Unit,
    onDismiss: () -> Unit,
) {
    var style by remember { mutableStateOf(RedactionStyle.SOLID_BAR) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Review Detected PII (${candidates.size})") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    "Nothing is redacted automatically. Choose which items to queue as destructive redaction boxes:",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RedactionStyle.entries.forEach { option ->
                        FilterChip(
                            selected = style == option,
                            onClick = { style = option },
                            label = { Text(option.label) },
                        )
                    }
                }
                candidates.forEach { c ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onToggle(c.id) },
                    ) {
                        Checkbox(checked = c.selected, onCheckedChange = { onToggle(c.id) })
                        Column(modifier = Modifier.weight(1f)) {
                            Text(c.kind.label, style = MaterialTheme.typography.labelMedium, color = StatusError)
                            Text(c.matchedText, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onApply(style) }) {
                Text("Queue Selected")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}
