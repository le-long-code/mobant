package com.example.ui.texteditor

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.example.data.text.FindMatch
import com.example.ui.viewmodel.UiMessage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/**
 * Internal delegate owning Find & Replace state transitions, navigation, and replacements
 * for [TextEditorController].
 */
internal class TextEditorFindReplaceDelegate(
    private val stateFlow: MutableStateFlow<TextEditorUiState>,
    private val emitMessage: (UiMessage) -> Unit,
    private val onEditorValueChange: (newValue: TextFieldValue, forceUndoBoundary: Boolean) -> Unit,
    private val scheduleRecompute: (immediate: Boolean) -> Unit,
) {
    fun toggleFindReplace(open: Boolean) {
        stateFlow.update {
            it.copy(findReplace = it.findReplace.copy(isOpen = open))
        }
        if (open) scheduleRecompute(true)
    }

    fun updateFindQuery(query: String) {
        stateFlow.update {
            it.copy(findReplace = it.findReplace.copy(query = query, activeIndex = 0))
        }
        scheduleRecompute(true)
    }

    fun updateReplaceText(replacement: String) {
        stateFlow.update {
            it.copy(findReplace = it.findReplace.copy(replacement = replacement))
        }
    }

    fun toggleFindCaseSensitive() {
        stateFlow.update {
            it.copy(findReplace = it.findReplace.copy(caseSensitive = !it.findReplace.caseSensitive, activeIndex = 0))
        }
        scheduleRecompute(true)
    }

    fun jumpToNextMatch() {
        val current = stateFlow.value
        val matches = current.findReplace.matches
        if (matches.isEmpty()) return
        val nextIdx = (current.findReplace.activeIndex + 1).mod(matches.size)
        selectMatch(nextIdx, matches[nextIdx])
    }

    fun jumpToPreviousMatch() {
        val current = stateFlow.value
        val matches = current.findReplace.matches
        if (matches.isEmpty()) return
        val prevIdx = (current.findReplace.activeIndex - 1).mod(matches.size)
        selectMatch(prevIdx, matches[prevIdx])
    }

    fun replaceActiveMatch() {
        val current = stateFlow.value
        val doc = current.activeDocument ?: return
        if (doc.isReadOnly) return
        val fr = current.findReplace
        val match = fr.matches.getOrNull(fr.activeIndex) ?: return
        val (updatedText, range) = TextDocumentTools.replaceMatch(current.editorValue.text, match, fr.replacement)
        onEditorValueChange(TextFieldValue(updatedText, range), true)
        scheduleRecompute(true)
    }

    fun replaceAllMatches() {
        val current = stateFlow.value
        val doc = current.activeDocument ?: return
        if (doc.isReadOnly) return
        val fr = current.findReplace
        if (fr.query.isEmpty()) return
        val (updatedText, count) = TextDocumentTools.replaceAllMatches(
            text = current.editorValue.text,
            query = fr.query,
            replacement = fr.replacement,
            caseSensitive = fr.caseSensitive,
        )
        if (count == 0) {
            emitMessage(UiMessage.Snackbar("No matches found"))
            return
        }
        val caret = current.editorValue.selection.end.coerceIn(0, updatedText.length)
        onEditorValueChange(TextFieldValue(updatedText, TextRange(caret, caret)), true)
        scheduleRecompute(true)
        emitMessage(UiMessage.Snackbar("Replaced $count match${if (count == 1) "" else "es"}"))
    }

    private fun selectMatch(index: Int, match: FindMatch) {
        stateFlow.update {
            it.copy(
                findReplace = it.findReplace.copy(activeIndex = index),
                editorValue = it.editorValue.copy(selection = TextRange(match.start, match.end)),
            )
        }
    }
}
