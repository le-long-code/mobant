package com.example.capture

import android.content.Context
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.os.Handler
import android.os.HandlerThread
import com.example.data.repository.TutorialRepository

internal object TutorialCaptureSessionHelper {

    fun buildInitialCaptureState(
        tutorialId: Long,
        tutorialTitle: String,
        consentMode: CaptureConsentMode,
        intervalMs: Long,
        smartConfig: SmartCaptureConfig,
        width: Int,
        height: Int,
        nowMs: Long = System.currentTimeMillis(),
    ): LiveCaptureState {
        val intervalText = formatCaptureInterval(intervalMs)
        return LiveCaptureState(
            status = LiveCaptureStatus.CAPTURING,
            tutorialId = tutorialId,
            tutorialTitle = tutorialTitle,
            consentMode = consentMode,
            intervalMs = intervalMs,
            smartConfig = smartConfig,
            capturedCount = 0,
            skippedDuplicateCount = 0,
            skippedRevisitCount = 0,
            skippedBlankCount = 0,
            skippedUnstableCount = 0,
            skippedLayerCount = 0,
            captureWidth = width,
            captureHeight = height,
            isContentVisible = true,
            lastFrameSummary = "Capturing every $intervalText (${smartConfig.pipelineConfig.enabledLayers().size} layers active)",
            lastSampleEpochMs = nowMs,
            lastPipelineMetrics = emptyList(),
            lastPipelineDurationMs = 0L,
            modelPendingNotice = null,
            autoPausedReason = null,
        )
    }

    suspend fun evaluateAndSaveFrame(
        appContext: Context,
        tutorialRepository: TutorialRepository,
        tutorialId: Long,
        pipelineEngine: FramePipelineEngine,
        pipelineSessionState: FramePipelineSessionState,
        snapshotCopy: Bitmap,
        cfg: SmartCaptureConfig,
        forceCapture: Boolean,
        triggerLabel: String,
        onAutoPause: (String) -> Unit,
        onNotificationUpdate: () -> Unit,
    ): Boolean {
        val nowMs = System.currentTimeMillis()
        val result = pipelineEngine.evaluate(
            rawBitmap = snapshotCopy,
            config = cfg.pipelineConfig,
            ignoreSystemBars = cfg.ignoreSystemBars,
            forceCapture = forceCapture,
            triggerLabel = triggerLabel,
            sessionState = pipelineSessionState,
        )

        val accepted = when (result) {
            is FramePipelineResult.Accepted -> result
            is FramePipelineResult.Skipped -> {
                TutorialCaptureController.updateState(appContext) { state ->
                    TutorialCaptureIntentHelper.applyPipelineSkip(state, result, nowMs)
                }
                pipelineSessionState.idleAutoPauseMessage(cfg, nowMs)?.let(onAutoPause)
                onNotificationUpdate()
                return true
            }
        }

        try {
            val frameToUse = accepted.finalBitmap
            val autoRegion = accepted.autoRegion
            val detailSuffix = if (accepted.notes.isNotEmpty()) {
                " • ${accepted.notes.joinToString(" • ")}"
            } else {
                ""
            }
            val note = if (forceCapture) {
                "Manual Snap Now (${frameToUse.width}x${frameToUse.height}$detailSuffix)"
            } else {
                "Auto-captured screen state (${frameToUse.width}x${frameToUse.height}$detailSuffix)"
            }
            val sourceTag = (listOf("screen_capture") + accepted.tags).distinct().joinToString(",")
            val savedStep = tutorialRepository.addCapturedFrameStep(
                tutorialId = tutorialId,
                bitmap = frameToUse,
                captureNote = note,
                sourceTag = sourceTag,
                customStepTitle = accepted.suggestedTitle,
                focusX = autoRegion?.x,
                focusY = autoRegion?.y,
                focusWidth = autoRegion?.width,
                focusHeight = autoRegion?.height,
            )

            if (savedStep != null) {
                pipelineSessionState.recordAccepted(accepted.rawSignature, nowMs)
                var newCapturedCount = 0
                TutorialCaptureController.updateState(appContext) { state ->
                    newCapturedCount = state.capturedCount + 1
                    state.copy(
                        capturedCount = newCapturedCount,
                        lastCapturedStepId = savedStep.id,
                        lastFrameSummary = "Saved ${savedStep.stepTitle} ($triggerLabel • ${accepted.totalDurationMs}ms$detailSuffix)",
                        lastSampleEpochMs = nowMs,
                        lastPipelineMetrics = accepted.metrics,
                        lastPipelineDurationMs = accepted.totalDurationMs,
                        modelPendingNotice = accepted.modelPendingNotice,
                    )
                }
                if (!forceCapture && cfg.maxSessionSteps > 0 && newCapturedCount >= cfg.maxSessionSteps) {
                    onAutoPause("Auto-paused at ${cfg.maxSessionSteps}-step session cap")
                } else {
                    onNotificationUpdate()
                }
                return true
            }
            return false
        } finally {
            accepted.releaseIfOwned(snapshotCopy)
        }
    }

    fun buildImageReader(
        width: Int,
        height: Int,
        imageHandler: Handler?,
        onFrameReady: (Bitmap, Long) -> Boolean,
        shouldCopyFrame: (Long) -> Boolean,
        onImmediateSnapReady: () -> Unit,
    ): ImageReader {
        val safeW = width.coerceAtLeast(1)
        val safeH = height.coerceAtLeast(1)
        return ImageReader.newInstance(safeW, safeH, PixelFormat.RGBA_8888, 2).apply {
            setOnImageAvailableListener(
                { reader ->
                    val image = runCatching { reader.acquireLatestImage() }.getOrNull()
                        ?: return@setOnImageAvailableListener
                    image.use { img ->
                        val now = System.currentTimeMillis()
                        if (shouldCopyFrame(now)) {
                            val bitmap = TutorialCaptureFrameHelper.imageToBitmap(img) ?: return@use
                            if (onFrameReady(bitmap, now)) {
                                onImmediateSnapReady()
                            }
                        }
                    }
                },
                imageHandler,
            )
        }
    }

    fun releaseProjectionAndSurface(
        surfaceLock: Any,
        virtualDisplay: VirtualDisplay?,
        imageReader: ImageReader?,
        projection: MediaProjection?,
        callback: MediaProjection.Callback?,
        fromSystemCallback: Boolean,
        imageThread: HandlerThread?,
    ) {
        synchronized(surfaceLock) {
            virtualDisplay?.release()
            imageReader?.setOnImageAvailableListener(null, null)
            imageReader?.close()
        }
        if (projection != null) {
            if (callback != null) {
                runCatching { projection.unregisterCallback(callback) }
            }
            if (!fromSystemCallback) {
                runCatching { projection.stop() }
            }
        }
        imageThread?.quitSafely()
    }

    fun applyPauseToggle(
        appContext: Context,
        frameFilter: TutorialCaptureFrameFilter,
        pipelineSessionState: FramePipelineSessionState? = null,
        sampleIntervalMs: Long,
        onStatusPersist: (String) -> Unit,
        onNotificationUpdate: () -> Unit,
    ) {
        val current = TutorialCaptureController.state.value
        if (!current.isActive) return
        val nextStatus = if (current.status == LiveCaptureStatus.CAPTURING) {
            LiveCaptureStatus.PAUSED
        } else {
            LiveCaptureStatus.CAPTURING
        }
        if (nextStatus == LiveCaptureStatus.CAPTURING) {
            val now = System.currentTimeMillis()
            frameFilter.markResumed(now)
            pipelineSessionState?.markResumed(now)
        }
        TutorialCaptureController.updateState(appContext) { state ->
            state.copy(
                status = nextStatus,
                autoPausedReason = if (nextStatus == LiveCaptureStatus.CAPTURING) null else state.autoPausedReason,
                lastFrameSummary = if (nextStatus == LiveCaptureStatus.PAUSED) {
                    "Capture paused"
                } else {
                    "Capture resumed (${formatCaptureInterval(sampleIntervalMs)} sampling)"
                },
            )
        }
        onStatusPersist(if (nextStatus == LiveCaptureStatus.PAUSED) "PAUSED" else "CAPTURING")
        onNotificationUpdate()
    }

    fun applyAutoPause(
        appContext: Context,
        reason: String,
        onStatusPersist: (String) -> Unit,
        onNotificationUpdate: () -> Unit,
    ) {
        TutorialCaptureController.updateState(appContext) { state ->
            state.copy(
                status = LiveCaptureStatus.PAUSED,
                autoPausedReason = reason,
                lastFrameSummary = reason,
                lastSampleEpochMs = System.currentTimeMillis(),
            )
        }
        onStatusPersist("PAUSED")
        onNotificationUpdate()
    }

    fun resizeCaptureSurface(
        appContext: Context,
        surfaceLock: Any,
        virtualDisplay: VirtualDisplay?,
        oldReader: ImageReader?,
        densityDpi: Int,
        newWidth: Int,
        newHeight: Int,
        createReader: (Int, Int) -> ImageReader,
    ): ImageReader? {
        val newReader: ImageReader
        synchronized(surfaceLock) {
            val display = virtualDisplay ?: return null
            newReader = createReader(newWidth, newHeight)
            display.resize(newWidth, newHeight, densityDpi)
            display.surface = newReader.surface
            oldReader?.setOnImageAvailableListener(null, null)
            oldReader?.close()
        }
        TutorialCaptureController.updateState(appContext) { state ->
            state.copy(
                captureWidth = newWidth,
                captureHeight = newHeight,
                lastFrameSummary = "Viewport resized to ${newWidth}x${newHeight}",
            )
        }
        return newReader
    }
}
