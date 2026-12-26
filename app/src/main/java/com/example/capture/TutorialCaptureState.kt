package com.example.capture

import java.util.Locale

enum class LiveCaptureStatus {
    IDLE,
    CAPTURING,
    PAUSED,
}

enum class CaptureConsentMode(val label: String, val description: String) {
    USER_CHOICE(
        label = "Single App or Screen",
        description = "Android 14+ picker lets you share one app window or the full screen.",
    ),
    FULL_SCREEN_ONLY(
        label = "Full Screen",
        description = "Requests the entire tablet display directly via MediaProjectionConfig.",
    ),
}

data class SmartCaptureConfig(
    val ignoreSystemBars: Boolean = true,
    val detectRevisits: Boolean = true,
    val requireSettleFrame: Boolean = true,
    val skipBlankFrames: Boolean = true,
    val autoSpotlightDiff: Boolean = false,
    val recursiveCropBorders: Boolean = true,
    val maxSessionSteps: Int = DEFAULT_MAX_SESSION_STEPS,
    val idleAutoPauseMs: Long = DEFAULT_IDLE_AUTO_PAUSE_MS,
    val pipelineConfig: FramePipelineConfig = FramePipelineConfig(
        FramePipelineConfig.defaultLayers(
            ignoreSystemBars = ignoreSystemBars,
            detectRevisits = detectRevisits,
            requireSettleFrame = requireSettleFrame,
            skipBlankFrames = skipBlankFrames,
            autoSpotlightDiff = autoSpotlightDiff,
            recursiveCropBorders = recursiveCropBorders,
        ),
    ),
) {
    /**
     * Updates [pipelineConfig] and synchronizes the matching legacy boolean toggles so
     * existing quick-filter chips and Intent extras remain consistent.
     */
    fun withPipelineConfig(updated: FramePipelineConfig): SmartCaptureConfig {
        fun isOrDefault(type: FrameLayerType): Boolean = updated.isEnabled(type)
        return copy(
            pipelineConfig = updated,
            detectRevisits = isOrDefault(FrameLayerType.SKIP_REVISIT),
            requireSettleFrame = isOrDefault(FrameLayerType.REQUIRE_SETTLE),
            skipBlankFrames = isOrDefault(FrameLayerType.SKIP_BLANK),
            autoSpotlightDiff = isOrDefault(FrameLayerType.AUTO_SPOTLIGHT),
            recursiveCropBorders = isOrDefault(FrameLayerType.BORDER_CROP),
        )
    }

    /**
     * Synchronizes legacy quick-filter booleans into the existing [pipelineConfig] layer order.
     */
    fun syncedFromLegacyToggles(): SmartCaptureConfig = copy(
        pipelineConfig = pipelineConfig.withLegacyFlagsSynced(
            ignoreSystemBars = ignoreSystemBars,
            detectRevisits = detectRevisits,
            requireSettleFrame = requireSettleFrame,
            skipBlankFrames = skipBlankFrames,
            autoSpotlightDiff = autoSpotlightDiff,
            recursiveCropBorders = recursiveCropBorders,
        ),
    )

    companion object {
        const val DEFAULT_MAX_SESSION_STEPS = 100
        const val DEFAULT_IDLE_AUTO_PAUSE_MS = 180_000L // 3 minutes
    }
}

data class LiveCaptureState(
    val status: LiveCaptureStatus = LiveCaptureStatus.IDLE,
    val tutorialId: Long? = null,
    val tutorialTitle: String = "",
    val consentMode: CaptureConsentMode = CaptureConsentMode.USER_CHOICE,
    val intervalMs: Long = 10_000L,
    val smartConfig: SmartCaptureConfig = SmartCaptureConfig(),
    val capturedCount: Int = 0,
    val skippedDuplicateCount: Int = 0,
    val skippedRevisitCount: Int = 0,
    val skippedBlankCount: Int = 0,
    val skippedUnstableCount: Int = 0,
    val skippedLayerCount: Int = 0,
    val captureWidth: Int = 0,
    val captureHeight: Int = 0,
    val isContentVisible: Boolean = true,
    val lastCapturedStepId: Long? = null,
    val lastFrameSummary: String = "",
    val lastSampleEpochMs: Long = 0L,
    val lastPipelineMetrics: List<LayerRunMetric> = emptyList(),
    val lastPipelineDurationMs: Long = 0L,
    val modelPendingNotice: String? = null,
    val autoPausedReason: String? = null,
    val errorMessage: String? = null,
) {
    val isActive: Boolean
        get() = status == LiveCaptureStatus.CAPTURING || status == LiveCaptureStatus.PAUSED

    val totalSkippedCount: Int
        get() = skippedDuplicateCount + skippedRevisitCount + skippedBlankCount + skippedUnstableCount + skippedLayerCount

    val intervalLabel: String
        get() = formatCaptureInterval(intervalMs)
}

fun formatCaptureInterval(intervalMs: Long): String {
    val clamped = intervalMs.coerceIn(100L, 60_000L)
    return if (clamped < 1_000L || clamped % 1_000L != 0L) {
        String.format(Locale.US, "%.1fs", clamped / 1000f)
    } else {
        "${clamped / 1_000L}s"
    }
}
