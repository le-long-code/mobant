package com.example.ui.tutorials

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CropFree
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PersonSearch
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.capture.RedactionStyle
import com.example.capture.SubjectCutoutConfig
import com.example.capture.SubjectCutoutRecord
import com.example.data.local.TutorialStepEntity
import com.example.ui.viewmodel.SlideReviewLayersState
import java.io.File

internal enum class SlideSheetDetent {
    PEEK,
    HALF,
    EXPANDED,
}

internal enum class SlideSheetTab {
    FREE_ZONES,
    SPOTLIGHT,
    CUTOUTS,
    DETAILS,
    OCR,
}

/**
 * Google Maps-inspired expandable bottom inspector sheet for the slide review map.
 * Supports PEEK, HALF (tool editing while viewing map), and EXPANDED (full details/OCR).
 */
@Composable
internal fun SlideMapBottomSheet(
    maxContainerHeight: Dp,
    detent: SlideSheetDetent,
    onDetentChange: (SlideSheetDetent) -> Unit,
    activeTab: SlideSheetTab,
    onSelectTab: (SlideSheetTab) -> Unit,
    step: TutorialStepEntity,
    layersState: SlideReviewLayersState,
    titleDraft: String,
    onTitleDraftChange: (String) -> Unit,
    instructionDraft: String,
    onInstructionDraftChange: (String) -> Unit,
    includedDraft: Boolean,
    onIncludedDraftChange: (Boolean) -> Unit,
    hasUnsavedChanges: Boolean,
    levelDraft: Int,
    safeZoneAreaPct: Int?,
    onLevelCommit: (Int) -> Unit,
    outlineLevelDraft: Int,
    isDividerDraft: Boolean,
    descendantCount: Int,
    onOutlineLevelChange: (Int) -> Unit,
    onIsDividerChange: (Boolean) -> Unit,
    onShiftBranch: ((Int) -> Unit)?,
    spatialDxDraft: Int = 0,
    spatialDyDraft: Int = 0,
    spatialDzDraft: Int = 0,
    onSpatialPreviewChange: (Int, Int, Int) -> Unit = { _, _, _ -> },
    onSpatialCommit: (Int, Int, Int) -> Unit = { _, _, _ -> },
    onOpenIn3D: (() -> Unit)? = null,
    onSaveStep: () -> Unit,
    // Free Zones props
    freeZones: List<NormalizedFocusRect>,
    selectedZoneIndex: Int,
    isDetectingSafeZones: Boolean,
    isCroppingBorders: Boolean,
    onSelectZone: (Int) -> Unit,
    onAddZone: () -> Unit,
    onRemoveSelectedZone: () -> Unit,
    onScaleSelectedZone: (Float) -> Unit,
    onFixOverlaps: () -> Unit,
    onDetectSafeZonesAuto: () -> Unit,
    onCropBorders: () -> Unit,
    onClearAllZones: () -> Unit,
    canUndoZone: Boolean,
    canRedoZone: Boolean,
    onUndoZone: () -> Unit,
    onRedoZone: () -> Unit,
    // Spotlight props
    focusRect: NormalizedFocusRect?,
    onAddSpotlight: () -> Unit,
    onAutoFocus: () -> Unit,
    onToggleDimmedBackdrop: () -> Unit,
    onClearFocus: () -> Unit,
    // Cutouts props
    cutouts: List<SubjectCutoutRecord>,
    selectedCutoutId: String?,
    cutoutConfig: SubjectCutoutConfig,
    isDetectingCutouts: Boolean,
    cutoutProgressText: String,
    totalDeckCutouts: Int,
    rejectedCutouts: List<com.example.capture.RejectedCutoutCandidate> = emptyList(),
    hasCachedCutoutMasks: Boolean = false,
    canUndoCutout: Boolean = false,
    canRedoCutout: Boolean = false,
    showRejectedCutouts: Boolean = false,
    cutoutSoloMode: Boolean = false,
    cutoutBrushMode: CutoutBrushMode = CutoutBrushMode.NONE,
    cutoutBrushSize: CutoutBrushSize = CutoutBrushSize.MEDIUM,
    resolveFile: (String) -> File?,
    onSelectCutout: (String) -> Unit,
    onCutoutConfigChange: (SubjectCutoutConfig) -> Unit,
    onDetectCutouts: (forceRerunMlKit: Boolean) -> Unit,
    onRestoreRejectedCutout: (Int) -> Unit = {},
    onToggleShowRejectedCutouts: () -> Unit = {},
    onToggleCutoutSoloMode: () -> Unit = {},
    onCutoutBrushModeChange: (CutoutBrushMode) -> Unit = {},
    onCutoutBrushSizeChange: (CutoutBrushSize) -> Unit = {},
    onRenameCutout: (String, String) -> Unit = { _, _ -> },
    onPromoteCutoutToSpotlight: (SubjectCutoutRecord) -> Unit = {},
    onExcludeCutoutFromFreeZones: (SubjectCutoutRecord) -> Unit = {},
    onUndoCutout: () -> Unit = {},
    onRedoCutout: () -> Unit = {},
    onRemoveCutout: (String) -> Unit,
    onClearAllCutouts: () -> Unit,
    onQuickExportCutoutsZip: () -> Unit,
    // OCR props
    redactionStyle: RedactionStyle,
    onRedactionStyleChange: (RedactionStyle) -> Unit,
    onScanOcr: () -> Unit,
    onUseSuggestedTitle: (String) -> Unit,
    onCopyOcrText: (String) -> Unit,
    onRedactPii: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val peekHeight = 112.dp.coerceAtMost(maxContainerHeight)
    val halfHeight = (maxContainerHeight * 0.44f).coerceIn(220.dp, 380.dp).coerceAtMost(maxContainerHeight)
    val expandedHeight = (maxContainerHeight * 0.80f).coerceAtLeast(halfHeight).coerceAtMost(maxContainerHeight)

    val targetHeight = when (detent) {
        SlideSheetDetent.PEEK -> peekHeight
        SlideSheetDetent.HALF -> halfHeight
        SlideSheetDetent.EXPANDED -> expandedHeight
    }

    val animatedHeight by animateDpAsState(
        targetValue = targetHeight,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "slide_map_sheet_height",
    )

    var cumulativeDrag by remember { mutableFloatStateOf(0f) }

    Surface(
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.98f),
        tonalElevation = 6.dp,
        shadowElevation = 12.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
        modifier = modifier
            .fillMaxWidth()
            .height(animatedHeight)
            .testTag("slide_map_bottom_sheet"),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Drag Handle + Compact Header
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .pointerInput(detent) {
                        detectVerticalDragGestures(
                            onDragStart = { cumulativeDrag = 0f },
                            onVerticalDrag = { change, dragAmount ->
                                change.consume()
                                cumulativeDrag += dragAmount
                            },
                            onDragEnd = {
                                val next = when {
                                    cumulativeDrag < -60f -> when (detent) {
                                        SlideSheetDetent.PEEK -> SlideSheetDetent.HALF
                                        SlideSheetDetent.HALF -> SlideSheetDetent.EXPANDED
                                        SlideSheetDetent.EXPANDED -> SlideSheetDetent.EXPANDED
                                    }
                                    cumulativeDrag > 60f -> when (detent) {
                                        SlideSheetDetent.EXPANDED -> SlideSheetDetent.HALF
                                        SlideSheetDetent.HALF -> SlideSheetDetent.PEEK
                                        SlideSheetDetent.PEEK -> SlideSheetDetent.PEEK
                                    }
                                    else -> detent
                                }
                                onDetentChange(next)
                                cumulativeDrag = 0f
                            },
                            onDragCancel = { cumulativeDrag = 0f },
                        )
                    },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // Visual drag pill (inside comfortable tap area)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .clickable {
                            onDetentChange(
                                when (detent) {
                                    SlideSheetDetent.PEEK -> SlideSheetDetent.HALF
                                    SlideSheetDetent.HALF -> SlideSheetDetent.EXPANDED
                                    SlideSheetDetent.EXPANDED -> SlideSheetDetent.PEEK
                                },
                            )
                        }
                        .padding(top = 8.dp, bottom = 2.dp)
                        .testTag("slide_map_sheet_handle"),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .width(38.dp)
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.40f)),
                    )
                }

                // Compact title + badges + quick save/expand row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = titleDraft.ifBlank { "Slide ${step.orderIndex + 1}" },
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    SlideOutlineBadge(outlineLevel = outlineLevelDraft, isDivider = isDividerDraft)
                    SlideLevelBadge(level = levelDraft)
                    if (hasUnsavedChanges) {
                        FilledTonalButton(
                            onClick = onSaveStep,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier.testTag("slide_map_quick_save_button"),
                        ) {
                            Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = stringResource(R.string.slide_map_save_short),
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            )
                        }
                    }
                    IconButton(
                        onClick = {
                            onDetentChange(
                                if (detent == SlideSheetDetent.PEEK) SlideSheetDetent.HALF else SlideSheetDetent.PEEK,
                            )
                        },
                        modifier = Modifier.testTag("slide_map_sheet_expand_button"),
                    ) {
                        Icon(
                            imageVector = if (detent == SlideSheetDetent.EXPANDED) {
                                Icons.Filled.ExpandMore
                            } else {
                                Icons.Filled.ExpandLess
                            },
                            contentDescription = stringResource(R.string.slide_map_sheet_handle_cd),
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }

            // Quick Layer & Inspector Tabs (single-line scrollable strip)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SheetTabChip(
                    label = if (freeZones.isNotEmpty()) "Free Zones (${freeZones.size})" else "Free Zones",
                    selected = activeTab == SlideSheetTab.FREE_ZONES,
                    layerDotColor = if (layersState.showFreeZones) MaterialTheme.colorScheme.secondary else null,
                    icon = Icons.Filled.CropFree,
                    onClick = {
                        onSelectTab(SlideSheetTab.FREE_ZONES)
                        if (detent == SlideSheetDetent.PEEK) onDetentChange(SlideSheetDetent.HALF)
                    },
                    modifier = Modifier.testTag("tutorial_layer_safe_zone_chip"),
                )
                SheetTabChip(
                    label = if (focusRect != null) "Spotlight (1)" else "Spotlight",
                    selected = activeTab == SlideSheetTab.SPOTLIGHT,
                    layerDotColor = if (layersState.showSpotlight) MaterialTheme.colorScheme.primary else null,
                    icon = Icons.Filled.CenterFocusStrong,
                    onClick = {
                        onSelectTab(SlideSheetTab.SPOTLIGHT)
                        if (detent == SlideSheetDetent.PEEK) onDetentChange(SlideSheetDetent.HALF)
                    },
                    modifier = Modifier.testTag("tutorial_layer_spotlight_chip"),
                )
                SheetTabChip(
                    label = if (cutouts.isNotEmpty()) "Cutouts (${cutouts.size})" else "Cutouts",
                    selected = activeTab == SlideSheetTab.CUTOUTS,
                    layerDotColor = if (layersState.showCutouts) MaterialTheme.colorScheme.tertiary else null,
                    icon = Icons.Filled.PersonSearch,
                    onClick = {
                        onSelectTab(SlideSheetTab.CUTOUTS)
                        if (detent == SlideSheetDetent.PEEK) onDetentChange(SlideSheetDetent.HALF)
                    },
                    modifier = Modifier.testTag("tutorial_layer_cutouts_chip"),
                )
                SheetTabChip(
                    label = stringResource(R.string.slide_map_tab_info),
                    selected = activeTab == SlideSheetTab.DETAILS,
                    layerDotColor = if (hasUnsavedChanges) MaterialTheme.colorScheme.primary else null,
                    icon = Icons.Filled.Info,
                    onClick = {
                        onSelectTab(SlideSheetTab.DETAILS)
                        if (detent == SlideSheetDetent.PEEK) onDetentChange(SlideSheetDetent.HALF)
                    },
                    modifier = Modifier.testTag("slide_map_tab_details_chip"),
                )
                SheetTabChip(
                    label = stringResource(R.string.slide_map_tab_ocr),
                    selected = activeTab == SlideSheetTab.OCR,
                    layerDotColor = if (step.ocrStatus == "DONE") MaterialTheme.colorScheme.primary else null,
                    icon = Icons.Filled.DocumentScanner,
                    onClick = {
                        onSelectTab(SlideSheetTab.OCR)
                        if (detent == SlideSheetDetent.PEEK) onDetentChange(SlideSheetDetent.HALF)
                    },
                    modifier = Modifier.testTag("slide_map_tab_ocr_chip"),
                )
            }

            if (detent != SlideSheetDetent.PEEK) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    when (activeTab) {
                        SlideSheetTab.FREE_ZONES -> {
                            FreeZoneManagerPanel(
                                zones = freeZones,
                                selectedZoneIndex = selectedZoneIndex,
                                safeZoneStatus = step.safeZoneStatus,
                                isDetecting = isDetectingSafeZones,
                                isCroppingBorders = isCroppingBorders,
                                onSelectZone = onSelectZone,
                                onAddZone = onAddZone,
                                onRemoveSelectedZone = onRemoveSelectedZone,
                                onScaleSelectedZone = onScaleSelectedZone,
                                onFixOverlaps = onFixOverlaps,
                                onDetectAuto = onDetectSafeZonesAuto,
                                onCropBorders = onCropBorders,
                                onClearAll = onClearAllZones,
                                canUndo = canUndoZone,
                                canRedo = canRedoZone,
                                onUndo = onUndoZone,
                                onRedo = onRedoZone,
                            )
                        }
                        SlideSheetTab.SPOTLIGHT -> {
                            SpotlightControlsPanel(
                                focusRect = focusRect,
                                dimmedBackdropPreview = layersState.dimSpotlightBackdrop,
                                canAutoFocus = step.orderIndex > 0,
                                onAddSpotlight = onAddSpotlight,
                                onAutoFocus = onAutoFocus,
                                onToggleDimmedBackdrop = onToggleDimmedBackdrop,
                                onClearFocus = onClearFocus,
                            )
                        }
                        SlideSheetTab.CUTOUTS -> {
                            SubjectCutoutsPanel(
                                cutouts = cutouts,
                                selectedCutoutId = selectedCutoutId,
                                cutoutStatus = step.subjectCutoutStatus,
                                config = cutoutConfig,
                                isDetecting = isDetectingCutouts,
                                progressText = cutoutProgressText,
                                totalDeckCutouts = totalDeckCutouts,
                                rejectedCandidates = rejectedCutouts,
                                hasCachedMasks = hasCachedCutoutMasks,
                                canUndo = canUndoCutout,
                                canRedo = canRedoCutout,
                                showRejectedGhosts = showRejectedCutouts,
                                soloMode = cutoutSoloMode,
                                brushMode = cutoutBrushMode,
                                brushSize = cutoutBrushSize,
                                resolveFile = resolveFile,
                                onSelectCutout = onSelectCutout,
                                onConfigChange = onCutoutConfigChange,
                                onDetectCurrentSlide = onDetectCutouts,
                                onRestoreRejected = onRestoreRejectedCutout,
                                onToggleShowRejected = onToggleShowRejectedCutouts,
                                onToggleSoloMode = onToggleCutoutSoloMode,
                                onBrushModeChange = onCutoutBrushModeChange,
                                onBrushSizeChange = onCutoutBrushSizeChange,
                                onRenameCutout = onRenameCutout,
                                onPromoteToSpotlight = onPromoteCutoutToSpotlight,
                                onExcludeFromFreeZones = onExcludeCutoutFromFreeZones,
                                onUndo = onUndoCutout,
                                onRedo = onRedoCutout,
                                onRemoveCutout = onRemoveCutout,
                                onClearAllCutouts = onClearAllCutouts,
                                onQuickExportZip = onQuickExportCutoutsZip,
                            )
                        }
                        SlideSheetTab.DETAILS -> {
                            OutlinedTextField(
                                value = titleDraft,
                                onValueChange = onTitleDraftChange,
                                label = { Text("Step Headline") },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("tutorial_step_title_input"),
                            )

                            OutlinedTextField(
                                value = instructionDraft,
                                onValueChange = onInstructionDraftChange,
                                label = { Text("Action Instruction") },
                                placeholder = { Text("Describe the tap, input, or action the user should take...") },
                                minLines = 3,
                                maxLines = 6,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("tutorial_step_instruction_input"),
                            )

                            StepLevelEditorPanel(
                                level = levelDraft,
                                safeZoneAreaPct = safeZoneAreaPct,
                                onLevelCommit = onLevelCommit,
                            )

                            StepOutlineEditorPanel(
                                outlineLevel = outlineLevelDraft,
                                isDivider = isDividerDraft,
                                descendantCount = descendantCount,
                                onOutlineLevelChange = onOutlineLevelChange,
                                onIsDividerChange = onIsDividerChange,
                                onShiftBranch = onShiftBranch,
                            )

                            StepSpatialEditorPanel(
                                dx = spatialDxDraft,
                                dy = spatialDyDraft,
                                dz = spatialDzDraft,
                                onPreviewChange = onSpatialPreviewChange,
                                onCommit = onSpatialCommit,
                                onOpenIn3D = onOpenIn3D,
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Include in Slideshow", style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        "Toggle off to keep this frame as reference without showing it in exports.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Switch(
                                    checked = includedDraft,
                                    onCheckedChange = onIncludedDraftChange,
                                    modifier = Modifier.testTag("tutorial_step_include_switch"),
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End,
                            ) {
                                Button(
                                    onClick = onSaveStep,
                                    modifier = Modifier.testTag("tutorial_save_step_button"),
                                ) {
                                    Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text("Save Step")
                                }
                            }
                        }
                        SlideSheetTab.OCR -> {
                            StepOcrPrivacyPanel(
                                step = step,
                                redactionStyle = redactionStyle,
                                onRedactionStyleChange = onRedactionStyleChange,
                                onScanOcr = onScanOcr,
                                onUseSuggestedTitle = onUseSuggestedTitle,
                                onCopyOcrText = onCopyOcrText,
                                onRedactPii = onRedactPii,
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                }
            }
        }
    }
}

@Composable
private fun SheetTabChip(
    label: String,
    selected: Boolean,
    layerDotColor: Color?,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                if (layerDotColor != null) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(layerDotColor),
                    )
                }
                Text(label, maxLines = 1)
            }
        },
        leadingIcon = {
            Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp))
        },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ),
        modifier = modifier,
    )
}
