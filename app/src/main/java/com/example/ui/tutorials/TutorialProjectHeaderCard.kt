package com.example.ui.tutorials

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircleOutline
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FolderCopy
import androidx.compose.material.icons.filled.IosShare
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Title
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.capture.formatCaptureInterval
import com.example.core.profile.EffectiveProfileFeatures
import com.example.data.local.TutorialProjectEntity

@Composable
internal fun TutorialProjectHeaderCard(
    features: EffectiveProfileFeatures,
    selectedProject: TutorialProjectEntity,
    includedCount: Int,
    totalStepCount: Int,
    isSidebar: Boolean,
    actionsExpanded: Boolean,
    isImporting: Boolean,
    isExporting: Boolean,
    onToggleActionsExpanded: () -> Unit,
    onEditProject: () -> Unit,
    onDeleteProject: () -> Unit,
    onOpenInputSources: () -> Unit,
    onImportScreenshots: () -> Unit,
    onOpenWorkspacePicker: () -> Unit,
    onOpenCameraStream: () -> Unit,
    onOpenVideoPicker: () -> Unit,
    onPasteClipboard: () -> Unit,
    onImportPdf: () -> Unit,
    onOpenTitleCard: () -> Unit,
    onPlaySlideshow: () -> Unit,
    onOpenExportOptions: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = RoundedCornerShape(if (isSidebar) 14.dp else 16.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(if (isSidebar) 8.dp else 12.dp),
            verticalArrangement = Arrangement.spacedBy(if (isSidebar) 6.dp else 8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = selectedProject.title,
                        style = if (isSidebar) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!isSidebar) {
                        val subtitle = buildString {
                            if (selectedProject.targetAppName.isNotBlank()) {
                                append(selectedProject.targetAppName)
                                append(" • ")
                            }
                            append("$includedCount/$totalStepCount slide(s) • ")
                            append("v${selectedProject.revision} • ")
                            append("Timer ${formatCaptureInterval(selectedProject.captureIntervalMs)}")
                        }
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onToggleActionsExpanded,
                        modifier = Modifier.testTag("tutorial_toggle_actions_button"),
                    ) {
                        Icon(
                            imageVector = if (actionsExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                            contentDescription = if (actionsExpanded) "Collapse project actions" else "Expand project actions",
                        )
                    }
                    if (!isSidebar || actionsExpanded) {
                        IconButton(
                            onClick = onEditProject,
                            modifier = Modifier.testTag("tutorial_edit_project_button"),
                        ) {
                            Icon(Icons.Filled.Edit, contentDescription = "Edit tutorial details")
                        }
                        IconButton(
                            onClick = onDeleteProject,
                            modifier = Modifier.testTag("tutorial_delete_project_button"),
                        ) {
                            Icon(
                                Icons.Filled.DeleteOutline,
                                contentDescription = "Delete tutorial project",
                                tint = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
            }

            AnimatedVisibility(visible = actionsExpanded) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (features.tutorialScreenCapture || features.tutorialVideoExtract || features.tutorialAdvancedExport) {
                            Button(
                                onClick = onOpenInputSources,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("tutorial_add_source_button"),
                            ) {
                                Icon(Icons.Filled.AddCircleOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Add Source", maxLines = 1)
                            }
                        }
                        OutlinedButton(
                            onClick = onImportScreenshots,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("tutorial_import_screenshots_button"),
                        ) {
                            Icon(Icons.Filled.PhotoLibrary, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Photos", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = onOpenWorkspacePicker,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("tutorial_add_workspace_photo_button"),
                        ) {
                            Icon(Icons.Filled.FolderCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Workspace", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }

                    if (features.tutorialVideoExtract || features.tutorialAdvancedExport) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (features.tutorialVideoExtract) {
                                FilterChip(
                                    selected = false,
                                    onClick = onOpenCameraStream,
                                    label = { Text("Camera Stream") },
                                    leadingIcon = {
                                        Icon(Icons.Filled.Videocam, contentDescription = null, modifier = Modifier.size(16.dp))
                                    },
                                    modifier = Modifier.testTag("tutorial_quick_camera_stream_chip"),
                                )
                                FilterChip(
                                    selected = false,
                                    onClick = onOpenVideoPicker,
                                    label = { Text("Video Frames") },
                                    leadingIcon = {
                                        Icon(Icons.Filled.Movie, contentDescription = null, modifier = Modifier.size(16.dp))
                                    },
                                    modifier = Modifier.testTag("tutorial_quick_video_chip"),
                                )
                            }
                            if (features.tutorialAdvancedExport) {
                                FilterChip(
                                    selected = false,
                                    onClick = onPasteClipboard,
                                    label = { Text("Clipboard") },
                                    leadingIcon = {
                                        Icon(Icons.Filled.ContentPaste, contentDescription = null, modifier = Modifier.size(16.dp))
                                    },
                                    modifier = Modifier.testTag("tutorial_quick_clipboard_chip"),
                                )
                                FilterChip(
                                    selected = false,
                                    onClick = onImportPdf,
                                    label = { Text("Import PDF") },
                                    leadingIcon = {
                                        Icon(Icons.Filled.PictureAsPdf, contentDescription = null, modifier = Modifier.size(16.dp))
                                    },
                                    modifier = Modifier.testTag("tutorial_quick_pdf_chip"),
                                )
                                FilterChip(
                                    selected = false,
                                    onClick = onOpenTitleCard,
                                    label = { Text("Title Card") },
                                    leadingIcon = {
                                        Icon(Icons.Filled.Title, contentDescription = null, modifier = Modifier.size(16.dp))
                                    },
                                    modifier = Modifier.testTag("tutorial_quick_title_card_chip"),
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilledTonalButton(
                            onClick = onPlaySlideshow,
                            enabled = includedCount > 0,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("tutorial_play_slideshow_button"),
                        ) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Play Slideshow", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        OutlinedButton(
                            onClick = onOpenExportOptions,
                            enabled = includedCount > 0 && !isExporting,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("tutorial_export_slideshow_button"),
                        ) {
                            Icon(Icons.Filled.IosShare, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (isExporting) "Exporting…" else "Export", maxLines = 1)
                        }
                    }
                }
            }

            if (isImporting || isExporting) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }
    }
}
