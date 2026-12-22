package com.example.ui.files

import android.text.format.Formatter
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.NoteAdd
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Unarchive
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ui.viewmodel.ArtifactFilter
import com.example.ui.viewmodel.FileSourceMode
import com.example.ui.viewmodel.MobantUiState
import com.example.ui.viewmodel.MobantViewModel

@Composable
internal fun FileBrowserPane(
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


