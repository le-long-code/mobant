package com.example.ui.tutorials

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatIndentDecrease
import androidx.compose.material.icons.automirrored.filled.FormatIndentIncrease
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.capture.SlideOutline
import com.example.data.local.TutorialStepEntity

/**
 * Compact badge displaying a slide's heading depth (`H1..H6`) and optional chapter divider (`DIV`).
 */
@Composable
internal fun SlideOutlineBadge(
    outlineLevel: Int,
    isDivider: Boolean = false,
    darkBackdrop: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val badge = SlideOutline.formatBadge(outlineLevel)
    if (badge == null && !isDivider) return

    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (badge != null) {
            val clamped = SlideOutline.clamp(outlineLevel)
            val bgColor = when {
                darkBackdrop -> if (clamped <= 2) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.88f)
                } else {
                    Color.Black.copy(alpha = 0.78f)
                }
                clamped == 1 -> MaterialTheme.colorScheme.primary
                clamped == 2 -> MaterialTheme.colorScheme.primaryContainer
                else -> MaterialTheme.colorScheme.secondaryContainer
            }
            val fgColor = when {
                darkBackdrop -> if (clamped <= 2) MaterialTheme.colorScheme.onPrimary else Color.White
                clamped == 1 -> MaterialTheme.colorScheme.onPrimary
                clamped == 2 -> MaterialTheme.colorScheme.onPrimaryContainer
                else -> MaterialTheme.colorScheme.onSecondaryContainer
            }
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = bgColor,
                modifier = Modifier.semantics {
                    contentDescription = "Heading level $clamped"
                },
            ) {
                Text(
                    text = badge,
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = fgColor,
                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                )
            }
        }
        if (isDivider) {
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = if (darkBackdrop) {
                    Color.Black.copy(alpha = 0.78f)
                } else {
                    MaterialTheme.colorScheme.tertiaryContainer
                },
                modifier = Modifier.semantics {
                    contentDescription = "Chapter divider slide"
                },
            ) {
                Text(
                    text = "DIV",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = if (darkBackdrop) {
                        MaterialTheme.colorScheme.tertiary
                    } else {
                        MaterialTheme.colorScheme.onTertiaryContainer
                    },
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                )
            }
        }
    }
}

/**
 * Compact horizontal breadcrumb strip showing ancestor headings (`Setup › Auth › Login`).
 */
@Composable
internal fun SlideOutlineBreadcrumbBar(
    ancestors: List<Pair<String, String>>, // (stepUid, title)
    darkBackdrop: Boolean = false,
    onSelectAncestor: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    if (ancestors.isEmpty()) return
    val textColor = if (darkBackdrop) {
        Color.White.copy(alpha = 0.72f)
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Icon(
            imageVector = Icons.Filled.AccountTree,
            contentDescription = null,
            tint = textColor,
            modifier = Modifier.size(14.dp),
        )
        ancestors.forEachIndexed { idx, (uid, title) ->
            if (idx > 0) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = textColor.copy(alpha = 0.7f),
                    modifier = Modifier.size(14.dp),
                )
            }
            val labelModifier = if (onSelectAncestor != null) {
                Modifier
                    .clickable { onSelectAncestor(uid) }
                    .padding(horizontal = 4.dp, vertical = 2.dp)
            } else {
                Modifier.padding(horizontal = 2.dp, vertical = 2.dp)
            }
            Text(
                text = title,
                style = MaterialTheme.typography.labelSmall,
                color = if (idx == ancestors.lastIndex && darkBackdrop) Color.White else textColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = labelModifier,
            )
        }
    }
}

/**
 * Inline editor panel allowing a slide to be set as a normal Slide (`0`) or heading (`H1..H6`),
 * optionally marked as a chapter cover divider, and shifted as a whole branch.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StepOutlineEditorPanel(
    outlineLevel: Int,
    isDivider: Boolean,
    descendantCount: Int,
    onOutlineLevelChange: (Int) -> Unit,
    onIsDividerChange: (Boolean) -> Unit,
    onShiftBranch: ((delta: Int) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val clamped = SlideOutline.clamp(outlineLevel)
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.38f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier
            .fillMaxWidth()
            .testTag("step_outline_editor_panel"),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.AccountTree,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "Outline Hierarchy",
                        style = MaterialTheme.typography.labelLarge,
                    )
                    SlideOutlineBadge(outlineLevel = clamped, isDivider = isDivider)
                }
                if (SlideOutline.isHeading(clamped)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = {
                                if (onShiftBranch != null && descendantCount > 0) {
                                    onShiftBranch(-1)
                                } else {
                                    onOutlineLevelChange((clamped - 1).coerceAtLeast(SlideOutline.BODY_LEVEL))
                                }
                            },
                            enabled = clamped > SlideOutline.MIN_HEADING_LEVEL || (onShiftBranch == null || descendantCount == 0),
                            modifier = Modifier.testTag("step_outline_outdent_button"),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.FormatIndentDecrease,
                                contentDescription = "Promote heading level",
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        IconButton(
                            onClick = {
                                if (onShiftBranch != null && descendantCount > 0) {
                                    onShiftBranch(+1)
                                } else {
                                    onOutlineLevelChange((clamped + 1).coerceAtMost(SlideOutline.MAX_HEADING_LEVEL))
                                }
                            },
                            enabled = clamped < SlideOutline.MAX_HEADING_LEVEL,
                            modifier = Modifier.testTag("step_outline_indent_button"),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.FormatIndentIncrease,
                                contentDescription = "Demote heading level",
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                FilterChip(
                    selected = clamped == SlideOutline.BODY_LEVEL,
                    onClick = { onOutlineLevelChange(SlideOutline.BODY_LEVEL) },
                    label = { Text("Slide") },
                    modifier = Modifier.testTag("step_outline_level_0"),
                )
                SlideOutline.headingLevels().forEach { lvl ->
                    FilterChip(
                        selected = clamped == lvl,
                        onClick = { onOutlineLevelChange(lvl) },
                        label = { Text("H$lvl") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        ),
                        modifier = Modifier.testTag("step_outline_level_$lvl"),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Bookmarks,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                    Column {
                        Text(
                            text = "Chapter Divider Slide",
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                        )
                        Text(
                            text = if (descendantCount > 0) {
                                "$descendantCount nested slide(s) inside this section"
                            } else {
                                "Style as a section cover card in grid & Markdown"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Switch(
                    checked = isDivider,
                    onCheckedChange = onIsDividerChange,
                    modifier = Modifier.testTag("step_outline_divider_switch"),
                )
            }
        }
    }
}

/**
 * Option 3C safe delete confirmation dialog when deleting a heading that contains child slides.
 */
@Composable
internal fun DeleteHeadingBranchDialog(
    headingStep: TutorialStepEntity,
    descendantCount: Int,
    onKeepSlidesPromote: () -> Unit,
    onDeleteBranch: () -> Unit,
    onDismiss: () -> Unit,
) {
    val badge = SlideOutline.formatLabel(headingStep.outlineLevel)
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Filled.Layers,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
        },
        title = { Text("Delete $badge Section?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "\"${headingStep.stepTitle}\" contains $descendantCount nested slide(s).",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text = "Keep slides to remove only this heading and promote nested headings up one level, or delete the entire branch.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onKeepSlidesPromote,
                modifier = Modifier.testTag("delete_heading_keep_slides_button"),
            ) {
                Text("Keep Slides")
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                OutlinedButton(
                    onClick = onDeleteBranch,
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.6f)),
                    modifier = Modifier.testTag("delete_heading_branch_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.DeleteForever,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("Delete (${descendantCount + 1})")
                }
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("delete_heading_cancel_button"),
                ) {
                    Text("Cancel")
                }
            }
        },
    )
}
