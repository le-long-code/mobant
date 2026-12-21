package com.example.ui.files

import android.net.Uri
import com.example.core.miniapp.MiniAppController
import com.example.data.local.WorkspaceArtifactEntity
import com.example.data.repository.MobantRepository
import com.example.data.storage.ArchivePasswordRequiredException
import com.example.data.storage.WorkspaceStorageEngine
import com.example.ui.viewmodel.ArchivePasswordRequest
import com.example.ui.viewmodel.ArchivePasswordTarget
import com.example.ui.viewmodel.UiMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ArchiveUiState(
    val isUnzipping: Boolean = false,
    val statusLabel: String = "",
    val passwordRequest: ArchivePasswordRequest? = null,
)

/**
 * Self-contained controller owning archive extraction (ZIP/7z/TAR/etc.) and password retry flows.
 */
class ArchiveOperationsController(
    private val scope: CoroutineScope,
    private val repository: MobantRepository,
    private val emitMessage: (UiMessage) -> Unit,
    private val onSafDirectoryChanged: (Uri) -> Unit,
    private val onWorkspaceFolderExtracted: (String) -> Unit,
    private val defaultTargetFolderProvider: () -> String,
) : MiniAppController<ArchiveUiState> {

    private val _uiState = MutableStateFlow(ArchiveUiState())
    override val uiState: StateFlow<ArchiveUiState> = _uiState.asStateFlow()

    fun unzipWorkspaceArtifact(artifact: WorkspaceArtifactEntity, password: String? = null) {
        if (_uiState.value.isUnzipping) return
        scope.launch {
            setBusy("Extracting ${artifact.name}…")
            val outcome = runCatching {
                repository.unzipWorkspaceArtifact(artifact, password = password) { count, entry ->
                    updateStatus("Extracted $count: $entry")
                }
            }
            clearBusy()
            outcome.onSuccess { res ->
                clearPasswordRequest()
                repository.recordHandoff(
                    fromMiniApp = "File Manager",
                    toMiniApp = "File Manager",
                    actionLabel = "Extract ${res.format.label} (${res.extractedFileCount} files)",
                    artifactName = artifact.name,
                )
                emitMessage(
                    UiMessage.Snackbar(
                        "Extracted ${res.extractedFileCount} file(s) into /${artifact.folderName}/${res.extractedFolderName}/",
                    ),
                )
            }.onFailure { err ->
                handleExtractFailure(
                    err = err,
                    archiveName = artifact.name,
                    target = ArchivePasswordTarget.WorkspaceToWorkspace(artifact),
                    fallbackError = "invalid archive",
                )
            }
        }
    }

    fun unzipWorkspaceArtifactToSafFolder(
        artifact: WorkspaceArtifactEntity,
        destinationTreeUri: Uri,
        password: String? = null,
    ) {
        if (_uiState.value.isUnzipping) return
        scope.launch {
            setBusy("Extracting ${artifact.name} to tablet…")
            val outcome = runCatching {
                val file = repository.storageEngine.resolveFile(artifact.relativePath)
                repository.unzipUriToSafFolder(
                    zipUri = Uri.fromFile(file),
                    archiveFileName = artifact.name,
                    destinationTreeUri = destinationTreeUri,
                    password = password,
                ) { count, entry ->
                    updateStatus("Extracted $count: $entry")
                }
            }
            clearBusy()
            outcome.onSuccess { res ->
                clearPasswordRequest()
                onSafDirectoryChanged(destinationTreeUri)
                emitMessage(
                    UiMessage.Snackbar("Extracted ${res.extractedFileCount} file(s) to ${res.destinationLabel}/"),
                )
            }.onFailure { err ->
                handleExtractFailure(
                    err = err,
                    archiveName = artifact.name,
                    target = ArchivePasswordTarget.WorkspaceToSaf(artifact, destinationTreeUri),
                )
            }
        }
    }

    fun unzipUriToSafFolder(
        zipUri: Uri,
        archiveName: String,
        destinationTreeUri: Uri,
        password: String? = null,
    ) {
        if (_uiState.value.isUnzipping) return
        scope.launch {
            setBusy("Extracting $archiveName to tablet storage…")
            val outcome = runCatching {
                repository.unzipUriToSafFolder(
                    zipUri = zipUri,
                    archiveFileName = archiveName,
                    destinationTreeUri = destinationTreeUri,
                    password = password,
                ) { count, currentEntry ->
                    updateStatus("Extracted $count: $currentEntry")
                }
            }
            clearBusy()
            outcome.onSuccess { res ->
                clearPasswordRequest()
                onSafDirectoryChanged(destinationTreeUri)
                repository.recordHandoff(
                    fromMiniApp = "Tablet Storage",
                    toMiniApp = "Tablet Storage",
                    actionLabel = "Extract ${res.format.label} (${res.extractedFileCount} files)",
                    artifactName = archiveName,
                )
                emitMessage(
                    UiMessage.Snackbar("Extracted ${res.extractedFileCount} file(s) into ${res.destinationLabel}/"),
                )
            }.onFailure { err ->
                handleExtractFailure(
                    err = err,
                    archiveName = archiveName,
                    target = ArchivePasswordTarget.UriToSaf(zipUri, archiveName, destinationTreeUri),
                )
            }
        }
    }

    fun unzipUriToWorkspace(
        zipUri: Uri,
        archiveName: String,
        targetFolderName: String? = null,
        password: String? = null,
    ) {
        if (_uiState.value.isUnzipping) return
        val folder = targetFolderName ?: defaultTargetFolderProvider().ifBlank { WorkspaceStorageEngine.FOLDER_IMPORTS }
        scope.launch {
            setBusy("Extracting $archiveName into /$folder…")
            val outcome = runCatching {
                repository.unzipUriToWorkspace(
                    zipUri = zipUri,
                    archiveFileName = archiveName,
                    targetFolderName = folder,
                    password = password,
                ) { count, currentEntry ->
                    updateStatus("Extracted $count: $currentEntry")
                }
            }
            clearBusy()
            outcome.onSuccess { res ->
                clearPasswordRequest()
                onWorkspaceFolderExtracted(folder)
                repository.recordHandoff(
                    fromMiniApp = "Tablet Storage",
                    toMiniApp = "File Manager",
                    actionLabel = "Extract ${res.format.label} to /$folder (${res.extractedFileCount} files)",
                    artifactName = archiveName,
                )
                emitMessage(
                    UiMessage.Snackbar("Extracted ${res.extractedFileCount} file(s) into /$folder/${res.extractedFolderName}/"),
                )
            }.onFailure { err ->
                handleExtractFailure(
                    err = err,
                    archiveName = archiveName,
                    target = ArchivePasswordTarget.UriToWorkspace(zipUri, archiveName, folder),
                )
            }
        }
    }

    fun submitArchivePassword(password: String) {
        val req = _uiState.value.passwordRequest ?: return
        clearPasswordRequest()
        when (val target = req.target) {
            is ArchivePasswordTarget.WorkspaceToWorkspace -> unzipWorkspaceArtifact(target.artifact, password)
            is ArchivePasswordTarget.WorkspaceToSaf -> unzipWorkspaceArtifactToSafFolder(target.artifact, target.destinationTreeUri, password)
            is ArchivePasswordTarget.UriToSaf -> unzipUriToSafFolder(target.zipUri, target.archiveName, target.destinationTreeUri, password)
            is ArchivePasswordTarget.UriToWorkspace -> unzipUriToWorkspace(target.zipUri, target.archiveName, target.targetFolderName, password)
        }
    }

    fun dismissArchivePasswordRequest() = clearPasswordRequest()

    private fun handleExtractFailure(
        err: Throwable,
        archiveName: String,
        target: ArchivePasswordTarget,
        fallbackError: String = "error",
    ) {
        if (err is ArchivePasswordRequiredException) {
            _uiState.update {
                it.copy(
                    passwordRequest = ArchivePasswordRequest(
                        archiveName = archiveName,
                        target = target,
                        errorMessage = if (err.isInvalidPassword) "Incorrect password. Please try again." else null,
                    ),
                )
            }
        } else {
            clearPasswordRequest()
            emitMessage(UiMessage.Snackbar("Extract failed: ${err.message ?: fallbackError}"))
        }
    }

    private fun setBusy(label: String) {
        _uiState.update { it.copy(isUnzipping = true, statusLabel = label) }
    }

    private fun updateStatus(label: String) {
        _uiState.update { it.copy(statusLabel = label) }
    }

    private fun clearBusy() {
        _uiState.update { it.copy(isUnzipping = false, statusLabel = "") }
    }

    private fun clearPasswordRequest() {
        _uiState.update { it.copy(passwordRequest = null) }
    }
}
