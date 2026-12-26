package com.example.ui.browser

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.DashboardCustomize
import androidx.compose.material.icons.filled.DataObject
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.core.designsystem.LocalMobantExtendedColors
import com.example.core.designsystem.MobantPillShape
import com.example.core.designsystem.MobantSpacing
import com.example.data.browser.BrowserDomInspectorUtils
import com.example.data.browser.BrowserUrlAndMediaUtils
import com.example.data.browser.DomContainerComposition
import com.example.data.browser.DomNodeSummary
import com.example.data.browser.DomStitchProgress
import java.util.Locale
import kotlin.math.roundToInt

@Composable
internal fun DomInspectorTabContent(
    state: BrowserUiState,
    onTogglePickMode: () -> Unit,
    onAutoFindTileContainer: () -> Unit,
    onSelectParent: () -> Unit,
    onSelectChild: (Int) -> Unit,
    onRefreshComposition: () -> Unit,
    onClearSelection: () -> Unit,
    onOpenComposer: () -> Unit,
    onStitchComposition: () -> Unit,
    onCancelStitch: () -> Unit,
    onCaptureNodeRender: () -> Unit,
    onCopyText: (text: String, notice: String) -> Unit,
) {
    var showHtmlSnippet by remember { mutableStateOf(false) }
    var showTilePositions by remember { mutableStateOf(false) }
    val node = state.selectedDomNode
    val composition = state.domComposition

    Column(modifier = Modifier.fillMaxSize()) {
        // Primary DOM action controls
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MobantSpacing.xs),
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = MobantSpacing.md, end = MobantSpacing.xs, top = MobantSpacing.sm, bottom = MobantSpacing.xs),
        ) {
            if (state.isDomPickActive) {
                Button(
                    onClick = onTogglePickMode,
                    modifier = Modifier.testTag("browser_dom_pick_button"),
                ) {
                    Icon(Icons.Filled.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Cancel Pick")
                }
            } else {
                FilledTonalButton(
                    onClick = onTogglePickMode,
                    modifier = Modifier.testTag("browser_dom_pick_button"),
                ) {
                    Icon(Icons.Filled.TouchApp, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Pick")
                }
            }

            Button(
                onClick = onAutoFindTileContainer,
                enabled = !state.isDomBusy,
                modifier = Modifier
                    .weight(1f)
                    .testTag("browser_dom_auto_find_button"),
            ) {
                Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Find Tiles", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }

            if (node != null || state.isDomPickActive) {
                IconButton(
                    onClick = onClearSelection,
                    modifier = Modifier.testTag("browser_dom_clear_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.DeleteOutline,
                        contentDescription = "Clear DOM selection",
                        modifier = Modifier.size(19.dp),
                    )
                }
            }
        }

        if (state.isDomBusy) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        if (state.isDomPickActive) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = MobantSpacing.md, vertical = MobantSpacing.xs),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = MobantSpacing.sm, vertical = MobantSpacing.xs),
                ) {
                    Icon(
                        imageVector = Icons.Filled.TouchApp,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(MobantSpacing.xs))
                    Text(
                        text = "Tap any tile or element in the browser to lock onto it. On compact screens, close this sheet first to tap the page.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
        }

        if (node == null) {
            EmptyPanelMessage(
                icon = Icons.Filled.AccountTree,
                title = "Inspect tile containers",
                subtitle = "Tap Find Tiles to automatically detect the DOM container holding tiled images, or tap Pick to select any element on the page and walk up to its container.",
            )
            return@Column
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .testTag("browser_dom_inspector_list"),
            verticalArrangement = Arrangement.spacedBy(MobantSpacing.sm),
        ) {
            item(key = "dom_selected_node") {
                SelectedDomNodeCard(
                    node = node,
                    showHtmlSnippet = showHtmlSnippet,
                    onToggleHtml = { showHtmlSnippet = !showHtmlSnippet },
                    onSelectParent = onSelectParent,
                    onSelectChild = onSelectChild,
                    onRefreshComposition = onRefreshComposition,
                    onCaptureNodeRender = onCaptureNodeRender,
                    isBusy = state.isDomBusy,
                )
            }

            if (composition != null) {
                item(key = "dom_composition_card") {
                    DomCompositionCard(
                        composition = composition,
                        stitchProgress = state.domStitchProgress,
                        onOpenComposer = onOpenComposer,
                        onStitch = onStitchComposition,
                        onCancelStitch = onCancelStitch,
                        onCopyUrls = {
                            onCopyText(
                                BrowserDomInspectorUtils.formatCompositionUrlsForCopy(composition),
                                "Copied ${composition.tiles.size} DOM tile URL(s).",
                            )
                        },
                        onCopyJson = {
                            onCopyText(
                                BrowserDomInspectorUtils.formatCompositionJsonForCopy(composition),
                                "Copied DOM composition JSON.",
                            )
                        },
                    )
                }

                item(key = "dom_tile_positions_toggle") {
                    TextButton(
                        onClick = { showTilePositions = !showTilePositions },
                        modifier = Modifier
                            .padding(horizontal = MobantSpacing.md)
                            .testTag("browser_dom_toggle_tile_list"),
                    ) {
                        Icon(
                            imageVector = if (showTilePositions) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            if (showTilePositions) {
                                "Hide tile coordinates (${composition.tiles.size})"
                            } else {
                                "Show tile coordinates (${composition.tiles.size})"
                            },
                        )
                    }
                }

                if (showTilePositions) {
                    itemsIndexed(
                        items = composition.tiles.take(120),
                        key = { idx, item -> "dom_tile_${idx}_${item.url}" },
                    ) { idx, tile ->
                        val fileName = remember(tile.url) {
                            BrowserUrlAndMediaUtils.sanitizeDownloadFileName(rawName = null, url = tile.url)
                        }
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = MobantSpacing.md),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = MobantSpacing.sm, vertical = 6.dp),
                            ) {
                                Text(
                                    text = "#${idx + 1}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.width(28.dp),
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = fileName,
                                        style = MaterialTheme.typography.labelMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    val relX = (tile.relX - composition.originX).roundToInt()
                                    val relY = (tile.relY - composition.originY).roundToInt()
                                    val natPart = if (tile.naturalWidth > 0 && tile.naturalHeight > 0) {
                                        " • native ${tile.naturalWidth}×${tile.naturalHeight}"
                                    } else {
                                        ""
                                    }
                                    Text(
                                        text = "(${relX}, ${relY}) • ${tile.width.roundToInt()}×${tile.height.roundToInt()} css$natPart",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Surface(
                                    shape = MobantPillShape,
                                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                ) {
                                    Text(
                                        text = tile.sourceKind.uppercase(Locale.ROOT),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                item(key = "dom_no_tiles_hint") {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = MobantSpacing.md),
                    ) {
                        Text(
                            text = "No image or CSS background tiles inside this node yet. Tap Parent ↑ to walk up to the wrapping container, or tap Save Render to snapshot this node directly.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(MobantSpacing.sm),
                        )
                    }
                }
            }

            item { Spacer(Modifier.height(MobantSpacing.lg)) }
        }
    }
}

@Composable
private fun SelectedDomNodeCard(
    node: DomNodeSummary,
    showHtmlSnippet: Boolean,
    onToggleHtml: () -> Unit,
    onSelectParent: () -> Unit,
    onSelectChild: (Int) -> Unit,
    onRefreshComposition: () -> Unit,
    onCaptureNodeRender: () -> Unit,
    isBusy: Boolean,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MobantSpacing.md)
            .testTag("browser_dom_node_card"),
    ) {
        Column(
            modifier = Modifier.padding(MobantSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(MobantSpacing.xs),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Filled.Code,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "<${node.displayTitle}>",
                    style = MaterialTheme.typography.titleSmall,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = onRefreshComposition,
                    enabled = !isBusy,
                    modifier = Modifier.testTag("browser_dom_refresh_button"),
                ) {
                    Icon(Icons.Filled.Refresh, contentDescription = "Re-extract tiles", modifier = Modifier.size(18.dp))
                }
            }

            Text(
                text = node.selector,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontFamily = FontFamily.Monospace,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState()),
            ) {
                DomStatPill("${node.widthPx}×${node.heightPx} px")
                DomStatPill("${node.childCount} children")
                if (node.imageCount > 0) DomStatPill("${node.imageCount} <img>")
                if (node.bgImageCount > 0) DomStatPill("${node.bgImageCount} bg")
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(MobantSpacing.xs),
                modifier = Modifier.fillMaxWidth(),
            ) {
                OutlinedButton(
                    onClick = onSelectParent,
                    enabled = !isBusy && !node.parentTag.isNullOrBlank(),
                    modifier = Modifier.testTag("browser_dom_parent_button"),
                ) {
                    Icon(Icons.Filled.ArrowUpward, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(node.parentTag?.let { "Parent <$it>" } ?: "Root")
                }
                Spacer(Modifier.weight(1f))
                FilledTonalButton(
                    onClick = onCaptureNodeRender,
                    enabled = !isBusy,
                    modifier = Modifier.testTag("browser_dom_save_render_button"),
                ) {
                    Icon(Icons.Filled.Crop, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Save Render")
                }
            }

            if (node.children.isNotEmpty()) {
                Text(
                    text = "Children",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                ) {
                    node.children.forEach { child ->
                        AssistChip(
                            onClick = { onSelectChild(child.index) },
                            label = {
                                val imgHint = if (child.imageCount > 0) " (${child.imageCount})" else ""
                                Text(
                                    text = "${child.label}$imgHint",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            modifier = Modifier.testTag("browser_dom_child_chip_${child.index}"),
                        )
                    }
                }
            }

            if (node.outerHtmlSnippet.isNotBlank()) {
                TextButton(
                    onClick = onToggleHtml,
                    modifier = Modifier.testTag("browser_dom_toggle_html_button"),
                ) {
                    Text(if (showHtmlSnippet) "Hide HTML snippet" else "Show HTML snippet")
                }
                AnimatedVisibility(visible = showHtmlSnippet) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = node.outerHtmlSnippet,
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(MobantSpacing.xs),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DomCompositionCard(
    composition: DomContainerComposition,
    stitchProgress: DomStitchProgress?,
    onOpenComposer: () -> Unit,
    onStitch: () -> Unit,
    onCancelStitch: () -> Unit,
    onCopyUrls: () -> Unit,
    onCopyJson: () -> Unit,
) {
    val extended = LocalMobantExtendedColors.current
    var menuExpanded by remember { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MobantSpacing.md)
            .testTag("browser_dom_composition_card"),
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
                    if (composition.representativeTileUrl.isNotBlank()) {
                        AsyncImage(
                            model = composition.representativeTileUrl,
                            contentDescription = "First tile preview",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.matchParentSize(),
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Filled.GridView,
                            contentDescription = null,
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
                            text = "${composition.derivedGridCols}×${composition.derivedGridRows}",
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
                    Text(
                        text = "Extracted Tile Composition",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Surface(
                            shape = MobantPillShape,
                            color = if (composition.isCompleteGrid) {
                                extended.success.copy(alpha = 0.16f)
                            } else {
                                extended.warning.copy(alpha = 0.18f)
                            },
                        ) {
                            Text(
                                text = "${composition.tiles.size} tile(s)",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Medium,
                                color = if (composition.isCompleteGrid) extended.success else extended.warning,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                            )
                        }
                        Text(
                            text = "${composition.nominalTileWidthPx}×${composition.nominalTileHeightPx} ea",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    val scaleLabel = if (composition.estimatedScaleToNative > 1.05) {
                        String.format(Locale.US, " • %.1f× native", composition.estimatedScaleToNative)
                    } else {
                        ""
                    }
                    Text(
                        text = "~${composition.estimatedFullWidthPx}×${composition.estimatedFullHeightPx} px$scaleLabel",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Box {
                    IconButton(
                        onClick = { menuExpanded = true },
                        modifier = Modifier.testTag("browser_dom_composition_menu_button"),
                    ) {
                        Icon(Icons.Filled.MoreVert, contentDescription = "More composition actions", modifier = Modifier.size(19.dp))
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text("Copy Tile URLs (${composition.tiles.size})") },
                            leadingIcon = { Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp)) },
                            onClick = {
                                menuExpanded = false
                                onCopyUrls()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Copy Composition JSON") },
                            leadingIcon = { Icon(Icons.Filled.DataObject, contentDescription = null, modifier = Modifier.size(18.dp)) },
                            onClick = {
                                menuExpanded = false
                                onCopyJson()
                            },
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
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(
                            onClick = onCancelStitch,
                            modifier = Modifier.testTag("browser_dom_cancel_stitch_button"),
                        ) {
                            Icon(Icons.Filled.Close, contentDescription = "Cancel DOM stitch", modifier = Modifier.size(18.dp))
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
                    horizontalArrangement = Arrangement.spacedBy(MobantSpacing.xs),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    OutlinedButton(
                        onClick = onOpenComposer,
                        modifier = Modifier.testTag("browser_dom_open_composer_button"),
                    ) {
                        Icon(Icons.Filled.DashboardCustomize, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Compose")
                    }
                    Button(
                        onClick = onStitch,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("browser_dom_stitch_button"),
                    ) {
                        Icon(Icons.Filled.Layers, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Recompose (${composition.tiles.size})", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            Text(
                text = "Places every tile at its exact DOM layout coordinate scaled to full native pixel resolution.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun DomStatPill(text: String) {
    Surface(
        shape = MobantPillShape,
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}
