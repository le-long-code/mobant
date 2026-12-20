package com.example.ui.pdfeditor

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.designsystem.MobantBreakpoints
import com.example.core.designsystem.MobantSpacing
import com.example.core.designsystem.components.StudioTopBar
import com.example.core.designsystem.components.ZeroStateLauncherCard
import com.example.core.profile.EffectiveProfileFeatures
import com.example.data.local.PdfEditRecipeEntity
import com.example.data.local.WorkspaceArtifactEntity
import com.example.ui.theme.StatusWarning
import com.example.ui.viewmodel.MobantUiState
import com.example.ui.viewmodel.MobantViewModel

@Composable
fun PdfEditorMiniAppScreen(
    uiState: MobantUiState,
    viewModel: MobantViewModel,
    modifier: Modifier = Modifier,
) {
    val controller = viewModel.pdfEditorController
    val state by controller.stateFlow.collectAsStateWithLifecycle()
    val debugFrames by controller.activeDebugFrames.collectAsStateWithLifecycle()
    val features = uiState.profile.features

    val openSafPdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) controller.openSafUri(uri)
    }

    val mergeSafPdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) controller.mergePdfFromSaf(uri)
    }

    val diffSafPdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) controller.diffWithSafPdf(uri)
    }

    val exportSafLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf"),
    ) { uri ->
        if (uri != null) controller.exportCopy(externalSafDestination = uri)
    }

    if (state.draft != null) {
        BackHandler { controller.requestCloseDocument() }
    }

    Column(modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        val draft = state.draft
        if (draft == null) {
            PdfZeroStateLauncher(
                workspacePdfs = state.workspacePdfArtifacts,
                savedRecipes = state.savedRecipes,
                isLoading = state.isLoading,
                statusText = state.statusText,
                errorMessage = state.errorMessage,
                onDismissError = controller::clearError,
                onOpenSaf = { openSafPdfLauncher.launch(arrayOf("application/pdf")) },
                onOpenWorkspacePdf = { art, mode ->
                    controller.openWorkspaceArtifact(art, fromMiniApp = "PDF Studio", initialMode = mode)
                },
                onResumeDraft = controller::resumeSavedRecipe,
                onDeleteDraft = controller::deleteSavedRecipe,
            )
            return@Column
        }

        val subtitle = "${draft.pages.size} pages" +
            (if (state.isDirty) " · Unsaved draft" else "") +
            (if (draft.sources.any { it.hasManifest }) " · MOBANT Repo" else "")
        StudioTopBar(
            title = draft.displayName,
            subtitle = subtitle,
            tonalElevation = 3.dp,
            progress = state.exportProgress,
            isIndeterminateProgress = state.isLoading && state.exportProgress == null,
            showBottomDivider = false,
            leading = {
                IconButton(
                    onClick = controller::requestCloseDocument,
                    modifier = Modifier.testTag("pdf_close_doc"),
                ) {
                    Icon(Icons.Filled.Close, contentDescription = "Close PDF")
                }
            },
            actions = {
                if (state.workspaceMode == PdfWorkspaceMode.EDIT) {
                    IconButton(onClick = controller::undo, enabled = state.canUndo, modifier = Modifier.testTag("pdf_undo")) {
                        Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "Undo")
                    }
                    IconButton(onClick = controller::redo, enabled = state.canRedo, modifier = Modifier.testTag("pdf_redo")) {
                        Icon(Icons.AutoMirrored.Filled.Redo, contentDescription = "Redo")
                    }
                }
            },
            bottomContent = {
                val visibleModes = remember(features.pdfInspectorAndXray) {
                    if (features.pdfInspectorAndXray) PdfWorkspaceMode.entries else listOf(PdfWorkspaceMode.EDIT)
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(MobantSpacing.sm),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = MobantSpacing.md, vertical = MobantSpacing.xs),
                ) {
                    visibleModes.forEach { mode ->
                        FilterChip(
                            selected = state.workspaceMode == mode,
                            onClick = { controller.setWorkspaceMode(mode) },
                            label = { Text(mode.label, maxLines = 1) },
                            modifier = Modifier.testTag("pdf_mode_${mode.name.lowercase()}"),
                        )
                    }
                }
            },
        )

        // Manifest Preservation Warning Banner
        if (draft.sources.any { it.hasManifest } && !state.manifestWarningDismissed && state.workspaceMode == PdfWorkspaceMode.EDIT) {
            Surface(
                color = StatusWarning.copy(alpha = 0.16f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Icon(Icons.Filled.Warning, contentDescription = null, tint = StatusWarning, modifier = Modifier.size(18.dp))
                    Text(
                        text = "Contains embedded MOBANT tutorial manifest. Exporting a copy strips embedded repo payload. Open Format Lab to inspect first.",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { controller.setWorkspaceMode(PdfWorkspaceMode.FORMAT_LAB) }) {
                        Text("Lab")
                    }
                    TextButton(onClick = controller::dismissManifestWarning) {
                        Text("OK")
                    }
                }
            }
        }

        state.errorMessage?.let { err ->
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text(err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.weight(1f))
                    TextButton(onClick = controller::clearError) { Text("Dismiss") }
                }
            }
        }

        HorizontalDivider()

        // Adaptive Content Area
        BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxWidth()) {
            val isWide = MobantBreakpoints.isSplitPane(maxWidth)
            val isMedium = maxWidth >= MobantBreakpoints.CompactMax && !isWide

            when (state.workspaceMode) {
                PdfWorkspaceMode.EDIT -> {
                    if (isWide) {
                        Row(modifier = Modifier.fillMaxSize()) {
                            PdfPageOrganizerRail(
                                draft = draft,
                                selectedIndex = state.selectedPageIndex,
                                multiSelectedUids = state.multiSelectedPageUids,
                                renderPool = controller.renderPool,
                                horizontal = false,
                                onSelectPage = controller::selectPage,
                                onToggleMultiSelect = controller::toggleMultiSelectPage,
                                onMovePage = controller::movePage,
                                modifier = Modifier.width(176.dp).fillMaxHeight(),
                            )
                            HorizontalDivider(modifier = Modifier.width(1.dp).fillMaxHeight())
                            PdfEditCanvasPane(
                                state = state,
                                renderPool = controller.renderPool,
                                onAddAnnotation = controller::addAnnotationToSelectedPage,
                                onAddRedaction = controller::addRedactionToSelectedPage,
                                onZoomChange = controller::setZoomScale,
                                modifier = Modifier.weight(1f).fillMaxHeight().padding(8.dp),
                            )
                            HorizontalDivider(modifier = Modifier.width(1.dp).fillMaxHeight())
                            PdfEditToolPanel(
                                state = state,
                                features = features,
                                controller = controller,
                                onMergeSafClick = { mergeSafPdfLauncher.launch(arrayOf("application/pdf")) },
                                onExportSafClick = {
                                    exportSafLauncher.launch(state.exportOptions.outputName.ifBlank { "edited.pdf" })
                                },
                                modifier = Modifier.width(300.dp).fillMaxHeight(),
                            )
                        }
                    } else {
                        Column(modifier = Modifier.fillMaxSize()) {
                            PdfPageOrganizerRail(
                                draft = draft,
                                selectedIndex = state.selectedPageIndex,
                                multiSelectedUids = state.multiSelectedPageUids,
                                renderPool = controller.renderPool,
                                horizontal = true,
                                onSelectPage = controller::selectPage,
                                onToggleMultiSelect = controller::toggleMultiSelectPage,
                                onMovePage = controller::movePage,
                            )
                            PdfEditCanvasPane(
                                state = state,
                                renderPool = controller.renderPool,
                                onAddAnnotation = controller::addAnnotationToSelectedPage,
                                onAddRedaction = controller::addRedactionToSelectedPage,
                                onZoomChange = controller::setZoomScale,
                                modifier = Modifier.weight(if (isMedium) 1.2f else 1f).fillMaxWidth().padding(horizontal = 8.dp),
                            )
                            HorizontalDivider()
                            PdfEditToolPanel(
                                state = state,
                                features = features,
                                controller = controller,
                                onMergeSafClick = { mergeSafPdfLauncher.launch(arrayOf("application/pdf")) },
                                onExportSafClick = {
                                    exportSafLauncher.launch(state.exportOptions.outputName.ifBlank { "edited.pdf" })
                                },
                                modifier = Modifier.weight(0.95f).fillMaxWidth(),
                            )
                        }
                    }
                }

                PdfWorkspaceMode.INSPECT -> {
                    PdfInspectPane(
                        state = state,
                        features = features,
                        controller = controller,
                        onPickDiffSafClick = { diffSafPdfLauncher.launch(arrayOf("application/pdf")) },
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                PdfWorkspaceMode.FORMAT_LAB -> {
                    PdfFormatLabPane(
                        state = state,
                        debugFrames = debugFrames,
                        features = features,
                        controller = controller,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
    }

    if (state.ocrCandidates.isNotEmpty()) {
        OcrPiiCandidatesDialog(
            candidates = state.ocrCandidates,
            onToggle = controller::toggleOcrCandidate,
            onApply = controller::applySelectedOcrRedactions,
            onDismiss = controller::dismissOcrCandidates,
        )
    }

    if (state.showDiscardDialog) {
        AlertDialog(
            onDismissRequest = controller::dismissDiscardDialog,
            title = { Text("Close PDF?") },
            text = { Text("Your draft changes are auto-saved locally. Close this document anyway?") },
            confirmButton = {
                Button(onClick = controller::closeDocument) { Text("Close") }
            },
            dismissButton = {
                TextButton(onClick = controller::dismissDiscardDialog) { Text("Stay") }
            },
        )
    }
}

@Composable
private fun PdfZeroStateLauncher(
    workspacePdfs: List<WorkspaceArtifactEntity>,
    savedRecipes: List<PdfEditRecipeEntity>,
    isLoading: Boolean,
    statusText: String,
    errorMessage: String?,
    onDismissError: () -> Unit,
    onOpenSaf: () -> Unit,
    onOpenWorkspacePdf: (WorkspaceArtifactEntity, PdfWorkspaceMode) -> Unit,
    onResumeDraft: (PdfEditRecipeEntity) -> Unit,
    onDeleteDraft: (String) -> Unit,
) {
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item {
            ZeroStateLauncherCard(
                icon = Icons.Filled.PictureAsPdf,
                title = "PDF Studio & Format Lab",
                description = "Organize, annotate, destructively redact, inspect COS internals, and audit MOBANT tutorial PDFs offline.",
                primaryActionLabel = "Open PDF from Tablet (SAF)",
                primaryActionIcon = Icons.Filled.FolderOpen,
                onPrimaryAction = onOpenSaf,
                primaryActionTestTag = "pdf_open_saf_button",
                isLoading = isLoading,
                loadingLabel = statusText.ifBlank { "Opening PDF…" },
                errorContent = errorMessage?.let { err ->
                    {
                        Surface(color = MaterialTheme.colorScheme.errorContainer, shape = MaterialTheme.shapes.small) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth().padding(10.dp),
                            ) {
                                Text(err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.weight(1f))
                                TextButton(onClick = onDismissError) { Text("OK") }
                            }
                        }
                    }
                },
            )
        }

        if (savedRecipes.isNotEmpty()) {
            item {
                Text("Recent Drafts (${savedRecipes.size})", style = MaterialTheme.typography.titleSmall)
            }
            items(savedRecipes, key = { it.sourceKey }) { recipe ->
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    tonalElevation = 1.dp,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth().clickable { onResumeDraft(recipe) },
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(12.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(recipe.displayName, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "${recipe.pageCount} pages" + if (recipe.hasEmbeddedManifest) " · MOBANT Repo" else "",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        IconButton(onClick = { onDeleteDraft(recipe.sourceKey) }) {
                            Icon(Icons.Filled.Delete, contentDescription = "Delete saved draft")
                        }
                    }
                }
            }
        }

        item {
            Text("Workspace PDFs (${workspacePdfs.size})", style = MaterialTheme.typography.titleSmall)
        }

        if (workspacePdfs.isEmpty()) {
            item {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        "No PDFs in workspace yet. Export a tutorial deck or open a PDF from Tablet Storage above.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
        } else {
            items(workspacePdfs, key = { it.id }) { art ->
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    tonalElevation = 1.dp,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Filled.PictureAsPdf, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(art.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("/${art.folderName} · ${formatBytes(art.sizeBytes)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { onOpenWorkspacePdf(art, PdfWorkspaceMode.EDIT) },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("Edit")
                            }
                            OutlinedButton(
                                onClick = { onOpenWorkspacePdf(art, PdfWorkspaceMode.INSPECT) },
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Inspect")
                            }
                            OutlinedButton(
                                onClick = { onOpenWorkspacePdf(art, PdfWorkspaceMode.FORMAT_LAB) },
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Filled.Science, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Lab")
                            }
                        }
                    }
                }
            }
        }
    }
}
