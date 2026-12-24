package com.example.ui.tutorials

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.capture.FreeZoneManager
import com.example.capture.SafeZoneStatus
import com.example.ui.theme.StatusSuccess
import com.example.ui.theme.StatusWarning
import kotlin.math.roundToInt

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
    onPrevSlide: (() -> Unit)? = null,
    onNextSlide: (() -> Unit)? = null,
    canPrevSlide: Boolean = false,
    canNextSlide: Boolean = false,
    canUndo: Boolean = false,
    canRedo: Boolean = false,
    onUndo: (() -> Unit)? = null,
    onRedo: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val isBusy = isDetecting || isCroppingBorders
    val overlapping = remember(zones) { FreeZoneManager.overlappingIndices(zones) }
    val clampedIndex = if (zones.isEmpty()) 0 else selectedZoneIndex.coerceIn(0, zones.lastIndex)
    val selectedZone = zones.getOrNull(clampedIndex)

    val containerColor = if (darkSurface) {
        Color.Transparent
    } else {
        MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.24f)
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
    val compactBtnPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)

    val contentModifier = if (compact) {
        Modifier
            .fillMaxWidth()
            .heightIn(max = 220.dp)
            .verticalScroll(rememberScrollState())
    } else {
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 6.dp)
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = containerColor,
        border = containerBorder,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = contentModifier,
            verticalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 4.dp),
        ) {
            // Row 1: Compact status summary + optional slide nav + Done button
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = when {
                        zones.size >= FreeZoneManager.MAX_MANUAL_ZONES ->
                            stringResource(R.string.free_zone_compact_max, zones.size)
                        zones.isNotEmpty() ->
                            stringResource(
                                R.string.free_zone_compact_active,
                                zones.size,
                                if (zones.size == 1) "" else "s",
                            )
                        safeZoneStatus == SafeZoneStatus.CROWDED ->
                            "Crowded — add or drag a zone"
                        else ->
                            stringResource(R.string.free_zone_compact_empty)
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                val badge = when (safeZoneStatus) {
                    SafeZoneStatus.AUTO -> "AUTO" to StatusSuccess
                    SafeZoneStatus.MANUAL -> "MAN" to MaterialTheme.colorScheme.secondary
                    SafeZoneStatus.CROWDED -> "FULL" to StatusWarning
                    else -> null
                }
                if (badge != null) {
                    Surface(
                        shape = RoundedCornerShape(5.dp),
                        color = badge.second.copy(alpha = if (darkSurface) 0.28f else 0.18f),
                    ) {
                        Text(
                            text = badge.first,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = badge.second,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                        )
                    }
                }
                if (onUndo != null && onRedo != null) {
                    IconButton(
                        onClick = onUndo,
                        enabled = canUndo && !isBusy,
                        modifier = Modifier.testTag("free_zone_undo_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Undo,
                            contentDescription = stringResource(R.string.free_zone_undo_cd),
                            tint = if (canUndo && !isBusy) textPrimary else textPrimary.copy(alpha = 0.30f),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    IconButton(
                        onClick = onRedo,
                        enabled = canRedo && !isBusy,
                        modifier = Modifier.testTag("free_zone_redo_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Redo,
                            contentDescription = stringResource(R.string.free_zone_redo_cd),
                            tint = if (canRedo && !isBusy) textPrimary else textPrimary.copy(alpha = 0.30f),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                if (onPrevSlide != null && onNextSlide != null) {
                    IconButton(
                        onClick = onPrevSlide,
                        enabled = canPrevSlide && !isBusy,
                        modifier = Modifier.testTag("free_zone_prev_slide_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.free_zone_prev_slide_cd),
                            tint = if (canPrevSlide && !isBusy) textPrimary else textPrimary.copy(alpha = 0.32f),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    IconButton(
                        onClick = onNextSlide,
                        enabled = canNextSlide && !isBusy,
                        modifier = Modifier.testTag("free_zone_next_slide_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                            contentDescription = stringResource(R.string.free_zone_next_slide_cd),
                            tint = if (canNextSlide && !isBusy) textPrimary else textPrimary.copy(alpha = 0.32f),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                if (onDone != null) {
                    FilledTonalButton(
                        onClick = onDone,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier.testTag("free_zone_done_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Check,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.free_zone_done),
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
            }

            // Overlap warning banner (compact single row)
            if (overlapping.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = if (darkSurface) 0.90f else 0.72f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.55f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Warning,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = stringResource(R.string.free_zone_overlap_warning),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedButton(
                            onClick = onFixOverlaps,
                            enabled = !isBusy,
                            contentPadding = compactBtnPadding,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = MaterialTheme.colorScheme.error,
                            ),
                            modifier = Modifier.testTag("free_zone_fix_overlaps_button"),
                        ) {
                            Text(
                                text = stringResource(R.string.free_zone_fix_overlaps),
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                    }
                }
            }

            // Row 2: Single-line horizontally scrollable zone chips + inline selected zone scale/remove
            if (zones.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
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
                                        text = "#${idx + 1}·$areaPct%",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                        maxLines = 1,
                                    )
                                },
                                modifier = Modifier.testTag("free_zone_chip_$idx"),
                            )
                        }
                    }

                    if (selectedZone != null) {
                        IconButton(
                            onClick = { onScaleSelectedZone(0.88f) },
                            enabled = !isBusy,
                            modifier = Modifier.testTag("free_zone_shrink_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Remove,
                                contentDescription = stringResource(R.string.free_zone_shrink_cd, clampedIndex + 1),
                                tint = textPrimary,
                                modifier = Modifier.size(18.dp),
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
                                modifier = Modifier.size(18.dp),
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
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }

                if (selectedZone != null && !compact) {
                    val areaPct = (selectedZone.width * selectedZone.height * 100f).roundToInt().coerceIn(0, 100)
                    Text(
                        text = "#${clampedIndex + 1}: x ${(selectedZone.x * 100).roundToInt()}%, " +
                            "y ${(selectedZone.y * 100).roundToInt()}% • " +
                            "${(selectedZone.width * 100).roundToInt()}% × " +
                            "${(selectedZone.height * 100).roundToInt()}% ($areaPct% area)",
                        style = MaterialTheme.typography.labelSmall,
                        color = textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            // Row 3: Single-line horizontally scrollable compact action strip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(
                    onClick = onAddZone,
                    enabled = !isBusy && zones.size < FreeZoneManager.MAX_MANUAL_ZONES,
                    contentPadding = compactBtnPadding,
                    colors = outlinedColors,
                    border = BorderStroke(1.dp, outlineColor),
                    modifier = Modifier.testTag("free_zone_add_button"),
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(3.dp))
                    Text(
                        text = stringResource(R.string.free_zone_add),
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                    )
                }

                FilledTonalButton(
                    onClick = onDetectAuto,
                    enabled = !isBusy,
                    contentPadding = compactBtnPadding,
                    modifier = Modifier.testTag("tutorial_detect_safe_zone_button"),
                ) {
                    Icon(Icons.Filled.CropFree, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = when {
                            isDetecting -> stringResource(R.string.free_zone_detecting)
                            zones.isNotEmpty() -> stringResource(R.string.free_zone_redetect)
                            else -> stringResource(R.string.free_zone_auto_top3)
                        },
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                    )
                }

                OutlinedButton(
                    onClick = onCropBorders,
                    enabled = !isBusy,
                    contentPadding = compactBtnPadding,
                    colors = outlinedColors,
                    border = BorderStroke(1.dp, outlineColor),
                    modifier = Modifier.testTag("tutorial_crop_borders_step_button"),
                ) {
                    Icon(Icons.Filled.Crop, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(3.dp))
                    Text(
                        text = if (isCroppingBorders) {
                            stringResource(R.string.free_zone_cropping)
                        } else {
                            stringResource(R.string.free_zone_crop_borders)
                        },
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                    )
                }

                OutlinedButton(
                    onClick = onClearAll,
                    enabled = !isBusy && (zones.isNotEmpty() || safeZoneStatus.isNotEmpty()),
                    contentPadding = compactBtnPadding,
                    colors = outlinedColors,
                    border = BorderStroke(1.dp, outlineColor),
                    modifier = Modifier.testTag("tutorial_clear_safe_zone_button"),
                ) {
                    Icon(Icons.Filled.Clear, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(3.dp))
                    Text(
                        text = stringResource(R.string.free_zone_clear_all),
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                    )
                }

                if (selectedZone != null && compact) {
                    val areaPct = (selectedZone.width * selectedZone.height * 100f).roundToInt().coerceIn(0, 100)
                    Text(
                        text = "${(selectedZone.x * 100).roundToInt()},${(selectedZone.y * 100).roundToInt()} · ${(selectedZone.width * 100).roundToInt()}×${(selectedZone.height * 100).roundToInt()} ($areaPct%)",
                        style = MaterialTheme.typography.labelSmall,
                        color = textMuted,
                        maxLines = 1,
                        modifier = Modifier.padding(start = 4.dp),
                    )
                }
            }
        }
    }
}
