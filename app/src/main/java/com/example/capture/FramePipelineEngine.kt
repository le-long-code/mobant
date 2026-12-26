package com.example.capture

import android.graphics.Bitmap
import android.os.SystemClock

/**
 * Temporal state shared across sequential frames in one capture session.
 */
class FramePipelineSessionState(
    revisitWindowCapacity: Int = PerceptualFrameHasher.DEFAULT_REVISIT_WINDOW,
) {
    var lastAcceptedSignature: PerceptualSignature? = null
        private set
    var previousRawSignature: PerceptualSignature? = null
        private set
    var lastRawSignature: PerceptualSignature? = null
        private set
    var lastAcceptedEpochMs: Long = 0L
        private set
    var hasCapturedAnyInSession: Boolean = false
        private set
    val recentSignatures = RollingSignatureWindow(revisitWindowCapacity)

    fun reset(nowMs: Long = System.currentTimeMillis()) {
        lastAcceptedSignature = null
        previousRawSignature = null
        lastRawSignature = null
        lastAcceptedEpochMs = nowMs
        hasCapturedAnyInSession = false
        recentSignatures.clear()
    }

    fun clearSignatures() {
        lastAcceptedSignature = null
        previousRawSignature = null
        lastRawSignature = null
        recentSignatures.clear()
    }

    fun markResumed(nowMs: Long = System.currentTimeMillis()) {
        lastAcceptedEpochMs = nowMs
    }

    fun beginFrame(rawSignature: PerceptualSignature) {
        previousRawSignature = lastRawSignature
        lastRawSignature = rawSignature
    }

    fun recordAccepted(signature: PerceptualSignature, nowMs: Long) {
        lastAcceptedSignature = signature
        recentSignatures.record(signature)
        lastAcceptedEpochMs = nowMs
        hasCapturedAnyInSession = true
    }

    fun idleAutoPauseMessage(cfg: SmartCaptureConfig, nowMs: Long): String? {
        if (cfg.idleAutoPauseMs <= 0L) return null
        if (nowMs - lastAcceptedEpochMs < cfg.idleAutoPauseMs) return null
        val mins = (cfg.idleAutoPauseMs / 60_000L).coerceAtLeast(1L)
        return "Auto-paused after ${mins}m with no new screens"
    }
}

/**
 * Standalone ordered frame processing engine (Linear Stack v1).
 * Evaluates enabled [FrameLayer] nodes sequentially and short-circuits on the first [FrameLayerOutcome.Skip].
 */
class FramePipelineEngine(
    private val layers: Map<FrameLayerType, FrameLayer> = FramePipelineLayers.defaultRegistry(),
) {
    suspend fun evaluate(
        rawBitmap: Bitmap,
        config: FramePipelineConfig,
        ignoreSystemBars: Boolean,
        forceCapture: Boolean,
        triggerLabel: String,
        sessionState: FramePipelineSessionState,
        clockMs: () -> Long = { SystemClock.elapsedRealtime() },
    ): FramePipelineResult {
        val totalStart = clockMs()
        val ctx = FrameContext(
            initialBitmap = rawBitmap,
            triggerLabel = triggerLabel,
            forceCapture = forceCapture,
            ignoreSystemBars = ignoreSystemBars,
            sessionState = sessionState,
        )

        // Capture the raw perceptual signature once before transforms so settle detection stays accurate.
        val rawSig = ctx.getOrComputeSignature(ignoreSystemBars)
        sessionState.beginFrame(rawSig)

        val metrics = mutableListOf<LayerRunMetric>()
        var skipped = false

        try {
            for (layerCfg in config.layers) {
                if (!layerCfg.enabled) continue
                val handler = layers[layerCfg.type] ?: continue

                val stepStart = clockMs()
                val outcome = handler.process(layerCfg.copy(ignoreSystemBars = ignoreSystemBars), ctx)
                val elapsed = (clockMs() - stepStart).coerceAtLeast(0L)

                when (outcome) {
                    is FrameLayerOutcome.Pass -> {
                        metrics.add(
                            LayerRunMetric(
                                layerId = layerCfg.id,
                                type = layerCfg.type,
                                outcome = if (forceCapture && layerCfg.activeCategory() == FrameLayerCategory.GATE) {
                                    "BYPASSED"
                                } else {
                                    "PASS"
                                },
                                durationMs = elapsed,
                            ),
                        )
                    }
                    is FrameLayerOutcome.PendingPass -> {
                        metrics.add(
                            LayerRunMetric(
                                layerId = layerCfg.id,
                                type = layerCfg.type,
                                outcome = "PENDING",
                                durationMs = elapsed,
                            ),
                        )
                    }
                    is FrameLayerOutcome.Skip -> {
                        metrics.add(
                            LayerRunMetric(
                                layerId = layerCfg.id,
                                type = layerCfg.type,
                                outcome = "SKIP",
                                durationMs = elapsed,
                            ),
                        )
                        skipped = true
                        return FramePipelineResult.Skipped(
                            layerType = outcome.filterType,
                            summary = outcome.reason,
                            totalDurationMs = (clockMs() - totalStart).coerceAtLeast(0L),
                            metrics = metrics,
                            modelPendingNotice = ctx.modelPendingNotice,
                        )
                    }
                }
            }

            val finalSignature = ctx.getOrComputeSignature(ignoreSystemBars)
            val owns = ctx.bitmap !== rawBitmap
            return FramePipelineResult.Accepted(
                finalBitmap = ctx.bitmap,
                ownsBitmap = owns,
                rawSignature = finalSignature,
                autoRegion = ctx.autoRegion,
                borderCropped = ctx.borderCropped,
                notes = ctx.notes.toList(),
                tags = ctx.tags.toList(),
                suggestedTitle = ctx.suggestedTitle,
                modelPendingNotice = ctx.modelPendingNotice,
                totalDurationMs = (clockMs() - totalStart).coerceAtLeast(0L),
                metrics = metrics,
            )
        } finally {
            if (skipped) {
                ctx.detachOrReleaseIntermediate()
            }
        }
    }
}
