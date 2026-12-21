package com.example.ui.texteditor

import android.app.Application
import android.net.Uri
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.example.data.local.WorkspaceArtifactEntity
import com.example.data.repository.MobantRepository
import com.example.data.text.FindMatch
import com.example.data.text.LineEnding
import com.example.data.text.LoadDocumentOutcome
import com.example.data.text.MarkdownParser
import com.example.data.text.SaveDocumentOutcome
import com.example.data.text.TextDocumentFormat
import com.example.data.text.TextDocumentRepository
import com.example.data.text.TextDocumentSourceType
import com.example.data.text.TextLibraryItem
import com.example.data.text.TextStats
import com.example.ui.viewmodel.UiMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class TextEditorController(
    application: Application,
    mobantRepository: MobantRepository,
    private val scope: CoroutineScope,
    private val emitMessage: (UiMessage) -> Unit,
    private val onRequestOpenSafPicker: () -> Unit = {},
    private val onRequestOpenNewDialog: () -> Unit = {},
) : com.example.core.miniapp.MiniAppController<TextEditorUiState> {
    val repository = TextDocumentRepository(application.applicationContext, mobantRepository)
    private val undoHistory = UndoRedoHistory(maxEntries = 60, coalesceWindowMs = 700L)

    private val _stateFlow = MutableStateFlow(TextEditorUiState())
    val stateFlow: StateFlow<TextEditorUiState> = _stateFlow.asStateFlow()
    override val uiState: StateFlow<TextEditorUiState> get() = stateFlow

    private var computeJob: Job? = null
    private var draftSaveJob: Job? = null

    init {
        scope.launch {
            repository.libraryItems.collect { items ->
                _stateFlow.update { current ->
                    val refreshedActive = current.activeDocument?.let { active ->
                        val match = items.firstOrNull { it.sourceKey == active.sourceKey }
                        if (match != null) active.copy(isPinned = match.isPinned) else active
                    }
                    current.copy(libraryItems = items, activeDocument = refreshedActive)
                }
            }
        }
    }

    fun updateAvailableWorkspaceFolders(folders: List<String>) {
        val textPreferred = folders.sortedWith(compareByDescending<String> { it == "notes" }.thenBy { it })
        _stateFlow.update { it.copy(availableWorkspaceFolders = textPreferred) }
    }

    fun setLibraryFilter(filter: TextLibraryFilter) {
        _stateFlow.update { it.copy(libraryFilter = filter) }
    }

    fun setLibrarySearchQuery(query: String) {
        _stateFlow.update { it.copy(librarySearchQuery = query) }
    }

    fun toggleLibraryVisibilityOnTablet() {
        _stateFlow.update { it.copy(isLibraryVisibleOnTablet = !it.isLibraryVisibleOnTablet) }
    }

    fun setViewMode(mode: EditorViewMode) {
        _stateFlow.update { it.copy(viewMode = mode) }
    }

    fun toggleDocumentFormat() {
        _stateFlow.update { current ->
            val doc = current.activeDocument ?: return@update current
            val nextFormat = if (doc.format == TextDocumentFormat.MARKDOWN) {
                TextDocumentFormat.PLAIN_TEXT
            } else {
                TextDocumentFormat.MARKDOWN
            }
            current.copy(activeDocument = doc.copy(format = nextFormat))
        }
        scheduleRecompute(immediate = true)
    }

    fun adjustFontSize(deltaSp: Float) {
        _stateFlow.update {
            it.copy(editorFontSizeSp = (it.editorFontSizeSp + deltaSp).coerceIn(12f, 22f))
        }
    }

    fun toggleLineEnding() {
        _stateFlow.update { current ->
            val doc = current.activeDocument ?: return@update current
            if (doc.isReadOnly) return@update current
            val nextEnding = if (doc.lineEnding == LineEnding.LF) LineEnding.CRLF else LineEnding.LF
            current.copy(activeDocument = doc.copy(lineEnding = nextEnding), isDirty = true)
        }
    }

    fun requestOpenItem(item: TextLibraryItem) {
        val current = _stateFlow.value
        if (current.activeDocument?.sourceKey == item.sourceKey && !current.isLoading) return
        if (current.isDirty) {
            _stateFlow.update { it.copy(pendingDiscardAction = PendingDiscardAction.OpenItem(item)) }
            return
        }
        performOpenItem(item)
    }

    fun requestCloseDocument() {
        if (_stateFlow.value.isDirty) {
            _stateFlow.update { it.copy(pendingDiscardAction = PendingDiscardAction.CloseDocument) }
            return
        }
        clearActiveDocument()
    }

    fun requestNewDocumentDialog(openDialog: () -> Unit) {
        if (_stateFlow.value.isDirty) {
            _stateFlow.update { it.copy(pendingDiscardAction = PendingDiscardAction.OpenNewDialog) }
            return
        }
        openDialog()
    }

    fun requestOpenSafPicker(launchPicker: () -> Unit) {
        if (_stateFlow.value.isDirty) {
            _stateFlow.update { it.copy(pendingDiscardAction = PendingDiscardAction.OpenSafPicker) }
            return
        }
        launchPicker()
    }

    fun dismissPendingDiscard() {
        _stateFlow.update { it.copy(pendingDiscardAction = null) }
    }

    fun confirmDiscardAndContinue(
        onAfterOpenNewDialog: () -> Unit = onRequestOpenNewDialog,
        onAfterOpenSafPicker: () -> Unit = onRequestOpenSafPicker,
    ) {
        val pending = _stateFlow.value.pendingDiscardAction ?: return
        val activeKey = _stateFlow.value.activeDocument?.sourceKey
        _stateFlow.update { it.copy(pendingDiscardAction = null, isDirty = false) }
        if (activeKey != null) {
            scope.launch { repository.persistDraft(activeKey, null, 0) }
        }
        executePendingAction(pending, onAfterOpenNewDialog, onAfterOpenSafPicker)
    }

    fun saveAndContinuePending(
        onAfterOpenNewDialog: () -> Unit = onRequestOpenNewDialog,
        onAfterOpenSafPicker: () -> Unit = onRequestOpenSafPicker,
    ) {
        val pending = _stateFlow.value.pendingDiscardAction ?: return
        saveCurrentDocument(forceOverwrite = false) { success ->
            if (success) {
                _stateFlow.update { it.copy(pendingDiscardAction = null) }
                executePendingAction(pending, onAfterOpenNewDialog, onAfterOpenSafPicker)
            }
        }
    }

    private fun executePendingAction(
        action: PendingDiscardAction,
        onAfterOpenNewDialog: () -> Unit,
        onAfterOpenSafPicker: () -> Unit,
    ) {
        when (action) {
            is PendingDiscardAction.OpenItem -> performOpenItem(action.item)
            PendingDiscardAction.CloseDocument -> clearActiveDocument()
            PendingDiscardAction.OpenNewDialog -> onAfterOpenNewDialog()
            PendingDiscardAction.OpenSafPicker -> onAfterOpenSafPicker()
        }
    }

    private fun performOpenItem(item: TextLibraryItem) {
        when (item.sourceType) {
            TextDocumentSourceType.WORKSPACE -> openWorkspaceDocument(item.uriOrPath, item.workspaceArtifactId)
            TextDocumentSourceType.SAF -> openSafDocument(Uri.parse(item.uriOrPath), persistPermission = false)
        }
    }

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
            _stateFlow.update { it.copy(isLoading = true, errorMessage = null) }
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
            _stateFlow.update { it.copy(isLoading = true, errorMessage = null) }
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
            _stateFlow.update { it.copy(isLoading = true, errorMessage = null) }
            val outcome = repository.createWorkspaceDocument(folderName, fileName, format, initialText)
            applyLoadOutcome(outcome)
            if (outcome is LoadDocumentOutcome.Success) {
                emitMessage(UiMessage.Snackbar("Created ${outcome.document.displayName} in /$folderName"))
            }
        }
    }

    fun createAndSaveSafCopy(destinationUri: Uri, label: String = "device file") {
        val current = _stateFlow.value
        val doc = current.activeDocument ?: return
        scope.launch {
            _stateFlow.update { it.copy(isSaving = true) }
            val ok = repository.saveCopyToSafUri(
                destinationUri = destinationUri,
                text = current.editorValue.text,
                lineEnding = doc.lineEnding,
                hasBom = doc.hasBom,
            )
            _stateFlow.update { it.copy(isSaving = false) }
            if (ok) {
                emitMessage(UiMessage.Snackbar("Saved copy to $label"))
            } else {
                emitMessage(UiMessage.Snackbar("Failed to save copy to device storage"))
            }
        }
    }

    fun saveCopyToWorkspace(folderName: String, fileName: String) {
        val current = _stateFlow.value
        val doc = current.activeDocument ?: return
        scope.launch {
            _stateFlow.update { it.copy(isSaving = true) }
            val outcome = repository.saveCopyToWorkspace(
                folderName = folderName,
                rawFileName = fileName,
                format = doc.format,
                text = current.editorValue.text,
                lineEnding = doc.lineEnding,
                hasBom = doc.hasBom,
            )
            _stateFlow.update { it.copy(isSaving = false) }
            applyLoadOutcome(outcome)
            if (outcome is LoadDocumentOutcome.Success) {
                emitMessage(UiMessage.Snackbar("Saved copy as ${outcome.document.displayName}"))
            }
        }
    }

    private fun applyLoadOutcome(outcome: LoadDocumentOutcome) {
        undoHistory.clear()
        draftSaveJob?.cancel()
        when (outcome) {
            is LoadDocumentOutcome.Success -> {
                val restoredText = outcome.draftText ?: outcome.diskText
                val caret = outcome.lastCursorIndex.coerceIn(0, restoredText.length)
                _stateFlow.update {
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
                scheduleRecompute(immediate = true)
                if (outcome.draftText != null) {
                    emitMessage(UiMessage.Snackbar("Recovered unsaved draft for ${outcome.document.displayName}"))
                }
            }
            is LoadDocumentOutcome.Failure -> {
                _stateFlow.update {
                    it.copy(isLoading = false, errorMessage = outcome.reason)
                }
                emitMessage(UiMessage.Snackbar(outcome.reason))
            }
        }
    }

    fun onEditorValueChange(newValue: TextFieldValue, forceUndoBoundary: Boolean = false) {
        val current = _stateFlow.value
        val doc = current.activeDocument ?: return
        if (doc.isReadOnly) {
            // Allow selection / cursor movement for copy in read-only mode, block text edits
            if (newValue.text == current.editorValue.text) {
                _stateFlow.update { it.copy(editorValue = newValue) }
            }
            return
        }

        val textChanged = newValue.text != current.editorValue.text
        if (textChanged) {
            undoHistory.recordChange(current.editorValue, newValue, forceBoundary = forceUndoBoundary)
        }
        val dirty = newValue.text != current.savedText
        _stateFlow.update {
            it.copy(
                editorValue = newValue,
                isDirty = dirty,
                canUndo = undoHistory.canUndo,
                canRedo = undoHistory.canRedo,
            )
        }
        if (textChanged) {
            scheduleRecompute(immediate = false)
            scheduleDraftPersist(doc.sourceKey, if (dirty) newValue.text else null, newValue.selection.end)
        }
    }

    fun applyFormat(action: MarkdownFormatAction) {
        val current = _stateFlow.value
        val doc = current.activeDocument ?: return
        if (doc.isReadOnly) return
        val transformed = TextDocumentTools.applyMarkdownFormat(current.editorValue, action)
        onEditorValueChange(transformed, forceUndoBoundary = true)
    }

    fun undo() {
        val current = _stateFlow.value
        val previous = undoHistory.undo(current.editorValue) ?: return
        val dirty = previous.text != current.savedText
        _stateFlow.update {
            it.copy(
                editorValue = previous,
                isDirty = dirty,
                canUndo = undoHistory.canUndo,
                canRedo = undoHistory.canRedo,
            )
        }
        scheduleRecompute(immediate = true)
        current.activeDocument?.let { doc ->
            scheduleDraftPersist(doc.sourceKey, if (dirty) previous.text else null, previous.selection.end)
        }
    }

    fun redo() {
        val current = _stateFlow.value
        val next = undoHistory.redo(current.editorValue) ?: return
        val dirty = next.text != current.savedText
        _stateFlow.update {
            it.copy(
                editorValue = next,
                isDirty = dirty,
                canUndo = undoHistory.canUndo,
                canRedo = undoHistory.canRedo,
            )
        }
        scheduleRecompute(immediate = true)
        current.activeDocument?.let { doc ->
            scheduleDraftPersist(doc.sourceKey, if (dirty) next.text else null, next.selection.end)
        }
    }

    fun saveCurrentDocument(forceOverwrite: Boolean = false, onComplete: ((Boolean) -> Unit)? = null) {
        val current = _stateFlow.value
        val doc = current.activeDocument ?: return
        if (current.isSaving) return
        scope.launch {
            draftSaveJob?.cancel()
            _stateFlow.update { it.copy(isSaving = true, errorMessage = null) }
            when (val outcome = repository.saveDocument(doc, current.editorValue.text, current.editorValue.selection.end, forceOverwrite)) {
                is SaveDocumentOutcome.Success -> {
                    _stateFlow.update {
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
                    _stateFlow.update {
                        it.copy(
                            isSaving = false,
                            externalConflictDetected = true,
                            errorMessage = outcome.message,
                        )
                    }
                    onComplete?.invoke(false)
                }
                is SaveDocumentOutcome.Failure -> {
                    _stateFlow.update { it.copy(isSaving = false, errorMessage = outcome.reason) }
                    emitMessage(UiMessage.Snackbar(outcome.reason))
                    onComplete?.invoke(false)
                }
            }
        }
    }

    fun revertToSaved() {
        val current = _stateFlow.value
        val doc = current.activeDocument ?: return
        undoHistory.clear()
        draftSaveJob?.cancel()
        val caret = current.editorValue.selection.end.coerceIn(0, current.savedText.length)
        _stateFlow.update {
            it.copy(
                editorValue = TextFieldValue(current.savedText, TextRange(caret, caret)),
                isDirty = false,
                recoveredDraftAvailable = false,
                canUndo = false,
                canRedo = false,
            )
        }
        scope.launch { repository.persistDraft(doc.sourceKey, null, caret) }
        scheduleRecompute(immediate = true)
        emitMessage(UiMessage.Snackbar("Reverted to last saved version"))
    }

    fun reloadFromDisk() {
        val doc = _stateFlow.value.activeDocument ?: return
        scope.launch {
            repository.persistDraft(doc.sourceKey, null, 0)
            when (doc.sourceType) {
                TextDocumentSourceType.WORKSPACE -> openWorkspaceDocument(doc.uriOrPath, doc.workspaceArtifactId)
                TextDocumentSourceType.SAF -> openSafDocument(Uri.parse(doc.uriOrPath), persistPermission = false)
            }
        }
    }

    fun togglePinned(item: TextLibraryItem) {
        scope.launch {
            repository.togglePinned(item.sourceKey, !item.isPinned)
        }
    }

    fun toggleActivePinned() {
        val doc = _stateFlow.value.activeDocument ?: return
        scope.launch {
            repository.togglePinned(doc.sourceKey, !doc.isPinned)
        }
    }

    fun renameActiveDocument(newName: String) {
        val doc = _stateFlow.value.activeDocument ?: return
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
                if (_stateFlow.value.activeDocument?.sourceKey == item.sourceKey) {
                    clearActiveDocument()
                }
                val verb = if (item.sourceType == TextDocumentSourceType.SAF) "Removed from library" else "Deleted"
                emitMessage(UiMessage.Snackbar("$verb: ${item.displayName}"))
            } else {
                emitMessage(UiMessage.Snackbar("Unable to delete ${item.displayName}"))
            }
        }
    }

    // --- Find & Replace ---

    fun toggleFindReplace(open: Boolean) {
        _stateFlow.update {
            it.copy(findReplace = it.findReplace.copy(isOpen = open))
        }
        if (open) scheduleRecompute(immediate = true)
    }

    fun updateFindQuery(query: String) {
        _stateFlow.update {
            it.copy(findReplace = it.findReplace.copy(query = query, activeIndex = 0))
        }
        scheduleRecompute(immediate = true)
    }

    fun updateReplaceText(replacement: String) {
        _stateFlow.update {
            it.copy(findReplace = it.findReplace.copy(replacement = replacement))
        }
    }

    fun toggleFindCaseSensitive() {
        _stateFlow.update {
            it.copy(findReplace = it.findReplace.copy(caseSensitive = !it.findReplace.caseSensitive, activeIndex = 0))
        }
        scheduleRecompute(immediate = true)
    }

    fun jumpToNextMatch() {
        val current = _stateFlow.value
        val matches = current.findReplace.matches
        if (matches.isEmpty()) return
        val nextIdx = (current.findReplace.activeIndex + 1).mod(matches.size)
        selectMatch(nextIdx, matches[nextIdx])
    }

    fun jumpToPreviousMatch() {
        val current = _stateFlow.value
        val matches = current.findReplace.matches
        if (matches.isEmpty()) return
        val prevIdx = (current.findReplace.activeIndex - 1).mod(matches.size)
        selectMatch(prevIdx, matches[prevIdx])
    }

    private fun selectMatch(index: Int, match: FindMatch) {
        _stateFlow.update {
            it.copy(
                findReplace = it.findReplace.copy(activeIndex = index),
                editorValue = it.editorValue.copy(selection = TextRange(match.start, match.end)),
            )
        }
    }

    fun replaceActiveMatch() {
        val current = _stateFlow.value
        val doc = current.activeDocument ?: return
        if (doc.isReadOnly) return
        val fr = current.findReplace
        val match = fr.matches.getOrNull(fr.activeIndex) ?: return
        val (updatedText, range) = TextDocumentTools.replaceMatch(current.editorValue.text, match, fr.replacement)
        onEditorValueChange(TextFieldValue(updatedText, range), forceUndoBoundary = true)
        scheduleRecompute(immediate = true)
    }

    fun replaceAllMatches() {
        val current = _stateFlow.value
        val doc = current.activeDocument ?: return
        if (doc.isReadOnly) return
        val fr = current.findReplace
        if (fr.query.isEmpty()) return
        val (updatedText, count) = TextDocumentTools.replaceAllMatches(
            text = current.editorValue.text,
            query = fr.query,
            replacement = fr.replacement,
            caseSensitive = fr.caseSensitive,
        )
        if (count == 0) {
            emitMessage(UiMessage.Snackbar("No matches found"))
            return
        }
        val caret = current.editorValue.selection.end.coerceIn(0, updatedText.length)
        onEditorValueChange(TextFieldValue(updatedText, TextRange(caret, caret)), forceUndoBoundary = true)
        scheduleRecompute(immediate = true)
        emitMessage(UiMessage.Snackbar("Replaced $count match${if (count == 1) "" else "es"}"))
    }

    fun getShareUriForActive(): Uri? {
        val doc = _stateFlow.value.activeDocument ?: return null
        return when (doc.sourceType) {
            TextDocumentSourceType.WORKSPACE -> runCatching { repository.getWorkspaceShareUri(doc.uriOrPath) }.getOrNull()
            TextDocumentSourceType.SAF -> runCatching { Uri.parse(doc.uriOrPath) }.getOrNull()
        }
    }

    private fun clearActiveDocument() {
        computeJob?.cancel()
        draftSaveJob?.cancel()
        undoHistory.clear()
        _stateFlow.update {
            it.copy(
                activeDocument = null,
                editorValue = TextFieldValue(""),
                savedText = "",
                isDirty = false,
                externalConflictDetected = false,
                recoveredDraftAvailable = false,
                errorMessage = null,
                stats = TextStats(),
                parsedBlocks = emptyList(),
                canUndo = false,
                canRedo = false,
                findReplace = FindReplaceState(),
            )
        }
    }

    private fun scheduleRecompute(immediate: Boolean) {
        computeJob?.cancel()
        computeJob = scope.launch {
            if (!immediate) delay(140L)
            val snapshot = _stateFlow.value
            val text = snapshot.editorValue.text
            val isMd = snapshot.activeDocument?.format == TextDocumentFormat.MARKDOWN
            val fr = snapshot.findReplace

            val computed = withContext(Dispatchers.Default) {
                val stats = TextDocumentTools.computeStats(text)
                val blocks = if (isMd) MarkdownParser.parse(text) else emptyList()
                val matches = if (fr.isOpen && fr.query.isNotEmpty()) {
                    TextDocumentTools.findMatches(text, fr.query, fr.caseSensitive)
                } else {
                    emptyList()
                }
                Triple(stats, blocks, matches)
            }

            _stateFlow.update { current ->
                val matches = computed.third
                val clampedIdx = if (matches.isEmpty()) -1
                else current.findReplace.activeIndex.coerceIn(0, matches.lastIndex)
                current.copy(
                    stats = computed.first,
                    parsedBlocks = computed.second,
                    findReplace = current.findReplace.copy(matches = matches, activeIndex = clampedIdx),
                )
            }
        }
    }

    private fun scheduleDraftPersist(sourceKey: String, draftText: String?, cursorIndex: Int) {
        draftSaveJob?.cancel()
        draftSaveJob = scope.launch {
            delay(600L)
            repository.persistDraft(sourceKey, draftText, cursorIndex)
        }
    }
}
