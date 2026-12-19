package com.example.ui.pdfeditor

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.profile.EffectiveProfileFeatures
import com.example.data.pdf.PatchVisualDebugFrames
import com.example.data.pdf.PdfFormatAuditEngine
import com.example.data.pdf.PdfFormatDetectorRegistry
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusSuccess
import com.example.ui.theme.StatusWarning

@Composable
fun PdfFormatLabPane(
    state: PdfEditorUiState,
    debugFrames: PatchVisualDebugFrames?,
    features: EffectiveProfileFeatures,
    controller: PdfEditorController,
    modifier: Modifier = Modifier,
) {
    val audit = state.formatAudit

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Header + Verify Checksums Action
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Filled.Science, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                Text("PDF Format Lab", style = MaterialTheme.typography.titleMedium)
            }
            Button(
                onClick = { controller.runFormatAudit(verifyChecksums = true) },
                enabled = !state.isAuditingFormat,
                modifier = Modifier.testTag("pdf_lab_verify_checksums"),
            ) {
                Icon(Icons.Filled.VerifiedUser, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (audit?.checksumsVerified == true) "Re-verify" else "Verify SHA-256")
            }
        }

        if (state.isAuditingFormat) {
            Surface(
                shape = MaterialTheme.shapes.medium,
                tonalElevation = 2.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(14.dp),
                ) {
                    CircularProgressIndicator(strokeWidth = 2.5.dp, modifier = Modifier.size(22.dp))
                    Text(state.statusText.ifBlank { "Auditing PDF format layers…" }, style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        if (audit == null) {
            if (!state.isAuditingFormat) {
                OutlinedButton(
                    onClick = { controller.runFormatAudit(verifyChecksums = false) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Inspect Custom Tutorial Layers")
                }
            }
            return@Column
        }

        // Detected Format Badges
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        ) {
            audit.detectedFormats.forEach { badge ->
                val accent = if (badge.isMobantFormat) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = accent.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, accent),
                ) {
                    Text(
                        text = "${badge.label} · ${badge.schemaVersion}",
                        style = MaterialTheme.typography.labelMedium,
                        color = accent,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }
        }

        // Interactive 3-Layer PDF X-Ray Diagram
        XRayLayerStackCard(
            layers = audit.layers,
            selectedIndex = state.selectedXRayLayer,
            onSelectLayer = controller::selectXRayLayer,
        )

        // Integrity Verification Checklist
        IntegrityChecklistCard(checks = audit.checks, checksumsVerified = audit.checksumsVerified)

        // Star-Topology Keyframe & Patch Graph (Master / Deep Tools)
        if (features.pdfFormatLabDeepTools && audit.stepAudits.isNotEmpty()) {
            StarTopologyPatchGraphCard(
                stepAudits = audit.stepAudits,
                selectedStepUid = state.selectedPatchStepUid,
                keyframeInterval = audit.keyframeInterval,
                onSelectStep = controller::selectPatchStep,
            )

            // 4-Way Step Patch Visual Debugger
            PatchVisualDebuggerCard(
                debugFrames = debugFrames,
                visualMode = state.patchVisualMode,
                onModeChange = controller::setPatchVisualMode,
            )
        }

        // Embedded Manifest Pretty JSON
        if (!audit.manifestJsonPretty.isNullOrBlank()) {
            Surface(
                shape = MaterialTheme.shapes.medium,
                tonalElevation = 1.dp,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Decoded mobant_manifest.json", style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = audit.manifestJsonPretty.take(3200),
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
            }
        }

        // Pluggable Custom Format Detector Registry
        if (features.pdfFormatLabDeepTools) {
            FormatDetectorRegistryCard()
        }
    }
}

@Composable
private fun XRayLayerStackCard(
    layers: List<XRayLayerInfo>,
    selectedIndex: Int,
    onSelectLayer: (Int) -> Unit,
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        tonalElevation = 2.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth().animateContentSize(),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Filled.Layers, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Column {
                    Text("3-Layer PDF X-Ray (How MOBANT Hacks PDF)", style = MaterialTheme.typography.titleSmall)
                    Text("Tap a layer to inspect live keys, byte size, and PDF catalog location.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            layers.forEachIndexed { idx, layer ->
                val selected = idx == selectedIndex
                val accent = when (idx) {
                    0 -> MaterialTheme.colorScheme.primary
                    1 -> MaterialTheme.colorScheme.secondary
                    else -> MaterialTheme.colorScheme.tertiary
                }
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = if (selected) accent.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) accent else MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectLayer(idx) }
                        .testTag("pdf_xray_layer_$idx"),
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = "L${layer.layerNumber} · ${layer.title}",
                                style = MaterialTheme.typography.labelLarge,
                                color = if (layer.isPresent) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = if (layer.isPresent) formatBytes(layer.byteEstimate) else "Absent",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = JetBrainsMonoFontFamily,
                            )
                        }
                        Text(layer.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (selected) {
                            Text(
                                text = "Path: ${layer.pdfLocation}",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = JetBrainsMonoFontFamily,
                                color = accent,
                            )
                            layer.keyDetails.forEach { (k, v) ->
                                Text(
                                    text = "$k: $v",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Text(
                                text = layer.sampleSnippet,
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = JetBrainsMonoFontFamily,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(MaterialTheme.colorScheme.surface)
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
private fun IntegrityChecklistCard(
    checks: List<IntegrityCheckItem>,
    checksumsVerified: Boolean,
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        tonalElevation = 1.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = if (checksumsVerified) "Integrity Audit (Verified Live)" else "Integrity Audit (Header Summary)",
                style = MaterialTheme.typography.titleSmall,
            )
            checks.forEach { item ->
                val (icon, tint) = when (item.status) {
                    IntegrityStatus.PASS -> Icons.Filled.CheckCircle to StatusSuccess
                    IntegrityStatus.WARN -> Icons.Filled.Warning to StatusWarning
                    IntegrityStatus.MISMATCH, IntegrityStatus.MISSING -> Icons.Filled.Error to StatusError
                }
                Row(
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(icon, contentDescription = item.status.label, tint = tint, modifier = Modifier.size(18.dp).padding(top = 2.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(item.label, style = MaterialTheme.typography.labelLarge)
                        Text(
                            text = "Expected: ${item.expected}  ·  Actual: ${item.actual}",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = JetBrainsMonoFontFamily,
                        )
                        if (item.note.isNotBlank()) {
                            Text(item.note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StarTopologyPatchGraphCard(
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
private fun PatchVisualDebuggerCard(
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
private fun FormatDetectorRegistryCard() {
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
