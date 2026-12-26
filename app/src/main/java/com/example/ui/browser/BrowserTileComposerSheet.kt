package com.example.ui.browser

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material.icons.filled.CropRotate
import androidx.compose.material.icons.filled.DashboardCustomize
import androidx.compose.material.icons.filled.Flip
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Rotate90DegreesCw
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.core.designsystem.MobantPillShape
import com.example.core.designsystem.MobantSpacing
import com.example.data.browser.ManualStitchProgress
import com.example.data.browser.ManualTileComposerSession
import com.example.data.browser.ReferenceMatchProgress
import com.example.data.browser.TileFillDirection
import com.example.data.browser.TilePatternPreset
import com.example.data.browser.TileSortMode
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BrowserTileComposerSheet(
    session: ManualTileComposerSession,
    savedPatterns: List<TilePatternPreset>,
    stitchProgress: ManualStitchProgress?,
    matchProgress: ReferenceMatchProgress?,
    onDismiss: () -> Unit,
    onCellTapped: (Int) -> Unit,
    onSetGridSize: (cols: Int, rows: Int) -> Unit,
    onSetSortMode: (TileSortMode) -> Unit,
    onSetFillDirection: (TileFillDirection) -> Unit,
    onToggleFlipH: () -> Unit,
    onToggleFlipV: () -> Unit,
    onToggleReverse: () -> Unit,
    onRotateSelectedCell: () -> Unit,
    onToggleSelectedCellFlipH: () -> Unit,
    onToggleSelectedCellFlipV: () -> Unit,
    onRotateAllTiles: () -> Unit,
    onRotateOutput: () -> Unit,
    onSetTileSize: (widthPx: Int, heightPx: Int) -> Unit,
    onSetGapOrOverlap: (Int) -> Unit,
    onResetOrder: () -> Unit,
    onApplyPattern: (TilePatternPreset) -> Unit,
    onSavePattern: (name: String, hostHint: String, saveExactSlotOrder: Boolean) -> Unit,
    onDeletePattern: (String) -> Unit,
    onPickReferenceUri: (Uri) -> Unit,
    onClearReference: () -> Unit,
    onAutoMatchReference: () -> Unit,
    onCancelAutoMatch: () -> Unit,
    onStitchAndSave: () -> Unit,
    onCancelStitch: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showSaveDialog by remember { mutableStateOf(false) }
    var showLabelsOnGrid by remember { mutableStateOf(true) }
    var showReferenceSideBySide by remember { mutableStateOf(true) }
    var patternPendingDelete by remember { mutableStateOf<TilePatternPreset?>(null) }

    val refFile = remember(session.referenceImagePath) {
        session.referenceImagePath?.let { File(it) }?.takeIf { it.exists() && it.isFile }
    }
    val hasReference = refFile != null

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            showReferenceSideBySide = true
            onPickReferenceUri(uri)
        }
    }

    val sortedPatterns = remember(savedPatterns, session.hostHint) {
        savedPatterns.sortedByDescending { p ->
            p.hostHint.isNotBlank() && session.hostHint.contains(p.hostHint, ignoreCase = true)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.92f),
        ) {
            // Header
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = MobantSpacing.md, end = MobantSpacing.xs),
            ) {
                Icon(
                    imageVector = Icons.Filled.DashboardCustomize,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(MobantSpacing.xs))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Manual Tile Composer",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val activeTag = session.activePatternName?.let { " • $it" }.orEmpty()
                    val rotTag = if (session.outputRotationDeg != 0) " • ${session.outputRotationDeg}°" else ""
                    Text(
                        text = "${session.gridCols}×${session.gridRows} • ${session.assignedTileCount}/${session.sourceTiles.size} tiles • ~${session.estimatedWidthPx}×${session.estimatedHeightPx} px$rotTag$activeTag",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("tile_composer_close_button"),
                ) {
                    Icon(Icons.Filled.Close, contentDescription = "Close tile composer")
                }
            }

            HorizontalDivider()

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = MobantSpacing.md, vertical = MobantSpacing.sm),
                verticalArrangement = Arrangement.spacedBy(MobantSpacing.sm),
            ) {
                // Saved patterns bar
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "Saved Patterns (${sortedPatterns.size})",
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = { showLabelsOnGrid = !showLabelsOnGrid },
                            modifier = Modifier.testTag("tile_composer_toggle_labels_button"),
                        ) {
                            Text(if (showLabelsOnGrid) "Hide #s" else "Show #s")
                        }
                    }
                    if (sortedPatterns.isEmpty()) {
                        Text(
                            text = "Arrange the grid below, then tap Save Pattern to reuse it on other images.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(MobantSpacing.xs),
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                        ) {
                            sortedPatterns.forEach { preset ->
                                val matchesHost = preset.hostHint.isNotBlank() &&
                                    session.hostHint.contains(preset.hostHint, ignoreCase = true)
                                val isActive = session.activePatternId == preset.id
                                FilterChip(
                                    selected = isActive,
                                    onClick = { onApplyPattern(preset) },
                                    leadingIcon = if (matchesHost) {
                                        {
                                            Icon(
                                                imageVector = Icons.Filled.Star,
                                                contentDescription = "Matches current site",
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(16.dp),
                                            )
                                        }
                                    } else {
                                        null
                                    },
                                    trailingIcon = {
                                        IconButton(
                                            onClick = { patternPendingDelete = preset },
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.Close,
                                                contentDescription = "Delete pattern ${preset.name}",
                                                modifier = Modifier.size(15.dp),
                                            )
                                        }
                                    },
                                    label = {
                                        val suffix = if (preset.sortMode == TileSortMode.CUSTOM_ORDER) "★" else ""
                                        Text("${preset.name} (${preset.gridCols}×${preset.gridRows})$suffix")
                                    },
                                    modifier = Modifier.testTag("tile_composer_pattern_chip_${preset.id}"),
                                )
                            }
                        }
                    }
                }

                // Reference Render & Auto-Match toolbar
                Row(
                    horizontalArrangement = Arrangement.spacedBy(MobantSpacing.xs),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                ) {
                    if (hasReference) {
                        FilterChip(
                            selected = showReferenceSideBySide,
                            onClick = { showReferenceSideBySide = !showReferenceSideBySide },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Filled.Compare,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            },
                            label = { Text("Compare") },
                            modifier = Modifier.testTag("tile_composer_compare_toggle_chip"),
                        )
                        Button(
                            onClick = onAutoMatchReference,
                            enabled = matchProgress == null && stitchProgress == null,
                            modifier = Modifier.testTag("tile_composer_auto_match_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.AutoFixHigh,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text("Auto-Match")
                        }
                        OutlinedButton(
                            onClick = {
                                photoPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                )
                            },
                            enabled = matchProgress == null,
                            modifier = Modifier.testTag("tile_composer_pick_ref_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Image,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text("Change")
                        }
                        IconButton(
                            onClick = onClearReference,
                            enabled = matchProgress == null,
                            modifier = Modifier.testTag("tile_composer_clear_ref_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = "Remove reference render",
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    } else {
                        OutlinedButton(
                            onClick = {
                                photoPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                )
                            },
                            modifier = Modifier.testTag("tile_composer_pick_ref_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Image,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("Attach Saved Render Reference")
                        }
                    }
                    session.lastMatchConfidence?.let { conf ->
                        Surface(
                            shape = MobantPillShape,
                            color = MaterialTheme.colorScheme.secondaryContainer,
                        ) {
                            Text(
                                text = "${(conf * 100f).toInt()}% match",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                    }
                }

                // Visual interactive grid preview (with optional side-by-side saved render reference!)
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("tile_composer_grid_preview"),
                ) {
                    Column(
                        modifier = Modifier.padding(MobantSpacing.sm),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        val selectedIdx = session.selectedCellIndex
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            val hintText = if (selectedIdx != null) {
                                "Slot #${selectedIdx + 1} selected — edit below or tap another slot to swap"
                            } else {
                                "Tap any tile to rotate, flip, or swap with another slot"
                            }
                            Text(
                                text = hintText,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (selectedIdx != null) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                fontWeight = if (selectedIdx != null) FontWeight.SemiBold else FontWeight.Normal,
                                modifier = Modifier.weight(1f),
                            )
                            if (selectedIdx == null && session.outputRotationDeg != 0) {
                                Surface(
                                    shape = MobantPillShape,
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                ) {
                                    Text(
                                        text = "Grid ${session.outputRotationDeg}°",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                    )
                                }
                            }
                        }

                        if (selectedIdx != null) {
                            val cellDeg = session.effectiveCellRotationDeg(selectedIdx)
                            val cellFH = session.isCellFlippedH(selectedIdx)
                            val cellFV = session.isCellFlippedV(selectedIdx)
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(MobantSpacing.xs),
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                            ) {
                                FilterChip(
                                    selected = cellDeg != 0,
                                    onClick = onRotateSelectedCell,
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.RotateRight,
                                            contentDescription = "Rotate selected tile 90 degrees clockwise",
                                            modifier = Modifier.size(16.dp),
                                        )
                                    },
                                    label = { Text(if (cellDeg != 0) "Rotate $cellDeg°" else "Rotate 90°") },
                                    modifier = Modifier.testTag("tile_composer_rotate_selected_button"),
                                )
                                FilterChip(
                                    selected = cellFH,
                                    onClick = onToggleSelectedCellFlipH,
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Filled.Flip,
                                            contentDescription = "Flip selected tile horizontally",
                                            modifier = Modifier.size(16.dp),
                                        )
                                    },
                                    label = { Text("Flip H") },
                                    modifier = Modifier.testTag("tile_composer_flip_h_selected_button"),
                                )
                                FilterChip(
                                    selected = cellFV,
                                    onClick = onToggleSelectedCellFlipV,
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Filled.SwapVert,
                                            contentDescription = "Flip selected tile vertically",
                                            modifier = Modifier.size(16.dp),
                                        )
                                    },
                                    label = { Text("Flip V") },
                                    modifier = Modifier.testTag("tile_composer_flip_v_selected_button"),
                                )
                            }
                        }

                        val baseAspect = if (session.globalTileRotationDeg % 180 != 0) {
                            session.tileHeightPx.toFloat() / session.tileWidthPx.coerceAtLeast(1).toFloat()
                        } else {
                            session.tileWidthPx.toFloat() / session.tileHeightPx.coerceAtLeast(1).toFloat()
                        }
                        val aspectRatio = baseAspect.coerceIn(0.4f, 2.5f)
                        val previewRows = session.gridRows.coerceAtMost(20)
                        val previewCols = session.gridCols.coerceAtMost(12)
                        val renderAlongside = hasReference && showReferenceSideBySide && refFile != null

                        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                            val composeGridBlock: @Composable (Modifier) -> Unit = { blockModifier ->
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(3.dp),
                                    modifier = blockModifier,
                                ) {
                                    if (renderAlongside) {
                                        Text(
                                            text = "Compose Grid",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    for (r in 0 until previewRows) {
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                                            modifier = Modifier.fillMaxWidth(),
                                        ) {
                                            for (c in 0 until previewCols) {
                                                val cellIdx = r * session.gridCols + c
                                                val tileIdx = session.cellToTileIndex.getOrNull(cellIdx) ?: -1
                                                val tile = session.sourceTiles.getOrNull(tileIdx)
                                                val isSelected = session.selectedCellIndex == cellIdx
                                                val cellRotDeg = session.effectiveCellRotationDeg(cellIdx)
                                                val cellFlipH = session.isCellFlippedH(cellIdx)
                                                val cellFlipV = session.isCellFlippedV(cellIdx)

                                                Box(
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .aspectRatio(aspectRatio)
                                                        .clip(RoundedCornerShape(6.dp))
                                                        .background(
                                                            if (tile != null) {
                                                                MaterialTheme.colorScheme.surface
                                                            } else {
                                                                MaterialTheme.colorScheme.surfaceContainerLow
                                                            },
                                                        )
                                                        .clickable { onCellTapped(cellIdx) }
                                                        .testTag("tile_composer_cell_${r}_${c}"),
                                                ) {
                                                    if (tile != null) {
                                                        AsyncImage(
                                                            model = tile.url,
                                                            contentDescription = tile.fileName,
                                                            contentScale = ContentScale.Crop,
                                                            modifier = Modifier
                                                                .matchParentSize()
                                                                .graphicsLayer {
                                                                    rotationZ = cellRotDeg.toFloat()
                                                                    scaleX = if (cellFlipH) -1f else 1f
                                                                    scaleY = if (cellFlipV) -1f else 1f
                                                                },
                                                        )
                                                    } else {
                                                        Text(
                                                            text = "—",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                                                            modifier = Modifier.align(Alignment.Center),
                                                        )
                                                    }
                                                    if (isSelected) {
                                                        Box(
                                                            modifier = Modifier
                                                                .matchParentSize()
                                                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.30f)),
                                                        )
                                                        Surface(
                                                            shape = RoundedCornerShape(6.dp),
                                                            border = BorderStroke(2.5.dp, MaterialTheme.colorScheme.primary),
                                                            color = androidx.compose.ui.graphics.Color.Transparent,
                                                            modifier = Modifier.matchParentSize(),
                                                        ) {}
                                                    }
                                                    if (showLabelsOnGrid) {
                                                        Surface(
                                                            shape = RoundedCornerShape(bottomEnd = 4.dp),
                                                            color = if (isSelected) {
                                                                MaterialTheme.colorScheme.primary
                                                            } else {
                                                                MaterialTheme.colorScheme.scrim.copy(alpha = 0.68f)
                                                            },
                                                            modifier = Modifier.align(Alignment.TopStart),
                                                        ) {
                                                            val label = if (tile != null) "${tileIdx + 1}" else "·"
                                                            Text(
                                                                text = label,
                                                                style = MaterialTheme.typography.labelSmall,
                                                                color = if (isSelected) {
                                                                    MaterialTheme.colorScheme.onPrimary
                                                                } else {
                                                                    MaterialTheme.colorScheme.surface
                                                                },
                                                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                                                            )
                                                        }
                                                        val badge = buildString {
                                                            if (cellRotDeg != 0) append("${cellRotDeg}°")
                                                            if (cellFlipH) append("↔")
                                                            if (cellFlipV) append("↕")
                                                        }
                                                        if (tile != null && badge.isNotEmpty()) {
                                                            Surface(
                                                                shape = RoundedCornerShape(bottomStart = 4.dp),
                                                                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.90f),
                                                                modifier = Modifier.align(Alignment.TopEnd),
                                                            ) {
                                                                Text(
                                                                    text = badge,
                                                                    style = MaterialTheme.typography.labelSmall,
                                                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                                                    modifier = Modifier.padding(horizontal = 3.dp, vertical = 1.dp),
                                                                )
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    if (session.gridRows > previewRows || session.gridCols > previewCols) {
                                        Text(
                                            text = "Preview capped at ${previewCols}×${previewRows}; full ${session.gridCols}×${session.gridRows} grid will be stitched.",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }

                            if (renderAlongside && refFile != null) {
                                val refAspect = if (session.referenceWidthPx > 0 && session.referenceHeightPx > 0) {
                                    (session.referenceWidthPx.toFloat() / session.referenceHeightPx.toFloat())
                                        .coerceIn(0.4f, 2.5f)
                                } else {
                                    ((previewCols.toFloat() / previewRows.coerceAtLeast(1).toFloat()) * aspectRatio)
                                        .coerceIn(0.4f, 2.5f)
                                }
                                val referenceBlock: @Composable (Modifier) -> Unit = { refModifier ->
                                    Column(
                                        verticalArrangement = Arrangement.spacedBy(3.dp),
                                        modifier = refModifier.testTag("tile_composer_reference_preview"),
                                    ) {
                                        val refDimLabel = if (session.referenceWidthPx > 0 && session.referenceHeightPx > 0) {
                                            "Saved Render (${session.referenceWidthPx}×${session.referenceHeightPx})"
                                        } else {
                                            "Saved Render"
                                        }
                                        Text(
                                            text = refDimLabel,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .aspectRatio(refAspect)
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(MaterialTheme.colorScheme.surface),
                                        ) {
                                            AsyncImage(
                                                model = refFile,
                                                contentDescription = session.referenceImageLabel ?: "Saved DOM render reference",
                                                contentScale = ContentScale.Fit,
                                                modifier = Modifier.matchParentSize(),
                                            )
                                        }
                                    }
                                }
                                if (maxWidth >= 260.dp) {
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(MobantSpacing.sm),
                                        verticalAlignment = Alignment.Top,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        composeGridBlock(Modifier.weight(1f))
                                        referenceBlock(Modifier.weight(1f))
                                    }
                                } else {
                                    Column(
                                        verticalArrangement = Arrangement.spacedBy(MobantSpacing.sm),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        composeGridBlock(Modifier.fillMaxWidth())
                                        referenceBlock(Modifier.fillMaxWidth())
                                    }
                                }
                            } else {
                                composeGridBlock(Modifier.fillMaxWidth())
                            }
                        }
                    }
                }

                // Grid Dimensions Steppers
                Row(
                    horizontalArrangement = Arrangement.spacedBy(MobantSpacing.sm),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    ComposerStepper(
                        label = "Cols",
                        value = session.gridCols,
                        onDecrement = { onSetGridSize((session.gridCols - 1).coerceAtLeast(1), session.gridRows) },
                        onIncrement = { onSetGridSize((session.gridCols + 1).coerceAtMost(40), session.gridRows) },
                        testTagPrefix = "tile_composer_cols",
                        modifier = Modifier.weight(1f),
                    )
                    ComposerStepper(
                        label = "Rows",
                        value = session.gridRows,
                        onDecrement = { onSetGridSize(session.gridCols, (session.gridRows - 1).coerceAtLeast(1)) },
                        onIncrement = { onSetGridSize(session.gridCols, (session.gridRows + 1).coerceAtMost(40)) },
                        testTagPrefix = "tile_composer_rows",
                        modifier = Modifier.weight(1f),
                    )
                }

                // Sort Order
                Text("Sort Source Tiles", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(MobantSpacing.xs),
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                ) {
                    TileSortMode.entries.forEach { mode ->
                        FilterChip(
                            selected = session.sortMode == mode,
                            onClick = { onSetSortMode(mode) },
                            label = { Text(mode.shortLabel) },
                            modifier = Modifier.testTag("tile_composer_sort_${mode.name.lowercase()}"),
                        )
                    }
                }

                // Fill Direction
                Text("Fill Direction", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(MobantSpacing.xs),
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                ) {
                    TileFillDirection.entries.forEach { dir ->
                        FilterChip(
                            selected = session.fillDirection == dir,
                            onClick = { onSetFillDirection(dir) },
                            label = { Text(dir.shortLabel) },
                            modifier = Modifier.testTag("tile_composer_fill_${dir.name.lowercase()}"),
                        )
                    }
                }

                // Quick Transforms
                Row(
                    horizontalArrangement = Arrangement.spacedBy(MobantSpacing.xs),
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                ) {
                    FilterChip(
                        selected = session.flipHorizontal,
                        onClick = onToggleFlipH,
                        leadingIcon = { Icon(Icons.Filled.Flip, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        label = { Text("Flip H") },
                        modifier = Modifier.testTag("tile_composer_flip_h_chip"),
                    )
                    FilterChip(
                        selected = session.flipVertical,
                        onClick = onToggleFlipV,
                        leadingIcon = { Icon(Icons.Filled.SwapVert, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        label = { Text("Flip V") },
                        modifier = Modifier.testTag("tile_composer_flip_v_chip"),
                    )
                    FilterChip(
                        selected = session.reverseSequence,
                        onClick = onToggleReverse,
                        label = { Text("Reverse") },
                        modifier = Modifier.testTag("tile_composer_reverse_chip"),
                    )
                    FilterChip(
                        selected = session.globalTileRotationDeg != 0,
                        onClick = onRotateAllTiles,
                        leadingIcon = { Icon(Icons.Filled.Rotate90DegreesCw, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        label = {
                            Text(if (session.globalTileRotationDeg != 0) "Tiles ${session.globalTileRotationDeg}°" else "Tiles 90°")
                        },
                        modifier = Modifier.testTag("tile_composer_rotate_tiles_chip"),
                    )
                    FilterChip(
                        selected = session.outputRotationDeg != 0,
                        onClick = onRotateOutput,
                        leadingIcon = { Icon(Icons.Filled.CropRotate, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        label = {
                            Text(if (session.outputRotationDeg != 0) "Grid ${session.outputRotationDeg}°" else "Grid 90°")
                        },
                        modifier = Modifier.testTag("tile_composer_rotate_grid_chip"),
                    )
                    OutlinedButton(
                        onClick = onResetOrder,
                        modifier = Modifier.testTag("tile_composer_reset_button"),
                    ) {
                        Icon(Icons.Filled.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Reset")
                    }
                }

                // Tile Size & Gap/Overlap adjustments
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(MobantSpacing.sm),
                        verticalArrangement = Arrangement.spacedBy(MobantSpacing.xs),
                    ) {
                        Text(
                            text = "Tile Size & Seam Adjustment",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(MobantSpacing.xs),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            listOf(512, 700, 1024).forEach { presetSize ->
                                FilterChip(
                                    selected = session.tileWidthPx == presetSize && session.tileHeightPx == presetSize,
                                    onClick = { onSetTileSize(presetSize, presetSize) },
                                    label = { Text("${presetSize}px") },
                                )
                            }
                            Spacer(Modifier.weight(1f))
                            Surface(shape = MobantPillShape, color = MaterialTheme.colorScheme.surfaceContainerHighest) {
                                Text(
                                    text = "${session.tileWidthPx}×${session.tileHeightPx}",
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                )
                            }
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = "Gap / Overlap (px)",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(
                                onClick = { onSetGapOrOverlap((session.gapOrOverlapPx - 1).coerceAtLeast(-100)) },
                                modifier = Modifier.testTag("tile_composer_gap_minus"),
                            ) {
                                Icon(Icons.Filled.Remove, contentDescription = "Decrease gap/overlap", modifier = Modifier.size(18.dp))
                            }
                            Text(
                                text = "${session.gapOrOverlapPx}",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            IconButton(
                                onClick = { onSetGapOrOverlap((session.gapOrOverlapPx + 1).coerceAtMost(100)) },
                                modifier = Modifier.testTag("tile_composer_gap_plus"),
                            ) {
                                Icon(Icons.Filled.Add, contentDescription = "Increase gap/overlap", modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }

            HorizontalDivider()

            // Sticky footer with progress (stitch or auto-match) or Save Pattern + Stitch & Save
            val activeProgressLabel = stitchProgress?.stageLabel ?: matchProgress?.stageLabel
            val activeCompleted = stitchProgress?.downloadedTiles ?: matchProgress?.completed ?: 0
            val activeTotal = (stitchProgress?.totalTiles ?: matchProgress?.total ?: 0).coerceAtLeast(1)
            if (activeProgressLabel != null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(MobantSpacing.md),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = activeProgressLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = if (stitchProgress != null) onCancelStitch else onCancelAutoMatch,
                            modifier = Modifier.testTag(
                                if (stitchProgress != null) "tile_composer_cancel_stitch_button" else "tile_composer_cancel_match_button",
                            ),
                        ) {
                            Text("Cancel")
                        }
                    }
                    if (activeCompleted in 1 until activeTotal) {
                        LinearProgressIndicator(
                            progress = { activeCompleted.toFloat() / activeTotal.toFloat() },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }
            } else {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(MobantSpacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(MobantSpacing.md),
                ) {
                    OutlinedButton(
                        onClick = { showSaveDialog = true },
                        modifier = Modifier.testTag("tile_composer_save_pattern_button"),
                    ) {
                        Icon(Icons.Filled.BookmarkAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Save Pattern")
                    }
                    Button(
                        onClick = onStitchAndSave,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("tile_composer_stitch_button"),
                    ) {
                        Icon(Icons.Filled.Layers, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Stitch & Save", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }

    if (showSaveDialog) {
        var name by remember { mutableStateOf(session.activePatternName ?: "${session.gridCols}×${session.gridRows} Layout") }
        var hostHint by remember { mutableStateOf(session.hostHint) }
        var lockExactOrder by remember { mutableStateOf(session.hasCustomSlotPermutation()) }

        AlertDialog(
            onDismissRequest = { showSaveDialog = false },
            title = { Text("Save Tile Pattern") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(MobantSpacing.sm)) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("Pattern Name") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("tile_pattern_name_input"),
                    )
                    OutlinedTextField(
                        value = hostHint,
                        onValueChange = { hostHint = it },
                        label = { Text("Site Domain (optional)") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("tile_pattern_host_input"),
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { lockExactOrder = !lockExactOrder },
                    ) {
                        Checkbox(
                            checked = lockExactOrder,
                            onCheckedChange = { lockExactOrder = it },
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "Remember exact manual swaps, rotations & flips (replays for matching tile count)",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onSavePattern(name, hostHint, lockExactOrder)
                        showSaveDialog = false
                    },
                    modifier = Modifier.testTag("tile_pattern_confirm_save_button"),
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showSaveDialog = false }) {
                    Text("Cancel")
                }
            },
        )
    }

    patternPendingDelete?.let { preset ->
        AlertDialog(
            onDismissRequest = { patternPendingDelete = null },
            title = { Text("Delete Saved Pattern?") },
            text = { Text("Remove \"${preset.name}\" from your saved tile patterns?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeletePattern(preset.id)
                        patternPendingDelete = null
                    },
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { patternPendingDelete = null }) {
                    Text("Cancel")
                }
            },
        )
    }
}

@Composable
private fun ComposerStepper(
    label: String,
    value: Int,
    onDecrement: () -> Unit,
    onIncrement: () -> Unit,
    testTagPrefix: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = modifier,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = MobantSpacing.sm, end = 2.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            IconButton(
                onClick = onDecrement,
                modifier = Modifier.testTag("${testTagPrefix}_minus"),
            ) {
                Icon(Icons.Filled.Remove, contentDescription = "Decrease $label", modifier = Modifier.size(18.dp))
            }
            Text(
                text = "$value",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            IconButton(
                onClick = onIncrement,
                modifier = Modifier.testTag("${testTagPrefix}_plus"),
            ) {
                Icon(Icons.Filled.Add, contentDescription = "Increase $label", modifier = Modifier.size(18.dp))
            }
        }
    }
}
