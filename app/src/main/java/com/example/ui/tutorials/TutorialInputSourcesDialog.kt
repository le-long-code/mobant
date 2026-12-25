package com.example.ui.tutorials

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.FolderCopy
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.ScreenShare
import androidx.compose.material.icons.filled.Title
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.capture.TitleCardStyle
import com.example.data.local.WorkspaceArtifactEntity

enum class TutorialInputSourceType {
    LIVE_SCREEN,
    CAMERA_STREAM,
    PICK_VIDEO,
    WORKSPACE_VIDEO,
    IMPORT_PHOTOS,
    WORKSPACE_PHOTO,
    CLIPBOARD_IMAGE,
    SAF_DOCUMENTS,
    IMPORT_PDF,
    TITLE_CARD,
}

private data class InputSourceOption(
    val type: TutorialInputSourceType,
    val title: String,
    val description: String,
    val badge: String?,
    val icon: ImageVector,
    val testTag: String,
)

@Composable
fun TutorialInputSourcesDialog(
    projectTitle: String,
    workspaceVideoCount: Int,
    onSelectSource: (TutorialInputSourceType) -> Unit,
    onDismiss: () -> Unit,
) {
    val sources = remember(workspaceVideoCount) {
        listOf(
            InputSourceOption(
                type = TutorialInputSourceType.LIVE_SCREEN,
                title = "Live Screen Capture",
                description = "Record another app or the full tablet display with duplicate-frame skip.",
                badge = "LIVE",
                icon = Icons.Filled.ScreenShare,
                testTag = "input_source_live_screen",
            ),
            InputSourceOption(
                type = TutorialInputSourceType.IMPORT_PDF,
                title = "Import from PDF / Repo",
                description = "Restore lossless MOBANT repo PDFs or extract text & images (+ OCR fallback) from any PDF.",
                badge = "REPO",
                icon = Icons.Filled.PictureAsPdf,
                testTag = "input_source_import_pdf",
            ),
            InputSourceOption(
                type = TutorialInputSourceType.CAMERA_STREAM,
                title = "Camera Video Stream",
                description = "Point the CameraX viewfinder at a screen, whiteboard, or hardware to snap steps.",
                badge = "NEW",
                icon = Icons.Filled.Videocam,
                testTag = "input_source_camera_stream",
            ),
            InputSourceOption(
                type = TutorialInputSourceType.PICK_VIDEO,
                title = "Extract from Video File",
                description = "Pick any video via Photo Picker, scrub frames, or auto-extract unique steps.",
                badge = "NEW",
                icon = Icons.Filled.VideoLibrary,
                testTag = "input_source_pick_video",
            ),
            InputSourceOption(
                type = TutorialInputSourceType.WORKSPACE_VIDEO,
                title = "Workspace Videos ($workspaceVideoCount)",
                description = "Extract step frames from videos already recorded in MOBANT /captures.",
                badge = "NEW",
                icon = Icons.Filled.Movie,
                testTag = "input_source_workspace_video",
            ),
            InputSourceOption(
                type = TutorialInputSourceType.IMPORT_PHOTOS,
                title = "Import Photos / Screenshots",
                description = "Multi-select screenshots or photos using zero-permission Photo Picker.",
                badge = null,
                icon = Icons.Filled.PhotoLibrary,
                testTag = "input_source_import_photos",
            ),
            InputSourceOption(
                type = TutorialInputSourceType.WORKSPACE_PHOTO,
                title = "Workspace Photos",
                description = "Attach existing CameraX photos already stored in your workspace.",
                badge = null,
                icon = Icons.Filled.FolderCopy,
                testTag = "input_source_workspace_photo",
            ),
            InputSourceOption(
                type = TutorialInputSourceType.CLIPBOARD_IMAGE,
                title = "Paste from Clipboard",
                description = "Insert a copied screenshot or image URI directly as a tutorial step.",
                badge = "NEW",
                icon = Icons.Filled.ContentPaste,
                testTag = "input_source_clipboard",
            ),
            InputSourceOption(
                type = TutorialInputSourceType.SAF_DOCUMENTS,
                title = "Documents / SAF Picker",
                description = "Browse Downloads, USB drives, or cloud providers for images or videos.",
                badge = "NEW",
                icon = Icons.Filled.FolderOpen,
                testTag = "input_source_saf_documents",
            ),
            InputSourceOption(
                type = TutorialInputSourceType.TITLE_CARD,
                title = "Blank Title / Section Card",
                description = "Generate a crisp 1280×720 intro, prerequisite, warning, or recap slide.",
                badge = "NEW",
                icon = Icons.Filled.Title,
                testTag = "input_source_title_card",
            ),
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text("Add Input Source")
                Text(
                    text = "Target: $projectTitle",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        text = {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(420.dp)
                    .testTag("tutorial_input_sources_list"),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                itemsIndexed(sources, key = { _, opt -> opt.type.name }) { _, option ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { onSelectSource(option.type) }
                            .testTag(option.testTag),
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier.size(40.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center,
                                ) {
                                    Icon(
                                        imageVector = option.icon,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = option.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    option.badge?.let { badge ->
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = if (badge == "LIVE") {
                                                MaterialTheme.colorScheme.tertiaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.secondaryContainer
                                            },
                                        ) {
                                            Text(
                                                text = badge,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (badge == "LIVE") {
                                                    MaterialTheme.colorScheme.onTertiaryContainer
                                                } else {
                                                    MaterialTheme.colorScheme.onSecondaryContainer
                                                },
                                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = option.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
    )
}

@Composable
fun WorkspaceVideoPickerDialog(
    videos: List<WorkspaceArtifactEntity>,
    onDismiss: () -> Unit,
    onSelect: (WorkspaceArtifactEntity) -> Unit,
    onOpenCamera: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Select Workspace Video") },
        text = {
            if (videos.isEmpty()) {
                Text(
                    "No videos found in MOBANT Workspace yet. Record a video in Camera or pick one from your device.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(260.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    itemsIndexed(videos, key = { _, item -> item.id }) { _, item ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onSelect(item) }
                                .testTag("workspace_video_pick_${item.id}"),
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Movie,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(item.name, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                                    Text(
                                        "/${item.folderName} • ${item.metadataSummary}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onOpenCamera) { Text("Record in Camera") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TitleCardComposerDialog(
    onDismiss: () -> Unit,
    onCreate: (headline: String, body: String, badgeLabel: String, style: TitleCardStyle, outlineLevel: Int, isDivider: Boolean) -> Unit,
) {
    var headline by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    var badgeLabel by remember { mutableStateOf("OVERVIEW") }
    var selectedStyle by remember { mutableStateOf(TitleCardStyle.STUDIO_DARK) }
    var selectedOutlineLevel by remember { mutableStateOf(1) }
    var isDivider by remember { mutableStateOf(true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Create Section / Title Card") },
        text = {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .testTag("title_card_composer_dialog"),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = badgeLabel,
                    onValueChange = { badgeLabel = it.take(18) },
                    label = { Text("Badge Label") },
                    placeholder = { Text("e.g. PREREQUISITES, TIP, RECAP") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("title_card_badge_input"),
                )
                OutlinedTextField(
                    value = headline,
                    onValueChange = { headline = it },
                    label = { Text("Card Headline") },
                    placeholder = { Text("e.g. Before You Begin") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("title_card_headline_input"),
                )
                OutlinedTextField(
                    value = body,
                    onValueChange = { body = it },
                    label = { Text("Details or Checklist (Optional)") },
                    placeholder = { Text("• Enable Developer Options\n• Connect tablet to Wi-Fi") },
                    minLines = 3,
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth().testTag("title_card_body_input"),
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Card Theme", style = MaterialTheme.typography.labelLarge)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        TitleCardStyle.entries.forEach { style ->
                            FilterChip(
                                selected = selectedStyle == style,
                                onClick = { selectedStyle = style },
                                label = { Text(style.label) },
                                modifier = Modifier.testTag("title_card_style_${style.name}"),
                            )
                        }
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Outline Heading Level", style = MaterialTheme.typography.labelLarge)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        FilterChip(
                            selected = selectedOutlineLevel == 0,
                            onClick = {
                                selectedOutlineLevel = 0
                                isDivider = false
                            },
                            label = { Text("Slide") },
                            modifier = Modifier.testTag("title_card_outline_0"),
                        )
                        com.example.capture.SlideOutline.headingLevels().forEach { lvl ->
                            FilterChip(
                                selected = selectedOutlineLevel == lvl,
                                onClick = {
                                    selectedOutlineLevel = lvl
                                    isDivider = true
                                },
                                label = { Text("H$lvl") },
                                modifier = Modifier.testTag("title_card_outline_$lvl"),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onCreate(headline, body, badgeLabel, selectedStyle, selectedOutlineLevel, isDivider) },
                enabled = headline.isNotBlank(),
                modifier = Modifier.testTag("title_card_create_button"),
            ) {
                Icon(Icons.Filled.Description, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.size(6.dp))
                Text("Add Slide")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}
