package com.example.ui.tutorials

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.export.PdfExtractionMode
import com.example.data.export.PdfImportConflictResolution
import com.example.data.export.PdfImportInspection

@Composable
fun PdfInspectingProgressDialog(
    progressText: String,
) {
    AlertDialog(
        onDismissRequest = {},
        title = { Text("Analyzing PDF…") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("pdf_inspecting_dialog"),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Text(
                    text = progressText.ifBlank { "Reading document structure and assets…" },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {},
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TutorialPdfImportPreviewDialog(
    inspection: PdfImportInspection,
    isReextracting: Boolean,
    isCommitting: Boolean,
    onChangeExtractionMode: (PdfExtractionMode) -> Unit,
    onCommitImport: (
        selectedIds: Set<String>,
        targetTitle: String,
        targetAppName: String,
        resolution: PdfImportConflictResolution,
    ) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var targetTitle by remember(inspection.tempWorkDirPath, inspection.suggestedTitle) {
        mutableStateOf(inspection.suggestedTitle)
    }
    var targetAppName by remember(inspection.tempWorkDirPath, inspection.suggestedTargetApp) {
        mutableStateOf(inspection.suggestedTargetApp)
    }
    var selectedIds by remember(inspection.items) {
        mutableStateOf(inspection.items.map { it.id }.toSet())
    }
    var conflictResolution by remember(inspection.matchedLocalProject?.id, inspection.isMobantRepoPdf) {
        mutableStateOf(
            if (inspection.matchedLocalProject != null) {
                PdfImportConflictResolution.REPLACE
            } else {
                PdfImportConflictResolution.NEW_COPY
            },
        )
    }

    val selectedCount = selectedIds.size
    val hasConflictMatch = inspection.matchedLocalProject != null

    AlertDialog(
        onDismissRequest = { if (!isCommitting) onDismiss() },
        title = {
            Column {
                Text(
                    text = if (inspection.isMobantRepoPdf) "Import Round-Trip PDF" else "Extract PDF to Slides",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${inspection.sourceDisplayName} • ${inspection.pageCount} page(s)",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("pdf_import_preview_dialog"),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (isReextracting || isCommitting) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }

                // Format banner
                if (inspection.isMobantRepoPdf && inspection.manifest != null) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("pdf_import_roundtrip_banner"),
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Icon(
                                Icons.Filled.Verified,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(18.dp),
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "Lossless Round-Trip Package • v${inspection.manifest.revision}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                                Text(
                                    text = "Restores original clean screenshots, titles, instructions, OCR text & spotlight boxes with zero drift.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                                )
                            }
                        }
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Extraction Mode", style = MaterialTheme.typography.labelLarge)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            PdfExtractionMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = inspection.extractionMode == mode,
                                    onClick = {
                                        if (!isReextracting && inspection.extractionMode != mode) {
                                            onChangeExtractionMode(mode)
                                        }
                                    },
                                    label = { Text(mode.label) },
                                    modifier = Modifier.testTag("pdf_extract_mode_${mode.name}"),
                                )
                            }
                        }
                        Text(
                            text = inspection.extractionMode.description,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                // Conflict resolution card when UID matches an existing tutorial
                AnimatedVisibility(visible = hasConflictMatch) {
                    val matched = inspection.matchedLocalProject
                    if (matched != null) {
                        PdfConflictResolutionCard(
                            matched = matched,
                            diff = inspection.conflictDiff,
                            conflictResolution = conflictResolution,
                            onSelectResolution = { conflictResolution = it },
                        )
                    }
                }

                // Optional warning/summary note
                inspection.warningMessage?.let { warn ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(8.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                Icons.Filled.Info,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = warn,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                // Destination title + target app
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = targetTitle,
                        onValueChange = { targetTitle = it },
                        label = { Text("Tutorial Title") },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1.4f)
                            .testTag("pdf_import_title_input"),
                    )
                    OutlinedTextField(
                        value = targetAppName,
                        onValueChange = { targetAppName = it },
                        label = { Text("App / Source") },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("pdf_import_target_input"),
                    )
                }

                // Selection header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "$selectedCount / ${inspection.items.size} slide(s) selected",
                        style = MaterialTheme.typography.labelLarge,
                    )
                    Row {
                        TextButton(
                            onClick = { selectedIds = inspection.items.map { it.id }.toSet() },
                        ) {
                            Text("All")
                        }
                        TextButton(
                            onClick = { selectedIds = emptySet() },
                        ) {
                            Text("None")
                        }
                    }
                }

                // Preview slide list
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(260.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(inspection.items, key = { it.id }) { item ->
                        PdfPreviewSlideRow(
                            item = item,
                            isSelected = item.id in selectedIds,
                            context = context,
                            onToggle = {
                                selectedIds = if (item.id in selectedIds) {
                                    selectedIds - item.id
                                } else {
                                    selectedIds + item.id
                                }
                            },
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onCommitImport(
                        selectedIds,
                        targetTitle,
                        targetAppName,
                        if (hasConflictMatch) conflictResolution else PdfImportConflictResolution.NEW_COPY,
                    )
                },
                enabled = selectedCount > 0 && !isReextracting && !isCommitting && targetTitle.isNotBlank(),
                modifier = Modifier.testTag("pdf_import_confirm_button"),
            ) {
                Icon(Icons.Filled.PictureAsPdf, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    when {
                        isCommitting -> "Importing…"
                        hasConflictMatch && conflictResolution == PdfImportConflictResolution.REPLACE ->
                            "Replace ($selectedCount)"
                        hasConflictMatch && conflictResolution == PdfImportConflictResolution.MERGE ->
                            "Merge ($selectedCount)"
                        else -> "Import ($selectedCount)"
                    },
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !isCommitting,
            ) {
                Text("Cancel")
            }
        },
    )
}
