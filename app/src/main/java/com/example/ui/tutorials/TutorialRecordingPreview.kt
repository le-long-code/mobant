package com.example.ui.tutorials

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.capture.LiveCaptureState
import com.example.capture.LiveCaptureStatus
import com.example.data.local.TutorialStepEntity
import java.io.File
import kotlinx.coroutines.launch

@Composable
internal fun LastScreenshotHeroPreview(
    step: TutorialStepEntity?,
    latestStep: TutorialStepEntity?,
    liveCapture: LiveCaptureState,
    isViewingLatest: Boolean,
    flashActive: Boolean,
    isSidebar: Boolean,
    isUltraNarrow: Boolean,
    cacheBustToken: Long,
    resolveImageFile: (String) -> File,
    onReturnToLatest: () -> Unit,
    onToggleInclude: (TutorialStepEntity) -> Unit,
    onDelete: (TutorialStepEntity) -> Unit,
    onOpenInEdit: (TutorialStepEntity) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val borderColor by animateColorAsState(
        targetValue = when {
            flashActive -> MaterialTheme.colorScheme.secondary
            liveCapture.status == LiveCaptureStatus.CAPTURING && isViewingLatest -> MaterialTheme.colorScheme.primary
            liveCapture.status == LiveCaptureStatus.PAUSED -> MaterialTheme.colorScheme.tertiary
            !isViewingLatest -> MaterialTheme.colorScheme.secondary
            else -> MaterialTheme.colorScheme.outlineVariant
        },
        animationSpec = tween(durationMillis = 220),
        label = "hero_preview_border",
    )
    val borderWidth = if (flashActive || (liveCapture.isActive && isViewingLatest)) 2.dp else 1.dp

    Surface(
        shape = RoundedCornerShape(if (isSidebar) 14.dp else 18.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        border = BorderStroke(borderWidth, borderColor),
        modifier = modifier.testTag("recording_hero_preview"),
    ) {
        if (step == null) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    imageVector = Icons.Filled.CenterFocusStrong,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                    modifier = Modifier.size(if (isSidebar) 32.dp else 44.dp),
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = if (liveCapture.isActive) {
                        stringResource(R.string.tutorial_waiting_first_frame)
                    } else {
                        stringResource(R.string.tutorial_empty_record_hint)
                    },
                    style = if (isSidebar) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        } else {
            val imageFile = remember(step.imageRelativePath) { resolveImageFile(step.imageRelativePath) }
            val imageRequest = remember(imageFile, step.id, cacheBustToken) {
                ImageRequest.Builder(context)
                    .data(imageFile)
                    .memoryCacheKey("${imageFile.absolutePath}_${step.id}_$cacheBustToken")
                    .diskCacheKey("${imageFile.absolutePath}_${step.id}_$cacheBustToken")
                    .build()
            }

            Box(modifier = Modifier.fillMaxSize()) {
                AsyncImage(
                    model = imageRequest,
                    contentDescription = "#${step.orderIndex + 1}",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .alpha(if (step.isIncluded) 1f else 0.45f)
                        .padding(if (isSidebar) 2.dp else 6.dp),
                )

                // Top-left: crisp index-only badge (#N + LIVE/PINNED)
                Row(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = if (isViewingLatest && liveCapture.isActive) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.surface.copy(alpha = 0.88f)
                        },
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                    ) {
                        Text(
                            text = "#${step.orderIndex + 1}",
                            style = (if (isSidebar) MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleMedium)
                                .copy(fontWeight = FontWeight.Bold),
                            color = if (isViewingLatest && liveCapture.isActive) {
                                MaterialTheme.colorScheme.onPrimary
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            modifier = Modifier
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                                .testTag("recording_hero_index_badge"),
                        )
                    }

                    if (!isViewingLatest) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer,
                        ) {
                            Text(
                                text = stringResource(R.string.tutorial_pinned_badge),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                            )
                        }
                    } else if (!step.isIncluded) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                        ) {
                            Text(
                                text = stringResource(R.string.tutorial_hidden_badge),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                            )
                        }
                    }
                }

                // Top-right: 1-tap return to latest when inspecting an older thumbnail
                if (!isViewingLatest && latestStep != null) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(4.dp)
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(onClick = onReturnToLatest)
                            .testTag("recording_return_latest_button"),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            if (liveCapture.isActive) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.onPrimary),
                                )
                            }
                            Text(
                                text = "${stringResource(R.string.tutorial_live_badge)} #${latestStep.orderIndex + 1}",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onPrimary,
                                maxLines = 1,
                            )
                        }
                    }
                }

                // Bottom-right: lightweight quick actions (exclude/delete/edit) without clutter
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.86f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = { onToggleInclude(step) },
                            modifier = Modifier.testTag("recording_hero_toggle_include"),
                        ) {
                            Icon(
                                imageVector = if (step.isIncluded) Icons.Filled.Visibility else Icons.Filled.VisibilityOff,
                                contentDescription = stringResource(R.string.tutorial_cd_toggle_include),
                                tint = if (step.isIncluded) {
                                    MaterialTheme.colorScheme.onSurface
                                } else {
                                    MaterialTheme.colorScheme.error
                                },
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        if (!isUltraNarrow) {
                            IconButton(
                                onClick = { onDelete(step) },
                                modifier = Modifier.testTag("recording_hero_delete"),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.DeleteOutline,
                                    contentDescription = stringResource(R.string.tutorial_cd_delete_frame),
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                        if (!isSidebar || !liveCapture.isActive) {
                            IconButton(
                                onClick = { onOpenInEdit(step) },
                                modifier = Modifier.testTag("recording_hero_open_edit"),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Edit,
                                    contentDescription = stringResource(R.string.tutorial_cd_open_in_edit),
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun ThumbnailGridPane(
    steps: List<TutorialStepEntity>,
    latestStepId: Long?,
    inspectedStepId: Long?,
    newestFirst: Boolean,
    columns: Int,
    squareTiles: Boolean,
    isSidebar: Boolean,
    cacheBustToken: Long,
    resolveImageFile: (String) -> File,
    onToggleSort: () -> Unit,
    onSelectStep: (TutorialStepEntity) -> Unit,
    modifier: Modifier = Modifier,
) {
    val gridState = rememberLazyGridState()
    val coroutineScope = rememberCoroutineScope()

    LaunchedEffect(steps.size, latestStepId, newestFirst) {
        if (steps.isNotEmpty()) {
            val target = if (newestFirst) 0 else steps.lastIndex
            gridState.animateScrollToItem(target)
        }
    }

    val isAwayFromLatest by remember(steps.size, newestFirst) {
        derivedStateOf {
            if (steps.isEmpty()) false
            else if (newestFirst) gridState.firstVisibleItemIndex > 0
            else (gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) < steps.lastIndex
        }
    }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(if (isSidebar) 4.dp else 8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (isSidebar) "#${steps.size}" else "Past (${steps.size})",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 2.dp),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (isAwayFromLatest && steps.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                coroutineScope.launch {
                                    gridState.animateScrollToItem(if (newestFirst) 0 else steps.lastIndex)
                                }
                            }
                            .testTag("recording_jump_latest_thumb"),
                    ) {
                        Text(
                            text = "#${steps.maxOf { it.orderIndex + 1 }}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                        )
                    }
                }
                IconButton(
                    onClick = onToggleSort,
                    modifier = Modifier.testTag("recording_sort_thumbs_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.SwapVert,
                        contentDescription = stringResource(R.string.tutorial_cd_toggle_sort),
                        tint = if (newestFirst) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }

        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            state = gridState,
            verticalArrangement = Arrangement.spacedBy(if (isSidebar) 6.dp else 8.dp),
            horizontalArrangement = Arrangement.spacedBy(if (isSidebar) 6.dp else 8.dp),
            contentPadding = PaddingValues(bottom = 4.dp),
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .testTag("recording_thumbnails_grid"),
        ) {
            items(steps, key = { it.id }) { step ->
                RecordingThumbnailTile(
                    step = step,
                    isLatest = step.id == latestStepId,
                    isInspected = step.id == inspectedStepId,
                    aspectRatio = if (squareTiles) 1f else 4f / 3f,
                    imageFile = resolveImageFile(step.imageRelativePath),
                    cacheBustToken = cacheBustToken,
                    onClick = { onSelectStep(step) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
internal fun HorizontalThumbnailStrip(
    steps: List<TutorialStepEntity>,
    latestStepId: Long?,
    inspectedStepId: Long?,
    newestFirst: Boolean,
    cacheBustToken: Long,
    resolveImageFile: (String) -> File,
    onToggleSort: () -> Unit,
    onSelectStep: (TutorialStepEntity) -> Unit,
) {
    val listState = rememberLazyListState()
    LaunchedEffect(steps.size, latestStepId, newestFirst) {
        if (steps.isNotEmpty()) {
            listState.animateScrollToItem(if (newestFirst) 0 else steps.lastIndex)
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Past (${steps.size})",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            IconButton(
                onClick = onToggleSort,
                modifier = Modifier.testTag("recording_sort_thumbs_button"),
            ) {
                Icon(
                    imageVector = Icons.Filled.SwapVert,
                    contentDescription = stringResource(R.string.tutorial_cd_toggle_sort),
                    tint = if (newestFirst) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
        }

        LazyRow(
            state = listState,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(horizontal = 2.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(88.dp)
                .testTag("recording_thumbnails_strip"),
        ) {
            items(steps, key = { it.id }) { step ->
                RecordingThumbnailTile(
                    step = step,
                    isLatest = step.id == latestStepId,
                    isInspected = step.id == inspectedStepId,
                    aspectRatio = 4f / 3f,
                    imageFile = resolveImageFile(step.imageRelativePath),
                    cacheBustToken = cacheBustToken,
                    onClick = { onSelectStep(step) },
                    modifier = Modifier.fillMaxHeight(),
                )
            }
        }
    }
}

@Composable
private fun RecordingThumbnailTile(
    step: TutorialStepEntity,
    isLatest: Boolean,
    isInspected: Boolean,
    aspectRatio: Float,
    imageFile: File,
    cacheBustToken: Long,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val thumbRequest = remember(imageFile, step.id, cacheBustToken) {
        ImageRequest.Builder(context)
            .data(imageFile)
            .memoryCacheKey("${imageFile.absolutePath}_${step.id}_$cacheBustToken")
            .diskCacheKey("${imageFile.absolutePath}_${step.id}_$cacheBustToken")
            .build()
    }
    val borderColor = when {
        isInspected -> MaterialTheme.colorScheme.primary
        isLatest -> MaterialTheme.colorScheme.secondary
        else -> MaterialTheme.colorScheme.outlineVariant
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(if (isInspected || isLatest) 2.dp else 1.dp, borderColor),
        modifier = modifier
            .aspectRatio(aspectRatio)
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .testTag("recording_thumb_${step.id}"),
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            AsyncImage(
                model = thumbRequest,
                contentDescription = "#${step.orderIndex + 1}",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(if (step.isIncluded) 1f else 0.42f),
            )

            // Index badge ONLY — zero generated titles or reorder clutter
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = if (isInspected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.surface.copy(alpha = 0.88f)
                },
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(5.dp),
            ) {
                Text(
                    text = "#${step.orderIndex + 1}",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = if (isInspected) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                )
            }

            if (!step.isIncluded) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(5.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.VisibilityOff,
                        contentDescription = stringResource(R.string.tutorial_hidden_badge),
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier
                            .padding(3.dp)
                            .size(12.dp),
                    )
                }
            } else if (isLatest) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary),
                )
            }
        }
    }
}
