package com.example.ui.viewmodel

import android.net.Uri
import com.example.data.local.WorkspaceArtifactEntity
import com.example.data.repository.MobantRepository
import com.example.data.storage.WorkspaceStorageEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Owns workspace folder/artifact selection, filtering, search, and text editing state
 * for [MobantViewModel].
 */
internal class MobantWorkspaceDelegate(
    private val scope: CoroutineScope,
    private val repository: MobantRepository,
    private val emitMessage: (UiMessage) -> Unit,
    private val isTextReadable: (mimeType: String, name: String) -> Boolean,
) {
    private val _workspaceFolders = MutableStateFlow(WorkspaceStorageEngine.DEFAULT_FOLDERS)
    val workspaceFolders: StateFlow<List<String>> = _workspaceFolders.asStateFlow()

    private val _selectedFolderFilter = MutableStateFlow<String?>(null)
    val selectedFolderFilter: StateFlow<String?> = _selectedFolderFilter.asStateFlow()

    private val _artifactFilter = MutableStateFlow(ArtifactFilter.ALL)
    private val _searchQuery = MutableStateFlow("")
    private val _selectedArtifactId = MutableStateFlow<Long?>(null)
    private val _selectedArtifactText = MutableStateFlow("")
    private val _isEditingText = MutableStateFlow(false)
    private val _fileSourceMode = MutableStateFlow(FileSourceMode.WORKSPACE)

    private val workspaceFilterSnapshotFlow: Flow<WorkspaceFilterSnapshot> = combine(
        _workspaceFolders,
        repository.activeTargetFolder,
        _selectedFolderFilter,
        _artifactFilter,
        _searchQuery,
    ) { folders, activeTarget, folderFilter, filter, query ->
        WorkspaceFilterSnapshot(
            workspaceFolders = folders,
            activeTargetFolder = activeTarget,
            selectedFolderFilter = folderFilter,
            artifactFilter = filter,
            searchQuery = query,
        )
    }

    private val workspaceSelectionSnapshotFlow: Flow<WorkspaceSelectionSnapshot> = combine(
        repository.artifacts,
        _selectedArtifactId,
        _selectedArtifactText,
        _isEditingText,
        _fileSourceMode,
    ) { artifacts, selectedId, selectedText, isEditing, sourceMode ->
        WorkspaceSelectionSnapshot(
            artifacts = artifacts,
            selectedArtifactId = selectedId,
            selectedArtifactText = selectedText,
            isEditingText = isEditing,
            fileSourceMode = sourceMode,
        )
    }

    val workspaceSnapshotFlow: Flow<WorkspaceSnapshot> = combine(
        workspaceFilterSnapshotFlow,
        workspaceSelectionSnapshotFlow,
        repository.editedRecipeKeys,
    ) { filter, selection, editedKeys ->
        WorkspaceSnapshot(
            filter = filter,
            selection = selection,
            editedRecipeKeys = editedKeys,
        )
    }

    suspend fun initializeWorkspace(): List<String> {
        val folders = repository.initializeWorkspaceIfNeeded()
        _workspaceFolders.value = folders
        return folders
    }

    suspend fun onWorkspaceSwitched(): List<String> {
        _selectedFolderFilter.value = null
        _searchQuery.value = ""
        _artifactFilter.value = ArtifactFilter.ALL
        _selectedArtifactId.value = null
        _selectedArtifactText.value = ""
        _isEditingText.value = false
        _fileSourceMode.value = FileSourceMode.WORKSPACE
        val folders = repository.initializeWorkspaceIfNeeded()
        _workspaceFolders.value = folders
        return folders
    }

    fun setFileSourceMode(mode: FileSourceMode) {
        _fileSourceMode.value = mode
    }

    fun onWorkspaceFolderExtracted(folder: String) {
        _fileSourceMode.value = FileSourceMode.WORKSPACE
        _selectedFolderFilter.value = folder
    }

    fun focusArtifactInWorkspace(artifact: WorkspaceArtifactEntity) {
        _fileSourceMode.value = FileSourceMode.WORKSPACE
        _selectedFolderFilter.value = artifact.folderName
        _artifactFilter.value = ArtifactFilter.ALL
        selectWorkspaceArtifact(artifact)
    }

    fun setCameraTargetFolder(folderName: String) {
        scope.launch {
            repository.setActiveTargetFolder(folderName)
            _workspaceFolders.value = repository.listWorkspaceFolders()
        }
    }

    fun setWorkspaceFolderFilter(folderName: String?) {
        _selectedFolderFilter.value = folderName
        _fileSourceMode.value = FileSourceMode.WORKSPACE
    }

    fun setArtifactFilter(filter: ArtifactFilter) {
        _artifactFilter.value = filter
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun selectWorkspaceArtifact(artifact: WorkspaceArtifactEntity) {
        _selectedArtifactId.value = artifact.id
        _isEditingText.value = false
        _fileSourceMode.value = FileSourceMode.WORKSPACE
        if (isTextReadable(artifact.mimeType, artifact.name)) {
            scope.launch {
                _selectedArtifactText.value = repository.readWorkspaceText(artifact.relativePath)
            }
        } else {
            _selectedArtifactText.value = ""
        }
    }

    fun setEditingText(editing: Boolean) {
        _isEditingText.value = editing
    }

    fun saveEditedArtifactText(artifact: WorkspaceArtifactEntity, updatedContent: String) {
        scope.launch {
            val updated = repository.updateWorkspaceText(artifact, updatedContent)
            _selectedArtifactText.value = updatedContent
            _isEditingText.value = false
            emitMessage(UiMessage.Snackbar("Saved changes to ${updated.name}"))
        }
    }

    fun createFolder(name: String) {
        if (name.isBlank()) return
        scope.launch {
            val created = repository.createWorkspaceFolder(name)
            _workspaceFolders.value = repository.listWorkspaceFolders()
            repository.setActiveTargetFolder(created)
            _selectedFolderFilter.value = created
            _fileSourceMode.value = FileSourceMode.WORKSPACE
            emitMessage(UiMessage.Snackbar("Created folder /$created"))
        }
    }

    fun createTextDocument(folderName: String, fileName: String, content: String) {
        if (fileName.isBlank()) return
        scope.launch {
            val artifact = repository.createTextArtifact(folderName, fileName, content)
            _workspaceFolders.value = repository.listWorkspaceFolders()
            selectWorkspaceArtifact(artifact)
            emitMessage(UiMessage.Snackbar("Created ${artifact.name}"))
        }
    }

    fun importMediaUris(uris: List<Uri>, folderName: String) {
        if (uris.isEmpty()) return
        scope.launch {
            var lastImported: WorkspaceArtifactEntity? = null
            var count = 0
            for (uri in uris) {
                val imported = repository.importFromUri(uri, folderName)
                if (imported != null) {
                    lastImported = imported
                    count++
                }
            }
            _workspaceFolders.value = repository.listWorkspaceFolders()
            if (lastImported != null) {
                selectWorkspaceArtifact(lastImported)
                emitMessage(UiMessage.Snackbar("Imported $count item(s) into /$folderName"))
            } else {
                emitMessage(UiMessage.Snackbar("Could not import selected media"))
            }
        }
    }

    fun renameArtifact(artifact: WorkspaceArtifactEntity, newName: String) {
        if (newName.isBlank()) return
        scope.launch {
            val renamed = repository.renameWorkspaceArtifact(artifact, newName)
            if (renamed != null) {
                selectWorkspaceArtifact(renamed)
                emitMessage(UiMessage.Snackbar("Renamed to ${renamed.name}"))
            } else {
                emitMessage(UiMessage.Snackbar("Rename failed (name may already exist)"))
            }
        }
    }

    fun deleteArtifact(artifact: WorkspaceArtifactEntity) {
        scope.launch {
            val ok = repository.deleteWorkspaceArtifact(artifact)
            if (ok) {
                if (_selectedArtifactId.value == artifact.id) {
                    _selectedArtifactId.value = null
                    _selectedArtifactText.value = ""
                    _isEditingText.value = false
                }
                emitMessage(UiMessage.Snackbar("Deleted ${artifact.name}"))
            }
        }
    }
}
