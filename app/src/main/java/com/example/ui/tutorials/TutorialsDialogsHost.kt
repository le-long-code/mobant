package com.example.ui.tutorials

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.miniapp.ArtifactKind
import com.example.data.local.TutorialProjectEntity
import com.example.data.local.TutorialStepEntity
import com.example.data.local.WorkspaceArtifactEntity
import com.example.ui.viewmodel.MobantUiState
import com.example.ui.viewmodel.MobantViewModel

/**
 * Hosts all modal dialogs and capture/import sheets for [TutorialsMiniAppScreen]
 * so the main screen stays focused on layout and launcher orchestration.
 */
@Composable
internal fun TutorialsDialogsHost(
    context: Context,
    uiState: MobantUiState,
    viewModel: MobantViewModel,
    selectedProject: TutorialProjectEntity?,
    steps: List<TutorialStepEntity>,
    videoArtifacts: List<WorkspaceArtifactEntity>,
    showCreateDialog: Boolean,
    onDismissCreateDialog: () -> Unit,
    editingProject: TutorialProjectEntity?,
    onDismissEditingProject: () -> Unit,
    showWorkspacePicker: Boolean,
    onSetShowWorkspacePicker: (Boolean) -> Unit,
    showWorkspaceVideoPicker: Boolean,
    onSetShowWorkspaceVideoPicker: (Boolean) -> Unit,
    showInputSourcesDialog: Boolean,
    onDismissInputSourcesDialog: () -> Unit,
    showCameraStreamCapture: Boolean,
    onSetShowCameraStreamCapture: (Boolean) -> Unit,
    showTitleCardComposer: Boolean,
    onSetShowTitleCardComposer: (Boolean) -> Unit,
    pendingVideoExtractor: Pair<Uri, String>?,
    onSetPendingVideoExtractor: (Pair<Uri, String>?) -> Unit,
    showExportOptionsDialog: Boolean,
    onDismissExportOptionsDialog: () -> Unit,
    showTriageDialog: Boolean,
    onDismissTriageDialog: () -> Unit,
    showRepoDialog: Boolean,
    onSetShowRepoDialog: (Boolean) -> Unit,
    triggerLiveCaptureFlow: () -> Unit,
    launchScreenshotPicker: () -> Unit,
    launchVideoPicker: () -> Unit,
    launchPdfPicker: () -> Unit,
    launchSafPicker: () -> Unit,
) {
    val tutorialState = uiState.tutorials

    if (showCreateDialog) {
        TutorialProjectFormDialog(
            dialogTitle = "New Tutorial Project",
            confirmLabel = "Create",
            initialTitle = "",
            initialTargetApp = "",
            initialIntervalMs = TutorialProjectEntity.DEFAULT_CAPTURE_INTERVAL_MS,
            onDismiss = onDismissCreateDialog,
            onConfirm = { title, target, intervalMs ->
                viewModel.createTutorialProject(title, target, intervalMs)
                onDismissCreateDialog()
            },
        )
    }

    editingProject?.let { project ->
        TutorialProjectFormDialog(
            dialogTitle = "Edit Tutorial Details",
            confirmLabel = "Save",
            initialTitle = project.title,
            initialTargetApp = project.targetAppName,
            initialIntervalMs = project.captureIntervalMs,
            onDismiss = onDismissEditingProject,
            onConfirm = { title, target, intervalMs ->
                viewModel.updateTutorialProjectMeta(project, title, target, intervalMs)
                onDismissEditingProject()
            },
        )
    }

    if (showWorkspacePicker && selectedProject != null) {
        val photoArtifacts = remember(uiState.artifacts) {
            uiState.artifacts.filter {
                it.kind == ArtifactKind.PHOTO.name || it.mimeType.startsWith("image/")
            }
        }
        WorkspacePhotoPickerDialog(
            photos = photoArtifacts,
            onDismiss = { onSetShowWorkspacePicker(false) },
            onSelect = { artifact ->
                viewModel.addWorkspaceArtifactToTutorial(selectedProject.id, artifact)
                onSetShowWorkspacePicker(false)
            },
            onCaptureNew = {
                onSetShowWorkspacePicker(false)
                viewModel.handoffCapturePhotosForTutorials()
            },
        )
    }

    if (showInputSourcesDialog && selectedProject != null) {
        TutorialInputSourcesDialog(
            projectTitle = selectedProject.title,
            workspaceVideoCount = videoArtifacts.size,
            onDismiss = onDismissInputSourcesDialog,
            onSelectSource = { sourceType ->
                onDismissInputSourcesDialog()
                when (sourceType) {
                    TutorialInputSourceType.LIVE_SCREEN -> triggerLiveCaptureFlow()
                    TutorialInputSourceType.CAMERA_STREAM -> onSetShowCameraStreamCapture(true)
                    TutorialInputSourceType.PICK_VIDEO -> launchVideoPicker()
                    TutorialInputSourceType.WORKSPACE_VIDEO -> onSetShowWorkspaceVideoPicker(true)
                    TutorialInputSourceType.IMPORT_PHOTOS -> launchScreenshotPicker()
                    TutorialInputSourceType.WORKSPACE_PHOTO -> onSetShowWorkspacePicker(true)
                    TutorialInputSourceType.CLIPBOARD_IMAGE ->
                        viewModel.pasteClipboardImageIntoTutorial(context, selectedProject.id)
                    TutorialInputSourceType.SAF_DOCUMENTS -> launchSafPicker()
                    TutorialInputSourceType.IMPORT_PDF -> launchPdfPicker()
                    TutorialInputSourceType.TITLE_CARD -> onSetShowTitleCardComposer(true)
                }
            },
        )
    }

    if (showWorkspaceVideoPicker && selectedProject != null) {
        WorkspaceVideoPickerDialog(
            videos = videoArtifacts,
            onDismiss = { onSetShowWorkspaceVideoPicker(false) },
            onSelect = { artifact ->
                onSetShowWorkspaceVideoPicker(false)
                val file = viewModel.repository.storageEngine.resolveFile(artifact.relativePath)
                onSetPendingVideoExtractor(Uri.fromFile(file) to artifact.name)
            },
            onOpenCamera = {
                onSetShowWorkspaceVideoPicker(false)
                viewModel.handoffCapturePhotosForTutorials()
            },
        )
    }

    if (showCameraStreamCapture && selectedProject != null) {
        val streamSettings by viewModel.cameraStreamSettingsPreference.collectAsStateWithLifecycle()
        CameraTutorialCaptureDialog(
            projectTitle = selectedProject.title,
            initialIntervalMs = selectedProject.captureIntervalMs,
            initialSettings = streamSettings,
            onSettingsChange = viewModel::setCameraStreamSettings,
            onSaveFrame = { bitmap, note, outputFormat ->
                viewModel.saveCameraStreamFrameStep(selectedProject.id, bitmap, note, outputFormat) != null
            },
            onDone = { count ->
                onSetShowCameraStreamCapture(false)
                if (count > 0) {
                    viewModel.recordInputSourceHandoff(
                        sourceLabel = "Camera Stream",
                        actionLabel = "Captured $count video frame(s)",
                        artifactName = selectedProject.title,
                    )
                    viewModel.emitTutorialSnackbar("Added $count camera frame step(s)")
                }
            },
            onDismiss = { onSetShowCameraStreamCapture(false) },
        )
    }

    pendingVideoExtractor?.let { (videoUri, videoName) ->
        if (selectedProject != null) {
            VideoFrameExtractorDialog(
                videoUri = videoUri,
                videoName = videoName,
                projectTitle = selectedProject.title,
                onSaveFrame = { bitmap, tsMs, outputFormat ->
                    viewModel.saveVideoFrameStep(selectedProject.id, bitmap, tsMs, videoName, outputFormat) != null
                },
                onDone = { count ->
                    onSetPendingVideoExtractor(null)
                    if (count > 0) {
                        viewModel.recordInputSourceHandoff(
                            sourceLabel = "Video Extractor",
                            actionLabel = "Extracted $count frame(s)",
                            artifactName = videoName,
                        )
                        viewModel.emitTutorialSnackbar("Extracted $count frame step(s) from $videoName")
                    }
                },
                onDismiss = { onSetPendingVideoExtractor(null) },
                onEditFrame = { bmp, tsMs ->
                    onSetPendingVideoExtractor(null)
                    viewModel.handoffEditBitmapInEditor(bmp, "frame_${tsMs}", "Video Extractor")
                },
            )
        }
    }

    if (showTitleCardComposer && selectedProject != null) {
        TitleCardComposerDialog(
            onDismiss = { onSetShowTitleCardComposer(false) },
            onCreate = { headline, body, badgeLabel, style, outlineLevel, isDivider ->
                onSetShowTitleCardComposer(false)
                viewModel.addTitleCardToTutorial(
                    tutorialId = selectedProject.id,
                    headline = headline,
                    body = body,
                    badgeLabel = badgeLabel,
                    style = style,
                    outlineLevel = outlineLevel,
                    isDivider = isDivider,
                )
            },
        )
    }

    if (showExportOptionsDialog && selectedProject != null) {
        val includedCount = remember(steps) { steps.count { it.isIncluded } }
        TutorialExportOptionsDialog(
            projectTitle = selectedProject.title,
            slideCount = includedCount,
            totalStepCount = steps.size,
            steps = steps,
            filmstripLevelMin = tutorialState.levelFilterMin,
            filmstripLevelMax = tutorialState.levelFilterMax,
            initialOptions = tutorialState.exportOptions,
            onDismiss = onDismissExportOptionsDialog,
            onRunBenchmark = {
                viewModel.runTutorialPatchBenchmark(selectedProject)
            },
            onConfirmExport = { chosenOptions ->
                onDismissExportOptionsDialog()
                viewModel.exportTutorialSlideshow(selectedProject, chosenOptions)
            },
        )
    }

    if (tutorialState.isBenchmarkDialogOpen) {
        TutorialPatchBenchmarkDialog(
            isBenchmarking = tutorialState.isBenchmarking,
            progressText = tutorialState.benchmarkProgressText,
            report = tutorialState.benchmarkReport,
            onExportJson = { viewModel.exportPatchBenchmarkReport("json") },
            onExportCsv = { viewModel.exportPatchBenchmarkReport("csv") },
            onApplyWinner = { winner -> viewModel.applyBenchmarkWinnerEncoding(winner) },
            onDismiss = viewModel::closePatchBenchmarkDialog,
        )
    }

    tutorialState.exportResult?.let { result ->
        TutorialExportReadyDialog(
            result = result,
            pinnedFolders = uiState.pinnedFolders,
            getShareUri = viewModel.repository.storageEngine::getShareUri,
            onExportArtifactToUri = { artifact, uri -> viewModel.exportArtifactToUri(artifact, uri) },
            onCopyAllToSaf = { artifacts, folder ->
                artifacts.forEach { artifact ->
                    viewModel.exportArtifactToSafTree(artifact, folder)
                }
            },
            onOpenInFiles = { artifact ->
                viewModel.clearExportResult()
                viewModel.handoffOpenArtifactInFiles(artifact, fromMiniApp = "Tutorials")
            },
            onInspectPdfLab = { pdfArtifact ->
                viewModel.clearExportResult()
                viewModel.handoffInspectWorkspacePdf(pdfArtifact, fromMiniApp = "Tutorials", openFormatLab = true)
            },
            onSendArtifactToServer = { artifact ->
                viewModel.clearExportResult()
                viewModel.handoffSendArtifactToServer(artifact, fromMiniApp = "Tutorials")
            },
            onDismiss = viewModel::clearExportResult,
        )
    }

    if (showTriageDialog && selectedProject != null) {
        TutorialTriageDialog(
            projectTitle = selectedProject.title,
            steps = steps,
            report = tutorialState.triageReport,
            isRunningTriage = tutorialState.isRunningTriage,
            triageProgressText = tutorialState.triageProgressText,
            isIndexingOcr = tutorialState.isIndexingOcr,
            ocrProgressText = tutorialState.ocrProgressText,
            isDetectingSafeZones = tutorialState.isDetectingSafeZones,
            safeZoneProgressDone = tutorialState.safeZoneProgressDone,
            safeZoneProgressTotal = tutorialState.safeZoneProgressTotal,
            safeZoneProgressText = tutorialState.safeZoneProgressText,
            lastSafeZoneSummary = tutorialState.lastSafeZoneSummary,
            isCroppingBorders = tutorialState.isCroppingBorders,
            cropBordersProgressText = tutorialState.cropBordersProgressText,
            cutoutConfig = tutorialState.cutoutConfig,
            isDetectingCutouts = tutorialState.isDetectingCutouts,
            cutoutProgressDone = tutorialState.cutoutProgressDone,
            cutoutProgressTotal = tutorialState.cutoutProgressTotal,
            cutoutProgressText = tutorialState.cutoutProgressText,
            lastCutoutSummary = tutorialState.lastCutoutSummary,
            resolveFile = viewModel.tutorialRepository.storageEngine::resolveFile,
            onRunTriage = { viewModel.runTutorialTriage(selectedProject.id) },
            onIndexOcr = { viewModel.indexOcrForProject(selectedProject.id) },
            onDetectSafeZones = { overwriteAll, overwriteManual ->
                viewModel.detectSafeZonesForProject(
                    tutorialId = selectedProject.id,
                    overwriteExisting = overwriteAll,
                    overwriteManual = overwriteManual,
                )
            },
            onDetectCutouts = { overwriteExisting ->
                viewModel.detectCutoutsForProject(
                    tutorialId = selectedProject.id,
                    overwriteExisting = overwriteExisting,
                )
            },
            onCancelCutouts = viewModel::cancelCutoutBatch,
            onCropBorders = { viewModel.cropBordersForProject(selectedProject.id) },
            onCancelSafeZones = viewModel::cancelSafeZoneBatch,
            onExcludeSelected = { ids -> viewModel.excludeTutorialSteps(selectedProject.id, ids) },
            onRestoreAllExcluded = { viewModel.restoreAllExcludedSteps(selectedProject.id) },
            onPurgeExcluded = { viewModel.purgeExcludedSteps(selectedProject.id) },
            onApplyAutoFocus = { map -> viewModel.applyAutoFocusFromTriage(selectedProject.id, map) },
            onDismiss = {
                onDismissTriageDialog()
                viewModel.clearTutorialTriageReport()
                viewModel.clearSafeZoneSummary()
                viewModel.clearCutoutSummary()
            },
        )
    }

    if (showRepoDialog) {
        TutorialPdfRepoDialog(
            entries = tutorialState.repoEntries,
            pinnedFolders = uiState.pinnedFolders,
            selectedFolderUri = tutorialState.repoFolderFilterUri,
            isScanning = tutorialState.isScanningRepo,
            scanError = tutorialState.repoScanError,
            onSelectFolder = { uri -> viewModel.scanTutorialPdfRepo(uri) },
            onRefresh = { viewModel.scanTutorialPdfRepo(tutorialState.repoFolderFilterUri) },
            onPickExternalPdf = launchPdfPicker,
            onInspectEntry = { entry ->
                onSetShowRepoDialog(false)
                viewModel.inspectPdfFromRepoEntry(entry)
            },
            onExportMatchedProject = { projectId ->
                onSetShowRepoDialog(false)
                viewModel.exportProjectById(projectId)
            },
            onDismiss = { onSetShowRepoDialog(false) },
        )
    }

    if (tutorialState.isInspectingPdf && tutorialState.pdfImportInspection == null) {
        PdfInspectingProgressDialog(progressText = tutorialState.pdfImportProgressText)
    }

    tutorialState.pdfImportInspection?.let { inspection ->
        TutorialPdfImportPreviewDialog(
            inspection = inspection,
            isReextracting = tutorialState.isInspectingPdf,
            isCommitting = tutorialState.isCommittingPdfImport,
            onChangeExtractionMode = viewModel::reextractPdfWithMode,
            onCommitImport = { selectedIds, title, targetApp, resolution ->
                viewModel.commitPdfImport(
                    inspection = inspection,
                    selectedItemIds = selectedIds,
                    targetTitle = title,
                    targetAppName = targetApp,
                    resolution = resolution,
                )
            },
            onDismiss = viewModel::dismissPdfImportInspection,
        )
    }
}
