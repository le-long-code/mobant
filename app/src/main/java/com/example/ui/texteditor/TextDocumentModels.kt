package com.example.ui.texteditor

import androidx.compose.ui.text.input.TextFieldValue
import com.example.data.text.ActiveTextDocument
import com.example.data.text.FindMatch
import com.example.data.text.MarkdownBlock
import com.example.data.text.TextLibraryItem
import com.example.data.text.TextStats

enum class EditorViewMode(val label: String) {
    EDIT("Edit"),
    SPLIT("Split"),
    PREVIEW("Preview"),
}

enum class TextLibraryFilter(val label: String) {
    ALL("All"),
    MARKDOWN("Markdown"),
    PLAIN_TEXT("Plain Text"),
    PINNED("Pinned"),
    DEVICE("Device"),
}

enum class MarkdownFormatAction(val label: String, val shortToken: String) {
    HEADING("Heading", "H#"),
    BOLD("Bold", "B"),
    ITALIC("Italic", "I"),
    INLINE_CODE("Code", "</>"),
    CODE_BLOCK("Code Block", "{}"),
    BULLET_LIST("Bullet", "•"),
    NUMBERED_LIST("Numbered", "1."),
    CHECKLIST("Task", "☑"),
    QUOTE("Quote", "“"),
    LINK("Link", "↗"),
    HORIZONTAL_RULE("Divider", "—"),
}

data class FindReplaceState(
    val isOpen: Boolean = false,
    val query: String = "",
    val replacement: String = "",
    val caseSensitive: Boolean = false,
    val matches: List<FindMatch> = emptyList(),
    val activeIndex: Int = -1,
)

sealed interface PendingDiscardAction {
    data class OpenItem(val item: TextLibraryItem) : PendingDiscardAction
    data object CloseDocument : PendingDiscardAction
    data object OpenNewDialog : PendingDiscardAction
    data object OpenSafPicker : PendingDiscardAction
}

data class TextEditorUiState(
    val libraryItems: List<TextLibraryItem> = emptyList(),
    val libraryFilter: TextLibraryFilter = TextLibraryFilter.ALL,
    val librarySearchQuery: String = "",
    val isLibraryVisibleOnTablet: Boolean = true,
    val activeDocument: ActiveTextDocument? = null,
    val editorValue: TextFieldValue = TextFieldValue(""),
    val savedText: String = "",
    val isDirty: Boolean = false,
    val isLoading: Boolean = false,
    val isSaving: Boolean = false,
    val externalConflictDetected: Boolean = false,
    val recoveredDraftAvailable: Boolean = false,
    val errorMessage: String? = null,
    val viewMode: EditorViewMode = EditorViewMode.SPLIT,
    val editorFontSizeSp: Float = 15f,
    val findReplace: FindReplaceState = FindReplaceState(),
    val stats: TextStats = TextStats(),
    val parsedBlocks: List<MarkdownBlock> = emptyList(),
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val pendingDiscardAction: PendingDiscardAction? = null,
    val availableWorkspaceFolders: List<String> = listOf("notes", "tutorials", "imports"),
)
