package com.example.capture

import android.graphics.Bitmap

internal sealed interface FrameFilterDecision {
    data class SkipBlank(val summary: String) : FrameFilterDecision
    data class SkipDuplicate(val summary: String) : FrameFilterDecision
    data class SkipRevisit(val summary: String) : FrameFilterDecision
    data class SkipUnstable(val summary: String) : FrameFilterDecision
    data class Accept(
        val signature: PerceptualSignature,
        val autoRegion: ChangedRegion?,
    ) : FrameFilterDecision
}

internal class TutorialCaptureFrameFilter {
    private var lastAcceptedSignature: PerceptualSignature? = null
    private var lastRawSignature: PerceptualSignature? = null
    private var lastAcceptedEpochMs: Long = 0L
    private var hasCapturedAnyInSession: Boolean = false
    private val recentSignatures = RollingSignatureWindow(PerceptualFrameHasher.DEFAULT_REVISIT_WINDOW)

    fun reset(nowMs: Long = System.currentTimeMillis()) {
        lastAcceptedSignature = null
        lastRawSignature = null
        lastAcceptedEpochMs = nowMs
        hasCapturedAnyInSession = false
        recentSignatures.clear()
    }

    fun clearSignatures() {
        lastAcceptedSignature = null
        lastRawSignature = null
        recentSignatures.clear()
    }

    fun markResumed(nowMs: Long = System.currentTimeMillis()) {
        lastAcceptedEpochMs = nowMs
    }

    fun evaluate(
        bitmap: Bitmap,
        cfg: SmartCaptureConfig,
        forceCapture: Boolean,
        triggerLabel: String,
    ): FrameFilterDecision {
        val signature = PerceptualFrameHasher.computeSignature(
            bitmap = bitmap,
            ignoreSystemBars = cfg.ignoreSystemBars,
        )
        val previousRaw = lastRawSignature
        lastRawSignature = signature

        if (!forceCapture) {
            if (cfg.skipBlankFrames && PerceptualFrameHasher.isBlankOrSolidFrame(signature)) {
                return FrameFilterDecision.SkipBlank("Skipped blank/loading frame ($triggerLabel)")
            }

            val comparison = PerceptualFrameHasher.compare(lastAcceptedSignature, signature)
            if (!comparison.hasChanged) {
                return FrameFilterDecision.SkipDuplicate(
                    "Skipped duplicate frame ($triggerLabel, Δhash=${comparison.hammingDistance})",
                )
            }

            if (cfg.detectRevisits) {
                val revisit = recentSignatures.findMatch(signature)
                if (revisit != null) {
                    return FrameFilterDecision.SkipRevisit(
                        "Skipped revisited screen (Δhash=${revisit.comparison.hammingDistance})",
                    )
                }
            }

            if (cfg.requireSettleFrame && hasCapturedAnyInSession &&
                !PerceptualFrameHasher.isStableTransition(previousRaw, signature)
            ) {
                return FrameFilterDecision.SkipUnstable("Waiting for screen to settle ($triggerLabel)")
            }
        }

        val autoRegion = if (cfg.autoSpotlightDiff && lastAcceptedSignature != null) {
            PerceptualFrameHasher.computeChangedRegion(lastAcceptedSignature, signature)
        } else {
            null
        }
        return FrameFilterDecision.Accept(signature = signature, autoRegion = autoRegion)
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
