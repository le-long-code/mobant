package com.example.ui.tutorials

import com.example.capture.CachedStepMaskData
import com.example.capture.CutoutPoint
import com.example.capture.RejectedCutoutCandidate
import com.example.capture.SubjectCutoutBatchSummary
import com.example.capture.SubjectCutoutConfig
import com.example.capture.SubjectCutoutMath
import com.example.capture.SubjectCutoutRecord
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
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal data class SubjectCutoutUiMeta(
    val config: SubjectCutoutConfig,
    val isDetecting: Boolean,
    val progressDone: Int,
    val progressTotal: Int,
    val progressText: String,
    val lastSummary: SubjectCutoutBatchSummary?,
    val rejectedByStep: Map<Long, List<RejectedCutoutCandidate>>,
    val cachedMaskStepIds: Set<Long>,
    val undoStepIds: Set<Long>,
    val redoStepIds: Set<Long>,
)

private data class CutoutHistorySnapshot(
    val cutouts: List<SubjectCutoutRecord>,
    val status: String,
)

/**
 * Focused delegate owning offline Google ML Kit multi-subject segmentation runs,
 * DataStore-persisted filter config, bounded in-memory mask cache for instant
 * live re-filtering & 1-tap restore of rejected candidates, undo/redo history,
 * rename/label editing, and interactive Keep/Erase brush refinement.
 */
internal class TutorialCutoutsDelegate(
    private val scope: CoroutineScope,
    private val tutorialRepository: TutorialRepository,
    private val allStepsProvider: () -> List<TutorialStepEntity>,
    private val persistedConfigFlow: Flow<SubjectCutoutConfig>? = null,
    private val onPersistConfig: (suspend (SubjectCutoutConfig) -> Unit)? = null,
    private val emitMessage: (UiMessage) -> Unit,
) {
    private val _config = MutableStateFlow(SubjectCutoutConfig())
    private val _isDetecting = MutableStateFlow(false)
    private val _progressDone = MutableStateFlow(0)
    private val _progressTotal = MutableStateFlow(0)
    private val _progressText = MutableStateFlow("")
    private val _lastSummary = MutableStateFlow<SubjectCutoutBatchSummary?>(null)
    private val _rejectedByStep = MutableStateFlow<Map<Long, List<RejectedCutoutCandidate>>>(emptyMap())
    private val _cachedStepIds = MutableStateFlow<Set<Long>>(emptySet())
    private val _undoStepIds = MutableStateFlow<Set<Long>>(emptySet())
    private val _redoStepIds = MutableStateFlow<Set<Long>>(emptySet())

    private var batchJob: Job? = null
    private val maskCache = object : LinkedHashMap<Long, CachedStepMaskData>(MAX_MASK_CACHE_ENTRIES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, CachedStepMaskData>?): Boolean {
            return size > MAX_MASK_CACHE_ENTRIES
        }
    }
    private val forcedRawIndicesByStep = mutableMapOf<Long, MutableSet<Int>>()
    private val undoStacks = mutableMapOf<Long, ArrayDeque<CutoutHistorySnapshot>>()
    private val redoStacks = mutableMapOf<Long, ArrayDeque<CutoutHistorySnapshot>>()

    init {
        if (persistedConfigFlow != null) {
            scope.launch {
                persistedConfigFlow.collect { stored ->
                    _config.value = stored.normalized()
                }
            }
        }
    }

    val stateFlow: Flow<SubjectCutoutUiMeta> = combine(
        combine(_config, _isDetecting, _progressDone) { cfg, detecting, done -> Triple(cfg, detecting, done) },
        combine(_progressTotal, _progressText, _lastSummary) { total, text, summary -> Triple(total, text, summary) },
        combine(_rejectedByStep, _cachedStepIds) { rejected, cached -> rejected to cached },
        combine(_undoStepIds, _redoStepIds) { undo, redo -> undo to redo },
    ) { (cfg, detecting, done), (total, text, summary), (rejected, cached), (undo, redo) ->
        SubjectCutoutUiMeta(
            config = cfg,
            isDetecting = detecting,
            progressDone = done,
            progressTotal = total,
            progressText = text,
            lastSummary = summary,
            rejectedByStep = rejected,
            cachedMaskStepIds = cached,
            undoStepIds = undo,
            redoStepIds = redo,
        )
    }

    fun updateConfig(config: SubjectCutoutConfig) {
        val normalized = config.normalized()
        _config.value = normalized
        if (onPersistConfig != null) {
            scope.launch { onPersistConfig.invoke(normalized) }
        }
    }

    fun clearSummary() {
        _lastSummary.value = null
    }

    fun cancelBatch() {
        batchJob?.cancel()
    }

    private fun pushUndoSnapshot(step: TutorialStepEntity, previous: List<SubjectCutoutRecord>) {
        val stack = undoStacks.getOrPut(step.id) { ArrayDeque() }
        stack.addLast(CutoutHistorySnapshot(previous, step.subjectCutoutStatus))
        while (stack.size > MAX_UNDO_PER_STEP) stack.removeFirst()
        redoStacks.remove(step.id)
        syncHistoryFlags()
    }

    private fun syncHistoryFlags() {
        _undoStepIds.value = undoStacks.filterValues { it.isNotEmpty() }.keys.toSet()
        _redoStepIds.value = redoStacks.filterValues { it.isNotEmpty() }.keys.toSet()
    }

    private fun storeMaskCache(stepId: Long, cache: CachedStepMaskData?, rejected: List<RejectedCutoutCandidate>) {
        if (cache != null) {
            synchronized(maskCache) {
                maskCache[stepId] = cache
                _cachedStepIds.value = maskCache.keys.toSet()
            }
        }
        _rejectedByStep.update { map ->
            if (rejected.isEmpty()) map - stepId else map + (stepId to rejected)
        }
    }

    fun detectCutoutsForStep(step: TutorialStepEntity, forceRerunMlKit: Boolean = false) {
        if (_isDetecting.value) return
        val cfg = _config.value.normalized()
        val previousCutouts = SubjectCutoutMath.decodeCutoutRecords(step.subjectCutoutsJson)
        val cached = if (!forceRerunMlKit) synchronized(maskCache) { maskCache[step.id] } else null
        val sourceFile = tutorialRepository.storageEngine.resolveFile(step.imageRelativePath)
        val useCache = cached != null && cached.sourceFilePath == sourceFile.absolutePath

        scope.launch {
            _isDetecting.value = true
            _progressDone.value = 0
            _progressTotal.value = 1
            _progressText.value = if (useCache) {
                "Re-filtering cached masks on Step ${step.orderIndex + 1}…"
            } else {
                "Extracting cutouts on Step ${step.orderIndex + 1}…"
            }
            try {
                val sessionFolder = tutorialRepository.getProjectSessionFolder(step.tutorialId)
                if (sessionFolder == null) {
                    emitMessage(UiMessage.Snackbar("Unable to locate tutorial folder for cutouts"))
                    return@launch
                }
                val result = if (useCache) {
                    val forced = forcedRawIndicesByStep[step.id].orEmpty().toSet()
                    SubjectSegmentationEngine.reevaluateCachedMasks(
                        cache = cached,
                        config = cfg,
                        forcedRawIndices = forced,
                        saveCutoutWebp = { fileName, bytes ->
                            tutorialRepository.saveCutoutWebpBytes(sessionFolder, fileName, bytes)
                        },
                    )
                } else {
                    forcedRawIndicesByStep.remove(step.id)
                    SubjectSegmentationEngine.extractCutoutsFromFile(
                        sourceFile = sourceFile,
                        stepId = step.id,
                        config = cfg,
                        saveCutoutWebp = { fileName, bytes ->
                            tutorialRepository.saveCutoutWebpBytes(sessionFolder, fileName, bytes)
                        },
                    )
                }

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

                pushUndoSnapshot(step, previousCutouts)
                storeMaskCache(step.id, result.cachedMasks, result.rejectedCandidates)
                tutorialRepository.updateStepSubjectCutouts(
                    tutorialId = step.tutorialId,
                    stepId = step.id,
                    cutouts = result.cutouts,
                    status = result.status,
                    // Defer deleting previous files while they remain on the undo stack
                    previousCutoutsToDelete = emptyList(),
                    touchParentProject = true,
                )
                val cacheTag = if (useCache) " (instant)" else ""
                val msg = if (result.cutouts.isNotEmpty()) {
                    val droppedNote = if (result.droppedStrayCount > 0) " • ${result.droppedStrayCount} filtered" else ""
                    "Extracted ${result.cutouts.size} cutout(s) (≥ ${(cfg.confidenceThreshold * 100).toInt()}%$droppedNote)$cacheTag"
                } else {
                    val droppedNote = if (result.droppedStrayCount > 0) " (${result.droppedStrayCount} filtered out)" else ""
                    "No subjects met threshold ${(cfg.confidenceThreshold * 100).toInt()}%$droppedNote$cacheTag"
                }
                emitMessage(UiMessage.Snackbar(msg))
            } finally {
                _isDetecting.value = false
                _progressText.value = ""
            }
        }
    }

    fun restoreRejectedCandidate(step: TutorialStepEntity, rawIndex: Int) {
        if (_isDetecting.value) return
        val cached = synchronized(maskCache) { maskCache[step.id] } ?: run {
            emitMessage(UiMessage.Snackbar("Re-detect slide first to restore filtered candidates"))
            return
        }
        val previousCutouts = SubjectCutoutMath.decodeCutoutRecords(step.subjectCutoutsJson)
        val forced = forcedRawIndicesByStep.getOrPut(step.id) { mutableSetOf() }
        forced.add(rawIndex)

        scope.launch {
            _isDetecting.value = true
            _progressText.value = "Restoring filtered candidate…"
            try {
                val sessionFolder = tutorialRepository.getProjectSessionFolder(step.tutorialId) ?: return@launch
                val result = SubjectSegmentationEngine.reevaluateCachedMasks(
                    cache = cached,
                    config = _config.value.normalized(),
                    forcedRawIndices = forced.toSet(),
                    saveCutoutWebp = { fileName, bytes ->
                        tutorialRepository.saveCutoutWebpBytes(sessionFolder, fileName, bytes)
                    },
                )
                if (result.status != SubjectCutoutStatus.FAILED) {
                    pushUndoSnapshot(step, previousCutouts)
                    storeMaskCache(step.id, result.cachedMasks, result.rejectedCandidates)
                    tutorialRepository.updateStepSubjectCutouts(
                        tutorialId = step.tutorialId,
                        stepId = step.id,
                        cutouts = result.cutouts,
                        status = result.status,
                        previousCutoutsToDelete = emptyList(),
                        touchParentProject = true,
                    )
                    emitMessage(UiMessage.Snackbar("Restored filtered subject cutout"))
                }
            } finally {
                _isDetecting.value = false
                _progressText.value = ""
            }
        }
    }

    fun renameCutout(step: TutorialStepEntity, cutoutId: String, newLabel: String) {
        val current = SubjectCutoutMath.decodeCutoutRecords(step.subjectCutoutsJson)
        val idx = current.indexOfFirst { it.id == cutoutId }
        if (idx < 0) return
        val clean = newLabel.trim().take(32)
        if (current[idx].label == clean) return
        pushUndoSnapshot(step, current)
        val updated = current.toMutableList().apply { set(idx, get(idx).copy(label = clean)) }
        scope.launch {
            tutorialRepository.updateStepSubjectCutouts(
                tutorialId = step.tutorialId,
                stepId = step.id,
                cutouts = updated,
                status = SubjectCutoutStatus.DONE,
                touchParentProject = true,
            )
            emitMessage(UiMessage.Snackbar(if (clean.isNotEmpty()) "Labeled cutout \"$clean\"" else "Cleared cutout label"))
        }
    }

    fun applyBrushStrokeOnCutout(
        step: TutorialStepEntity,
        cutoutId: String,
        strokePoints: List<CutoutPoint>,
        brushRadiusNorm: Float,
        isErase: Boolean,
    ) {
        if (_isDetecting.value || strokePoints.isEmpty()) return
        val current = SubjectCutoutMath.decodeCutoutRecords(step.subjectCutoutsJson)
        val idx = current.indexOfFirst { it.id == cutoutId }
        if (idx < 0) return
        val target = current[idx]
        val sourceFile = tutorialRepository.storageEngine.resolveFile(step.imageRelativePath)
        val existingFile = tutorialRepository.storageEngine.resolveFile(target.imageRelativePath)

        scope.launch {
            _isDetecting.value = true
            _progressText.value = if (isErase) "Refining erase mask…" else "Refining keep mask…"
            try {
                val sessionFolder = tutorialRepository.getProjectSessionFolder(step.tutorialId) ?: return@launch
                val updatedRecord = SubjectSegmentationEngine.applyBrushStrokeToCutout(
                    sourceFile = sourceFile,
                    existingCutoutFile = existingFile,
                    record = target,
                    strokePoints = strokePoints,
                    brushRadiusNorm = brushRadiusNorm,
                    isErase = isErase,
                    cropPaddingPx = _config.value.cropPaddingPx,
                    saveCutoutWebp = { fileName, bytes ->
                        tutorialRepository.saveCutoutWebpBytes(sessionFolder, fileName, bytes)
                    },
                )
                if (updatedRecord == null) {
                    emitMessage(UiMessage.Snackbar("Stroke cleared entire cutout — use Undo or Delete instead"))
                    return@launch
                }
                pushUndoSnapshot(step, current)
                val updatedList = current.toMutableList().apply { set(idx, updatedRecord) }
                tutorialRepository.updateStepSubjectCutouts(
                    tutorialId = step.tutorialId,
                    stepId = step.id,
                    cutouts = updatedList,
                    status = SubjectCutoutStatus.DONE,
                    previousCutoutsToDelete = emptyList(),
                    touchParentProject = true,
                )
            } finally {
                _isDetecting.value = false
                _progressText.value = ""
            }
        }
    }

    fun undoCutoutEdit(step: TutorialStepEntity) {
        val undoStack = undoStacks[step.id] ?: return
        if (undoStack.isEmpty()) return
        val current = SubjectCutoutMath.decodeCutoutRecords(step.subjectCutoutsJson)
        val prev = undoStack.removeLast()
        redoStacks.getOrPut(step.id) { ArrayDeque() }.addLast(CutoutHistorySnapshot(current, step.subjectCutoutStatus))
        syncHistoryFlags()
        scope.launch {
            tutorialRepository.updateStepSubjectCutouts(
                tutorialId = step.tutorialId,
                stepId = step.id,
                cutouts = prev.cutouts,
                status = prev.status,
                previousCutoutsToDelete = emptyList(),
                touchParentProject = true,
            )
            emitMessage(UiMessage.Snackbar("Undid cutout change"))
        }
    }

    fun redoCutoutEdit(step: TutorialStepEntity) {
        val redoStack = redoStacks[step.id] ?: return
        if (redoStack.isEmpty()) return
        val current = SubjectCutoutMath.decodeCutoutRecords(step.subjectCutoutsJson)
        val next = redoStack.removeLast()
        undoStacks.getOrPut(step.id) { ArrayDeque() }.addLast(CutoutHistorySnapshot(current, step.subjectCutoutStatus))
        syncHistoryFlags()
        scope.launch {
            tutorialRepository.updateStepSubjectCutouts(
                tutorialId = step.tutorialId,
                stepId = step.id,
                cutouts = next.cutouts,
                status = next.status,
                previousCutoutsToDelete = emptyList(),
                touchParentProject = true,
            )
            emitMessage(UiMessage.Snackbar("Redid cutout change"))
        }
    }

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
                            storeMaskCache(step.id, result.cachedMasks, result.rejectedCandidates)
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
                            storeMaskCache(step.id, result.cachedMasks, result.rejectedCandidates)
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
                            processed++
                            _progressDone.value = processed
                            break
                        }
                        else -> failedCount++
                    }
                    processed++
                    _progressDone.value = processed
                }
            } catch (_: CancellationException) {
                wasCancelled = true
            } finally {
                if (sharedSegmenter != null) runCatching { sharedSegmenter.close() }
                _isDetecting.value = false
                _progressText.value = ""
                batchJob = null
                _lastSummary.value = SubjectCutoutBatchSummary(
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
                val detail = buildString {
                    if (modelPendingCount > 0) {
                        append("ML Kit model downloading via Play Services — retry once cached")
                    } else {
                        append(if (wasCancelled) "Cancelled after $processed/${targets.size}: " else "Cutouts done: ")
                        append("$totalCutoutsSaved cutout(s) on $slidesWithCutouts slide(s)")
                        if (droppedStrayCount > 0) append(" • $droppedStrayCount filtered")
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
        if (current.none { it.id == cutoutId }) return
        pushUndoSnapshot(step, current)
        val remaining = current.filterNot { it.id == cutoutId }
        scope.launch {
            tutorialRepository.updateStepSubjectCutouts(
                tutorialId = step.tutorialId,
                stepId = step.id,
                cutouts = remaining,
                status = if (remaining.isNotEmpty()) SubjectCutoutStatus.DONE else SubjectCutoutStatus.NONE,
                // Keep file intact so Undo restores the cutout cleanly
                previousCutoutsToDelete = emptyList(),
                touchParentProject = true,
            )
            emitMessage(UiMessage.Snackbar("Removed cutout (Undo available)"))
        }
    }

    fun clearCutoutsForStep(step: TutorialStepEntity) {
        val current = SubjectCutoutMath.decodeCutoutRecords(step.subjectCutoutsJson)
        if (current.isEmpty() && step.subjectCutoutStatus.isEmpty()) return
        pushUndoSnapshot(step, current)
        scope.launch {
            tutorialRepository.updateStepSubjectCutouts(
                tutorialId = step.tutorialId,
                stepId = step.id,
                cutouts = emptyList(),
                status = SubjectCutoutStatus.NONE,
                previousCutoutsToDelete = emptyList(),
                touchParentProject = true,
            )
            emitMessage(UiMessage.Snackbar("Cleared cutouts on Step ${step.orderIndex + 1} (Undo available)"))
        }
    }

    private companion object {
        const val MAX_MASK_CACHE_ENTRIES = 6
        const val MAX_UNDO_PER_STEP = 12
    }
}
