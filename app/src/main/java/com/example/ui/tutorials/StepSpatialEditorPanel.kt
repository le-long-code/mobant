package com.example.ui.tutorials

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.capture.SlideSpatial
import kotlin.math.roundToInt

/**
 * Reusable 3D spatial offset editor (`dx`, `dy`, `dz` within `-100..100`).
 * Used in both the Step Editor Details tab and the tablet 3D Inspector rail.
 */
@Composable
fun StepSpatialEditorPanel(
    dx: Int,
    dy: Int,
    dz: Int,
    onPreviewChange: (dx: Int, dy: Int, dz: Int) -> Unit,
    onCommit: (dx: Int, dy: Int, dz: Int) -> Unit,
    onOpenIn3D: (() -> Unit)? = null,
    defaultExpanded: Boolean = false,
    darkSurface: Boolean = false,
    showHeaderToggle: Boolean = true,
    modifier: Modifier = Modifier,
) {
    var expanded by rememberSaveable(showHeaderToggle, defaultExpanded) {
        mutableStateOf(if (showHeaderToggle) defaultExpanded else true)
    }
    val cdx = SlideSpatial.clamp(dx)
    val cdy = SlideSpatial.clamp(dy)
    val cdz = SlideSpatial.clamp(dz)
    val isZero = SlideSpatial.isDefault(cdx, cdy, cdz)

    val containerColor = if (darkSurface) {
        MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.90f)
    } else {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
    }
    val borderColor = if (isZero) {
        if (darkSurface) Color.White.copy(alpha = 0.14f) else MaterialTheme.colorScheme.outlineVariant
    } else {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
    }
    val primaryTextColor = if (darkSurface) Color.White else MaterialTheme.colorScheme.onSurface
    val mutedTextColor = if (darkSurface) Color.White.copy(alpha = 0.68f) else MaterialTheme.colorScheme.onSurfaceVariant

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        modifier = modifier
            .fillMaxWidth()
            .testTag("step_spatial_editor_panel"),
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (showHeaderToggle) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { expanded = !expanded }
                        .padding(horizontal = 4.dp, vertical = 6.dp)
                        .testTag("step_spatial_header_toggle"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.ViewInAr,
                        contentDescription = null,
                        tint = if (isZero) mutedTextColor else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.slide_3d_panel_title),
                            style = MaterialTheme.typography.titleSmall,
                            color = primaryTextColor,
                        )
                        Text(
                            text = stringResource(R.string.slide_3d_panel_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = mutedTextColor,
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = if (isZero) {
                            mutedTextColor.copy(alpha = 0.14f)
                        } else {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
                        },
                    ) {
                        Text(
                            text = SlideSpatial.formatTuple(cdx, cdy, cdz),
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = if (isZero) mutedTextColor else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                        )
                    }
                    Icon(
                        imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                        contentDescription = null,
                        tint = mutedTextColor,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            AnimatedVisibility(visible = expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    SpatialAxisSliderRow(
                        label = stringResource(R.string.slide_3d_axis_dx),
                        axisTag = "dx",
                        value = cdx,
                        accentColor = MaterialTheme.colorScheme.primary,
                        textColor = primaryTextColor,
                        mutedColor = mutedTextColor,
                        onPreview = { next -> onPreviewChange(next, cdy, cdz) },
                        onCommit = { next -> onCommit(next, cdy, cdz) },
                    )
                    SpatialAxisSliderRow(
                        label = stringResource(R.string.slide_3d_axis_dy),
                        axisTag = "dy",
                        value = cdy,
                        accentColor = MaterialTheme.colorScheme.secondary,
                        textColor = primaryTextColor,
                        mutedColor = mutedTextColor,
                        onPreview = { next -> onPreviewChange(cdx, next, cdz) },
                        onCommit = { next -> onCommit(cdx, next, cdz) },
                    )
                    SpatialAxisSliderRow(
                        label = stringResource(R.string.slide_3d_axis_dz),
                        axisTag = "dz",
                        value = cdz,
                        accentColor = MaterialTheme.colorScheme.tertiary,
                        textColor = primaryTextColor,
                        mutedColor = mutedTextColor,
                        onPreview = { next -> onPreviewChange(cdx, cdy, next) },
                        onCommit = { next -> onCommit(cdx, cdy, next) },
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextButton(
                            onClick = {
                                onPreviewChange(0, 0, 0)
                                onCommit(0, 0, 0)
                            },
                            enabled = !isZero,
                            modifier = Modifier.testTag("step_spatial_zero_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.RestartAlt,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.slide_3d_zero_btn))
                        }

                        if (onOpenIn3D != null) {
                            FilledTonalButton(
                                onClick = onOpenIn3D,
                                modifier = Modifier.testTag("step_spatial_open_3d_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.ViewInAr,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.slide_3d_open_viewer_btn))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SpatialAxisSliderRow(
    label: String,
    axisTag: String,
    value: Int,
    accentColor: Color,
    textColor: Color,
    mutedColor: Color,
    onPreview: (Int) -> Unit,
    onCommit: (Int) -> Unit,
) {
    val formatted = if (value > 0) "+$value" else value.toString()
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                color = textColor,
            )
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = accentColor.copy(alpha = 0.16f),
            ) {
                Text(
                    text = formatted,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = accentColor,
                    modifier = Modifier
                        .padding(horizontal = 8.dp, vertical = 2.dp)
                        .testTag("step_spatial_value_$axisTag"),
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = {
                    val next = SlideSpatial.clamp(value - 1)
                    onPreview(next)
                    onCommit(next)
                },
                enabled = value > SlideSpatial.MIN,
                modifier = Modifier.testTag("step_spatial_dec_$axisTag"),
            ) {
                Icon(
                    imageVector = Icons.Filled.Remove,
                    contentDescription = stringResource(R.string.slide_3d_decrement_cd, axisTag),
                    tint = if (value > SlideSpatial.MIN) accentColor else mutedColor.copy(alpha = 0.4f),
                    modifier = Modifier.size(18.dp),
                )
            }

            Slider(
                value = value.toFloat(),
                onValueChange = { raw ->
                    onPreview(SlideSpatial.clamp(raw.roundToInt()))
                },
                onValueChangeFinished = {
                    onCommit(SlideSpatial.clamp(value))
                },
                valueRange = SlideSpatial.MIN.toFloat()..SlideSpatial.MAX.toFloat(),
                colors = SliderDefaults.colors(
                    thumbColor = accentColor,
                    activeTrackColor = accentColor,
                    inactiveTrackColor = mutedColor.copy(alpha = 0.25f),
                ),
                modifier = Modifier
                    .weight(1f)
                    .testTag("step_spatial_slider_$axisTag"),
            )

            IconButton(
                onClick = {
                    val next = SlideSpatial.clamp(value + 1)
                    onPreview(next)
                    onCommit(next)
                },
                enabled = value < SlideSpatial.MAX,
                modifier = Modifier.testTag("step_spatial_inc_$axisTag"),
            ) {
                Icon(
                    imageVector = Icons.Filled.Add,
                    contentDescription = stringResource(R.string.slide_3d_increment_cd, axisTag),
                    tint = if (value < SlideSpatial.MAX) accentColor else mutedColor.copy(alpha = 0.4f),
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}
