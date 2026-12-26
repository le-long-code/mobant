package com.example.ui.tutorials

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.capture.FaceLayerMode
import com.example.capture.FrameLayerCategory
import com.example.capture.FrameLayerConfig
import com.example.capture.FrameLayerType
import com.example.capture.FramePipelineConfig
import com.example.capture.FramePipelinePreset
import com.example.capture.LayerRunMetric
import com.example.capture.MatchGateMode
import com.example.capture.OrientationGateMode
import com.example.capture.RedactionStyle
import com.example.capture.SmartCaptureConfig
import com.example.capture.formatCaptureInterval
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun FramePipelineEditorSheet(
    smartConfig: SmartCaptureConfig,
    activeIntervalMs: Long,
    lastMetrics: List<LayerRunMetric>,
    lastDurationMs: Long,
    modelPendingNotice: String?,
    onConfigChange: (SmartCaptureConfig) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val pipeline = smartConfig.pipelineConfig
    val estimatedCostMs = remember(pipeline) { pipeline.estimatedTotalCostMs() }
    val enabledCount = remember(pipeline) { pipeline.enabledLayers().size }
    val metricsById = remember(lastMetrics) { lastMetrics.associateBy { it.layerId } }
    val isTightBudget = estimatedCostMs > activeIntervalMs * 0.75f
    var expandedLayerId by remember { mutableStateOf<String?>(null) }

    val availableToAdd = remember(pipeline) {
        val presentTypes = pipeline.layers.map { it.type }.toSet()
        FrameLayerType.entries.filter { it !in presentTypes }
    }

    fun updatePipeline(next: FramePipelineConfig) {
        onConfigChange(smartConfig.withPipelineConfig(next))
    }

    fun moveLayer(index: Int, delta: Int) {
        val target = index + delta
        if (target !in pipeline.layers.indices) return
        val mutable = pipeline.layers.toMutableList()
        val item = mutable.removeAt(index)
        mutable.add(target, item)
        updatePipeline(pipeline.copy(layers = mutable))
    }

    fun updateLayer(index: Int, transform: (FrameLayerConfig) -> FrameLayerConfig) {
        val mutable = pipeline.layers.toMutableList()
        mutable[index] = transform(mutable[index]).sanitized()
        updatePipeline(pipeline.copy(layers = mutable))
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        modifier = Modifier.testTag("frame_pipeline_editor_sheet"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Layers,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier
                                .padding(8.dp)
                                .size(20.dp),
                        )
                    }
                    Column {
                        Text(
                            text = "Frame Layer Pipeline",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "Ordered filters between raw capture and saved slide",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("pipeline_editor_close_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "Close layer pipeline editor",
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            // Flow summary strip: RAW -> N layers -> SLIDE
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = if (isTightBudget) {
                    MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f)
                } else {
                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                },
                border = BorderStroke(
                    1.dp,
                    if (isTightBudget) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outlineVariant,
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            FlowNodeTag("RAW")
                            Icon(
                                imageVector = Icons.Filled.ArrowForward,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            FlowNodeTag("$enabledCount ON", highlighted = true)
                            Icon(
                                imageVector = Icons.Filled.ArrowForward,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            FlowNodeTag("SLIDE")
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Schedule,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp),
                                tint = if (isTightBudget) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = "~${estimatedCostMs}ms",
                                style = MaterialTheme.typography.labelMedium,
                                fontFamily = FontFamily.Monospace,
                                color = if (isTightBudget) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.testTag("pipeline_estimated_cost_text"),
                            )
                            if (lastDurationMs > 0L) {
                                Text(
                                    text = " (last ${lastDurationMs}ms)",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    if (isTightBudget) {
                        Text(
                            text = "Estimated latency (~${estimatedCostMs}ms) is close to your ${formatCaptureInterval(activeIntervalMs)} interval. Raise interval or disable heavy ML layers.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    if (!modelPendingNotice.isNullOrBlank()) {
                        Text(
                            text = modelPendingNotice,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.tertiary,
                        )
                    }
                }
            }

            // Preset chips
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Presets", style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    FramePipelinePreset.entries.forEach { preset ->
                        FilterChip(
                            selected = false,
                            onClick = { updatePipeline(FramePipelineConfig.fromPreset(preset)) },
                            label = { Text(preset.label) },
                            modifier = Modifier.testTag("pipeline_preset_${preset.name.lowercase()}"),
                        )
                    }
                }
            }

            HorizontalDivider()

            // Ordered stack
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Active Stack (top runs first, skips short-circuit)",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(2.dp))
                pipeline.layers.forEachIndexed { index, layer ->
                    val metric = metricsById[layer.id]
                    val isExpanded = expandedLayerId == layer.id
                    LayerCardItem(
                        index = index,
                        total = pipeline.layers.size,
                        layer = layer,
                        metric = metric,
                        isExpanded = isExpanded,
                        onToggleExpand = {
                            expandedLayerId = if (isExpanded) null else layer.id
                        },
                        onToggleEnabled = { enabled ->
                            updateLayer(index) { it.copy(enabled = enabled) }
                        },
                        onMoveUp = { moveLayer(index, -1) },
                        onMoveDown = { moveLayer(index, +1) },
                        onDelete = {
                            val mutable = pipeline.layers.toMutableList()
                            mutable.removeAt(index)
                            updatePipeline(pipeline.copy(layers = mutable))
                        },
                        onUpdateLayer = { transform -> updateLayer(index, transform) },
                    )
                    if (index < pipeline.layers.lastIndex) {
                        Box(
                            modifier = Modifier
                                .padding(start = 24.dp)
                                .width(2.dp)
                                .height(8.dp)
                                .background(MaterialTheme.colorScheme.outlineVariant),
                        )
                    }
                }
            }

            if (availableToAdd.isNotEmpty()) {
                HorizontalDivider()
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("+ Add Layer", style = MaterialTheme.typography.labelLarge)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        availableToAdd.forEach { type ->
                            FilterChip(
                                selected = false,
                                onClick = {
                                    val added = FrameLayerConfig.defaultFor(type, enabled = true)
                                    updatePipeline(pipeline.copy(layers = pipeline.layers + added))
                                    expandedLayerId = added.id
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Filled.Add,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                },
                                label = { Text(type.label) },
                                modifier = Modifier.testTag("pipeline_add_${type.name.lowercase()}"),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FlowNodeTag(text: String, highlighted: Boolean = false) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = if (highlighted) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.surface
        },
        border = if (highlighted) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.SemiBold,
            color = if (highlighted) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LayerCardItem(
    index: Int,
    total: Int,
    layer: FrameLayerConfig,
    metric: LayerRunMetric?,
    isExpanded: Boolean,
    onToggleExpand: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onDelete: () -> Unit,
    onUpdateLayer: ((FrameLayerConfig) -> FrameLayerConfig) -> Unit,
) {
    val category = layer.activeCategory()
    val hasParams = layer.type in setOf(
        FrameLayerType.RESIZE_CLAMP,
        FrameLayerType.FACE_DETECTION,
        FrameLayerType.OCR_GATE,
        FrameLayerType.PII_REDACT,
        FrameLayerType.QR_GATE,
        FrameLayerType.BRIGHTNESS_GATE,
        FrameLayerType.BLUR_GATE,
        FrameLayerType.ORIENTATION_GATE,
    )
    val badgeBg = when (category) {
        FrameLayerCategory.TRANSFORM -> MaterialTheme.colorScheme.secondaryContainer
        FrameLayerCategory.GATE -> MaterialTheme.colorScheme.tertiaryContainer
        FrameLayerCategory.META -> MaterialTheme.colorScheme.primaryContainer
    }
    val badgeFg = when (category) {
        FrameLayerCategory.TRANSFORM -> MaterialTheme.colorScheme.onSecondaryContainer
        FrameLayerCategory.GATE -> MaterialTheme.colorScheme.onTertiaryContainer
        FrameLayerCategory.META -> MaterialTheme.colorScheme.onPrimaryContainer
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        tonalElevation = if (layer.enabled) 2.dp else 0.dp,
        color = if (layer.enabled) {
            MaterialTheme.colorScheme.surfaceContainerLow
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
        },
        border = BorderStroke(
            width = 1.dp,
            color = if (metric?.outcome == "SKIP") {
                MaterialTheme.colorScheme.error
            } else if (layer.enabled) {
                MaterialTheme.colorScheme.outlineVariant
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
            },
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("pipeline_layer_card_${layer.type.name.lowercase()}"),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = hasParams, onClick = onToggleExpand)
                    .padding(start = 10.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(if (layer.enabled) badgeBg else MaterialTheme.colorScheme.surfaceVariant),
                ) {
                    Text(
                        text = (index + 1).toString().padStart(2, '0'),
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        color = if (layer.enabled) badgeFg else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = layer.type.label,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = badgeBg.copy(alpha = 0.7f),
                        ) {
                            Text(
                                text = category.label,
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = badgeFg,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                            )
                        }
                    }
                    Text(
                        text = buildLayerSubtitle(layer, metric),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (metric?.outcome == "SKIP") {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Switch(
                    checked = layer.enabled,
                    onCheckedChange = onToggleEnabled,
                    modifier = Modifier.testTag("pipeline_layer_switch_${layer.type.name.lowercase()}"),
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onMoveUp,
                        enabled = index > 0,
                        modifier = Modifier.testTag("pipeline_move_up_${layer.type.name.lowercase()}"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.ArrowUpward,
                            contentDescription = "Move ${layer.type.label} earlier",
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    IconButton(
                        onClick = onMoveDown,
                        enabled = index < total - 1,
                        modifier = Modifier.testTag("pipeline_move_down_${layer.type.name.lowercase()}"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.ArrowDownward,
                            contentDescription = "Move ${layer.type.label} later",
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    if (!layer.type.isCoreDefault) {
                        IconButton(
                            onClick = onDelete,
                            modifier = Modifier.testTag("pipeline_delete_${layer.type.name.lowercase()}"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.DeleteOutline,
                                contentDescription = "Remove ${layer.type.label} layer",
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
                if (hasParams) {
                    IconButton(
                        onClick = onToggleExpand,
                        modifier = Modifier.testTag("pipeline_expand_${layer.type.name.lowercase()}"),
                    ) {
                        Icon(
                            imageVector = if (isExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                            contentDescription = if (isExpanded) "Hide settings" else "Show settings",
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }

            AnimatedVisibility(visible = hasParams && isExpanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                    when (layer.type) {
                        FrameLayerType.RESIZE_CLAMP -> {
                            Text("Max Long Edge (px)", style = MaterialTheme.typography.labelMedium)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf(1080, 1280, 1600, 2048).forEach { px ->
                                    FilterChip(
                                        selected = layer.maxEdgePx == px,
                                        onClick = { onUpdateLayer { it.copy(maxEdgePx = px) } },
                                        label = { Text("${px}px") },
                                    )
                                }
                            }
                        }

                        FrameLayerType.FACE_DETECTION -> {
                            Text("Action on Face Match (ML Kit unbundled, FAST)", style = MaterialTheme.typography.labelMedium)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                FaceLayerMode.entries.forEach { mode ->
                                    FilterChip(
                                        selected = layer.faceMode == mode,
                                        onClick = { onUpdateLayer { it.copy(faceMode = mode) } },
                                        label = { Text(mode.label) },
                                        modifier = Modifier.testTag("pipeline_face_mode_${mode.name.lowercase()}"),
                                    )
                                }
                            }
                            Text(
                                text = "Min face area: ${layer.minFaceAreaPercent.roundToInt()}% of frame",
                                style = MaterialTheme.typography.labelSmall,
                            )
                            Slider(
                                value = layer.minFaceAreaPercent,
                                onValueChange = { value -> onUpdateLayer { it.copy(minFaceAreaPercent = value) } },
                                valueRange = 1f..40f,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Text(
                                text = "Fails open (passes frame) while Google Play Services downloads the ~0.8 MB model.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        FrameLayerType.OCR_GATE -> {
                            Text("OCR Action", style = MaterialTheme.typography.labelMedium)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                MatchGateMode.entries.forEach { mode ->
                                    FilterChip(
                                        selected = layer.matchMode == mode,
                                        onClick = { onUpdateLayer { it.copy(matchMode = mode) } },
                                        label = { Text(mode.label) },
                                    )
                                }
                            }
                            OutlinedTextField(
                                value = layer.keywordFilter,
                                onValueChange = { value -> onUpdateLayer { it.copy(keywordFilter = value) } },
                                label = { Text("Keyword or Regex (optional)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("Auto-title slide from OCR headline", style = MaterialTheme.typography.bodySmall)
                                Switch(
                                    checked = layer.autoTitleFromOcr,
                                    onCheckedChange = { checked -> onUpdateLayer { it.copy(autoTitleFromOcr = checked) } },
                                )
                            }
                        }

                        FrameLayerType.PII_REDACT -> {
                            Text("Redaction Style (reuses cached OCR if present)", style = MaterialTheme.typography.labelMedium)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                RedactionStyle.entries.forEach { style ->
                                    FilterChip(
                                        selected = layer.redactionStyle == style,
                                        onClick = { onUpdateLayer { it.copy(redactionStyle = style) } },
                                        label = { Text(style.label) },
                                    )
                                }
                            }
                        }

                        FrameLayerType.QR_GATE -> {
                            Text("QR / Barcode Action (ZXing)", style = MaterialTheme.typography.labelMedium)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                MatchGateMode.entries.forEach { mode ->
                                    FilterChip(
                                        selected = layer.matchMode == mode,
                                        onClick = { onUpdateLayer { it.copy(matchMode = mode) } },
                                        label = { Text(mode.label) },
                                    )
                                }
                            }
                        }

                        FrameLayerType.BRIGHTNESS_GATE -> {
                            Text(
                                text = "Allowed mean luma: ${layer.minLuma} – ${layer.maxLuma}",
                                style = MaterialTheme.typography.labelSmall,
                            )
                            Slider(
                                value = layer.minLuma.toFloat(),
                                onValueChange = { v ->
                                    onUpdateLayer { it.copy(minLuma = v.roundToInt().coerceAtMost(it.maxLuma)) }
                                },
                                valueRange = 0f..200f,
                            )
                            Slider(
                                value = layer.maxLuma.toFloat(),
                                onValueChange = { v ->
                                    onUpdateLayer { it.copy(maxLuma = v.roundToInt().coerceAtLeast(it.minLuma)) }
                                },
                                valueRange = 60f..255f,
                            )
                        }

                        FrameLayerType.BLUR_GATE -> {
                            Text(
                                text = "Min sharpness score: ${layer.minSharpness} / 100",
                                style = MaterialTheme.typography.labelSmall,
                            )
                            Slider(
                                value = layer.minSharpness.toFloat(),
                                onValueChange = { v -> onUpdateLayer { it.copy(minSharpness = v.roundToInt()) } },
                                valueRange = 0f..60f,
                            )
                        }

                        FrameLayerType.ORIENTATION_GATE -> {
                            Text("Allowed Orientation", style = MaterialTheme.typography.labelMedium)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                OrientationGateMode.entries.forEach { mode ->
                                    FilterChip(
                                        selected = layer.orientationMode == mode,
                                        onClick = { onUpdateLayer { it.copy(orientationMode = mode) } },
                                        label = { Text(mode.label) },
                                    )
                                }
                            }
                        }

                        else -> Unit
                    }
                }
            }
        }
    }
}

private fun buildLayerSubtitle(layer: FrameLayerConfig, metric: LayerRunMetric?): String {
    val paramSummary = when (layer.type) {
        FrameLayerType.RESIZE_CLAMP -> "Max ${layer.maxEdgePx}px"
        FrameLayerType.FACE_DETECTION -> "${layer.faceMode.label} • >= ${layer.minFaceAreaPercent.roundToInt()}%"
        FrameLayerType.OCR_GATE -> {
            val kw = if (layer.keywordFilter.isBlank()) "No filter" else "'${layer.keywordFilter}'"
            "${layer.matchMode.label} • $kw" + if (layer.autoTitleFromOcr) " • auto-title" else ""
        }
        FrameLayerType.PII_REDACT -> layer.redactionStyle.label
        FrameLayerType.QR_GATE -> layer.matchMode.label
        FrameLayerType.BRIGHTNESS_GATE -> "Luma ${layer.minLuma}..${layer.maxLuma}"
        FrameLayerType.BLUR_GATE -> "Sharpness >= ${layer.minSharpness}"
        FrameLayerType.ORIENTATION_GATE -> layer.orientationMode.label
        else -> layer.type.description
    }
    if (metric == null) return paramSummary
    return "${metric.outcome} ${metric.durationMs}ms • $paramSummary"
}
