package com.example.ui.texteditor

import android.text.format.Formatter
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.FindReplace
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.text.ActiveTextDocument
import com.example.data.text.TextDocumentFormat
import com.example.data.text.TextDocumentSourceType
import com.example.data.text.TextLibraryItem
import com.example.data.text.TextStats
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.PlusJakartaSansFontFamily
import com.example.ui.theme.SpaceGroteskFontFamily

@Composable
fun TextLibraryPane(
    state: TextEditorUiState,
    onFilterSelected: (TextLibraryFilter) -> Unit,
    onSearchChange: (String) -> Unit,
    onItemSelected: (TextLibraryItem) -> Unit,
    onTogglePin: (TextLibraryItem) -> Unit,
    onDeleteItem: (TextLibraryItem) -> Unit,
    onNewDocument: () -> Unit,
    onOpenDeviceFile: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val paper = LocalEditorialPaperColors.current
    val context = LocalContext.current

    val filtered = remember(state.libraryItems, state.libraryFilter, state.librarySearchQuery) {
        state.libraryItems.filter { item ->
            val matchesFilter = when (state.libraryFilter) {
                TextLibraryFilter.ALL -> true
                TextLibraryFilter.MARKDOWN -> item.format == TextDocumentFormat.MARKDOWN
                TextLibraryFilter.PLAIN_TEXT -> item.format == TextDocumentFormat.PLAIN_TEXT
                TextLibraryFilter.PINNED -> item.isPinned
                TextLibraryFilter.DEVICE -> item.sourceType == TextDocumentSourceType.SAF
            }
            val q = state.librarySearchQuery.trim()
            val matchesSearch = q.isEmpty() ||
                item.displayName.contains(q, ignoreCase = true) ||
                item.folderLabel.contains(q, ignoreCase = true)
            matchesFilter && matchesSearch
        }
    }

    Surface(
        modifier = modifier.fillMaxHeight(),
        color = paper.paperSheet,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, paper.ruleBorder),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column {
                    Text(
                        text = "Text Studio",
                        style = TextStyle(
                            fontFamily = SpaceGroteskFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 20.sp,
                            color = paper.ink,
                        ),
                    )
                    Text(
                        text = "${state.libraryItems.size} documents",
                        style = TextStyle(
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 11.sp,
                            color = paper.inkMuted,
                        ),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = onNewDocument,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("text_library_new_button"),
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("New", maxLines = 1)
                }
                OutlinedButton(
                    onClick = onOpenDeviceFile,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("text_library_open_saf_button"),
                ) {
                    Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Device", maxLines = 1)
                }
            }

            OutlinedTextField(
                value = state.librarySearchQuery,
                onValueChange = onSearchChange,
                placeholder = { Text("Search .md or .txt...") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = {
                    if (state.librarySearchQuery.isNotEmpty()) {
                        IconButton(onClick = { onSearchChange("") }) {
                            Icon(Icons.Filled.Close, contentDescription = "Clear search")
                        }
                    }
                },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("text_library_search_input"),
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                TextLibraryFilter.entries.forEach { filter ->
                    FilterChip(
                        selected = state.libraryFilter == filter,
                        onClick = { onFilterSelected(filter) },
                        label = { Text(filter.label, maxLines = 1) },
                        modifier = Modifier.testTag("text_filter_${filter.name.lowercase()}"),
                    )
                }
            }

            HorizontalDivider(color = paper.ruleBorder)

            if (filtered.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(16.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(
                        imageVector = Icons.Filled.Description,
                        contentDescription = null,
                        tint = paper.inkMuted,
                        modifier = Modifier.size(36.dp),
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = if (state.libraryItems.isEmpty()) {
                            "No text files yet"
                        } else {
                            "No matching documents"
                        },
                        style = TextStyle(
                            fontFamily = SpaceGroteskFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 16.sp,
                            color = paper.ink,
                        ),
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Create a Markdown note in Workspace or open a file from device storage.",
                        style = TextStyle(
                            fontFamily = PlusJakartaSansFontFamily,
                            fontSize = 13.sp,
                            color = paper.inkMuted,
                        ),
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 12.dp),
                ) {
                    items(filtered, key = { it.sourceKey }) { item ->
                        val isSelected = state.activeDocument?.sourceKey == item.sourceKey
                        LibraryItemRow(
                            item = item,
                            isSelected = isSelected,
                            sizeLabel = Formatter.formatShortFileSize(context, item.sizeBytes),
                            paper = paper,
                            onClick = { onItemSelected(item) },
                            onTogglePin = { onTogglePin(item) },
                            onDelete = { onDeleteItem(item) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LibraryItemRow(
    item: TextLibraryItem,
    isSelected: Boolean,
    sizeLabel: String,
    paper: EditorialPaperColors,
    onClick: () -> Unit,
    onTogglePin: () -> Unit,
    onDelete: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (isSelected) paper.accentContainer else paper.canvas,
        border = BorderStroke(
            width = if (isSelected) 1.5.dp else 1.dp,
            color = if (isSelected) paper.accent else paper.ruleBorder,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("text_library_item_${item.displayName.lowercase().replace('.', '_')}"),
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = item.displayName,
                        style = TextStyle(
                            fontFamily = PlusJakartaSansFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp,
                            color = paper.ink,
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (item.hasDraft) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(paper.warningAmber),
                        )
                    }
                    if (item.isReadOnly) {
                        Icon(
                            Icons.Filled.Lock,
                            contentDescription = "Read-only",
                            tint = paper.inkMuted,
                            modifier = Modifier.size(13.dp),
                        )
                    }
                }
                Text(
                    text = "${item.format.defaultExtension.uppercase()} • ${item.folderLabel} • $sizeLabel",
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
                onClick = onTogglePin,
                modifier = Modifier.testTag("text_pin_${item.displayName.lowercase().replace('.', '_')}"),
            ) {
                Icon(
                    imageVector = if (item.isPinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                    contentDescription = if (item.isPinned) "Unpin document" else "Pin document",
                    tint = if (item.isPinned) paper.accent else paper.inkMuted,
                    modifier = Modifier.size(18.dp),
                )
            }
            IconButton(
                onClick = onDelete,
                modifier = Modifier.testTag("text_delete_${item.displayName.lowercase().replace('.', '_')}"),
            ) {
                Icon(
                    imageVector = Icons.Filled.Delete,
                    contentDescription = if (item.sourceType == TextDocumentSourceType.SAF) "Remove from library" else "Delete document",
                    tint = paper.inkMuted,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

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

@Composable
fun NewTextDocumentDialog(
    folders: List<String>,
    onConfirm: (folder: String, fileName: String, format: TextDocumentFormat) -> Unit,
    onCreateOnDevice: (suggestedName: String, format: TextDocumentFormat) -> Unit,
    onDismiss: () -> Unit,
) {
    var format by remember { mutableStateOf(TextDocumentFormat.MARKDOWN) }
    var fileName by remember { mutableStateOf("field_note") }
    var selectedFolder by remember { mutableStateOf(folders.firstOrNull { it == "notes" } ?: folders.firstOrNull() ?: "notes") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New Text Document") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    TextDocumentFormat.entries.forEachIndexed { idx, fmt ->
                        SegmentedButton(
                            selected = format == fmt,
                            onClick = { format = fmt },
                            shape = SegmentedButtonDefaults.itemShape(idx, TextDocumentFormat.entries.size),
                        ) {
                            Text("${fmt.label} (.${fmt.defaultExtension})", maxLines = 1)
                        }
                    }
                }
                OutlinedTextField(
                    value = fileName,
                    onValueChange = { fileName = it },
                    singleLine = true,
                    label = { Text("File name") },
                    supportingText = {
                        Text("Saved as ${TextDocumentTools.normalizeFileName(fileName, format)}")
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("new_text_filename_input"),
                )
                Text("Workspace folder", style = MaterialTheme.typography.labelMedium)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    folders.forEach { folder ->
                        FilterChip(
                            selected = selectedFolder == folder,
                            onClick = { selectedFolder = folder },
                            label = { Text("/$folder") },
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val normalized = TextDocumentTools.normalizeFileName(fileName, format)
                    onConfirm(selectedFolder, normalized, format)
                },
                enabled = fileName.isNotBlank(),
                modifier = Modifier.testTag("confirm_new_text_workspace_button"),
            ) {
                Text("Create in /$selectedFolder")
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(
                    onClick = {
                        val normalized = TextDocumentTools.normalizeFileName(fileName, format)
                        onCreateOnDevice(normalized, format)
                    },
                    modifier = Modifier.testTag("confirm_new_text_saf_button"),
                ) {
                    Text("Save on Device…")
                }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}

@Composable
fun UnsavedChangesDialog(
    documentName: String,
    onSave: () -> Unit,
    onDiscard: () -> Unit,
    onCancel: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Unsaved changes") },
        text = { Text("Save your changes to $documentName before leaving?") },
        confirmButton = {
            Button(onClick = onSave, modifier = Modifier.testTag("unsaved_save_button")) {
                Text("Save")
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onDiscard, modifier = Modifier.testTag("unsaved_discard_button")) {
                    Text("Discard")
                }
                TextButton(onClick = onCancel) {
                    Text("Keep Editing")
                }
            }
        },
    )
}

@Composable
fun RenameDocumentDialog(
    currentName: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember(currentName) { mutableStateOf(currentName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rename Document") },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                singleLine = true,
                label = { Text("New filename") },
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(name) },
                enabled = name.isNotBlank() && name != currentName,
            ) {
                Text("Rename")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}
