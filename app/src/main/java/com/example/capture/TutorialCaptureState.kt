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

data class LiveCaptureState(
    val status: LiveCaptureStatus = LiveCaptureStatus.IDLE,
    val tutorialId: Long? = null,
    val tutorialTitle: String = "",
    val consentMode: CaptureConsentMode = CaptureConsentMode.USER_CHOICE,
    val intervalMs: Long = 10_000L,
    val capturedCount: Int = 0,
    val skippedDuplicateCount: Int = 0,
    val captureWidth: Int = 0,
    val captureHeight: Int = 0,
    val isContentVisible: Boolean = true,
    val lastCapturedStepId: Long? = null,
    val lastFrameSummary: String = "",
    val lastSampleEpochMs: Long = 0L,
    val errorMessage: String? = null,
) {
    val isActive: Boolean
        get() = status == LiveCaptureStatus.CAPTURING || status == LiveCaptureStatus.PAUSED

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

