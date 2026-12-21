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
import com.example.data.image.isEditableImageFile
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
