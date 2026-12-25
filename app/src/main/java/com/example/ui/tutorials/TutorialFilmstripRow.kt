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
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FilterCenterFocus
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.capture.SafeZoneStatus
import com.example.capture.SlideOutline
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
    indentSteps: Int = 0,
    hasChildren: Boolean = false,
    isCollapsed: Boolean = false,
    isContextOnly: Boolean = false,
    isScopeRoot: Boolean = false,
    matchedDescendantCount: Int = 0,
    totalDescendantCount: Int = 0,
    isFilterActive: Boolean = false,
    breadcrumbLabel: String? = null,
    onToggleCollapse: (() -> Unit)? = null,
    onToggleScope: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val thumbRequest = remember(imageFile, step.id, cacheBustToken) {
        ImageRequest.Builder(context)
            .data(imageFile)
            .memoryCacheKey("${imageFile.absolutePath}_${step.id}_$cacheBustToken")
            .diskCacheKey("${imageFile.absolutePath}_${step.id}_$cacheBustToken")
            .build()
    }
    val isHeading = SlideOutline.isHeading(step.outlineLevel)
    val startIndent = (SlideOutline.clampedIndentSteps(indentSteps) * (if (isSidebar) 10 else 14)).dp
    val containerColor = when {
        isSelected -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.48f)
        isScopeRoot -> MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.38f)
        isHeading && step.isDivider -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.38f)
        isHeading -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
        else -> MaterialTheme.colorScheme.surface
    }
    val borderColor = when {
        isSelected -> MaterialTheme.colorScheme.primary
        isScopeRoot -> MaterialTheme.colorScheme.tertiary
        isHeading && step.isDivider -> MaterialTheme.colorScheme.secondary.copy(alpha = 0.65f)
        else -> MaterialTheme.colorScheme.outlineVariant
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = containerColor,
        border = BorderStroke(
            width = if (isSelected || isScopeRoot) 1.5.dp else 1.dp,
            color = borderColor,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = startIndent)
            .alpha(if (isContextOnly) 0.68f else 1f)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag("tutorial_step_row_${step.id}"),
    ) {
        Row(
            modifier = Modifier.padding(
                start = if (hasChildren && onToggleCollapse != null) 0.dp else if (isSidebar) 8.dp else 10.dp,
                end = if (isSidebar) 6.dp else 10.dp,
                top = if (isSidebar) 6.dp else 8.dp,
                bottom = if (isSidebar) 6.dp else 8.dp,
            ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (isSidebar) 6.dp else 8.dp),
        ) {
            if (hasChildren && onToggleCollapse != null) {
                IconButton(
                    onClick = onToggleCollapse,
                    modifier = Modifier.testTag("tutorial_step_collapse_${step.id}"),
                ) {
                    Icon(
                        imageVector = if (isCollapsed) {
                            Icons.AutoMirrored.Filled.KeyboardArrowRight
                        } else {
                            Icons.Filled.ExpandMore
                        },
                        contentDescription = if (isCollapsed) "Expand section" else "Collapse section",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            AsyncImage(
                model = thumbRequest,
                contentDescription = "Thumbnail for ${step.stepTitle}",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(if (isSidebar) 44.dp else 52.dp)
                    .clip(RoundedCornerShape(10.dp)),
            )

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Text(
                        text = "#${step.orderIndex + 1}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    SlideOutlineBadge(
                        outlineLevel = step.outlineLevel,
                        isDivider = step.isDivider,
                        modifier = Modifier.testTag("tutorial_step_outline_badge_${step.id}"),
                    )
                    if (totalDescendantCount > 0) {
                        val countText = if (isFilterActive) {
                            "$matchedDescendantCount/$totalDescendantCount"
                        } else {
                            "$totalDescendantCount"
                        }
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.testTag("tutorial_step_branch_count_${step.id}"),
                        ) {
                            Text(
                                text = countText,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                            )
                        }
                    }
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
                if (!breadcrumbLabel.isNullOrBlank()) {
                    Text(
                        text = breadcrumbLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.8f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = step.stepTitle,
                    style = if (isHeading) {
                        MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                    } else {
                        MaterialTheme.typography.titleSmall
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!isSidebar) {
                    Text(
                        text = step.actionInstruction.ifBlank {
                            if (isHeading && step.isDivider) "Chapter divider section" else "Tap to add action instruction"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (showReorderButtons || (isSelected && !isSidebar) || (isHeading && onToggleScope != null && (isSelected || isScopeRoot))) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (isHeading && onToggleScope != null && (isSelected || isScopeRoot)) {
                        IconButton(
                            onClick = onToggleScope,
                            modifier = Modifier.testTag("tutorial_step_scope_${step.id}"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.FilterCenterFocus,
                                contentDescription = if (isScopeRoot) "Clear section filter" else "Focus this section",
                                tint = if (isScopeRoot) {
                                    MaterialTheme.colorScheme.tertiary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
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

