package com.example.ui.tutorials

import android.app.Activity
import android.app.Application
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.os.Build
import com.example.R
import com.example.capture.CaptureConsentMode
import com.example.capture.SmartCaptureConfig
import com.example.capture.TutorialCaptureController
import com.example.capture.TutorialCaptureService
import com.example.capture.TutorialCaptureTileService
import com.example.data.repository.MobantRepository
import com.example.data.repository.TutorialRepository
import com.example.ui.viewmodel.UiMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

internal class TutorialLiveCaptureDelegate(
    private val application: Application,
    private val scope: CoroutineScope,
    private val repository: MobantRepository,
    private val tutorialRepository: TutorialRepository,
    private val onNavigateToTutorials: () -> Unit,
    private val onSelectedProjectIdChanged: (Long) -> Unit,
    private val emitMessage: (UiMessage) -> Unit,
) {
    fun handleIncomingIntent(intent: Intent?) {
        intent ?: return
        val startFromTile = intent.action == TutorialCaptureTileService.ACTION_TILE_LAUNCH_CAPTURE ||
            intent.getBooleanExtra(TutorialCaptureTileService.EXTRA_START_LIVE_CAPTURE, false)
        val openFromNotification = intent.action == TutorialCaptureService.ACTION_OPEN_TUTORIALS_FROM_NOTIFICATION ||
            intent.getBooleanExtra(TutorialCaptureService.EXTRA_OPEN_TUTORIALS, false)

        if (startFromTile) {
            onNavigateToTutorials()
            TutorialCaptureController.requestStartFromTile()
            intent.removeExtra(TutorialCaptureTileService.EXTRA_START_LIVE_CAPTURE)
        } else if (openFromNotification) {
            onNavigateToTutorials()
            intent.removeExtra(TutorialCaptureService.EXTRA_OPEN_TUTORIALS)
        }
    }

    fun setCaptureConsentMode(mode: CaptureConsentMode) {
        TutorialCaptureController.setConsentMode(mode)
    }

    fun setSmartCaptureConfig(config: SmartCaptureConfig) {
        TutorialCaptureController.sendUpdateSmartConfig(application, config)
    }

    fun createScreenCaptureConsentIntent(context: Context, mode: CaptureConsentMode): Intent {
        val manager = context.getSystemService(MediaProjectionManager::class.java)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val config = when (mode) {
                CaptureConsentMode.USER_CHOICE -> MediaProjectionConfig.createConfigForUserChoice()
                CaptureConsentMode.FULL_SCREEN_ONLY -> MediaProjectionConfig.createConfigForDefaultDisplay()
            }
            manager.createScreenCaptureIntent(config)
        } else {
            manager.createScreenCaptureIntent()
        }
    }

    fun startLiveCaptureWithResult(
        resultCode: Int,
        data: Intent?,
        preferredTutorialId: Long?,
        consentMode: CaptureConsentMode,
    ) {
        if (resultCode != Activity.RESULT_OK || data == null) {
            emitMessage(UiMessage.Snackbar("Screen capture permission cancelled"))
            return
        }
        scope.launch {
            val pendingIntervalMs = TutorialCaptureController.state.value.intervalMs
            val project = tutorialRepository.getOrCreateLiveCaptureProject(
                preferredTutorialId = preferredTutorialId,
                defaultIntervalMs = pendingIntervalMs,
            )
            onSelectedProjectIdChanged(project.id)
            repository.recordHandoff(
                fromMiniApp = "Tutorials",
                toMiniApp = "Screen Capture",
                actionLabel = "Live capture (${consentMode.label})",
                artifactName = project.title,
            )
            TutorialCaptureController.startCaptureService(
                context = application,
                resultCode = resultCode,
                resultData = data,
                tutorialId = project.id,
                tutorialTitle = project.title,
                consentMode = consentMode,
                intervalMs = project.captureIntervalMs,
            )
            emitMessage(UiMessage.Snackbar("Live screen capture active for ${project.title}"))
        }
    }

    fun snapLiveCaptureNow() {
        TutorialCaptureController.sendSnapNow(application)
    }

    fun togglePauseLiveCapture() {
        TutorialCaptureController.sendTogglePause(application)
    }

    fun stopLiveCapture() {
        TutorialCaptureController.sendStop(application)
    }

    fun requestAddQuickSettingsTile(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val statusBarManager = context.getSystemService(StatusBarManager::class.java)
            statusBarManager.requestAddTileService(
                ComponentName(context, TutorialCaptureTileService::class.java),
                context.getString(R.string.qs_tile_tutorial_capture),
                Icon.createWithResource(context, R.drawable.ic_qs_tutorial_capture),
                context.mainExecutor,
            ) { resultCode ->
                val msg = when (resultCode) {
                    StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED ->
                        "Added 'Tutorial Capture' to Quick Settings"
                    StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED ->
                        "'Tutorial Capture' is already in Quick Settings"
                    else ->
                        "You can add 'Tutorial Capture' via Quick Settings Edit"
                }
                emitMessage(UiMessage.Snackbar(msg))
            }
        } else {
            emitMessage(
                UiMessage.Snackbar("Swipe down Quick Settings and tap Edit to add 'Tutorial Capture'"),
            )
        }
    }
}
