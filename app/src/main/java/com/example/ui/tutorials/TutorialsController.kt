package com.example.ui.tutorials

import android.app.Application
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import com.example.capture.CaptureConsentMode
import com.example.capture.OcrExtractionResult
import com.example.capture.RedactionStyle
import com.example.capture.SmartCaptureConfig
import com.example.capture.TitleCardStyle
import com.example.capture.TutorialCaptureController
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
import com.example.ui.viewmodel.SlideMapLayer
import com.example.ui.viewmodel.SlideReviewLayersState
import com.example.ui.viewmodel.TutorialUiState
import com.example.ui.viewmodel.UiMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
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
    private val _reviewLayers = MutableStateFlow(SlideReviewLayersState())
    private val _collapsedHeadingUids = MutableStateFlow<Set<String>>(emptySet())
    private val _activeScopeHeadingUid = MutableStateFlow<String?>(null)
    private val _showFlatFilteredMatches = MutableStateFlow(false)

    private val mediaImportDelegate = TutorialMediaImportDelegate(
        scope = scope,
        repository = repository,
        tutorialRepository = tutorialRepository,
        onSelectedStepIdChanged = { _selectedTutorialStepId.value = it },
        emitMessage = emitMessage,
    )

    private val liveCaptureDelegate = TutorialLiveCaptureDelegate(
        application = application,
        scope = scope,
        repository = repository,
        tutorialRepository = tutorialRepository,
        onNavigateToTutorials = onNavigateToTutorials,
        onSelectedProjectIdChanged = { _selectedTutorialId.value = it },
        emitMessage = emitMessage,
    )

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

    private val cutoutsDelegate = TutorialCutoutsDelegate(
        scope = scope,
        tutorialRepository = tutorialRepository,
        allStepsProvider = { uiState.value.allSteps },
        persistedConfigFlow = repository.subjectCutoutConfigPreference,
        onPersistConfig = { cfg -> repository.setSubjectCutoutConfig(cfg) },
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
        mediaImportDelegate.isImporting,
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

    private val outlineViewMetaFlow = combine(
        _collapsedHeadingUids,
        _activeScopeHeadingUid,
        _showFlatFilteredMatches,
    ) { collapsed, scopeUid, flat ->
        Triple(collapsed, scopeUid, flat)
    }

    override val uiState: StateFlow<TutorialUiState> = combine(
        baseTutorialUiStateFlow,
        TutorialCaptureController.state,
        exportDelegate.stateFlow,
        triageOcrDelegate.stateFlow,
        combine(
            combine(pdfRepoDelegate.stateFlow, outlineViewMetaFlow) { repo, outline -> repo to outline },
            combine(cutoutsDelegate.stateFlow, _reviewLayers) { cutout, layers -> cutout to layers },
        ) { repoAndOutline, cutoutAndLayers -> repoAndOutline to cutoutAndLayers },
    ) { base, liveCapture, exportMeta, smartMeta, (repoAndOutline, cutoutAndLayers) ->
        val (repoMeta, outlineMeta) = repoAndOutline
        val (cutoutMeta, reviewLayers) = cutoutAndLayers
        val (collapsedUids, scopeUid, flatMode) = outlineMeta
        val validScopeUid = scopeUid?.takeIf { uid -> base.selectedProjectSteps.any { it.stepUid == uid } }
        val effectiveLiveCapture = if (!liveCapture.isActive && base.selectedProject != null) {
            liveCapture.copy(intervalMs = base.selectedProject.captureIntervalMs)
        } else {
            liveCapture
        }
        base.copy(
            liveCapture = effectiveLiveCapture,
            reviewLayers = reviewLayers,
            isSlideshowOpen = exportMeta.isSlideshowOpen,
            openSlideshowIn3D = exportMeta.openSlideshowIn3D,
            isExporting = exportMeta.isExporting,
            exportOptions = exportMeta.exportOptions,
            exportResult = exportMeta.exportResult,
            stepSearchQuery = smartMeta.searchQuery,
            levelFilterMin = smartMeta.levelFilterMin,
            levelFilterMax = smartMeta.levelFilterMax,
            collapsedHeadingUids = collapsedUids,
            activeScopeHeadingUid = validScopeUid,
            showFlatFilteredMatches = flatMode,
            isRunningTriage = smartMeta.isRunningTriage,
            triageProgressText = smartMeta.triageProgressText,
            triageReport = smartMeta.triageReport,
            isIndexingOcr = smartMeta.isIndexingOcr,
            ocrProgressText = smartMeta.ocrProgressText,
            isDetectingSafeZones = smartMeta.safeZone.isDetecting,
            safeZoneProgressDone = smartMeta.safeZone.progressDone,
            safeZoneProgressTotal = smartMeta.safeZone.progressTotal,
            safeZoneProgressText = smartMeta.safeZone.progressText,
            lastSafeZoneSummary = smartMeta.safeZone.lastSummary,
            lastExcludedStepIdsForUndo = smartMeta.lastExcludedIds,
            isRedactingStep = smartMeta.isRedactingStep,
            isCroppingBorders = smartMeta.isCroppingBorders,
            cropBordersProgressText = smartMeta.cropBordersProgressText,
            cutoutConfig = cutoutMeta.config,
            isDetectingCutouts = cutoutMeta.isDetecting,
            cutoutProgressDone = cutoutMeta.progressDone,
            cutoutProgressTotal = cutoutMeta.progressTotal,
            cutoutProgressText = cutoutMeta.progressText,
            lastCutoutSummary = cutoutMeta.lastSummary,
            rejectedCutoutsByStep = cutoutMeta.rejectedByStep,
            cachedCutoutMaskStepIds = cutoutMeta.cachedMaskStepIds,
            cutoutUndoStepIds = cutoutMeta.undoStepIds,
            cutoutRedoStepIds = cutoutMeta.redoStepIds,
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
        _activeScopeHeadingUid.value = null
        val project = uiState.value.projects.firstOrNull { it.id == projectId }
        if (project != null && !TutorialCaptureController.state.value.isActive) {
            TutorialCaptureController.setIntervalMs(project.captureIntervalMs)
        }
    }

    fun selectTutorialStep(stepId: Long) {
        _selectedTutorialStepId.value = stepId
    }

    fun toggleSlideReviewLayer(layer: SlideMapLayer) {
        _reviewLayers.update { current ->
            current.withVisibility(layer, visible = !current.isVisible(layer))
        }
    }

    fun setSlideReviewLayerVisible(layer: SlideMapLayer, visible: Boolean) {
        _reviewLayers.update { current ->
            current.withVisibility(layer, visible = visible)
        }
    }

    fun selectActiveSlideReviewLayer(layer: SlideMapLayer) {
        _reviewLayers.update { current ->
            current.selectingLayer(layer)
        }
    }

    fun setSlideReviewDimBackdrop(dimmed: Boolean) {
        _reviewLayers.update { current ->
            current.copy(dimSpotlightBackdrop = dimmed)
        }
    }

    fun setSlideReviewAllLayersVisible(visible: Boolean) {
        _reviewLayers.update { current ->
            current.withAllVisible(visible)
        }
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

    fun importTutorialScreenshots(tutorialId: Long, uris: List<Uri>) =
        mediaImportDelegate.importTutorialScreenshots(tutorialId, uris)

    fun addWorkspaceArtifactToTutorial(tutorialId: Long, artifact: WorkspaceArtifactEntity) =
        mediaImportDelegate.addWorkspaceArtifactToTutorial(tutorialId, artifact)

    suspend fun saveCameraStreamFrameStep(
        tutorialId: Long,
        bitmap: Bitmap,
        note: String,
        outputFormat: FrameOutputFormat = FrameOutputFormat.PNG,
    ): TutorialStepEntity? = mediaImportDelegate.saveCameraStreamFrameStep(
        tutorialId = tutorialId,
        bitmap = bitmap,
        note = note,
        outputFormat = outputFormat,
    )

    suspend fun saveVideoFrameStep(
        tutorialId: Long,
        bitmap: Bitmap,
        timestampMs: Long,
        videoName: String,
        outputFormat: FrameOutputFormat = FrameOutputFormat.PNG,
    ): TutorialStepEntity? = mediaImportDelegate.saveVideoFrameStep(
        tutorialId = tutorialId,
        bitmap = bitmap,
        timestampMs = timestampMs,
        videoName = videoName,
        outputFormat = outputFormat,
    )

    fun recordInputSourceHandoff(sourceLabel: String, actionLabel: String, artifactName: String) =
        mediaImportDelegate.recordInputSourceHandoff(sourceLabel, actionLabel, artifactName)

    fun importTutorialSafImages(tutorialId: Long, uris: List<Uri>) =
        mediaImportDelegate.importTutorialSafImages(tutorialId, uris)

    fun pasteClipboardImageIntoTutorial(context: Context, tutorialId: Long) =
        mediaImportDelegate.pasteClipboardImageIntoTutorial(context, tutorialId)

    fun addTitleCardToTutorial(
        tutorialId: Long,
        headline: String,
        body: String,
        badgeLabel: String,
        style: TitleCardStyle,
        outlineLevel: Int = 0,
        isDivider: Boolean = false,
    ) = mediaImportDelegate.addTitleCardToTutorial(
        tutorialId = tutorialId,
        headline = headline,
        body = body,
        badgeLabel = badgeLabel,
        style = style,
        outlineLevel = outlineLevel,
        isDivider = isDivider,
    )

    fun emitTutorialSnackbar(text: String) {
        emitMessage(UiMessage.Snackbar(text))
    }

    fun saveTutorialStep(
        step: TutorialStepEntity,
        stepTitle: String,
        actionInstruction: String,
        isIncluded: Boolean,
        focusRect: NormalizedFocusRect? = NormalizedFocusRect.fromStep(step),
        level: Int = step.level,
        outlineLevel: Int = step.outlineLevel,
        isDivider: Boolean = step.isDivider,
        spatialDx: Int = step.spatialDx,
        spatialDy: Int = step.spatialDy,
        spatialDz: Int = step.spatialDz,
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
                level = level,
                outlineLevel = outlineLevel,
                isDivider = isDivider,
                spatialDx = spatialDx,
                spatialDy = spatialDy,
                spatialDz = spatialDz,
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

    fun updateTutorialStepOutline(
        step: TutorialStepEntity,
        outlineLevel: Int,
        isDivider: Boolean = step.isDivider,
    ) {
        scope.launch {
            tutorialRepository.updateStepOutline(
                tutorialId = step.tutorialId,
                stepId = step.id,
                outlineLevel = outlineLevel,
                isDivider = isDivider,
            )
        }
    }

    fun updateTutorialStepSpatial(
        step: TutorialStepEntity,
        dx: Int,
        dy: Int,
        dz: Int,
        touchParentProject: Boolean = true,
    ) {
        scope.launch {
            tutorialRepository.updateStepSpatialOffset(
                tutorialId = step.tutorialId,
                stepId = step.id,
                dx = dx,
                dy = dy,
                dz = dz,
                touchParentProject = touchParentProject,
            )
        }
    }

    fun resetProjectSpatialOffsets(tutorialId: Long) {
        scope.launch {
            tutorialRepository.resetProjectSpatialOffsets(tutorialId)
            emitMessage(UiMessage.Snackbar("Reset 3D positions to (0, 0, 0)"))
        }
    }

    fun toggleHeadingCollapsed(stepUid: String) {
        val current = _collapsedHeadingUids.value
        _collapsedHeadingUids.value = if (stepUid in current) current - stepUid else current + stepUid
    }

    fun expandAllHeadings() {
        _collapsedHeadingUids.value = emptySet()
    }

    fun collapseAllHeadings(steps: List<TutorialStepEntity>) {
        _collapsedHeadingUids.value = steps
            .filter { com.example.capture.SlideOutline.isHeading(it.outlineLevel) }
            .map { it.stepUid }
            .toSet()
    }

    fun setOutlineScopeHeading(stepUid: String?) {
        _activeScopeHeadingUid.value = stepUid
    }

    fun setOutlineFlatMatchesOnly(flatOnly: Boolean) {
        _showFlatFilteredMatches.value = flatOnly
    }

    fun moveTutorialStep(tutorialId: Long, stepId: Long, delta: Int) {
        scope.launch {
            tutorialRepository.moveStep(tutorialId, stepId, delta)
        }
    }

    fun moveTutorialStepSubtree(tutorialId: Long, stepId: Long, delta: Int) {
        scope.launch {
            tutorialRepository.moveStepSubtree(tutorialId, stepId, delta)
        }
    }

    fun deleteTutorialStep(step: TutorialStepEntity) {
        scope.launch {
            val previousSteps = uiState.value.selectedProjectSteps
                .ifEmpty { uiState.value.allSteps.filter { it.tutorialId == step.tutorialId }.sortedBy { it.orderIndex } }
            val currentSelectedId = _selectedTutorialStepId.value
            val wasSelected = currentSelectedId == step.id ||
                (currentSelectedId == null && previousSteps.firstOrNull()?.id == step.id)
            val remaining = tutorialRepository.deleteStep(step)
            if (wasSelected) {
                _selectedTutorialStepId.value = resolveNextStepIdAfterDelete(
                    previousSteps = previousSteps,
                    deletedIds = setOf(step.id),
                    remaining = remaining,
                )
            }
            if (_activeScopeHeadingUid.value == step.stepUid) {
                _activeScopeHeadingUid.value = null
            }
            emitMessage(UiMessage.Snackbar("Removed step from tutorial"))
        }
    }

    fun deleteTutorialHeadingKeepSlides(step: TutorialStepEntity) {
        scope.launch {
            val previousSteps = uiState.value.selectedProjectSteps
                .ifEmpty { uiState.value.allSteps.filter { it.tutorialId == step.tutorialId }.sortedBy { it.orderIndex } }
            val currentSelectedId = _selectedTutorialStepId.value
            val wasSelected = currentSelectedId == step.id ||
                (currentSelectedId == null && previousSteps.firstOrNull()?.id == step.id)
            val remaining = tutorialRepository.deleteHeadingKeepSlides(step)
            if (wasSelected) {
                _selectedTutorialStepId.value = resolveNextStepIdAfterDelete(
                    previousSteps = previousSteps,
                    deletedIds = setOf(step.id),
                    remaining = remaining,
                )
            }
            if (_activeScopeHeadingUid.value == step.stepUid) {
                _activeScopeHeadingUid.value = null
            }
            emitMessage(UiMessage.Snackbar("Removed heading and kept nested slides"))
        }
    }

    fun deleteTutorialSubtree(step: TutorialStepEntity) {
        scope.launch {
            val previousSteps = uiState.value.selectedProjectSteps
                .ifEmpty { uiState.value.allSteps.filter { it.tutorialId == step.tutorialId }.sortedBy { it.orderIndex } }
            val currentSelectedId = _selectedTutorialStepId.value
            val remaining = tutorialRepository.deleteSubtree(step)
            val remainingIds = remaining.mapTo(HashSet()) { it.id }
            val deletedIds = previousSteps.map { it.id }.filterNotTo(HashSet()) { it in remainingIds }
                .ifEmpty { setOf(step.id) }
            val wasSelectionDeleted = (currentSelectedId != null && currentSelectedId !in remainingIds) ||
                (currentSelectedId == null && previousSteps.firstOrNull()?.id in deletedIds)
            if (wasSelectionDeleted) {
                _selectedTutorialStepId.value = resolveNextStepIdAfterDelete(
                    previousSteps = previousSteps,
                    deletedIds = deletedIds,
                    remaining = remaining,
                )
            }
            if (_activeScopeHeadingUid.value == step.stepUid) {
                _activeScopeHeadingUid.value = null
            }
            emitMessage(UiMessage.Snackbar("Deleted section branch"))
        }
    }

    fun setTutorialSubtreeIncluded(tutorialId: Long, rootStepId: Long, isIncluded: Boolean) {
        scope.launch {
            val count = tutorialRepository.setSubtreeIncluded(tutorialId, rootStepId, isIncluded)
            val label = if (isIncluded) "Included" else "Hidden"
            emitMessage(UiMessage.Snackbar("$label $count slide(s) in section"))
        }
    }

    fun shiftTutorialSubtreeOutlineLevel(tutorialId: Long, rootStepId: Long, delta: Int) {
        scope.launch {
            val count = tutorialRepository.shiftSubtreeOutlineLevel(tutorialId, rootStepId, delta)
            if (count > 0) {
                emitMessage(UiMessage.Snackbar("Shifted $count heading(s)"))
            }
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

    fun handleIncomingIntent(intent: Intent?) = liveCaptureDelegate.handleIncomingIntent(intent)
    fun setCaptureConsentMode(mode: CaptureConsentMode) = liveCaptureDelegate.setCaptureConsentMode(mode)
    fun setSmartCaptureConfig(config: SmartCaptureConfig) = liveCaptureDelegate.setSmartCaptureConfig(config)
    fun createScreenCaptureConsentIntent(context: Context, mode: CaptureConsentMode): Intent =
        liveCaptureDelegate.createScreenCaptureConsentIntent(context, mode)
    fun startLiveCaptureWithResult(
        resultCode: Int,
        data: Intent?,
        preferredTutorialId: Long?,
        consentMode: CaptureConsentMode,
    ) = liveCaptureDelegate.startLiveCaptureWithResult(resultCode, data, preferredTutorialId, consentMode)
    fun snapLiveCaptureNow() = liveCaptureDelegate.snapLiveCaptureNow()
    fun togglePauseLiveCapture() = liveCaptureDelegate.togglePauseLiveCapture()
    fun stopLiveCapture() = liveCaptureDelegate.stopLiveCapture()
    fun requestAddQuickSettingsTile(context: Context) = liveCaptureDelegate.requestAddQuickSettingsTile(context)

    // Export, slideshow, and patch benchmark delegations
    fun openSlideshow() = exportDelegate.openSlideshow()
    fun openSlideshowIn3D() = exportDelegate.openSlideshowIn3D()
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
    fun setTutorialLevelFilterRange(minLevel: Int, maxLevel: Int) =
        triageOcrDelegate.setLevelFilterRange(minLevel, maxLevel)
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
    fun detectSafeZonesForProject(
        tutorialId: Long,
        overwriteExisting: Boolean = false,
        overwriteManual: Boolean = false,
    ) = triageOcrDelegate.detectSafeZonesForProject(tutorialId, overwriteExisting, overwriteManual)
    fun cancelSafeZoneBatch() = triageOcrDelegate.cancelSafeZoneBatch()
    fun clearSafeZoneSummary() = triageOcrDelegate.clearSafeZoneSummary()
    fun detectSafeZoneForStep(step: TutorialStepEntity) = triageOcrDelegate.detectSafeZoneForStep(step)
    fun cropBordersForProject(tutorialId: Long) = triageOcrDelegate.cropBordersForProject(tutorialId)
    fun cropBordersForStep(step: TutorialStepEntity) = triageOcrDelegate.cropBordersForStep(step)
    fun updateTutorialStepSafeZone(
        step: TutorialStepEntity,
        safeZone: NormalizedFocusRect?,
        extraSafeZones: List<NormalizedFocusRect>? = null,
        filterOverlaps: Boolean = (extraSafeZones == null),
    ) = triageOcrDelegate.updateStepSafeZoneManual(step, safeZone, extraSafeZones, filterOverlaps)
    fun updateTutorialStepLevel(step: TutorialStepEntity, level: Int) =
        triageOcrDelegate.updateStepLevel(step, level)
    fun redactSensitiveTextOnStep(step: TutorialStepEntity, style: RedactionStyle = RedactionStyle.PIXELATE) =
        triageOcrDelegate.redactSensitiveTextOnStep(step, style)

    // Subject cutout segmentation delegations (offline ML Kit)
    fun updateCutoutConfig(config: com.example.capture.SubjectCutoutConfig) =
        cutoutsDelegate.updateConfig(config)
    fun detectCutoutsForStep(step: TutorialStepEntity, forceRerunMlKit: Boolean = false) =
        cutoutsDelegate.detectCutoutsForStep(step, forceRerunMlKit)
    fun detectCutoutsForProject(tutorialId: Long, overwriteExisting: Boolean = false) =
        cutoutsDelegate.detectCutoutsForProject(tutorialId, overwriteExisting)
    fun cancelCutoutBatch() = cutoutsDelegate.cancelBatch()
    fun clearCutoutSummary() = cutoutsDelegate.clearSummary()
    fun restoreRejectedCutoutCandidate(step: TutorialStepEntity, rawIndex: Int) =
        cutoutsDelegate.restoreRejectedCandidate(step, rawIndex)
    fun renameCutout(step: TutorialStepEntity, cutoutId: String, newLabel: String) =
        cutoutsDelegate.renameCutout(step, cutoutId, newLabel)
    fun applyCutoutBrushStroke(
        step: TutorialStepEntity,
        cutoutId: String,
        strokePoints: List<com.example.capture.CutoutPoint>,
        brushRadiusNorm: Float,
        isErase: Boolean,
    ) = cutoutsDelegate.applyBrushStrokeOnCutout(step, cutoutId, strokePoints, brushRadiusNorm, isErase)
    fun undoCutoutEdit(step: TutorialStepEntity) = cutoutsDelegate.undoCutoutEdit(step)
    fun redoCutoutEdit(step: TutorialStepEntity) = cutoutsDelegate.redoCutoutEdit(step)
    fun removeCutoutFromStep(step: TutorialStepEntity, cutoutId: String) =
        cutoutsDelegate.removeCutoutFromStep(step, cutoutId)
    fun clearCutoutsForStep(step: TutorialStepEntity) =
        cutoutsDelegate.clearCutoutsForStep(step)
    fun quickExportSubjectCutoutsZip(project: TutorialProjectEntity) {
        val cfg = uiState.value.cutoutConfig
        val options = uiState.value.exportOptions.copy(
            exportFormat = com.example.data.export.TutorialExportFormat.SUBJECT_CUTOUTS_ZIP,
            cutoutWebpMode = cfg.webpMode,
            cutoutConfidenceThreshold = cfg.confidenceThreshold,
            cutoutConfig = cfg,
            minLevel = 0,
            maxLevel = 100,
        )
        exportDelegate.exportSlideshow(project, options)
    }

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

/**
 * Selects the next available slide after deleting one or more slides:
 * prefers the slide that moves into the deleted slot, otherwise falls back
 * to the previous slide (new last slide), or null when the deck is empty.
 */
internal fun resolveNextStepIdAfterDelete(
    previousSteps: List<TutorialStepEntity>,
    deletedIds: Set<Long>,
    remaining: List<TutorialStepEntity>,
): Long? {
    if (remaining.isEmpty()) return null
    val firstDeletedIndex = previousSteps.indexOfFirst { it.id in deletedIds }
    if (firstDeletedIndex < 0) return remaining.firstOrNull()?.id
    return remaining.getOrNull(firstDeletedIndex)?.id ?: remaining.lastOrNull()?.id
}
