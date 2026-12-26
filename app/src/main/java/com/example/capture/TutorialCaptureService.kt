package com.example.capture

import android.app.Activity
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import androidx.core.app.ServiceCompat
import androidx.core.content.IntentCompat
import com.example.data.repository.TutorialRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicBoolean

class TutorialCaptureService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val processMutex = Mutex()
    private val frameLock = Any()
    private val surfaceLock = Any()

    private lateinit var tutorialRepository: TutorialRepository
    private lateinit var notificationManager: NotificationManager

    private var mediaProjection: MediaProjection? = null
    private var projectionCallback: MediaProjection.Callback? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var imageThread: HandlerThread? = null
    private var imageHandler: Handler? = null

    private var samplingJob: Job? = null
    private var activeTutorialId: Long = -1L
    private var activeTutorialTitle: String = ""
    private var activeConsentMode: CaptureConsentMode = CaptureConsentMode.USER_CHOICE
    @Volatile
    private var currentSampleIntervalMs: Long = SAMPLE_INTERVAL_MS
    @Volatile
    private var smartConfig: SmartCaptureConfig = SmartCaptureConfig()

    private var currentWidth: Int = 0
    private var currentHeight: Int = 0
    private var currentDensityDpi: Int = 0

    private var latestFrameBitmap: Bitmap? = null
    private var lastFrameCopyTimeMs: Long = 0L
    private val frameFilter = TutorialCaptureFrameFilter()
    private val pipelineEngine = FramePipelineEngine()
    private val pipelineSessionState = FramePipelineSessionState()

    private val immediateSnapPending = AtomicBoolean(false)
    private val isCleanedUp = AtomicBoolean(false)

    override fun onCreate() {
        super.onCreate()
        tutorialRepository = com.example.core.di.AppContainer.get(applicationContext).tutorialRepository
        notificationManager = getSystemService(NotificationManager::class.java)
        TutorialCaptureNotifications.ensureNotificationChannel(this, notificationManager)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START_CAPTURE -> handleStartCapture(intent)
            ACTION_SNAP_NOW -> handleSnapNow()
            ACTION_TOGGLE_PAUSE -> handleTogglePause()
            ACTION_UPDATE_INTERVAL -> handleUpdateInterval(intent)
            ACTION_UPDATE_SMART_CONFIG -> handleUpdateSmartConfig(intent)
            ACTION_STOP_CAPTURE -> cleanupAndStop(fromSystemCallback = false)
        }
        return START_NOT_STICKY
    }

    private fun handleStartCapture(intent: Intent) {
        isCleanedUp.set(false)

        val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
        val resultData = IntentCompat.getParcelableExtra(intent, EXTRA_RESULT_DATA, Intent::class.java)
        activeTutorialId = intent.getLongExtra(EXTRA_TUTORIAL_ID, -1L)
        activeTutorialTitle = intent.getStringExtra(EXTRA_TUTORIAL_TITLE).orEmpty().ifBlank { "Tutorial Session" }
        activeConsentMode = intent.getStringExtra(EXTRA_CONSENT_MODE)
            ?.let { raw -> runCatching { CaptureConsentMode.valueOf(raw) }.getOrNull() }
            ?: CaptureConsentMode.USER_CHOICE
        currentSampleIntervalMs = intent.getLongExtra(EXTRA_INTERVAL_MS, SAMPLE_INTERVAL_MS)
            .coerceIn(MIN_SAMPLE_INTERVAL_MS, MAX_SAMPLE_INTERVAL_MS)
        smartConfig = readSmartConfigExtras(intent)

        // Android 14+ requires startForeground() with FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
        // BEFORE calling MediaProjectionManager.getMediaProjection().
        TutorialCaptureNotifications.startForegroundCompat(
            this,
            TutorialCaptureNotifications.buildNotification(
                context = this,
                tutorialTitle = activeTutorialTitle,
                status = LiveCaptureStatus.CAPTURING,
                capturedCount = 0,
                skippedCount = 0,
            ),
        )

        if (resultCode != Activity.RESULT_OK || resultData == null || activeTutorialId <= 0L) {
            TutorialCaptureController.resetToIdle(
                context = applicationContext,
                error = "Screen capture permission was not granted.",
            )
            stopSelfSafely()
            return
        }

        val projectionManager = getSystemService(MediaProjectionManager::class.java)
        val projection = runCatching {
            projectionManager.getMediaProjection(resultCode, resultData)
        }.getOrNull()

        if (projection == null) {
            TutorialCaptureController.resetToIdle(
                context = applicationContext,
                error = "Unable to initialize MediaProjection session.",
            )
            stopSelfSafely()
            return
        }

        mediaProjection = projection
        val (initWidth, initHeight, densityDpi) = TutorialCaptureFrameHelper.resolveInitialCaptureMetrics(this)
        currentWidth = initWidth
        currentHeight = initHeight
        currentDensityDpi = densityDpi
        frameFilter.reset(System.currentTimeMillis())
        pipelineSessionState.reset(System.currentTimeMillis())

        val callback = object : MediaProjection.Callback() {
            override fun onStop() {
                cleanupAndStop(fromSystemCallback = true)
            }

            override fun onCapturedContentResize(width: Int, height: Int) {
                handleContentResize(width, height)
            }

            override fun onCapturedContentVisibilityChanged(isVisible: Boolean) {
                TutorialCaptureController.updateState(applicationContext) { state ->
                    state.copy(isContentVisible = isVisible)
                }
            }
        }
        projectionCallback = callback
        // Must register callback before createVirtualDisplay() on Android 14+.
        projection.registerCallback(callback, mainHandler)

        val thread = HandlerThread("MobantTutorialCaptureThread").apply { start() }
        imageThread = thread
        imageHandler = Handler(thread.looper)

        val reader = createImageReader(initWidth, initHeight)
        imageReader = reader

        virtualDisplay = projection.createVirtualDisplay(
            "MobantTutorialCapture",
            initWidth,
            initHeight,
            densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader.surface,
            null,
            imageHandler,
        )

        TutorialCaptureController.updateState(applicationContext) {
            TutorialCaptureSessionHelper.buildInitialCaptureState(
                tutorialId = activeTutorialId,
                tutorialTitle = activeTutorialTitle,
                consentMode = activeConsentMode,
                intervalMs = currentSampleIntervalMs,
                smartConfig = smartConfig,
                width = initWidth,
                height = initHeight,
            )
        }
        serviceScope.launch {
            tutorialRepository.setProjectStatus(activeTutorialId, "CAPTURING")
        }
        updateNotification()
        startSamplingLoop()
    }

    private fun createImageReader(width: Int, height: Int): ImageReader =
        TutorialCaptureSessionHelper.buildImageReader(
            width = width,
            height = height,
            imageHandler = imageHandler,
            shouldCopyFrame = { now ->
                val needImmediate = immediateSnapPending.get()
                val hasCached = synchronized(frameLock) { latestFrameBitmap != null }
                val cacheThrottleMs = (currentSampleIntervalMs / 2L).coerceIn(50L, FRAME_CACHE_THROTTLE_MS)
                !hasCached || needImmediate || now - lastFrameCopyTimeMs >= cacheThrottleMs
            },
            onFrameReady = { bitmap, now ->
                synchronized(frameLock) {
                    latestFrameBitmap?.let { old ->
                        if (!old.isRecycled) old.recycle()
                    }
                    latestFrameBitmap = bitmap
                    lastFrameCopyTimeMs = now
                }
                immediateSnapPending.compareAndSet(true, false)
            },
            onImmediateSnapReady = {
                serviceScope.launch {
                    captureLatestFrame(forceCapture = true, triggerLabel = "Manual Snap Now")
                }
            },
        )

    private fun handleContentResize(newWidth: Int, newHeight: Int) {
        if (newWidth <= 0 || newHeight <= 0 || isCleanedUp.get()) return
        if (newWidth == currentWidth && newHeight == currentHeight) return
        val newReader = TutorialCaptureSessionHelper.resizeCaptureSurface(
            appContext = applicationContext,
            surfaceLock = surfaceLock,
            virtualDisplay = virtualDisplay,
            oldReader = imageReader,
            densityDpi = currentDensityDpi,
            newWidth = newWidth,
            newHeight = newHeight,
            createReader = ::createImageReader,
        ) ?: return
        imageReader = newReader
        currentWidth = newWidth
        currentHeight = newHeight
    }

    private fun startSamplingLoop(performInitialCapture: Boolean = true) {
        samplingJob?.cancel()
        samplingJob = serviceScope.launch {
            if (performInitialCapture) {
                // Brief settle delay so VirtualDisplay delivers initial frame cleanly.
                delay(INITIAL_SETTLE_DELAY_MS)
                if (isActive && TutorialCaptureController.state.value.status == LiveCaptureStatus.CAPTURING) {
                    captureLatestFrame(forceCapture = false, triggerLabel = "Initial frame")
                }
            }

            while (isActive) {
                val waitMs = currentSampleIntervalMs
                delay(waitMs)
                val currentStatus = TutorialCaptureController.state.value.status
                if (currentStatus == LiveCaptureStatus.CAPTURING) {
                    val label = "${formatCaptureInterval(waitMs)} sampler"
                    captureLatestFrame(forceCapture = false, triggerLabel = label)
                }
            }
        }
    }

    private fun handleUpdateInterval(intent: Intent) {
        val requestedMs = intent.getLongExtra(EXTRA_INTERVAL_MS, currentSampleIntervalMs)
            .coerceIn(MIN_SAMPLE_INTERVAL_MS, MAX_SAMPLE_INTERVAL_MS)
        if (requestedMs == currentSampleIntervalMs) return
        currentSampleIntervalMs = requestedMs
        val intervalText = formatCaptureInterval(requestedMs)
        TutorialCaptureController.updateState(applicationContext) { state ->
            state.copy(
                intervalMs = requestedMs,
                lastFrameSummary = "Capture timer set to $intervalText",
            )
        }
        if (TutorialCaptureController.state.value.isActive) {
            startSamplingLoop(performInitialCapture = false)
        }
    }

    private fun handleUpdateSmartConfig(intent: Intent) {
        val updated = readSmartConfigExtras(intent)
        smartConfig = updated
        TutorialCaptureController.updateState(applicationContext) { state ->
            state.copy(
                smartConfig = updated,
                lastFrameSummary = "Smart filters updated",
            )
        }
    }

    private fun handleSnapNow() {
        if (!TutorialCaptureController.state.value.isActive) return
        serviceScope.launch {
            val captured = captureLatestFrame(forceCapture = true, triggerLabel = "Manual Snap Now")
            if (!captured) {
                immediateSnapPending.set(true)
            }
        }
    }

    private fun handleTogglePause() {
        TutorialCaptureSessionHelper.applyPauseToggle(
            appContext = applicationContext,
            frameFilter = frameFilter,
            pipelineSessionState = pipelineSessionState,
            sampleIntervalMs = currentSampleIntervalMs,
            onStatusPersist = ::persistActiveProjectStatus,
            onNotificationUpdate = ::updateNotification,
        )
    }

    private fun autoPauseWithReason(reason: String) {
        TutorialCaptureSessionHelper.applyAutoPause(
            appContext = applicationContext,
            reason = reason,
            onStatusPersist = ::persistActiveProjectStatus,
            onNotificationUpdate = ::updateNotification,
        )
    }

    private fun persistActiveProjectStatus(status: String) {
        if (activeTutorialId <= 0L) return
        val id = activeTutorialId
        serviceScope.launch { tutorialRepository.setProjectStatus(id, status) }
    }

    private suspend fun captureLatestFrame(forceCapture: Boolean, triggerLabel: String): Boolean {
        return processMutex.withLock {
            if (isCleanedUp.get() || activeTutorialId <= 0L) return@withLock false

            val snapshotCopy: Bitmap = synchronized(frameLock) {
                val latest = latestFrameBitmap
                if (latest == null || latest.isRecycled) return@withLock false
                latest.copy(Bitmap.Config.ARGB_8888, false)
            }

            try {
                TutorialCaptureSessionHelper.evaluateAndSaveFrame(
                    appContext = applicationContext,
                    tutorialRepository = tutorialRepository,
                    tutorialId = activeTutorialId,
                    pipelineEngine = pipelineEngine,
                    pipelineSessionState = pipelineSessionState,
                    snapshotCopy = snapshotCopy,
                    cfg = smartConfig,
                    forceCapture = forceCapture,
                    triggerLabel = triggerLabel,
                    onAutoPause = ::autoPauseWithReason,
                    onNotificationUpdate = ::updateNotification,
                )
            } finally {
                if (!snapshotCopy.isRecycled) {
                    snapshotCopy.recycle()
                }
            }
        }
    }

    private fun cleanupAndStop(fromSystemCallback: Boolean) {
        if (!isCleanedUp.compareAndSet(false, true)) return

        samplingJob?.cancel()
        samplingJob = null

        val display = virtualDisplay
        virtualDisplay = null
        val reader = imageReader
        imageReader = null
        val projection = mediaProjection
        mediaProjection = null
        val callback = projectionCallback
        projectionCallback = null
        val thread = imageThread
        imageThread = null
        imageHandler = null

        TutorialCaptureSessionHelper.releaseProjectionAndSurface(
            surfaceLock = surfaceLock,
            virtualDisplay = display,
            imageReader = reader,
            projection = projection,
            callback = callback,
            fromSystemCallback = fromSystemCallback,
            imageThread = thread,
        )

        synchronized(frameLock) {
            latestFrameBitmap?.let { if (!it.isRecycled) it.recycle() }
            latestFrameBitmap = null
        }
        frameFilter.clearSignatures()
        pipelineSessionState.clearSignatures()

        val tutorialIdToReset = activeTutorialId
        if (tutorialIdToReset > 0L) {
            serviceScope.launch {
                tutorialRepository.setProjectStatus(tutorialIdToReset, "DRAFT")
            }
        }

        val summary = if (fromSystemCallback) {
            "Capture ended by system"
        } else {
            "Capture stopped"
        }
        TutorialCaptureController.resetToIdle(applicationContext, summary = summary)
        stopSelfSafely()
    }

    private fun stopSelfSafely() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun updateNotification() {
        if (isCleanedUp.get()) return
        val current = TutorialCaptureController.state.value
        notificationManager.notify(
            NOTIFICATION_ID,
            TutorialCaptureNotifications.buildNotification(
                context = this,
                tutorialTitle = activeTutorialTitle,
                status = current.status,
                capturedCount = current.capturedCount,
                skippedCount = current.totalSkippedCount,
                autoPausedReason = current.autoPausedReason,
            ),
        )
    }

    override fun onDestroy() {
        cleanupAndStop(fromSystemCallback = false)
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        const val CHANNEL_ID = "mobant_tutorial_capture_channel"
        const val NOTIFICATION_ID = 4201

        const val ACTION_START_CAPTURE = "com.example.capture.ACTION_START_CAPTURE"
        const val ACTION_SNAP_NOW = "com.example.capture.ACTION_SNAP_NOW"
        const val ACTION_TOGGLE_PAUSE = "com.example.capture.ACTION_TOGGLE_PAUSE"
        const val ACTION_UPDATE_INTERVAL = "com.example.capture.ACTION_UPDATE_INTERVAL"
        const val ACTION_UPDATE_SMART_CONFIG = "com.example.capture.ACTION_UPDATE_SMART_CONFIG"
        const val ACTION_STOP_CAPTURE = "com.example.capture.ACTION_STOP_CAPTURE"
        const val ACTION_OPEN_TUTORIALS_FROM_NOTIFICATION = "com.example.capture.OPEN_TUTORIALS"

        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_RESULT_DATA = "extra_result_data"
        const val EXTRA_TUTORIAL_ID = "extra_tutorial_id"
        const val EXTRA_TUTORIAL_TITLE = "extra_tutorial_title"
        const val EXTRA_CONSENT_MODE = "extra_consent_mode"
        const val EXTRA_INTERVAL_MS = "extra_interval_ms"
        const val EXTRA_OPEN_TUTORIALS = "extra_open_tutorials"
        const val EXTRA_IGNORE_SYSTEM_BARS = "extra_ignore_system_bars"
        const val EXTRA_DETECT_REVISITS = "extra_detect_revisits"
        const val EXTRA_REQUIRE_SETTLE = "extra_require_settle"
        const val EXTRA_SKIP_BLANK = "extra_skip_blank"
        const val EXTRA_AUTO_SPOTLIGHT = "extra_auto_spotlight"
        const val EXTRA_RECURSIVE_CROP_BORDERS = "extra_recursive_crop_borders"
        const val EXTRA_MAX_SESSION_STEPS = "extra_max_session_steps"
        const val EXTRA_IDLE_AUTO_PAUSE_MS = "extra_idle_auto_pause_ms"
        const val EXTRA_PIPELINE_CONFIG_JSON = "extra_pipeline_config_json"

        const val SAMPLE_INTERVAL_MS = 10_000L
        const val MIN_SAMPLE_INTERVAL_MS = 100L
        const val MAX_SAMPLE_INTERVAL_MS = 60_000L
        private const val INITIAL_SETTLE_DELAY_MS = 1_200L
        private const val FRAME_CACHE_THROTTLE_MS = 400L

        fun putSmartConfigExtras(intent: Intent, config: SmartCaptureConfig) =
            TutorialCaptureIntentHelper.putSmartConfigExtras(intent, config)

        fun readSmartConfigExtras(intent: Intent): SmartCaptureConfig =
            TutorialCaptureIntentHelper.readSmartConfigExtras(intent)

        fun createStartIntent(
            context: Context,
            resultCode: Int,
            resultData: Intent,
            tutorialId: Long,
            tutorialTitle: String,
            consentMode: CaptureConsentMode,
            intervalMs: Long = SAMPLE_INTERVAL_MS,
            smartConfig: SmartCaptureConfig = SmartCaptureConfig(),
        ): Intent = TutorialCaptureIntentHelper.buildStartIntent(
            context = context,
            resultCode = resultCode,
            resultData = resultData,
            tutorialId = tutorialId,
            tutorialTitle = tutorialTitle,
            consentMode = consentMode,
            intervalMs = intervalMs,
            smartConfig = smartConfig,
        )
    }
}
