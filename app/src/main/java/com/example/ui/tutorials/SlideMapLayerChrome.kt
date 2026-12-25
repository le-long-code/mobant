package com.example.ui.tutorials

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CropFree
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.PanTool
import androidx.compose.material.icons.filled.PersonSearch
import androidx.compose.material.icons.filled.ViewSidebar
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.capture.LiveCaptureState
import com.example.ui.viewmodel.SlideMapLayer
import com.example.ui.viewmodel.SlideReviewLayersState

/**
 * Floating Google Maps-style top pill bar with navigation, slide stepper,
 * quick title trigger for slide details, and primary slide actions.
 */
@Composable
internal fun SlideMapTopPillBar(
    slideIndex: Int,
    totalSteps: Int,
    slideTitle: String,
    isIncluded: Boolean,
    showBackButton: Boolean,
    showFilmstripToggle: Boolean,
    isFilmstripCollapsed: Boolean,
    canPrevSlide: Boolean,
    canNextSlide: Boolean,
    compact: Boolean,
    hasArtifact: Boolean,
    liveCapture: LiveCaptureState?,
    onBack: () -> Unit,
    onToggleFilmstrip: (() -> Unit)?,
    onPrevSlide: () -> Unit,
    onNextSlide: () -> Unit,
    onTitleClick: () -> Unit,
    onSwitchToRecord: (() -> Unit)?,
    onOpenFullscreenReview: (() -> Unit)?,
    onEditImage: () -> Unit,
    onOpenInFiles: () -> Unit,
    onDeleteSlide: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var menuExpanded by remember { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
        tonalElevation = 4.dp,
        shadowElevation = 6.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
        modifier = modifier
            .fillMaxWidth()
            .testTag("slide_map_top_pill_bar"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(0.dp),
        ) {
            if (showBackButton) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("tutorial_step_back_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back to step list",
                        modifier = Modifier.size(20.dp),
                    )
                }
            } else if (showFilmstripToggle && onToggleFilmstrip != null) {
                IconButton(
                    onClick = onToggleFilmstrip,
                    modifier = Modifier.testTag("tutorial_toggle_filmstrip_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.ViewSidebar,
                        contentDescription = stringResource(
                            if (isFilmstripCollapsed) {
                                R.string.tutorial_show_filmstrip_cd
                            } else {
                                R.string.tutorial_hide_filmstrip_cd
                            },
                        ),
                        tint = if (isFilmstripCollapsed) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            // Clickable slide index + title pill (opens Slide Details sheet)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .weight(1f)
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(20.dp))
                    .clickable(onClick = onTitleClick)
                    .padding(horizontal = 6.dp, vertical = 6.dp)
                    .testTag("slide_map_title_pill"),
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Text(
                        text = "${slideIndex + 1}/$totalSteps",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                    )
                }
                if (!compact) {
                    Text(
                        text = slideTitle.ifBlank { "Slide ${slideIndex + 1}" },
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
                if (!isIncluded) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(6.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.slide_map_hidden_slide_badge),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                        )
                    }
                }
            }

            // Quick Prev / Next slide stepper
            IconButton(
                onClick = onPrevSlide,
                enabled = canPrevSlide,
                modifier = Modifier.testTag("slide_map_prev_button"),
            ) {
                Icon(
                    imageVector = Icons.Filled.ChevronLeft,
                    contentDescription = stringResource(R.string.free_zone_prev_slide_cd),
                    modifier = Modifier.size(22.dp),
                )
            }
            IconButton(
                onClick = onNextSlide,
                enabled = canNextSlide,
                modifier = Modifier.testTag("slide_map_next_button"),
            ) {
                Icon(
                    imageVector = Icons.Filled.ChevronRight,
                    contentDescription = stringResource(R.string.free_zone_next_slide_cd),
                    modifier = Modifier.size(22.dp),
                )
            }

            if (onSwitchToRecord != null && liveCapture != null && !compact) {
                RecordModeChip(
                    liveCapture = liveCapture,
                    stepCount = totalSteps,
                    onClick = onSwitchToRecord,
                    modifier = Modifier.padding(end = 2.dp),
                )
            }

            if (onOpenFullscreenReview != null && !compact) {
                IconButton(
                    onClick = onOpenFullscreenReview,
                    modifier = Modifier.testTag("tutorial_open_fullscreen_review_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.OpenInFull,
                        contentDescription = stringResource(R.string.tutorial_open_fullscreen_review_cd),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            if (!compact) {
                IconButton(
                    onClick = onEditImage,
                    modifier = Modifier.testTag("tutorial_edit_image_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.AutoFixHigh,
                        contentDescription = "Edit Image",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                }
                if (hasArtifact) {
                    IconButton(
                        onClick = onOpenInFiles,
                        modifier = Modifier.testTag("tutorial_inspect_in_files_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.FolderOpen,
                            contentDescription = "Open in Files",
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }

            IconButton(
                onClick = onDeleteSlide,
                modifier = Modifier.testTag("tutorial_delete_step_button"),
            ) {
                Icon(
                    imageVector = Icons.Filled.Delete,
                    contentDescription = "Delete step",
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(20.dp),
                )
            }

            if (compact) {
                Box {
                    IconButton(
                        onClick = { menuExpanded = true },
                        modifier = Modifier.testTag("slide_map_more_menu_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.MoreVert,
                            contentDescription = stringResource(R.string.slide_map_more_actions_cd),
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                    ) {
                        if (onOpenFullscreenReview != null) {
                            DropdownMenuItem(
                                text = { Text("Fullscreen review") },
                                leadingIcon = { Icon(Icons.Filled.OpenInFull, contentDescription = null) },
                                onClick = {
                                    menuExpanded = false
                                    onOpenFullscreenReview()
                                },
                                modifier = Modifier.testTag("tutorial_open_fullscreen_review_button"),
                            )
                        }
                        DropdownMenuItem(
                            text = { Text("Edit image") },
                            leadingIcon = { Icon(Icons.Filled.AutoFixHigh, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                onEditImage()
                            },
                            modifier = Modifier.testTag("tutorial_edit_image_button"),
                        )
                        if (hasArtifact) {
                            DropdownMenuItem(
                                text = { Text("Open in Files") },
                                leadingIcon = { Icon(Icons.Filled.FolderOpen, contentDescription = null) },
                                onClick = {
                                    menuExpanded = false
                                    onOpenInFiles()
                                },
                                modifier = Modifier.testTag("tutorial_inspect_in_files_button"),
                            )
                        }
                        if (onSwitchToRecord != null && liveCapture != null) {
                            DropdownMenuItem(
                                text = { Text("Switch to Record") },
                                onClick = {
                                    menuExpanded = false
                                    onSwitchToRecord()
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Floating circular Layers button (Google Maps style) with active layer count badge.
 */
@Composable
internal fun SlideMapLayersFab(
    visibleLayerCount: Int,
    expanded: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier) {
        Surface(
            shape = CircleShape,
            color = if (expanded) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surface.copy(alpha = 0.94f)
            },
            tonalElevation = 4.dp,
            shadowElevation = 6.dp,
            border = BorderStroke(
                width = 1.dp,
                color = if (expanded) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.75f)
                },
            ),
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .clickable(onClick = onClick)
                .testTag("slide_map_layers_fab"),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Filled.Layers,
                    contentDescription = stringResource(R.string.slide_map_layers_fab_cd),
                    tint = if (expanded) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    modifier = Modifier.size(22.dp),
                )
            }
        }
        if (visibleLayerCount > 0 && !expanded) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .size(18.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = visibleLayerCount.toString(),
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                }
            }
        }
    }
}

/**
 * Floating Google Maps-style "Map layers" card allowing independent visibility
 * toggles for Free Zones, Spotlight, and Cutouts — state persists across slides.
 */
@Composable
internal fun SlideMapLayersPickerCard(
    visible: Boolean,
    layersState: SlideReviewLayersState,
    freeZoneCount: Int,
    hasSpotlight: Boolean,
    cutoutCount: Int,
    onToggleLayerVisibility: (SlideMapLayer) -> Unit,
    onSelectActiveLayer: (SlideMapLayer) -> Unit,
    onToggleDimBackdrop: (Boolean) -> Unit,
    onSetAllVisible: (Boolean) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn() + expandVertically(expandFrom = Alignment.Top),
        exit = fadeOut() + shrinkVertically(shrinkTowards = Alignment.Top),
        modifier = modifier,
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.97f),
            tonalElevation = 6.dp,
            shadowElevation = 10.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier
                .widthIn(min = 248.dp, max = 304.dp)
                .testTag("slide_map_layers_picker"),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Layers,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = stringResource(R.string.slide_map_layers_title),
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("slide_map_layers_close_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = stringResource(R.string.slide_map_layers_close_cd),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }

                // Visual layer tiles (Google Maps inspired)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    MapLayerTileCard(
                        title = stringResource(R.string.slide_map_layer_free_zones),
                        badge = if (freeZoneCount > 0) "$freeZoneCount" else null,
                        icon = Icons.Filled.CropFree,
                        accent = MaterialTheme.colorScheme.secondary,
                        isVisible = layersState.showFreeZones,
                        isActive = layersState.showFreeZones && layersState.activeLayer == SlideMapLayer.FREE_ZONES,
                        onToggleVisibility = { onToggleLayerVisibility(SlideMapLayer.FREE_ZONES) },
                        onSelectEdit = { onSelectActiveLayer(SlideMapLayer.FREE_ZONES) },
                        tagPrefix = "map_layer_tile_free_zones",
                        modifier = Modifier.weight(1f),
                    )
                    MapLayerTileCard(
                        title = stringResource(R.string.slide_map_layer_spotlight),
                        badge = if (hasSpotlight) "1" else null,
                        icon = Icons.Filled.CenterFocusStrong,
                        accent = MaterialTheme.colorScheme.primary,
                        isVisible = layersState.showSpotlight,
                        isActive = layersState.showSpotlight && layersState.activeLayer == SlideMapLayer.SPOTLIGHT,
                        onToggleVisibility = { onToggleLayerVisibility(SlideMapLayer.SPOTLIGHT) },
                        onSelectEdit = { onSelectActiveLayer(SlideMapLayer.SPOTLIGHT) },
                        tagPrefix = "map_layer_tile_spotlight",
                        modifier = Modifier.weight(1f),
                    )
                    MapLayerTileCard(
                        title = stringResource(R.string.slide_map_layer_cutouts),
                        badge = if (cutoutCount > 0) "$cutoutCount" else null,
                        icon = Icons.Filled.PersonSearch,
                        accent = MaterialTheme.colorScheme.tertiary,
                        isVisible = layersState.showCutouts,
                        isActive = layersState.showCutouts && layersState.activeLayer == SlideMapLayer.CUTOUTS,
                        onToggleVisibility = { onToggleLayerVisibility(SlideMapLayer.CUTOUTS) },
                        onSelectEdit = { onSelectActiveLayer(SlideMapLayer.CUTOUTS) },
                        tagPrefix = "map_layer_tile_cutouts",
                        modifier = Modifier.weight(1f),
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = stringResource(R.string.slide_map_dim_backdrop),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(
                        checked = layersState.dimSpotlightBackdrop,
                        onCheckedChange = onToggleDimBackdrop,
                        enabled = layersState.showSpotlight,
                        modifier = Modifier.testTag("slide_map_dim_backdrop_switch"),
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                ) {
                    TextButton(
                        onClick = { onSetAllVisible(false) },
                        enabled = layersState.visibleCount > 0,
                        modifier = Modifier.testTag("slide_map_hide_all_layers_button"),
                    ) {
                        Text(stringResource(R.string.slide_map_layers_hide_all))
                    }
                    TextButton(
                        onClick = { onSetAllVisible(true) },
                        enabled = layersState.visibleCount < SlideMapLayer.entries.size,
                        modifier = Modifier.testTag("slide_map_show_all_layers_button"),
                    ) {
                        Text(stringResource(R.string.slide_map_layers_show_all))
                    }
                }
            }
        }
    }
}

@Composable
private fun MapLayerTileCard(
    title: String,
    badge: String?,
    icon: ImageVector,
    accent: Color,
    isVisible: Boolean,
    isActive: Boolean,
    onToggleVisibility: () -> Unit,
    onSelectEdit: () -> Unit,
    tagPrefix: String,
    modifier: Modifier = Modifier,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = modifier,
    ) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = when {
                isActive -> accent.copy(alpha = 0.22f)
                isVisible -> accent.copy(alpha = 0.12f)
                else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
            },
            border = BorderStroke(
                width = if (isActive) 2.dp else 1.dp,
                color = when {
                    isActive -> accent
                    isVisible -> accent.copy(alpha = 0.55f)
                    else -> MaterialTheme.colorScheme.outlineVariant
                },
            ),
            modifier = Modifier
                .fillMaxWidth()
                .minimumInteractiveComponentSize()
                .clip(RoundedCornerShape(14.dp))
                .clickable(onClick = onToggleVisibility)
                .testTag("${tagPrefix}_toggle"),
        ) {
            Box(
                modifier = Modifier.padding(vertical = 10.dp, horizontal = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = stringResource(
                            if (isVisible) R.string.slide_map_layer_visible_cd else R.string.slide_map_layer_hidden_cd,
                            title,
                        ),
                        tint = if (isVisible) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp),
                    )
                    Text(
                        text = title,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = if (isVisible) FontWeight.SemiBold else FontWeight.Normal,
                        ),
                        color = if (isVisible) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                // Small eye indicator top-right
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(end = 2.dp)
                        .size(16.dp)
                        .clip(CircleShape)
                        .background(if (isVisible) accent else MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (isVisible) Icons.Filled.Visibility else Icons.Filled.VisibilityOff,
                        contentDescription = null,
                        tint = if (isVisible) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(10.dp),
                    )
                }

                if (badge != null) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f),
                        modifier = Modifier.align(Alignment.TopStart),
                    ) {
                        Text(
                            text = badge,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = if (isVisible) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                        )
                    }
                }
            }
        }

        // Tiny pill to promote this layer as active drag tool
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = if (isActive) accent else Color.Transparent,
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onSelectEdit)
                .testTag("${tagPrefix}_edit"),
        ) {
            Text(
                text = if (isActive) {
                    stringResource(R.string.slide_map_layer_editing)
                } else {
                    stringResource(R.string.slide_map_layer_tap_to_edit)
                },
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                ),
                color = if (isActive) Color.White else MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            )
        }
    }
}

/**
 * Floating bottom-left legend pill telling the user what canvas drag gestures currently affect.
 */
@Composable
internal fun SlideMapActiveToolPill(
    isPanMode: Boolean,
    layersState: SlideReviewLayersState,
    freeZoneCount: Int,
    cutoutCount: Int,
    hasSpotlight: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val activeVisible = layersState.isVisible(layersState.activeLayer)
    val label: String
    val icon: ImageVector
    val accent: Color
    when {
        isPanMode -> {
            label = stringResource(R.string.slide_map_pan_active_pill)
            icon = Icons.Filled.PanTool
            accent = MaterialTheme.colorScheme.primary
        }
        !activeVisible || layersState.visibleCount == 0 -> {
            label = stringResource(R.string.slide_map_no_layer_pill)
            icon = Icons.Filled.VisibilityOff
            accent = MaterialTheme.colorScheme.onSurfaceVariant
        }
        layersState.activeLayer == SlideMapLayer.FREE_ZONES -> {
            label = if (freeZoneCount > 0) "Free Zones ($freeZoneCount)" else "Free Zones"
            icon = Icons.Filled.CropFree
            accent = MaterialTheme.colorScheme.secondary
        }
        layersState.activeLayer == SlideMapLayer.SPOTLIGHT -> {
            label = if (hasSpotlight) "Spotlight (1)" else "Spotlight"
            icon = Icons.Filled.CenterFocusStrong
            accent = MaterialTheme.colorScheme.primary
        }
        else -> {
            label = if (cutoutCount > 0) "Cutouts ($cutoutCount)" else "Cutouts"
            icon = Icons.Filled.PersonSearch
            accent = MaterialTheme.colorScheme.tertiary
        }
    }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
        tonalElevation = 3.dp,
        shadowElevation = 4.dp,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
            .testTag("slide_map_active_tool_pill"),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(14.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
            )
        }
    }
}
