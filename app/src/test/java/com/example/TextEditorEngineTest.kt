package com.example

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.example.ui.texteditor.LineEnding
import com.example.ui.texteditor.MarkdownBlock
import com.example.ui.texteditor.MarkdownFormatAction
import com.example.ui.texteditor.MarkdownInline
import com.example.ui.texteditor.MarkdownParser
import com.example.ui.texteditor.TextDocumentFormat
import com.example.ui.texteditor.TextDocumentTools
import com.example.ui.texteditor.UndoRedoHistory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TextEditorEngineTest {

    @Test
    fun markdownParser_parsesCoreGfmBlocksAndInlines() {
        val sample = """
            # Release Notes

            A paragraph with **bold**, *italic*, ~~old~~, `code`, and [Docs](https://example.com).

            > Quoted insight

            - First bullet
            - [x] Shipped task
            - [ ] Pending task
            1. Step one

            | Key | Value |
            | --- | --- |
            | Target | API 37 |

            ```kotlin
            val ok = true
            ```

            ---
        """.trimIndent()

        val blocks = MarkdownParser.parse(sample)
        assertTrue(blocks.any { it is MarkdownBlock.Heading && it.level == 1 })
        assertTrue(blocks.any { it is MarkdownBlock.Paragraph })
        assertTrue(blocks.any { it is MarkdownBlock.BlockQuote })
        assertTrue(blocks.any { it is MarkdownBlock.BulletItem })
        assertTrue(blocks.any { it is MarkdownBlock.TaskItem && it.checked })
        assertTrue(blocks.any { it is MarkdownBlock.TaskItem && !it.checked })
        assertTrue(blocks.any { it is MarkdownBlock.NumberedItem && it.number == 1 })
        assertTrue(blocks.any { it is MarkdownBlock.Table && it.headers.size == 2 && it.rows.size == 1 })
        assertTrue(blocks.any { it is MarkdownBlock.CodeBlock && it.language == "kotlin" })
        assertTrue(blocks.any { it is MarkdownBlock.HorizontalRule })

        val para = blocks.first { it is MarkdownBlock.Paragraph } as MarkdownBlock.Paragraph
        assertTrue(para.spans.any { it is MarkdownInline.Bold })
        assertTrue(para.spans.any { it is MarkdownInline.Italic })
        assertTrue(para.spans.any { it is MarkdownInline.Strikethrough })
        assertTrue(para.spans.any { it is MarkdownInline.Code && it.text == "code" })
        assertTrue(para.spans.any { it is MarkdownInline.Link && it.url == "https://example.com" })
    }

    @Test
    fun markdownParser_blocksUnsafeJavascriptLinks() {
        val inlines = MarkdownParser.parseInline("Click [bad](javascript:alert(1)) now")
        assertFalse(inlines.any { it is MarkdownInline.Link })
    }

    @Test
    fun textDocumentTools_bomAndLineEndingsRoundTrip() {
        val bomBytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) +
            "line1\r\nline2\r\n".toByteArray(Charsets.UTF_8)
        val decoded = TextDocumentTools.decodeUtf8WithBomAndEol(bomBytes)
        assertTrue(decoded.hasBom)
        assertEquals(LineEnding.CRLF, decoded.lineEnding)
        assertEquals("line1\nline2\n", decoded.text)

        val reencoded = TextDocumentTools.encodeWithBomAndEol(decoded.text, decoded.lineEnding, decoded.hasBom)
        assertTrue(bomBytes.contentEquals(reencoded))
    }

    @Test
    fun textDocumentTools_findAndReplaceAll() {
        val text = "Note alpha, note ALPHA, and note beta"
        val insensitive = TextDocumentTools.findMatches(text, "note", caseSensitive = false)
        assertEquals(3, insensitive.size)

        val sensitive = TextDocumentTools.findMatches(text, "note", caseSensitive = true)
        assertEquals(2, sensitive.size)

        val (replaced, count) = TextDocumentTools.replaceAllMatches(text, "note", "doc", caseSensitive = true)
        assertEquals(2, count)
        assertEquals("Note alpha, doc ALPHA, and doc beta", replaced)
    }

    @Test
    fun textDocumentTools_markdownFormattingWrapsAndCyclesHeadings() {
        val initial = TextFieldValue("hello world", TextRange(6, 11))
        val bolded = TextDocumentTools.applyMarkdownFormat(initial, MarkdownFormatAction.BOLD)
        assertEquals("hello **world**", bolded.text)
        assertEquals(TextRange(8, 13), bolded.selection)

        val heading1 = TextDocumentTools.applyMarkdownFormat(TextFieldValue("Title", TextRange(2, 2)), MarkdownFormatAction.HEADING)
        assertEquals("# Title", heading1.text)
        val heading2 = TextDocumentTools.applyMarkdownFormat(heading1, MarkdownFormatAction.HEADING)
        assertEquals("## Title", heading2.text)
        val heading3 = TextDocumentTools.applyMarkdownFormat(heading2, MarkdownFormatAction.HEADING)
        assertEquals("### Title", heading3.text)
        val cleared = TextDocumentTools.applyMarkdownFormat(heading3, MarkdownFormatAction.HEADING)
        assertEquals("Title", cleared.text)
    }

    @Test
    fun textDocumentTools_computesStatsAndNormalizesNames() {
        val stats = TextDocumentTools.computeStats("One two three\nfour five")
        assertEquals(5, stats.words)
        assertEquals(2, stats.lines)
        assertEquals(1, stats.readingTimeMinutes)
        assertEquals("notes.md", TextDocumentTools.normalizeFileName("notes", TextDocumentFormat.MARKDOWN))
        assertEquals("log.txt", TextDocumentTools.normalizeFileName("log", TextDocumentFormat.PLAIN_TEXT))
        assertEquals("readme.markdown", TextDocumentTools.normalizeFileName("readme.markdown", TextDocumentFormat.PLAIN_TEXT))
    }

    @Test
    fun undoRedoHistory_coalescesRapidTypingAndBoundsSize() {
        val history = UndoRedoHistory(maxEntries = 3, coalesceWindowMs = 500L)
        val v0 = TextFieldValue("", TextRange(0, 0))
        val v1 = TextFieldValue("a", TextRange(1, 1))
        val v2 = TextFieldValue("ab", TextRange(2, 2))
        history.recordChange(v0, v1, nowMs = 100L)
        history.recordChange(v1, v2, nowMs = 200L)

        // Coalesced into a single undo step back to v0
        val undone = history.undo(v2, nowMs = 1000L)
        assertNotNull(undone)
        assertEquals("", undone!!.text)
        assertNull(history.undo(undone, nowMs = 1100L))

        val redone = history.redo(undone, nowMs = 1200L)
        assertEquals("ab", redone?.text)
    }
}
