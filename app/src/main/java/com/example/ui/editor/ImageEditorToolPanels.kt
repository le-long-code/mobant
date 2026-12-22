package com.example.ui.editor

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.RotateLeft
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.Flip
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.image.CropAspectRatio
import com.example.data.image.ImageAdjustments
import com.example.data.image.ImageFilterPreset
import com.example.data.image.ImageTransformState
import com.example.data.image.NormalizedCropRect
import kotlin.math.roundToInt

@Composable
fun AdjustToolPanel(
    adjustments: ImageAdjustments,
    onAutoEnhance: () -> Unit,
    onReset: () -> Unit,
    onBeginDrag: () -> Unit,
    onUpdate: ((ImageAdjustments) -> ImageAdjustments) -> Unit,
    onCommitDrag: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilledTonalButton(
                onClick = onAutoEnhance,
                modifier = Modifier.testTag("editor_auto_enhance_button"),
            ) {
                Icon(Icons.Filled.AutoFixHigh, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Auto Enhance")
            }
            TextButton(
                onClick = onReset,
                enabled = !adjustments.isDefault,
            ) {
                Icon(Icons.Filled.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Reset")
            }
        }

        SectionHeader("Light & Tone")
        AdjustmentSlider("Exposure", adjustments.exposure, -100f..100f, onBeginDrag, onCommitDrag) { v ->
            onUpdate { it.copy(exposure = v) }
        }
        AdjustmentSlider("Brightness", adjustments.brightness, -100f..100f, onBeginDrag, onCommitDrag) { v ->
            onUpdate { it.copy(brightness = v) }
        }
        AdjustmentSlider("Contrast", adjustments.contrast, -100f..100f, onBeginDrag, onCommitDrag) { v ->
            onUpdate { it.copy(contrast = v) }
        }
        AdjustmentSlider("Highlights", adjustments.highlights, -100f..100f, onBeginDrag, onCommitDrag) { v ->
            onUpdate { it.copy(highlights = v) }
        }
        AdjustmentSlider("Shadows", adjustments.shadows, -100f..100f, onBeginDrag, onCommitDrag) { v ->
            onUpdate { it.copy(shadows = v) }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        SectionHeader("Color")
        AdjustmentSlider("Saturation", adjustments.saturation, -100f..100f, onBeginDrag, onCommitDrag) { v ->
            onUpdate { it.copy(saturation = v) }
        }
        AdjustmentSlider("Vibrance", adjustments.vibrance, -100f..100f, onBeginDrag, onCommitDrag) { v ->
            onUpdate { it.copy(vibrance = v) }
        }
        AdjustmentSlider("Warmth", adjustments.warmth, -100f..100f, onBeginDrag, onCommitDrag) { v ->
            onUpdate { it.copy(warmth = v) }
        }
        AdjustmentSlider("Tint", adjustments.tint, -100f..100f, onBeginDrag, onCommitDrag) { v ->
            onUpdate { it.copy(tint = v) }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        SectionHeader("Detail & Effects")
        AdjustmentSlider("Sharpen", adjustments.sharpen, 0f..100f, onBeginDrag, onCommitDrag) { v ->
            onUpdate { it.copy(sharpen = v) }
        }
        AdjustmentSlider("Blur", adjustments.blur, 0f..100f, onBeginDrag, onCommitDrag) { v ->
            onUpdate { it.copy(blur = v) }
        }
        AdjustmentSlider("Vignette", adjustments.vignette, 0f..100f, onBeginDrag, onCommitDrag) { v ->
            onUpdate { it.copy(vignette = v) }
        }
        AdjustmentSlider("Fade", adjustments.fade, 0f..100f, onBeginDrag, onCommitDrag) { v ->
            onUpdate { it.copy(fade = v) }
        }
        AdjustmentSlider("Film Grain", adjustments.grain, 0f..100f, onBeginDrag, onCommitDrag) { v ->
            onUpdate { it.copy(grain = v) }
        }
    }
}

@Composable
private fun AdjustmentSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onBeginDrag: () -> Unit,
    onCommitDrag: () -> Unit,
    onValueChange: (Float) -> Unit,
) {
    var dragging by remember { mutableStateOf(false) }
    val displayInt = value.roundToInt()
    val sign = if (range.start < 0f && displayInt > 0) "+" else ""
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, style = MaterialTheme.typography.labelMedium)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = "$sign$displayInt",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (displayInt != 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (displayInt != 0) {
                    Text(
                        text = "Reset",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clickable {
                                onBeginDrag()
                                onValueChange(0f)
                                onCommitDrag()
                            },
                    )
                }
            }
        }
        Slider(
            value = value,
            onValueChange = { next ->
                if (!dragging) {
                    dragging = true
                    onBeginDrag()
                }
                onValueChange(next)
            },
            onValueChangeFinished = {
                dragging = false
                onCommitDrag()
            },
            valueRange = range,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
fun FiltersToolPanel(
    selectedPreset: ImageFilterPreset,
    intensity: Float,
    thumbnails: Map<ImageFilterPreset, Bitmap>,
    onSelectPreset: (ImageFilterPreset) -> Unit,
    onBeginDrag: () -> Unit,
    onIntensityChange: (Float) -> Unit,
    onCommitDrag: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHeader("Color Grading Presets")
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ImageFilterPreset.entries.forEach { preset ->
                val isSelected = preset == selectedPreset
                val thumb = thumbnails[preset]
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(
                        width = if (isSelected) 2.dp else 1.dp,
                        color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                    ),
                    modifier = Modifier
                        .width(86.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { onSelectPreset(preset) }
                        .testTag("editor_filter_${preset.name.lowercase()}"),
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (thumb != null && !thumb.isRecycled) {
                            Image(
                                bitmap = thumb.asImageBitmap(),
                                contentDescription = preset.label,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(58.dp)
                                    .clip(RoundedCornerShape(9.dp)),
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(58.dp)
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                            )
                        }
                        Text(
                            text = preset.label,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }

        if (selectedPreset != ImageFilterPreset.ORIGINAL) {
            var dragging by remember { mutableStateOf(false) }
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Filter Strength", style = MaterialTheme.typography.labelMedium)
                    Text("${(intensity * 100).roundToInt()}%", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
                Slider(
                    value = intensity,
                    onValueChange = {
                        if (!dragging) {
                            dragging = true
                            onBeginDrag()
                        }
                        onIntensityChange(it)
                    },
                    onValueChangeFinished = {
                        dragging = false
                        onCommitDrag()
                    },
                    valueRange = 0f..1f,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CropToolPanel(
    cropRect: NormalizedCropRect,
    selectedRatio: CropAspectRatio,
    onSelectRatio: (CropAspectRatio) -> Unit,
    onResetCrop: () -> Unit,
    onApplyPreview: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHeader("Aspect Ratio")
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CropAspectRatio.entries.forEach { ratio ->
                FilterChip(
                    selected = ratio == selectedRatio,
                    onClick = { onSelectRatio(ratio) },
                    label = { Text(ratio.label) },
                    leadingIcon = if (ratio == selectedRatio) {
                        { Icon(Icons.Filled.Crop, contentDescription = null, modifier = Modifier.size(16.dp)) }
                    } else null,
                    modifier = Modifier.testTag("editor_crop_ratio_${ratio.name.lowercase()}"),
                )
            }
        }

        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = "Region: ${(cropRect.width * 100).roundToInt()}% × ${(cropRect.height * 100).roundToInt()}% " +
                    "at (${(cropRect.left * 100).roundToInt()}%, ${(cropRect.top * 100).roundToInt()}%)",
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(12.dp),
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = onResetCrop,
                enabled = !cropRect.isFullFrame,
                modifier = Modifier.weight(1f),
            ) {
                Icon(Icons.Filled.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Reset Crop")
            }
            Button(
                onClick = onApplyPreview,
                modifier = Modifier.weight(1f),
            ) {
                Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Preview Crop")
            }
        }
    }
}

@Composable
fun TransformToolPanel(
    transform: ImageTransformState,
    onRotateLeft: () -> Unit,
    onRotateRight: () -> Unit,
    onFlipHorizontal: () -> Unit,
    onFlipVertical: () -> Unit,
    onBeginDrag: () -> Unit,
    onStraightenChange: (Float) -> Unit,
    onCommitDrag: () -> Unit,
    onReset: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHeader("Orientation & Mirror")
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilledTonalButton(
                onClick = onRotateLeft,
                modifier = Modifier
                    .weight(1f)
                    .testTag("editor_rotate_left_button"),
            ) {
                Icon(Icons.AutoMirrored.Filled.RotateLeft, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("90° L")
            }
            FilledTonalButton(
                onClick = onRotateRight,
                modifier = Modifier
                    .weight(1f)
                    .testTag("editor_rotate_right_button"),
            ) {
                Icon(Icons.AutoMirrored.Filled.RotateRight, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("90° R")
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(
                onClick = onFlipHorizontal,
                modifier = Modifier
                    .weight(1f)
                    .testTag("editor_flip_h_button"),
            ) {
                Icon(Icons.Filled.Flip, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (transform.flipHorizontal) "Flip H ✓" else "Flip H")
            }
            OutlinedButton(
                onClick = onFlipVertical,
                modifier = Modifier
                    .weight(1f)
                    .testTag("editor_flip_v_button"),
            ) {
                Icon(Icons.Filled.Flip, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (transform.flipVertical) "Flip V ✓" else "Flip V")
            }
        }

        var dragging by remember { mutableStateOf(false) }
        Column {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("Straighten Angle", style = MaterialTheme.typography.labelMedium)
                Text(
                    text = String.format("%.1f°", transform.straightenDegrees),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Slider(
                value = transform.straightenDegrees,
                onValueChange = {
                    if (!dragging) {
                        dragging = true
                        onBeginDrag()
                    }
                    onStraightenChange(it)
                },
                onValueChangeFinished = {
                    dragging = false
                    onCommitDrag()
                },
                valueRange = -45f..45f,
            )
        }

        OutlinedButton(
            onClick = onReset,
            enabled = !transform.isDefault,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(Icons.Filled.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text("Reset Transform")
        }
    }
}

@Composable
internal fun SectionHeader(title: String) {
    Text(
        text = title.uppercase(),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 4.dp),
    )
}
