package com.example.ui.texteditor

sealed interface MarkdownInline {
    data class Plain(val text: String) : MarkdownInline
    data class Bold(val children: List<MarkdownInline>) : MarkdownInline
    data class Italic(val children: List<MarkdownInline>) : MarkdownInline
    data class BoldItalic(val children: List<MarkdownInline>) : MarkdownInline
    data class Strikethrough(val children: List<MarkdownInline>) : MarkdownInline
    data class Code(val text: String) : MarkdownInline
    data class Link(val label: String, val url: String) : MarkdownInline
}

sealed interface MarkdownBlock {
    data class Heading(val level: Int, val spans: List<MarkdownInline>) : MarkdownBlock
    data class Paragraph(val spans: List<MarkdownInline>) : MarkdownBlock
    data class CodeBlock(val language: String, val code: String) : MarkdownBlock
    data class BlockQuote(val spans: List<MarkdownInline>) : MarkdownBlock
    data class BulletItem(val spans: List<MarkdownInline>, val indentLevel: Int = 0) : MarkdownBlock
    data class NumberedItem(val number: Int, val spans: List<MarkdownInline>, val indentLevel: Int = 0) : MarkdownBlock
    data class TaskItem(val checked: Boolean, val spans: List<MarkdownInline>, val indentLevel: Int = 0) : MarkdownBlock
    data class Table(val headers: List<List<MarkdownInline>>, val rows: List<List<List<MarkdownInline>>>) : MarkdownBlock
    data object HorizontalRule : MarkdownBlock
}

/**
 * Pure-Kotlin, zero-WebView Markdown parser supporting common GFM blocks and inline formatting.
 * Safely treats raw HTML tags as plain text so previews can never inject script or markup.
 */
object MarkdownParser {
    private val HEADING_REGEX = Regex("^(#{1,6})\\s+(.*)$")
    private val HR_REGEX = Regex("^\\s{0,3}([-*_])(?:\\s*\\1){2,}\\s*$")
    private val TASK_REGEX = Regex("^(\\s*)[-*+]\\s+\\[([ xX])]\\s+(.*)$")
    private val BULLET_REGEX = Regex("^(\\s*)[-*+]\\s+(.*)$")
    private val NUMBERED_REGEX = Regex("^(\\s*)(\\d+)[.)]\\s+(.*)$")
    private val TABLE_DIVIDER_REGEX = Regex("^\\s*\\|?(?:\\s*:?-+:?\\s*\\|)+\\s*:?-+:?\\s*\\|?\\s*$")

    fun parse(markdown: String): List<MarkdownBlock> {
        if (markdown.isEmpty()) return emptyList()
        val lines = markdown.replace("\r\n", "\n").replace("\r", "\n").split('\n')
        val blocks = mutableListOf<MarkdownBlock>()
        var i = 0

        while (i < lines.size) {
            val line = lines[i]
            val trimmed = line.trim()

            if (trimmed.isEmpty()) {
                i++
                continue
            }

            // Fenced code block
            if (trimmed.startsWith("```") || trimmed.startsWith("~~~")) {
                val fence = trimmed.take(3)
                val language = trimmed.drop(3).trim()
                val codeLines = mutableListOf<String>()
                i++
                while (i < lines.size && !lines[i].trim().startsWith(fence)) {
                    codeLines.add(lines[i])
                    i++
                }
                if (i < lines.size) i++ // consume closing fence
                blocks.add(MarkdownBlock.CodeBlock(language = language, code = codeLines.joinToString("\n")))
                continue
            }

            // Heading
            HEADING_REGEX.matchEntire(trimmed)?.let { match ->
                val level = match.groupValues[1].length.coerceIn(1, 6)
                val content = match.groupValues[2].trimEnd('#', ' ')
                blocks.add(MarkdownBlock.Heading(level = level, spans = parseInline(content)))
                i++
                continue
            }

            // Horizontal rule
            if (HR_REGEX.matches(line)) {
                blocks.add(MarkdownBlock.HorizontalRule)
                i++
                continue
            }

            // GFM Pipe table
            if (i + 1 < lines.size && line.contains('|') && TABLE_DIVIDER_REGEX.matches(lines[i + 1])) {
                val headers = splitTableRow(line).map { parseInline(it) }
                i += 2
                val rows = mutableListOf<List<List<MarkdownInline>>>()
                while (i < lines.size && lines[i].isNotBlank() && lines[i].contains('|')) {
                    rows.add(splitTableRow(lines[i]).map { parseInline(it) })
                    i++
                }
                blocks.add(MarkdownBlock.Table(headers = headers, rows = rows))
                continue
            }

            // Block quote
            if (trimmed.startsWith(">")) {
                val quoteLines = mutableListOf<String>()
                while (i < lines.size && lines[i].trim().startsWith(">")) {
                    quoteLines.add(lines[i].trim().removePrefix(">").removePrefix(" "))
                    i++
                }
                blocks.add(MarkdownBlock.BlockQuote(parseInline(quoteLines.joinToString("\n"))))
                continue
            }

            // Task list item
            TASK_REGEX.matchEntire(line)?.let { match ->
                val indent = (match.groupValues[1].length / 2).coerceIn(0, 4)
                val checked = match.groupValues[2].equals("x", ignoreCase = true)
                blocks.add(MarkdownBlock.TaskItem(checked, parseInline(match.groupValues[3]), indent))
                i++
                continue
            }

            // Bullet list item
            BULLET_REGEX.matchEntire(line)?.let { match ->
                val indent = (match.groupValues[1].length / 2).coerceIn(0, 4)
                blocks.add(MarkdownBlock.BulletItem(parseInline(match.groupValues[2]), indent))
                i++
                continue
            }

            // Numbered list item
            NUMBERED_REGEX.matchEntire(line)?.let { match ->
                val indent = (match.groupValues[1].length / 2).coerceIn(0, 4)
                val number = match.groupValues[2].toIntOrNull() ?: 1
                blocks.add(MarkdownBlock.NumberedItem(number, parseInline(match.groupValues[3]), indent))
                i++
                continue
            }

            // Paragraph (merge consecutive plain lines)
            val paraLines = mutableListOf(trimmed)
            i++
            while (i < lines.size) {
                val next = lines[i]
                val nextTrim = next.trim()
                if (nextTrim.isEmpty() || isBlockStarter(next, nextTrim, lines.getOrNull(i + 1))) {
                    break
                }
                paraLines.add(nextTrim)
                i++
            }
            blocks.add(MarkdownBlock.Paragraph(parseInline(paraLines.joinToString(" "))))
        }

        return blocks
    }

    private fun isBlockStarter(rawLine: String, trimmed: String, nextLine: String?): Boolean {
        return trimmed.startsWith("```") ||
            trimmed.startsWith("~~~") ||
            HEADING_REGEX.matches(trimmed) ||
            HR_REGEX.matches(rawLine) ||
            trimmed.startsWith(">") ||
            TASK_REGEX.matches(rawLine) ||
            BULLET_REGEX.matches(rawLine) ||
            NUMBERED_REGEX.matches(rawLine) ||
            (nextLine != null && rawLine.contains('|') && TABLE_DIVIDER_REGEX.matches(nextLine))
    }

    private fun splitTableRow(row: String): List<String> {
        return row.trim()
            .removePrefix("|")
            .removeSuffix("|")
            .split('|')
            .map { it.trim() }
    }

    fun parseInline(input: String): List<MarkdownInline> {
        if (input.isEmpty()) return emptyList()
        val result = mutableListOf<MarkdownInline>()
        val plainBuffer = StringBuilder()
        var idx = 0

        fun flushPlain() {
            if (plainBuffer.isNotEmpty()) {
                result.add(MarkdownInline.Plain(plainBuffer.toString()))
                plainBuffer.clear()
            }
        }

        while (idx < input.length) {
            val ch = input[idx]

            // Escape sequence
            if (ch == '\\' && idx + 1 < input.length) {
                plainBuffer.append(input[idx + 1])
                idx += 2
                continue
            }

            // Inline code span
            if (ch == '`') {
                val end = input.indexOf('`', idx + 1)
                if (end > idx + 1) {
                    flushPlain()
                    result.add(MarkdownInline.Code(input.substring(idx + 1, end)))
                    idx = end + 1
                    continue
                }
            }

            // Link [label](url)
            if (ch == '[') {
                val closeBracket = input.indexOf(']', idx + 1)
                if (closeBracket > idx + 1 && closeBracket + 1 < input.length && input[closeBracket + 1] == '(') {
                    val closeParen = input.indexOf(')', closeBracket + 2)
                    if (closeParen > closeBracket + 2) {
                        val label = input.substring(idx + 1, closeBracket)
                        val url = input.substring(closeBracket + 2, closeParen).trim()
                        if (isSafeDisplayUrl(url)) {
                            flushPlain()
                            result.add(MarkdownInline.Link(label = label, url = url))
                            idx = closeParen + 1
                            continue
                        }
                    }
                }
            }

            // Bold + Italic ***text*** or ___text___
            if (input.startsWith("***", idx) || input.startsWith("___", idx)) {
                val marker = input.substring(idx, idx + 3)
                val end = input.indexOf(marker, idx + 3)
                if (end > idx + 3) {
                    flushPlain()
                    result.add(MarkdownInline.BoldItalic(parseInline(input.substring(idx + 3, end))))
                    idx = end + 3
                    continue
                }
            }

            // Bold **text** or __text__
            if (input.startsWith("**", idx) || input.startsWith("__", idx)) {
                val marker = input.substring(idx, idx + 2)
                val end = input.indexOf(marker, idx + 2)
                if (end > idx + 2) {
                    flushPlain()
                    result.add(MarkdownInline.Bold(parseInline(input.substring(idx + 2, end))))
                    idx = end + 2
                    continue
                }
            }

            // Strikethrough ~~text~~
            if (input.startsWith("~~", idx)) {
                val end = input.indexOf("~~", idx + 2)
                if (end > idx + 2) {
                    flushPlain()
                    result.add(MarkdownInline.Strikethrough(parseInline(input.substring(idx + 2, end))))
                    idx = end + 2
                    continue
                }
            }

            // Italic *text* or _text_
            if (ch == '*' || ch == '_') {
                val end = input.indexOf(ch, idx + 1)
                if (end > idx + 1) {
                    flushPlain()
                    result.add(MarkdownInline.Italic(parseInline(input.substring(idx + 1, end))))
                    idx = end + 1
                    continue
                }
            }

            plainBuffer.append(ch)
            idx++
        }

        flushPlain()
        return result
    }

    private fun isSafeDisplayUrl(url: String): Boolean {
        val lower = url.lowercase()
        return lower.startsWith("http://") ||
            lower.startsWith("https://") ||
            lower.startsWith("mailto:") ||
            lower.startsWith("#") ||
            (!lower.contains(':'))
    }
}
