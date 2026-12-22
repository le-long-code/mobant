package com.example.ui.files

import android.net.Uri
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Unarchive
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.data.image.isEditableImageFile
import com.example.data.storage.SafEntry
import com.example.data.storage.ZipArchiveExtractor
import com.example.data.text.TextDocumentCodec
import com.example.ui.viewmodel.MobantViewModel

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
    val isEditableText = TextDocumentCodec.isMarkdownOrTextFile(entry.mimeType, entry.name)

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
