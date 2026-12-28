package com.example.ui.texteditor

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.TextDecrease
import androidx.compose.material.icons.filled.TextIncrease
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.text.ActiveTextDocument
import com.example.data.text.TextDocumentFormat
import com.example.data.text.TextDocumentSourceType
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.PlusJakartaSansFontFamily
import com.example.ui.theme.SpaceGroteskFontFamily

@Composable
internal fun EditorWorkspacePane(
    state: TextEditorUiState,
    document: ActiveTextDocument,
    isTabletLayout: Boolean,
    onToggleLibrary: () -> Unit,
    onBack: () -> Unit,
    onSave: () -> Unit,
    onForceOverwrite: () -> Unit,
    onReloadFromDisk: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onViewModeChange: (EditorViewMode) -> Unit,
    onValueChange: (TextFieldValue) -> Unit,
    onFormatAction: (MarkdownFormatAction) -> Unit,
    onToggleFind: () -> Unit,
    onFindQueryChange: (String) -> Unit,
    onReplaceChange: (String) -> Unit,
    onToggleCase: () -> Unit,
    onFindNext: () -> Unit,
    onFindPrev: () -> Unit,
    onReplaceOne: () -> Unit,
    onReplaceAll: () -> Unit,
    onToggleLineEnding: () -> Unit,
    showOverflowMenu: Boolean,
    onSetOverflowMenu: (Boolean) -> Unit,
    onTogglePin: () -> Unit,
    onToggleFormat: () -> Unit,
    onFontDelta: (Float) -> Unit,
    onRename: () -> Unit,
    onRevert: () -> Unit,
    onSaveCopySaf: () -> Unit,
    onShare: () -> Unit,
    onSendToMcp: (() -> Unit)? = null,
    onEmailViaMcp: (() -> Unit)? = null,
) {
    val paper = LocalEditorialPaperColors.current
    val effectiveMode = if (!isTabletLayout && state.viewMode == EditorViewMode.SPLIT) {
        EditorViewMode.EDIT
    } else {
        state.viewMode
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Editorial top toolbar
        Surface(
            color = paper.paperSheet,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, paper.ruleBorder),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (isTabletLayout) {
                    IconButton(
                        onClick = onToggleLibrary,
                        modifier = Modifier.testTag("editor_toggle_library_button"),
                    ) {
                        Icon(Icons.Filled.Menu, contentDescription = "Toggle document library", tint = paper.ink)
                    }
                } else {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("editor_back_button"),
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to library", tint = paper.ink)
                    }
                }

                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = document.displayName,
                            style = TextStyle(
                                fontFamily = SpaceGroteskFontFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 16.sp,
                                color = paper.ink,
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (state.isDirty) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(paper.warningAmber),
                            )
                        }
                    }
                    Text(
                        text = "${document.folderLabel} • ${document.format.label}",
                        style = TextStyle(
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 11.sp,
                            color = paper.inkMuted,
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                IconButton(
                    onClick = onUndo,
                    enabled = state.canUndo && !document.isReadOnly,
                    modifier = Modifier.testTag("editor_undo_button"),
                ) {
                    Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "Undo")
                }
                IconButton(
                    onClick = onRedo,
                    enabled = state.canRedo && !document.isReadOnly,
                    modifier = Modifier.testTag("editor_redo_button"),
                ) {
                    Icon(Icons.AutoMirrored.Filled.Redo, contentDescription = "Redo")
                }
                IconButton(
                    onClick = onToggleFind,
                    modifier = Modifier.testTag("editor_find_toggle_button"),
                ) {
                    Icon(
                        Icons.Filled.Search,
                        contentDescription = "Find and replace",
                        tint = if (state.findReplace.isOpen) paper.accent else paper.ink,
                    )
                }
                IconButton(
                    onClick = onSave,
                    enabled = !document.isReadOnly && !state.isSaving,
                    modifier = Modifier.testTag("editor_save_button"),
                ) {
                    if (state.isSaving) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(
                            Icons.Filled.Save,
                            contentDescription = "Save document",
                            tint = if (state.isDirty && !document.isReadOnly) paper.accent else paper.inkMuted,
                        )
                    }
                }

                Box {
                    IconButton(
                        onClick = { onSetOverflowMenu(true) },
                        modifier = Modifier.testTag("editor_overflow_button"),
                    ) {
                        Icon(Icons.Filled.MoreVert, contentDescription = "Document options", tint = paper.ink)
                    }
                    DropdownMenu(
                        expanded = showOverflowMenu,
                        onDismissRequest = { onSetOverflowMenu(false) },
                    ) {
                        DropdownMenuItem(
                            text = { Text(if (document.isPinned) "Unpin Document" else "Pin Document") },
                            leadingIcon = {
                                Icon(
                                    if (document.isPinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                                    contentDescription = null,
                                )
                            },
                            onClick = {
                                onSetOverflowMenu(false)
                                onTogglePin()
                            },
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    if (document.format == TextDocumentFormat.MARKDOWN) "View as Plain Text" else "View as Markdown",
                                )
                            },
                            leadingIcon = { Icon(Icons.Filled.Description, contentDescription = null) },
                            onClick = {
                                onSetOverflowMenu(false)
                                onToggleFormat()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Larger Text (+)") },
                            leadingIcon = { Icon(Icons.Filled.TextIncrease, contentDescription = null) },
                            onClick = {
                                onSetOverflowMenu(false)
                                onFontDelta(1f)
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Smaller Text (−)") },
                            leadingIcon = { Icon(Icons.Filled.TextDecrease, contentDescription = null) },
                            onClick = {
                                onSetOverflowMenu(false)
                                onFontDelta(-1f)
                            },
                        )
                        if (document.sourceType == TextDocumentSourceType.WORKSPACE) {
                            DropdownMenuItem(
                                text = { Text("Rename") },
                                leadingIcon = { Icon(Icons.Filled.Edit, contentDescription = null) },
                                onClick = {
                                    onSetOverflowMenu(false)
                                    onRename()
                                },
                            )
                        }
                        if (state.isDirty) {
                            DropdownMenuItem(
                                text = { Text("Revert to Saved") },
                                leadingIcon = { Icon(Icons.Filled.Refresh, contentDescription = null) },
                                onClick = {
                                    onSetOverflowMenu(false)
                                    onRevert()
                                },
                            )
                        }
                        DropdownMenuItem(
                            text = { Text("Save Copy to Device…") },
                            leadingIcon = { Icon(Icons.Filled.Download, contentDescription = null) },
                            onClick = {
                                onSetOverflowMenu(false)
                                onSaveCopySaf()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Share") },
                            leadingIcon = { Icon(Icons.Filled.Share, contentDescription = null) },
                            onClick = {
                                onSetOverflowMenu(false)
                                onShare()
                            },
                        )
                        if (onSendToMcp != null) {
                            DropdownMenuItem(
                                text = { Text("Send to MCP") },
                                leadingIcon = { Icon(Icons.Filled.Extension, contentDescription = null) },
                                onClick = {
                                    onSetOverflowMenu(false)
                                    onSendToMcp()
                                },
                                modifier = Modifier.testTag("editor_send_mcp_menu_item"),
                            )
                        }
                        if (onEmailViaMcp != null) {
                            DropdownMenuItem(
                                text = { Text("Email via MCP") },
                                leadingIcon = { Icon(Icons.Filled.Email, contentDescription = null) },
                                onClick = {
                                    onSetOverflowMenu(false)
                                    onEmailViaMcp()
                                },
                                modifier = Modifier.testTag("editor_email_mcp_menu_item"),
                            )
                        }
                    }
                }
            }
        }

        // Mode switcher (Edit / Split / Preview on tablet; Edit / Preview on compact)
        val modes = if (isTabletLayout) {
            listOf(EditorViewMode.EDIT, EditorViewMode.SPLIT, EditorViewMode.PREVIEW)
        } else {
            listOf(EditorViewMode.EDIT, EditorViewMode.PREVIEW)
        }
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            modes.forEachIndexed { idx, mode ->
                SegmentedButton(
                    selected = effectiveMode == mode,
                    onClick = { onViewModeChange(mode) },
                    shape = SegmentedButtonDefaults.itemShape(idx, modes.size),
                    modifier = Modifier.testTag("editor_mode_${mode.name.lowercase()}"),
                ) {
                    Text(mode.label, maxLines = 1)
                }
            }
        }

        // External conflict warning banner
        AnimatedVisibility(visible = state.externalConflictDetected, enter = fadeIn(), exit = fadeOut()) {
            Surface(
                color = paper.accentContainer,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, paper.accent),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Filled.Warning, contentDescription = null, tint = paper.accent)
                    Text(
                        text = "Modified outside Text Editor.",
                        style = TextStyle(fontFamily = PlusJakartaSansFontFamily, fontSize = 13.sp, color = paper.onAccentContainer),
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onReloadFromDisk) { Text("Reload") }
                    Button(onClick = onForceOverwrite) { Text("Overwrite") }
                }
            }
        }

        // Collapsible Find & Replace bar
        AnimatedVisibility(visible = state.findReplace.isOpen, enter = fadeIn(), exit = fadeOut()) {
            FindReplaceBar(
                state = state.findReplace,
                isReadOnly = document.isReadOnly,
                onQueryChange = onFindQueryChange,
                onReplacementChange = onReplaceChange,
                onToggleCase = onToggleCase,
                onNext = onFindNext,
                onPrevious = onFindPrev,
                onReplaceOne = onReplaceOne,
                onReplaceAll = onReplaceAll,
                onClose = onToggleFind,
            )
        }

        // Main Editor / Preview area
        if (state.isLoading) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = paper.accent)
            }
        } else {
            when (effectiveMode) {
                EditorViewMode.EDIT -> {
                    EditorialMonospaceEditorSheet(
                        state = state,
                        document = document,
                        onValueChange = onValueChange,
                        modifier = Modifier.weight(1f),
                    )
                }
                EditorViewMode.PREVIEW -> {
                    MarkdownPreviewPane(
                        format = document.format,
                        rawText = state.editorValue.text,
                        blocks = state.parsedBlocks,
                        fontSizeSp = state.editorFontSizeSp,
                        modifier = Modifier.weight(1f),
                    )
                }
                EditorViewMode.SPLIT -> {
                    Row(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        EditorialMonospaceEditorSheet(
                            state = state,
                            document = document,
                            onValueChange = onValueChange,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                        MarkdownPreviewPane(
                            format = document.format,
                            rawText = state.editorValue.text,
                            blocks = state.parsedBlocks,
                            fontSizeSp = state.editorFontSizeSp,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                    }
                }
            }
        }

        // Markdown format toolbar (shown when editing Markdown)
        AnimatedVisibility(
            visible = effectiveMode != EditorViewMode.PREVIEW && document.format == TextDocumentFormat.MARKDOWN && !document.isReadOnly,
        ) {
            MarkdownFormatBar(
                enabled = !document.isReadOnly,
                onAction = onFormatAction,
            )
        }

        // Live document statistics strip
        EditorStatusStrip(
            document = document,
            stats = state.stats,
            isDirty = state.isDirty,
            isSaving = state.isSaving,
            onToggleLineEnding = onToggleLineEnding,
        )
    }
}

@Composable
private fun EditorialMonospaceEditorSheet(
    state: TextEditorUiState,
    document: ActiveTextDocument,
    onValueChange: (TextFieldValue) -> Unit,
    modifier: Modifier = Modifier,
) {
    val paper = LocalEditorialPaperColors.current
    Surface(
        modifier = modifier.fillMaxSize(),
        color = paper.paperSheet,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, paper.ruleBorder),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 18.dp),
        ) {
            BasicTextField(
                value = state.editorValue,
                onValueChange = onValueChange,
                readOnly = document.isReadOnly,
                cursorBrush = SolidColor(paper.accent),
                textStyle = TextStyle(
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = state.editorFontSizeSp.sp,
                    lineHeight = (state.editorFontSizeSp * 1.58f).sp,
                    color = paper.ink,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("text_editor_canvas_input"),
                decorationBox = { innerTextField ->
                    if (state.editorValue.text.isEmpty()) {
                        Text(
                            text = if (document.format == TextDocumentFormat.MARKDOWN) {
                                "# Start writing your note...\nUse the format bar below for headings, lists, and code blocks."
                            } else {
                                "Start typing plain text..."
                            },
                            style = TextStyle(
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = state.editorFontSizeSp.sp,
                                lineHeight = (state.editorFontSizeSp * 1.58f).sp,
                                color = paper.inkMuted.copy(alpha = 0.65f),
                            ),
                        )
                    }
                    innerTextField()
                },
            )
        }
    }
}
