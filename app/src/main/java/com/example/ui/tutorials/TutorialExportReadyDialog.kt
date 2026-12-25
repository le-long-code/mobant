package com.example.ui.tutorials

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DriveFileMove
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.IosShare
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.capture.SlideLevel
import com.example.data.export.TutorialExportFormat
import com.example.data.export.TutorialExportResult
import com.example.data.local.PinnedFolderEntity
import com.example.data.local.WorkspaceArtifactEntity

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TutorialExportReadyDialog(
    result: TutorialExportResult,
    pinnedFolders: List<PinnedFolderEntity>,
    getShareUri: (String) -> Uri,
    onExportArtifactToUri: (WorkspaceArtifactEntity, Uri) -> Unit,
    onCopyAllToSaf: (List<WorkspaceArtifactEntity>, PinnedFolderEntity) -> Unit,
    onOpenInFiles: (WorkspaceArtifactEntity) -> Unit,
    onInspectPdfLab: ((WorkspaceArtifactEntity) -> Unit)? = null,
    onSendArtifactToServer: ((WorkspaceArtifactEntity) -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var showSafMenu by remember { mutableStateOf(false) }

    val pdfArtifact = result.pdfArtifact
    val markdownArtifact = result.markdownArtifact
    val zipArtifact = result.zipArtifact
    val allArtifacts = remember(result) {
        listOfNotNull(zipArtifact, pdfArtifact, markdownArtifact)
    }

    val savePdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf"),
    ) { destUri ->
        if (destUri != null && pdfArtifact != null) {
            onExportArtifactToUri(pdfArtifact, destUri)
        }
    }

    val saveMarkdownLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/markdown"),
    ) { destUri ->
        if (destUri != null && markdownArtifact != null) {
            onExportArtifactToUri(markdownArtifact, destUri)
        }
    }

    val saveZipLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip"),
    ) { destUri ->
        if (destUri != null && zipArtifact != null) {
            onExportArtifactToUri(zipArtifact, destUri)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                when (result.options.exportFormat) {
                    TutorialExportFormat.CROPPED_IMAGES_ZIP -> "Cropped Zones Exported"
                    TutorialExportFormat.SUBJECT_CUTOUTS_ZIP -> "Subject Cutouts Exported"
                    else -> "Slideshow Exported"
                },
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .testTag("tutorial_export_dialog"),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val rangeNote = if (result.options.isLevelFiltered) {
                    " • ${SlideLevel.formatRangeLabel(result.options.minLevel, result.options.maxLevel)}"
                } else {
                    ""
                }
                val summaryText = when (result.options.exportFormat) {
                    TutorialExportFormat.CROPPED_IMAGES_ZIP -> buildString {
                        append("Exported ${result.zipImageCount} image(s) for \"${result.projectTitle}\" ")
                        append("(${result.croppedCount} cropped")
                        if (result.fallbackFullImageCount > 0) {
                            append(", ${result.fallbackFullImageCount} full fallback")
                        }
                        if (result.skippedNoZoneCount > 0) {
                            append(", ${result.skippedNoZoneCount} skipped without zone")
                        }
                        if (result.failedCropCount > 0) {
                            append(", ${result.failedCropCount} failed")
                        }
                        append("$rangeNote) into /tutorials.")
                    }
                    TutorialExportFormat.SUBJECT_CUTOUTS_ZIP -> buildString {
                        append("Exported ${result.cutoutCount} transparent WebP cutout(s) across ${result.cutoutSlideCount} slide(s) for \"${result.projectTitle}\" ")
                        append("(${result.options.cutoutWebpMode.label}")
                        if (result.skippedNoZoneCount > 0) {
                            append(", ${result.skippedNoZoneCount} slide(s) without cutouts skipped")
                        }
                        if (result.failedCropCount > 0) {
                            append(", ${result.failedCropCount} failed")
                        }
                        append("$rangeNote) into /tutorials.")
                    }
                    else ->
                        "Exported ${result.slideCount} active slide(s) for \"${result.projectTitle}\" " +
                            "(${result.options.exportFormat.label} • ${result.options.contentMode.label}, " +
                            "${result.options.pageSizePreset.label}, ${result.options.orientation.label}$rangeNote) into /tutorials."
                }
                Text(
                    summaryText,
                    style = MaterialTheme.typography.bodyMedium,
                )

                if (result.repoVerified) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("tutorial_export_repo_verified_banner"),
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Verified,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                            Column {
                                Text(
                                    text = "Round-Trip Verified • v${result.repoRevision} • ${result.repoAssetEncoding.shortLabel}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                                val detailText = buildString {
                                    append("${result.repoEmbeddedAssetCount} asset(s) embedded")
                                    if (result.repoAssetsBytes > 0L) {
                                        append(" (${Formatter.formatShortFileSize(context, result.repoAssetsBytes)})")
                                    }
                                    if (result.repoAssetEncoding.usesPatches) {
                                        append(" • ${result.repoKeyframeCount} KF, ${result.repoPatchCount} patch")
                                        if (result.repoFallbackCount > 0) {
                                            append(", ${result.repoFallbackCount} fb")
                                        }
                                    }
                                }
                                Text(
                                    text = detailText,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                                )
                            }
                        }
                    }
                }

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (zipArtifact != null) {
                            Row(
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.testTag("tutorial_export_zip_row"),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.FolderZip,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.tertiary,
                                    modifier = Modifier.size(18.dp),
                                )
                                Column {
                                    Text(
                                        text = "${zipArtifact.name} (${Formatter.formatShortFileSize(context, zipArtifact.sizeBytes)})",
                                        style = MaterialTheme.typography.labelMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    val folder = result.zipRootFolderName ?: zipArtifact.name.removeSuffix(".zip")
                                    Text(
                                        text = when (result.options.exportFormat) {
                                            TutorialExportFormat.CROPPED_IMAGES_ZIP ->
                                                "Unzips into subfolder: $folder/ (${result.croppedCount} cropped, ${result.fallbackFullImageCount} full + index.json)"
                                            TutorialExportFormat.SUBJECT_CUTOUTS_ZIP ->
                                                "Unzips into subfolder: $folder/ (${result.cutoutCount} transparent .webp + index.json)"
                                            else ->
                                                "Unzips into subfolder: $folder/ (${result.zipImageCount} image(s))"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                        if (pdfArtifact != null) {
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
                                    text = "${pdfArtifact.name} (${Formatter.formatShortFileSize(context, pdfArtifact.sizeBytes)})",
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        if (markdownArtifact != null) {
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
                                    text = "${markdownArtifact.name} (${Formatter.formatShortFileSize(context, markdownArtifact.sizeBytes)})",
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (zipArtifact != null) {
                        OutlinedButton(
                            onClick = {
                                shareSingleArtifact(
                                    context = context,
                                    uri = getShareUri(zipArtifact.relativePath),
                                    mimeType = "application/zip",
                                    subject = "${result.projectTitle} (ZIP Archive)",
                                    chooserTitle = "Share Tutorial ZIP",
                                )
                            },
                            modifier = Modifier.testTag("tutorial_export_share_zip_button"),
                        ) {
                            Icon(Icons.Filled.FolderZip, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Share ZIP")
                        }

                        OutlinedButton(
                            onClick = { saveZipLauncher.launch(zipArtifact.name) },
                            modifier = Modifier.testTag("tutorial_export_saf_zip_button"),
                        ) {
                            Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Save ZIP (SAF)")
                        }
                    }

                    if (pdfArtifact != null) {
                        OutlinedButton(
                            onClick = {
                                shareSingleArtifact(
                                    context = context,
                                    uri = getShareUri(pdfArtifact.relativePath),
                                    mimeType = "application/pdf",
                                    subject = "${result.projectTitle} (PDF)",
                                    chooserTitle = "Share Tutorial PDF",
                                )
                            },
                            modifier = Modifier.testTag("tutorial_export_share_pdf_button"),
                        ) {
                            Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Share PDF")
                        }
                    }

                    if (markdownArtifact != null) {
                        OutlinedButton(
                            onClick = {
                                shareSingleArtifact(
                                    context = context,
                                    uri = getShareUri(markdownArtifact.relativePath),
                                    mimeType = "text/markdown",
                                    subject = "${result.projectTitle} (Markdown)",
                                    chooserTitle = "Share Markdown",
                                )
                            },
                            modifier = Modifier.testTag("tutorial_export_share_md_button"),
                        ) {
                            Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Share MD")
                        }
                    }

                    if (allArtifacts.size > 1) {
                        OutlinedButton(
                            onClick = {
                                val uris = ArrayList(allArtifacts.map { getShareUri(it.relativePath) })
                                val shareIntent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                                    type = "*/*"
                                    putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                                    putExtra(Intent.EXTRA_SUBJECT, result.projectTitle)
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                context.startActivity(Intent.createChooser(shareIntent, "Share Tutorial Export"))
                            },
                            modifier = Modifier.testTag("tutorial_export_share_both_button"),
                        ) {
                            Icon(Icons.Filled.IosShare, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (allArtifacts.size == 2) "Share Both" else "Share All")
                        }
                    }

                    if (pdfArtifact != null) {
                        OutlinedButton(
                            onClick = { savePdfLauncher.launch(pdfArtifact.name) },
                            modifier = Modifier.testTag("tutorial_export_saf_pdf_button"),
                        ) {
                            Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Save PDF (SAF)")
                        }
                    }

                    if (markdownArtifact != null) {
                        OutlinedButton(
                            onClick = { saveMarkdownLauncher.launch(markdownArtifact.name) },
                            modifier = Modifier.testTag("tutorial_export_saf_md_button"),
                        ) {
                            Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Save MD (SAF)")
                        }
                    }

                    val primarySendArtifact = zipArtifact ?: pdfArtifact ?: markdownArtifact
                    if (primarySendArtifact != null && onSendArtifactToServer != null) {
                        OutlinedButton(
                            onClick = { onSendArtifactToServer(primarySendArtifact) },
                            modifier = Modifier.testTag("tutorial_export_send_server_button"),
                        ) {
                            Icon(Icons.Filled.IosShare, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Send to Server")
                        }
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
                                            onCopyAllToSaf(allArtifacts, folder)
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
                onClick = { onOpenInFiles(result.primaryArtifact) },
                modifier = Modifier.testTag("tutorial_export_open_files_button"),
            ) {
                Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Open in Files")
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                val pdf = result.pdfArtifact
                if (pdf != null && onInspectPdfLab != null) {
                    TextButton(
                        onClick = { onInspectPdfLab(pdf) },
                        modifier = Modifier.testTag("tutorial_export_inspect_pdf_lab_button"),
                    ) {
                        Text("Inspect PDF Lab")
                    }
                }
                TextButton(onClick = onDismiss) { Text("Done") }
            }
        },
    )
}

private fun shareSingleArtifact(
    context: Context,
    uri: Uri,
    mimeType: String,
    subject: String,
    chooserTitle: String,
) {
    val shareIntent = Intent(Intent.ACTION_SEND).apply {
        type = mimeType
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_SUBJECT, subject)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(shareIntent, chooserTitle))
}
