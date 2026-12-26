package com.example.capture

import android.content.Context
import android.content.Intent

/**
 * Helper for serializing [TutorialCaptureService] intent extras and applying skip decisions
 * to [LiveCaptureState].
 */
internal object TutorialCaptureIntentHelper {

    fun putSmartConfigExtras(intent: Intent, config: SmartCaptureConfig) {
        intent.putExtra(TutorialCaptureService.EXTRA_IGNORE_SYSTEM_BARS, config.ignoreSystemBars)
        intent.putExtra(TutorialCaptureService.EXTRA_DETECT_REVISITS, config.detectRevisits)
        intent.putExtra(TutorialCaptureService.EXTRA_REQUIRE_SETTLE, config.requireSettleFrame)
        intent.putExtra(TutorialCaptureService.EXTRA_SKIP_BLANK, config.skipBlankFrames)
        intent.putExtra(TutorialCaptureService.EXTRA_AUTO_SPOTLIGHT, config.autoSpotlightDiff)
        intent.putExtra(TutorialCaptureService.EXTRA_RECURSIVE_CROP_BORDERS, config.recursiveCropBorders)
        intent.putExtra(TutorialCaptureService.EXTRA_MAX_SESSION_STEPS, config.maxSessionSteps)
        intent.putExtra(TutorialCaptureService.EXTRA_IDLE_AUTO_PAUSE_MS, config.idleAutoPauseMs)
        intent.putExtra(TutorialCaptureService.EXTRA_PIPELINE_CONFIG_JSON, config.pipelineConfig.toJson())
    }

    fun readSmartConfigExtras(intent: Intent): SmartCaptureConfig {
        val ignoreSystemBars = intent.getBooleanExtra(TutorialCaptureService.EXTRA_IGNORE_SYSTEM_BARS, true)
        val detectRevisits = intent.getBooleanExtra(TutorialCaptureService.EXTRA_DETECT_REVISITS, true)
        val requireSettleFrame = intent.getBooleanExtra(TutorialCaptureService.EXTRA_REQUIRE_SETTLE, true)
        val skipBlankFrames = intent.getBooleanExtra(TutorialCaptureService.EXTRA_SKIP_BLANK, true)
        val autoSpotlightDiff = intent.getBooleanExtra(TutorialCaptureService.EXTRA_AUTO_SPOTLIGHT, false)
        val recursiveCropBorders = intent.getBooleanExtra(TutorialCaptureService.EXTRA_RECURSIVE_CROP_BORDERS, true)
        val maxSessionSteps = intent.getIntExtra(
            TutorialCaptureService.EXTRA_MAX_SESSION_STEPS,
            SmartCaptureConfig.DEFAULT_MAX_SESSION_STEPS,
        )
        val idleAutoPauseMs = intent.getLongExtra(
            TutorialCaptureService.EXTRA_IDLE_AUTO_PAUSE_MS,
            SmartCaptureConfig.DEFAULT_IDLE_AUTO_PAUSE_MS,
        )
        val parsedPipeline = FramePipelineConfig.fromJsonOrNull(
            intent.getStringExtra(TutorialCaptureService.EXTRA_PIPELINE_CONFIG_JSON),
        )
        return SmartCaptureConfig(
            ignoreSystemBars = ignoreSystemBars,
            detectRevisits = detectRevisits,
            requireSettleFrame = requireSettleFrame,
            skipBlankFrames = skipBlankFrames,
            autoSpotlightDiff = autoSpotlightDiff,
            recursiveCropBorders = recursiveCropBorders,
            maxSessionSteps = maxSessionSteps,
            idleAutoPauseMs = idleAutoPauseMs,
            pipelineConfig = parsedPipeline ?: FramePipelineConfig(
                FramePipelineConfig.defaultLayers(
                    ignoreSystemBars = ignoreSystemBars,
                    detectRevisits = detectRevisits,
                    requireSettleFrame = requireSettleFrame,
                    skipBlankFrames = skipBlankFrames,
                    autoSpotlightDiff = autoSpotlightDiff,
                    recursiveCropBorders = recursiveCropBorders,
                ),
            ),
        )
    }

    fun buildStartIntent(
        context: Context,
        resultCode: Int,
        resultData: Intent,
        tutorialId: Long,
        tutorialTitle: String,
        consentMode: CaptureConsentMode,
        intervalMs: Long,
        smartConfig: SmartCaptureConfig,
    ): Intent = Intent(context, TutorialCaptureService::class.java).apply {
        action = TutorialCaptureService.ACTION_START_CAPTURE
        putExtra(TutorialCaptureService.EXTRA_RESULT_CODE, resultCode)
        putExtra(TutorialCaptureService.EXTRA_RESULT_DATA, resultData)
        putExtra(TutorialCaptureService.EXTRA_TUTORIAL_ID, tutorialId)
        putExtra(TutorialCaptureService.EXTRA_TUTORIAL_TITLE, tutorialTitle)
        putExtra(TutorialCaptureService.EXTRA_CONSENT_MODE, consentMode.name)
        putExtra(
            TutorialCaptureService.EXTRA_INTERVAL_MS,
            intervalMs.coerceIn(
                TutorialCaptureService.MIN_SAMPLE_INTERVAL_MS,
                TutorialCaptureService.MAX_SAMPLE_INTERVAL_MS,
            ),
        )
        putSmartConfigExtras(this, smartConfig)
    }

    fun applySkipDecision(
        state: LiveCaptureState,
        decision: FrameFilterDecision,
        nowMs: Long,
    ): LiveCaptureState = when (decision) {
        is FrameFilterDecision.SkipBlank -> state.copy(
            skippedBlankCount = state.skippedBlankCount + 1,
            lastFrameSummary = decision.summary,
            lastSampleEpochMs = nowMs,
        )
        is FrameFilterDecision.SkipDuplicate -> state.copy(
            skippedDuplicateCount = state.skippedDuplicateCount + 1,
            lastFrameSummary = decision.summary,
            lastSampleEpochMs = nowMs,
        )
        is FrameFilterDecision.SkipRevisit -> state.copy(
            skippedRevisitCount = state.skippedRevisitCount + 1,
            lastFrameSummary = decision.summary,
            lastSampleEpochMs = nowMs,
        )
        is FrameFilterDecision.SkipUnstable -> state.copy(
            skippedUnstableCount = state.skippedUnstableCount + 1,
            lastFrameSummary = decision.summary,
            lastSampleEpochMs = nowMs,
        )
        is FrameFilterDecision.Accept -> state
    }

    fun applyPipelineSkip(
        state: LiveCaptureState,
        skipped: FramePipelineResult.Skipped,
        nowMs: Long,
    ): LiveCaptureState {
        val base = state.copy(
            lastFrameSummary = skipped.summary,
            lastSampleEpochMs = nowMs,
            lastPipelineMetrics = skipped.metrics,
            lastPipelineDurationMs = skipped.totalDurationMs,
            modelPendingNotice = skipped.modelPendingNotice ?: state.modelPendingNotice,
        )
        return when (skipped.layerType) {
            FrameLayerType.SKIP_BLANK -> base.copy(skippedBlankCount = base.skippedBlankCount + 1)
            FrameLayerType.SKIP_DUPLICATE -> base.copy(skippedDuplicateCount = base.skippedDuplicateCount + 1)
            FrameLayerType.SKIP_REVISIT -> base.copy(skippedRevisitCount = base.skippedRevisitCount + 1)
            FrameLayerType.REQUIRE_SETTLE -> base.copy(skippedUnstableCount = base.skippedUnstableCount + 1)
            else -> base.copy(skippedLayerCount = base.skippedLayerCount + 1)
        }
    }
}
