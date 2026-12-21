package com.example.ui.texteditor

import android.net.Uri
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.example.data.local.WorkspaceArtifactEntity
import com.example.data.text.LoadDocumentOutcome
import com.example.data.text.SaveDocumentOutcome
import com.example.data.text.TextDocumentFormat
import com.example.data.text.TextDocumentRepository
import com.example.data.text.TextDocumentSourceType
import com.example.data.text.TextLibraryItem
import com.example.ui.viewmodel.UiMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Internal delegate owning document open/create/save/copy/reload/rename/delete workflows
 * for [TextEditorController].
 */
internal class TextEditorDocumentIoDelegate(
    private val repository: TextDocumentRepository,
    private val scope: CoroutineScope,
    private val stateFlow: MutableStateFlow<TextEditorUiState>,
    private val emitMessage: (UiMessage) -> Unit,
    private val onResetEditingState: () -> Unit,
    private val onCancelDraftSave: () -> Unit,
    private val onClearActiveDocument: () -> Unit,
    private val scheduleRecompute: (immediate: Boolean) -> Unit,
) {
    fun openWorkspaceArtifact(artifact: WorkspaceArtifactEntity, fromMiniApp: String) {
        openWorkspaceDocument(artifact.relativePath, artifact.id)
        scope.launch {
            repository.recordHandoff(
                fromMiniApp = fromMiniApp,
                toMiniApp = "Text Editor",
                actionLabel = "Edit text document",
                artifactName = artifact.name,
            )
        }
    }

    fun openSafDocument(uri: Uri, persistPermission: Boolean = true, fromMiniApp: String? = null) {
        scope.launch {
            stateFlow.update { it.copy(isLoading = true, errorMessage = null) }
            val outcome = repository.loadSafDocument(uri, persistPermission = persistPermission)
            applyLoadOutcome(outcome)
            if (outcome is LoadDocumentOutcome.Success && fromMiniApp != null) {
                repository.recordHandoff(
                    fromMiniApp = fromMiniApp,
                    toMiniApp = "Text Editor",
                    actionLabel = "Open device text file",
                    artifactName = outcome.document.displayName,
                )
            }
        }
    }

    fun openWorkspaceDocument(relativePath: String, artifactId: Long? = null) {
        scope.launch {
            stateFlow.update { it.copy(isLoading = true, errorMessage = null) }
            val outcome = repository.loadWorkspaceDocument(relativePath, artifactId)
            applyLoadOutcome(outcome)
        }
    }

    fun createNewWorkspaceDocument(folderName: String, fileName: String, format: TextDocumentFormat) {
        val initialText = if (format == TextDocumentFormat.MARKDOWN) {
            val title = fileName.substringBeforeLast('.').replace('_', ' ').replace('-', ' ')
                .replaceFirstChar { it.uppercase() }
                .ifBlank { "Untitled Note" }
            "# $title\n\n"
        } else {
            ""
        }
        scope.launch {
            stateFlow.update { it.copy(isLoading = true, errorMessage = null) }
            val outcome = repository.createWorkspaceDocument(folderName, fileName, format, initialText)
            applyLoadOutcome(outcome)
            if (outcome is LoadDocumentOutcome.Success) {
                emitMessage(UiMessage.Snackbar("Created ${outcome.document.displayName} in /$folderName"))
            }
        }
    }

    fun createAndSaveSafCopy(destinationUri: Uri, label: String = "device file") {
        val current = stateFlow.value
        val doc = current.activeDocument ?: return
        scope.launch {
            stateFlow.update { it.copy(isSaving = true) }
            val ok = repository.saveCopyToSafUri(
                destinationUri = destinationUri,
                text = current.editorValue.text,
                lineEnding = doc.lineEnding,
                hasBom = doc.hasBom,
            )
            stateFlow.update { it.copy(isSaving = false) }
            if (ok) {
                emitMessage(UiMessage.Snackbar("Saved copy to $label"))
            } else {
                emitMessage(UiMessage.Snackbar("Failed to save copy to device storage"))
            }
        }
    }

    fun saveCopyToWorkspace(folderName: String, fileName: String) {
        val current = stateFlow.value
        val doc = current.activeDocument ?: return
        scope.launch {
            stateFlow.update { it.copy(isSaving = true) }
            val outcome = repository.saveCopyToWorkspace(
                folderName = folderName,
                rawFileName = fileName,
                format = doc.format,
                text = current.editorValue.text,
                lineEnding = doc.lineEnding,
                hasBom = doc.hasBom,
            )
            stateFlow.update { it.copy(isSaving = false) }
            applyLoadOutcome(outcome)
            if (outcome is LoadDocumentOutcome.Success) {
                emitMessage(UiMessage.Snackbar("Saved copy as ${outcome.document.displayName}"))
            }
        }
    }

    fun saveCurrentDocument(forceOverwrite: Boolean = false, onComplete: ((Boolean) -> Unit)? = null) {
        val current = stateFlow.value
        val doc = current.activeDocument ?: return
        if (current.isSaving) return
        scope.launch {
            onCancelDraftSave()
            stateFlow.update { it.copy(isSaving = true, errorMessage = null) }
            when (
                val outcome = repository.saveDocument(
                    doc,
                    current.editorValue.text,
                    current.editorValue.selection.end,
                    forceOverwrite,
                )
            ) {
                is SaveDocumentOutcome.Success -> {
                    stateFlow.update {
                        it.copy(
                            activeDocument = outcome.updatedDocument,
                            savedText = it.editorValue.text,
                            isDirty = false,
                            isSaving = false,
                            externalConflictDetected = false,
                            recoveredDraftAvailable = false,
                        )
                    }
                    emitMessage(UiMessage.Snackbar("Saved ${outcome.updatedDocument.displayName}"))
                    onComplete?.invoke(true)
                }
                is SaveDocumentOutcome.ExternalConflict -> {
                    stateFlow.update {
                        it.copy(
                            isSaving = false,
                            externalConflictDetected = true,
                            errorMessage = outcome.message,
                        )
                    }
                    onComplete?.invoke(false)
                }
                is SaveDocumentOutcome.Failure -> {
                    stateFlow.update { it.copy(isSaving = false, errorMessage = outcome.reason) }
                    emitMessage(UiMessage.Snackbar(outcome.reason))
                    onComplete?.invoke(false)
                }
            }
        }
    }

    fun reloadFromDisk() {
        val doc = stateFlow.value.activeDocument ?: return
        scope.launch {
            repository.persistDraft(doc.sourceKey, null, 0)
            when (doc.sourceType) {
                TextDocumentSourceType.WORKSPACE -> openWorkspaceDocument(doc.uriOrPath, doc.workspaceArtifactId)
                TextDocumentSourceType.SAF -> openSafDocument(Uri.parse(doc.uriOrPath), persistPermission = false)
            }
        }
    }

    fun renameActiveDocument(newName: String) {
        val doc = stateFlow.value.activeDocument ?: return
        scope.launch {
            val outcome = repository.renameWorkspaceDocument(doc, newName)
            applyLoadOutcome(outcome)
            if (outcome is LoadDocumentOutcome.Success) {
                emitMessage(UiMessage.Snackbar("Renamed to ${outcome.document.displayName}"))
            }
        }
    }

    fun deleteLibraryItem(item: TextLibraryItem) {
        scope.launch {
            val ok = repository.deleteItem(item)
            if (ok) {
                if (stateFlow.value.activeDocument?.sourceKey == item.sourceKey) {
                    onClearActiveDocument()
                }
                val verb = if (item.sourceType == TextDocumentSourceType.SAF) "Removed from library" else "Deleted"
                emitMessage(UiMessage.Snackbar("$verb: ${item.displayName}"))
            } else {
                emitMessage(UiMessage.Snackbar("Unable to delete ${item.displayName}"))
            }
        }
    }

    private fun applyLoadOutcome(outcome: LoadDocumentOutcome) {
        onResetEditingState()
        when (outcome) {
            is LoadDocumentOutcome.Success -> {
                val restoredText = outcome.draftText ?: outcome.diskText
                val caret = outcome.lastCursorIndex.coerceIn(0, restoredText.length)
                stateFlow.update {
                    it.copy(
                        activeDocument = outcome.document,
                        editorValue = TextFieldValue(restoredText, TextRange(caret, caret)),
                        savedText = outcome.diskText,
                        isDirty = outcome.draftText != null,
                        isLoading = false,
                        externalConflictDetected = false,
                        recoveredDraftAvailable = outcome.draftText != null,
                        errorMessage = null,
                        canUndo = false,
                        canRedo = false,
                        findReplace = it.findReplace.copy(matches = emptyList(), activeIndex = -1),
                    )
                }
                scheduleRecompute(true)
                if (outcome.draftText != null) {
                    emitMessage(UiMessage.Snackbar("Recovered unsaved draft for ${outcome.document.displayName}"))
                }
            }
            is LoadDocumentOutcome.Failure -> {
                stateFlow.update {
                    it.copy(isLoading = false, errorMessage = outcome.reason)
                }
                emitMessage(UiMessage.Snackbar(outcome.reason))
            }
        }
    }
}
