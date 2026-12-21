package com.example.ui.texteditor

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.example.core.state.UndoRedoStack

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
 * Bounded, coalescing undo/redo history for text editing backed by [UndoRedoStack].
 * Groups rapid single-character typing inside [coalesceWindowMs] while preserving
 * explicit boundaries for formatting commands, pastes, and Replace All actions.
 */
class UndoRedoHistory(
    maxEntries: Int = 60,
    coalesceWindowMs: Long = 700L,
) {
    private val stack = UndoRedoStack<TextSnapshot>(
        maxEntries = maxEntries,
        coalesceWindowMs = coalesceWindowMs,
    )

    val canUndo: Boolean get() = stack.canUndo
    val canRedo: Boolean get() = stack.canRedo

    fun clear() = stack.clear()

    fun recordChange(
        previous: TextFieldValue,
        next: TextFieldValue,
        forceBoundary: Boolean = false,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        if (previous.text == next.text) return
        val isSingleCharDelta = kotlin.math.abs(next.text.length - previous.text.length) <= 1
        stack.record(
            snapshot = TextSnapshot(
                text = previous.text,
                selectionStart = previous.selection.start,
                selectionEnd = previous.selection.end,
                timestampMs = nowMs,
            ),
            forceBoundary = forceBoundary,
            canCoalesce = isSingleCharDelta,
            nowMs = nowMs,
        )
    }

    fun undo(current: TextFieldValue, nowMs: Long = System.currentTimeMillis()): TextFieldValue? =
        stack.undo(
            TextSnapshot(
                text = current.text,
                selectionStart = current.selection.start,
                selectionEnd = current.selection.end,
                timestampMs = nowMs,
            ),
        )?.toTextFieldValue()

    fun redo(current: TextFieldValue, nowMs: Long = System.currentTimeMillis()): TextFieldValue? =
        stack.redo(
            TextSnapshot(
                text = current.text,
                selectionStart = current.selection.start,
                selectionEnd = current.selection.end,
                timestampMs = nowMs,
            ),
        )?.toTextFieldValue()
}
