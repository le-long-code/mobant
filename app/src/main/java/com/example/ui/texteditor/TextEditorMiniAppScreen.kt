package com.example.ui.texteditor

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Create
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.designsystem.MobantBreakpoints
import com.example.data.text.ActiveTextDocument
import com.example.data.text.TextDocumentFormat
import com.example.data.text.TextDocumentSourceType
import com.example.data.text.TextLibraryItem
import com.example.ui.theme.PlusJakartaSansFontFamily
import com.example.ui.theme.SpaceGroteskFontFamily
import com.example.ui.viewmodel.MobantViewModel

@Composable
fun TextEditorMiniAppScreen(
    viewModel: MobantViewModel,
    isDarkTheme: Boolean,
    modifier: Modifier = Modifier,
) {
    val controller = viewModel.textEditorController
    val state by controller.stateFlow.collectAsStateWithLifecycle()
    val mcpState by viewModel.mcpServersController.state.collectAsStateWithLifecycle()
    val paperColors = remember(isDarkTheme) { editorialPaperColorsFor(isDarkTheme) }
    val context = LocalContext.current

    var showNewDialog by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var itemPendingDelete by remember { mutableStateOf<TextLibraryItem?>(null) }

    val openSafDocLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            controller.openSafDocument(uri, persistPermission = true, fromMiniApp = "Device Storage")
        }
    }

    val createSafMarkdownLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/markdown"),
    ) { uri ->
        if (uri != null) {
            controller.createAndSaveSafCopy(uri, label = "device storage")
        }
    }

    val createSafPlainLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri ->
        if (uri != null) {
            controller.createAndSaveSafCopy(uri, label = "device storage")
        }
    }

    val launchCreateSaf: (String, TextDocumentFormat) -> Unit = { name, format ->
        if (format == TextDocumentFormat.MARKDOWN) {
            createSafMarkdownLauncher.launch(name)
        } else {
            createSafPlainLauncher.launch(name)
        }
    }

    val launchOpenSaf = {
        openSafDocLauncher.launch(arrayOf("text/markdown", "text/x-markdown", "text/plain", "text/*"))
    }

    val renderWorkspace: @Composable (ActiveTextDocument, Boolean) -> Unit = { doc, isTablet ->
        EditorWorkspacePane(
            state = state,
            document = doc,
            isTabletLayout = isTablet,
            onToggleLibrary = if (isTablet) controller::toggleLibraryVisibilityOnTablet else ({}),
            onBack = controller::requestCloseDocument,
            onSave = { controller.saveCurrentDocument() },
            onForceOverwrite = { controller.saveCurrentDocument(forceOverwrite = true) },
            onReloadFromDisk = controller::reloadFromDisk,
            onUndo = controller::undo,
            onRedo = controller::redo,
            onViewModeChange = controller::setViewMode,
            onValueChange = controller::onEditorValueChange,
            onFormatAction = controller::applyFormat,
            onToggleFind = { controller.toggleFindReplace(!state.findReplace.isOpen) },
            onFindQueryChange = controller::updateFindQuery,
            onReplaceChange = controller::updateReplaceText,
            onToggleCase = controller::toggleFindCaseSensitive,
            onFindNext = controller::jumpToNextMatch,
            onFindPrev = controller::jumpToPreviousMatch,
            onReplaceOne = controller::replaceActiveMatch,
            onReplaceAll = controller::replaceAllMatches,
            onToggleLineEnding = controller::toggleLineEnding,
            showOverflowMenu = showOverflowMenu,
            onSetOverflowMenu = { showOverflowMenu = it },
            onTogglePin = controller::toggleActivePinned,
            onToggleFormat = controller::toggleDocumentFormat,
            onFontDelta = controller::adjustFontSize,
            onRename = { showRenameDialog = true },
            onRevert = controller::revertToSaved,
            onSaveCopySaf = { launchCreateSaf(doc.displayName, doc.format) },
            onShare = {
                val shareUri = controller.getShareUriForActive()
                if (shareUri != null) {
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = doc.format.mimeType
                        putExtra(Intent.EXTRA_STREAM, shareUri)
                        putExtra(Intent.EXTRA_TEXT, state.editorValue.text)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(Intent.createChooser(intent, "Share ${doc.displayName}"))
                }
            },
            onSendToMcp = {
                viewModel.handoffSendTextToMcp(
                    displayName = doc.displayName,
                    content = state.editorValue.text,
                    mimeType = doc.format.mimeType,
                    fromMiniApp = "Text Studio",
                )
            },
            onEmailViaMcp = if (mcpState.servers.isNotEmpty()) {
                {
                    viewModel.handoffComposeMcpEmail(
                        subject = doc.displayName,
                        body = state.editorValue.text,
                        fromMiniApp = "Text Studio",
                    )
                }
            } else {
                null
            },
        )
    }

    CompositionLocalProvider(
        LocalEditorialPaperColors provides paperColors,
        LocalTextSelectionColors provides TextSelectionColors(
            handleColor = paperColors.accent,
            backgroundColor = paperColors.selectionTint,
        ),
    ) {
        BoxWithConstraints(
            modifier = modifier
                .fillMaxSize()
                .background(paperColors.canvas)
                .imePadding()
                .testTag("text_editor_screen"),
        ) {
            val isTabletLayout = MobantBreakpoints.isSplitPane(maxWidth)

            // Handle system Back inside Text Editor compact mode before leaving the mini-app
            if (!isTabletLayout && state.activeDocument != null) {
                BackHandler {
                    controller.requestCloseDocument()
                }
            }

            if (isTabletLayout) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (state.isLibraryVisibleOnTablet) {
                        TextLibraryPane(
                            state = state,
                            onFilterSelected = controller::setLibraryFilter,
                            onSearchChange = controller::setLibrarySearchQuery,
                            onItemSelected = controller::requestOpenItem,
                            onTogglePin = controller::togglePinned,
                            onDeleteItem = { itemPendingDelete = it },
                            onNewDocument = { controller.requestNewDocumentDialog { showNewDialog = true } },
                            onOpenDeviceFile = { controller.requestOpenSafPicker(launchOpenSaf) },
                            modifier = Modifier.width(290.dp),
                        )
                    }

                    Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                        val doc = state.activeDocument
                        if (doc == null) {
                            EditorialEmptyWorkspace(
                                onNewDocument = { showNewDialog = true },
                                onOpenDeviceFile = launchOpenSaf,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            renderWorkspace(doc, true)
                        }
                    }
                }
            } else {
                // Compact single-pane layout
                val doc = state.activeDocument
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(12.dp),
                ) {
                    if (doc == null) {
                        TextLibraryPane(
                            state = state,
                            onFilterSelected = controller::setLibraryFilter,
                            onSearchChange = controller::setLibrarySearchQuery,
                            onItemSelected = controller::requestOpenItem,
                            onTogglePin = controller::togglePinned,
                            onDeleteItem = { itemPendingDelete = it },
                            onNewDocument = { controller.requestNewDocumentDialog { showNewDialog = true } },
                            onOpenDeviceFile = { controller.requestOpenSafPicker(launchOpenSaf) },
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        renderWorkspace(doc, false)
                    }
                }
            }
        }
    }

    if (showNewDialog) {
        NewTextDocumentDialog(
            folders = state.availableWorkspaceFolders,
            onConfirm = { folder, fileName, format ->
                showNewDialog = false
                controller.createNewWorkspaceDocument(folder, fileName, format)
            },
            onCreateOnDevice = { suggestedName, format ->
                showNewDialog = false
                launchCreateSaf(suggestedName, format)
            },
            onDismiss = { showNewDialog = false },
        )
    }

    if (showRenameDialog && state.activeDocument != null) {
        RenameDocumentDialog(
            currentName = state.activeDocument!!.displayName,
            onConfirm = { newName ->
                showRenameDialog = false
                controller.renameActiveDocument(newName)
            },
            onDismiss = { showRenameDialog = false },
        )
    }

    if (state.pendingDiscardAction != null && state.activeDocument != null) {
        UnsavedChangesDialog(
            documentName = state.activeDocument!!.displayName,
            onSave = {
                controller.saveAndContinuePending(
                    onAfterOpenNewDialog = { showNewDialog = true },
                    onAfterOpenSafPicker = launchOpenSaf,
                )
            },
            onDiscard = {
                controller.confirmDiscardAndContinue(
                    onAfterOpenNewDialog = { showNewDialog = true },
                    onAfterOpenSafPicker = launchOpenSaf,
                )
            },
            onCancel = controller::dismissPendingDiscard,
        )
    }

    itemPendingDelete?.let { item ->
        val isSaf = item.sourceType == TextDocumentSourceType.SAF
        AlertDialog(
            onDismissRequest = { itemPendingDelete = null },
            title = { Text(if (isSaf) "Remove from library?" else "Delete ${item.displayName}?") },
            text = {
                Text(
                    if (isSaf) {
                        "This removes the shortcut from Text Studio without deleting the file on your device."
                    } else {
                        "This permanently deletes the file from your local MOBANT Workspace."
                    },
                )
            },
            confirmButton = {
                Button(onClick = {
                    itemPendingDelete = null
                    controller.deleteLibraryItem(item)
                }) {
                    Text(if (isSaf) "Remove" else "Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { itemPendingDelete = null }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun EditorialEmptyWorkspace(
    onNewDocument: () -> Unit,
    onOpenDeviceFile: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val paper = LocalEditorialPaperColors.current
    Surface(
        modifier = modifier,
        color = paper.paperSheet,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, paper.ruleBorder),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Surface(
                shape = CircleShape,
                color = paper.accentContainer,
                modifier = Modifier.size(64.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Filled.Create,
                        contentDescription = null,
                        tint = paper.accent,
                        modifier = Modifier.size(30.dp),
                    )
                }
            }
            Spacer(Modifier.height(18.dp))
            Text(
                text = "Warm Paper. Crisp Monospace.",
                style = TextStyle(
                    fontFamily = SpaceGroteskFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 24.sp,
                    color = paper.ink,
                ),
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Manage Markdown notes and plain text files across your MOBANT Workspace and device storage with live preview, find & replace, and crash-safe drafts.",
                style = TextStyle(
                    fontFamily = PlusJakartaSansFontFamily,
                    fontSize = 14.sp,
                    lineHeight = 22.sp,
                    color = paper.inkMuted,
                ),
            )
            Spacer(Modifier.height(22.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(
                    onClick = onNewDocument,
                    modifier = Modifier.testTag("empty_new_text_button"),
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("New Markdown Note")
                }
                OutlinedButton(
                    onClick = onOpenDeviceFile,
                    modifier = Modifier.testTag("empty_open_saf_button"),
                ) {
                    Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Open Device File")
                }
            }
        }
    }
}
