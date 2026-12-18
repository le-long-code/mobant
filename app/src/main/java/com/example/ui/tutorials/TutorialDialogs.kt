package com.example.ui.tutorials

import android.content.Intent
import android.net.Uri
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CropLandscape
import androidx.compose.material.icons.filled.CropPortrait
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DriveFileMove
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.IosShare
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.StayCurrentPortrait
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.export.PdfContentMode
import com.example.data.export.PdfPageOrientation
import com.example.data.export.PdfPageSizePreset
import com.example.data.export.TutorialExportResult
import com.example.data.export.TutorialPdfExportOptions
import com.example.data.local.PinnedFolderEntity
import com.example.data.local.TutorialProjectEntity
import com.example.data.local.WorkspaceArtifactEntity

@Composable
fun TutorialProjectFormDialog(
    dialogTitle: String,
    confirmLabel: String,
    initialTitle: String,
    initialTargetApp: String,
    initialIntervalMs: Long = TutorialProjectEntity.DEFAULT_CAPTURE_INTERVAL_MS,
    onDismiss: () -> Unit,
    onConfirm: (String, String, Long) -> Unit,
) {
    var title by remember { mutableStateOf(initialTitle) }
    var targetApp by remember { mutableStateOf(initialTargetApp) }
    var intervalMs by remember { mutableLongStateOf(TutorialProjectEntity.clampIntervalMs(initialIntervalMs)) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(dialogTitle) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Tutorial Title") },
                    placeholder = { Text("e.g. Prompt Testing in AI Studio") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("tutorial_dialog_title_input"),
                )
                OutlinedTextField(
                    value = targetApp,
                    onValueChange = { targetApp = it },
                    label = { Text("Target App (Optional)") },
                    placeholder = { Text("e.g. Google AI Studio, Gemini") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("tutorial_dialog_target_input"),
                )
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    CaptureIntervalPicker(
                        intervalMs = intervalMs,
                        onIntervalChange = { intervalMs = it },
                        modifier = Modifier.padding(10.dp),
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(title, targetApp, intervalMs) },
                enabled = title.isNotBlank(),
                modifier = Modifier.testTag("tutorial_dialog_confirm_button"),
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
fun WorkspacePhotoPickerDialog(
    photos: List<WorkspaceArtifactEntity>,
    onDismiss: () -> Unit,
    onSelect: (WorkspaceArtifactEntity) -> Unit,
    onCaptureNew: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Attach Workspace Photo") },
        text = {
            if (photos.isEmpty()) {
                Text(
                    "No photos found in MOBANT Workspace yet. Open Camera to capture one.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(280.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    itemsIndexed(photos, key = { _, item -> item.id }) { _, item ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onSelect(item) }
                                .testTag("workspace_photo_pick_${item.id}"),
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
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
        },
        confirmButton = {
            TextButton(onClick = onCaptureNew) { Text("Capture in Camera") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TutorialExportOptionsDialog(
    projectTitle: String,
    slideCount: Int,
    initialOptions: TutorialPdfExportOptions,
    onDismiss: () -> Unit,
    onConfirmExport: (TutorialPdfExportOptions) -> Unit,
) {
    var contentMode by remember(initialOptions) { mutableStateOf(initialOptions.contentMode) }
    var pageSizePreset by remember(initialOptions) { mutableStateOf(initialOptions.pageSizePreset) }
    var orientation by remember(initialOptions) { mutableStateOf(initialOptions.orientation) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("PDF & Markdown Export") },
        text = {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .testTag("tutorial_export_options_dialog"),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "Configure PDF layout for \"$projectTitle\" ($slideCount active slide(s)).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                // Content Mode
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("PDF Content", style = MaterialTheme.typography.labelLarge)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        PdfContentMode.entries.forEach { mode ->
                            FilterChip(
                                selected = contentMode == mode,
                                onClick = { contentMode = mode },
                                label = { Text(mode.label) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = if (mode == PdfContentMode.IMAGES_ONLY) {
                                            Icons.Filled.Image
                                        } else {
                                            Icons.Filled.PictureAsPdf
                                        },
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                },
                                modifier = Modifier.testTag("export_mode_${mode.name}"),
                            )
                        }
                    }
                    Text(
                        text = contentMode.description,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                // Page Resolution / Size Preset
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Page Size / Resolution", style = MaterialTheme.typography.labelLarge)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        PdfPageSizePreset.entries.forEach { preset ->
                            FilterChip(
                                selected = pageSizePreset == preset,
                                onClick = { pageSizePreset = preset },
                                label = { Text(preset.label) },
                                modifier = Modifier.testTag("export_size_${preset.name}"),
                            )
                        }
                    }
                    Text(
                        text = pageSizePreset.detail,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                // Page Orientation
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Orientation", style = MaterialTheme.typography.labelLarge)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        PdfPageOrientation.entries.forEach { orient ->
                            FilterChip(
                                selected = orientation == orient,
                                onClick = { orientation = orient },
                                label = { Text(orient.label) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = when (orient) {
                                            PdfPageOrientation.AUTO -> Icons.Filled.StayCurrentPortrait
                                            PdfPageOrientation.PORTRAIT -> Icons.Filled.CropPortrait
                                            PdfPageOrientation.LANDSCAPE -> Icons.Filled.CropLandscape
                                        },
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                },
                                modifier = Modifier.testTag("export_orientation_${orient.name}"),
                            )
                        }
                    }
                }

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "Output: ${contentMode.label} • ${pageSizePreset.label} • ${orientation.label}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(10.dp),
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onConfirmExport(
                        TutorialPdfExportOptions(
                            contentMode = contentMode,
                            orientation = orientation,
                            pageSizePreset = pageSizePreset,
                        ),
                    )
                },
                modifier = Modifier.testTag("tutorial_export_confirm_button"),
            ) {
                Icon(Icons.Filled.PictureAsPdf, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Export PDF & MD")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TutorialExportReadyDialog(
    result: TutorialExportResult,
    pinnedFolders: List<PinnedFolderEntity>,
    getShareUri: (String) -> Uri,
    onExportPdfToUri: (Uri) -> Unit,
    onExportMarkdownToUri: (Uri) -> Unit,
    onCopyBothToSaf: (PinnedFolderEntity) -> Unit,
    onOpenInFiles: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var showSafMenu by remember { mutableStateOf(false) }

    val savePdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf"),
    ) { destUri ->
        if (destUri != null) {
            onExportPdfToUri(destUri)
        }
    }

    val saveMarkdownLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/markdown"),
    ) { destUri ->
        if (destUri != null) {
            onExportMarkdownToUri(destUri)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Slideshow Exported") },
        text = {
            Column(
                modifier = Modifier.testTag("tutorial_export_dialog"),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    "Rendered ${result.slideCount} active slide(s) for \"${result.projectTitle}\" (${result.options.contentMode.label}, ${result.options.pageSizePreset.label}, ${result.options.orientation.label}) into /tutorials.",
                    style = MaterialTheme.typography.bodyMedium,
                )

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.PictureAsPdf,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = "${result.pdfArtifact.name} (${Formatter.formatShortFileSize(context, result.pdfArtifact.sizeBytes)})",
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Description,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = "${result.markdownArtifact.name} (${Formatter.formatShortFileSize(context, result.markdownArtifact.sizeBytes)})",
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = {
                            val pdfUri = getShareUri(result.pdfArtifact.relativePath)
                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "application/pdf"
                                putExtra(Intent.EXTRA_STREAM, pdfUri)
                                putExtra(Intent.EXTRA_SUBJECT, "${result.projectTitle} (PDF)")
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(Intent.createChooser(shareIntent, "Share Tutorial PDF"))
                        },
                        modifier = Modifier.testTag("tutorial_export_share_pdf_button"),
                    ) {
                        Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Share PDF")
                    }

                    OutlinedButton(
                        onClick = {
                            val mdUri = getShareUri(result.markdownArtifact.relativePath)
                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/markdown"
                                putExtra(Intent.EXTRA_STREAM, mdUri)
                                putExtra(Intent.EXTRA_SUBJECT, "${result.projectTitle} (Markdown)")
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(Intent.createChooser(shareIntent, "Share Markdown"))
                        },
                        modifier = Modifier.testTag("tutorial_export_share_md_button"),
                    ) {
                        Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Share MD")
                    }

                    OutlinedButton(
                        onClick = {
                            val uris = arrayListOf(
                                getShareUri(result.pdfArtifact.relativePath),
                                getShareUri(result.markdownArtifact.relativePath),
                            )
                            val shareIntent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                                type = "*/*"
                                putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                                putExtra(Intent.EXTRA_SUBJECT, result.projectTitle)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(Intent.createChooser(shareIntent, "Share PDF & Markdown"))
                        },
                        modifier = Modifier.testTag("tutorial_export_share_both_button"),
                    ) {
                        Icon(Icons.Filled.IosShare, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Share Both")
                    }

                    OutlinedButton(
                        onClick = { savePdfLauncher.launch(result.pdfArtifact.name) },
                        modifier = Modifier.testTag("tutorial_export_saf_pdf_button"),
                    ) {
                        Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Save PDF (SAF)")
                    }

                    OutlinedButton(
                        onClick = { saveMarkdownLauncher.launch(result.markdownArtifact.name) },
                        modifier = Modifier.testTag("tutorial_export_saf_md_button"),
                    ) {
                        Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Save MD (SAF)")
                    }

                    if (pinnedFolders.isNotEmpty()) {
                        Box {
                            OutlinedButton(
                                onClick = { showSafMenu = true },
                                modifier = Modifier.testTag("tutorial_export_saf_folder_button"),
                            ) {
                                Icon(Icons.Filled.DriveFileMove, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Mounted Folder")
                            }
                            DropdownMenu(
                                expanded = showSafMenu,
                                onDismissRequest = { showSafMenu = false },
                            ) {
                                pinnedFolders.forEach { folder ->
                                    DropdownMenuItem(
                                        text = { Text(folder.displayName) },
                                        leadingIcon = { Icon(Icons.Filled.FolderOpen, contentDescription = null) },
                                        onClick = {
                                            showSafMenu = false
                                            onCopyBothToSaf(folder)
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onOpenInFiles,
                modifier = Modifier.testTag("tutorial_export_open_files_button"),
            ) {
                Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Open in Files")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Done") }
        },
    )
}
