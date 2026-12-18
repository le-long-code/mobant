package com.example.capture

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.quicksettings.TileService
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

object TutorialCaptureController {

    private val _state = MutableStateFlow(LiveCaptureState())
    val state: StateFlow<LiveCaptureState> = _state.asStateFlow()

    private val _pendingTileCaptureRequest = MutableStateFlow(false)
    val pendingTileCaptureRequest: StateFlow<Boolean> = _pendingTileCaptureRequest.asStateFlow()

    fun setConsentMode(mode: CaptureConsentMode) {
        _state.update { it.copy(consentMode = mode) }
    }

    fun setIntervalMs(intervalMs: Long) {
        val clamped = intervalMs.coerceIn(100L, 60_000L)
        _state.update { it.copy(intervalMs = clamped) }
    }

    fun setSmartConfig(config: SmartCaptureConfig) {
        _state.update { it.copy(smartConfig = config) }
    }

    fun requestStartFromTile() {
        _pendingTileCaptureRequest.value = true
    }

    fun consumeTileCaptureRequest(): Boolean {
        val current = _pendingTileCaptureRequest.value
        if (current) {
            _pendingTileCaptureRequest.value = false
        }
        return current
    }

    fun updateState(context: Context? = null, transform: (LiveCaptureState) -> LiveCaptureState) {
        _state.update(transform)
        if (context != null) {
            requestTileRefresh(context)
        }
    }

    fun resetToIdle(context: Context? = null, summary: String = "", error: String? = null) {
        _state.update { current ->
            current.copy(
                status = LiveCaptureStatus.IDLE,
                isContentVisible = true,
                lastFrameSummary = summary.ifBlank { current.lastFrameSummary },
                autoPausedReason = null,
                errorMessage = error,
            )
        }
        if (context != null) {
            requestTileRefresh(context)
        }
    }

    fun requestTileRefresh(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            runCatching {
                TileService.requestListeningState(
                    context.applicationContext,
                    ComponentName(context.applicationContext, TutorialCaptureTileService::class.java),
                )
            }
        }
    }

    fun startCaptureService(
        context: Context,
        resultCode: Int,
        resultData: Intent,
        tutorialId: Long,
        tutorialTitle: String,
        consentMode: CaptureConsentMode,
        intervalMs: Long = _state.value.intervalMs,
        smartConfig: SmartCaptureConfig = _state.value.smartConfig,
    ) {
        val clamped = intervalMs.coerceIn(100L, 60_000L)
        val intent = TutorialCaptureService.createStartIntent(
            context = context,
            resultCode = resultCode,
            resultData = resultData,
            tutorialId = tutorialId,
            tutorialTitle = tutorialTitle,
            consentMode = consentMode,
            intervalMs = clamped,
            smartConfig = smartConfig,
        )
        ContextCompat.startForegroundService(context, intent)
    }

    fun sendUpdateInterval(context: Context, intervalMs: Long) {
        val clamped = intervalMs.coerceIn(100L, 60_000L)
        _state.update { it.copy(intervalMs = clamped) }
        if (!_state.value.isActive) return
        val intent = Intent(context, TutorialCaptureService::class.java).apply {
            action = TutorialCaptureService.ACTION_UPDATE_INTERVAL
            putExtra(TutorialCaptureService.EXTRA_INTERVAL_MS, clamped)
        }
        context.startService(intent)
    }

    fun sendUpdateSmartConfig(context: Context, config: SmartCaptureConfig) {
        _state.update { it.copy(smartConfig = config) }
        if (!_state.value.isActive) return
        val intent = Intent(context, TutorialCaptureService::class.java).apply {
            action = TutorialCaptureService.ACTION_UPDATE_SMART_CONFIG
            TutorialCaptureService.putSmartConfigExtras(this, config)
        }
        context.startService(intent)
    }

    fun sendSnapNow(context: Context) {
        if (!_state.value.isActive) return
        val intent = Intent(context, TutorialCaptureService::class.java).apply {
            action = TutorialCaptureService.ACTION_SNAP_NOW
        }
        context.startService(intent)
    }

    fun sendTogglePause(context: Context) {
        if (!_state.value.isActive) return
        val intent = Intent(context, TutorialCaptureService::class.java).apply {
            action = TutorialCaptureService.ACTION_TOGGLE_PAUSE
        }
        context.startService(intent)
    }

    fun sendStop(context: Context) {
        if (!_state.value.isActive) return
        val intent = Intent(context, TutorialCaptureService::class.java).apply {
            action = TutorialCaptureService.ACTION_STOP_CAPTURE
        }
        context.startService(intent)
    }
}
