package com.example.ui.texteditor

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue

data class TextSnapshot(
    val text: String,
    val selectionStart: Int,
    val selectionEnd: Int,
    val timestampMs: Long,
) {
    fun toTextFieldValue(): TextFieldValue {
        val safeStart = selectionStart.coerceIn(0, text.length)
        val safeEnd = selectionEnd.coerceIn(0, text.length)
        return TextFieldValue(text = text, selection = TextRange(safeStart, safeEnd))
    }
}

/**
 * Bounded, coalescing undo/redo history for text editing.
 * Groups rapid single-character typing inside [coalesceWindowMs] while preserving
 * explicit boundaries for formatting commands, pastes, and Replace All actions.
 */
class UndoRedoHistory(
    private val maxEntries: Int = 60,
    private val coalesceWindowMs: Long = 700L,
) {
    private val undoStack = ArrayDeque<TextSnapshot>()
    private val redoStack = ArrayDeque<TextSnapshot>()
    private var lastEditTimestampMs: Long = 0L

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()

    fun clear() {
        undoStack.clear()
        redoStack.clear()
        lastEditTimestampMs = 0L
    }

    fun recordChange(
        previous: TextFieldValue,
        next: TextFieldValue,
        forceBoundary: Boolean = false,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        if (previous.text == next.text) return
        val isSingleCharDelta = kotlin.math.abs(next.text.length - previous.text.length) <= 1
        val withinWindow = (nowMs - lastEditTimestampMs) in 0..coalesceWindowMs
        val shouldCoalesce = !forceBoundary && isSingleCharDelta && withinWindow && undoStack.isNotEmpty()

        if (!shouldCoalesce) {
            undoStack.addLast(
                TextSnapshot(
                    text = previous.text,
                    selectionStart = previous.selection.start,
                    selectionEnd = previous.selection.end,
                    timestampMs = nowMs,
                ),
            )
            while (undoStack.size > maxEntries) {
                undoStack.removeFirst()
            }
        }
        redoStack.clear()
        lastEditTimestampMs = nowMs
    }

    fun undo(current: TextFieldValue, nowMs: Long = System.currentTimeMillis()): TextFieldValue? {
        if (undoStack.isEmpty()) return null
        redoStack.addLast(
            TextSnapshot(
                text = current.text,
                selectionStart = current.selection.start,
                selectionEnd = current.selection.end,
                timestampMs = nowMs,
            ),
        )
        lastEditTimestampMs = 0L
        return undoStack.removeLast().toTextFieldValue()
    }

    fun redo(current: TextFieldValue, nowMs: Long = System.currentTimeMillis()): TextFieldValue? {
        if (redoStack.isEmpty()) return null
        undoStack.addLast(
            TextSnapshot(
                text = current.text,
                selectionStart = current.selection.start,
                selectionEnd = current.selection.end,
                timestampMs = nowMs,
            ),
        )
        lastEditTimestampMs = 0L
        return redoStack.removeLast().toTextFieldValue()
    }
}
