package com.example.ui.files

import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.session.WorkspaceAction
import com.example.ui.session.CopyOrMoveArtifactDialog
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.core.miniapp.ArtifactKind
import com.example.data.image.isEditableImageFile
import com.example.data.local.WorkspaceArtifactEntity
import com.example.data.storage.SafEntry
import com.example.data.storage.ZipArchiveExtractor
import com.example.ui.viewmodel.FileSourceMode
import com.example.ui.viewmodel.MobantUiState
import com.example.ui.viewmodel.MobantViewModel
import java.io.File

@Composable
internal fun WorkspaceArtifactRow(
    artifact: WorkspaceArtifactEntity,
    isSelected: Boolean,
    sizeFormatted: String,
    cacheBustToken: Long,
    hasSavedRecipe: Boolean,
    resolveFile: (String) -> File,
    onClick: () -> Unit,
    onEditImage: () -> Unit,
) {
    val context = LocalContext.current
    val isImage = isEditableImageFile(artifact.mimeType, artifact.name) || artifact.kind == ArtifactKind.PHOTO.name
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        else MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = if (isSelected) 1.5.dp else 1.dp,
            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("artifact_row_${artifact.id}"),
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, top = 10.dp, bottom = 10.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (isImage) {
                val file = resolveFile(artifact.relativePath)
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(file)
                        .memoryCacheKey("${file.absolutePath}_${artifact.updatedAtEpochMs}_$cacheBustToken")
                        .diskCacheKey("${file.absolutePath}_${artifact.updatedAtEpochMs}_$cacheBustToken")
                        .build(),
                    contentDescription = artifact.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(10.dp)),
                )
            } else {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.size(48.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = when {
                                artifact.kind == ArtifactKind.VIDEO.name -> Icons.Filled.PlayCircle
                                artifact.kind == ArtifactKind.QR_ARTIFACT.name -> Icons.Filled.QrCode2
                                ZipArchiveExtractor.isZipArchive(artifact.mimeType, artifact.name) ->
                                    Icons.Filled.FolderZip
                                else -> Icons.Filled.Description
                            },
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = artifact.name,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = buildString {
                        append("/${artifact.folderName} • $sizeFormatted • ${artifact.sourceMiniApp}")
                        if (hasSavedRecipe) append(" • Recipe saved")
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (hasSavedRecipe) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }

            if (isImage) {
                IconButton(
                    onClick = onEditImage,
                    modifier = Modifier.testTag("artifact_row_edit_${artifact.id}"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.AutoFixHigh,
                        contentDescription = "Edit ${artifact.name} in Image Editor",
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}

@Composable
internal fun SafEntryRow(
    entry: SafEntry,
    isSelected: Boolean,
    sizeFormatted: String,
    onClick: () -> Unit,
    onEditImage: () -> Unit,
) {
    val isImage = !entry.isDirectory && isEditableImageFile(entry.mimeType, entry.name)
    val isZip = !entry.isDirectory && ZipArchiveExtractor.isZipArchive(entry.mimeType, entry.name)
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (isSelected) MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
        else MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, top = 10.dp, bottom = 10.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = when {
                    entry.isDirectory -> Icons.Filled.Folder
                    isZip -> Icons.Filled.FolderZip
                    isImage -> Icons.Filled.Image
                    else -> Icons.Filled.Description
                },
                contentDescription = null,
                tint = when {
                    entry.isDirectory || isZip -> MaterialTheme.colorScheme.secondary
                    else -> MaterialTheme.colorScheme.primary
                },
                modifier = Modifier.size(28.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = entry.name,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (entry.isDirectory) "Folder" else "$sizeFormatted • ${entry.mimeType}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (isImage) {
                IconButton(
                    onClick = onEditImage,
                ) {
                    Icon(
                        imageVector = Icons.Filled.AutoFixHigh,
                        contentDescription = "Edit ${entry.name} in Image Editor",
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}

@Composable
internal fun InspectorOrEmptyPane(
    uiState: MobantUiState,
    viewModel: MobantViewModel,
    showBackButton: Boolean,
    onBack: () -> Unit,
    onPickMedia: () -> Unit,
    onLaunchCamera: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (uiState.fileSourceMode == FileSourceMode.SAF_TREE && uiState.selectedSafEntry != null) {
        val safEntry = uiState.selectedSafEntry
        val canWriteCurrentFolder = uiState.safBreadcrumb.lastOrNull()?.canWrite ?: true
        SafEntryInspector(
            entry = safEntry,
            textContent = uiState.selectedSafText,
            activeTargetFolder = uiState.activeTargetFolder,
            canWriteCurrentFolder = canWriteCurrentFolder,
            isUnzipping = uiState.isUnzipping,
            showBackButton = showBackButton,
            onBack = onBack,
            onImportToWorkspace = { viewModel.importSafEntryToWorkspace(safEntry) },
            onEditImage = { viewModel.handoffEditSafImage(safEntry, fromMiniApp = "Tablet Storage") },
            onUnzipHere = { viewModel.unzipSafEntryIntoCurrentFolder(safEntry) },
            onUnzipToChosenSafFolder = { destTreeUri ->
                viewModel.unzipUriToSafFolder(Uri.parse(safEntry.uriString), safEntry.name, destTreeUri)
            },
            onUnzipToWorkspace = {
                viewModel.unzipUriToWorkspace(
                    zipUri = Uri.parse(safEntry.uriString),
                    archiveName = safEntry.name,
                    targetFolderName = uiState.activeTargetFolder,
                )
            },
            onImportPdfToTutorials = {
                viewModel.inspectPdfFromUri(Uri.parse(safEntry.uriString), navigateToTutorials = true)
            },
            onOpenInPdfStudio = {
                viewModel.handoffEditSafPdf(Uri.parse(safEntry.uriString), fromMiniApp = "File Manager")
            },
            onOpenInTextEditor = {
                viewModel.handoffEditSafText(Uri.parse(safEntry.uriString), fromMiniApp = "File Manager")
            },
            modifier = modifier,
        )
    } else if (uiState.fileSourceMode == FileSourceMode.WORKSPACE && uiState.selectedArtifact != null) {
        val artifact = uiState.selectedArtifact
        val sessionState by viewModel.sessionState.collectAsStateWithLifecycle()
        val accessibleWorkspaces by viewModel.accessibleWorkspaces.collectAsStateWithLifecycle()
        var showCopyMoveDialog by remember(artifact.id) { mutableStateOf(false) }
        val canWrite = sessionState.can(WorkspaceAction.WRITE_CONTENT)
        val canDelete = sessionState.can(WorkspaceAction.DELETE_CONTENT)
        val hasOtherWorkspace = accessibleWorkspaces.any { it.id != sessionState.activeWorkspaceId }

        WorkspaceArtifactInspector(
            artifact = artifact,
            textContent = uiState.selectedArtifactText,
            isEditing = uiState.isEditingText,
            pinnedFolders = uiState.pinnedFolders,
            resolveFile = viewModel.repository.storageEngine::resolveFile,
            getShareUri = viewModel.repository.storageEngine::getShareUri,
            showBackButton = showBackButton,
            onBack = onBack,
            onToggleEdit = viewModel::setEditingText,
            onSaveText = { updated -> viewModel.saveEditedArtifactText(artifact, updated) },
            onRename = { newName -> viewModel.renameArtifact(artifact, newName) },
            onDelete = { viewModel.deleteArtifact(artifact) },
            onExportToUri = { destUri -> viewModel.exportArtifactToUri(artifact, destUri) },
            onCopyToSaf = { folder -> viewModel.exportArtifactToSafTree(artifact, folder) },
            onCaptureIntoFolder = { viewModel.handoffCaptureIntoFolder(artifact.folderName) },
            onEditImage = { viewModel.handoffEditWorkspaceImage(artifact, fromMiniApp = "File Manager") },
            onUnzipToWorkspace = { viewModel.unzipWorkspaceArtifact(artifact) },
            onUnzipToSafFolder = { destTreeUri -> viewModel.unzipWorkspaceArtifactToSafFolder(artifact, destTreeUri) },
            onImportPdfToTutorials = {
                viewModel.inspectPdfFromWorkspaceArtifact(artifact, navigateToTutorials = true)
            },
            onOpenInPdfStudio = {
                viewModel.handoffEditWorkspacePdf(artifact, fromMiniApp = "File Manager")
            },
            onInspectPdfFormatLab = {
                viewModel.handoffInspectWorkspacePdf(artifact, fromMiniApp = "File Manager", openFormatLab = true)
            },
            onOpenInTextEditor = {
                viewModel.handoffEditWorkspaceText(artifact, fromMiniApp = "File Manager")
            },
            onSendToServer = {
                viewModel.handoffSendArtifactToServer(artifact, fromMiniApp = "File Manager")
            },
            onSendToMcp = {
                viewModel.handoffSendArtifactToMcp(artifact, fromMiniApp = "File Manager")
            },
            onEmailViaMcp = if (uiState.mcpServers.servers.isNotEmpty()) {
                { viewModel.handoffEmailArtifactViaMcp(artifact, fromMiniApp = "File Manager") }
            } else {
                null
            },
            onCopyOrMoveWorkspace = if (hasOtherWorkspace) {
                { showCopyMoveDialog = true }
            } else {
                null
            },
            canWrite = canWrite,
            canDelete = canDelete,
            isUnzipping = uiState.isUnzipping,
            cacheBustToken = uiState.imageCacheBustToken,
            modifier = modifier,
        )

        if (showCopyMoveDialog) {
            CopyOrMoveArtifactDialog(
                artifactName = artifact.name,
                sourceWorkspaceId = sessionState.activeWorkspaceId,
                accessibleWorkspaces = accessibleWorkspaces,
                canMoveFromSource = canDelete,
                onConfirm = { targetWorkspace, moveInsteadOfCopy ->
                    if (moveInsteadOfCopy) {
                        viewModel.moveArtifactToWorkspace(artifact, targetWorkspace)
                    } else {
                        viewModel.copyArtifactToWorkspace(artifact, targetWorkspace)
                    }
                },
                onDismiss = { showCopyMoveDialog = false },
            )
        }
    } else {
        WorkspaceEmptyListCard(
            onLaunchCamera = onLaunchCamera,
            onImportMedia = onPickMedia,
            modifier = modifier,
        )
    }
}

@Composable
internal fun WorkspaceEmptyListCard(
    onLaunchCamera: () -> Unit,
    onImportMedia: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Image(
                painter = painterResource(id = R.drawable.img_empty_workspace_1797585542118),
                contentDescription = "Empty workspace illustration",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth(0.7f)
                    .height(160.dp)
                    .clip(RoundedCornerShape(16.dp)),
            )
            Spacer(Modifier.height(16.dp))
            Text("Ready for Artifacts", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(6.dp))
            Text(
                "Capture photos, videos, or QR payloads in Camera, or import media with Android Photo Picker.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = onLaunchCamera) {
                    Icon(Icons.Filled.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Open Camera")
                }
                OutlinedButton(onClick = onImportMedia) {
                    Icon(Icons.Filled.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Import")
                }
            }
        }
    }
}
