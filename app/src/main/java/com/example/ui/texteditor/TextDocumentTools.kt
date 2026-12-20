package com.example.ui.texteditor

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import java.security.MessageDigest
import kotlin.math.ceil

object TextDocumentTools {
    const val MAX_EDITABLE_BYTES: Int = 2 * 1024 * 1024
    private const val AVERAGE_WORDS_PER_MINUTE = 220.0
    private val UTF8_BOM = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
    private val WORD_SPLIT_REGEX = Regex("\\S+")

    fun isMarkdownOrTextFile(mimeType: String, name: String): Boolean {
        val lower = name.lowercase()
        val mime = mimeType.lowercase()
        return lower.endsWith(".md") ||
            lower.endsWith(".markdown") ||
            lower.endsWith(".txt") ||
            lower.endsWith(".text") ||
            lower.endsWith(".log") ||
            mime == "text/markdown" ||
            mime == "text/x-markdown" ||
            mime == "text/plain"
    }

    fun isMarkdownFile(name: String, mimeType: String = ""): Boolean {
        val lower = name.lowercase()
        val mime = mimeType.lowercase()
        return lower.endsWith(".md") ||
            lower.endsWith(".markdown") ||
            mime == "text/markdown" ||
            mime == "text/x-markdown"
    }

    fun detectFormat(name: String, mimeType: String = ""): TextDocumentFormat =
        if (isMarkdownFile(name, mimeType)) TextDocumentFormat.MARKDOWN else TextDocumentFormat.PLAIN_TEXT

    fun normalizeFileName(rawName: String, format: TextDocumentFormat): String {
        val trimmed = rawName.trim().replace(Regex("[/\\\\:*?\"<>|]"), "_")
        if (trimmed.isEmpty()) return "untitled.${format.defaultExtension}"
        val hasSupportedExt = isMarkdownOrTextFile("", trimmed)
        return if (hasSupportedExt) trimmed else "$trimmed.${format.defaultExtension}"
    }

    fun workspaceSourceKey(relativePath: String): String = "workspace:$relativePath"
    fun safSourceKey(uriString: String): String = "saf:$uriString"

    fun computeSha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        val hex = StringBuilder(digest.size * 2)
        for (b in digest) {
            val v = b.toInt() and 0xFF
            hex.append(HEX_CHARS[v ushr 4])
            hex.append(HEX_CHARS[v and 0x0F])
        }
        return hex.toString()
    }

    fun computeSha256Hex(text: String): String = computeSha256Hex(text.toByteArray(Charsets.UTF_8))

    fun decodeUtf8WithBomAndEol(rawBytes: ByteArray): TextDecodeResult {
        val hasBom = rawBytes.size >= 3 &&
            rawBytes[0] == UTF8_BOM[0] &&
            rawBytes[1] == UTF8_BOM[1] &&
            rawBytes[2] == UTF8_BOM[2]
        val contentBytes = if (hasBom) rawBytes.copyOfRange(3, rawBytes.size) else rawBytes
        val rawText = contentBytes.toString(Charsets.UTF_8)
        val crlfCount = countSubstring(rawText, "\r\n")
        val lfOnlyCount = countSubstring(rawText.replace("\r\n", ""), "\n")
        val lineEnding = if (crlfCount > 0 && crlfCount >= lfOnlyCount) LineEnding.CRLF else LineEnding.LF
        val normalized = rawText.replace("\r\n", "\n").replace("\r", "\n")
        return TextDecodeResult(
            text = normalized,
            lineEnding = lineEnding,
            hasBom = hasBom,
        )
    }

    fun encodeWithBomAndEol(text: String, lineEnding: LineEnding, hasBom: Boolean): ByteArray {
        val normalized = text.replace("\r\n", "\n").replace("\r", "\n")
        val withEol = if (lineEnding == LineEnding.CRLF) {
            normalized.replace("\n", "\r\n")
        } else {
            normalized
        }
        val textBytes = withEol.toByteArray(Charsets.UTF_8)
        if (!hasBom) return textBytes
        return UTF8_BOM + textBytes
    }

    fun computeStats(text: String): TextStats {
        if (text.isEmpty()) {
            return TextStats(words = 0, chars = 0, charsNoSpaces = 0, lines = 1, readingTimeMinutes = 0)
        }
        val words = WORD_SPLIT_REGEX.findAll(text).count()
        val chars = text.length
        var charsNoSpaces = 0
        var lines = 1
        for (ch in text) {
            if (!ch.isWhitespace()) charsNoSpaces++
            if (ch == '\n') lines++
        }
        val minutes = if (words == 0) 0 else ceil(words / AVERAGE_WORDS_PER_MINUTE).toInt().coerceAtLeast(1)
        return TextStats(
            words = words,
            chars = chars,
            charsNoSpaces = charsNoSpaces,
            lines = lines,
            readingTimeMinutes = minutes,
        )
    }

    fun findMatches(text: String, query: String, caseSensitive: Boolean): List<FindMatch> {
        if (query.isEmpty() || text.isEmpty()) return emptyList()
        val matches = mutableListOf<FindMatch>()
        var searchStart = 0
        val step = query.length.coerceAtLeast(1)
        while (searchStart <= text.length - query.length) {
            val idx = text.indexOf(query, startIndex = searchStart, ignoreCase = !caseSensitive)
            if (idx < 0) break
            matches.add(FindMatch(idx, idx + query.length))
            searchStart = idx + step
        }
        return matches
    }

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

    private fun countSubstring(text: String, sub: String): Int {
        if (sub.isEmpty() || text.isEmpty()) return 0
        var count = 0
        var idx = 0
        while (true) {
            val found = text.indexOf(sub, idx)
            if (found < 0) break
            count++
            idx = found + sub.length
        }
        return count
    }

    private const val HEX_CHARS = "0123456789abcdef"
}
