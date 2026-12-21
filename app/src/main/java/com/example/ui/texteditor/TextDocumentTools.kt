package com.example.ui.texteditor

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.example.data.text.FindMatch
import com.example.data.text.LineEnding
import com.example.data.text.TextDecodeResult
import com.example.data.text.TextDocumentCodec
import com.example.data.text.TextDocumentFormat
import com.example.data.text.TextStats

object TextDocumentTools {
    const val MAX_EDITABLE_BYTES: Int = TextDocumentCodec.MAX_EDITABLE_BYTES

    fun isMarkdownOrTextFile(mimeType: String, name: String): Boolean =
        TextDocumentCodec.isMarkdownOrTextFile(mimeType, name)

    fun isMarkdownFile(name: String, mimeType: String = ""): Boolean =
        TextDocumentCodec.isMarkdownFile(name, mimeType)

    fun detectFormat(name: String, mimeType: String = ""): TextDocumentFormat =
        TextDocumentCodec.detectFormat(name, mimeType)

    fun normalizeFileName(rawName: String, format: TextDocumentFormat): String =
        TextDocumentCodec.normalizeFileName(rawName, format)

    fun workspaceSourceKey(relativePath: String): String =
        TextDocumentCodec.workspaceSourceKey(relativePath)

    fun safSourceKey(uriString: String): String =
        TextDocumentCodec.safSourceKey(uriString)

    fun computeSha256Hex(bytes: ByteArray): String =
        TextDocumentCodec.computeSha256Hex(bytes)

    fun computeSha256Hex(text: String): String =
        TextDocumentCodec.computeSha256Hex(text)

    fun decodeUtf8WithBomAndEol(rawBytes: ByteArray): TextDecodeResult =
        TextDocumentCodec.decodeUtf8WithBomAndEol(rawBytes)

    fun encodeWithBomAndEol(text: String, lineEnding: LineEnding, hasBom: Boolean): ByteArray =
        TextDocumentCodec.encodeWithBomAndEol(text, lineEnding, hasBom)

    fun computeStats(text: String): TextStats =
        TextDocumentCodec.computeStats(text)

    fun findMatches(text: String, query: String, caseSensitive: Boolean): List<FindMatch> =
        TextDocumentCodec.findMatches(text, query, caseSensitive)

    fun replaceMatch(text: String, match: FindMatch, replacement: String): Pair<String, TextRange> {
        val safeStart = match.start.coerceIn(0, text.length)
        val safeEnd = match.end.coerceIn(safeStart, text.length)
        val updated = text.replaceRange(safeStart, safeEnd, replacement)
        val caret = safeStart + replacement.length
        return updated to TextRange(caret, caret)
    }

    fun replaceAllMatches(
        text: String,
        query: String,
        replacement: String,
        caseSensitive: Boolean,
    ): Pair<String, Int> {
        val matches = findMatches(text, query, caseSensitive)
        if (matches.isEmpty()) return text to 0
        val sb = StringBuilder(text.length + matches.size * (replacement.length - query.length).coerceAtLeast(0))
        var cursor = 0
        for (match in matches) {
            sb.append(text, cursor, match.start)
            sb.append(replacement)
            cursor = match.end
        }
        sb.append(text, cursor, text.length)
        return sb.toString() to matches.size
    }

    fun applyMarkdownFormat(value: TextFieldValue, action: MarkdownFormatAction): TextFieldValue {
        val text = value.text
        val start = value.selection.min.coerceIn(0, text.length)
        val end = value.selection.max.coerceIn(start, text.length)
        val selected = text.substring(start, end)

        return when (action) {
            MarkdownFormatAction.BOLD -> wrapSelection(text, start, end, "**", "**", "bold")
            MarkdownFormatAction.ITALIC -> wrapSelection(text, start, end, "*", "*", "italic")
            MarkdownFormatAction.INLINE_CODE -> wrapSelection(text, start, end, "`", "`", "code")
            MarkdownFormatAction.LINK -> {
                if (selected.isEmpty()) {
                    val inserted = "[link text](https://)"
                    TextFieldValue(
                        text = text.replaceRange(start, end, inserted),
                        selection = TextRange(start + 1, start + 10),
                    )
                } else if (selected.startsWith("http://") || selected.startsWith("https://")) {
                    val inserted = "[link]($selected)"
                    TextFieldValue(
                        text = text.replaceRange(start, end, inserted),
                        selection = TextRange(start + 1, start + 5),
                    )
                } else {
                    val inserted = "[$selected](https://)"
                    val urlStart = start + selected.length + 3
                    TextFieldValue(
                        text = text.replaceRange(start, end, inserted),
                        selection = TextRange(urlStart, urlStart + 8),
                    )
                }
            }
            MarkdownFormatAction.CODE_BLOCK -> {
                val prefix = if (start > 0 && text[start - 1] != '\n') "\n```\n" else "```\n"
                val suffix = if (end < text.length && text[end] != '\n') "\n```\n" else "\n```"
                val body = selected.ifEmpty { "code" }
                val inserted = "$prefix$body$suffix"
                val bodyStart = start + prefix.length
                TextFieldValue(
                    text = text.replaceRange(start, end, inserted),
                    selection = TextRange(bodyStart, bodyStart + body.length),
                )
            }
            MarkdownFormatAction.HEADING -> cycleLinePrefix(value, "# ")
            MarkdownFormatAction.BULLET_LIST -> prefixLines(value, "- ")
            MarkdownFormatAction.NUMBERED_LIST -> prefixNumberedLines(value)
            MarkdownFormatAction.CHECKLIST -> prefixLines(value, "- [ ] ")
            MarkdownFormatAction.QUOTE -> prefixLines(value, "> ")
            MarkdownFormatAction.HORIZONTAL_RULE -> {
                val before = if (start == 0 || text[start - 1] == '\n') "" else "\n"
                val inserted = "$before---\n"
                val caret = start + inserted.length
                TextFieldValue(
                    text = text.replaceRange(start, end, inserted),
                    selection = TextRange(caret, caret),
                )
            }
        }
    }

    private fun wrapSelection(
        text: String,
        start: Int,
        end: Int,
        prefix: String,
        suffix: String,
        placeholder: String,
    ): TextFieldValue {
        val selected = text.substring(start, end)
        // Toggle off if already wrapped
        if (selected.startsWith(prefix) && selected.endsWith(suffix) && selected.length >= prefix.length + suffix.length) {
            val inner = selected.substring(prefix.length, selected.length - suffix.length)
            return TextFieldValue(
                text = text.replaceRange(start, end, inner),
                selection = TextRange(start, start + inner.length),
            )
        }
        val body = selected.ifEmpty { placeholder }
        val inserted = "$prefix$body$suffix"
        val innerStart = start + prefix.length
        return TextFieldValue(
            text = text.replaceRange(start, end, inserted),
            selection = TextRange(innerStart, innerStart + body.length),
        )
    }

    private fun cycleLinePrefix(value: TextFieldValue, defaultPrefix: String): TextFieldValue {
        val text = value.text
        val caret = value.selection.min.coerceIn(0, text.length)
        val lineStart = text.lastIndexOf('\n', startIndex = (caret - 1).coerceAtLeast(0)).let { if (it < 0) 0 else it + 1 }
        val lineEnd = text.indexOf('\n', startIndex = caret).let { if (it < 0) text.length else it }
        val line = text.substring(lineStart, lineEnd)
        val replacement = when {
            line.startsWith("### ") -> line.removePrefix("### ")
            line.startsWith("## ") -> "### " + line.removePrefix("## ")
            line.startsWith("# ") -> "## " + line.removePrefix("# ")
            else -> "$defaultPrefix$line"
        }
        val delta = replacement.length - line.length
        val updated = text.replaceRange(lineStart, lineEnd, replacement)
        val nextCaret = (caret + delta).coerceIn(lineStart, updated.length)
        return TextFieldValue(updated, TextRange(nextCaret, nextCaret))
    }

    private fun prefixLines(value: TextFieldValue, prefix: String): TextFieldValue {
        val text = value.text
        val start = value.selection.min.coerceIn(0, text.length)
        val end = value.selection.max.coerceIn(start, text.length)
        val lineStart = if (start == 0) 0 else text.lastIndexOf('\n', startIndex = start - 1).let { if (it < 0) 0 else it + 1 }
        val lineEnd = text.indexOf('\n', startIndex = end).let { if (it < 0) text.length else it }
        val block = text.substring(lineStart, lineEnd)
        val lines = block.split('\n')
        val allPrefixed = lines.all { it.startsWith(prefix) }
        val transformed = lines.joinToString("\n") { line ->
            if (allPrefixed) line.removePrefix(prefix) else "$prefix$line"
        }
        val updated = text.replaceRange(lineStart, lineEnd, transformed)
        val newEnd = lineStart + transformed.length
        return if (start == end) {
            val delta = transformed.length - block.length
            val caret = (end + delta).coerceIn(lineStart, updated.length)
            TextFieldValue(updated, TextRange(caret, caret))
        } else {
            TextFieldValue(updated, TextRange(lineStart, newEnd))
        }
    }

    private fun prefixNumberedLines(value: TextFieldValue): TextFieldValue {
        val text = value.text
        val start = value.selection.min.coerceIn(0, text.length)
        val end = value.selection.max.coerceIn(start, text.length)
        val lineStart = if (start == 0) 0 else text.lastIndexOf('\n', startIndex = start - 1).let { if (it < 0) 0 else it + 1 }
        val lineEnd = text.indexOf('\n', startIndex = end).let { if (it < 0) text.length else it }
        val block = text.substring(lineStart, lineEnd)
        val lines = block.split('\n')
        val numberedRegex = Regex("^\\d+\\.\\s")
        val allNumbered = lines.all { numberedRegex.containsMatchIn(it) }
        val transformed = lines.mapIndexed { idx, line ->
            if (allNumbered) line.replaceFirst(numberedRegex, "") else "${idx + 1}. $line"
        }.joinToString("\n")
        val updated = text.replaceRange(lineStart, lineEnd, transformed)
        return if (start == end) {
            val delta = transformed.length - block.length
            val caret = (end + delta).coerceIn(lineStart, updated.length)
            TextFieldValue(updated, TextRange(caret, caret))
        } else {
            TextFieldValue(updated, TextRange(lineStart, lineStart + transformed.length))
        }
    }
}
