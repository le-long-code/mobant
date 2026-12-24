package com.example.ui.tutorials

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.CropFree
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.TutorialStepEntity
import java.io.File

@Composable
internal fun SlideshowBottomDock(
    steps: List<TutorialStepEntity>,
    currentStep: TutorialStepEntity,
    currentIndex: Int,
    isCompact: Boolean,
    showFilmstrip: Boolean,
    overlayMode: SlideshowOverlayMode,
    isAutoPlaying: Boolean,
    autoPlayIntervalMs: Long,
    autoPlayProgress: Float,
    loopPlayback: Boolean,
    cacheBustToken: Long,
    resolveImageFile: (String) -> File,
    onScrubStart: () -> Unit,
    onJumpToPage: (Int) -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onToggleAutoPlay: () -> Unit,
    onCycleSpeed: () -> Unit,
    onToggleLoop: () -> Unit,
    isEditingFreeZones: Boolean = false,
    editingZones: List<NormalizedFocusRect> = emptyList(),
    selectedZoneIndex: Int = 0,
    isDetectingSafeZones: Boolean = false,
    isCroppingBorders: Boolean = false,
    onStartManageZones: (() -> Unit)? = null,
    onSelectZone: (Int) -> Unit = {},
    onAddZone: () -> Unit = {},
    onRemoveSelectedZone: () -> Unit = {},
    onScaleSelectedZone: (Float) -> Unit = {},
    onFixOverlaps: () -> Unit = {},
    onDetectAutoZones: () -> Unit = {},
    onCropStepBorders: () -> Unit = {},
    onClearAllZones: () -> Unit = {},
    onDoneEditingZones: () -> Unit = {},
    canUndoZone: Boolean = false,
    canRedoZone: Boolean = false,
    onUndoZone: (() -> Unit)? = null,
    onRedoZone: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val totalSlides = steps.size
    val hasSpotlight = remember(currentStep.id, currentStep.focusX, currentStep.focusY, currentStep.focusWidth, currentStep.focusHeight) {
        NormalizedFocusRect.fromStep(currentStep) != null
    }
    val safeZoneCount = remember(
        currentStep.id,
        currentStep.safeZoneX,
        currentStep.safeZoneY,
        currentStep.safeZoneWidth,
        currentStep.safeZoneHeight,
        currentStep.extraSafeZonesJson,
    ) {
        NormalizedFocusRect.allSafeZonesFromStep(currentStep).size
    }
    val atLastSlide = currentIndex >= totalSlides - 1
    val compactBtnPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = Color(0xEB131A23),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
        contentColor = Color.White,
    ) {
        Column(
            modifier = Modifier.padding(
                horizontal = if (isCompact) 8.dp else 10.dp,
                vertical = if (isCompact) 4.dp else 6.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (isEditingFreeZones) {
                FreeZoneManagerPanel(
                    zones = editingZones,
                    selectedZoneIndex = selectedZoneIndex,
                    safeZoneStatus = currentStep.safeZoneStatus,
                    isDetecting = isDetectingSafeZones,
                    isCroppingBorders = isCroppingBorders,
                    onSelectZone = onSelectZone,
                    onAddZone = onAddZone,
                    onRemoveSelectedZone = onRemoveSelectedZone,
                    onScaleSelectedZone = onScaleSelectedZone,
                    onFixOverlaps = onFixOverlaps,
                    onDetectAuto = onDetectAutoZones,
                    onCropBorders = onCropStepBorders,
                    onClearAll = onClearAllZones,
                    darkSurface = true,
                    compact = true,
                    onDone = onDoneEditingZones,
                    onPrevSlide = if (totalSlides > 1) onPrev else null,
                    onNextSlide = if (totalSlides > 1) onNext else null,
                    canPrevSlide = currentIndex > 0,
                    canNextSlide = !atLastSlide || loopPlayback,
                    canUndo = canUndoZone,
                    canRedo = canRedoZone,
                    onUndo = onUndoZone,
                    onRedo = onRedoZone,
                )
                return@Column
            }

            if (isAutoPlaying) {
                LinearProgressIndicator(
                    progress = { autoPlayProgress.coerceIn(0f, 1f) },
                    color = MaterialTheme.colorScheme.secondary,
                    trackColor = Color.White.copy(alpha = 0.14f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.5.dp)
                        .clip(CircleShape)
                        .testTag("slideshow_autoplay_progress"),
                )
            }

            SlideshowScrubberBar(
                steps = steps,
                currentIndex = currentIndex,
                showEndButtons = !isCompact,
                onScrubStart = onScrubStart,
                onScrubJump = onJumpToPage,
                onJumpFirst = { onJumpToPage(0) },
                onJumpLast = { onJumpToPage(totalSlides - 1) },
            )

            if (showFilmstrip) {
                SlideshowFilmstripRibbon(
                    steps = steps,
                    currentIndex = currentIndex,
                    cacheBustToken = cacheBustToken,
                    resolveImageFile = resolveImageFile,
                    onSelectSlide = onJumpToPage,
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = currentStep.stepTitle,
                    style = MaterialTheme.typography.titleSmall,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("slideshow_step_title"),
                )
                if (!isCompact) {
                    val showFreeZonesBadge = overlayMode == SlideshowOverlayMode.FREE_ZONES && safeZoneCount > 0
                    val showSpotlightBadge = overlayMode == SlideshowOverlayMode.SPOTLIGHT && hasSpotlight
                    if (showFreeZonesBadge || showSpotlightBadge) {
                        val badgeAccent = if (showFreeZonesBadge) {
                            MaterialTheme.colorScheme.secondary
                        } else {
                            MaterialTheme.colorScheme.primary
                        }
                        val badgeClickableModifier = if (showFreeZonesBadge && onStartManageZones != null) {
                            Modifier
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(6.dp))
                                .clickable(onClick = onStartManageZones)
                        } else {
                            Modifier
                        }
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = badgeAccent.copy(alpha = 0.22f),
                            modifier = badgeClickableModifier,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Icon(
                                    imageVector = if (showFreeZonesBadge) {
                                        Icons.Filled.CropFree
                                    } else {
                                        Icons.Filled.CenterFocusStrong
                                    },
                                    contentDescription = null,
                                    tint = badgeAccent,
                                    modifier = Modifier.size(12.dp),
                                )
                                Text(
                                    text = if (showFreeZonesBadge) {
                                        if (safeZoneCount > 1) {
                                            "$safeZoneCount Zones"
                                        } else {
                                            stringResource(R.string.slideshow_filter_free_zones)
                                        }
                                    } else {
                                        stringResource(R.string.slideshow_filter_spotlight)
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = badgeAccent,
                                )
                            }
                        }
                    }
                }
            }

            if (currentStep.actionInstruction.isNotBlank()) {
                Text(
                    text = currentStep.actionInstruction,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.80f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("slideshow_step_instruction"),
                )
            }

            // Compact Transport bar: Prev | Auto-Play + Speed + Loop | Next/Replay
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val compactTransport = isCompact || maxWidth < 400.dp
                val showKeyboardHint = !compactTransport && maxWidth >= 680.dp && totalSlides > 1
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (compactTransport) {
                        IconButton(
                            onClick = onPrev,
                            enabled = currentIndex > 0,
                            modifier = Modifier.testTag("slideshow_prev_button"),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(R.string.slideshow_previous),
                                tint = if (currentIndex > 0) Color.White else Color.White.copy(alpha = 0.35f),
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    } else {
                        OutlinedButton(
                            onClick = onPrev,
                            enabled = currentIndex > 0,
                            contentPadding = compactBtnPadding,
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = Color.White,
                                disabledContentColor = Color.White.copy(alpha = 0.35f),
                            ),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.28f)),
                            modifier = Modifier.testTag("slideshow_prev_button"),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = stringResource(R.string.slideshow_previous),
                                style = MaterialTheme.typography.labelMedium,
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        if (totalSlides > 1) {
                            FilledTonalIconButton(
                                onClick = onToggleAutoPlay,
                                modifier = Modifier.testTag("slideshow_autoplay_toggle_button"),
                            ) {
                                Icon(
                                    imageVector = if (isAutoPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                    contentDescription = stringResource(R.string.slideshow_auto_play_cd),
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = Color.White.copy(alpha = 0.12f),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable(onClick = onCycleSpeed)
                                    .testTag("slideshow_autoplay_speed_button"),
                            ) {
                                Text(
                                    text = "${autoPlayIntervalMs / 1000L}s",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                                )
                            }
                            if (!compactTransport) {
                                IconButton(
                                    onClick = onToggleLoop,
                                    modifier = Modifier.testTag("slideshow_loop_toggle_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Repeat,
                                        contentDescription = stringResource(R.string.slideshow_loop_cd),
                                        tint = if (loopPlayback) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.45f),
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                        }
                        if (showKeyboardHint) {
                            Text(
                                text = stringResource(R.string.slideshow_swipe_hint),
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.48f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 6.dp),
                            )
                        }
                    }

                    if (compactTransport) {
                        IconButton(
                            onClick = { if (atLastSlide && loopPlayback) onJumpToPage(0) else onNext() },
                            enabled = !atLastSlide || loopPlayback,
                            modifier = Modifier.testTag("slideshow_next_button"),
                        ) {
                            Icon(
                                imageVector = if (atLastSlide && loopPlayback) {
                                    Icons.Filled.Replay
                                } else {
                                    Icons.AutoMirrored.Filled.ArrowForward
                                },
                                contentDescription = stringResource(
                                    if (atLastSlide && loopPlayback) R.string.slideshow_replay else R.string.slideshow_next,
                                ),
                                tint = if (!atLastSlide || loopPlayback) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.35f),
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    } else {
                        Button(
                            onClick = { if (atLastSlide && loopPlayback) onJumpToPage(0) else onNext() },
                            enabled = !atLastSlide || loopPlayback,
                            contentPadding = compactBtnPadding,
                            modifier = Modifier.testTag("slideshow_next_button"),
                        ) {
                            Text(
                                text = stringResource(
                                    if (atLastSlide && loopPlayback) R.string.slideshow_replay else R.string.slideshow_next,
                                ),
                                style = MaterialTheme.typography.labelMedium,
                            )
                            Spacer(Modifier.width(4.dp))
                            Icon(
                                imageVector = if (atLastSlide && loopPlayback) {
                                    Icons.Filled.Replay
                                } else {
                                    Icons.AutoMirrored.Filled.ArrowForward
                                },
                                contentDescription = null,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}
