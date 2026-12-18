package com.example.ui.tutorials

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.FilterAlt
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.example.capture.StepTriageItem
import com.example.capture.TriageFlagReason
import com.example.capture.TutorialTriageReport
import com.example.data.local.TutorialStepEntity
import java.io.File

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TutorialTriageDialog(
    projectTitle: String,
    steps: List<TutorialStepEntity>,
    report: TutorialTriageReport?,
    isRunningTriage: Boolean,
    triageProgressText: String,
    isIndexingOcr: Boolean,
    ocrProgressText: String,
    resolveFile: (String) -> File,
    onRunTriage: () -> Unit,
    onIndexOcr: () -> Unit,
    onExcludeSelected: (List<Long>) -> Unit,
    onRestoreAllExcluded: () -> Unit,
    onPurgeExcluded: () -> Unit,
    onApplyAutoFocus: (Map<Long, NormalizedFocusRect>) -> Unit,
    onDismiss: () -> Unit,
) {
    val stepsById = remember(steps) { steps.associateBy { it.id } }
    val excludedCount = remember(steps) { steps.count { !it.isIncluded } }
    val unindexedOcrCount = remember(steps) { steps.count { it.ocrStatus != "DONE" && it.ocrStatus != "EMPTY" } }

    var selectedFlaggedIds by remember(report) {
        mutableStateOf(
            report?.flaggedItems
                ?.filter { it.isCurrentlyIncluded }
                ?.map { it.stepId }
                ?.toSet()
                ?: emptySet(),
        )
    }
    var confirmPurge by remember { mutableStateOf(false) }

    Dialog(
        onDismissRequest = { if (!isRunningTriage && !isIndexingOcr) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .heightIn(max = 760.dp)
                .testTag("tutorial_triage_dialog"),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.FilterAlt,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Column {
                            Text("Smart Slide Triage", style = MaterialTheme.typography.titleLarge)
                            Text(
                                text = "$projectTitle • 100% on-device cleanup, auto-spotlight & OCR",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    IconButton(
                        onClick = onDismiss,
                        enabled = !isRunningTriage && !isIndexingOcr,
                        modifier = Modifier.testTag("triage_close_button"),
                    ) {
                        Icon(Icons.Filled.Close, contentDescription = "Close triage")
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                // Action Row: Analyze + Bulk OCR Index + Restore/Purge
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    FilledTonalButton(
                        onClick = onRunTriage,
                        enabled = !isRunningTriage && !isIndexingOcr && steps.isNotEmpty(),
                        modifier = Modifier.testTag("triage_rescan_button"),
                    ) {
                        Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (report == null) "Scan Slides" else "Re-scan")
                    }

                    OutlinedButton(
                        onClick = onIndexOcr,
                        enabled = !isRunningTriage && !isIndexingOcr && unindexedOcrCount > 0,
                        modifier = Modifier.testTag("triage_index_ocr_button"),
                    ) {
                        Icon(Icons.Filled.DocumentScanner, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (unindexedOcrCount > 0) "Index Text ($unindexedOcrCount)" else "OCR Indexed",
                        )
                    }

                    if (excludedCount > 0) {
                        OutlinedButton(
                            onClick = onRestoreAllExcluded,
                            enabled = !isRunningTriage && !isIndexingOcr,
                            modifier = Modifier.testTag("triage_restore_all_button"),
                        ) {
                            Icon(Icons.Filled.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Restore ($excludedCount)")
                        }
                        OutlinedButton(
                            onClick = { confirmPurge = true },
                            enabled = !isRunningTriage && !isIndexingOcr,
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = MaterialTheme.colorScheme.error,
                            ),
                            modifier = Modifier.testTag("triage_purge_excluded_button"),
                        ) {
                            Icon(Icons.Filled.DeleteForever, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Purge ($excludedCount)")
                        }
                    }
                }

                if (isRunningTriage || isIndexingOcr) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        Text(
                            text = if (isRunningTriage) triageProgressText else ocrProgressText,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                if (report != null) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        TriageSummaryPill("Duplicates: ${report.duplicateCount}", highlighted = report.duplicateCount > 0)
                        TriageSummaryPill("Revisits: ${report.revisitCount}", highlighted = report.revisitCount > 0)
                        TriageSummaryPill("Blank: ${report.blankCount}", highlighted = report.blankCount > 0)
                        TriageSummaryPill("Bursts: ${report.burstCount}", highlighted = report.burstCount > 0)
                        TriageSummaryPill("Auto-Focus: ${report.autoFocusCandidateCount}", highlighted = report.autoFocusCandidateCount > 0)
                    }

                    val focusMap = remember(report) {
                        report.focusCandidates.mapNotNull { item ->
                            item.suggestedFocusRect?.let { item.stepId to it }
                        }.toMap()
                    }
                    if (focusMap.isNotEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.CenterFocusStrong,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.secondary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Text(
                                        text = "${focusMap.size} slide(s) have isolated UI changes ready for auto-spotlight",
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                                FilledTonalButton(
                                    onClick = { onApplyAutoFocus(focusMap) },
                                    modifier = Modifier.testTag("triage_apply_autofocus_button"),
                                ) {
                                    Text("Apply (${focusMap.size})")
                                }
                            }
                        }
                    }

                    val flagged = report.flaggedItems
                    if (flagged.isEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.CheckCircle,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    text = "Clean session! No duplicate, revisited, blank, or burst-intermediate slides were detected.",
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Flagged Slides (${selectedFlaggedIds.size}/${flagged.size} selected)",
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                TextButton(
                                    onClick = { selectedFlaggedIds = flagged.map { it.stepId }.toSet() },
                                ) { Text("All") }
                                TextButton(
                                    onClick = { selectedFlaggedIds = emptySet() },
                                ) { Text("None") }
                            }
                        }

                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f, fill = false)
                                .heightIn(max = 280.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            items(flagged, key = { it.stepId }) { item ->
                                val stepEntity = stepsById[item.stepId]
                                val checked = item.stepId in selectedFlaggedIds
                                TriageFlaggedRow(
                                    item = item,
                                    stepEntity = stepEntity,
                                    checked = checked,
                                    resolveFile = resolveFile,
                                    onToggle = {
                                        selectedFlaggedIds = if (checked) {
                                            selectedFlaggedIds - item.stepId
                                        } else {
                                            selectedFlaggedIds + item.stepId
                                        }
                                    },
                                )
                            }
                        }
                    }
                } else if (!isRunningTriage) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "Tap 'Scan Slides' to detect duplicates, revisited screens, blank frames, rapid bursts, and diff-based spotlight boxes offline.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = onDismiss, enabled = !isRunningTriage && !isIndexingOcr) {
                        Text("Close")
                    }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = { onExcludeSelected(selectedFlaggedIds.toList()) },
                        enabled = !isRunningTriage && !isIndexingOcr && selectedFlaggedIds.isNotEmpty(),
                        modifier = Modifier.testTag("triage_exclude_selected_button"),
                    ) {
                        Icon(Icons.Filled.VisibilityOff, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Exclude Selected (${selectedFlaggedIds.size})")
                    }
                }
            }
        }
    }

    if (confirmPurge) {
        AlertDialog(
            onDismissRequest = { confirmPurge = false },
            title = { Text("Delete $excludedCount excluded slide(s)?") },
            text = {
                Text("This permanently removes the excluded steps from this tutorial project. You can cancel and keep them hidden instead.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmPurge = false
                        onPurgeExcluded()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.testTag("triage_confirm_purge_button"),
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmPurge = false }) {
                    Text("Cancel")
                }
            },
        )
    }
}

@Composable
private fun TriageSummaryPill(
    label: String,
    highlighted: Boolean,
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (highlighted) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
        },
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (highlighted) {
                MaterialTheme.colorScheme.onPrimaryContainer
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun TriageFlaggedRow(
    item: StepTriageItem,
    stepEntity: TutorialStepEntity?,
    checked: Boolean,
    resolveFile: (String) -> File,
    onToggle: () -> Unit,
) {
    val reason = item.flagReason ?: return
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (checked) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)
        },
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .testTag("triage_row_${item.stepId}"),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Checkbox(
                checked = checked,
                onCheckedChange = { onToggle() },
            )
            if (stepEntity != null) {
                AsyncImage(
                    model = resolveFile(stepEntity.imageRelativePath),
                    contentDescription = item.stepTitle,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(8.dp)),
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "#${item.orderIndex + 1} ${item.stepTitle}",
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = when (reason) {
                            TriageFlagReason.BLANK -> MaterialTheme.colorScheme.errorContainer
                            TriageFlagReason.DUPLICATE -> MaterialTheme.colorScheme.tertiaryContainer
                            TriageFlagReason.REVISIT -> MaterialTheme.colorScheme.secondaryContainer
                            TriageFlagReason.BURST_INTERMEDIATE -> MaterialTheme.colorScheme.surfaceVariant
                        },
                    ) {
                        Text(
                            text = reason.shortBadge,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                    if (!item.isCurrentlyIncluded) {
                        Text(
                            text = "HIDDEN",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                val detail = buildString {
                    append(reason.label)
                    if (item.referenceOrderIndex != null) {
                        append(" (vs #${item.referenceOrderIndex + 1})")
                    }
                    if (item.hammingDistance != null) {
                        append(" • Δ${item.hammingDistance}")
                    }
                }
                Text(
                    text = detail,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
