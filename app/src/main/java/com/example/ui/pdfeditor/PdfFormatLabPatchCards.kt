package com.example.ui.pdfeditor

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.pdf.PatchVisualDebugFrames
import com.example.data.pdf.PdfFormatAuditEngine
import com.example.data.pdf.PdfFormatDetectorRegistry
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.StatusError

@Composable
internal fun StarTopologyPatchGraphCard(
    stepAudits: List<StepPatchAudit>,
    selectedStepUid: String?,
    keyframeInterval: Int,
    onSelectStep: (String) -> Unit,
) {
    val keyColor = MaterialTheme.colorScheme.primary
    val patchColor = MaterialTheme.colorScheme.secondary
    val errColor = StatusError
    val surfaceLine = MaterialTheme.colorScheme.outlineVariant

    Surface(
        shape = MaterialTheme.shapes.medium,
        tonalElevation = 2.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Star-Topology Keyframe & Patch Graph", style = MaterialTheme.typography.titleSmall)
            Text(
                "Interval = $keyframeInterval steps. Each patch decodes in ≤ 2 reads (its keyframe + itself) so errors stay isolated.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            // Interactive Canvas topology strip
            val nodeCount = stepAudits.size
            val canvasWidthDp = (nodeCount * 66).coerceAtLeast(300).dp
            Box(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                val indexByUid = stepAudits.withIndex().associate { it.value.stepUid to it.index }
                Canvas(
                    modifier = Modifier
                        .width(canvasWidthDp)
                        .height(104.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                ) {
                    val stepX = if (nodeCount > 1) (size.width - 48f) / (nodeCount - 1) else 0f
                    val keyY = 34f
                    val patchY = 76f

                    // Draw spoke arcs from base keyframe to patches
                    stepAudits.forEachIndexed { idx, s ->
                        if (!s.isKeyframe) {
                            val baseIdx = s.baseStepUid?.let { indexByUid[it] } ?: return@forEachIndexed
                            val x1 = 24f + baseIdx * stepX
                            val x2 = 24f + idx * stepX
                            drawLine(
                                color = patchColor.copy(alpha = 0.7f),
                                start = Offset(x1, keyY),
                                end = Offset(x2, patchY),
                                strokeWidth = 3f,
                            )
                        }
                    }

                    // Draw horizontal baseline reference
                    drawLine(
                        color = surfaceLine,
                        start = Offset(16f, keyY),
                        end = Offset(size.width - 16f, keyY),
                        strokeWidth = 1.5f,
                    )

                    // Draw nodes
                    stepAudits.forEachIndexed { idx, s ->
                        val cx = 24f + idx * stepX
                        val cy = if (s.isKeyframe) keyY else patchY
                        val isBad = s.pixelSha256Status == IntegrityStatus.MISMATCH || s.assetSha256Status == IntegrityStatus.MISMATCH
                        val nodeColor = when {
                            isBad -> errColor
                            s.isKeyframe -> keyColor
                            else -> patchColor
                        }
                        val isSel = s.stepUid == selectedStepUid
                        drawCircle(color = nodeColor, radius = if (isSel) 15f else 11f, center = Offset(cx, cy))
                        if (isSel) {
                            drawCircle(color = Color.White, radius = 19f, center = Offset(cx, cy), style = Stroke(2.5f))
                        }
                    }
                }
            }

            // Selectable step pills
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(stepAudits, key = { it.stepUid }) { s ->
                    val isSel = s.stepUid == selectedStepUid
                    FilterChip(
                        selected = isSel,
                        onClick = { onSelectStep(s.stepUid) },
                        label = {
                            Text(
                                text = "#${s.orderIndex + 1} ${if (s.isKeyframe) "KEY" else "PATCH"} (${formatBytes(s.storedBytes)})",
                                style = MaterialTheme.typography.labelSmall,
                            )
                        },
                    )
                }
            }

            // Selected step telemetry
            stepAudits.firstOrNull { it.stepUid == selectedStepUid }?.let { sel ->
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            "Step #${sel.orderIndex + 1}: ${sel.stepTitle}",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            "Encoding: ${sel.encoding} · ${sel.fallbackHint} · File: ${sel.assetEntryName}",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = JetBrainsMonoFontFamily,
                        )
                        Text(
                            "assetSha256: ${sel.assetSha256Status.label} (${sel.assetSha256Actual.take(14)})",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = JetBrainsMonoFontFamily,
                        )
                        Text(
                            "pixelSha256: ${sel.pixelSha256Status.label} (${sel.pixelSha256Actual.take(14)})",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = JetBrainsMonoFontFamily,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun PatchVisualDebuggerCard(
    debugFrames: PatchVisualDebugFrames?,
    visualMode: PatchVisualMode,
    onModeChange: (PatchVisualMode) -> Unit,
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        tonalElevation = 2.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("4-Way Patch Frame Visual Debugger", style = MaterialTheme.typography.titleSmall)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(PatchVisualMode.entries) { mode ->
                    FilterChip(
                        selected = visualMode == mode,
                        onClick = { onModeChange(mode) },
                        label = { Text(mode.label) },
                    )
                }
            }
            val bmp = debugFrames?.let { PdfFormatAuditEngine.pickBitmapForMode(it, visualMode) }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(220.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                if (bmp != null && !bmp.isRecycled) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "${visualMode.label} debug preview",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize().padding(6.dp),
                    )
                } else {
                    Text(
                        text = if (debugFrames == null) "Select a step above to inspect its patch pixels." else "Preview unavailable for this step.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            debugFrames?.caption?.let {
                Text(it, style = MaterialTheme.typography.labelSmall, fontFamily = JetBrainsMonoFontFamily)
            }
        }
    }
}

@Composable
internal fun FormatDetectorRegistryCard() {
    Surface(
        shape = MaterialTheme.shapes.medium,
        tonalElevation = 1.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Registered Format Detectors (Pluggable)", style = MaterialTheme.typography.titleSmall)
            PdfFormatDetectorRegistry.registeredDetectors().forEach { d ->
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(d.displayName, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                    Text(
                        text = if (d.isMobantBuiltIn) "Built-in" else "Extensible",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (d.isMobantBuiltIn) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
