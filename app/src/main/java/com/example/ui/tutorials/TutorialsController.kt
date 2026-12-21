package com.example.ui.tutorials

import android.app.Activity
import android.app.Application
import android.app.StatusBarManager
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import com.example.R
import com.example.capture.CaptureConsentMode
import com.example.capture.OcrAndRedactionEngine
import com.example.capture.OcrExtractionResult
import com.example.capture.RedactionStyle
import com.example.capture.SmartCaptureConfig
import com.example.capture.TitleCardStyle
import com.example.capture.TutorialCaptureController
import com.example.capture.TutorialCaptureService
import com.example.capture.TutorialCaptureTileService
import com.example.capture.TutorialSlideTriage
import com.example.capture.TutorialTriageReport
import com.example.capture.formatVideoTimestamp
import com.example.core.camera.FrameOutputFormat
import com.example.core.miniapp.HandoffAction
import com.example.core.miniapp.HandoffRouter
import com.example.core.miniapp.MiniAppController
import com.example.core.miniapp.MiniAppId
import com.example.data.export.PdfExtractionMode
import com.example.data.export.PdfImportConflictResolution
import com.example.data.export.PdfImportInspection
import com.example.data.export.PdfRepoEntry
import com.example.data.export.RepoAssetEncoding
import com.example.data.export.TutorialExportResult
import com.example.data.export.TutorialPatchBenchmarkReport
import com.example.data.export.TutorialPdfExportOptions
import com.example.data.export.TutorialPdfImporter
import com.example.data.local.PinnedFolderEntity
import com.example.data.local.TutorialProjectEntity
import com.example.data.local.TutorialStepEntity
import com.example.data.local.WorkspaceArtifactEntity
import com.example.data.repository.MobantRepository
import com.example.data.repository.TutorialRepository
import com.example.data.storage.WorkspaceStorageEngine
import com.example.ui.viewmodel.TutorialUiState
import com.example.ui.viewmodel.UiMessage
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Feature controller encapsulating Tutorials mini-app state and operations:
 * project/step CRUD, media & PDF repo imports, triage, OCR/redaction,
 * slideshow export, patch benchmarks, and live screen capture coordination.
 */
class TutorialsController(
    private val application: Application,
    private val scope: CoroutineScope,
    private val repository: MobantRepository,
    private val tutorialRepository: TutorialRepository,
    private val handoffRouter: HandoffRouter,
    private val artifactsProvider: () -> List<WorkspaceArtifactEntity>,
    private val pinnedFoldersProvider: () -> List<PinnedFolderEntity>,
    private val onNavigateToTutorials: () -> Unit,
    private val onHandoffOpenArtifactInFiles: (WorkspaceArtifactEntity, String) -> Unit,
    private val emitMessage: (UiMessage) -> Unit,
) : MiniAppController<TutorialUiState> {

    private val _selectedTutorialId = MutableStateFlow<Long?>(null)
    private val _selectedTutorialStepId = MutableStateFlow<Long?>(null)
    private val _isImportingTutorialMedia = MutableStateFlow(false)
    private val _isSlideshowOpen = MutableStateFlow(false)
    private val _isExportingTutorial = MutableStateFlow(false)
    private val _pdfExportOptions = MutableStateFlow(TutorialPdfExportOptions())
    private val _tutorialExportResult = MutableStateFlow<TutorialExportResult?>(null)
    private val _isBenchmarkingPatch = MutableStateFlow(false)
    private val _benchmarkProgressText = MutableStateFlow("")
    private val _patchBenchmarkReport = MutableStateFlow<TutorialPatchBenchmarkReport?>(null)
    private val _isBenchmarkDialogOpen = MutableStateFlow(false)
    private val _tutorialSearchQuery = MutableStateFlow("")
    private val _isRunningTriage = MutableStateFlow(false)
    private val _triageProgressText = MutableStateFlow("")
    private val _triageReport = MutableStateFlow<TutorialTriageReport?>(null)
    private val _isIndexingOcr = MutableStateFlow(false)
    private val _ocrProgressText = MutableStateFlow("")
    private val _lastExcludedStepIdsForUndo = MutableStateFlow<List<Long>>(emptyList())
    private val _isRedactingStep = MutableStateFlow(false)
    private val _repoEntries = MutableStateFlow<List<PdfRepoEntry>>(emptyList())
    private val _isScanningRepo = MutableStateFlow(false)
    private val _repoScanError = MutableStateFlow<String?>(null)
    private val _repoFolderFilterUri = MutableStateFlow<String?>(null)
    private val _isInspectingPdf = MutableStateFlow(false)
    private val _pdfImportProgressText = MutableStateFlow("")
    private val _pdfImportInspection = MutableStateFlow<PdfImportInspection?>(null)
    private val _isCommittingPdfImport = MutableStateFlow(false)

    private val baseTutorialUiStateFlow = combine(
        tutorialRepository.projects,
        tutorialRepository.steps,
        _selectedTutorialId,
        _selectedTutorialStepId,
        _isImportingTutorialMedia,
    ) { projects, allSteps, selectedProjId, selectedStepId, isImporting ->
        val selectedProject = projects.firstOrNull { it.id == selectedProjId } ?: projects.firstOrNull()
        val projectSteps = if (selectedProject != null) {
            allSteps.filter { it.tutorialId == selectedProject.id }.sortedBy { it.orderIndex }
        } else {
            emptyList()
        }
        val selectedStep = projectSteps.firstOrNull { it.id == selectedStepId } ?: projectSteps.firstOrNull()
        TutorialUiState(
            projects = projects,
            allSteps = allSteps,
            selectedProject = selectedProject,
            selectedProjectSteps = projectSteps,
            selectedStep = selectedStep,
            isImporting = isImporting,
        )
    }

    private val benchmarkMetaFlow = combine(
        _isBenchmarkingPatch,
        _benchmarkProgressText,
        _patchBenchmarkReport,
        _isBenchmarkDialogOpen,
    ) { isBenchmarking, progressText, report, isOpen ->
        BenchmarkMetaSnapshot(
            isBenchmarking = isBenchmarking,
            progressText = progressText,
            report = report,
            isDialogOpen = isOpen,
        )
    }

    private val exportMetaFlow = combine(
        _isSlideshowOpen,
        _isExportingTutorial,
        _pdfExportOptions,
        _tutorialExportResult,
        benchmarkMetaFlow,
    ) { isSlideshowOpen, isExporting, exportOptions, exportResult, benchmarkMeta ->
        ExportMetaSnapshot(
            isSlideshowOpen = isSlideshowOpen,
            isExporting = isExporting,
            exportOptions = exportOptions,
            exportResult = exportResult,
            benchmark = benchmarkMeta,
        )
    }

    private val smartTriageFlow = combine(
        _tutorialSearchQuery,
        _isRunningTriage,
        _triageProgressText,
        _triageReport,
        combine(
            _isIndexingOcr,
            _ocrProgressText,
            _lastExcludedStepIdsForUndo,
            _isRedactingStep,
        ) { isIndexing, ocrText, undoIds, isRedacting ->
            SmartOcrUndoMeta(isIndexing, ocrText, undoIds, isRedacting)
        },
    ) { searchQuery, isRunningTriage, triageText, report, ocrUndo ->
        SmartTriageMeta(
            searchQuery = searchQuery,
            isRunningTriage = isRunningTriage,
            triageProgressText = triageText,
            triageReport = report,
            isIndexingOcr = ocrUndo.isIndexingOcr,
            ocrProgressText = ocrUndo.ocrProgressText,
            lastExcludedIds = ocrUndo.lastExcludedIds,
            isRedactingStep = ocrUndo.isRedactingStep,
        )
    }

    private val pdfRepoFlow = combine(
        _repoEntries,
        _isScanningRepo,
        _repoScanError,
        _repoFolderFilterUri,
        combine(
            _isInspectingPdf,
            _pdfImportProgressText,
            _pdfImportInspection,
            _isCommittingPdfImport,
        ) { inspecting, progressText, inspection, committing ->
            PdfImportMeta(inspecting, progressText, inspection, committing)
        },
    ) { entries, scanning, error, folderUri, importMeta ->
        PdfRepoMeta(
            entries = entries,
            isScanning = scanning,
            scanError = error,
            folderFilterUri = folderUri,
            isInspecting = importMeta.isInspecting,
            progressText = importMeta.progressText,
            inspection = importMeta.inspection,
            isCommitting = importMeta.isCommitting,
        )
    }

    override val uiState: StateFlow<TutorialUiState> = combine(
        baseTutorialUiStateFlow,
        TutorialCaptureController.state,
        exportMetaFlow,
        smartTriageFlow,
        pdfRepoFlow,
    ) { base, liveCapture, exportMeta, smartMeta, repoMeta ->
        val effectiveLiveCapture = if (!liveCapture.isActive && base.selectedProject != null) {
            liveCapture.copy(intervalMs = base.selectedProject.captureIntervalMs)
        } else {
            liveCapture
        }
        base.copy(
            liveCapture = effectiveLiveCapture,
            isSlideshowOpen = exportMeta.isSlideshowOpen,
            isExporting = exportMeta.isExporting,
            exportOptions = exportMeta.exportOptions,
            exportResult = exportMeta.exportResult,
            stepSearchQuery = smartMeta.searchQuery,
            isRunningTriage = smartMeta.isRunningTriage,
            triageProgressText = smartMeta.triageProgressText,
            triageReport = smartMeta.triageReport,
            isIndexingOcr = smartMeta.isIndexingOcr,
            ocrProgressText = smartMeta.ocrProgressText,
            lastExcludedStepIdsForUndo = smartMeta.lastExcludedIds,
            isRedactingStep = smartMeta.isRedactingStep,
            repoEntries = repoMeta.entries,
            isScanningRepo = repoMeta.isScanning,
            repoScanError = repoMeta.scanError,
            repoFolderFilterUri = repoMeta.folderFilterUri,
            isInspectingPdf = repoMeta.isInspecting,
            pdfImportProgressText = repoMeta.progressText,
            pdfImportInspection = repoMeta.inspection,
            isCommittingPdfImport = repoMeta.isCommitting,
            isBenchmarking = exportMeta.benchmark.isBenchmarking,
            benchmarkProgressText = exportMeta.benchmark.progressText,
            benchmarkReport = exportMeta.benchmark.report,
            isBenchmarkDialogOpen = exportMeta.benchmark.isDialogOpen,
        )
    }.stateIn(
        scope = scope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = TutorialUiState(),
    )

    fun selectTutorialProject(projectId: Long) {
        _selectedTutorialId.value = projectId
        _selectedTutorialStepId.value = null
        val project = uiState.value.projects.firstOrNull { it.id == projectId }
        if (project != null && !TutorialCaptureController.state.value.isActive) {
            TutorialCaptureController.setIntervalMs(project.captureIntervalMs)
        }
    }

    fun selectTutorialStep(stepId: Long) {
        _selectedTutorialStepId.value = stepId
    }

    fun createTutorialProject(
        title: String,
        targetAppName: String,
        captureIntervalMs: Long = TutorialProjectEntity.DEFAULT_CAPTURE_INTERVAL_MS,
    ) {
        scope.launch {
            val created = tutorialRepository.createProject(title, targetAppName, captureIntervalMs)
            _selectedTutorialId.value = created.id
            _selectedTutorialStepId.value = null
            if (!TutorialCaptureController.state.value.isActive) {
                TutorialCaptureController.setIntervalMs(created.captureIntervalMs)
            }
            emitMessage(UiMessage.Snackbar("Created tutorial: ${created.title}"))
        }
    }

    fun updateTutorialProjectMeta(
        project: TutorialProjectEntity,
        title: String,
        targetAppName: String,
        captureIntervalMs: Long = project.captureIntervalMs,
    ) {
        scope.launch {
            val updated = tutorialRepository.updateProjectMeta(project, title, targetAppName, captureIntervalMs)
            if (!TutorialCaptureController.state.value.isActive ||
                TutorialCaptureController.state.value.tutorialId == updated.id
            ) {
                TutorialCaptureController.sendUpdateInterval(application, updated.captureIntervalMs)
            }
            emitMessage(UiMessage.Snackbar("Updated ${updated.title}"))
        }
    }

    fun setTutorialCaptureInterval(tutorialId: Long?, intervalMs: Long) {
        val clamped = TutorialProjectEntity.clampIntervalMs(intervalMs)
        TutorialCaptureController.sendUpdateInterval(application, clamped)
        if (tutorialId != null) {
            scope.launch {
                tutorialRepository.updateProjectCaptureInterval(tutorialId, clamped)
            }
        }
    }

    fun deleteTutorialProject(project: TutorialProjectEntity) {
        scope.launch {
            tutorialRepository.deleteProject(project)
            if (_selectedTutorialId.value == project.id) {
                _selectedTutorialId.value = null
                _selectedTutorialStepId.value = null
            }
            emitMessage(UiMessage.Snackbar("Deleted tutorial: ${project.title}"))
        }
    }

    fun importTutorialScreenshots(tutorialId: Long, uris: List<Uri>) {
        if (uris.isEmpty()) return
        scope.launch {
            _isImportingTutorialMedia.value = true
            val added = tutorialRepository.importScreenshots(tutorialId, uris)
            _isImportingTutorialMedia.value = false
            if (added.isNotEmpty()) {
                _selectedTutorialStepId.value = added.first().id
                emitMessage(UiMessage.Snackbar("Added ${added.size} screenshot step(s)"))
            } else {
                emitMessage(UiMessage.Snackbar("Could not import selected screenshots"))
            }
        }
    }

    fun addWorkspaceArtifactToTutorial(tutorialId: Long, artifact: WorkspaceArtifactEntity) {
        scope.launch {
            val added = tutorialRepository.addWorkspacePhotoStep(tutorialId, artifact)
            if (added != null) {
                _selectedTutorialStepId.value = added.id
                repository.recordHandoff(
                    fromMiniApp = "File Manager",
                    toMiniApp = "Tutorials",
                    actionLabel = "Attach step screenshot",
                    artifactName = artifact.name,
                )
                emitMessage(UiMessage.Snackbar("Added ${artifact.name} as Step ${added.orderIndex + 1}"))
            } else {
                emitMessage(UiMessage.Snackbar("Select a photo artifact to add as a step"))
            }
        }
    }

    suspend fun saveCameraStreamFrameStep(
        tutorialId: Long,
        bitmap: Bitmap,
        note: String,
        outputFormat: FrameOutputFormat = FrameOutputFormat.PNG,
    ): TutorialStepEntity? {
        val added = tutorialRepository.addCapturedFrameStep(
            tutorialId = tutorialId,
            bitmap = bitmap,
            captureNote = note,
            sourceMiniApp = "CAMERA_STREAM",
            sourceTag = "camera_video_frame",
            metadataLabel = "CameraX live stream frame (${outputFormat.extension.uppercase()})",
            filePrefix = "cam",
            outputFormat = outputFormat,
        )
        if (added != null) {
            _selectedTutorialStepId.value = added.id
        }
        return added
    }

    suspend fun saveVideoFrameStep(
        tutorialId: Long,
        bitmap: Bitmap,
        timestampMs: Long,
        videoName: String,
        outputFormat: FrameOutputFormat = FrameOutputFormat.PNG,
    ): TutorialStepEntity? {
        val timestampLabel = formatVideoTimestamp(timestampMs)
        val added = tutorialRepository.addCapturedFrameStep(
            tutorialId = tutorialId,
            bitmap = bitmap,
            captureNote = "Extracted from $videoName at $timestampLabel",
            sourceMiniApp = "VIDEO_FRAME",
            sourceTag = "video_frame",
            metadataLabel = "Video frame ($timestampLabel, ${outputFormat.extension.uppercase()})",
            filePrefix = "vframe",
            outputFormat = outputFormat,
        )
        if (added != null) {
            _selectedTutorialStepId.value = added.id
        }
        return added
    }

    fun recordInputSourceHandoff(sourceLabel: String, actionLabel: String, artifactName: String) {
        scope.launch {
            repository.recordHandoff(
                fromMiniApp = sourceLabel,
                toMiniApp = "Tutorials",
                actionLabel = actionLabel,
                artifactName = artifactName,
            )
        }
    }

    fun importTutorialSafImages(tutorialId: Long, uris: List<Uri>) {
        if (uris.isEmpty()) return
        scope.launch {
            _isImportingTutorialMedia.value = true
            val added = tutorialRepository.importScreenshots(
                tutorialId = tutorialId,
                uris = uris,
                sourceMiniApp = "SAF_IMPORT",
                sourceTag = "saf_document",
                sourceSummaryLabel = "SAF document import",
            )
            _isImportingTutorialMedia.value = false
            if (added.isNotEmpty()) {
                _selectedTutorialStepId.value = added.first().id
                repository.recordHandoff(
                    fromMiniApp = "SAF Files",
                    toMiniApp = "Tutorials",
                    actionLabel = "Import ${added.size} image(s)",
                    artifactName = "${added.size} file(s)",
                )
                emitMessage(UiMessage.Snackbar("Imported ${added.size} step(s) from Documents"))
            } else {
                emitMessage(UiMessage.Snackbar("No supported images found in selection"))
            }
        }
    }

    fun pasteClipboardImageIntoTutorial(context: Context, tutorialId: Long) {
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        val clip = clipboard?.primaryClip
        if (clip == null || clip.itemCount == 0) {
            emitMessage(UiMessage.Snackbar("Clipboard is empty. Copy an image first."))
            return
        }
        val imageUris = mutableListOf<Uri>()
        val resolver = context.contentResolver
        for (i in 0 until clip.itemCount) {
            val uri = clip.getItemAt(i).uri ?: continue
            val mime = resolver.getType(uri).orEmpty()
            if (mime.startsWith("image/") || uri.toString().lowercase().let {
                    it.endsWith(".png") || it.endsWith(".jpg") || it.endsWith(".jpeg") || it.endsWith(".webp")
                }
            ) {
                imageUris.add(uri)
            }
        }
        if (imageUris.isEmpty()) {
            emitMessage(UiMessage.Snackbar("No image found on clipboard. Copy a screenshot or image."))
            return
        }
        scope.launch {
            _isImportingTutorialMedia.value = true
            val added = tutorialRepository.importScreenshots(
                tutorialId = tutorialId,
                uris = imageUris,
                sourceMiniApp = "CLIPBOARD",
                sourceTag = "clipboard_image",
                sourceSummaryLabel = "Clipboard pasted image",
            )
            _isImportingTutorialMedia.value = false
            if (added.isNotEmpty()) {
                _selectedTutorialStepId.value = added.first().id
                repository.recordHandoff(
                    fromMiniApp = "Clipboard",
                    toMiniApp = "Tutorials",
                    actionLabel = "Paste ${added.size} image(s)",
                    artifactName = "${added.size} clipboard item(s)",
                )
                emitMessage(UiMessage.Snackbar("Pasted ${added.size} image step(s) from clipboard"))
            } else {
                emitMessage(UiMessage.Snackbar("Unable to read image from clipboard"))
            }
        }
    }

    fun addTitleCardToTutorial(
        tutorialId: Long,
        headline: String,
        body: String,
        badgeLabel: String,
        style: TitleCardStyle,
    ) {
        scope.launch {
            _isImportingTutorialMedia.value = true
            val added = tutorialRepository.addTitleCardStep(
                tutorialId = tutorialId,
                headline = headline,
                body = body,
                badgeLabel = badgeLabel,
                style = style,
            )
            _isImportingTutorialMedia.value = false
            if (added != null) {
                _selectedTutorialStepId.value = added.id
                repository.recordHandoff(
                    fromMiniApp = "Title Card",
                    toMiniApp = "Tutorials",
                    actionLabel = "Create section card",
                    artifactName = added.stepTitle,
                )
                emitMessage(UiMessage.Snackbar("Added card: ${added.stepTitle}"))
            } else {
                emitMessage(UiMessage.Snackbar("Could not render section card"))
            }
        }
    }

    fun emitTutorialSnackbar(text: String) {
        emitMessage(UiMessage.Snackbar(text))
    }

    fun saveTutorialStep(
        step: TutorialStepEntity,
        stepTitle: String,
        actionInstruction: String,
        isIncluded: Boolean,
        focusRect: NormalizedFocusRect? = NormalizedFocusRect.fromStep(step),
    ) {
        scope.launch {
            tutorialRepository.updateStep(
                step = step,
                stepTitle = stepTitle,
                actionInstruction = actionInstruction,
                isIncluded = isIncluded,
                focusX = focusRect?.x,
                focusY = focusRect?.y,
                focusWidth = focusRect?.width,
                focusHeight = focusRect?.height,
            )
            emitMessage(UiMessage.Snackbar("Saved Step ${step.orderIndex + 1}"))
        }
    }

    fun updateTutorialStepFocus(
        step: TutorialStepEntity,
        focusRect: NormalizedFocusRect?,
    ) {
        scope.launch {
            tutorialRepository.updateStepFocus(
                step = step,
                focusX = focusRect?.x,
                focusY = focusRect?.y,
                focusWidth = focusRect?.width,
                focusHeight = focusRect?.height,
            )
        }
    }

    fun openSlideshow() {
        val includedSteps = uiState.value.selectedProjectSteps.filter { it.isIncluded }
        if (includedSteps.isEmpty()) {
            emitMessage(UiMessage.Snackbar("Include at least 1 step to play the slideshow"))
            return
        }
        _isSlideshowOpen.value = true
    }

    fun closeSlideshow() {
        _isSlideshowOpen.value = false
    }

    fun updatePdfExportOptions(options: TutorialPdfExportOptions) {
        _pdfExportOptions.value = options
    }

    fun exportTutorialSlideshow(
        project: TutorialProjectEntity,
        options: TutorialPdfExportOptions = _pdfExportOptions.value,
    ) {
        if (_isExportingTutorial.value) return
        val includedSteps = uiState.value.selectedProjectSteps.filter { it.isIncluded }
        if (includedSteps.isEmpty()) {
            emitMessage(UiMessage.Snackbar("Include at least 1 step before exporting"))
            return
        }
        _pdfExportOptions.value = options
        scope.launch {
            _isExportingTutorial.value = true
            val outcome = runCatching {
                tutorialRepository.exportSlideshow(project, options)
            }
            _isExportingTutorial.value = false
            outcome.onSuccess { result ->
                _tutorialExportResult.value = result
                val primary = result.primaryArtifact
                val message = when {
                    result.zipArtifact != null && result.pdfArtifact != null ->
                        "Exported PDF, MD & ZIP (${result.slideCount} slides) to /tutorials"
                    result.zipArtifact != null ->
                        "Exported ZIP (${result.zipRootFolderName}/, ${result.slideCount} slides) to /tutorials"
                    else ->
                        "Exported PDF & Markdown (${result.slideCount} slides) to /tutorials"
                }
                emitMessage(
                    UiMessage.Snackbar(
                        text = message,
                        actionLabel = "Open in Files",
                        targetArtifactId = primary.id,
                        targetFolder = primary.folderName,
                    ),
                )
            }.onFailure { err ->
                emitMessage(
                    UiMessage.Snackbar("Export failed: ${err.message ?: "unexpected error"}"),
                )
            }
        }
    }

    fun clearExportResult() {
        _tutorialExportResult.value = null
    }

    fun runTutorialPatchBenchmark(project: TutorialProjectEntity) {
        if (_isBenchmarkingPatch.value) return
        _isBenchmarkDialogOpen.value = true
        scope.launch {
            _isBenchmarkingPatch.value = true
            _benchmarkProgressText.value = "Preparing slide images…"
            val outcome = runCatching {
                tutorialRepository.runPatchBenchmark(
                    project = project,
                    onProgress = { msg -> _benchmarkProgressText.value = msg },
                )
            }
            _isBenchmarkingPatch.value = false
            _benchmarkProgressText.value = ""
            outcome.onSuccess { report ->
                _patchBenchmarkReport.value = report
            }.onFailure { err ->
                emitMessage(
                    UiMessage.Snackbar("Benchmark failed: ${err.message ?: "unexpected error"}"),
                )
            }
        }
    }

    fun closePatchBenchmarkDialog() {
        _isBenchmarkDialogOpen.value = false
    }

    fun openLastPatchBenchmark() {
        if (_patchBenchmarkReport.value != null) {
            _isBenchmarkDialogOpen.value = true
        }
    }

    fun applyBenchmarkWinnerEncoding(encoding: RepoAssetEncoding) {
        _pdfExportOptions.value = _pdfExportOptions.value.copy(
            embedRepoPayload = true,
            repoAssetEncoding = encoding,
        )
        _isBenchmarkDialogOpen.value = false
        emitMessage(
            UiMessage.Snackbar("Selected ${encoding.label} for Repo PDF export"),
        )
    }

    fun exportPatchBenchmarkReport(format: String) {
        val report = _patchBenchmarkReport.value ?: return
        scope.launch {
            val outcome = runCatching {
                tutorialRepository.savePatchBenchmarkReport(report, format)
            }
            outcome.onSuccess { artifact ->
                emitMessage(
                    UiMessage.Snackbar(
                        text = "Saved ${artifact.name} to /tutorials",
                        actionLabel = "Open in Files",
                        targetArtifactId = artifact.id,
                        targetFolder = artifact.folderName,
                    ),
                )
            }.onFailure { err ->
                emitMessage(
                    UiMessage.Snackbar("Report export failed: ${err.message ?: "unexpected error"}"),
                )
            }
        }
    }

    fun moveTutorialStep(tutorialId: Long, stepId: Long, delta: Int) {
        scope.launch {
            tutorialRepository.moveStep(tutorialId, stepId, delta)
        }
    }

    fun deleteTutorialStep(step: TutorialStepEntity) {
        scope.launch {
            val remaining = tutorialRepository.deleteStep(step)
            if (_selectedTutorialStepId.value == step.id) {
                _selectedTutorialStepId.value = remaining.firstOrNull()?.id
            }
            emitMessage(UiMessage.Snackbar("Removed step from tutorial"))
        }
    }

    fun handoffOpenTutorialStepInFiles(step: TutorialStepEntity) {
        val artifactId = step.artifactId ?: return
        val artifact = artifactsProvider().firstOrNull { it.id == artifactId } ?: return
        onHandoffOpenArtifactInFiles(artifact, "Tutorials")
    }

    fun handoffCapturePhotosForTutorials() {
        scope.launch {
            repository.setActiveTargetFolder(WorkspaceStorageEngine.FOLDER_CAPTURES)
            handoffRouter.dispatch(
                source = MiniAppId.TUTORIALS,
                action = HandoffAction.CaptureIntoFolder(
                    folderName = WorkspaceStorageEngine.FOLDER_CAPTURES,
                    actionLabel = "Capture step photo",
                ),
            )
        }
    }

    fun handleIncomingIntent(intent: Intent?) {
        intent ?: return
        val startFromTile = intent.action == TutorialCaptureTileService.ACTION_TILE_LAUNCH_CAPTURE ||
            intent.getBooleanExtra(TutorialCaptureTileService.EXTRA_START_LIVE_CAPTURE, false)
        val openFromNotification = intent.action == TutorialCaptureService.ACTION_OPEN_TUTORIALS_FROM_NOTIFICATION ||
            intent.getBooleanExtra(TutorialCaptureService.EXTRA_OPEN_TUTORIALS, false)

        if (startFromTile) {
            onNavigateToTutorials()
            TutorialCaptureController.requestStartFromTile()
            intent.removeExtra(TutorialCaptureTileService.EXTRA_START_LIVE_CAPTURE)
        } else if (openFromNotification) {
            onNavigateToTutorials()
            intent.removeExtra(TutorialCaptureService.EXTRA_OPEN_TUTORIALS)
        }
    }

    fun setCaptureConsentMode(mode: CaptureConsentMode) {
        TutorialCaptureController.setConsentMode(mode)
    }

    fun setSmartCaptureConfig(config: SmartCaptureConfig) {
        TutorialCaptureController.sendUpdateSmartConfig(application, config)
    }

    fun setTutorialSearchQuery(query: String) {
        _tutorialSearchQuery.value = query
    }

    fun clearTutorialTriageReport() {
        _triageReport.value = null
        _triageProgressText.value = ""
    }

    fun runTutorialTriage(tutorialId: Long) {
        if (_isRunningTriage.value) return
        val steps = uiState.value.allSteps
            .filter { it.tutorialId == tutorialId }
            .sortedBy { it.orderIndex }
        if (steps.isEmpty()) {
            emitMessage(UiMessage.Snackbar("Add slides before running triage"))
            return
        }
        scope.launch {
            _isRunningTriage.value = true
            _triageProgressText.value = "Analyzing 0/${steps.size}…"
            val outcome = runCatching {
                TutorialSlideTriage.analyzeSteps(
                    steps = steps,
                    resolveFile = tutorialRepository.storageEngine::resolveFile,
                    ignoreSystemBars = TutorialCaptureController.state.value.smartConfig.ignoreSystemBars,
                    onProgress = { done, total ->
                        _triageProgressText.value = "Analyzing $done/$total…"
                    },
                )
            }
            _isRunningTriage.value = false
            _triageProgressText.value = ""
            outcome.onSuccess { report ->
                _triageReport.value = report
            }.onFailure { err ->
                emitMessage(UiMessage.Snackbar("Triage failed: ${err.message ?: "error"}"))
            }
        }
    }

    fun excludeTutorialSteps(tutorialId: Long, stepIds: List<Long>) {
        if (stepIds.isEmpty()) return
        scope.launch {
            val count = tutorialRepository.setStepsIncluded(tutorialId, stepIds, isIncluded = false)
            _lastExcludedStepIdsForUndo.value = stepIds
            _triageReport.value = _triageReport.value?.let { current ->
                current.copy(
                    items = current.items.map { item ->
                        if (item.stepId in stepIds) item.copy(isCurrentlyIncluded = false) else item
                    },
                )
            }
            emitMessage(UiMessage.Snackbar("Excluded $count slide(s) from slideshow (use Undo to restore)"))
        }
    }

    fun undoLastBulkExclude(tutorialId: Long) {
        val ids = _lastExcludedStepIdsForUndo.value
        if (ids.isEmpty()) return
        scope.launch {
            val count = tutorialRepository.setStepsIncluded(tutorialId, ids, isIncluded = true)
            _lastExcludedStepIdsForUndo.value = emptyList()
            emitMessage(UiMessage.Snackbar("Restored $count excluded slide(s)"))
        }
    }

    fun restoreAllExcludedSteps(tutorialId: Long) {
        val excludedIds = uiState.value.allSteps
            .filter { it.tutorialId == tutorialId && !it.isIncluded }
            .map { it.id }
        if (excludedIds.isEmpty()) return
        scope.launch {
            val count = tutorialRepository.setStepsIncluded(tutorialId, excludedIds, isIncluded = true)
            _lastExcludedStepIdsForUndo.value = emptyList()
            _triageReport.value = _triageReport.value?.let { current ->
                current.copy(
                    items = current.items.map { it.copy(isCurrentlyIncluded = true) },
                )
            }
            emitMessage(UiMessage.Snackbar("Restored all $count excluded slide(s)"))
        }
    }

    fun purgeExcludedSteps(tutorialId: Long) {
        val excludedIds = uiState.value.allSteps
            .filter { it.tutorialId == tutorialId && !it.isIncluded }
            .map { it.id }
        if (excludedIds.isEmpty()) return
        scope.launch {
            val remaining = tutorialRepository.deleteStepsByIds(tutorialId, excludedIds)
            _lastExcludedStepIdsForUndo.value = emptyList()
            _triageReport.value = null
            if (_selectedTutorialStepId.value in excludedIds) {
                _selectedTutorialStepId.value = remaining.firstOrNull()?.id
            }
            emitMessage(UiMessage.Snackbar("Deleted ${excludedIds.size} excluded slide(s)"))
        }
    }

    fun applyAutoFocusFromTriage(
        tutorialId: Long,
        suggestions: Map<Long, NormalizedFocusRect>,
    ) {
        if (suggestions.isEmpty()) return
        scope.launch {
            val applied = tutorialRepository.applyAutoFocusSuggestions(tutorialId, suggestions)
            _triageReport.value = _triageReport.value?.let { current ->
                current.copy(
                    items = current.items.map { item ->
                        if (item.stepId in suggestions.keys) item.copy(hasManualFocusRect = true) else item
                    },
                    autoFocusCandidateCount = (current.autoFocusCandidateCount - applied).coerceAtLeast(0),
                )
            }
            emitMessage(UiMessage.Snackbar("Applied auto-spotlight to $applied slide(s)"))
        }
    }

    fun computeAutoFocusForStep(step: TutorialStepEntity) {
        val projectSteps = uiState.value.allSteps
            .filter { it.tutorialId == step.tutorialId }
            .sortedBy { it.orderIndex }
        val idx = projectSteps.indexOfFirst { it.id == step.id }
        if (idx <= 0) {
            emitMessage(UiMessage.Snackbar("Auto-Focus compares this slide against the previous step"))
            return
        }
        val prevFile = tutorialRepository.storageEngine.resolveFile(projectSteps[idx - 1].imageRelativePath)
        val currFile = tutorialRepository.storageEngine.resolveFile(step.imageRelativePath)
        scope.launch {
            val rect = TutorialSlideTriage.computeAutoFocusRect(
                previousFile = prevFile,
                currentFile = currFile,
                ignoreSystemBars = TutorialCaptureController.state.value.smartConfig.ignoreSystemBars,
            )
            if (rect != null) {
                tutorialRepository.updateStepFocus(step, rect.x, rect.y, rect.width, rect.height)
                emitMessage(UiMessage.Snackbar("Spotlight placed on changed screen region"))
            } else {
                emitMessage(UiMessage.Snackbar("No isolated UI change detected (entire screen changed or identical)"))
            }
        }
    }

    fun scanOcrForStep(
        step: TutorialStepEntity,
        onFinished: ((OcrExtractionResult) -> Unit)? = null,
    ) {
        scope.launch {
            _isIndexingOcr.value = true
            _ocrProgressText.value = "Scanning Step ${step.orderIndex + 1}…"
            val file = tutorialRepository.storageEngine.resolveFile(step.imageRelativePath)
            val result = OcrAndRedactionEngine.recognizeFromFile(file)
            val status = when {
                !result.succeeded -> "FAILED"
                result.fullText.isBlank() -> "EMPTY"
                else -> "DONE"
            }
            if (result.succeeded) {
                tutorialRepository.updateStepOcr(step.id, result.fullText, status)
            }
            _isIndexingOcr.value = false
            _ocrProgressText.value = ""
            onFinished?.invoke(result)
            if (!result.succeeded) {
                emitMessage(UiMessage.Snackbar(result.errorMessage ?: "Offline OCR unavailable"))
            } else if (result.fullText.isBlank()) {
                emitMessage(UiMessage.Snackbar("No readable text detected on this slide"))
            } else {
                val piiNote = if (result.sensitiveMatches.isNotEmpty()) {
                    " • ${result.sensitiveMatches.size} sensitive item(s) found"
                } else {
                    ""
                }
                emitMessage(UiMessage.Snackbar("Indexed OCR text for Step ${step.orderIndex + 1}$piiNote"))
            }
        }
    }

    fun indexOcrForProject(tutorialId: Long) {
        if (_isIndexingOcr.value) return
        val unindexed = uiState.value.allSteps
            .filter { it.tutorialId == tutorialId && it.ocrStatus != "DONE" && it.ocrStatus != "EMPTY" }
            .sortedBy { it.orderIndex }
        if (unindexed.isEmpty()) {
            emitMessage(UiMessage.Snackbar("All slides are already OCR-indexed"))
            return
        }
        scope.launch {
            _isIndexingOcr.value = true
            var done = 0
            var withText = 0
            var sensitiveFound = 0
            for (step in unindexed) {
                _ocrProgressText.value = "Indexing ${done + 1}/${unindexed.size}…"
                val file = tutorialRepository.storageEngine.resolveFile(step.imageRelativePath)
                val res = OcrAndRedactionEngine.recognizeFromFile(file)
                if (res.succeeded) {
                    val status = if (res.fullText.isBlank()) "EMPTY" else "DONE"
                    tutorialRepository.updateStepOcr(step.id, res.fullText, status)
                    if (res.fullText.isNotBlank()) withText++
                    sensitiveFound += res.sensitiveMatches.size
                } else {
                    tutorialRepository.updateStepOcr(step.id, "", "FAILED")
                }
                done++
            }
            _isIndexingOcr.value = false
            _ocrProgressText.value = ""
            val piiSuffix = if (sensitiveFound > 0) " • $sensitiveFound sensitive match(es)" else ""
            emitMessage(UiMessage.Snackbar("OCR indexed $done slide(s) ($withText with text)$piiSuffix"))
        }
    }

    fun redactSensitiveTextOnStep(
        step: TutorialStepEntity,
        style: RedactionStyle = RedactionStyle.PIXELATE,
    ) {
        if (_isRedactingStep.value) return
        scope.launch {
            _isRedactingStep.value = true
            val file = tutorialRepository.storageEngine.resolveFile(step.imageRelativePath)
            val fullBmp = withContext(Dispatchers.IO) {
                TutorialSlideTriage.decodeSampledBitmap(file, 2048)
            }
            if (fullBmp == null) {
                _isRedactingStep.value = false
                emitMessage(UiMessage.Snackbar("Unable to open step image for redaction"))
                return@launch
            }
            try {
                val res = OcrAndRedactionEngine.detectAndRedact(fullBmp, style)
                if (res.redactedRegions.isEmpty()) {
                    emitMessage(UiMessage.Snackbar("No emails, keys, cards, or phone numbers detected"))
                } else {
                    val updated = tutorialRepository.replaceStepWithRedactedBitmap(
                        step = step,
                        redactedBitmap = res.bitmap,
                        redactedCount = res.redactedRegions.size,
                    )
                    if (res.bitmap !== fullBmp && !res.bitmap.isRecycled) {
                        res.bitmap.recycle()
                    }
                    if (updated != null) {
                        emitMessage(
                            UiMessage.Snackbar(
                                "Redacted ${res.redactedRegions.size} sensitive region(s) (${style.label})",
                            ),
                        )
                    } else {
                        emitMessage(UiMessage.Snackbar("Failed to save redacted slide image"))
                    }
                }
            } finally {
                if (!fullBmp.isRecycled) fullBmp.recycle()
                _isRedactingStep.value = false
            }
        }
    }

    fun createScreenCaptureConsentIntent(context: Context, mode: CaptureConsentMode): Intent {
        val manager = context.getSystemService(MediaProjectionManager::class.java)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val config = when (mode) {
                CaptureConsentMode.USER_CHOICE -> MediaProjectionConfig.createConfigForUserChoice()
                CaptureConsentMode.FULL_SCREEN_ONLY -> MediaProjectionConfig.createConfigForDefaultDisplay()
            }
            manager.createScreenCaptureIntent(config)
        } else {
            manager.createScreenCaptureIntent()
        }
    }

    fun startLiveCaptureWithResult(
        resultCode: Int,
        data: Intent?,
        preferredTutorialId: Long?,
        consentMode: CaptureConsentMode,
    ) {
        if (resultCode != Activity.RESULT_OK || data == null) {
            emitMessage(UiMessage.Snackbar("Screen capture permission cancelled"))
            return
        }
        scope.launch {
            val pendingIntervalMs = TutorialCaptureController.state.value.intervalMs
            val project = tutorialRepository.getOrCreateLiveCaptureProject(
                preferredTutorialId = preferredTutorialId,
                defaultIntervalMs = pendingIntervalMs,
            )
            _selectedTutorialId.value = project.id
            repository.recordHandoff(
                fromMiniApp = "Tutorials",
                toMiniApp = "Screen Capture",
                actionLabel = "Live capture (${consentMode.label})",
                artifactName = project.title,
            )
            TutorialCaptureController.startCaptureService(
                context = application,
                resultCode = resultCode,
                resultData = data,
                tutorialId = project.id,
                tutorialTitle = project.title,
                consentMode = consentMode,
                intervalMs = project.captureIntervalMs,
            )
            emitMessage(UiMessage.Snackbar("Live screen capture active for ${project.title}"))
        }
    }

    fun snapLiveCaptureNow() {
        TutorialCaptureController.sendSnapNow(application)
    }

    fun togglePauseLiveCapture() {
        TutorialCaptureController.sendTogglePause(application)
    }

    fun stopLiveCapture() {
        TutorialCaptureController.sendStop(application)
    }

    fun requestAddQuickSettingsTile(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val statusBarManager = context.getSystemService(StatusBarManager::class.java)
            statusBarManager.requestAddTileService(
                ComponentName(context, TutorialCaptureTileService::class.java),
                context.getString(R.string.qs_tile_tutorial_capture),
                Icon.createWithResource(context, R.drawable.ic_qs_tutorial_capture),
                context.mainExecutor,
            ) { resultCode ->
                val msg = when (resultCode) {
                    StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED ->
                        "Added 'Tutorial Capture' to Quick Settings"
                    StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED ->
                        "'Tutorial Capture' is already in Quick Settings"
                    else ->
                        "You can add 'Tutorial Capture' via Quick Settings Edit"
                }
                emitMessage(UiMessage.Snackbar(msg))
            }
        } else {
            emitMessage(
                UiMessage.Snackbar("Swipe down Quick Settings and tap Edit to add 'Tutorial Capture'"),
            )
        }
    }

    fun scanTutorialPdfRepo(folderFilterUri: String? = _repoFolderFilterUri.value) {
        _repoFolderFilterUri.value = folderFilterUri
        if (_isScanningRepo.value) return
        scope.launch {
            _isScanningRepo.value = true
            _repoScanError.value = null
            val outcome = runCatching {
                if (folderFilterUri == null) {
                    tutorialRepository.scanWorkspacePdfRepo(artifactsProvider())
                } else {
                    val folder = pinnedFoldersProvider().firstOrNull { it.treeUri == folderFilterUri }
                    val label = folder?.displayName ?: "Linked Folder"
                    tutorialRepository.scanSafPdfRepo(folderFilterUri, label)
                }
            }
            _isScanningRepo.value = false
            outcome.onSuccess { entries ->
                _repoEntries.value = entries
            }.onFailure { err ->
                _repoEntries.value = emptyList()
                _repoScanError.value = err.message ?: "Failed to scan PDF repository folder."
            }
        }
    }

    fun inspectPdfFromUri(
        uri: Uri,
        mode: PdfExtractionMode = PdfExtractionMode.SMART_HYBRID,
        navigateToTutorials: Boolean = false,
    ) {
        if (_isInspectingPdf.value) return
        if (navigateToTutorials) {
            onNavigateToTutorials()
        }
        scope.launch {
            _isInspectingPdf.value = true
            _pdfImportProgressText.value = "Copying PDF to secure workspace cache…"
            val outcome = runCatching {
                val (tempPdf, displayName) = tutorialRepository.pdfImporter.copyUriToTempPdf(uri)
                tutorialRepository.pdfImporter.inspectPdfFile(
                    pdfFile = tempPdf,
                    sourceDisplayName = displayName,
                    sourceRelativePath = null,
                    sourceUriString = uri.toString(),
                    extractionMode = mode,
                    existingTempWorkDir = tempPdf.parentFile,
                    findProjectByUid = tutorialRepository::getProjectByUid,
                    getStepsForProject = tutorialRepository::getStepsForProjectSync,
                    resolveWorkspaceFile = { rel ->
                        runCatching { tutorialRepository.storageEngine.resolveFile(rel) }.getOrNull()
                    },
                    onProgress = { msg -> _pdfImportProgressText.value = msg },
                )
            }
            _isInspectingPdf.value = false
            _pdfImportProgressText.value = ""
            outcome.onSuccess { inspection ->
                _pdfImportInspection.value = inspection
            }.onFailure { err ->
                emitMessage(
                    UiMessage.Snackbar("PDF inspect failed: ${err.message ?: "unreadable PDF"}"),
                )
            }
        }
    }

    fun inspectPdfFromWorkspaceArtifact(
        artifact: WorkspaceArtifactEntity,
        mode: PdfExtractionMode = PdfExtractionMode.SMART_HYBRID,
        navigateToTutorials: Boolean = true,
    ) {
        if (_isInspectingPdf.value) return
        if (navigateToTutorials) {
            onNavigateToTutorials()
        }
        scope.launch {
            _isInspectingPdf.value = true
            _pdfImportProgressText.value = "Opening ${artifact.name}…"
            val outcome = runCatching {
                val file = tutorialRepository.storageEngine.resolveFile(artifact.relativePath)
                tutorialRepository.pdfImporter.inspectPdfFile(
                    pdfFile = file,
                    sourceDisplayName = artifact.name,
                    sourceRelativePath = artifact.relativePath,
                    sourceUriString = null,
                    extractionMode = mode,
                    findProjectByUid = tutorialRepository::getProjectByUid,
                    getStepsForProject = tutorialRepository::getStepsForProjectSync,
                    resolveWorkspaceFile = { rel ->
                        runCatching { tutorialRepository.storageEngine.resolveFile(rel) }.getOrNull()
                    },
                    onProgress = { msg -> _pdfImportProgressText.value = msg },
                )
            }
            _isInspectingPdf.value = false
            _pdfImportProgressText.value = ""
            outcome.onSuccess { inspection ->
                _pdfImportInspection.value = inspection
            }.onFailure { err ->
                emitMessage(
                    UiMessage.Snackbar("PDF inspect failed: ${err.message ?: "unreadable PDF"}"),
                )
            }
        }
    }

    fun inspectPdfFromRepoEntry(entry: PdfRepoEntry) {
        when {
            entry.relativePath != null -> {
                val artifact = artifactsProvider().firstOrNull { it.relativePath == entry.relativePath }
                if (artifact != null) {
                    inspectPdfFromWorkspaceArtifact(artifact, navigateToTutorials = false)
                } else {
                    val file = runCatching {
                        tutorialRepository.storageEngine.resolveFile(entry.relativePath)
                    }.getOrNull()
                    if (file != null && file.exists()) {
                        inspectPdfFromUri(Uri.fromFile(file), navigateToTutorials = false)
                    } else {
                        emitMessage(UiMessage.Snackbar("PDF file not found on disk"))
                    }
                }
            }
            entry.uriString != null -> {
                inspectPdfFromUri(Uri.parse(entry.uriString), navigateToTutorials = false)
            }
        }
    }

    fun reextractPdfWithMode(newMode: PdfExtractionMode) {
        val current = _pdfImportInspection.value ?: return
        if (current.isMobantRepoPdf || _isInspectingPdf.value) return
        scope.launch {
            _isInspectingPdf.value = true
            _pdfImportProgressText.value = "Re-extracting with ${newMode.label}…"
            val outcome = runCatching {
                val pdfFile = File(current.sourcePdfFilePath)
                tutorialRepository.pdfImporter.inspectPdfFile(
                    pdfFile = pdfFile,
                    sourceDisplayName = current.sourceDisplayName,
                    sourceRelativePath = current.sourceRelativePath,
                    sourceUriString = current.sourceUriString,
                    extractionMode = newMode,
                    existingTempWorkDir = File(current.tempWorkDirPath),
                    findProjectByUid = tutorialRepository::getProjectByUid,
                    getStepsForProject = tutorialRepository::getStepsForProjectSync,
                    resolveWorkspaceFile = { rel ->
                        runCatching { tutorialRepository.storageEngine.resolveFile(rel) }.getOrNull()
                    },
                    onProgress = { msg -> _pdfImportProgressText.value = msg },
                )
            }
            _isInspectingPdf.value = false
            _pdfImportProgressText.value = ""
            outcome.onSuccess { updated ->
                _pdfImportInspection.value = updated
            }.onFailure { err ->
                emitMessage(UiMessage.Snackbar("Re-extraction failed: ${err.message ?: "error"}"))
            }
        }
    }

    fun commitPdfImport(
        inspection: PdfImportInspection,
        selectedItemIds: Set<String>,
        targetTitle: String,
        targetAppName: String,
        resolution: PdfImportConflictResolution,
    ) {
        if (_isCommittingPdfImport.value) return
        scope.launch {
            _isCommittingPdfImport.value = true
            val outcome = runCatching {
                tutorialRepository.commitPdfImport(
                    inspection = inspection,
                    selectedItemIds = selectedItemIds,
                    targetTitle = targetTitle,
                    targetAppName = targetAppName,
                    resolution = resolution,
                )
            }
            _isCommittingPdfImport.value = false
            outcome.onSuccess { res ->
                TutorialPdfImporter.cleanupTempDir(inspection.tempWorkDirPath)
                _pdfImportInspection.value = null
                _selectedTutorialId.value = res.project.id
                res.firstStepId?.let { _selectedTutorialStepId.value = it }
                scanTutorialPdfRepo(_repoFolderFilterUri.value)
                val msg = when {
                    res.resolutionApplied == PdfImportConflictResolution.REPLACE && res.wasRoundTripRepo ->
                        "Synced \"${res.project.title}\" (${res.importedStepCount} lossless slides)"
                    res.resolutionApplied == PdfImportConflictResolution.MERGE ->
                        "Merged ${res.importedStepCount} slide(s) into \"${res.project.title}\""
                    res.wasRoundTripRepo ->
                        "Imported round-trip tutorial \"${res.project.title}\" (${res.importedStepCount} slides)"
                    else ->
                        "Extracted ${res.importedStepCount} slide(s) into \"${res.project.title}\""
                }
                emitMessage(UiMessage.Snackbar(msg))
            }.onFailure { err ->
                emitMessage(
                    UiMessage.Snackbar("Import failed: ${err.message ?: "unexpected error"}"),
                )
            }
        }
    }

    fun dismissPdfImportInspection() {
        val current = _pdfImportInspection.value
        _pdfImportInspection.value = null
        if (current != null) {
            TutorialPdfImporter.cleanupTempDir(current.tempWorkDirPath)
        }
    }

    fun exportProjectById(projectId: Long) {
        val project = uiState.value.projects.firstOrNull { it.id == projectId } ?: return
        _selectedTutorialId.value = project.id
        exportTutorialSlideshow(project, _pdfExportOptions.value.copy(embedRepoPayload = true))
    }
}

private data class SmartOcrUndoMeta(
    val isIndexingOcr: Boolean,
    val ocrProgressText: String,
    val lastExcludedIds: List<Long>,
    val isRedactingStep: Boolean,
)

private data class SmartTriageMeta(
    val searchQuery: String,
    val isRunningTriage: Boolean,
    val triageProgressText: String,
    val triageReport: TutorialTriageReport?,
    val isIndexingOcr: Boolean,
    val ocrProgressText: String,
    val lastExcludedIds: List<Long>,
    val isRedactingStep: Boolean,
)

private data class BenchmarkMetaSnapshot(
    val isBenchmarking: Boolean,
    val progressText: String,
    val report: TutorialPatchBenchmarkReport?,
    val isDialogOpen: Boolean,
)

private data class ExportMetaSnapshot(
    val isSlideshowOpen: Boolean,
    val isExporting: Boolean,
    val exportOptions: TutorialPdfExportOptions,
    val exportResult: TutorialExportResult?,
    val benchmark: BenchmarkMetaSnapshot,
)

private data class PdfImportMeta(
    val isInspecting: Boolean,
    val progressText: String,
    val inspection: PdfImportInspection?,
    val isCommitting: Boolean,
)

private data class PdfRepoMeta(
    val entries: List<PdfRepoEntry>,
    val isScanning: Boolean,
    val scanError: String?,
    val folderFilterUri: String?,
    val isInspecting: Boolean,
    val progressText: String,
    val inspection: PdfImportInspection?,
    val isCommitting: Boolean,
)
