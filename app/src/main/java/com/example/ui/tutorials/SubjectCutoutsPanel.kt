package com.example.ui.tutorials

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.PersonSearch
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.capture.CutoutWebpMode
import com.example.capture.SubjectCutoutConfig
import com.example.capture.SubjectCutoutRecord
import com.example.capture.SubjectCutoutStatus
import com.example.ui.theme.StatusSuccess
import com.example.ui.theme.StatusWarning
import java.io.File
import kotlin.math.roundToInt

/**
 * Compact M3 control panel for offline Google ML Kit multi-subject cutout extraction,
 * adjustable confidence threshold (0.60 default), stray-edge/OCR text pruning, WebP
 * transparency preset, per-cutout preview/removal, and 1-tap Export Cutouts ZIP shortcut.
 */
@Composable
internal fun SubjectCutoutsPanel(
    cutouts: List<SubjectCutoutRecord>,
    selectedCutoutId: String?,
    cutoutStatus: String,
    config: SubjectCutoutConfig,
    isDetecting: Boolean,
    progressText: String,
    totalDeckCutouts: Int,
    resolveFile: (String) -> File?,
    onSelectCutout: (String) -> Unit,
    onConfigChange: (SubjectCutoutConfig) -> Unit,
    onDetectCurrentSlide: () -> Unit,
    onRemoveCutout: (String) -> Unit,
    onClearAllCutouts: () -> Unit,
    onQuickExportZip: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val selected = cutouts.firstOrNull { it.id == selectedCutoutId } ?: cutouts.firstOrNull()
    val compactPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.24f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.35f)),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            // Header row with summary + status badge
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Filled.PersonSearch,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = when {
                        cutouts.isNotEmpty() -> "${cutouts.size} cutout(s) • Offline ML Kit"
                        cutoutStatus == SubjectCutoutStatus.MODEL_PENDING -> "Play Services model downloading…"
                        cutoutStatus == SubjectCutoutStatus.EMPTY -> "No subjects met threshold"
                        cutoutStatus == SubjectCutoutStatus.FAILED -> "Segmentation failed — retry"
                        else -> "No cutouts yet — tap Detect"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                val badge = when (cutoutStatus) {
                    SubjectCutoutStatus.DONE -> "DONE" to StatusSuccess
                    SubjectCutoutStatus.EMPTY -> "NONE" to StatusWarning
                    SubjectCutoutStatus.MODEL_PENDING -> "WAIT" to StatusWarning
                    SubjectCutoutStatus.FAILED -> "FAIL" to MaterialTheme.colorScheme.error
                    else -> null
                }
                if (badge != null) {
                    Surface(
                        shape = RoundedCornerShape(5.dp),
                        color = badge.second.copy(alpha = 0.18f),
                    ) {
                        Text(
                            text = badge.first,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = badge.second,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                        )
                    }
                }
            }

            if (isDetecting) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                if (progressText.isNotBlank()) {
                    Text(
                        text = progressText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.tertiary,
                    )
                }
            }

            // Confidence threshold slider (default 0.60f)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "Confidence ≥ ${(config.confidenceThreshold * 100f).roundToInt()}%",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    modifier = Modifier.width(106.dp),
                )
                Slider(
                    value = config.confidenceThreshold,
                    onValueChange = { next ->
                        val snapped = (next * 20f).roundToInt() / 20f
                        onConfigChange(config.copy(confidenceThreshold = snapped))
                    },
                    valueRange = SubjectCutoutConfig.MIN_CONFIDENCE_THRESHOLD..SubjectCutoutConfig.MAX_CONFIDENCE_THRESHOLD,
                    enabled = !isDetecting,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("cutout_confidence_slider"),
                )
            }

            // Stray-edge & OCR filter toggles + WebP mode chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilterChip(
                    selected = config.dropStrayEdgeSubjects,
                    onClick = { onConfigChange(config.copy(dropStrayEdgeSubjects = !config.dropStrayEdgeSubjects)) },
                    enabled = !isDetecting,
                    label = { Text("Drop edge text", style = MaterialTheme.typography.labelSmall) },
                    modifier = Modifier.testTag("cutout_drop_edge_chip"),
                )
                FilterChip(
                    selected = config.pruneOcrTextOverlap,
                    onClick = { onConfigChange(config.copy(pruneOcrTextOverlap = !config.pruneOcrTextOverlap)) },
                    enabled = !isDetecting,
                    label = { Text("OCR prune", style = MaterialTheme.typography.labelSmall) },
                    modifier = Modifier.testTag("cutout_ocr_prune_chip"),
                )
                CutoutWebpMode.entries.forEach { mode ->
                    FilterChip(
                        selected = config.webpMode == mode,
                        onClick = { onConfigChange(config.copy(webpMode = mode)) },
                        enabled = !isDetecting,
                        label = { Text("WebP ${mode.shortLabel}", style = MaterialTheme.typography.labelSmall) },
                        modifier = Modifier.testTag("cutout_webp_mode_${mode.name}"),
                    )
                }
            }

            // Extracted cutouts strip + compact transparent preview + delete button
            if (cutouts.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val thumbFile = selected?.let { runCatching { resolveFile(it.imageRelativePath) }.getOrNull() }
                    if (thumbFile != null && thumbFile.exists()) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant),
                            contentAlignment = Alignment.Center,
                        ) {
                            AsyncImage(
                                model = thumbFile,
                                contentDescription = "Selected transparent WebP cutout preview",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.size(40.dp),
                            )
                        }
                    }
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        cutouts.forEachIndexed { idx, rec ->
                            val isSel = selected?.id == rec.id
                            val confPct = (rec.meanConfidence * 100f).roundToInt()
                            val areaPct = (rec.areaFraction * 100f).roundToInt()
                            FilterChip(
                                selected = isSel,
                                onClick = { onSelectCutout(rec.id) },
                                label = {
                                    Text(
                                        text = "#${idx + 1} · $confPct% ($areaPct%)",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = if (isSel) FontWeight.Bold else FontWeight.Normal,
                                    )
                                },
                                modifier = Modifier.testTag("cutout_item_chip_$idx"),
                            )
                        }
                    }
                    if (selected != null) {
                        IconButton(
                            onClick = { onRemoveCutout(selected.id) },
                            enabled = !isDetecting,
                            modifier = Modifier.testTag("cutout_remove_selected_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.DeleteOutline,
                                contentDescription = "Remove selected cutout",
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }

            // Action strip: Detect / Clear / Quick Export ZIP
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilledTonalButton(
                    onClick = onDetectCurrentSlide,
                    enabled = !isDetecting,
                    contentPadding = compactPadding,
                    modifier = Modifier.testTag("cutout_detect_step_button"),
                ) {
                    Icon(Icons.Filled.AutoFixHigh, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = when {
                            isDetecting -> "Extracting…"
                            cutouts.isNotEmpty() -> "Re-detect"
                            else -> "Detect Subjects"
                        },
                        style = MaterialTheme.typography.labelMedium,
                    )
                }

                OutlinedButton(
                    onClick = onQuickExportZip,
                    enabled = !isDetecting && totalDeckCutouts > 0,
                    contentPadding = compactPadding,
                    modifier = Modifier.testTag("cutout_quick_export_zip_button"),
                ) {
                    Icon(Icons.Filled.FolderZip, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = if (totalDeckCutouts > 0) "Export ZIP ($totalDeckCutouts)" else "Export ZIP",
                        style = MaterialTheme.typography.labelMedium,
                    )
                }

                OutlinedButton(
                    onClick = onClearAllCutouts,
                    enabled = !isDetecting && (cutouts.isNotEmpty() || cutoutStatus.isNotEmpty()),
                    contentPadding = compactPadding,
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ),
                    modifier = Modifier.testTag("cutout_clear_step_button"),
                ) {
                    Icon(Icons.Filled.Clear, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Clear", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}
