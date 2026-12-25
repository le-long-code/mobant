package com.example.ui.tutorials

import com.example.capture.SubjectCutoutBatchSummary
import com.example.capture.SubjectCutoutConfig
import com.example.capture.SubjectCutoutMath
import com.example.capture.SubjectCutoutStatus
import com.example.capture.SubjectSegmentationEngine
import com.example.data.local.TutorialStepEntity
import com.example.data.repository.TutorialRepository
import com.example.ui.viewmodel.UiMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

internal data class SubjectCutoutUiMeta(
    val config: SubjectCutoutConfig,
    val isDetecting: Boolean,
    val progressDone: Int,
    val progressTotal: Int,
    val progressText: String,
    val lastSummary: SubjectCutoutBatchSummary?,
)

/**
 * Focused delegate owning offline Google ML Kit multi-subject segmentation runs,
 * confidence threshold & stray-edge filtering config, single-slide & cancellable
 * deck-wide Kotlin Coroutine batch loops, and cutout deletion/cleanup.
 */
internal class TutorialCutoutsDelegate(
    private val scope: CoroutineScope,
    private val tutorialRepository: TutorialRepository,
    private val allStepsProvider: () -> List<TutorialStepEntity>,
    private val emitMessage: (UiMessage) -> Unit,
) {
    private val _config = MutableStateFlow(SubjectCutoutConfig())
    private val _isDetecting = MutableStateFlow(false)
    private val _progressDone = MutableStateFlow(0)
    private val _progressTotal = MutableStateFlow(0)
    private val _progressText = MutableStateFlow("")
    private val _lastSummary = MutableStateFlow<SubjectCutoutBatchSummary?>(null)
    private var batchJob: Job? = null

    val stateFlow: Flow<SubjectCutoutUiMeta> = combine(
        _config,
        _isDetecting,
        combine(_progressDone, _progressTotal) { done, total -> done to total },
        _progressText,
        _lastSummary,
    ) { cfg, detecting, (done, total), text, summary ->
        SubjectCutoutUiMeta(
            config = cfg,
            isDetecting = detecting,
            progressDone = done,
            progressTotal = total,
            progressText = text,
            lastSummary = summary,
        )
    }

    fun updateConfig(config: SubjectCutoutConfig) {
        _config.value = config.normalized()
    }

    fun clearSummary() {
        _lastSummary.value = null
    }

    fun cancelBatch() {
        batchJob?.cancel()
    }

    fun detectCutoutsForStep(step: TutorialStepEntity) {
        if (_isDetecting.value) return
        val cfg = _config.value.normalized()
        val previousCutouts = SubjectCutoutMath.decodeCutoutRecords(step.subjectCutoutsJson)
        scope.launch {
            _isDetecting.value = true
            _progressDone.value = 0
            _progressTotal.value = 1
            _progressText.value = "Extracting cutouts on Step ${step.orderIndex + 1}…"
            try {
                val sessionFolder = tutorialRepository.getProjectSessionFolder(step.tutorialId)
                if (sessionFolder == null) {
                    emitMessage(UiMessage.Snackbar("Unable to locate tutorial folder for cutouts"))
                    return@launch
                }
                val file = tutorialRepository.storageEngine.resolveFile(step.imageRelativePath)
                val result = SubjectSegmentationEngine.extractCutoutsFromFile(
                    sourceFile = file,
                    stepId = step.id,
                    config = cfg,
                    saveCutoutWebp = { fileName, bytes ->
                        tutorialRepository.saveCutoutWebpBytes(sessionFolder, fileName, bytes)
                    },
                )
                if (result.ocrTextToPersist != null && result.ocrStatusToPersist != null &&
                    step.ocrStatus != "DONE" && step.ocrStatus != "EMPTY"
                ) {
                    tutorialRepository.updateStepOcr(step.id, result.ocrTextToPersist, result.ocrStatusToPersist)
                }
                if (result.status == SubjectCutoutStatus.MODEL_PENDING || result.status == SubjectCutoutStatus.FAILED) {
                    tutorialRepository.updateStepSubjectCutouts(
                        tutorialId = step.tutorialId,
                        stepId = step.id,
                        cutouts = previousCutouts,
                        status = result.status,
                    )
                    emitMessage(UiMessage.Snackbar(result.errorMessage ?: "Subject segmentation failed"))
                    return@launch
                }
                tutorialRepository.updateStepSubjectCutouts(
                    tutorialId = step.tutorialId,
                    stepId = step.id,
                    cutouts = result.cutouts,
                    status = result.status,
                    previousCutoutsToDelete = previousCutouts,
                    touchParentProject = true,
                )
                val msg = if (result.cutouts.isNotEmpty()) {
                    val droppedNote = if (result.droppedStrayCount > 0) " • ${result.droppedStrayCount} stray dropped" else ""
                    "Extracted ${result.cutouts.size} cutout(s) (≥ ${(cfg.confidenceThreshold * 100).toInt()}%$droppedNote)"
                } else {
                    val droppedNote = if (result.droppedStrayCount > 0) " (${result.droppedStrayCount} stray filtered out)" else ""
                    "No subjects met threshold ${(cfg.confidenceThreshold * 100).toInt()}%$droppedNote"
                }
                emitMessage(UiMessage.Snackbar(msg))
            } finally {
                _isDetecting.value = false
                _progressText.value = ""
            }
        }
    }

    /**
     * Runs Google ML Kit multi-subject segmentation sequentially inside a cancellable
     * Kotlin Coroutine loop across qualifying slides, reusing a single segmenter instance
     * for memory efficiency and closing it deterministically in `finally`.
     */
    fun detectCutoutsForProject(
        tutorialId: Long,
        overwriteExisting: Boolean = false,
    ) {
        if (_isDetecting.value) return
        val projectSteps = allStepsProvider()
            .filter { it.tutorialId == tutorialId }
            .sortedBy { it.orderIndex }
        if (projectSteps.isEmpty()) {
            emitMessage(UiMessage.Snackbar("Add slides before running Subject Cutouts"))
            return
        }
        val targets = projectSteps.filter { step ->
            if (!step.isIncluded) return@filter false
            if (overwriteExisting) true else step.subjectCutoutStatus != SubjectCutoutStatus.DONE
        }
        val skippedCount = (projectSteps.size - targets.size).coerceAtLeast(0)
        if (targets.isEmpty()) {
            emitMessage(UiMessage.Snackbar("All included slides already have subject cutouts"))
            return
        }

        val cfg = _config.value.normalized()
        batchJob = scope.launch {
            _isDetecting.value = true
            _progressDone.value = 0
            _progressTotal.value = targets.size
            _progressText.value = "Extracting cutouts 0/${targets.size}…"
            _lastSummary.value = null

            val sessionFolder = tutorialRepository.getProjectSessionFolder(tutorialId)
            if (sessionFolder == null) {
                _isDetecting.value = false
                _progressText.value = ""
                emitMessage(UiMessage.Snackbar("Unable to locate tutorial session folder"))
                return@launch
            }

            val sharedSegmenter = runCatching { SubjectSegmentationEngine.createClient() }.getOrNull()
            var processed = 0
            var slidesWithCutouts = 0
            var totalCutoutsSaved = 0
            var droppedStrayCount = 0
            var emptyCount = 0
            var failedCount = 0
            var modelPendingCount = 0
            var wasCancelled = false

            try {
                for (step in targets) {
                    coroutineContext.ensureActive()
                    _progressText.value = "Extracting cutouts ${processed + 1}/${targets.size}…"
                    val file = tutorialRepository.storageEngine.resolveFile(step.imageRelativePath)
                    val previousCutouts = SubjectCutoutMath.decodeCutoutRecords(step.subjectCutoutsJson)
                    val result = SubjectSegmentationEngine.extractCutoutsFromFile(
                        sourceFile = file,
                        stepId = step.id,
                        config = cfg,
                        existingSegmenter = sharedSegmenter,
                        saveCutoutWebp = { fileName, bytes ->
                            tutorialRepository.saveCutoutWebpBytes(sessionFolder, fileName, bytes)
                        },
                    )
                    coroutineContext.ensureActive()

                    if (result.ocrTextToPersist != null && result.ocrStatusToPersist != null &&
                        step.ocrStatus != "DONE" && step.ocrStatus != "EMPTY"
                    ) {
                        tutorialRepository.updateStepOcr(step.id, result.ocrTextToPersist, result.ocrStatusToPersist)
                    }

                    when (result.status) {
                        SubjectCutoutStatus.DONE -> {
                            tutorialRepository.updateStepSubjectCutouts(
                                tutorialId = tutorialId,
                                stepId = step.id,
                                cutouts = result.cutouts,
                                status = SubjectCutoutStatus.DONE,
                                previousCutoutsToDelete = previousCutouts,
                                touchParentProject = false,
                            )
                            slidesWithCutouts++
                            totalCutoutsSaved += result.cutouts.size
                            droppedStrayCount += result.droppedStrayCount
                        }
                        SubjectCutoutStatus.EMPTY -> {
                            tutorialRepository.updateStepSubjectCutouts(
                                tutorialId = tutorialId,
                                stepId = step.id,
                                cutouts = emptyList(),
                                status = SubjectCutoutStatus.EMPTY,
                                previousCutoutsToDelete = previousCutouts,
                                touchParentProject = false,
                            )
                            emptyCount++
                            droppedStrayCount += result.droppedStrayCount
                        }
                        SubjectCutoutStatus.MODEL_PENDING -> {
                            tutorialRepository.updateStepSubjectCutouts(
                                tutorialId = tutorialId,
                                stepId = step.id,
                                cutouts = previousCutouts,
                                status = SubjectCutoutStatus.MODEL_PENDING,
                                touchParentProject = false,
                            )
                            modelPendingCount++
                            // Fail fast on remaining slides if Play Services model isn't cached yet
                            processed++
                            _progressDone.value = processed
                            break
                        }
                        else -> {
                            failedCount++
                        }
                    }
                    processed++
                    _progressDone.value = processed
                }
            } catch (_: CancellationException) {
                wasCancelled = true
            } finally {
                if (sharedSegmenter != null) {
                    runCatching { sharedSegmenter.close() }
                }
                _isDetecting.value = false
                _progressText.value = ""
                batchJob = null
                val summary = SubjectCutoutBatchSummary(
                    processedCount = processed,
                    slidesWithCutouts = slidesWithCutouts,
                    totalCutoutsSaved = totalCutoutsSaved,
                    droppedStrayCount = droppedStrayCount,
                    emptyCount = emptyCount,
                    skippedCount = skippedCount,
                    failedCount = failedCount,
                    modelPendingCount = modelPendingCount,
                    cancelled = wasCancelled,
                )
                _lastSummary.value = summary
                val detail = buildString {
                    if (modelPendingCount > 0) {
                        append("ML Kit model downloading via Play Services — retry once cached")
                    } else {
                        append(if (wasCancelled) "Cancelled after $processed/${targets.size}: " else "Cutouts done: ")
                        append("$totalCutoutsSaved cutout(s) on $slidesWithCutouts slide(s)")
                        if (droppedStrayCount > 0) append(" • $droppedStrayCount stray dropped")
                        if (emptyCount > 0) append(" • $emptyCount empty")
                        if (failedCount > 0) append(" • $failedCount failed")
                    }
                }
                emitMessage(UiMessage.Snackbar(detail))
            }
        }
    }

    fun removeCutoutFromStep(step: TutorialStepEntity, cutoutId: String) {
        val current = SubjectCutoutMath.decodeCutoutRecords(step.subjectCutoutsJson)
        val removed = current.firstOrNull { it.id == cutoutId } ?: return
        val remaining = current.filterNot { it.id == cutoutId }
        scope.launch {
            tutorialRepository.updateStepSubjectCutouts(
                tutorialId = step.tutorialId,
                stepId = step.id,
                cutouts = remaining,
                status = if (remaining.isNotEmpty()) SubjectCutoutStatus.DONE else SubjectCutoutStatus.NONE,
                previousCutoutsToDelete = listOf(removed),
                touchParentProject = true,
            )
            emitMessage(UiMessage.Snackbar("Removed subject cutout"))
        }
    }

    fun clearCutoutsForStep(step: TutorialStepEntity) {
        val current = SubjectCutoutMath.decodeCutoutRecords(step.subjectCutoutsJson)
        if (current.isEmpty() && step.subjectCutoutStatus.isEmpty()) return
        scope.launch {
            tutorialRepository.updateStepSubjectCutouts(
                tutorialId = step.tutorialId,
                stepId = step.id,
                cutouts = emptyList(),
                status = SubjectCutoutStatus.NONE,
                previousCutoutsToDelete = current,
                touchParentProject = true,
            )
            emitMessage(UiMessage.Snackbar("Cleared cutouts on Step ${step.orderIndex + 1}"))
        }
    }
}
