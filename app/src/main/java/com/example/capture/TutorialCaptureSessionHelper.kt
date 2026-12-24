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
            captureWidth = width,
            captureHeight = height,
            isContentVisible = true,
            lastFrameSummary = "Capturing every $intervalText with smart duplicate filtering",
            lastSampleEpochMs = nowMs,
            autoPausedReason = null,
        )
    }

    suspend fun evaluateAndSaveFrame(
        appContext: Context,
        tutorialRepository: TutorialRepository,
        tutorialId: Long,
        frameFilter: TutorialCaptureFrameFilter,
        snapshotCopy: Bitmap,
        cfg: SmartCaptureConfig,
        forceCapture: Boolean,
        triggerLabel: String,
        onAutoPause: (String) -> Unit,
        onNotificationUpdate: () -> Unit,
    ): Boolean {
        val nowMs = System.currentTimeMillis()
        val cropped = if (cfg.recursiveCropBorders) {
            BorderCropFilter.cropBordersOrNull(snapshotCopy)
        } else {
            null
        }
        val frameToUse = cropped ?: snapshotCopy
        try {
            val decision = frameFilter.evaluate(
                bitmap = frameToUse,
                cfg = cfg,
                forceCapture = forceCapture,
                triggerLabel = triggerLabel,
            )

            val accepted = when (decision) {
                is FrameFilterDecision.Accept -> decision
                else -> {
                    TutorialCaptureController.updateState(appContext) { state ->
                        TutorialCaptureIntentHelper.applySkipDecision(state, decision, nowMs)
                    }
                    frameFilter.idleAutoPauseMessage(cfg, nowMs)?.let(onAutoPause)
                    onNotificationUpdate()
                    return true
                }
            }

            val autoRegion = accepted.autoRegion
            val cropTag = if (cropped != null) " • border-cropped" else ""
            val note = if (forceCapture) {
                "Manual Snap Now (${frameToUse.width}x${frameToUse.height}$cropTag)"
            } else {
                "Auto-captured screen state (${frameToUse.width}x${frameToUse.height}$cropTag)"
            }
            val savedStep = tutorialRepository.addCapturedFrameStep(
                tutorialId = tutorialId,
                bitmap = frameToUse,
                captureNote = note,
                focusX = autoRegion?.x,
                focusY = autoRegion?.y,
                focusWidth = autoRegion?.width,
                focusHeight = autoRegion?.height,
            )

            if (savedStep != null) {
                frameFilter.recordAccepted(accepted.signature, nowMs)
                var newCapturedCount = 0
                TutorialCaptureController.updateState(appContext) { state ->
                    newCapturedCount = state.capturedCount + 1
                    val focusTag = if (autoRegion != null) " • spotlight" else ""
                    state.copy(
                        capturedCount = newCapturedCount,
                        lastCapturedStepId = savedStep.id,
                        lastFrameSummary = "Saved ${savedStep.stepTitle} ($triggerLabel$cropTag$focusTag)",
                        lastSampleEpochMs = nowMs,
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
            if (cropped != null && !cropped.isRecycled) {
                cropped.recycle()
            }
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
            frameFilter.markResumed(System.currentTimeMillis())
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
