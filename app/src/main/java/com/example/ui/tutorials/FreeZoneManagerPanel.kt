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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.CropFree
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.capture.FreeZoneManager
import com.example.capture.SafeZoneStatus
import com.example.ui.theme.StatusSuccess
import com.example.ui.theme.StatusWarning
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FreeZoneManagerPanel(
    zones: List<NormalizedFocusRect>,
    selectedZoneIndex: Int,
    safeZoneStatus: String,
    isDetecting: Boolean,
    isCroppingBorders: Boolean,
    onSelectZone: (Int) -> Unit,
    onAddZone: () -> Unit,
    onRemoveSelectedZone: () -> Unit,
    onScaleSelectedZone: (Float) -> Unit,
    onFixOverlaps: () -> Unit,
    onDetectAuto: () -> Unit,
    onCropBorders: () -> Unit,
    onClearAll: () -> Unit,
    darkSurface: Boolean = false,
    compact: Boolean = false,
    onDone: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val isBusy = isDetecting || isCroppingBorders
    val overlapping = remember(zones) { FreeZoneManager.overlappingIndices(zones) }
    val clampedIndex = if (zones.isEmpty()) 0 else selectedZoneIndex.coerceIn(0, zones.lastIndex)
    val selectedZone = zones.getOrNull(clampedIndex)

    val containerColor = if (darkSurface) {
        Color.Transparent
    } else {
        MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.28f)
    }
    val containerBorder = if (darkSurface) {
        null
    } else {
        BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.35f))
    }
    val textPrimary = if (darkSurface) Color.White else MaterialTheme.colorScheme.onSurface
    val textMuted = if (darkSurface) {
        Color.White.copy(alpha = 0.78f)
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    val outlineColor = if (darkSurface) {
        Color.White.copy(alpha = 0.30f)
    } else {
        MaterialTheme.colorScheme.outline
    }
    val outlinedColors = ButtonDefaults.outlinedButtonColors(
        contentColor = textPrimary,
        disabledContentColor = textPrimary.copy(alpha = 0.38f),
    )

    val contentModifier = if (compact) {
        Modifier
            .fillMaxWidth()
            .heightIn(max = 260.dp)
            .verticalScroll(rememberScrollState())
    } else {
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 10.dp)
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = containerColor,
        border = containerBorder,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = contentModifier,
            verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 8.dp),
        ) {
            // Header row with summary, status badge, and optional Done button
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = when {
                        zones.size >= FreeZoneManager.MAX_MANUAL_ZONES ->
                            "${zones.size} Free Zones (max ${FreeZoneManager.MAX_MANUAL_ZONES}) • Drag or resize any zone"
                        zones.isNotEmpty() ->
                            "${zones.size} Free Zone${if (zones.size == 1) "" else "s"} • Drag zone or empty space to add"
                        safeZoneStatus == SafeZoneStatus.CROWDED ->
                            "Screen crowded — add or drag a free zone manually"
                        else ->
                            "No free zones yet — tap Auto Top 3, Add Zone, or drag on slide"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = textMuted,
                    modifier = Modifier.weight(1f),
                )
                val badge = when (safeZoneStatus) {
                    SafeZoneStatus.AUTO -> "AUTO" to StatusSuccess
                    SafeZoneStatus.MANUAL -> "MANUAL" to MaterialTheme.colorScheme.secondary
                    SafeZoneStatus.CROWDED -> "FULL" to StatusWarning
                    else -> null
                }
                if (badge != null) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = badge.second.copy(alpha = if (darkSurface) 0.28f else 0.18f),
                    ) {
                        Text(
                            text = badge.first,
                            style = MaterialTheme.typography.labelSmall,
                            color = badge.second,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
                if (onDone != null) {
                    FilledTonalButton(
                        onClick = onDone,
                        modifier = Modifier.testTag("free_zone_done_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Check,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.free_zone_done))
                    }
                }
            }

            // Overlap warning banner
            if (overlapping.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = if (darkSurface) 0.90f else 0.72f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.55f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Warning,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = stringResource(R.string.free_zone_overlap_warning),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedButton(
                            onClick = onFixOverlaps,
                            enabled = !isBusy,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = MaterialTheme.colorScheme.error,
                            ),
                            modifier = Modifier.testTag("free_zone_fix_overlaps_button"),
                        ) {
                            Text(stringResource(R.string.free_zone_fix_overlaps))
                        }
                    }
                }
            }

            // Selectable zone chips
            if (zones.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    zones.forEachIndexed { idx, rect ->
                        val areaPct = (rect.width * rect.height * 100f).roundToInt().coerceIn(0, 100)
                        val isSelected = idx == clampedIndex
                        val isOverlapping = idx in overlapping
                        val chipColors = if (darkSurface) {
                            FilterChipDefaults.filterChipColors(
                                labelColor = Color.White.copy(alpha = 0.90f),
                                selectedContainerColor = if (isOverlapping) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.secondary
                                },
                                selectedLabelColor = if (isOverlapping) {
                                    MaterialTheme.colorScheme.onError
                                } else {
                                    MaterialTheme.colorScheme.onSecondary
                                },
                            )
                        } else {
                            FilterChipDefaults.filterChipColors(
                                selectedContainerColor = if (isOverlapping) {
                                    MaterialTheme.colorScheme.errorContainer
                                } else {
                                    MaterialTheme.colorScheme.secondaryContainer
                                },
                                selectedLabelColor = if (isOverlapping) {
                                    MaterialTheme.colorScheme.onErrorContainer
                                } else {
                                    MaterialTheme.colorScheme.onSecondaryContainer
                                },
                            )
                        }
                        val chipBorder = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = isSelected,
                            borderColor = if (isOverlapping) MaterialTheme.colorScheme.error else outlineColor,
                            selectedBorderColor = if (isOverlapping) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.secondary
                            },
                        )
                        FilterChip(
                            selected = isSelected,
                            onClick = { onSelectZone(idx) },
                            colors = chipColors,
                            border = chipBorder,
                            label = {
                                Text(
                                    text = "#${idx + 1} · $areaPct%",
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                )
                            },
                            modifier = Modifier.testTag("free_zone_chip_$idx"),
                        )
                    }
                }
            }

            // Selected zone inspector + scale/remove controls
            if (selectedZone != null) {
                val areaPct = (selectedZone.width * selectedZone.height * 100f).roundToInt().coerceIn(0, 100)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "#${clampedIndex + 1}: ${(selectedZone.x * 100).roundToInt()}%, " +
                            "${(selectedZone.y * 100).roundToInt()}% • " +
                            "${(selectedZone.width * 100).roundToInt()}% × " +
                            "${(selectedZone.height * 100).roundToInt()}% ($areaPct%)",
                        style = MaterialTheme.typography.labelSmall,
                        color = textMuted,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(
                        onClick = { onScaleSelectedZone(0.88f) },
                        enabled = !isBusy,
                        modifier = Modifier.testTag("free_zone_shrink_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Remove,
                            contentDescription = stringResource(R.string.free_zone_shrink_cd, clampedIndex + 1),
                            tint = textPrimary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    IconButton(
                        onClick = { onScaleSelectedZone(1.14f) },
                        enabled = !isBusy,
                        modifier = Modifier.testTag("free_zone_grow_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Add,
                            contentDescription = stringResource(R.string.free_zone_grow_cd, clampedIndex + 1),
                            tint = textPrimary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    IconButton(
                        onClick = onRemoveSelectedZone,
                        enabled = !isBusy,
                        modifier = Modifier.testTag("free_zone_remove_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.DeleteOutline,
                            contentDescription = stringResource(R.string.free_zone_remove_cd, clampedIndex + 1),
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }

            // Action row
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                OutlinedButton(
                    onClick = onAddZone,
                    enabled = !isBusy && zones.size < FreeZoneManager.MAX_MANUAL_ZONES,
                    colors = outlinedColors,
                    border = BorderStroke(1.dp, outlineColor),
                    modifier = Modifier.testTag("free_zone_add_button"),
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.free_zone_add))
                }

                FilledTonalButton(
                    onClick = onDetectAuto,
                    enabled = !isBusy,
                    modifier = Modifier.testTag("tutorial_detect_safe_zone_button"),
                ) {
                    Icon(Icons.Filled.CropFree, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        when {
                            isDetecting -> stringResource(R.string.free_zone_detecting)
                            zones.isNotEmpty() -> stringResource(R.string.free_zone_redetect)
                            else -> stringResource(R.string.free_zone_auto_top3)
                        },
                    )
                }

                OutlinedButton(
                    onClick = onCropBorders,
                    enabled = !isBusy,
                    colors = outlinedColors,
                    border = BorderStroke(1.dp, outlineColor),
                    modifier = Modifier.testTag("tutorial_crop_borders_step_button"),
                ) {
                    Icon(Icons.Filled.Crop, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(
                        if (isCroppingBorders) {
                            stringResource(R.string.free_zone_cropping)
                        } else {
                            stringResource(R.string.free_zone_crop_borders)
                        },
                    )
                }

                OutlinedButton(
                    onClick = onClearAll,
                    enabled = !isBusy && (zones.isNotEmpty() || safeZoneStatus.isNotEmpty()),
                    colors = outlinedColors,
                    border = BorderStroke(1.dp, outlineColor),
                    modifier = Modifier.testTag("tutorial_clear_safe_zone_button"),
                ) {
                    Icon(Icons.Filled.Clear, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.free_zone_clear_all))
                }
            }
        }
    }
}
