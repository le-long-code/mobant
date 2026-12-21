package com.example.data.text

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
