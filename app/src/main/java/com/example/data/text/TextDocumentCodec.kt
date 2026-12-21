package com.example.data.text

import java.security.MessageDigest
import kotlin.math.ceil

/**
 * Pure non-Compose text encoding, hashing, format detection, stats, and search helpers.
 */
object TextDocumentCodec {
    const val MAX_EDITABLE_BYTES: Int = 2 * 1024 * 1024
    private const val AVERAGE_WORDS_PER_MINUTE = 220.0
    private val UTF8_BOM = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
    private val WORD_SPLIT_REGEX = Regex("\\S+")
    private const val HEX_CHARS = "0123456789abcdef"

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
}
