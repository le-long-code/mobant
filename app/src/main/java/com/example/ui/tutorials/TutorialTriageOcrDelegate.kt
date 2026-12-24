package com.example.ui.tutorials

import com.example.capture.OcrAndRedactionEngine
import com.example.capture.OcrExtractionResult
import com.example.capture.RedactionStyle
import com.example.capture.SafeZoneBatchSummary
import com.example.capture.SafeZoneSolveOutcome
import com.example.capture.SafeZoneStatus
import com.example.capture.SlideLevel
import com.example.capture.TextFreeSafeZoneSolver
import com.example.capture.TutorialCaptureController
import com.example.capture.TutorialSlideTriage
import com.example.capture.TutorialTriageReport
import com.example.data.local.TutorialStepEntity
import com.example.data.repository.BorderCropStepOutcome
import com.example.data.repository.TutorialRepository
import com.example.ui.viewmodel.UiMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class SmartSafeZoneMeta(
    val isDetecting: Boolean,
    val progressDone: Int,
    val progressTotal: Int,
    val progressText: String,
    val lastSummary: SafeZoneBatchSummary?,
)

internal data class SmartOcrUndoMeta(
    val isIndexingOcr: Boolean,
    val ocrProgressText: String,
    val lastExcludedIds: List<Long>,
    val isRedactingStep: Boolean,
    val isCroppingBorders: Boolean,
    val cropBordersProgressText: String,
)

internal data class SmartTriageMeta(
    val searchQuery: String,
    val levelFilterMin: Int,
    val levelFilterMax: Int,
    val isRunningTriage: Boolean,
    val triageProgressText: String,
    val triageReport: TutorialTriageReport?,
    val isIndexingOcr: Boolean,
    val ocrProgressText: String,
    val lastExcludedIds: List<Long>,
    val isRedactingStep: Boolean,
    val isCroppingBorders: Boolean,
    val cropBordersProgressText: String,
    val safeZone: SmartSafeZoneMeta,
)

/**
 * Focused delegate owning smart slide triage, search query, auto-focus suggestions,
 * offline OCR indexing, and sensitive-data redaction for [TutorialsController].
 */
internal class TutorialTriageOcrDelegate(
    private val scope: CoroutineScope,
    private val tutorialRepository: TutorialRepository,
    private val allStepsProvider: () -> List<TutorialStepEntity>,
    private val selectedStepIdProvider: () -> Long?,
    private val onSelectedStepIdChanged: (Long?) -> Unit,
    private val emitMessage: (UiMessage) -> Unit,
) {
    private val _searchQuery = MutableStateFlow("")
    private val _levelFilterRange = MutableStateFlow(SlideLevel.MIN to SlideLevel.MAX)
    private val _isRunningTriage = MutableStateFlow(false)
    private val _triageProgressText = MutableStateFlow("")
    private val _triageReport = MutableStateFlow<TutorialTriageReport?>(null)
    private val _isIndexingOcr = MutableStateFlow(false)
    private val _ocrProgressText = MutableStateFlow("")
    private val _lastExcludedStepIdsForUndo = MutableStateFlow<List<Long>>(emptyList())
    private val _isRedactingStep = MutableStateFlow(false)
    private val _isCroppingBorders = MutableStateFlow(false)
    private val _cropBordersProgressText = MutableStateFlow("")
    private val _isDetectingSafeZones = MutableStateFlow(false)
    private val _safeZoneProgressDone = MutableStateFlow(0)
    private val _safeZoneProgressTotal = MutableStateFlow(0)
    private val _safeZoneProgressText = MutableStateFlow("")
    private val _lastSafeZoneSummary = MutableStateFlow<SafeZoneBatchSummary?>(null)
    private var safeZoneBatchJob: Job? = null

    private val safeZoneStateFlow: Flow<SmartSafeZoneMeta> = combine(
        _isDetectingSafeZones,
        _safeZoneProgressDone,
        _safeZoneProgressTotal,
        _safeZoneProgressText,
        _lastSafeZoneSummary,
    ) { isDetecting, done, total, text, summary ->
        SmartSafeZoneMeta(
            isDetecting = isDetecting,
            progressDone = done,
            progressTotal = total,
            progressText = text,
            lastSummary = summary,
        )
    }

    val stateFlow: Flow<SmartTriageMeta> = combine(
        combine(_searchQuery, _levelFilterRange) { query, range -> query to range },
        _isRunningTriage,
        _triageProgressText,
        _triageReport,
        combine(
            combine(
                combine(
                    _isIndexingOcr,
                    _ocrProgressText,
                    _lastExcludedStepIdsForUndo,
                    _isRedactingStep,
                ) { isIndexing, ocrText, undoIds, isRedacting ->
                    arrayOf<Any?>(isIndexing, ocrText, undoIds, isRedacting)
                },
                combine(_isCroppingBorders, _cropBordersProgressText) { cropping, cropText ->
                    cropping to cropText
                },
            ) { ocrParts, (cropping, cropText) ->
                @Suppress("UNCHECKED_CAST")
                SmartOcrUndoMeta(
                    isIndexingOcr = ocrParts[0] as Boolean,
                    ocrProgressText = ocrParts[1] as String,
                    lastExcludedIds = ocrParts[2] as List<Long>,
                    isRedactingStep = ocrParts[3] as Boolean,
                    isCroppingBorders = cropping,
                    cropBordersProgressText = cropText,
                )
            },
            safeZoneStateFlow,
        ) { ocrUndo, sz -> ocrUndo to sz },
    ) { queryAndRange, isRunningTriage, triageText, report, ocrAndSafeZone ->
        val (searchQuery, levelRange) = queryAndRange
        val (ocrUndo, sz) = ocrAndSafeZone
        SmartTriageMeta(
            searchQuery = searchQuery,
            levelFilterMin = levelRange.first,
            levelFilterMax = levelRange.second,
            isRunningTriage = isRunningTriage,
            triageProgressText = triageText,
            triageReport = report,
            isIndexingOcr = ocrUndo.isIndexingOcr,
            ocrProgressText = ocrUndo.ocrProgressText,
            lastExcludedIds = ocrUndo.lastExcludedIds,
            isRedactingStep = ocrUndo.isRedactingStep,
            isCroppingBorders = ocrUndo.isCroppingBorders,
            cropBordersProgressText = ocrUndo.cropBordersProgressText,
            safeZone = sz,
        )
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun setLevelFilterRange(minLevel: Int, maxLevel: Int) {
        _levelFilterRange.value = SlideLevel.normalizeRange(minLevel, maxLevel)
    }

    fun clearTriageReport() {
        _triageReport.value = null
        _triageProgressText.value = ""
    }

    fun runTriage(tutorialId: Long) {
        if (_isRunningTriage.value) return
        val steps = allStepsProvider()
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

    fun excludeSteps(tutorialId: Long, stepIds: List<Long>) {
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
        val excludedIds = allStepsProvider()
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
        val excludedIds = allStepsProvider()
            .filter { it.tutorialId == tutorialId && !it.isIncluded }
            .map { it.id }
        if (excludedIds.isEmpty()) return
        scope.launch {
            val remaining = tutorialRepository.deleteStepsByIds(tutorialId, excludedIds)
            _lastExcludedStepIdsForUndo.value = emptyList()
            _triageReport.value = null
            if (selectedStepIdProvider() in excludedIds) {
                onSelectedStepIdChanged(remaining.firstOrNull()?.id)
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
        val projectSteps = allStepsProvider()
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
        val unindexed = allStepsProvider()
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

    fun clearSafeZoneSummary() {
        _lastSafeZoneSummary.value = null
    }

    fun cancelSafeZoneBatch() {
        safeZoneBatchJob?.cancel()
    }

    /**
     * Batch processes qualifying slides using word-level offline OCR and [TextFreeSafeZoneSolver].
     * Default mode ([overwriteExisting] = false) processes included slides that do not yet have
     * a saved safe-zone rectangle. When [overwriteExisting] is true, all included slides are
     * re-analyzed (skipping manual zones unless [overwriteManual] is true).
     */
    fun detectSafeZonesForProject(
        tutorialId: Long,
        overwriteExisting: Boolean = false,
        overwriteManual: Boolean = false,
    ) {
        if (_isDetectingSafeZones.value) return
        val projectSteps = allStepsProvider()
            .filter { it.tutorialId == tutorialId }
            .sortedBy { it.orderIndex }
        if (projectSteps.isEmpty()) {
            emitMessage(UiMessage.Snackbar("Add slides before detecting safe zones"))
            return
        }
        val targets = projectSteps.filter { step ->
            if (!step.isIncluded) return@filter false
            val hasSavedRect = NormalizedFocusRect.fromStepSafeZone(step) != null
            val isManual = step.safeZoneStatus == SafeZoneStatus.MANUAL
            when {
                !overwriteExisting -> !hasSavedRect
                overwriteManual -> true
                else -> !isManual
            }
        }
        val skippedCount = (projectSteps.size - targets.size).coerceAtLeast(0)
        if (targets.isEmpty()) {
            emitMessage(UiMessage.Snackbar("All included slides already have safe zones"))
            return
        }

        val ignoreSystemBars = TutorialCaptureController.state.value.smartConfig.ignoreSystemBars
        safeZoneBatchJob = scope.launch {
            _isDetectingSafeZones.value = true
            _safeZoneProgressDone.value = 0
            _safeZoneProgressTotal.value = targets.size
            _safeZoneProgressText.value = "Analyzing safe zones 0/${targets.size}…"
            _lastSafeZoneSummary.value = null

            var processed = 0
            var saved = 0
            var savedLevelSum = 0
            var crowded = 0
            var failed = 0
            var wasCancelled = false

            try {
                for (step in targets) {
                    coroutineContext.ensureActive()
                    _safeZoneProgressText.value = "Analyzing safe zones ${processed + 1}/${targets.size}…"
                    val file = tutorialRepository.storageEngine.resolveFile(step.imageRelativePath)
                    val ocr = OcrAndRedactionEngine.recognizeFromFile(file)
                    coroutineContext.ensureActive()

                    if (!ocr.succeeded) {
                        failed++
                    } else {
                        // Reuse the same single offline OCR pass to index text if not indexed yet
                        if (step.ocrStatus != "DONE" && step.ocrStatus != "EMPTY") {
                            val ocrStatus = if (ocr.fullText.isBlank()) "EMPTY" else "DONE"
                            tutorialRepository.updateStepOcr(step.id, ocr.fullText, ocrStatus)
                        }
                        val wordRects = ocr.words.map { it.rect }
                        when (
                            val outcome = withContext(Dispatchers.Default) {
                                TextFreeSafeZoneSolver.solve(
                                    wordRects = wordRects,
                                    imageAspectRatio = ocr.imageAspectRatio,
                                    ignoreSystemBars = ignoreSystemBars,
                                )
                            }
                        ) {
                            is SafeZoneSolveOutcome.Found -> {
                                val pctLevel = SlideLevel.fromAreaFraction(outcome.largestAreaFraction)
                                tutorialRepository.updateStepSafeZoneAndLevel(
                                    tutorialId = tutorialId,
                                    stepId = step.id,
                                    safeZone = outcome.rect,
                                    status = SafeZoneStatus.AUTO,
                                    level = pctLevel,
                                    touchParentProject = false,
                                    extraSafeZones = outcome.additionalRects,
                                )
                                saved++
                                savedLevelSum += pctLevel
                            }
                            is SafeZoneSolveOutcome.Crowded -> {
                                tutorialRepository.updateStepSafeZoneAndLevel(
                                    tutorialId = tutorialId,
                                    stepId = step.id,
                                    safeZone = null,
                                    status = SafeZoneStatus.CROWDED,
                                    level = SlideLevel.DEFAULT,
                                    touchParentProject = false,
                                    extraSafeZones = emptyList(),
                                )
                                crowded++
                            }
                        }
                    }
                    processed++
                    _safeZoneProgressDone.value = processed
                }
            } catch (_: CancellationException) {
                wasCancelled = true
            } finally {
                _isDetectingSafeZones.value = false
                _safeZoneProgressText.value = ""
                safeZoneBatchJob = null
                val averageLevel = if (saved > 0) (savedLevelSum.toFloat() / saved).toInt().coerceIn(0, 100) else null
                val summary = SafeZoneBatchSummary(
                    processedCount = processed,
                    savedCount = saved,
                    crowdedCount = crowded,
                    skippedCount = skippedCount,
                    failedCount = failed,
                    cancelled = wasCancelled,
                    averageLevel = averageLevel,
                )
                _lastSafeZoneSummary.value = summary
                val prefix = if (wasCancelled) "Cancelled after $processed/${targets.size}" else "Safe zones done"
                val detail = buildString {
                    append("$prefix: $saved saved")
                    if (averageLevel != null) append(" (avg L$averageLevel)")
                    if (crowded > 0) append(" • $crowded crowded (L0)")
                    if (failed > 0) append(" • $failed failed")
                    if (skippedCount > 0) append(" • $skippedCount skipped")
                }
                emitMessage(UiMessage.Snackbar(detail))
            }
        }
    }

    fun detectSafeZoneForStep(step: TutorialStepEntity) {
        if (_isDetectingSafeZones.value) return
        val ignoreSystemBars = TutorialCaptureController.state.value.smartConfig.ignoreSystemBars
        scope.launch {
            _isDetectingSafeZones.value = true
            _safeZoneProgressDone.value = 0
            _safeZoneProgressTotal.value = 1
            _safeZoneProgressText.value = "Detecting safe zone on Step ${step.orderIndex + 1}…"
            try {
                val file = tutorialRepository.storageEngine.resolveFile(step.imageRelativePath)
                val ocr = OcrAndRedactionEngine.recognizeFromFile(file)
                if (!ocr.succeeded) {
                    emitMessage(UiMessage.Snackbar(ocr.errorMessage ?: "Offline OCR unavailable"))
                    return@launch
                }
                if (step.ocrStatus != "DONE" && step.ocrStatus != "EMPTY") {
                    val ocrStatus = if (ocr.fullText.isBlank()) "EMPTY" else "DONE"
                    tutorialRepository.updateStepOcr(step.id, ocr.fullText, ocrStatus)
                }
                val outcome = withContext(Dispatchers.Default) {
                    TextFreeSafeZoneSolver.solve(
                        wordRects = ocr.words.map { it.rect },
                        imageAspectRatio = ocr.imageAspectRatio,
                        ignoreSystemBars = ignoreSystemBars,
                    )
                }
                when (outcome) {
                    is SafeZoneSolveOutcome.Found -> {
                        val pctLevel = SlideLevel.fromAreaFraction(outcome.largestAreaFraction)
                        tutorialRepository.updateStepSafeZoneAndLevel(
                            tutorialId = step.tutorialId,
                            stepId = step.id,
                            safeZone = outcome.rect,
                            status = SafeZoneStatus.AUTO,
                            level = pctLevel,
                            extraSafeZones = outcome.additionalRects,
                        )
                        val zoneCount = outcome.allRects.size
                        val zoneLabel = if (zoneCount == 1) "1 free zone" else "$zoneCount free zones"
                        val padNote = if (outcome.usedTightPadding) " (tight fit)" else ""
                        emitMessage(UiMessage.Snackbar("Saved $zoneLabel: ${pctLevel}% largest area (L$pctLevel)$padNote"))
                    }
                    is SafeZoneSolveOutcome.Crowded -> {
                        tutorialRepository.updateStepSafeZoneAndLevel(
                            tutorialId = step.tutorialId,
                            stepId = step.id,
                            safeZone = null,
                            status = SafeZoneStatus.CROWDED,
                            level = SlideLevel.DEFAULT,
                            extraSafeZones = emptyList(),
                        )
                        emitMessage(UiMessage.Snackbar("Screen too crowded — level set to 0, place zone manually"))
                    }
                }
            } finally {
                _isDetectingSafeZones.value = false
                _safeZoneProgressText.value = ""
            }
        }
    }

    fun cropBordersForProject(tutorialId: Long) {
        if (_isCroppingBorders.value) return
        val projectSteps = allStepsProvider()
            .filter { it.tutorialId == tutorialId && it.isIncluded }
            .sortedBy { it.orderIndex }
        if (projectSteps.isEmpty()) {
            emitMessage(UiMessage.Snackbar("Add slides before cropping borders"))
            return
        }
        scope.launch {
            _isCroppingBorders.value = true
            var cropped = 0
            var unchanged = 0
            var skippedCards = 0
            var failed = 0
            try {
                projectSteps.forEachIndexed { idx, step ->
                    _cropBordersProgressText.value = "Cropping borders ${idx + 1}/${projectSteps.size}…"
                    when (tutorialRepository.cropStepBordersIfNeeded(step, touchParentProject = false)) {
                        BorderCropStepOutcome.CROPPED -> cropped++
                        BorderCropStepOutcome.UNCHANGED -> unchanged++
                        BorderCropStepOutcome.SKIPPED_TITLE_CARD -> skippedCards++
                        BorderCropStepOutcome.FAILED -> failed++
                    }
                }
                val summary = buildString {
                    append("Border crop done: $cropped trimmed")
                    if (unchanged > 0) append(" • $unchanged unchanged")
                    if (skippedCards > 0) append(" • $skippedCards card(s) skipped")
                    if (failed > 0) append(" • $failed failed")
                }
                emitMessage(UiMessage.Snackbar(summary))
            } finally {
                _isCroppingBorders.value = false
                _cropBordersProgressText.value = ""
            }
        }
    }

    fun cropBordersForStep(step: TutorialStepEntity) {
        if (_isCroppingBorders.value) return
        scope.launch {
            _isCroppingBorders.value = true
            _cropBordersProgressText.value = "Cropping borders on Step ${step.orderIndex + 1}…"
            try {
                val message = when (tutorialRepository.cropStepBordersIfNeeded(step, touchParentProject = true)) {
                    BorderCropStepOutcome.CROPPED -> "Cropped white/black borders on Step ${step.orderIndex + 1}"
                    BorderCropStepOutcome.UNCHANGED -> "No outer white or black borders found"
                    BorderCropStepOutcome.SKIPPED_TITLE_CARD -> "Skipped title card to keep background intact"
                    BorderCropStepOutcome.FAILED -> "Could not crop borders for this slide"
                }
                emitMessage(UiMessage.Snackbar(message))
            } finally {
                _isCroppingBorders.value = false
                _cropBordersProgressText.value = ""
            }
        }
    }

    fun updateStepSafeZoneManual(
        step: TutorialStepEntity,
        safeZone: NormalizedFocusRect?,
        extraSafeZones: List<NormalizedFocusRect>? = null,
        filterOverlaps: Boolean = (extraSafeZones == null),
    ) {
        val keptExtras = if (safeZone == null) {
            emptyList()
        } else {
            val baseExtras = extraSafeZones ?: NormalizedFocusRect.extraSafeZonesFromStep(step)
            if (filterOverlaps) {
                baseExtras.filterNot { TextFreeSafeZoneSolver.hasOverlap(safeZone, it) }
            } else {
                baseExtras
            }
        }
        scope.launch {
            tutorialRepository.updateStepSafeZone(
                tutorialId = step.tutorialId,
                stepId = step.id,
                safeZone = safeZone,
                status = if (safeZone != null) SafeZoneStatus.MANUAL else SafeZoneStatus.NONE,
                extraSafeZones = keptExtras,
            )
        }
    }

    fun updateStepLevel(
        step: TutorialStepEntity,
        level: Int,
    ) {
        val clamped = SlideLevel.clamp(level)
        scope.launch {
            tutorialRepository.updateStepLevel(
                tutorialId = step.tutorialId,
                stepId = step.id,
                level = clamped,
            )
        }
    }
}
