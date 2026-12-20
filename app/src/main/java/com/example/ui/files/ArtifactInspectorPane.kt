package com.example.ui.files

import android.content.Intent
import android.net.Uri
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DriveFileMove
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Unarchive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.material3.LinearProgressIndicator
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.core.miniapp.ArtifactKind
import com.example.data.local.PinnedFolderEntity
import com.example.data.local.WorkspaceArtifactEntity
import com.example.data.storage.SafEntry
import com.example.data.storage.ZipArchiveExtractor
import com.example.ui.editor.isEditableImageFile
import com.example.ui.texteditor.TextDocumentTools
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.viewmodel.MobantViewModel
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WorkspaceArtifactInspector(
    artifact: WorkspaceArtifactEntity,
    textContent: String,
    isEditing: Boolean,
    pinnedFolders: List<PinnedFolderEntity>,
    resolveFile: (String) -> File,
    getShareUri: (String) -> Uri,
    showBackButton: Boolean,
    onBack: () -> Unit,
    onToggleEdit: (Boolean) -> Unit,
    onSaveText: (String) -> Unit,
    onRename: (String) -> Unit,
    onDelete: () -> Unit,
    onExportToUri: (Uri) -> Unit,
    onCopyToSaf: (PinnedFolderEntity) -> Unit,
    onCaptureIntoFolder: () -> Unit,
    onEditImage: () -> Unit,
    onUnzipToWorkspace: () -> Unit,
    onUnzipToSafFolder: (Uri) -> Unit,
    onImportPdfToTutorials: (() -> Unit)? = null,
    onOpenInPdfStudio: (() -> Unit)? = null,
    onInspectPdfFormatLab: (() -> Unit)? = null,
    onOpenInTextEditor: (() -> Unit)? = null,
    onSendToServer: (() -> Unit)? = null,
    isUnzipping: Boolean = false,
    cacheBustToken: Long = 0L,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var editorText by remember(artifact.id, textContent) { mutableStateOf(textContent) }
    LaunchedEffect(textContent, artifact.id) {
        editorText = textContent
    }

    var showRenameDialog by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }
    var showSafExportMenu by remember { mutableStateOf(false) }

    val exportDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(artifact.mimeType),
    ) { destUri ->
        if (destUri != null) {
            onExportToUri(destUri)
        }
    }

    val unzipDestinationTreeLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { treeUri ->
        if (treeUri != null) {
            onUnzipToSafFolder(treeUri)
        }
    }

    val isImage = isEditableImageFile(artifact.mimeType, artifact.name) || artifact.kind == ArtifactKind.PHOTO.name
    val isZip = ZipArchiveExtractor.isZipArchive(artifact.mimeType, artifact.name)
    val isPdf = artifact.mimeType.equals("application/pdf", ignoreCase = true) ||
        artifact.name.lowercase().endsWith(".pdf")
    val isEditableText = TextDocumentTools.isMarkdownOrTextFile(artifact.mimeType, artifact.name)

    Card(
        modifier = modifier.fillMaxSize(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (showBackButton) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("inspector_back_button"),
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to list")
                    }
                }
                Icon(
                    imageVector = when {
                        artifact.kind == ArtifactKind.PHOTO.name -> Icons.Filled.Image
                        artifact.kind == ArtifactKind.VIDEO.name -> Icons.Filled.PlayCircle
                        artifact.kind == ArtifactKind.QR_ARTIFACT.name -> Icons.Filled.QrCode2
                        isPdf -> Icons.Filled.PictureAsPdf
                        ZipArchiveExtractor.isSupportedArchive(artifact.mimeType, artifact.name) ->
                            Icons.Filled.FolderZip
                        else -> Icons.Filled.Description
                    },
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(28.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = artifact.name,
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "/${artifact.folderName} • ${artifact.mimeType} • ${Formatter.formatShortFileSize(context, artifact.sizeBytes)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (isImage) {
                    Button(
                        onClick = onEditImage,
                        modifier = Modifier.testTag("inspector_edit_image_button"),
                    ) {
                        Icon(Icons.Filled.AutoFixHigh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Edit Image")
                    }
                }
                if (isZip) {
                    Button(
                        onClick = onUnzipToWorkspace,
                        enabled = !isUnzipping,
                        modifier = Modifier.testTag("inspector_unzip_workspace_button"),
                    ) {
                        Icon(Icons.Filled.Unarchive, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Unzip Here")
                    }
                }
                if (isPdf && onImportPdfToTutorials != null) {
                    Button(
                        onClick = onImportPdfToTutorials,
                        modifier = Modifier.testTag("inspector_import_pdf_tutorials_button"),
                    ) {
                        Icon(Icons.Filled.AutoStories, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Import to Tutorials")
                    }
                }
                if (isPdf && onOpenInPdfStudio != null) {
                    FilledTonalButton(
                        onClick = onOpenInPdfStudio,
                        modifier = Modifier.testTag("inspector_open_pdf_studio_button"),
                    ) {
                        Icon(Icons.Filled.PictureAsPdf, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Edit / Redact PDF")
                    }
                }
                if (isPdf && onInspectPdfFormatLab != null) {
                    OutlinedButton(
                        onClick = onInspectPdfFormatLab,
                        modifier = Modifier.testTag("inspector_inspect_pdf_lab_button"),
                    ) {
                        Icon(Icons.Filled.Science, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Inspect / Format Lab")
                    }
                }
                if (isEditableText && onOpenInTextEditor != null) {
                    Button(
                        onClick = onOpenInTextEditor,
                        modifier = Modifier.testTag("inspector_open_text_editor_button"),
                    ) {
                        Icon(Icons.Filled.EditNote, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Open in Text Studio")
                    }
                }
                AssistChip(
                    onClick = onCaptureIntoFolder,
                    leadingIcon = { Icon(Icons.Filled.CameraAlt, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    label = { Text("Capture into /${artifact.folderName}") },
                    modifier = Modifier.testTag("inspector_capture_here_button"),
                )
                AssistChip(
                    onClick = {
                        val uri = getShareUri(artifact.relativePath)
                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                            type = artifact.mimeType
                            putExtra(Intent.EXTRA_STREAM, uri)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        context.startActivity(Intent.createChooser(shareIntent, "Share ${artifact.name}"))
                    },
                    leadingIcon = { Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    label = { Text("Share") },
                    modifier = Modifier.testTag("inspector_share_button"),
                )
                if (onSendToServer != null) {
                    AssistChip(
                        onClick = onSendToServer,
                        leadingIcon = { Icon(Icons.Filled.CloudUpload, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        label = { Text("Send to Server") },
                        modifier = Modifier.testTag("inspector_send_server_button"),
                    )
                }
                AssistChip(
                    onClick = { exportDocumentLauncher.launch(artifact.name) },
                    leadingIcon = { Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    label = { Text("Save to Tablet") },
                    modifier = Modifier.testTag("inspector_export_button"),
                )
                if (pinnedFolders.isNotEmpty()) {
                    Box {
                        AssistChip(
                            onClick = { showSafExportMenu = true },
                            leadingIcon = { Icon(Icons.Filled.DriveFileMove, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            label = { Text("Copy to Mounted Folder") },
                        )
                        DropdownMenu(
                            expanded = showSafExportMenu,
                            onDismissRequest = { showSafExportMenu = false },
                        ) {
                            pinnedFolders.forEach { folder ->
                                DropdownMenuItem(
                                    text = { Text(folder.displayName) },
                                    leadingIcon = { Icon(Icons.Filled.FolderOpen, contentDescription = null) },
                                    onClick = {
                                        showSafExportMenu = false
                                        onCopyToSaf(folder)
                                    },
                                )
                            }
                        }
                    }
                }
                AssistChip(
                    onClick = { showRenameDialog = true },
                    leadingIcon = { Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    label = { Text("Rename") },
                )
                AssistChip(
                    onClick = { showDeleteDialog = true },
                    leadingIcon = { Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    label = { Text("Delete") },
                    modifier = Modifier.testTag("inspector_delete_button"),
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // Media / Text Content Preview
            when {
                artifact.kind == ArtifactKind.PHOTO.name || artifact.mimeType.startsWith("image/") -> {
                    val file = resolveFile(artifact.relativePath)
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 220.dp, max = 380.dp),
                    ) {
                        AsyncImage(
                            model = ImageRequest.Builder(context)
                                .data(file)
                                .memoryCacheKey("${file.absolutePath}_${artifact.updatedAtEpochMs}_$cacheBustToken")
                                .diskCacheKey("${file.absolutePath}_${artifact.updatedAtEpochMs}_$cacheBustToken")
                                .build(),
                            contentDescription = "Preview of ${artifact.name}",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(16.dp)),
                        )
                    }
                }

                artifact.kind == ArtifactKind.VIDEO.name || artifact.mimeType.startsWith("video/") -> {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(
                                Icons.Filled.PlayCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(56.dp),
                            )
                            Text("Video clip ready for playback", style = MaterialTheme.typography.titleMedium)
                            Button(
                                onClick = {
                                    val uri = getShareUri(artifact.relativePath)
                                    val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                                        setDataAndType(uri, artifact.mimeType)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    runCatching { context.startActivity(viewIntent) }
                                },
                            ) {
                                Text("Open in Video Player")
                            }
                        }
                    }
                }

                isZip -> {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                Icons.Filled.FolderZip,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(56.dp),
                            )
                            val fmtLabel = ZipArchiveExtractor.detectFormat(artifact.mimeType, artifact.name)?.label ?: "Archive"
                            Text("$fmtLabel archive ready", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "Extracts safely into subfolder ${ZipArchiveExtractor.folderNameForArchive(artifact.name)}/ (supports ZIP/7Z passwords & path-traversal protection).",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                            if (isUnzipping) {
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            }
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Button(
                                    onClick = onUnzipToWorkspace,
                                    enabled = !isUnzipping,
                                ) {
                                    Icon(Icons.Filled.Unarchive, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Unzip to /${artifact.folderName}")
                                }
                                OutlinedButton(
                                    onClick = { unzipDestinationTreeLauncher.launch(null) },
                                    enabled = !isUnzipping,
                                    modifier = Modifier.testTag("inspector_unzip_to_tablet_button"),
                                ) {
                                    Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Unzip to Tablet Folder")
                                }
                            }
                        }
                    }
                }

                MobantViewModel.isTextReadable(artifact.mimeType, artifact.name) -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Content Inspector", style = MaterialTheme.typography.titleMedium)
                        if (isEditing) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = {
                                    editorText = textContent
                                    onToggleEdit(false)
                                }) {
                                    Icon(Icons.Filled.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Cancel")
                                }
                                Button(
                                    onClick = { onSaveText(editorText) },
                                    modifier = Modifier.testTag("inspector_save_text_button"),
                                ) {
                                    Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Save")
                                }
                            }
                        } else {
                            FilledTonalButton(
                                onClick = { onToggleEdit(true) },
                                modifier = Modifier.testTag("inspector_edit_text_button"),
                            ) {
                                Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Edit Inline")
                            }
                        }
                    }

                    if (isEditing) {
                        OutlinedTextField(
                            value = editorText,
                            onValueChange = { editorText = it },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 220.dp, max = 420.dp)
                                .testTag("inspector_text_editor"),
                            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                        )
                    } else {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = textContent.ifBlank { "(Empty file)" },
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                modifier = Modifier.padding(16.dp),
                            )
                        }
                    }
                }
            }

            // Metadata card
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text("Agent & Workspace Metadata", style = MaterialTheme.typography.labelLarge)
                    Text("Source Mini-App: ${artifact.sourceMiniApp}", style = MaterialTheme.typography.bodySmall)
                    Text("Path: mobant_workspace/${artifact.relativePath}", style = MaterialTheme.typography.labelSmall)
                    Text(
                        "Updated: ${formatTimestamp(artifact.updatedAtEpochMs)}",
                        style = MaterialTheme.typography.labelSmall,
                    )
                    if (artifact.metadataSummary.isNotBlank()) {
                        Text("Summary: ${artifact.metadataSummary}", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }

    if (showRenameDialog) {
        var newName by remember(artifact.name) { mutableStateOf(artifact.name) }
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            title = { Text("Rename Artifact") },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    singleLine = true,
                    label = { Text("New file name") },
                )
            },
            confirmButton = {
                Button(onClick = {
                    showRenameDialog = false
                    onRename(newName)
                }) {
                    Text("Rename")
                }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = false }) { Text("Cancel") }
            },
        )
    }

    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            title = { Text("Delete ${artifact.name}?") },
            text = { Text("This removes the file permanently from your local MOBANT workspace.") },
            confirmButton = {
                Button(onClick = {
                    showDeleteDialog = false
                    onDelete()
                }) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = false }) { Text("Cancel") }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SafEntryInspector(
    entry: SafEntry,
    textContent: String,
    activeTargetFolder: String,
    canWriteCurrentFolder: Boolean,
    isUnzipping: Boolean,
    showBackButton: Boolean,
    onBack: () -> Unit,
    onImportToWorkspace: () -> Unit,
    onEditImage: () -> Unit,
    onUnzipHere: () -> Unit,
    onUnzipToChosenSafFolder: (Uri) -> Unit,
    onUnzipToWorkspace: () -> Unit,
    onImportPdfToTutorials: (() -> Unit)? = null,
    onOpenInPdfStudio: (() -> Unit)? = null,
    onOpenInTextEditor: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val isImage = isEditableImageFile(entry.mimeType, entry.name)
    val isZip = ZipArchiveExtractor.isZipArchive(entry.mimeType, entry.name)
    val isPdf = entry.mimeType.equals("application/pdf", ignoreCase = true) ||
        entry.name.lowercase().endsWith(".pdf")
    val isEditableText = TextDocumentTools.isMarkdownOrTextFile(entry.mimeType, entry.name)

    val chooseExtractDirLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { treeUri ->
        if (treeUri != null) {
            onUnzipToChosenSafFolder(treeUri)
        }
    }

    Card(
        modifier = modifier.fillMaxSize(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (showBackButton) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to list")
                    }
                }
                Icon(
                    imageVector = when {
                        isZip -> Icons.Filled.FolderZip
                        isPdf -> Icons.Filled.PictureAsPdf
                        isImage -> Icons.Filled.Image
                        else -> Icons.Filled.FolderOpen
                    },
                    contentDescription = null,
                    tint = if (isZip) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(entry.name, style = MaterialTheme.typography.titleLarge)
                    Text(
                        "${entry.mimeType} • ${Formatter.formatShortFileSize(context, entry.sizeBytes)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (isImage) {
                    Button(
                        onClick = onEditImage,
                        modifier = Modifier.testTag("saf_edit_image_button"),
                    ) {
                        Icon(Icons.Filled.AutoFixHigh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Edit in Image Editor")
                    }
                }
                if (isPdf && onImportPdfToTutorials != null) {
                    Button(
                        onClick = onImportPdfToTutorials,
                        modifier = Modifier.testTag("saf_import_pdf_tutorials_button"),
                    ) {
                        Icon(Icons.Filled.AutoStories, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Import to Tutorials")
                    }
                }
                if (isPdf && onOpenInPdfStudio != null) {
                    FilledTonalButton(
                        onClick = onOpenInPdfStudio,
                        modifier = Modifier.testTag("saf_open_pdf_studio_button"),
                    ) {
                        Icon(Icons.Filled.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Edit / Inspect in PDF Studio")
                    }
                }
                if (isEditableText && onOpenInTextEditor != null) {
                    Button(
                        onClick = onOpenInTextEditor,
                        modifier = Modifier.testTag("saf_open_text_editor_button"),
                    ) {
                        Icon(Icons.Filled.EditNote, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Open in Text Studio")
                    }
                }

                FilledTonalButton(
                    onClick = onImportToWorkspace,
                    modifier = Modifier.testTag("saf_import_to_workspace_button"),
                ) {
                    Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Import Copy to /$activeTargetFolder")
                }
            }

            if (isZip) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            Icons.Filled.FolderZip,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(52.dp),
                        )
                        val fmtLabel = ZipArchiveExtractor.detectFormat(entry.mimeType, entry.name)?.label ?: "Archive"
                        Text("Tablet Storage $fmtLabel Archive", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "Extract safely into subfolder ${ZipArchiveExtractor.folderNameForArchive(entry.name)}/ directly on tablet storage or into MOBANT Workspace (password-protected ZIP/7Z supported).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                        if (isUnzipping) {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (canWriteCurrentFolder) {
                                Button(
                                    onClick = onUnzipHere,
                                    enabled = !isUnzipping,
                                    modifier = Modifier.testTag("saf_unzip_here_button"),
                                ) {
                                    Icon(Icons.Filled.Unarchive, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Unzip Here")
                                }
                            }
                            FilledTonalButton(
                                onClick = { chooseExtractDirLauncher.launch(null) },
                                enabled = !isUnzipping,
                                modifier = Modifier.testTag("saf_unzip_choose_folder_button"),
                            ) {
                                Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Unzip to Folder…")
                            }
                            OutlinedButton(
                                onClick = onUnzipToWorkspace,
                                enabled = !isUnzipping,
                                modifier = Modifier.testTag("saf_unzip_to_workspace_button"),
                            ) {
                                Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Unzip to /$activeTargetFolder")
                            }
                        }
                    }
                }
            } else if (isImage) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 200.dp, max = 360.dp),
                ) {
                    AsyncImage(
                        model = Uri.parse(entry.uriString),
                        contentDescription = "Preview of ${entry.name}",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            } else if (MobantViewModel.isTextReadable(entry.mimeType, entry.name)) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = textContent.ifBlank { "(Empty or unreadable text)" },
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
        }
    }
}

private fun formatTimestamp(epochMs: Long): String {
    val formatter = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
    return formatter.format(Date(epochMs))
}
