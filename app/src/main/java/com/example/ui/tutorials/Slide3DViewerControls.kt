package com.example.ui.tutorials

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FilterAlt
import androidx.compose.material.icons.filled.OpenWith
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.CropRotate
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.capture.Slide3DInteractionMode
import com.example.capture.SlideCamera3D
import com.example.capture.SlideSpatial
import com.example.capture.SlideSpatialLayoutMode
import com.example.data.local.TutorialStepEntity
import java.io.File
import kotlin.math.roundToInt

@Composable
internal fun Slide3DControlBar(
    interactionMode: Slide3DInteractionMode,
    layoutMode: SlideSpatialLayoutMode,
    hideFiltered: Boolean,
    isFilterActive: Boolean,
    hasAnyCustomOffsets: Boolean,
    camera: SlideCamera3D,
    showInspectorToggle: Boolean,
    isInspectorOpen: Boolean,
    onInteractionModeChange: (Slide3DInteractionMode) -> Unit,
    onLayoutModeToggle: () -> Unit,
    onHideFilteredToggle: () -> Unit,
    onResetView: () -> Unit,
    onFrontView: () -> Unit,
    onTopView: () -> Unit,
    onRequestResetAllOffsets: () -> Unit,
    onToggleInspector: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Orbit / Move segmented pill
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.88f),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ModePillSegment(
                    label = stringResource(R.string.slide_3d_mode_orbit),
                    icon = Icons.Filled.CropRotate,
                    selected = interactionMode == Slide3DInteractionMode.ORBIT,
                    selectedColor = MaterialTheme.colorScheme.primary,
                    onSelectedTextColor = MaterialTheme.colorScheme.onPrimary,
                    testTag = "slide_3d_mode_orbit",
                    onClick = { onInteractionModeChange(Slide3DInteractionMode.ORBIT) },
                )
                ModePillSegment(
                    label = stringResource(R.string.slide_3d_mode_move),
                    icon = Icons.Filled.OpenWith,
                    selected = interactionMode == Slide3DInteractionMode.MOVE_CARD,
                    selectedColor = MaterialTheme.colorScheme.secondary,
                    onSelectedTextColor = MaterialTheme.colorScheme.onSecondary,
                    testTag = "slide_3d_mode_move",
                    onClick = { onInteractionModeChange(Slide3DInteractionMode.MOVE_CARD) },
                )
            }
        }

        // Auto / Manual layout toggle
        FilterChip(
            selected = layoutMode == SlideSpatialLayoutMode.AUTO_SPREAD,
            onClick = onLayoutModeToggle,
            label = {
                Text(
                    if (layoutMode == SlideSpatialLayoutMode.AUTO_SPREAD) {
                        stringResource(R.string.slide_3d_layout_auto)
                    } else {
                        stringResource(R.string.slide_3d_layout_manual)
                    },
                )
            },
            leadingIcon = {
                Icon(Icons.Filled.ViewInAr, contentDescription = null, modifier = Modifier.size(16.dp))
            },
            colors = FilterChipDefaults.filterChipColors(
                selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f),
                selectedLabelColor = MaterialTheme.colorScheme.primary,
                labelColor = Color.White.copy(alpha = 0.85f),
            ),
            border = FilterChipDefaults.filterChipBorder(
                enabled = true,
                selected = layoutMode == SlideSpatialLayoutMode.AUTO_SPREAD,
                borderColor = Color.White.copy(alpha = 0.22f),
                selectedBorderColor = MaterialTheme.colorScheme.primary,
            ),
            modifier = Modifier.testTag("slide_3d_layout_toggle"),
        )

        if (isFilterActive) {
            FilterChip(
                selected = hideFiltered,
                onClick = onHideFilteredToggle,
                label = {
                    Text(
                        if (hideFiltered) {
                            stringResource(R.string.slide_3d_hide_filtered)
                        } else {
                            stringResource(R.string.slide_3d_dim_filtered)
                        },
                    )
                },
                leadingIcon = {
                    Icon(Icons.Filled.FilterAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.30f),
                    selectedLabelColor = Color.White,
                    labelColor = Color.White.copy(alpha = 0.8f),
                ),
                modifier = Modifier.testTag("slide_3d_hide_filtered_toggle"),
            )
        }

        // Camera presets
        TextButton(
            onClick = onFrontView,
            modifier = Modifier.testTag("slide_3d_camera_front"),
        ) {
            Text(stringResource(R.string.slide_3d_view_front), color = Color.White.copy(alpha = 0.86f))
        }
        TextButton(
            onClick = onTopView,
            modifier = Modifier.testTag("slide_3d_camera_top"),
        ) {
            Text(stringResource(R.string.slide_3d_view_top), color = Color.White.copy(alpha = 0.86f))
        }
        TextButton(
            onClick = onResetView,
            modifier = Modifier.testTag("slide_3d_camera_reset"),
        ) {
            Icon(
                Icons.Filled.Refresh,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(4.dp))
            Text(stringResource(R.string.slide_3d_reset_view), color = MaterialTheme.colorScheme.primary)
        }

        if (hasAnyCustomOffsets) {
            TextButton(
                onClick = onRequestResetAllOffsets,
                modifier = Modifier.testTag("slide_3d_reset_all_offsets"),
            ) {
                Icon(
                    Icons.Filled.RestartAlt,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(4.dp))
                Text(stringResource(R.string.slide_3d_reset_all_offsets), color = MaterialTheme.colorScheme.secondary)
            }
        }

        if (showInspectorToggle) {
            IconButton(
                onClick = onToggleInspector,
                modifier = Modifier.testTag("slide_3d_inspector_toggle"),
            ) {
                Icon(
                    imageVector = Icons.Filled.Tune,
                    contentDescription = stringResource(R.string.slide_3d_panel_title),
                    tint = if (isInspectorOpen) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.8f),
                    modifier = Modifier.size(20.dp),
                )
            }
        }

        // Compact camera telemetry chip
        Surface(
            shape = RoundedCornerShape(6.dp),
            color = Color.Black.copy(alpha = 0.45f),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f)),
        ) {
            Text(
                text = "Y ${camera.yawDeg.roundToInt()}° · P ${camera.pitchDeg.roundToInt()}° · ${(camera.zoom * 100).roundToInt()}%",
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.68f),
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
            )
        }
    }
}

@Composable
private fun ModePillSegment(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    selectedColor: Color,
    onSelectedTextColor: Color,
    testTag: String,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(9.dp),
        color = if (selected) selectedColor else Color.Transparent,
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(9.dp))
            .clickable(onClick = onClick)
            .testTag(testTag),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) onSelectedTextColor else Color.White.copy(alpha = 0.82f),
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = if (selected) onSelectedTextColor else Color.White.copy(alpha = 0.82f),
                maxLines = 1,
            )
        }
    }
}

@Composable
internal fun Slide3DDepthRail(
    dzValue: Int,
    onPreviewDz: (Int) -> Unit,
    onCommitDz: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val clamped = SlideSpatial.clamp(dzValue)
    var trackHeightPx by remember { mutableFloatStateOf(1f) }
    var dragAccumulator by remember { mutableFloatStateOf(clamped.toFloat()) }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.90f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.45f)),
        modifier = modifier
            .width(52.dp)
            .testTag("slide_3d_depth_rail"),
    ) {
        Column(
            modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = stringResource(R.string.slide_3d_depth_label),
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.tertiary,
            )
            Box(
                modifier = Modifier
                    .width(44.dp)
                    .height(160.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .onSizeChanged { trackHeightPx = it.height.toFloat().coerceAtLeast(1f) }
                    .pointerInput(Unit) {
                        detectVerticalDragGestures(
                            onDragStart = {
                                dragAccumulator = clamped.toFloat()
                            },
                            onDragEnd = {
                                onCommitDz(SlideSpatial.clamp(dragAccumulator.roundToInt()))
                            },
                            onDragCancel = {
                                onCommitDz(SlideSpatial.clamp(dragAccumulator.roundToInt()))
                            },
                            onVerticalDrag = { change, dragAmount ->
                                change.consume()
                                val deltaUnits = (-dragAmount / trackHeightPx) * (SlideSpatial.MAX - SlideSpatial.MIN)
                                dragAccumulator = (dragAccumulator + deltaUnits).coerceIn(
                                    SlideSpatial.MIN.toFloat(),
                                    SlideSpatial.MAX.toFloat(),
                                )
                                onPreviewDz(SlideSpatial.clamp(dragAccumulator.roundToInt()))
                            },
                        )
                    },
                contentAlignment = Alignment.Center,
            ) {
                val fraction = (clamped - SlideSpatial.MIN).toFloat() / (SlideSpatial.MAX - SlideSpatial.MIN).toFloat()
                Surface(
                    shape = CircleShape,
                    color = Color.White.copy(alpha = 0.16f),
                    modifier = Modifier
                        .width(4.dp)
                        .fillMaxHeight(),
                ) {}
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = (fraction * 140f).dp)
                        .size(20.dp)
                        .clip(CircleShape),
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.tertiary,
                        border = BorderStroke(2.dp, Color.White),
                        modifier = Modifier.fillMaxSize(),
                    ) {}
                }
            }
            Text(
                text = if (clamped > 0) "+$clamped" else clamped.toString(),
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.tertiary,
                maxLines = 1,
            )
        }
    }
}

@Composable
internal fun Slide3DBottomHud(
    selectedStep: TutorialStepEntity?,
    selectedIndex: Int,
    displayDx: Int,
    displayDy: Int,
    displayDz: Int,
    interactionMode: Slide3DInteractionMode,
    canUndo: Boolean,
    onUndo: () -> Unit,
    onCenterSelected: () -> Unit,
    onToggleMoveMode: () -> Unit,
    onOpenSelectedSlide: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AnimatedVisibility(visible = canUndo, enter = fadeIn(), exit = fadeOut()) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.94f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.55f)),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "Moved slide in 3D",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                    )
                    TextButton(
                        onClick = onUndo,
                        modifier = Modifier.testTag("slide_3d_undo_button"),
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.Undo,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            stringResource(R.string.slide_3d_undo),
                            color = MaterialTheme.colorScheme.secondary,
                        )
                    }
                }
            }
        }

        if (selectedStep != null) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f),
                border = BorderStroke(
                    1.dp,
                    if (interactionMode == Slide3DInteractionMode.MOVE_CARD) {
                        MaterialTheme.colorScheme.secondary.copy(alpha = 0.65f)
                    } else {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.40f)
                    },
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("slide_3d_selected_hud"),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = MaterialTheme.colorScheme.primary,
                            ) {
                                Text(
                                    text = "#${selectedIndex + 1}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                                )
                            }
                            SlideOutlineBadge(
                                outlineLevel = selectedStep.outlineLevel,
                                isDivider = selectedStep.isDivider,
                                darkBackdrop = true,
                            )
                            Text(
                                text = selectedStep.stepTitle,
                                style = MaterialTheme.typography.titleSmall,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            text = SlideSpatial.formatCompact(displayDx, displayDy, displayDz),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (interactionMode == Slide3DInteractionMode.MOVE_CARD) {
                                MaterialTheme.colorScheme.secondary
                            } else {
                                Color.White.copy(alpha = 0.70f)
                            },
                            modifier = Modifier.testTag("slide_3d_selected_coords"),
                        )
                    }

                    IconButton(
                        onClick = onCenterSelected,
                        modifier = Modifier.testTag("slide_3d_center_button"),
                    ) {
                        Icon(
                            Icons.Filled.CenterFocusStrong,
                            contentDescription = stringResource(R.string.slide_3d_center_card),
                            tint = Color.White,
                            modifier = Modifier.size(20.dp),
                        )
                    }

                    IconButton(
                        onClick = onToggleMoveMode,
                        modifier = Modifier.testTag("slide_3d_quick_move_button"),
                    ) {
                        Icon(
                            Icons.Filled.OpenWith,
                            contentDescription = stringResource(R.string.slide_3d_mode_move),
                            tint = if (interactionMode == Slide3DInteractionMode.MOVE_CARD) {
                                MaterialTheme.colorScheme.secondary
                            } else {
                                Color.White
                            },
                            modifier = Modifier.size(20.dp),
                        )
                    }

                    Button(
                        onClick = onOpenSelectedSlide,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                        modifier = Modifier.testTag("slide_3d_open_slide_button"),
                    ) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.slide_3d_open_slide))
                    }
                }
            }
        }

        Text(
            text = if (interactionMode == Slide3DInteractionMode.MOVE_CARD) {
                stringResource(R.string.slide_3d_hint_move)
            } else {
                stringResource(R.string.slide_3d_hint_orbit)
            },
            style = MaterialTheme.typography.labelSmall,
            color = Color.White.copy(alpha = 0.52f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun Slide3DInspectorRail(
    step: TutorialStepEntity,
    slideIndex: Int,
    breadcrumb: List<String>,
    dx: Int,
    dy: Int,
    dz: Int,
    cacheBustToken: Long,
    resolveImageFile: (String) -> File,
    onPreviewChange: (Int, Int, Int) -> Unit,
    onCommit: (Int, Int, Int) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val imageFile = remember(step.imageRelativePath) { resolveImageFile(step.imageRelativePath) }
    val req = remember(imageFile, step.id, cacheBustToken) {
        ImageRequest.Builder(context)
            .data(imageFile)
            .size(480)
            .memoryCacheKey("${imageFile.absolutePath}_${step.id}_${cacheBustToken}_3d")
            .build()
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.94f),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
        modifier = modifier
            .width(276.dp)
            .fillMaxHeight()
            .testTag("slide_3d_inspector_rail"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Slide #${slideIndex + 1}",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                )
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.testTag("slide_3d_inspector_close"),
                ) {
                    Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.slideshow_close), tint = Color.White)
                }
            }

            AsyncImage(
                model = req,
                contentDescription = step.stepTitle,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 10f)
                    .clip(RoundedCornerShape(10.dp)),
            )

            if (breadcrumb.isNotEmpty()) {
                Text(
                    text = breadcrumb.joinToString(" › "),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Text(
                text = step.stepTitle,
                style = MaterialTheme.typography.titleSmall,
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            StepSpatialEditorPanel(
                dx = dx,
                dy = dy,
                dz = dz,
                onPreviewChange = onPreviewChange,
                onCommit = onCommit,
                defaultExpanded = true,
                darkSurface = true,
                showHeaderToggle = false,
            )
        }
    }
}

@Composable
internal fun ResetAllSpatialOffsetsDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.slide_3d_reset_all_title)) },
        text = { Text(stringResource(R.string.slide_3d_reset_all_desc)) },
        confirmButton = {
            Button(
                onClick = onConfirm,
                modifier = Modifier.testTag("slide_3d_reset_all_confirm"),
            ) {
                Text(stringResource(R.string.slide_3d_reset_all_offsets))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.slideshow_close))
            }
        },
    )
}
