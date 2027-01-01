package com.example.ui.tutorials

import com.example.capture.SlideLevel
import com.example.data.export.RepoAssetEncoding
import com.example.data.export.TutorialExportFormat
import com.example.data.export.TutorialExportResult
import com.example.data.export.TutorialPatchBenchmarkReport
import com.example.data.export.TutorialPdfExportOptions
import com.example.data.local.TutorialProjectEntity
import com.example.data.local.TutorialStepEntity
import com.example.data.repository.TutorialRepository
import com.example.ui.viewmodel.UiMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

internal data class BenchmarkMetaSnapshot(
    val isBenchmarking: Boolean,
    val progressText: String,
    val report: TutorialPatchBenchmarkReport?,
    val isDialogOpen: Boolean,
)

internal data class ExportMetaSnapshot(
    val isSlideshowOpen: Boolean,
    val openSlideshowIn3D: Boolean,
    val isExporting: Boolean,
    val exportOptions: TutorialPdfExportOptions,
    val exportResult: TutorialExportResult?,
    val benchmark: BenchmarkMetaSnapshot,
)

/**
 * Focused delegate owning slideshow playback toggle, PDF/ZIP/Markdown export,
 * and patch-encoding benchmark runs for [TutorialsController].
 */
internal class TutorialExportBenchmarkDelegate(
    private val scope: CoroutineScope,
    private val tutorialRepository: TutorialRepository,
    private val selectedProjectStepsProvider: () -> List<TutorialStepEntity>,
    private val projectsProvider: () -> List<TutorialProjectEntity>,
    private val onSelectProjectId: (Long) -> Unit,
    private val emitMessage: (UiMessage) -> Unit,
) {
    private val _isSlideshowOpen = MutableStateFlow(false)
    private val _openSlideshowIn3D = MutableStateFlow(false)
    private val _isExportingTutorial = MutableStateFlow(false)
    private val _pdfExportOptions = MutableStateFlow(TutorialPdfExportOptions())
    private val _tutorialExportResult = MutableStateFlow<TutorialExportResult?>(null)
    private val _isBenchmarkingPatch = MutableStateFlow(false)
    private val _benchmarkProgressText = MutableStateFlow("")
    private val _patchBenchmarkReport = MutableStateFlow<TutorialPatchBenchmarkReport?>(null)
    private val _isBenchmarkDialogOpen = MutableStateFlow(false)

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

    private val slideshowStateFlow = combine(_isSlideshowOpen, _openSlideshowIn3D) { isOpen, in3D ->
        isOpen to in3D
    }

    val stateFlow: Flow<ExportMetaSnapshot> = combine(
        slideshowStateFlow,
        _isExportingTutorial,
        _pdfExportOptions,
        _tutorialExportResult,
        benchmarkMetaFlow,
    ) { slideshowState, isExporting, exportOptions, exportResult, benchmarkMeta ->
        ExportMetaSnapshot(
            isSlideshowOpen = slideshowState.first,
            openSlideshowIn3D = slideshowState.second,
            isExporting = isExporting,
            exportOptions = exportOptions,
            exportResult = exportResult,
            benchmark = benchmarkMeta,
        )
    }

    fun openSlideshow() {
        val includedSteps = selectedProjectStepsProvider().filter { it.isIncluded }
        if (includedSteps.isEmpty()) {
            emitMessage(UiMessage.Snackbar("Include at least 1 step to play the slideshow"))
            return
        }
        _openSlideshowIn3D.value = false
        _isSlideshowOpen.value = true
    }

    fun openSlideshowIn3D() {
        val includedSteps = selectedProjectStepsProvider().filter { it.isIncluded }
        if (includedSteps.isEmpty()) {
            emitMessage(UiMessage.Snackbar("Include at least 1 step to preview in 3D"))
            return
        }
        _openSlideshowIn3D.value = true
        _isSlideshowOpen.value = true
    }

    fun closeSlideshow() {
        _isSlideshowOpen.value = false
        _openSlideshowIn3D.value = false
    }

    fun updatePdfExportOptions(options: TutorialPdfExportOptions) {
        _pdfExportOptions.value = options
    }

    fun exportSlideshow(
        project: TutorialProjectEntity,
        options: TutorialPdfExportOptions = _pdfExportOptions.value,
    ) {
        if (_isExportingTutorial.value) return
        val includedSteps = selectedProjectStepsProvider().filter {
            it.isIncluded && SlideLevel.matchesRange(it.level, options.minLevel, options.maxLevel)
        }
        if (includedSteps.isEmpty()) {
            val msg = if (options.isLevelFiltered) {
                "No included slides match level range ${options.minLevel}–${options.maxLevel}"
            } else {
                "Include at least 1 step before exporting"
            }
            emitMessage(UiMessage.Snackbar(msg))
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
                    result.options.exportFormat == TutorialExportFormat.CROPPED_IMAGES_ZIP ->
                        "Exported Cropped ZIP (${result.croppedCount} cropped, ${result.fallbackFullImageCount} full) to /tutorials"
                    result.options.exportFormat == TutorialExportFormat.SUBJECT_CUTOUTS_ZIP ->
                        "Exported Cutouts ZIP (${result.cutoutCount} WebP cutout(s)) to /tutorials"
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

    fun exportProjectById(projectId: Long) {
        val project = projectsProvider().firstOrNull { it.id == projectId } ?: return
        onSelectProjectId(project.id)
        exportSlideshow(project, _pdfExportOptions.value.copy(embedRepoPayload = true))
    }

    fun clearExportResult() {
        _tutorialExportResult.value = null
    }

    fun runPatchBenchmark(project: TutorialProjectEntity) {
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
}
