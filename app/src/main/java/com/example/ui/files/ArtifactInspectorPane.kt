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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DriveFileMove
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Unarchive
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.miniapp.ArtifactKind
import com.example.data.image.isEditableImageFile
import com.example.data.local.PinnedFolderEntity
import com.example.data.local.WorkspaceArtifactEntity
import com.example.data.storage.ZipArchiveExtractor
import com.example.data.text.TextDocumentCodec
import java.io.File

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
    onSendToMcp: (() -> Unit)? = null,
    onEmailViaMcp: (() -> Unit)? = null,
    onCopyOrMoveWorkspace: (() -> Unit)? = null,
    canWrite: Boolean = true,
    canDelete: Boolean = true,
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
    val isEditableText = TextDocumentCodec.isMarkdownOrTextFile(artifact.mimeType, artifact.name)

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
                if (!canWrite) {
                    androidx.compose.material3.Surface(
                        shape = androidx.compose.foundation.shape.RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    ) {
                        Text(
                            text = "Read-only",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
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
                if (onSendToMcp != null) {
                    AssistChip(
                        onClick = onSendToMcp,
                        leadingIcon = { Icon(Icons.Filled.Extension, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        label = { Text("Send to MCP") },
                        modifier = Modifier.testTag("inspector_send_mcp_button"),
                    )
                }
                if (onEmailViaMcp != null) {
                    AssistChip(
                        onClick = onEmailViaMcp,
                        leadingIcon = { Icon(Icons.Filled.Email, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        label = { Text("Email (MCP)") },
                        modifier = Modifier.testTag("inspector_email_mcp_button"),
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
                if (onCopyOrMoveWorkspace != null) {
                    AssistChip(
                        onClick = onCopyOrMoveWorkspace,
                        leadingIcon = { Icon(Icons.Filled.SwapHoriz, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        label = { Text("Copy / Move") },
                        modifier = Modifier.testTag("inspector_copy_move_workspace_button"),
                    )
                }
                AssistChip(
                    onClick = { showRenameDialog = true },
                    enabled = canWrite,
                    leadingIcon = { Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    label = { Text("Rename") },
                )
                AssistChip(
                    onClick = { showDeleteDialog = true },
                    enabled = canDelete,
                    leadingIcon = { Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    label = { Text("Delete") },
                    modifier = Modifier.testTag("inspector_delete_button"),
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            ArtifactPreviewSection(
                context = context,
                artifact = artifact,
                isZip = isZip,
                isUnzipping = isUnzipping,
                isEditing = isEditing,
                editorText = editorText,
                textContent = textContent,
                cacheBustToken = cacheBustToken,
                resolveFile = resolveFile,
                getShareUri = getShareUri,
                onUnzipToWorkspace = onUnzipToWorkspace,
                onLaunchUnzipDestinationTree = { unzipDestinationTreeLauncher.launch(null) },
                onEditorTextChange = { editorText = it },
                onCancelEdit = {
                    editorText = textContent
                    onToggleEdit(false)
                },
                onSaveText = onSaveText,
                onStartEdit = {
                    if (canWrite) onToggleEdit(true)
                },
            )

            ArtifactMetadataCard(artifact = artifact)
        }
    }

    if (showRenameDialog) {
        ArtifactRenameDialog(
            currentName = artifact.name,
            onDismiss = { showRenameDialog = false },
            onConfirm = { newName ->
                showRenameDialog = false
                onRename(newName)
            },
        )
    }

    if (showDeleteDialog) {
        ArtifactDeleteDialog(
            artifactName = artifact.name,
            onDismiss = { showDeleteDialog = false },
            onConfirm = {
                showDeleteDialog = false
                onDelete()
            },
        )
    }
}
