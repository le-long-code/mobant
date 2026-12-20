package com.example.ui.files

import android.net.Uri
import android.provider.OpenableColumns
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
import androidx.compose.material.icons.filled.AutoAwesomeMotion
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.NoteAdd
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Unarchive
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.core.miniapp.ArtifactKind
import com.example.core.profile.ProfileFeatureGroup
import com.example.data.local.WorkspaceArtifactEntity
import com.example.data.storage.SafEntry
import com.example.data.storage.WorkspaceStorageEngine
import com.example.data.storage.ZipArchiveExtractor
import com.example.ui.editor.BatchImageEditorDialog
import com.example.ui.editor.isEditableImageFile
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
    var pendingZipToExtract by remember { mutableStateOf<Pair<Uri, String>?>(null) }
    var showBatchEditor by remember { mutableStateOf(false) }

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

    val pickZipArchiveLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { zipUri ->
        if (zipUri != null) {
            val name = runCatching {
                context.contentResolver.query(zipUri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getString(0) else null
                }
            }.getOrNull() ?: "archive.zip"
            val mime = context.contentResolver.getType(zipUri).orEmpty()
            if (ZipArchiveExtractor.isSupportedArchive(mime, name)) {
                pendingZipToExtract = zipUri to name
            } else {
                viewModel.emitSnackbarMessage("Unsupported archive. Choose .zip, .tar, .tar.gz, .tgz, or .7z.")
            }
        }
    }

    val pickUnzipDestinationTreeLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { destTreeUri ->
        val pending = pendingZipToExtract
        pendingZipToExtract = null
        if (destTreeUri != null && pending != null) {
            viewModel.unzipUriToSafFolder(pending.first, pending.second, destTreeUri)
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
                    onPickZipArchive = {
                        pickZipArchiveLauncher.launch(arrayOf("*/*"))
                    },
                    onOpenBatchEdit = { showBatchEditor = true },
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
                        onPickZipArchive = {
                            pickZipArchiveLauncher.launch(arrayOf("*/*"))
                        },
                        onOpenBatchEdit = { showBatchEditor = true },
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

    pendingZipToExtract?.let { (zipUri, archiveName) ->
        val targetWorkspaceFolder = uiState.selectedWorkspaceFolderFilter ?: WorkspaceStorageEngine.FOLDER_IMPORTS
        val formatLabel = ZipArchiveExtractor.detectFormat("", archiveName)?.label ?: "Archive"
        AlertDialog(
            onDismissRequest = { pendingZipToExtract = null },
            icon = { Icon(Icons.Filled.FolderZip, contentDescription = null, tint = MaterialTheme.colorScheme.secondary) },
            title = { Text("Extract $archiveName") },
            text = {
                Text(
                    "Choose where to extract this $formatLabel archive into ${ZipArchiveExtractor.folderNameForArchive(archiveName)}/. " +
                        "Path-traversal entries and macOS metadata files are automatically filtered out. Password-protected ZIP/7Z files will prompt for a password.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                Button(
                    onClick = { pickUnzipDestinationTreeLauncher.launch(null) },
                    modifier = Modifier.testTag("unzip_dialog_tablet_folder_button"),
                ) {
                    Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Tablet Folder…")
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(
                        onClick = {
                            pendingZipToExtract = null
                            viewModel.unzipUriToWorkspace(zipUri, archiveName, targetWorkspaceFolder)
                        },
                        modifier = Modifier.testTag("unzip_dialog_workspace_button"),
                    ) {
                        Text("Workspace /$targetWorkspaceFolder")
                    }
                    TextButton(onClick = { pendingZipToExtract = null }) {
                        Text("Cancel")
                    }
                }
            },
        )
    }

    uiState.archivePasswordRequest?.let { req ->
        var password by remember(req) { mutableStateOf("") }
        var showPassword by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = viewModel::dismissArchivePasswordRequest,
            icon = { Icon(Icons.Filled.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
            title = { Text("Password Required") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Enter the password to extract ${req.archiveName}.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (req.errorMessage != null) {
                        Text(
                            text = req.errorMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        singleLine = true,
                        label = { Text("Archive password") },
                        visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showPassword = !showPassword }) {
                                Icon(
                                    imageVector = if (showPassword) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                    contentDescription = if (showPassword) "Hide password" else "Show password",
                                )
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("archive_password_input"),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = { viewModel.submitArchivePassword(password) },
                    enabled = password.isNotEmpty(),
                    modifier = Modifier.testTag("archive_password_confirm_button"),
                ) {
                    Text("Extract")
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissArchivePasswordRequest) {
                    Text("Cancel")
                }
            },
        )
    }

    if (showBatchEditor) {
        val workspaceImages = remember(uiState.artifacts) {
            uiState.artifacts.filter { isEditableImageFile(it.mimeType, it.name) }
        }
        BatchImageEditorDialog(
            images = workspaceImages,
            workspaceFolders = uiState.workspaceFolders,
            defaultOutputFolder = uiState.selectedWorkspaceFolderFilter ?: uiState.activeTargetFolder,
            hasActiveEditorRecipe = false,
            isRunning = uiState.isBatchProcessing,
            progress = uiState.batchProgress,
            resolveFile = viewModel.repository.storageEngine::resolveFile,
            onStartBatch = { selected, config ->
                viewModel.runBatchImageEdit(
                    artifacts = selected,
                    config = config,
                    fromMiniApp = "File Manager",
                    onComplete = { showBatchEditor = false },
                )
            },
            onDismiss = { showBatchEditor = false },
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
    onPickZipArchive: () -> Unit,
    onOpenBatchEdit: () -> Unit,
    onItemClicked: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val features = uiState.profile.features
    val showSafMode = features.filesSafFolders && uiState.fileSourceMode == FileSourceMode.SAF_TREE

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (features.filesSafFolders) {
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

            if (features.filesInlineEdit) {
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
            }

            if (features.filesSafFolders) {
                OutlinedButton(
                    onClick = onMountSafFolder,
                    modifier = Modifier.testTag("files_mount_saf_button"),
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Mount Tablet Folder")
                }
            }

            if (features.filesArchivesAndBatch) {
                OutlinedButton(
                    onClick = onPickZipArchive,
                    enabled = !uiState.isUnzipping,
                    modifier = Modifier.testTag("files_unzip_archive_button"),
                ) {
                    Icon(Icons.Filled.Unarchive, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Extract Archive")
                }

                OutlinedButton(
                    onClick = onOpenBatchEdit,
                    enabled = !uiState.isBatchProcessing,
                    modifier = Modifier.testTag("files_batch_edit_button"),
                ) {
                    Icon(Icons.Filled.AutoAwesomeMotion, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Batch Edit")
                }
            }
        }

        if (uiState.isUnzipping) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = uiState.unzipStatusLabel.ifBlank { "Extracting ZIP archive…" },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
        }

        if (!showSafMode) {
            if (features.filesSearchAndFilters) {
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
                            cacheBustToken = uiState.imageCacheBustToken,
                            hasSavedRecipe = "artifact:${artifact.id}" in uiState.editedRecipeKeys,
                            resolveFile = viewModel.repository.storageEngine::resolveFile,
                            onClick = {
                                viewModel.selectWorkspaceArtifact(artifact)
                                onItemClicked()
                            },
                            onEditImage = {
                                viewModel.handoffEditWorkspaceImage(artifact, fromMiniApp = "File Manager")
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
                                onEditImage = {
                                    viewModel.handoffEditSafImage(entry, fromMiniApp = "Tablet Storage")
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
    cacheBustToken: Long,
    hasSavedRecipe: Boolean,
    resolveFile: (String) -> java.io.File,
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
private fun SafEntryRow(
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
            isUnzipping = uiState.isUnzipping,
            cacheBustToken = uiState.imageCacheBustToken,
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
