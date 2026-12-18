package com.example.ui.files

import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.NoteAdd
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.core.miniapp.ArtifactKind
import com.example.data.local.WorkspaceArtifactEntity
import com.example.data.storage.SafEntry
import com.example.data.storage.WorkspaceStorageEngine
import com.example.ui.viewmodel.ArtifactFilter
import com.example.ui.viewmodel.FileSourceMode
import com.example.ui.viewmodel.MobantUiState
import com.example.ui.viewmodel.MobantViewModel

@Composable
fun FileManagerMiniAppScreen(
    uiState: MobantUiState,
    viewModel: MobantViewModel,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var showNewFolderDialog by remember { mutableStateOf(false) }
    var showNewNoteDialog by remember { mutableStateOf(false) }
    var compactShowingDetail by remember { mutableStateOf(false) }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 10),
    ) { uris ->
        if (uris.isNotEmpty()) {
            val target = uiState.selectedWorkspaceFolderFilter ?: WorkspaceStorageEngine.FOLDER_IMPORTS
            viewModel.importMediaUris(uris, target)
        }
    }

    val safTreeLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { treeUri ->
        if (treeUri != null) {
            viewModel.pinSafFolder(treeUri)
        }
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val isSplitPane = maxWidth >= 720.dp

        if (!isSplitPane && compactShowingDetail) {
            BackHandler { compactShowingDetail = false }
        }

        if (isSplitPane) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                FileBrowserPane(
                    uiState = uiState,
                    viewModel = viewModel,
                    onPickMedia = {
                        photoPickerLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo),
                        )
                    },
                    onMountSafFolder = { safTreeLauncher.launch(null) },
                    onOpenNewFolder = { showNewFolderDialog = true },
                    onOpenNewNote = { showNewNoteDialog = true },
                    onItemClicked = { compactShowingDetail = true },
                    modifier = Modifier
                        .weight(0.46f)
                        .fillMaxHeight(),
                )

                InspectorOrEmptyPane(
                    uiState = uiState,
                    viewModel = viewModel,
                    showBackButton = false,
                    onBack = {},
                    onPickMedia = {
                        photoPickerLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo),
                        )
                    },
                    onLaunchCamera = {
                        val target = uiState.selectedWorkspaceFolderFilter ?: uiState.activeTargetFolder
                        viewModel.handoffCaptureIntoFolder(target)
                    },
                    modifier = Modifier
                        .weight(0.54f)
                        .fillMaxHeight(),
                )
            }
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(12.dp),
            ) {
                if (compactShowingDetail && (uiState.selectedArtifact != null || uiState.selectedSafEntry != null)) {
                    InspectorOrEmptyPane(
                        uiState = uiState,
                        viewModel = viewModel,
                        showBackButton = true,
                        onBack = { compactShowingDetail = false },
                        onPickMedia = {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo),
                            )
                        },
                        onLaunchCamera = {
                            val target = uiState.selectedWorkspaceFolderFilter ?: uiState.activeTargetFolder
                            viewModel.handoffCaptureIntoFolder(target)
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    FileBrowserPane(
                        uiState = uiState,
                        viewModel = viewModel,
                        onPickMedia = {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo),
                            )
                        },
                        onMountSafFolder = { safTreeLauncher.launch(null) },
                        onOpenNewFolder = { showNewFolderDialog = true },
                        onOpenNewNote = { showNewNoteDialog = true },
                        onItemClicked = { compactShowingDetail = true },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
    }

    if (showNewFolderDialog) {
        var folderName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showNewFolderDialog = false },
            title = { Text("Create Workspace Folder") },
            text = {
                OutlinedTextField(
                    value = folderName,
                    onValueChange = { folderName = it },
                    singleLine = true,
                    label = { Text("Folder name (e.g. field_audit)") },
                    modifier = Modifier.testTag("new_folder_input"),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.createFolder(folderName)
                        showNewFolderDialog = false
                    },
                    enabled = folderName.isNotBlank(),
                    modifier = Modifier.testTag("confirm_new_folder_button"),
                ) {
                    Text("Create")
                }
            },
            dismissButton = {
                TextButton(onClick = { showNewFolderDialog = false }) { Text("Cancel") }
            },
        )
    }

    if (showNewNoteDialog) {
        var fileName by remember { mutableStateOf("agent_note.md") }
        var body by remember { mutableStateOf("# Field Note\n\n") }
        AlertDialog(
            onDismissRequest = { showNewNoteDialog = false },
            title = { Text("New Workspace Document") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = fileName,
                        onValueChange = { fileName = it },
                        singleLine = true,
                        label = { Text("Filename (.md, .json, .txt)") },
                        modifier = Modifier.testTag("new_doc_filename_input"),
                    )
                    OutlinedTextField(
                        value = body,
                        onValueChange = { body = it },
                        minLines = 4,
                        maxLines = 8,
                        label = { Text("Initial content") },
                        modifier = Modifier.testTag("new_doc_content_input"),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val target = uiState.selectedWorkspaceFolderFilter ?: WorkspaceStorageEngine.FOLDER_NOTES
                        viewModel.createTextDocument(target, fileName, body)
                        showNewNoteDialog = false
                    },
                    enabled = fileName.isNotBlank(),
                    modifier = Modifier.testTag("confirm_new_doc_button"),
                ) {
                    Text("Save File")
                }
            },
            dismissButton = {
                TextButton(onClick = { showNewNoteDialog = false }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun FileBrowserPane(
    uiState: MobantUiState,
    viewModel: MobantViewModel,
    onPickMedia: () -> Unit,
    onMountSafFolder: () -> Unit,
    onOpenNewFolder: () -> Unit,
    onOpenNewNote: () -> Unit,
    onItemClicked: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            SegmentedButton(
                selected = uiState.fileSourceMode == FileSourceMode.WORKSPACE,
                onClick = { viewModel.setWorkspaceFolderFilter(uiState.selectedWorkspaceFolderFilter) },
                shape = SegmentedButtonDefaults.itemShape(0, 2),
                modifier = Modifier.testTag("files_mode_workspace"),
            ) {
                Text("Workspace (${uiState.artifacts.size})", maxLines = 1)
            }
            SegmentedButton(
                selected = uiState.fileSourceMode == FileSourceMode.SAF_TREE,
                onClick = {
                    val tree = uiState.selectedSafTree ?: uiState.pinnedFolders.firstOrNull()
                    if (tree != null) {
                        viewModel.openSafTree(tree)
                    } else {
                        onMountSafFolder()
                    }
                },
                shape = SegmentedButtonDefaults.itemShape(1, 2),
                modifier = Modifier.testTag("files_mode_saf"),
            ) {
                Text("Tablet Folders (${uiState.pinnedFolders.size})", maxLines = 1)
            }
        }

        // Action strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(
                onClick = {
                    val target = uiState.selectedWorkspaceFolderFilter ?: uiState.activeTargetFolder
                    viewModel.handoffCaptureIntoFolder(target)
                },
                modifier = Modifier.testTag("files_capture_here_button"),
            ) {
                Icon(Icons.Filled.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Capture Here")
            }

            OutlinedButton(
                onClick = onPickMedia,
                modifier = Modifier.testTag("files_import_media_button"),
            ) {
                Icon(Icons.Filled.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Import Media")
            }

            OutlinedButton(
                onClick = onOpenNewNote,
                modifier = Modifier.testTag("files_new_doc_button"),
            ) {
                Icon(Icons.Filled.NoteAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("New Doc")
            }

            OutlinedButton(
                onClick = onOpenNewFolder,
                modifier = Modifier.testTag("files_new_folder_button"),
            ) {
                Icon(Icons.Filled.CreateNewFolder, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Folder")
            }

            OutlinedButton(
                onClick = onMountSafFolder,
                modifier = Modifier.testTag("files_mount_saf_button"),
            ) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Mount Tablet Folder")
            }
        }

        if (uiState.fileSourceMode == FileSourceMode.WORKSPACE) {
            OutlinedTextField(
                value = uiState.searchQuery,
                onValueChange = viewModel::setSearchQuery,
                placeholder = { Text("Search artifacts, QR payloads, tags...") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = {
                    if (uiState.searchQuery.isNotEmpty()) {
                        IconButton(onClick = { viewModel.setSearchQuery("") }) {
                            Icon(Icons.Filled.Close, contentDescription = "Clear search")
                        }
                    }
                },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("files_search_input"),
            )

            // Folder pills
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = uiState.selectedWorkspaceFolderFilter == null,
                    onClick = { viewModel.setWorkspaceFolderFilter(null) },
                    label = { Text("All Folders") },
                )
                uiState.workspaceFolders.forEach { folder ->
                    FilterChip(
                        selected = uiState.selectedWorkspaceFolderFilter == folder,
                        onClick = { viewModel.setWorkspaceFolderFilter(folder) },
                        leadingIcon = { Icon(Icons.Filled.Folder, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        label = { Text("/$folder") },
                    )
                }
            }

            // Type filter pills
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ArtifactFilter.entries.forEach { filter ->
                    FilterChip(
                        selected = uiState.artifactFilter == filter,
                        onClick = { viewModel.setArtifactFilter(filter) },
                        label = { Text(filter.label) },
                    )
                }
            }

            if (uiState.filteredArtifacts.isEmpty()) {
                WorkspaceEmptyListCard(
                    onLaunchCamera = {
                        val target = uiState.selectedWorkspaceFolderFilter ?: uiState.activeTargetFolder
                        viewModel.handoffCaptureIntoFolder(target)
                    },
                    onImportMedia = onPickMedia,
                    modifier = Modifier.weight(1f),
                )
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 16.dp),
                ) {
                    items(uiState.filteredArtifacts, key = { it.id }) { artifact ->
                        WorkspaceArtifactRow(
                            artifact = artifact,
                            isSelected = uiState.selectedArtifact?.id == artifact.id,
                            sizeFormatted = Formatter.formatShortFileSize(context, artifact.sizeBytes),
                            resolveFile = viewModel.repository.storageEngine::resolveFile,
                            onClick = {
                                viewModel.selectWorkspaceArtifact(artifact)
                                onItemClicked()
                            },
                        )
                    }
                }
            }
        } else {
            // SAF Tablet Folders view
            if (uiState.pinnedFolders.isEmpty()) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text("No Tablet Folders Mounted Yet", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Use Android's Storage Access Framework (SAF) to safely mount Downloads, Documents, or any tablet folder without broad storage permissions.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Button(onClick = onMountSafFolder) {
                            Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Choose Tablet Folder")
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    uiState.pinnedFolders.forEach { folder ->
                        val selected = uiState.selectedSafTree?.treeUri == folder.treeUri
                        FilterChip(
                            selected = selected,
                            onClick = { viewModel.openSafTree(folder) },
                            leadingIcon = { Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            trailingIcon = {
                                IconButton(
                                    onClick = { viewModel.unpinSafFolder(folder) },
                                ) {
                                    Icon(Icons.Filled.Delete, contentDescription = "Unmount ${folder.displayName}", modifier = Modifier.size(16.dp))
                                }
                            },
                            label = { Text(folder.displayName) },
                        )
                    }
                }

                if (uiState.safBreadcrumb.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextButton(onClick = { viewModel.navigateSafBreadcrumb(-1) }) {
                            Text(uiState.selectedSafTree?.displayName ?: "Root")
                        }
                        uiState.safBreadcrumb.forEachIndexed { idx, crumb ->
                            Text("/")
                            TextButton(onClick = { viewModel.navigateSafBreadcrumb(idx) }) {
                                Text(crumb.name)
                            }
                        }
                    }
                }

                if (uiState.isSafLoading) {
                    Box(modifier = Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(bottom = 16.dp),
                    ) {
                        items(uiState.safEntries, key = { it.uriString }) { entry ->
                            SafEntryRow(
                                entry = entry,
                                isSelected = uiState.selectedSafEntry?.uriString == entry.uriString,
                                sizeFormatted = Formatter.formatShortFileSize(context, entry.sizeBytes),
                                onClick = {
                                    viewModel.selectSafEntry(entry)
                                    if (!entry.isDirectory) onItemClicked()
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WorkspaceArtifactRow(
    artifact: WorkspaceArtifactEntity,
    isSelected: Boolean,
    sizeFormatted: String,
    resolveFile: (String) -> java.io.File,
    onClick: () -> Unit,
) {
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
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (artifact.kind == ArtifactKind.PHOTO.name || artifact.mimeType.startsWith("image/")) {
                AsyncImage(
                    model = resolveFile(artifact.relativePath),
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
                                artifact.mimeType == "application/zip" || artifact.name.endsWith(".zip", ignoreCase = true) ->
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
                    text = "/${artifact.folderName} • $sizeFormatted • ${artifact.sourceMiniApp}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun SafEntryRow(
    entry: SafEntry,
    isSelected: Boolean,
    sizeFormatted: String,
    onClick: () -> Unit,
) {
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
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = if (entry.isDirectory) Icons.Filled.Folder else Icons.Filled.Description,
                contentDescription = null,
                tint = if (entry.isDirectory) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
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
        }
    }
}

@Composable
private fun InspectorOrEmptyPane(
    uiState: MobantUiState,
    viewModel: MobantViewModel,
    showBackButton: Boolean,
    onBack: () -> Unit,
    onPickMedia: () -> Unit,
    onLaunchCamera: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (uiState.fileSourceMode == FileSourceMode.SAF_TREE && uiState.selectedSafEntry != null) {
        SafEntryInspector(
            entry = uiState.selectedSafEntry,
            textContent = uiState.selectedSafText,
            activeTargetFolder = uiState.activeTargetFolder,
            showBackButton = showBackButton,
            onBack = onBack,
            onImportToWorkspace = { viewModel.importSafEntryToWorkspace(uiState.selectedSafEntry) },
            modifier = modifier,
        )
    } else if (uiState.fileSourceMode == FileSourceMode.WORKSPACE && uiState.selectedArtifact != null) {
        val artifact = uiState.selectedArtifact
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
            modifier = modifier,
        )
    } else {
        WorkspaceEmptyListCard(
            onLaunchCamera = onLaunchCamera,
            onImportMedia = onPickMedia,
            modifier = modifier,
        )
    }
}

@Composable
private fun WorkspaceEmptyListCard(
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
