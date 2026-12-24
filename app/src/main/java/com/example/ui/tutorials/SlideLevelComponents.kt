package com.example.ui.tutorials

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CropFree
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.capture.SlideLevel
import com.example.ui.theme.StatusSuccess
import com.example.ui.theme.StatusWarning
import kotlin.math.roundToInt

/**
 * Compact badge displaying a slide's 0..100 open-surface level.
 */
@Composable
internal fun SlideLevelBadge(
    level: Int,
    darkBackdrop: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val clamped = SlideLevel.clamp(level)
    val bgColor: Color
    val fgColor: Color
    when {
        darkBackdrop -> {
            bgColor = Color.Black.copy(alpha = 0.78f)
            fgColor = when {
                clamped >= 50 -> StatusSuccess
                clamped >= 25 -> Color(0xFF90CAF9)
                else -> Color.White.copy(alpha = 0.9f)
            }
        }
        clamped >= 50 -> {
            bgColor = StatusSuccess.copy(alpha = 0.16f)
            fgColor = StatusSuccess
        }
        clamped >= 25 -> {
            bgColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.75f)
            fgColor = MaterialTheme.colorScheme.onSecondaryContainer
        }
        clamped == 0 -> {
            bgColor = StatusWarning.copy(alpha = 0.16f)
            fgColor = StatusWarning
        }
        else -> {
            bgColor = MaterialTheme.colorScheme.surfaceVariant
            fgColor = MaterialTheme.colorScheme.onSurfaceVariant
        }
    }
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = bgColor,
        modifier = modifier.semantics {
            contentDescription = "Slide level $clamped out of 100"
        },
    ) {
        Text(
            text = "L$clamped",
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = fgColor,
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
        )
    }
}

/**
 * Reusable Step Editor card for manually adjusting a slide's 0..100 level.
 * Keeps slider drag state local and persists only on release or preset tap
 * to avoid flooding SQLite writes while scrubbing.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StepLevelEditorPanel(
    level: Int,
    safeZoneAreaPct: Int?,
    onLevelCommit: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val clampedLevel = SlideLevel.clamp(level)
    var sliderValue by remember(clampedLevel) { mutableFloatStateOf(clampedLevel.toFloat()) }
    val displayLevel = sliderValue.roundToInt().coerceIn(SlideLevel.MIN, SlideLevel.MAX)

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier
            .fillMaxWidth()
            .testTag("tutorial_step_level_panel"),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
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
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Tune,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "Slide Level (Open Surface)",
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
                SlideLevelBadge(
                    level = displayLevel,
                    modifier = Modifier.testTag("tutorial_step_level_value_badge"),
                )
            }

            Text(
                text = if (safeZoneAreaPct != null) {
                    "Auto text-free zone: $safeZoneAreaPct% of image area • Current: $displayLevel / 100"
                } else {
                    "Score from 0 (crowded / unscanned) to 100 (fully open) • Current: $displayLevel / 100"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Slider(
                value = sliderValue,
                onValueChange = { sliderValue = it },
                onValueChangeFinished = {
                    val committed = sliderValue.roundToInt().coerceIn(SlideLevel.MIN, SlideLevel.MAX)
                    if (committed != clampedLevel) {
                        onLevelCommit(committed)
                    }
                },
                valueRange = 0f..100f,
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { contentDescription = "Slide level slider, $displayLevel out of 100" }
                    .testTag("tutorial_step_level_slider"),
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                listOf(0, 25, 50, 75, 100).forEach { preset ->
                    FilterChip(
                        selected = displayLevel == preset,
                        onClick = {
                            sliderValue = preset.toFloat()
                            onLevelCommit(preset)
                        },
                        label = { Text("$preset") },
                        modifier = Modifier.testTag("tutorial_step_level_preset_$preset"),
                    )
                }
                if (safeZoneAreaPct != null && safeZoneAreaPct != displayLevel) {
                    OutlinedButton(
                        onClick = {
                            sliderValue = safeZoneAreaPct.toFloat()
                            onLevelCommit(safeZoneAreaPct)
                        },
                        modifier = Modifier.testTag("tutorial_step_level_match_zone_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CropFree,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("Match Zone ($safeZoneAreaPct%)")
                    }
                }
            }
        }
    }
}

/**
 * Reusable dual-thumb 0..100 range filter panel used in Filmstrip,
 * Slideshow Overview Grid (darkSurface = true), and Export Options Dialog.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SlideLevelRangeFilterPanel(
    minLevel: Int,
    maxLevel: Int,
    matchedCount: Int,
    totalCount: Int,
    onRangeChange: (Int, Int) -> Unit,
    modifier: Modifier = Modifier,
    darkSurface: Boolean = false,
    title: String = "Level Range Filter",
    tagPrefix: String = "level_filter",
    extraFooter: (@Composable () -> Unit)? = null,
) {
    val (normMin, normMax) = SlideLevel.normalizeRange(minLevel, maxLevel)
    var localRange by remember(normMin, normMax) {
        mutableStateOf(normMin.toFloat()..normMax.toFloat())
    }
    val curMin = localRange.start.roundToInt().coerceIn(SlideLevel.MIN, SlideLevel.MAX)
    val curMax = localRange.endInclusive.roundToInt().coerceIn(curMin, SlideLevel.MAX)
    val isActive = SlideLevel.isRangeActive(curMin, curMax)

    val containerColor = if (darkSurface) {
        Color(0xFF151E28)
    } else {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
    }
    val borderColor = if (darkSurface) {
        Color.White.copy(alpha = 0.16f)
    } else {
        MaterialTheme.colorScheme.outlineVariant
    }
    val titleColor = if (darkSurface) Color.White else MaterialTheme.colorScheme.onSurface
    val metaColor = if (darkSurface) Color.White.copy(alpha = 0.72f) else MaterialTheme.colorScheme.onSurfaceVariant

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        modifier = modifier
            .fillMaxWidth()
            .testTag("${tagPrefix}_panel"),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "$title: ${SlideLevel.formatRangeLabel(curMin, curMax)}",
                        style = MaterialTheme.typography.labelLarge,
                        color = titleColor,
                    )
                    Text(
                        text = "$matchedCount of $totalCount slide(s) match",
                        style = MaterialTheme.typography.labelSmall,
                        color = metaColor,
                    )
                }
                if (isActive) {
                    TextButton(
                        onClick = {
                            localRange = 0f..100f
                            onRangeChange(SlideLevel.MIN, SlideLevel.MAX)
                        },
                        modifier = Modifier.testTag("${tagPrefix}_reset_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.RestartAlt,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("Reset", color = MaterialTheme.colorScheme.primary)
                    }
                }
            }

            RangeSlider(
                value = localRange,
                onValueChange = { updated ->
                    localRange = updated.start.coerceIn(0f, 100f)..updated.endInclusive.coerceIn(0f, 100f)
                },
                onValueChangeFinished = {
                    val lo = localRange.start.roundToInt().coerceIn(SlideLevel.MIN, SlideLevel.MAX)
                    val hi = localRange.endInclusive.roundToInt().coerceIn(lo, SlideLevel.MAX)
                    onRangeChange(lo, hi)
                },
                valueRange = 0f..100f,
                colors = if (darkSurface) {
                    SliderDefaults.colors(
                        thumbColor = MaterialTheme.colorScheme.primary,
                        activeTrackColor = MaterialTheme.colorScheme.primary,
                        inactiveTrackColor = Color.White.copy(alpha = 0.24f),
                    )
                } else {
                    SliderDefaults.colors()
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { contentDescription = "Level range filter from $curMin to $curMax" }
                    .testTag("${tagPrefix}_range_slider"),
            )

            val presets = listOf(
                Triple("All", 0, 100),
                Triple("Crowded (0)", 0, 0),
                Triple("Open (25+)", 25, 100),
                Triple("Spacious (50+)", 50, 100),
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                presets.forEach { (label, pMin, pMax) ->
                    val selected = curMin == pMin && curMax == pMax
                    FilterChip(
                        selected = selected,
                        onClick = {
                            localRange = pMin.toFloat()..pMax.toFloat()
                            onRangeChange(pMin, pMax)
                        },
                        label = { Text(label) },
                        colors = if (darkSurface) {
                            FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f),
                                selectedLabelColor = MaterialTheme.colorScheme.primary,
                                labelColor = Color.White.copy(alpha = 0.85f),
                            )
                        } else {
                            FilterChipDefaults.filterChipColors()
                        },
                        border = if (darkSurface) {
                            FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = selected,
                                borderColor = Color.White.copy(alpha = 0.25f),
                                selectedBorderColor = MaterialTheme.colorScheme.primary,
                            )
                        } else {
                            FilterChipDefaults.filterChipBorder(enabled = true, selected = selected)
                        },
                        modifier = Modifier.testTag("${tagPrefix}_preset_${pMin}_$pMax"),
                    )
                }
            }

            if (extraFooter != null) {
                extraFooter()
            }
        }
    }
}
