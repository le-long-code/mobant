package com.example.ui.browser

import android.graphics.Bitmap
import com.example.capture.OcrAndRedactionEngine
import com.example.capture.PerceptualFrameHasher
import com.example.capture.PerceptualSignature
import com.example.data.browser.AutoActionType
import com.example.data.browser.AutoConsoleLevel
import com.example.data.browser.AutoDomSnapshot
import com.example.data.browser.AutoStep
import com.example.data.browser.AutoStepStatus
import com.example.data.browser.BrowserAutomationUtils
import com.example.data.browser.BrowserDownloadEngine
import com.example.data.browser.BrowserSetOfMarkRenderer
import com.example.data.browser.BrowserUrlAndMediaUtils
import com.example.data.browser.ConsoleLogEntry
import com.example.data.browser.NetworkLogEntry
import com.example.data.browser.ScreenDiffReport
import com.example.data.browser.ScreenOcrAuditReport
import com.example.data.browser.UrlValidationResult
import com.example.data.repository.BrowserRepository
import com.example.ui.viewmodel.UiMessage
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Modular delegate handling Playwright-inspired DOM snapshots, page audits, Set-of-Mark
 * captures, baseline visual diffs, OCR/PII checks, safe playbook execution, console/network
 * ring buffers, and trace bundle export for the Browser mini-app.
 */
class BrowserAutomationDelegate(
    private val scope: CoroutineScope,
    private val state: MutableStateFlow<BrowserUiState>,
    private val browserRepository: BrowserRepository,
    private val submitUrl: (rawInput: String, allowCleartext: Boolean) -> Unit,
    private val onOpenDownloadedArtifact: (artifactId: Long, folderName: String, mimeType: String?) -> Unit,
    private val emitMessage: (UiMessage) -> Unit,
) {
    private val stepIdCounter = AtomicInteger(1)
    private val logIdCounter = AtomicLong(1L)
    private var baselineSignature: PerceptualSignature? = null
    private var flowRunnerJob: Job? = null
    private var pendingActionDeferred: CompletableDeferred<String>? = null
    private var pendingWaitDeferred: CompletableDeferred<String>? = null

    fun resetOnTabSwitch() {
        flowRunnerJob?.cancel()
        flowRunnerJob = null
        pendingActionDeferred?.cancel()
        pendingActionDeferred = null
        pendingWaitDeferred?.cancel()
        pendingWaitDeferred = null
        state.update {
            it.copy(
                autoSnapshot = null,
                autoDomDiff = null,
                autoAudit = null,
                autoOcrReport = null,
                autoDiffReport = null,
                isAutoBusy = false,
                isAutoRunningFlow = false,
                pendingConfirmStepId = null,
            )
        }
    }

    fun requestSnapshot() {
        val tabId = state.value.activeTabId
        state.update {
            it.copy(
                isAutoBusy = true,
                isPanelOpen = true,
                activeSideTab = BrowserSideTab.AUTO,
                pendingAction = BrowserPendingAction(tabId = tabId, action = BrowserWebAction.AUTO_SNAPSHOT),
            )
        }
    }

    fun onSnapshotResult(rawResult: String) {
        val next = BrowserAutomationUtils.parseSnapshotJson(rawResult)
        if (next == null) {
            state.update { it.copy(isAutoBusy = false) }
            emitMessage(UiMessage.Snackbar("Could not capture DOM snapshot on this page."))
            return
        }
        val prev = state.value.autoSnapshot
        val diff = if (prev != null && prev.pageUrl == next.pageUrl) {
            BrowserAutomationUtils.diffSnapshots(prev, next)
        } else {
            null
        }
        state.update {
            it.copy(
                autoSnapshot = next,
                autoDomDiff = diff,
                isAutoBusy = false,
            )
        }
        val frameHint = if (next.skippedCrossOriginFrames > 0) {
            " • ${next.skippedCrossOriginFrames} cross-origin frame(s) skipped"
        } else {
            ""
        }
        emitMessage(UiMessage.Snackbar("Snapshot: ${next.elements.size} interactive element(s)$frameHint."))
    }

    fun requestPageAudit() {
        val tabId = state.value.activeTabId
        state.update {
            it.copy(
                isAutoBusy = true,
                pendingAction = BrowserPendingAction(tabId = tabId, action = BrowserWebAction.AUTO_AUDIT),
            )
        }
    }

    fun onAuditResult(rawResult: String) {
        val audit = BrowserAutomationUtils.parseAuditJson(rawResult)
        state.update { it.copy(autoAudit = audit, isAutoBusy = false) }
        if (audit == null) {
            emitMessage(UiMessage.Snackbar("Could not run page health audit."))
        } else {
            emitMessage(UiMessage.Snackbar("Audit complete: ${audit.totalIssues} issue(s) found."))
        }
    }

    fun highlightElement(refId: String) {
        dispatchOneShotJs(BrowserAutomationUtils.highlightRefJs(refId), refId)
    }

    fun clearHighlight() {
        dispatchOneShotJs(BrowserAutomationUtils.AUTO_CLEAR_HIGHLIGHT_JS, "")
    }

    fun toggleSafeMode() {
        state.update { current ->
            val next = !current.autoSafeModeEnabled
            emitMessage(
                UiMessage.Snackbar(
                    if (next) "Safe Mode ON: sensitive clicks/passwords require confirmation."
                    else "Safe Mode OFF: automation steps run without confirmation prompts.",
                ),
            )
            current.copy(autoSafeModeEnabled = next)
        }
    }

    fun addStep(action: AutoActionType, targetRef: String = "", value: String = "") {
        val current = state.value
        if (current.autoSteps.size >= BrowserAutomationUtils.MAX_FLOW_STEPS) {
            emitMessage(UiMessage.Snackbar("Max ${BrowserAutomationUtils.MAX_FLOW_STEPS} steps per flow."))
            return
        }
        val cleanRef = targetRef.trim()
        val matchedEl = if (cleanRef.isNotBlank()) current.autoSnapshot?.findByRef(cleanRef) else null
        val targetLabel = when {
            matchedEl != null -> "${matchedEl.role} \"${matchedEl.name.ifBlank { matchedEl.tagName }}\"".take(56)
            action == AutoActionType.NAVIGATE -> value.trim().take(56)
            action == AutoActionType.WAIT_TEXT -> value.trim().take(56)
            else -> cleanRef.ifBlank { action.label }
        }
        val step = AutoStep(
            id = "step_${stepIdCounter.getAndIncrement()}",
            action = action,
            targetRef = cleanRef,
            targetLabel = targetLabel,
            value = value,
            isPasswordValue = matchedEl?.isPassword == true,
        )
        state.update { it.copy(autoSteps = it.autoSteps + step) }
    }

    fun removeStep(stepId: String) {
        state.update { current ->
            current.copy(
                autoSteps = current.autoSteps.filterNot { it.id == stepId },
                pendingConfirmStepId = if (current.pendingConfirmStepId == stepId) null else current.pendingConfirmStepId,
            )
        }
    }

    fun clearSteps() {
        flowRunnerJob?.cancel()
        flowRunnerJob = null
        state.update {
            it.copy(
                autoSteps = emptyList(),
                isAutoRunningFlow = false,
                pendingConfirmStepId = null,
            )
        }
    }

    fun resetStepStatuses() {
        state.update { current ->
            current.copy(
                pendingConfirmStepId = null,
                autoSteps = current.autoSteps.map {
                    it.copy(status = AutoStepStatus.PENDING, lastMessage = "")
                },
            )
        }
    }

    fun quickExecuteElement(action: AutoActionType, refId: String, value: String = "") {
        val current = state.value
        val el = current.autoSnapshot?.findByRef(refId)
        val step = AutoStep(
            id = "quick_${stepIdCounter.getAndIncrement()}",
            action = action,
            targetRef = refId,
            targetLabel = el?.summaryLine ?: refId,
            value = value,
            isPasswordValue = el?.isPassword == true,
        )
        if (current.autoSafeModeEnabled && BrowserAutomationUtils.isSensitiveStep(step, current.autoSnapshot)) {
            state.update {
                it.copy(
                    autoSteps = it.autoSteps + step.copy(status = AutoStepStatus.PAUSED, lastMessage = "Needs approval"),
                    pendingConfirmStepId = step.id,
                )
            }
            emitMessage(UiMessage.Snackbar("Sensitive control detected — confirm in Flow tab to run."))
            return
        }
        scope.launch {
            val res = runSingleStepAction(step)
            emitMessage(UiMessage.Snackbar(res.second))
            if (res.first && (action == AutoActionType.CLICK || action == AutoActionType.TOGGLE)) {
                delay(450L)
                requestSnapshot()
            }
        }
    }

    fun runSingleStepById(stepId: String, userApproved: Boolean = false) {
        if (flowRunnerJob?.isActive == true) return
        flowRunnerJob = scope.launch {
            try {
                state.update { it.copy(isAutoRunningFlow = true) }
                executeStepById(stepId, userApproved = userApproved)
            } finally {
                flowRunnerJob = null
                state.update { it.copy(isAutoRunningFlow = false) }
            }
        }
    }

    fun runAllSteps() {
        if (flowRunnerJob?.isActive == true) return
        val stepsToRun = state.value.autoSteps
        if (stepsToRun.isEmpty()) {
            emitMessage(UiMessage.Snackbar("Add at least one step to run."))
            return
        }
        flowRunnerJob = scope.launch {
            state.update { it.copy(isAutoRunningFlow = true, pendingConfirmStepId = null) }
            try {
                for (step in stepsToRun) {
                    if (step.status == AutoStepStatus.PASS) continue
                    val shouldContinue = executeStepById(step.id, userApproved = false)
                    if (!shouldContinue) break
                    delay(380L)
                }
            } catch (_: CancellationException) {
                emitMessage(UiMessage.Snackbar("Automation flow stopped."))
            } finally {
                flowRunnerJob = null
                state.update { it.copy(isAutoRunningFlow = false) }
            }
        }
    }

    fun approvePendingStepAndContinue() {
        val pendingId = state.value.pendingConfirmStepId ?: return
        state.update { it.copy(pendingConfirmStepId = null) }
        flowRunnerJob?.cancel()
        flowRunnerJob = scope.launch {
            state.update { it.copy(isAutoRunningFlow = true) }
            try {
                val ok = executeStepById(pendingId, userApproved = true)
                if (ok) {
                    delay(380L)
                    val remaining = state.value.autoSteps
                        .dropWhile { it.id != pendingId }
                        .drop(1)
                        .filter { it.status == AutoStepStatus.PENDING }
                    for (step in remaining) {
                        val cont = executeStepById(step.id, userApproved = false)
                        if (!cont) break
                        delay(380L)
                    }
                }
            } finally {
                flowRunnerJob = null
                state.update { it.copy(isAutoRunningFlow = false) }
            }
        }
    }

    fun cancelPendingStep() {
        val pendingId = state.value.pendingConfirmStepId ?: return
        updateStepStatus(pendingId, AutoStepStatus.FAIL, "Cancelled by user")
        state.update { it.copy(pendingConfirmStepId = null, isAutoRunningFlow = false) }
    }

    fun stopFlow() {
        flowRunnerJob?.cancel()
        flowRunnerJob = null
        pendingActionDeferred?.cancel()
        pendingWaitDeferred?.cancel()
        state.update { it.copy(isAutoRunningFlow = false, isAutoBusy = false) }
    }

    fun onAutoActionJsResult(rawResult: String) {
        val deferred = pendingActionDeferred
        pendingActionDeferred = null
        deferred?.complete(rawResult)
    }

    fun onAutoWaitCheckJsResult(rawResult: String) {
        val deferred = pendingWaitDeferred
        pendingWaitDeferred = null
        deferred?.complete(rawResult)
    }

    private suspend fun executeStepById(stepId: String, userApproved: Boolean): Boolean {
        val current = state.value
        val step = current.autoSteps.firstOrNull { it.id == stepId } ?: return false
        if (!userApproved && current.autoSafeModeEnabled &&
            BrowserAutomationUtils.isSensitiveStep(step, current.autoSnapshot)
        ) {
            updateStepStatus(stepId, AutoStepStatus.PAUSED, "Awaiting confirmation (sensitive action)")
            state.update { it.copy(pendingConfirmStepId = stepId) }
            emitMessage(UiMessage.Snackbar("Paused on sensitive step: ${step.targetLabel}"))
            return false
        }
        updateStepStatus(stepId, AutoStepStatus.RUNNING, "Executing…")
        val (ok, msg) = runSingleStepAction(step)
        updateStepStatus(stepId, if (ok) AutoStepStatus.PASS else AutoStepStatus.FAIL, msg)
        return ok
    }

    private suspend fun runSingleStepAction(step: AutoStep): Pair<Boolean, String> {
        val tabId = state.value.activeTabId
        return when (step.action) {
            AutoActionType.BACK -> {
                state.update { it.copy(pendingAction = BrowserPendingAction(tabId, BrowserWebAction.BACK)) }
                true to "Navigated back"
            }
            AutoActionType.FORWARD -> {
                state.update { it.copy(pendingAction = BrowserPendingAction(tabId, BrowserWebAction.FORWARD)) }
                true to "Navigated forward"
            }
            AutoActionType.RELOAD -> {
                state.update { it.copy(pendingAction = BrowserPendingAction(tabId, BrowserWebAction.RELOAD)) }
                true to "Reloaded page"
            }
            AutoActionType.NAVIGATE -> {
                when (val valid = BrowserUrlAndMediaUtils.normalizeAndValidateUrl(step.value, allowCleartextHttp = false)) {
                    is UrlValidationResult.Valid -> {
                        submitUrl(valid.normalizedUrl, false)
                        delay(800L)
                        true to "Opened ${BrowserUrlAndMediaUtils.displayHostFor(valid.normalizedUrl)}"
                    }
                    is UrlValidationResult.CleartextConfirmationRequired -> {
                        submitUrl(valid.normalizedUrl, false)
                        false to "Cleartext HTTP confirmation required"
                    }
                    is UrlValidationResult.Blocked -> false to valid.reason
                }
            }
            AutoActionType.WAIT_TEXT -> {
                val query = step.value.trim()
                if (query.isBlank()) return false to "Empty wait text"
                val deadline = System.currentTimeMillis() + BrowserAutomationUtils.DEFAULT_WAIT_TIMEOUT_MS
                val js = BrowserAutomationUtils.checkTextExistsJs(query)
                while (System.currentTimeMillis() < deadline) {
                    val def = CompletableDeferred<String>()
                    pendingWaitDeferred = def
                    state.update {
                        it.copy(
                            pendingAction = BrowserPendingAction(
                                tabId = it.activeTabId,
                                action = BrowserWebAction.AUTO_WAIT_CHECK_JS,
                                scriptArg = js,
                            ),
                        )
                    }
                    val raw = withTimeoutOrNull(1800L) { def.await() } ?: "null"
                    val parsed = BrowserAutomationUtils.parseActionResultJson(raw)
                    if (parsed.ok) return true to "Found \"$query\""
                    delay(350L)
                }
                false to "Timed out waiting for \"$query\""
            }
            AutoActionType.CLICK,
            AutoActionType.FILL,
            AutoActionType.TOGGLE,
            AutoActionType.SCROLL_TO,
            -> {
                val script = when (step.action) {
                    AutoActionType.CLICK -> BrowserAutomationUtils.clickRefJs(step.targetRef)
                    AutoActionType.FILL -> BrowserAutomationUtils.fillRefJs(step.targetRef, step.value)
                    AutoActionType.TOGGLE -> BrowserAutomationUtils.toggleRefJs(step.targetRef)
                    AutoActionType.SCROLL_TO -> BrowserAutomationUtils.scrollToRefJs(step.targetRef)
                    else -> return false to "Unsupported action"
                }
                val def = CompletableDeferred<String>()
                pendingActionDeferred = def
                state.update {
                    it.copy(
                        pendingAction = BrowserPendingAction(
                            tabId = tabId,
                            action = BrowserWebAction.AUTO_EXECUTE_JS,
                            scriptArg = script,
                            refArg = step.targetRef,
                        ),
                    )
                }
                val raw = withTimeoutOrNull(2500L) { def.await() }
                    ?: return false to "Action timed out waiting for WebView"
                val parsed = BrowserAutomationUtils.parseActionResultJson(raw, step.targetRef)
                parsed.ok to parsed.message
            }
        }
    }

    private fun updateStepStatus(stepId: String, status: AutoStepStatus, message: String) {
        state.update { current ->
            current.copy(
                autoSteps = current.autoSteps.map { step ->
                    if (step.id == stepId) step.copy(status = status, lastMessage = message.take(120)) else step
                },
            )
        }
    }

    private fun dispatchOneShotJs(script: String, refId: String) {
        val tabId = state.value.activeTabId
        state.update {
            it.copy(
                pendingAction = BrowserPendingAction(
                    tabId = tabId,
                    action = BrowserWebAction.AUTO_EXECUTE_JS,
                    scriptArg = script,
                    refArg = refId,
                ),
            )
        }
    }

    // --- Set-of-Mark, Baseline Visual Diff, OCR/PII Audit & Trace Export ---

    fun requestSetOfMarkCapture() {
        if (state.value.autoSnapshot == null) {
            emitMessage(UiMessage.Snackbar("Take a DOM Snapshot first so markers can align to elements."))
            return
        }
        state.update {
            it.copy(
                isAutoBusy = true,
                pendingAction = BrowserPendingAction(it.activeTabId, BrowserWebAction.AUTO_CAPTURE_SOM),
            )
        }
    }

    fun onSetOfMarkCaptured(bitmap: Bitmap?, pageUrl: String) {
        val snapshot: AutoDomSnapshot? = state.value.autoSnapshot
        if (bitmap == null || snapshot == null) {
            bitmap?.let { if (!it.isRecycled) it.recycle() }
            state.update { it.copy(isAutoBusy = false) }
            emitMessage(UiMessage.Snackbar("Could not capture Set-of-Mark screenshot."))
            return
        }
        scope.launch {
            var annotated: Bitmap? = null
            try {
                annotated = withContext(Dispatchers.Default) {
                    BrowserSetOfMarkRenderer.renderAnnotatedBitmap(bitmap, snapshot)
                }
                val host = BrowserUrlAndMediaUtils.displayHostFor(pageUrl).replace(Regex("[^A-Za-z0-9._-]+"), "_")
                val pending = browserRepository.createPendingDomDownload(
                    fileName = "som_${host}_${System.currentTimeMillis() % 100000}.png",
                    mimeType = "image/png",
                    sourceUrl = pageUrl,
                    sourcePageUrl = pageUrl,
                )
                val outcome = browserRepository.saveDomNodeRender(
                    downloadId = pending.id,
                    bitmap = annotated,
                    nodeLabel = "som_$host",
                    sourcePageUrl = pageUrl,
                )
                if (outcome.status == BrowserDownloadEngine.STATUS_COMPLETED && outcome.artifactId != null) {
                    emitMessage(
                        UiMessage.Snackbar(
                            text = "Saved Set-of-Mark (${snapshot.visibleCount} marks)",
                            actionLabel = "Open",
                            onAction = {
                                onOpenDownloadedArtifact(
                                    outcome.artifactId,
                                    BrowserUrlAndMediaUtils.DOWNLOAD_FOLDER_NAME,
                                    outcome.mimeType,
                                )
                            },
                        ),
                    )
                } else {
                    emitMessage(UiMessage.Snackbar("Failed to save SoM PNG: ${outcome.errorMessage}"))
                }
            } finally {
                if (!bitmap.isRecycled) bitmap.recycle()
                annotated?.let { if (!it.isRecycled) it.recycle() }
                state.update { it.copy(isAutoBusy = false) }
            }
        }
    }

    fun requestCaptureBaseline() {
        state.update {
            it.copy(
                isAutoBusy = true,
                pendingAction = BrowserPendingAction(it.activeTabId, BrowserWebAction.AUTO_CAPTURE_BASELINE),
            )
        }
    }

    fun onBaselineCaptured(bitmap: Bitmap?, pageUrl: String) {
        if (bitmap == null) {
            state.update { it.copy(isAutoBusy = false) }
            emitMessage(UiMessage.Snackbar("Could not capture baseline frame."))
            return
        }
        scope.launch {
            try {
                val sig = withContext(Dispatchers.Default) {
                    PerceptualFrameHasher.computeSignature(bitmap)
                }
                baselineSignature = sig
                val host = BrowserUrlAndMediaUtils.displayHostFor(pageUrl).ifBlank { "page" }
                state.update {
                    it.copy(
                        hasAutoBaseline = true,
                        autoBaselineLabel = "$host (${bitmap.width}×${bitmap.height})",
                        autoDiffReport = null,
                    )
                }
                emitMessage(UiMessage.Snackbar("Baseline saved for visual diff."))
            } finally {
                if (!bitmap.isRecycled) bitmap.recycle()
                state.update { it.copy(isAutoBusy = false) }
            }
        }
    }

    fun requestDiffAgainstBaseline() {
        if (baselineSignature == null) {
            emitMessage(UiMessage.Snackbar("Save a Baseline first to compare."))
            return
        }
        state.update {
            it.copy(
                isAutoBusy = true,
                pendingAction = BrowserPendingAction(it.activeTabId, BrowserWebAction.AUTO_DIFF_BASELINE),
            )
        }
    }

    fun onDiffCaptured(bitmap: Bitmap?) {
        val baseSig = baselineSignature
        if (bitmap == null || baseSig == null) {
            bitmap?.let { if (!it.isRecycled) it.recycle() }
            state.update { it.copy(isAutoBusy = false) }
            return
        }
        scope.launch {
            try {
                val report = withContext(Dispatchers.Default) {
                    val currentSig = PerceptualFrameHasher.computeSignature(bitmap)
                    val cmp = PerceptualFrameHasher.compare(baseSig, currentSig)
                    val pct = (cmp.changedCellRatio * 100.0).toInt()
                    ScreenDiffReport(
                        baselineLabel = state.value.autoBaselineLabel,
                        hasChanged = cmp.hasChanged,
                        hammingDistance = cmp.hammingDistance,
                        changedCellRatio = cmp.changedCellRatio.toFloat(),
                        changedRegionCountLabel = if (cmp.hasChanged) "$pct% grid changed" else "No significant drift",
                    )
                }
                state.update { it.copy(autoDiffReport = report) }
                emitMessage(
                    UiMessage.Snackbar(
                        if (report.hasChanged) "Visual diff: ${report.changedRegionCountLabel} (dHash ${report.hammingDistance})"
                        else "Screen matches baseline (dHash ${report.hammingDistance})",
                    ),
                )
            } finally {
                if (!bitmap.isRecycled) bitmap.recycle()
                state.update { it.copy(isAutoBusy = false) }
            }
        }
    }

    fun requestOcrAudit() {
        state.update {
            it.copy(
                isAutoBusy = true,
                pendingAction = BrowserPendingAction(it.activeTabId, BrowserWebAction.AUTO_CAPTURE_OCR_AUDIT),
            )
        }
    }

    fun onOcrAuditCaptured(bitmap: Bitmap?) {
        if (bitmap == null) {
            state.update { it.copy(isAutoBusy = false) }
            emitMessage(UiMessage.Snackbar("Could not capture screen for OCR audit."))
            return
        }
        scope.launch {
            try {
                val ocr = OcrAndRedactionEngine.recognizeBitmap(bitmap)
                val report = ScreenOcrAuditReport(
                    textCharCount = ocr.fullText.length,
                    lineCount = ocr.lines.size,
                    sensitiveCount = ocr.sensitiveMatches.size,
                    sensitiveCategories = ocr.sensitiveMatches.map { it.kind.name }.distinct(),
                )
                state.update { it.copy(autoOcrReport = report) }
                emitMessage(
                    UiMessage.Snackbar(
                        if (ocr.succeeded) {
                            "OCR audit: ${report.lineCount} lines, ${report.sensitiveCount} sensitive hit(s)."
                        } else {
                            "OCR audit unavailable: ${ocr.errorMessage.orEmpty()}"
                        },
                    ),
                )
            } finally {
                if (!bitmap.isRecycled) bitmap.recycle()
                state.update { it.copy(isAutoBusy = false) }
            }
        }
    }

    fun exportTraceBundle() {
        val snap = state.value
        val activeTab = snap.activeTab
        val json = BrowserAutomationUtils.buildTraceBundleJson(
            pageUrl = activeTab.url,
            pageTitle = activeTab.title,
            snapshot = snap.autoSnapshot,
            audit = snap.autoAudit,
            ocrReport = snap.autoOcrReport,
            diffReport = snap.autoDiffReport,
            steps = snap.autoSteps,
            consoleLogs = snap.autoConsoleLogs,
            networkLogs = snap.autoNetworkLogs,
        )
        scope.launch {
            val host = BrowserUrlAndMediaUtils.displayHostFor(activeTab.url).replace(Regex("[^A-Za-z0-9._-]+"), "_")
            val fileName = "trace_${host}_${System.currentTimeMillis() % 100000}.json"
            val pending = browserRepository.createPendingDomDownload(
                fileName = fileName,
                mimeType = "application/json",
                sourceUrl = activeTab.url,
                sourcePageUrl = activeTab.url,
            )
            val outcome = browserRepository.saveBrowserTextArtifact(
                downloadId = pending.id,
                fileName = fileName,
                content = json,
                mimeType = "application/json",
                tags = "browser,automation,trace,json",
                metadataSummary = "Automation trace (${snap.autoSteps.size} steps, ${snap.autoSnapshot?.elements?.size ?: 0} refs)",
            )
            if (outcome.status == BrowserDownloadEngine.STATUS_COMPLETED && outcome.artifactId != null) {
                emitMessage(
                    UiMessage.Snackbar(
                        text = "Exported trace: ${outcome.fileName}",
                        actionLabel = "Open",
                        onAction = {
                            onOpenDownloadedArtifact(
                                outcome.artifactId,
                                BrowserUrlAndMediaUtils.DOWNLOAD_FOLDER_NAME,
                                outcome.mimeType,
                            )
                        },
                    ),
                )
            } else {
                emitMessage(UiMessage.Snackbar("Trace export failed: ${outcome.errorMessage}"))
            }
        }
    }

    // --- Console & Passive Network Logs ---

    fun recordConsoleMessage(level: AutoConsoleLevel, message: String, source: String, lineNumber: Int) {
        val entry = ConsoleLogEntry(
            id = logIdCounter.getAndIncrement(),
            level = level,
            message = message.take(260),
            source = source.substringAfterLast('/').take(60),
            lineNumber = lineNumber,
            timestampEpochMs = System.currentTimeMillis(),
        )
        state.update { current ->
            val updated = (listOf(entry) + current.autoConsoleLogs).take(BrowserAutomationUtils.MAX_LOG_ENTRIES)
            current.copy(autoConsoleLogs = updated)
        }
    }

    fun recordNetworkRequest(url: String, method: String?, acceptHeader: String?) {
        if (!BrowserUrlAndMediaUtils.isSafeWebScheme(url)) return
        val now = System.currentTimeMillis()
        val entry = NetworkLogEntry(
            id = logIdCounter.getAndIncrement(),
            url = url.take(220),
            host = BrowserUrlAndMediaUtils.displayHostFor(url),
            method = method?.uppercase()?.take(8).orEmpty().ifBlank { "GET" },
            category = BrowserAutomationUtils.inferNetworkCategory(url, acceptHeader),
            timestampEpochMs = now,
        )
        state.update { current ->
            val updated = (listOf(entry) + current.autoNetworkLogs).take(BrowserAutomationUtils.MAX_LOG_ENTRIES)
            current.copy(autoNetworkLogs = updated, lastNetworkActivityEpochMs = now)
        }
    }

    fun clearLogs() {
        state.update { it.copy(autoConsoleLogs = emptyList(), autoNetworkLogs = emptyList()) }
    }
}
