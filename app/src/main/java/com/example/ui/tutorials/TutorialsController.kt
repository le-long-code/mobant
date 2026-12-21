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
import com.example.capture.OcrExtractionResult
import com.example.capture.RedactionStyle
import com.example.capture.SmartCaptureConfig
import com.example.capture.TitleCardStyle
import com.example.capture.TutorialCaptureController
import com.example.capture.TutorialCaptureService
import com.example.capture.TutorialCaptureTileService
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
import com.example.data.export.TutorialPdfExportOptions
import com.example.data.local.PinnedFolderEntity
import com.example.data.local.TutorialProjectEntity
import com.example.data.local.TutorialStepEntity
import com.example.data.local.WorkspaceArtifactEntity
import com.example.data.repository.MobantRepository
import com.example.data.repository.TutorialRepository
import com.example.data.storage.WorkspaceStorageEngine
import com.example.ui.viewmodel.TutorialUiState
import com.example.ui.viewmodel.UiMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Feature controller encapsulating Tutorials mini-app state and operations:
 * project/step CRUD, media imports, handoffs, and live screen capture coordination.
 * Triage/OCR, PDF repository imports, and export/benchmark workflows are delegated to
 * [TutorialTriageOcrDelegate], [TutorialPdfRepoDelegate], and [TutorialExportBenchmarkDelegate].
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

    private val exportDelegate = TutorialExportBenchmarkDelegate(
        scope = scope,
        tutorialRepository = tutorialRepository,
        selectedProjectStepsProvider = { uiState.value.selectedProjectSteps },
        projectsProvider = { uiState.value.projects },
        onSelectProjectId = { _selectedTutorialId.value = it },
        emitMessage = emitMessage,
    )

    private val triageOcrDelegate = TutorialTriageOcrDelegate(
        scope = scope,
        tutorialRepository = tutorialRepository,
        allStepsProvider = { uiState.value.allSteps },
        selectedStepIdProvider = { _selectedTutorialStepId.value },
        onSelectedStepIdChanged = { _selectedTutorialStepId.value = it },
        emitMessage = emitMessage,
    )

    private val pdfRepoDelegate = TutorialPdfRepoDelegate(
        scope = scope,
        tutorialRepository = tutorialRepository,
        artifactsProvider = artifactsProvider,
        pinnedFoldersProvider = pinnedFoldersProvider,
        onNavigateToTutorials = onNavigateToTutorials,
        onProjectAndStepSelected = { projectId, stepId ->
            _selectedTutorialId.value = projectId
            if (stepId != null) {
                _selectedTutorialStepId.value = stepId
            }
        },
        emitMessage = emitMessage,
    )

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

    override val uiState: StateFlow<TutorialUiState> = combine(
        baseTutorialUiStateFlow,
        TutorialCaptureController.state,
        exportDelegate.stateFlow,
        triageOcrDelegate.stateFlow,
        pdfRepoDelegate.stateFlow,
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

    // Export, slideshow, and patch benchmark delegations
    fun openSlideshow() = exportDelegate.openSlideshow()
    fun closeSlideshow() = exportDelegate.closeSlideshow()
    fun updatePdfExportOptions(options: TutorialPdfExportOptions) = exportDelegate.updatePdfExportOptions(options)
    fun exportTutorialSlideshow(project: TutorialProjectEntity) = exportDelegate.exportSlideshow(project)
    fun exportTutorialSlideshow(project: TutorialProjectEntity, options: TutorialPdfExportOptions) =
        exportDelegate.exportSlideshow(project, options)
    fun clearExportResult() = exportDelegate.clearExportResult()
    fun runTutorialPatchBenchmark(project: TutorialProjectEntity) = exportDelegate.runPatchBenchmark(project)
    fun closePatchBenchmarkDialog() = exportDelegate.closePatchBenchmarkDialog()
    fun openLastPatchBenchmark() = exportDelegate.openLastPatchBenchmark()
    fun applyBenchmarkWinnerEncoding(encoding: RepoAssetEncoding) = exportDelegate.applyBenchmarkWinnerEncoding(encoding)
    fun exportPatchBenchmarkReport(format: String) = exportDelegate.exportPatchBenchmarkReport(format)
    fun exportProjectById(projectId: Long) = exportDelegate.exportProjectById(projectId)

    // Smart triage, OCR, and redaction delegations
    fun setTutorialSearchQuery(query: String) = triageOcrDelegate.setSearchQuery(query)
    fun clearTutorialTriageReport() = triageOcrDelegate.clearTriageReport()
    fun runTutorialTriage(tutorialId: Long) = triageOcrDelegate.runTriage(tutorialId)
    fun excludeTutorialSteps(tutorialId: Long, stepIds: List<Long>) = triageOcrDelegate.excludeSteps(tutorialId, stepIds)
    fun undoLastBulkExclude(tutorialId: Long) = triageOcrDelegate.undoLastBulkExclude(tutorialId)
    fun restoreAllExcludedSteps(tutorialId: Long) = triageOcrDelegate.restoreAllExcludedSteps(tutorialId)
    fun purgeExcludedSteps(tutorialId: Long) = triageOcrDelegate.purgeExcludedSteps(tutorialId)
    fun applyAutoFocusFromTriage(tutorialId: Long, suggestions: Map<Long, NormalizedFocusRect>) =
        triageOcrDelegate.applyAutoFocusFromTriage(tutorialId, suggestions)
    fun computeAutoFocusForStep(step: TutorialStepEntity) = triageOcrDelegate.computeAutoFocusForStep(step)
    fun scanOcrForStep(step: TutorialStepEntity, onFinished: ((OcrExtractionResult) -> Unit)? = null) =
        triageOcrDelegate.scanOcrForStep(step, onFinished)
    fun indexOcrForProject(tutorialId: Long) = triageOcrDelegate.indexOcrForProject(tutorialId)
    fun redactSensitiveTextOnStep(step: TutorialStepEntity, style: RedactionStyle = RedactionStyle.PIXELATE) =
        triageOcrDelegate.redactSensitiveTextOnStep(step, style)

    // PDF repository and import delegations
    fun scanTutorialPdfRepo() = pdfRepoDelegate.scanPdfRepo()
    fun scanTutorialPdfRepo(folderFilterUri: String?) = pdfRepoDelegate.scanPdfRepo(folderFilterUri)
    fun inspectPdfFromUri(
        uri: Uri,
        mode: PdfExtractionMode = PdfExtractionMode.SMART_HYBRID,
        navigateToTutorials: Boolean = false,
    ) = pdfRepoDelegate.inspectFromUri(uri, mode, navigateToTutorials)
    fun inspectPdfFromWorkspaceArtifact(
        artifact: WorkspaceArtifactEntity,
        mode: PdfExtractionMode = PdfExtractionMode.SMART_HYBRID,
        navigateToTutorials: Boolean = true,
    ) = pdfRepoDelegate.inspectFromWorkspaceArtifact(artifact, mode, navigateToTutorials)
    fun inspectPdfFromRepoEntry(entry: PdfRepoEntry) = pdfRepoDelegate.inspectFromRepoEntry(entry)
    fun reextractPdfWithMode(newMode: PdfExtractionMode) = pdfRepoDelegate.reextractWithMode(newMode)
    fun commitPdfImport(
        inspection: PdfImportInspection,
        selectedItemIds: Set<String>,
        targetTitle: String,
        targetAppName: String,
        resolution: PdfImportConflictResolution,
    ) = pdfRepoDelegate.commitImport(inspection, selectedItemIds, targetTitle, targetAppName, resolution)
    fun dismissPdfImportInspection() = pdfRepoDelegate.dismissInspection()
}
