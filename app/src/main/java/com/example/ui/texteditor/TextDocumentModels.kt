package com.example.ui.texteditor

import androidx.compose.ui.text.input.TextFieldValue

enum class TextDocumentSourceType(val label: String) {
    WORKSPACE("Workspace"),
    SAF("Device"),
}

enum class TextDocumentFormat(val label: String, val defaultExtension: String, val mimeType: String) {
    MARKDOWN("Markdown", "md", "text/markdown"),
    PLAIN_TEXT("Plain Text", "txt", "text/plain"),
    ;

    companion object {
        fun fromStored(raw: String?): TextDocumentFormat =
            entries.firstOrNull { it.name == raw } ?: MARKDOWN
    }
}

enum class LineEnding(val label: String, val separator: String) {
    LF("LF", "\n"),
    CRLF("CRLF", "\r\n"),
    ;

    companion object {
        fun fromStored(raw: String?): LineEnding =
            entries.firstOrNull { it.name == raw } ?: LF
    }
}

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

data class TextStats(
    val words: Int = 0,
    val chars: Int = 0,
    val charsNoSpaces: Int = 0,
    val lines: Int = 1,
    val readingTimeMinutes: Int = 1,
)

data class FindMatch(
    val start: Int,
    val end: Int,
)

data class FindReplaceState(
    val isOpen: Boolean = false,
    val query: String = "",
    val replacement: String = "",
    val caseSensitive: Boolean = false,
    val matches: List<FindMatch> = emptyList(),
    val activeIndex: Int = -1,
)

data class TextLibraryItem(
    val sourceKey: String,
    val sourceType: TextDocumentSourceType,
    val uriOrPath: String,
    val displayName: String,
    val folderLabel: String,
    val format: TextDocumentFormat,
    val sizeBytes: Long,
    val isPinned: Boolean,
    val isReadOnly: Boolean,
    val hasDraft: Boolean,
    val lastOpenedAtEpochMs: Long,
    val updatedAtEpochMs: Long,
    val workspaceArtifactId: Long? = null,
)

data class ActiveTextDocument(
    val sourceKey: String,
    val sourceType: TextDocumentSourceType,
    val uriOrPath: String,
    val displayName: String,
    val folderLabel: String,
    val format: TextDocumentFormat,
    val sizeBytes: Long,
    val lineEnding: LineEnding,
    val hasBom: Boolean,
    val contentHash: String,
    val isPinned: Boolean,
    val isReadOnly: Boolean,
    val wasTruncated: Boolean,
    val workspaceArtifactId: Long? = null,
)

data class TextDecodeResult(
    val text: String,
    val lineEnding: LineEnding,
    val hasBom: Boolean,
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
