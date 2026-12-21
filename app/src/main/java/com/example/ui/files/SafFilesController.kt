package com.example.ui.files

import android.net.Uri
import com.example.core.miniapp.MiniAppController
import com.example.data.local.PinnedFolderEntity
import com.example.data.local.WorkspaceArtifactEntity
import com.example.data.repository.MobantRepository
import com.example.data.storage.SafEntry
import com.example.ui.viewmodel.FileSourceMode
import com.example.ui.viewmodel.UiMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * UI state snapshot for Storage Access Framework (SAF) mounted folders and browsing.
 */
data class SafFilesUiState(
    val pinnedFolders: List<PinnedFolderEntity> = emptyList(),
    val selectedSafTree: PinnedFolderEntity? = null,
    val safBreadcrumb: List<SafEntry> = emptyList(),
    val safEntries: List<SafEntry> = emptyList(),
    val selectedSafEntry: SafEntry? = null,
    val selectedSafText: String = "",
    val isSafLoading: Boolean = false,
)

/**
 * Feature controller encapsulating SAF pinned folder mounts, tree navigation,
 * text previews, and workspace <-> tablet storage transfers.
 */
class SafFilesController(
    private val scope: CoroutineScope,
    private val repository: MobantRepository,
    private val activeTargetFolderProvider: () -> String,
    private val onSourceModeChanged: (FileSourceMode) -> Unit,
    private val emitMessage: (UiMessage) -> Unit,
    private val isTextReadable: (mimeType: String, name: String) -> Boolean,
) : MiniAppController<SafFilesUiState> {

    private val _selectedSafTree = MutableStateFlow<PinnedFolderEntity?>(null)
    private val _safBreadcrumb = MutableStateFlow<List<SafEntry>>(emptyList())
    private val _safEntries = MutableStateFlow<List<SafEntry>>(emptyList())
    private val _selectedSafEntry = MutableStateFlow<SafEntry?>(null)
    private val _selectedSafText = MutableStateFlow("")
    private val _isSafLoading = MutableStateFlow(false)

    private val treeSnapshotFlow = combine(
        repository.pinnedFolders,
        _selectedSafTree,
        _safBreadcrumb,
        _safEntries,
    ) { pinned, tree, breadcrumb, entries ->
        SafTreeSnapshot(
            pinnedFolders = pinned,
            selectedSafTree = tree,
            safBreadcrumb = breadcrumb,
            safEntries = entries,
        )
    }

    private val detailSnapshotFlow = combine(
        _selectedSafEntry,
        _selectedSafText,
        _isSafLoading,
    ) { entry, text, loading ->
        SafDetailSnapshot(
            selectedSafEntry = entry,
            selectedSafText = text,
            isSafLoading = loading,
        )
    }

    override val uiState: StateFlow<SafFilesUiState> = combine(
        treeSnapshotFlow,
        detailSnapshotFlow,
    ) { tree, detail ->
        SafFilesUiState(
            pinnedFolders = tree.pinnedFolders,
            selectedSafTree = tree.selectedSafTree,
            safBreadcrumb = tree.safBreadcrumb,
            safEntries = tree.safEntries,
            selectedSafEntry = detail.selectedSafEntry,
            selectedSafText = detail.selectedSafText,
            isSafLoading = detail.isSafLoading,
        )
    }.stateIn(
        scope = scope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = SafFilesUiState(),
    )

    fun currentFolderUriOrNull(): String? {
        val tree = _selectedSafTree.value ?: return null
        return _safBreadcrumb.value.lastOrNull()?.uriString ?: tree.treeUri
    }

    fun refreshCurrentDirectoryIfMatches(destinationTreeUri: Uri) {
        val tree = _selectedSafTree.value ?: return
        val currentUri = _safBreadcrumb.value.lastOrNull()?.uriString
        if (tree.treeUri == destinationTreeUri.toString() || currentUri == destinationTreeUri.toString()) {
            loadSafDirectory(tree.treeUri, currentUri)
        }
    }

    fun pinSafFolder(treeUri: Uri) {
        scope.launch {
            val pinned = repository.pinSafFolder(treeUri)
            if (pinned != null) {
                openSafTree(pinned)
                emitMessage(UiMessage.Snackbar("Mounted tablet folder: ${pinned.displayName}"))
            } else {
                emitMessage(UiMessage.Snackbar("Unable to persist folder access"))
            }
        }
    }

    fun unpinSafFolder(folder: PinnedFolderEntity) {
        scope.launch {
            repository.unpinSafFolder(folder.treeUri)
            if (_selectedSafTree.value?.treeUri == folder.treeUri) {
                _selectedSafTree.value = null
                _safBreadcrumb.value = emptyList()
                _safEntries.value = emptyList()
                _selectedSafEntry.value = null
                onSourceModeChanged(FileSourceMode.WORKSPACE)
            }
            emitMessage(UiMessage.Snackbar("Unmounted ${folder.displayName}"))
        }
    }

    fun openSafTree(folder: PinnedFolderEntity) {
        onSourceModeChanged(FileSourceMode.SAF_TREE)
        _selectedSafTree.value = folder
        _safBreadcrumb.value = emptyList()
        _selectedSafEntry.value = null
        _selectedSafText.value = ""
        loadSafDirectory(folder.treeUri, null)
    }

    fun openSafSubfolder(entry: SafEntry) {
        val tree = _selectedSafTree.value ?: return
        _safBreadcrumb.update { it + entry }
        _selectedSafEntry.value = null
        _selectedSafText.value = ""
        loadSafDirectory(tree.treeUri, entry.uriString)
    }

    fun navigateSafBreadcrumb(index: Int) {
        val tree = _selectedSafTree.value ?: return
        if (index < 0) {
            _safBreadcrumb.value = emptyList()
            loadSafDirectory(tree.treeUri, null)
        } else {
            val sliced = _safBreadcrumb.value.take(index + 1)
            _safBreadcrumb.value = sliced
            loadSafDirectory(tree.treeUri, sliced.lastOrNull()?.uriString)
        }
    }

    fun selectSafEntry(entry: SafEntry) {
        if (entry.isDirectory) {
            openSafSubfolder(entry)
            return
        }
        _selectedSafEntry.value = entry
        if (isTextReadable(entry.mimeType, entry.name)) {
            scope.launch {
                _selectedSafText.value = repository.readSafText(entry.uriString)
            }
        } else {
            _selectedSafText.value = ""
        }
    }

    fun importSafEntryToWorkspace(entry: SafEntry) {
        val folder = activeTargetFolderProvider()
        scope.launch {
            val imported = repository.importFromUri(Uri.parse(entry.uriString), folder)
            if (imported != null) {
                emitMessage(
                    UiMessage.Snackbar(
                        text = "Copied ${imported.name} to Workspace /$folder",
                        actionLabel = "View",
                        targetArtifactId = imported.id,
                        targetFolder = imported.folderName,
                    ),
                )
            } else {
                emitMessage(UiMessage.Snackbar("Failed to copy ${entry.name}"))
            }
        }
    }

    fun exportArtifactToSafTree(artifact: WorkspaceArtifactEntity, folder: PinnedFolderEntity) {
        scope.launch {
            val copied = repository.copyArtifactToSafFolder(artifact, folder.treeUri)
            if (copied != null) {
                emitMessage(UiMessage.Snackbar("Exported ${artifact.name} to ${folder.displayName}"))
            } else {
                emitMessage(UiMessage.Snackbar("Target folder is read-only or unavailable"))
            }
        }
    }

    fun exportArtifactToUri(artifact: WorkspaceArtifactEntity, destinationUri: Uri) {
        scope.launch {
            val ok = repository.storageEngine.exportToUri(artifact.relativePath, destinationUri)
            emitMessage(
                UiMessage.Snackbar(
                    if (ok) "Exported ${artifact.name} to tablet storage" else "Export failed",
                ),
            )
        }
    }

    private fun loadSafDirectory(treeUri: String, subDirUri: String?) {
        scope.launch {
            _isSafLoading.value = true
            _safEntries.value = repository.listSafEntries(treeUri, subDirUri)
            _isSafLoading.value = false
        }
    }
}

private data class SafTreeSnapshot(
    val pinnedFolders: List<PinnedFolderEntity>,
    val selectedSafTree: PinnedFolderEntity?,
    val safBreadcrumb: List<SafEntry>,
    val safEntries: List<SafEntry>,
)

private data class SafDetailSnapshot(
    val selectedSafEntry: SafEntry?,
    val selectedSafText: String,
    val isSafLoading: Boolean,
)
