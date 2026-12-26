package com.example.ui.browser

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DashboardCustomize
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.core.designsystem.LocalMobantExtendedColors
import com.example.core.designsystem.MobantPillShape
import com.example.core.designsystem.MobantSpacing
import com.example.data.browser.BrowserMediaSource
import com.example.data.browser.BrowserTiledImageGroup
import com.example.data.browser.BrowserTiledImageUtils
import com.example.data.browser.BrowserUrlAndMediaUtils
import com.example.data.browser.TileStitchProgress

@Composable
internal fun TiledImageGroupCard(
    group: BrowserTiledImageGroup,
    stitchProgress: TileStitchProgress?,
    onToggleAxisOrder: () -> Unit,
    onOpenComposer: () -> Unit,
    onStitchAndSave: () -> Unit,
    onCancelStitch: () -> Unit,
    onCopyTileUrls: () -> Unit,
    onRemoveGroup: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val extended = LocalMobantExtendedColors.current
    var menuExpanded by remember { mutableStateOf(false) }
    val isStitching = stitchProgress != null

    val estDimsText = "${group.estimatedWidthPx}×${group.estimatedHeightPx} px"
    val hostText = remember(group.baseDirUrl) { BrowserUrlAndMediaUtils.displayHostFor(group.baseDirUrl) }
    val needsScaling = remember(group.estimatedWidthPx, group.estimatedHeightPx) {
        group.estimatedWidthPx > BrowserTiledImageUtils.MAX_STITCHED_DIMENSION_PX ||
            group.estimatedHeightPx > BrowserTiledImageUtils.MAX_STITCHED_DIMENSION_PX ||
            (group.estimatedWidthPx * group.estimatedHeightPx) > BrowserTiledImageUtils.MAX_STITCHED_PIXELS
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.42f),
        border = BorderStroke(
            width = 1.dp,
            color = if (group.isComplete) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
            } else {
                MaterialTheme.colorScheme.outlineVariant
            },
        ),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = MobantSpacing.md)
            .testTag("browser_tiled_image_card"),
    ) {
        Column(
            modifier = Modifier.padding(MobantSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(MobantSpacing.xs),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                ) {
                    if (group.representativeTileUrl.isNotBlank()) {
                        AsyncImage(
                            model = group.representativeTileUrl,
                            contentDescription = group.displayTitle,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.matchParentSize(),
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Filled.GridView,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .size(24.dp)
                                .align(Alignment.Center),
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(topStart = 6.dp),
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.align(Alignment.BottomEnd),
                    ) {
                        Text(
                            text = "${group.gridCols}×${group.gridRows}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                        )
                    }
                }

                Spacer(Modifier.width(MobantSpacing.sm))

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = group.displayTitle,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (group.source != BrowserMediaSource.DOM) {
                            Surface(
                                shape = MobantPillShape,
                                color = if (group.source == BrowserMediaSource.BOTH) {
                                    MaterialTheme.colorScheme.tertiaryContainer
                                } else {
                                    MaterialTheme.colorScheme.primaryContainer
                                },
                            ) {
                                Text(
                                    text = if (group.source == BrowserMediaSource.BOTH) "BOTH" else "LIVE",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (group.source == BrowserMediaSource.BOTH) {
                                        MaterialTheme.colorScheme.onTertiaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    },
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                                )
                            }
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Surface(
                            shape = MobantPillShape,
                            color = if (group.isComplete) {
                                extended.success.copy(alpha = 0.16f)
                            } else {
                                extended.warning.copy(alpha = 0.18f)
                            },
                        ) {
                            Text(
                                text = "${group.uniqueCellCount}/${group.expectedTileCount} tiles",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Medium,
                                color = if (group.isComplete) extended.success else extended.warning,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                            )
                        }
                        Text(
                            text = "${group.nominalTileSizePx}×${group.nominalTileSizePx} ea",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }

                    Text(
                        text = buildString {
                            append("~$estDimsText")
                            if (needsScaling) append(" (auto-scaled)")
                            append(" • $hostText")
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Box {
                    IconButton(
                        onClick = { menuExpanded = true },
                        modifier = Modifier.testTag("browser_tile_group_menu_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.MoreVert,
                            contentDescription = "More options for ${group.displayTitle}",
                            modifier = Modifier.size(19.dp),
                        )
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text("Copy Tile URLs (${group.tiles.size})") },
                            leadingIcon = { Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp)) },
                            onClick = {
                                menuExpanded = false
                                onCopyTileUrls()
                            },
                            modifier = Modifier.testTag("browser_tile_copy_urls_menu_item"),
                        )
                        DropdownMenuItem(
                            text = { Text("Remove Group") },
                            leadingIcon = { Icon(Icons.Filled.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp)) },
                            onClick = {
                                menuExpanded = false
                                onRemoveGroup()
                            },
                            modifier = Modifier.testTag("browser_tile_remove_group_menu_item"),
                        )
                    }
                }
            }

            if (stitchProgress != null) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = stitchProgress.stageLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(
                            onClick = onCancelStitch,
                            modifier = Modifier.testTag("browser_tile_cancel_stitch_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = "Cancel stitching",
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                    val total = stitchProgress.totalTiles.coerceAtLeast(1)
                    if (stitchProgress.downloadedTiles in 1 until total) {
                        LinearProgressIndicator(
                            progress = { stitchProgress.downloadedTiles.toFloat() / total.toFloat() },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(MobantSpacing.xs),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    OutlinedButton(
                        onClick = onToggleAxisOrder,
                        modifier = Modifier.testTag("browser_tile_swap_axis_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.SwapHoriz,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(group.axisOrder.shortLabel)
                    }
                    IconButton(
                        onClick = onOpenComposer,
                        modifier = Modifier.testTag("browser_tile_open_composer_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.DashboardCustomize,
                            contentDescription = "Manual tile composer",
                            modifier = Modifier.size(19.dp),
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    Button(
                        onClick = onStitchAndSave,
                        enabled = !isStitching,
                        modifier = Modifier.testTag("browser_tile_stitch_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Layers,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(if (group.isComplete) "Stitch & Save" else "Stitch (${group.tiles.size})")
                    }
                }
            }
            if (!group.isComplete && stitchProgress == null) {
                Text(
                    text = "${group.missingTileCount} tile(s) missing — scroll/zoom the page or tap Scan to capture more before stitching.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            Spacer(Modifier.height(0.dp))
        }
    }
}
