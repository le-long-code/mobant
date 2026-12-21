package com.example.ui.texteditor

import android.app.Application
import android.net.Uri
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.example.data.local.WorkspaceArtifactEntity
import com.example.data.repository.MobantRepository
import com.example.data.text.LineEnding
import com.example.data.text.MarkdownParser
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

    private val documentIoDelegate = TextEditorDocumentIoDelegate(
        repository = repository,
        scope = scope,
        stateFlow = _stateFlow,
        emitMessage = emitMessage,
        onResetEditingState = {
            undoHistory.clear()
            draftSaveJob?.cancel()
        },
        onCancelDraftSave = { draftSaveJob?.cancel() },
        onClearActiveDocument = ::clearActiveDocument,
        scheduleRecompute = ::scheduleRecompute,
    )

    private val findReplaceDelegate = TextEditorFindReplaceDelegate(
        stateFlow = _stateFlow,
        emitMessage = emitMessage,
        onEditorValueChange = ::onEditorValueChange,
        scheduleRecompute = ::scheduleRecompute,
    )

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

    fun openWorkspaceArtifact(artifact: WorkspaceArtifactEntity, fromMiniApp: String) =
        documentIoDelegate.openWorkspaceArtifact(artifact, fromMiniApp)

    fun openSafDocument(uri: Uri, persistPermission: Boolean = true, fromMiniApp: String? = null) =
        documentIoDelegate.openSafDocument(uri, persistPermission, fromMiniApp)

    fun openWorkspaceDocument(relativePath: String, artifactId: Long? = null) =
        documentIoDelegate.openWorkspaceDocument(relativePath, artifactId)

    fun createNewWorkspaceDocument(folderName: String, fileName: String, format: TextDocumentFormat) =
        documentIoDelegate.createNewWorkspaceDocument(folderName, fileName, format)

    fun createAndSaveSafCopy(destinationUri: Uri, label: String = "device file") =
        documentIoDelegate.createAndSaveSafCopy(destinationUri, label)

    fun saveCopyToWorkspace(folderName: String, fileName: String) =
        documentIoDelegate.saveCopyToWorkspace(folderName, fileName)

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

    fun saveCurrentDocument(forceOverwrite: Boolean = false, onComplete: ((Boolean) -> Unit)? = null) =
        documentIoDelegate.saveCurrentDocument(forceOverwrite, onComplete)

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

    fun reloadFromDisk() = documentIoDelegate.reloadFromDisk()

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

    fun renameActiveDocument(newName: String) = documentIoDelegate.renameActiveDocument(newName)

    fun deleteLibraryItem(item: TextLibraryItem) = documentIoDelegate.deleteLibraryItem(item)

    // --- Find & Replace ---

    fun toggleFindReplace(open: Boolean) = findReplaceDelegate.toggleFindReplace(open)
    fun updateFindQuery(query: String) = findReplaceDelegate.updateFindQuery(query)
    fun updateReplaceText(replacement: String) = findReplaceDelegate.updateReplaceText(replacement)
    fun toggleFindCaseSensitive() = findReplaceDelegate.toggleFindCaseSensitive()
    fun jumpToNextMatch() = findReplaceDelegate.jumpToNextMatch()
    fun jumpToPreviousMatch() = findReplaceDelegate.jumpToPreviousMatch()
    fun replaceActiveMatch() = findReplaceDelegate.replaceActiveMatch()
    fun replaceAllMatches() = findReplaceDelegate.replaceAllMatches()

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
