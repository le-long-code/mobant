package com.example.ui.texteditor

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FindReplace
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.text.ActiveTextDocument
import com.example.data.text.TextStats
import com.example.ui.theme.JetBrainsMonoFontFamily

@Composable
fun MarkdownFormatBar(
    enabled: Boolean,
    onAction: (MarkdownFormatAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    val paper = LocalEditorialPaperColors.current
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = paper.paperElevated,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, paper.ruleBorder),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 4.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MarkdownFormatAction.entries.forEach { action ->
                TextButton(
                    onClick = { onAction(action) },
                    enabled = enabled,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier.testTag("md_format_${action.name.lowercase()}"),
                ) {
                    Text(
                        text = action.shortToken,
                        style = TextStyle(
                            fontFamily = JetBrainsMonoFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp,
                            color = if (enabled) paper.ink else paper.inkMuted.copy(alpha = 0.5f),
                        ),
                    )
                }
            }
        }
    }
}

@Composable
fun FindReplaceBar(
    state: FindReplaceState,
    isReadOnly: Boolean,
    onQueryChange: (String) -> Unit,
    onReplacementChange: (String) -> Unit,
    onToggleCase: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onReplaceOne: () -> Unit,
    onReplaceAll: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val paper = LocalEditorialPaperColors.current
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("text_find_replace_bar"),
        color = paper.paperElevated,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, paper.ruleBorder),
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                OutlinedTextField(
                    value = state.query,
                    onValueChange = onQueryChange,
                    placeholder = { Text("Find...") },
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("find_query_input"),
                )
                Text(
                    text = if (state.query.isEmpty() || state.matches.isEmpty()) "0"
                    else "${state.activeIndex + 1}/${state.matches.size}",
                    style = TextStyle(
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 12.sp,
                        color = paper.inkMuted,
                    ),
                )
                IconButton(
                    onClick = onPrevious,
                    enabled = state.matches.isNotEmpty(),
                    modifier = Modifier.testTag("find_prev_button"),
                ) {
                    Icon(Icons.Filled.KeyboardArrowUp, contentDescription = "Previous match")
                }
                IconButton(
                    onClick = onNext,
                    enabled = state.matches.isNotEmpty(),
                    modifier = Modifier.testTag("find_next_button"),
                ) {
                    Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Next match")
                }
                FilterChip(
                    selected = state.caseSensitive,
                    onClick = onToggleCase,
                    label = { Text("Aa") },
                    modifier = Modifier.testTag("find_case_toggle"),
                )
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.testTag("find_close_button"),
                ) {
                    Icon(Icons.Filled.Close, contentDescription = "Close find bar")
                }
            }

            if (!isReadOnly) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    OutlinedTextField(
                        value = state.replacement,
                        onValueChange = onReplacementChange,
                        placeholder = { Text("Replace with...") },
                        leadingIcon = { Icon(Icons.Filled.FindReplace, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("replace_value_input"),
                    )
                    OutlinedButton(
                        onClick = onReplaceOne,
                        enabled = state.matches.isNotEmpty() && state.activeIndex >= 0,
                        modifier = Modifier.testTag("replace_one_button"),
                    ) {
                        Text("Replace", maxLines = 1)
                    }
                    Button(
                        onClick = onReplaceAll,
                        enabled = state.matches.isNotEmpty(),
                        modifier = Modifier.testTag("replace_all_button"),
                    ) {
                        Text("All", maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
fun EditorStatusStrip(
    document: ActiveTextDocument,
    stats: TextStats,
    isDirty: Boolean,
    isSaving: Boolean,
    onToggleLineEnding: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val paper = LocalEditorialPaperColors.current
    val statusText = when {
        isSaving -> "Saving…"
        document.wasTruncated -> "Truncated (>2 MB • Read-only)"
        document.isReadOnly -> "Read-Only SAF"
        isDirty -> "Unsaved changes"
        else -> "Saved"
    }
    val statusColor = when {
        document.isReadOnly || document.wasTruncated -> paper.inkMuted
        isDirty || isSaving -> paper.warningAmber
        else -> paper.savedSage
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("text_editor_status_strip"),
        color = paper.paperElevated,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, paper.ruleBorder),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(statusColor),
                )
                Text(
                    text = statusText,
                    style = TextStyle(
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.Medium,
                        fontSize = 11.sp,
                        color = statusColor,
                    ),
                )
            }
            StatusToken("${stats.words} words", paper)
            StatusToken("${stats.chars} chars", paper)
            StatusToken("${stats.lines} ln", paper)
            StatusToken("${stats.readingTimeMinutes} min read", paper)
            StatusToken(if (document.hasBom) "UTF-8 BOM" else "UTF-8", paper)
            TextButton(
                onClick = onToggleLineEnding,
                enabled = !document.isReadOnly,
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                modifier = Modifier.testTag("editor_line_ending_toggle"),
            ) {
                Text(
                    text = document.lineEnding.label,
                    style = TextStyle(
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 11.sp,
                        color = paper.inkMuted,
                    ),
                )
            }
        }
    }
}

@Composable
private fun StatusToken(text: String, paper: EditorialPaperColors) {
    Text(
        text = text,
        style = TextStyle(
            fontFamily = JetBrainsMonoFontFamily,
            fontSize = 11.sp,
            color = paper.inkMuted,
        ),
    )
}
