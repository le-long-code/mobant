package com.example.ui.tutorials

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.capture.SafeZoneStatus
import com.example.data.local.TutorialStepEntity
import com.example.ui.theme.StatusSuccess
import com.example.ui.theme.StatusWarning
import java.io.File

@Composable
internal fun TutorialStepFilmstripRow(
    step: TutorialStepEntity,
    isSelected: Boolean,
    isLatest: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    showReorderButtons: Boolean,
    isSidebar: Boolean,
    imageFile: File,
    cacheBustToken: Long,
    onClick: () -> Unit,
    onEditImage: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
) {
    val context = LocalContext.current
    val thumbRequest = remember(imageFile, step.id, cacheBustToken) {
        ImageRequest.Builder(context)
            .data(imageFile)
            .memoryCacheKey("${imageFile.absolutePath}_${step.id}_$cacheBustToken")
            .diskCacheKey("${imageFile.absolutePath}_${step.id}_$cacheBustToken")
            .build()
    }
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (isSelected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
        } else {
            MaterialTheme.colorScheme.surface
        },
        border = BorderStroke(
            width = if (isSelected) 1.5.dp else 1.dp,
            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag("tutorial_step_row_${step.id}"),
    ) {
        Row(
            modifier = Modifier.padding(if (isSidebar) 8.dp else 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (isSidebar) 8.dp else 10.dp),
        ) {
            AsyncImage(
                model = thumbRequest,
                contentDescription = "Thumbnail for ${step.stepTitle}",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(if (isSidebar) 48.dp else 56.dp)
                    .clip(RoundedCornerShape(10.dp)),
            )

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "#${step.orderIndex + 1}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    if (isLatest) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer,
                        ) {
                            Text(
                                text = "LATEST",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                            )
                        }
                    }
                    if (NormalizedFocusRect.fromStep(step) != null) {
                        Icon(
                            imageVector = Icons.Filled.CenterFocusStrong,
                            contentDescription = "Spotlight set",
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                    if (!step.isIncluded) {
                        Text(
                            text = "HIDDEN",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (step.ocrStatus == "DONE" && step.ocrText.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
                        ) {
                            Text(
                                text = "OCR",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                            )
                        }
                    }
                    if (NormalizedFocusRect.fromStepSafeZone(step) != null) {
                        val zoneCount = 1 + NormalizedFocusRect.extraSafeZonesFromStep(step).size
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = StatusSuccess.copy(alpha = 0.18f),
                            modifier = Modifier.testTag("tutorial_step_safe_badge_${step.id}"),
                        ) {
                            Text(
                                text = if (zoneCount > 1) "SAFE ×$zoneCount" else "SAFE",
                                style = MaterialTheme.typography.labelSmall,
                                color = StatusSuccess,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                            )
                        }
                    } else if (step.safeZoneStatus == SafeZoneStatus.CROWDED) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = StatusWarning.copy(alpha = 0.2f),
                            modifier = Modifier.testTag("tutorial_step_crowded_badge_${step.id}"),
                        ) {
                            Text(
                                text = "FULL",
                                style = MaterialTheme.typography.labelSmall,
                                color = StatusWarning,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                            )
                        }
                    }
                    SlideLevelBadge(
                        level = step.level,
                        modifier = Modifier.testTag("tutorial_step_level_badge_${step.id}"),
                    )
                }
                Text(
                    text = step.stepTitle,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!isSidebar) {
                    Text(
                        text = step.actionInstruction.ifBlank { "Tap to add action instruction" },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (showReorderButtons || (isSelected && !isSidebar)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (isSelected && !isSidebar) {
                        IconButton(
                            onClick = onEditImage,
                            modifier = Modifier.testTag("tutorial_step_edit_${step.id}"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.AutoFixHigh,
                                contentDescription = "Edit step image",
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                    if (showReorderButtons) {
                        IconButton(
                            onClick = onMoveUp,
                            enabled = canMoveUp,
                            modifier = Modifier.testTag("tutorial_step_up_${step.id}"),
                        ) {
                            Icon(Icons.Filled.ArrowUpward, contentDescription = "Move step up")
                        }
                        IconButton(
                            onClick = onMoveDown,
                            enabled = canMoveDown,
                            modifier = Modifier.testTag("tutorial_step_down_${step.id}"),
                        ) {
                            Icon(Icons.Filled.ArrowDownward, contentDescription = "Move step down")
                        }
                    }
                }
            }
        }
    }
}
