package com.example.ui.tutorials

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.CropFree
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.FilterAlt
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.capture.SafeZoneBatchSummary
import com.example.capture.SafeZoneStatus
import com.example.capture.SubjectCutoutBatchSummary
import com.example.capture.SubjectCutoutConfig
import com.example.capture.SubjectCutoutStatus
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
    isDetectingSafeZones: Boolean = false,
    safeZoneProgressDone: Int = 0,
    safeZoneProgressTotal: Int = 0,
    safeZoneProgressText: String = "",
    lastSafeZoneSummary: SafeZoneBatchSummary? = null,
    isCroppingBorders: Boolean = false,
    cropBordersProgressText: String = "",
    cutoutConfig: SubjectCutoutConfig = SubjectCutoutConfig(),
    isDetectingCutouts: Boolean = false,
    cutoutProgressDone: Int = 0,
    cutoutProgressTotal: Int = 0,
    cutoutProgressText: String = "",
    lastCutoutSummary: SubjectCutoutBatchSummary? = null,
    resolveFile: (String) -> File,
    onRunTriage: () -> Unit,
    onIndexOcr: () -> Unit,
    onDetectSafeZones: (overwriteAll: Boolean, overwriteManual: Boolean) -> Unit = { _, _ -> },
    onDetectCutouts: (overwriteExisting: Boolean) -> Unit = {},
    onCancelCutouts: () -> Unit = {},
    onCropBorders: () -> Unit = {},
    onCancelSafeZones: () -> Unit = {},
    onExcludeSelected: (List<Long>) -> Unit,
    onRestoreAllExcluded: () -> Unit,
    onPurgeExcluded: () -> Unit,
    onApplyAutoFocus: (Map<Long, NormalizedFocusRect>) -> Unit,
    onDismiss: () -> Unit,
) {
    val stepsById = remember(steps) { steps.associateBy { it.id } }
    val excludedCount = remember(steps) { steps.count { !it.isIncluded } }
    val unindexedOcrCount = remember(steps) { steps.count { it.ocrStatus != "DONE" && it.ocrStatus != "EMPTY" } }
    val includedMissingSafeZoneCount = remember(steps) {
        steps.count { it.isIncluded && NormalizedFocusRect.fromStepSafeZone(it) == null }
    }
    val includedMissingCutoutsCount = remember(steps) {
        steps.count { it.isIncluded && it.subjectCutoutStatus != SubjectCutoutStatus.DONE }
    }
    val includedCount = remember(steps) { steps.count { it.isIncluded } }
    val manualSafeZoneCount = remember(steps) {
        steps.count { it.isIncluded && it.safeZoneStatus == SafeZoneStatus.MANUAL }
    }
    val isBusy = isRunningTriage || isIndexingOcr || isDetectingSafeZones || isDetectingCutouts || isCroppingBorders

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
    var confirmOverwriteSafeZones by remember { mutableStateOf(false) }

    Dialog(
        onDismissRequest = { if (!isBusy) onDismiss() },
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
                        enabled = !isBusy,
                        modifier = Modifier.testTag("triage_close_button"),
                    ) {
                        Icon(Icons.Filled.Close, contentDescription = "Close triage")
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                // Action Row: Analyze + Bulk OCR Index + Safe Zones + Restore/Purge
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    FilledTonalButton(
                        onClick = onRunTriage,
                        enabled = !isBusy && steps.isNotEmpty(),
                        modifier = Modifier.testTag("triage_rescan_button"),
                    ) {
                        Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (report == null) "Scan Slides" else "Re-scan")
                    }

                    OutlinedButton(
                        onClick = onIndexOcr,
                        enabled = !isBusy && unindexedOcrCount > 0,
                        modifier = Modifier.testTag("triage_index_ocr_button"),
                    ) {
                        Icon(Icons.Filled.DocumentScanner, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (unindexedOcrCount > 0) "Index Text ($unindexedOcrCount)" else "OCR Indexed",
                        )
                    }

                    FilledTonalButton(
                        onClick = { onDetectSafeZones(false, false) },
                        enabled = !isBusy && includedMissingSafeZoneCount > 0,
                        modifier = Modifier.testTag("triage_detect_safe_zones_button"),
                    ) {
                        Icon(Icons.Filled.CropFree, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (includedMissingSafeZoneCount > 0) {
                                "Safe Zones ($includedMissingSafeZoneCount)"
                            } else {
                                "Safe Zones Done"
                            },
                        )
                    }

                    if (includedCount > 0 && includedMissingSafeZoneCount < includedCount) {
                        OutlinedButton(
                            onClick = {
                                if (manualSafeZoneCount > 0) {
                                    confirmOverwriteSafeZones = true
                                } else {
                                    onDetectSafeZones(true, false)
                                }
                            },
                            enabled = !isBusy,
                            modifier = Modifier.testTag("triage_rerun_safe_zones_button"),
                        ) {
                            Text("Re-run All ($includedCount)")
                        }
                    }

                    FilledTonalButton(
                        onClick = { onDetectCutouts(false) },
                        enabled = !isBusy && includedMissingCutoutsCount > 0,
                        modifier = Modifier.testTag("triage_detect_cutouts_button"),
                    ) {
                        Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        val pct = (cutoutConfig.confidenceThreshold * 100f).toInt()
                        Text(
                            if (includedMissingCutoutsCount > 0) {
                                "Cutouts ($includedMissingCutoutsCount · ≥$pct%)"
                            } else {
                                "Cutouts Done"
                            },
                        )
                    }

                    if (includedCount > 0 && includedMissingCutoutsCount < includedCount) {
                        OutlinedButton(
                            onClick = { onDetectCutouts(true) },
                            enabled = !isBusy,
                            modifier = Modifier.testTag("triage_rerun_cutouts_button"),
                        ) {
                            Text("Re-cut All ($includedCount)")
                        }
                    }

                    OutlinedButton(
                        onClick = onCropBorders,
                        enabled = !isBusy && includedCount > 0,
                        modifier = Modifier.testTag("triage_crop_borders_button"),
                    ) {
                        Icon(Icons.Filled.Crop, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Crop Borders")
                    }

                    if (excludedCount > 0) {
                        OutlinedButton(
                            onClick = onRestoreAllExcluded,
                            enabled = !isBusy,
                            modifier = Modifier.testTag("triage_restore_all_button"),
                        ) {
                            Icon(Icons.Filled.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Restore ($excludedCount)")
                        }
                        OutlinedButton(
                            onClick = { confirmPurge = true },
                            enabled = !isBusy,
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

                if (isBusy) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (isDetectingSafeZones && safeZoneProgressTotal > 0) {
                            LinearProgressIndicator(
                                progress = {
                                    (safeZoneProgressDone.toFloat() / safeZoneProgressTotal.toFloat()).coerceIn(0f, 1f)
                                },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        } else if (isDetectingCutouts && cutoutProgressTotal > 0) {
                            LinearProgressIndicator(
                                progress = {
                                    (cutoutProgressDone.toFloat() / cutoutProgressTotal.toFloat()).coerceIn(0f, 1f)
                                },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        } else {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = when {
                                    isDetectingCutouts -> cutoutProgressText
                                    isDetectingSafeZones -> safeZoneProgressText
                                    isCroppingBorders -> cropBordersProgressText
                                    isRunningTriage -> triageProgressText
                                    else -> ocrProgressText
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                            if (isDetectingSafeZones) {
                                TextButton(
                                    onClick = onCancelSafeZones,
                                    modifier = Modifier.testTag("triage_cancel_safe_zones_button"),
                                ) {
                                    Text("Cancel")
                                }
                            } else if (isDetectingCutouts) {
                                TextButton(
                                    onClick = onCancelCutouts,
                                    modifier = Modifier.testTag("triage_cancel_cutouts_button"),
                                ) {
                                    Text("Cancel")
                                }
                            }
                        }
                    }
                }

                if (lastCutoutSummary != null && !isDetectingCutouts) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.45f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("triage_cutout_summary_banner"),
                    ) {
                        FlowRow(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            TriageSummaryPill(
                                label = if (lastCutoutSummary.cancelled) {
                                    "Cutouts Cancelled: ${lastCutoutSummary.processedCount}"
                                } else {
                                    "Cutouts: ${lastCutoutSummary.totalCutoutsSaved} on ${lastCutoutSummary.slidesWithCutouts} slide(s)"
                                },
                                highlighted = lastCutoutSummary.totalCutoutsSaved > 0,
                            )
                            if (lastCutoutSummary.droppedStrayCount > 0) {
                                TriageSummaryPill("Stray dropped: ${lastCutoutSummary.droppedStrayCount}", highlighted = false)
                            }
                            if (lastCutoutSummary.modelPendingCount > 0) {
                                TriageSummaryPill("Play Services model downloading", highlighted = true)
                            }
                            if (lastCutoutSummary.failedCount > 0) {
                                TriageSummaryPill("Failed: ${lastCutoutSummary.failedCount}", highlighted = true)
                            }
                        }
                    }
                }

                if (lastSafeZoneSummary != null && !isDetectingSafeZones) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("triage_safe_zone_summary_banner"),
                    ) {
                        FlowRow(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            TriageSummaryPill(
                                label = if (lastSafeZoneSummary.cancelled) {
                                    "Cancelled: ${lastSafeZoneSummary.processedCount}"
                                } else {
                                    "Safe Saved: ${lastSafeZoneSummary.savedCount}"
                                },
                                highlighted = lastSafeZoneSummary.savedCount > 0,
                            )
                            lastSafeZoneSummary.averageLevel?.let { avgLvl ->
                                TriageSummaryPill("Avg L$avgLvl", highlighted = true)
                            }
                            if (lastSafeZoneSummary.crowdedCount > 0) {
                                TriageSummaryPill("Crowded: ${lastSafeZoneSummary.crowdedCount} (L0)", highlighted = true)
                            }
                            if (lastSafeZoneSummary.skippedCount > 0) {
                                TriageSummaryPill("Skipped: ${lastSafeZoneSummary.skippedCount}", highlighted = false)
                            }
                            if (lastSafeZoneSummary.failedCount > 0) {
                                TriageSummaryPill("Failed: ${lastSafeZoneSummary.failedCount}", highlighted = true)
                            }
                        }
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
                    TextButton(onClick = onDismiss, enabled = !isBusy) {
                        Text("Close")
                    }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = { onExcludeSelected(selectedFlaggedIds.toList()) },
                        enabled = !isBusy && selectedFlaggedIds.isNotEmpty(),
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

    if (confirmOverwriteSafeZones) {
        AlertDialog(
            onDismissRequest = { confirmOverwriteSafeZones = false },
            title = { Text("Re-run safe zone detection?") },
            text = {
                Text(
                    "$manualSafeZoneCount slide(s) have manual safe zones. Choose whether to keep your manual edits or overwrite all included slides.",
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmOverwriteSafeZones = false
                        onDetectSafeZones(true, false)
                    },
                    modifier = Modifier.testTag("triage_safe_zones_keep_manual_button"),
                ) {
                    Text("Keep Manual")
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(
                        onClick = {
                            confirmOverwriteSafeZones = false
                            onDetectSafeZones(true, true)
                        },
                        modifier = Modifier.testTag("triage_safe_zones_overwrite_all_button"),
                    ) {
                        Text("Overwrite All")
                    }
                    TextButton(onClick = { confirmOverwriteSafeZones = false }) {
                        Text("Cancel")
                    }
                }
            },
        )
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
