package com.example.capture

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.IntentCompat
import com.example.MainActivity
import com.example.R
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
    private var lastAcceptedSignature: PerceptualSignature? = null
    private var lastRawSignature: PerceptualSignature? = null
    private var lastAcceptedEpochMs: Long = 0L
    private var hasCapturedAnyInSession: Boolean = false
    private val recentSignatures = RollingSignatureWindow(PerceptualFrameHasher.DEFAULT_REVISIT_WINDOW)

    private val immediateSnapPending = AtomicBoolean(false)
    private val isCleanedUp = AtomicBoolean(false)

    override fun onCreate() {
        super.onCreate()
        tutorialRepository = com.example.core.di.AppContainer.get(applicationContext).tutorialRepository
        notificationManager = getSystemService(NotificationManager::class.java)
        ensureNotificationChannel()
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
        startForegroundCompat(buildNotification(LiveCaptureStatus.CAPTURING, 0, 0))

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
        val (initWidth, initHeight, densityDpi) = resolveInitialCaptureMetrics()
        currentWidth = initWidth
        currentHeight = initHeight
        currentDensityDpi = densityDpi
        lastAcceptedSignature = null
        lastRawSignature = null
        lastAcceptedEpochMs = System.currentTimeMillis()
        hasCapturedAnyInSession = false
        recentSignatures.clear()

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
            val intervalText = formatCaptureInterval(currentSampleIntervalMs)
            LiveCaptureState(
                status = LiveCaptureStatus.CAPTURING,
                tutorialId = activeTutorialId,
                tutorialTitle = activeTutorialTitle,
                consentMode = activeConsentMode,
                intervalMs = currentSampleIntervalMs,
                smartConfig = smartConfig,
                capturedCount = 0,
                skippedDuplicateCount = 0,
                skippedRevisitCount = 0,
                skippedBlankCount = 0,
                skippedUnstableCount = 0,
                captureWidth = initWidth,
                captureHeight = initHeight,
                isContentVisible = true,
                lastFrameSummary = "Capturing every $intervalText with smart duplicate filtering",
                lastSampleEpochMs = System.currentTimeMillis(),
                autoPausedReason = null,
            )
        }
        serviceScope.launch {
            tutorialRepository.setProjectStatus(activeTutorialId, "CAPTURING")
        }
        updateNotification()
        startSamplingLoop()
    }

    private fun createImageReader(width: Int, height: Int): ImageReader {
        val safeW = width.coerceAtLeast(1)
        val safeH = height.coerceAtLeast(1)
        return ImageReader.newInstance(safeW, safeH, PixelFormat.RGBA_8888, 2).apply {
            setOnImageAvailableListener(
                { reader ->
                    val image = runCatching { reader.acquireLatestImage() }.getOrNull() ?: return@setOnImageAvailableListener
                    image.use { img ->
                        val now = System.currentTimeMillis()
                        val needImmediate = immediateSnapPending.get()
                        val hasCached = synchronized(frameLock) { latestFrameBitmap != null }
                        val cacheThrottleMs = (currentSampleIntervalMs / 2L).coerceIn(50L, FRAME_CACHE_THROTTLE_MS)
                        if (!hasCached || needImmediate || now - lastFrameCopyTimeMs >= cacheThrottleMs) {
                            val bitmap = imageToBitmap(img) ?: return@use
                            synchronized(frameLock) {
                                latestFrameBitmap?.let { old ->
                                    if (!old.isRecycled) old.recycle()
                                }
                                latestFrameBitmap = bitmap
                                lastFrameCopyTimeMs = now
                            }
                            if (immediateSnapPending.compareAndSet(true, false)) {
                                serviceScope.launch {
                                    captureLatestFrame(forceCapture = true, triggerLabel = "Manual Snap Now")
                                }
                            }
                        }
                    }
                },
                imageHandler,
            )
        }
    }

    private fun handleContentResize(newWidth: Int, newHeight: Int) {
        if (newWidth <= 0 || newHeight <= 0) return
        if (newWidth == currentWidth && newHeight == currentHeight) return
        if (isCleanedUp.get()) return

        synchronized(surfaceLock) {
            val display = virtualDisplay ?: return
            val oldReader = imageReader
            val newReader = createImageReader(newWidth, newHeight)
            imageReader = newReader
            display.resize(newWidth, newHeight, currentDensityDpi)
            display.surface = newReader.surface
            oldReader?.setOnImageAvailableListener(null, null)
            oldReader?.close()

            currentWidth = newWidth
            currentHeight = newHeight
        }

        TutorialCaptureController.updateState(applicationContext) { state ->
            state.copy(
                captureWidth = newWidth,
                captureHeight = newHeight,
                lastFrameSummary = "Viewport resized to ${newWidth}x${newHeight}",
            )
        }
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
        val current = TutorialCaptureController.state.value
        if (!current.isActive) return
        val nextStatus = if (current.status == LiveCaptureStatus.CAPTURING) {
            LiveCaptureStatus.PAUSED
        } else {
            LiveCaptureStatus.CAPTURING
        }
        if (nextStatus == LiveCaptureStatus.CAPTURING) {
            lastAcceptedEpochMs = System.currentTimeMillis()
        }
        TutorialCaptureController.updateState(applicationContext) { state ->
            state.copy(
                status = nextStatus,
                autoPausedReason = if (nextStatus == LiveCaptureStatus.CAPTURING) null else state.autoPausedReason,
                lastFrameSummary = if (nextStatus == LiveCaptureStatus.PAUSED) {
                    "Capture paused"
                } else {
                    "Capture resumed (${formatCaptureInterval(currentSampleIntervalMs)} sampling)"
                },
            )
        }
        serviceScope.launch {
            if (activeTutorialId > 0L) {
                tutorialRepository.setProjectStatus(
                    activeTutorialId,
                    if (nextStatus == LiveCaptureStatus.PAUSED) "PAUSED" else "CAPTURING",
                )
            }
        }
        updateNotification()
    }

    private fun autoPauseWithReason(reason: String) {
        TutorialCaptureController.updateState(applicationContext) { state ->
            state.copy(
                status = LiveCaptureStatus.PAUSED,
                autoPausedReason = reason,
                lastFrameSummary = reason,
                lastSampleEpochMs = System.currentTimeMillis(),
            )
        }
        serviceScope.launch {
            if (activeTutorialId > 0L) {
                tutorialRepository.setProjectStatus(activeTutorialId, "PAUSED")
            }
        }
        updateNotification()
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
                val cfg = smartConfig
                val nowMs = System.currentTimeMillis()
                val signature = PerceptualFrameHasher.computeSignature(
                    bitmap = snapshotCopy,
                    ignoreSystemBars = cfg.ignoreSystemBars,
                )
                val previousRaw = lastRawSignature
                lastRawSignature = signature

                if (!forceCapture) {
                    // 1. Blank / solid loading frame check
                    if (cfg.skipBlankFrames && PerceptualFrameHasher.isBlankOrSolidFrame(signature)) {
                        TutorialCaptureController.updateState(applicationContext) { state ->
                            state.copy(
                                skippedBlankCount = state.skippedBlankCount + 1,
                                lastFrameSummary = "Skipped blank/loading frame ($triggerLabel)",
                                lastSampleEpochMs = nowMs,
                            )
                        }
                        checkIdleAutoPause(cfg, nowMs)
                        updateNotification()
                        return@withLock true
                    }

                    // 2. Immediate duplicate vs previous accepted frame
                    val comparison = PerceptualFrameHasher.compare(lastAcceptedSignature, signature)
                    if (!comparison.hasChanged) {
                        TutorialCaptureController.updateState(applicationContext) { state ->
                            state.copy(
                                skippedDuplicateCount = state.skippedDuplicateCount + 1,
                                lastFrameSummary = "Skipped duplicate frame ($triggerLabel, Δhash=${comparison.hammingDistance})",
                                lastSampleEpochMs = nowMs,
                            )
                        }
                        checkIdleAutoPause(cfg, nowMs)
                        updateNotification()
                        return@withLock true
                    }

                    // 3. Rolling A -> B -> A revisit detection
                    if (cfg.detectRevisits) {
                        val revisit = recentSignatures.findMatch(signature)
                        if (revisit != null) {
                            TutorialCaptureController.updateState(applicationContext) { state ->
                                state.copy(
                                    skippedRevisitCount = state.skippedRevisitCount + 1,
                                    lastFrameSummary = "Skipped revisited screen (Δhash=${revisit.comparison.hammingDistance})",
                                    lastSampleEpochMs = nowMs,
                                )
                            }
                            checkIdleAutoPause(cfg, nowMs)
                            updateNotification()
                            return@withLock true
                        }
                    }

                    // 4. Settle filter: after the first frame, wait for a stable consecutive sample
                    if (cfg.requireSettleFrame && hasCapturedAnyInSession &&
                        !PerceptualFrameHasher.isStableTransition(previousRaw, signature)
                    ) {
                        TutorialCaptureController.updateState(applicationContext) { state ->
                            state.copy(
                                skippedUnstableCount = state.skippedUnstableCount + 1,
                                lastFrameSummary = "Waiting for screen to settle ($triggerLabel)",
                                lastSampleEpochMs = nowMs,
                            )
                        }
                        checkIdleAutoPause(cfg, nowMs)
                        updateNotification()
                        return@withLock true
                    }
                }

                val autoRegion = if (cfg.autoSpotlightDiff && lastAcceptedSignature != null) {
                    PerceptualFrameHasher.computeChangedRegion(lastAcceptedSignature, signature)
                } else {
                    null
                }

                val note = if (forceCapture) {
                    "Manual Snap Now (${snapshotCopy.width}x${snapshotCopy.height})"
                } else {
                    "Auto-captured screen state (${snapshotCopy.width}x${snapshotCopy.height})"
                }
                val savedStep = tutorialRepository.addCapturedFrameStep(
                    tutorialId = activeTutorialId,
                    bitmap = snapshotCopy,
                    captureNote = note,
                    focusX = autoRegion?.x,
                    focusY = autoRegion?.y,
                    focusWidth = autoRegion?.width,
                    focusHeight = autoRegion?.height,
                )

                if (savedStep != null) {
                    lastAcceptedSignature = signature
                    recentSignatures.record(signature)
                    lastAcceptedEpochMs = nowMs
                    hasCapturedAnyInSession = true
                    var newCapturedCount = 0
                    TutorialCaptureController.updateState(applicationContext) { state ->
                        newCapturedCount = state.capturedCount + 1
                        val focusTag = if (autoRegion != null) " • spotlight" else ""
                        state.copy(
                            capturedCount = newCapturedCount,
                            lastCapturedStepId = savedStep.id,
                            lastFrameSummary = "Saved ${savedStep.stepTitle} ($triggerLabel$focusTag)",
                            lastSampleEpochMs = nowMs,
                        )
                    }
                    if (!forceCapture && cfg.maxSessionSteps > 0 && newCapturedCount >= cfg.maxSessionSteps) {
                        autoPauseWithReason("Auto-paused at ${cfg.maxSessionSteps}-step session cap")
                    } else {
                        updateNotification()
                    }
                    return@withLock true
                }
                false
            } finally {
                if (!snapshotCopy.isRecycled) {
                    snapshotCopy.recycle()
                }
            }
        }
    }

    private fun checkIdleAutoPause(cfg: SmartCaptureConfig, nowMs: Long) {
        if (cfg.idleAutoPauseMs <= 0L) return
        if (nowMs - lastAcceptedEpochMs >= cfg.idleAutoPauseMs) {
            val mins = (cfg.idleAutoPauseMs / 60_000L).coerceAtLeast(1L)
            autoPauseWithReason("Auto-paused after ${mins}m with no new screens")
        }
    }

    private fun imageToBitmap(image: Image): Bitmap? {
        val planes = image.planes
        if (planes.isEmpty()) return null
        val plane = planes[0]
        val buffer = plane.buffer ?: return null
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        if (pixelStride <= 0) return null

        val rowPadding = rowStride - pixelStride * image.width
        val paddedWidth = image.width + rowPadding / pixelStride
        val fullBitmap = Bitmap.createBitmap(paddedWidth, image.height, Bitmap.Config.ARGB_8888)
        fullBitmap.copyPixelsFromBuffer(buffer)

        return if (paddedWidth == image.width) {
            fullBitmap
        } else {
            val cropped = Bitmap.createBitmap(fullBitmap, 0, 0, image.width, image.height)
            fullBitmap.recycle()
            cropped
        }
    }

    private fun resolveInitialCaptureMetrics(): Triple<Int, Int, Int> {
        val densityDpi = resources.configuration.densityDpi.coerceAtLeast(160)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val windowManager = getSystemService(WindowManager::class.java)
            val bounds = windowManager.maximumWindowMetrics.bounds
            Triple(bounds.width().coerceAtLeast(1), bounds.height().coerceAtLeast(1), densityDpi)
        } else {
            val metrics = resources.displayMetrics
            Triple(metrics.widthPixels.coerceAtLeast(1), metrics.heightPixels.coerceAtLeast(1), densityDpi)
        }
    }

    private fun cleanupAndStop(fromSystemCallback: Boolean) {
        if (!isCleanedUp.compareAndSet(false, true)) return

        samplingJob?.cancel()
        samplingJob = null

        synchronized(surfaceLock) {
            virtualDisplay?.release()
            virtualDisplay = null

            imageReader?.setOnImageAvailableListener(null, null)
            imageReader?.close()
            imageReader = null
        }

        val projection = mediaProjection
        mediaProjection = null
        val callback = projectionCallback
        projectionCallback = null
        if (projection != null) {
            if (callback != null) {
                runCatching { projection.unregisterCallback(callback) }
            }
            if (!fromSystemCallback) {
                runCatching { projection.stop() }
            }
        }

        imageThread?.quitSafely()
        imageThread = null
        imageHandler = null

        synchronized(frameLock) {
            latestFrameBitmap?.let { if (!it.isRecycled) it.recycle() }
            latestFrameBitmap = null
        }
        lastAcceptedSignature = null
        lastRawSignature = null
        recentSignatures.clear()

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

    private fun startForegroundCompat(notification: Notification) {
        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgsType)
    }

    private fun updateNotification() {
        if (isCleanedUp.get()) return
        val current = TutorialCaptureController.state.value
        notificationManager.notify(
            NOTIFICATION_ID,
            buildNotification(
                status = current.status,
                capturedCount = current.capturedCount,
                skippedCount = current.totalSkippedCount,
            ),
        )
    }

    private fun buildNotification(
        status: LiveCaptureStatus,
        capturedCount: Int,
        skippedCount: Int,
    ): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            action = ACTION_OPEN_TUTORIALS_FROM_NOTIFICATION
            putExtra(EXTRA_OPEN_TUTORIALS, true)
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPendingIntent = PendingIntent.getActivity(
            this,
            REQ_OPEN_APP,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val snapIntent = PendingIntent.getService(
            this,
            REQ_SNAP_NOW,
            Intent(this, TutorialCaptureService::class.java).apply { action = ACTION_SNAP_NOW },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val pauseResumeIntent = PendingIntent.getService(
            this,
            REQ_PAUSE_RESUME,
            Intent(this, TutorialCaptureService::class.java).apply { action = ACTION_TOGGLE_PAUSE },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stopIntent = PendingIntent.getService(
            this,
            REQ_STOP,
            Intent(this, TutorialCaptureService::class.java).apply { action = ACTION_STOP_CAPTURE },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val title = if (status == LiveCaptureStatus.PAUSED) {
            "Paused: $activeTutorialTitle"
        } else {
            "Capturing: $activeTutorialTitle"
        }
        val contentText = TutorialCaptureController.state.value.autoPausedReason
            ?: "$capturedCount step(s) saved • $skippedCount skipped"
        val pauseResumeLabel = if (status == LiveCaptureStatus.PAUSED) {
            getString(R.string.capture_action_resume)
        } else {
            getString(R.string.capture_action_pause)
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_qs_tutorial_capture)
            .setContentTitle(title)
            .setContentText(contentText)
            .setContentIntent(contentPendingIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(0, getString(R.string.capture_action_snap_now), snapIntent)
            .addAction(0, pauseResumeLabel, pauseResumeIntent)
            .addAction(0, getString(R.string.capture_action_stop), stopIntent)
            .build()
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.capture_notification_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = getString(R.string.capture_notification_channel_desc)
                setShowBadge(false)
            }
            notificationManager.createNotificationChannel(channel)
        }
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
        const val EXTRA_MAX_SESSION_STEPS = "extra_max_session_steps"
        const val EXTRA_IDLE_AUTO_PAUSE_MS = "extra_idle_auto_pause_ms"

        const val SAMPLE_INTERVAL_MS = 10_000L
        const val MIN_SAMPLE_INTERVAL_MS = 100L
        const val MAX_SAMPLE_INTERVAL_MS = 60_000L
        private const val INITIAL_SETTLE_DELAY_MS = 1_200L
        private const val FRAME_CACHE_THROTTLE_MS = 400L

        private const val REQ_OPEN_APP = 100
        private const val REQ_SNAP_NOW = 101
        private const val REQ_PAUSE_RESUME = 102
        private const val REQ_STOP = 103

        fun putSmartConfigExtras(intent: Intent, config: SmartCaptureConfig) {
            intent.putExtra(EXTRA_IGNORE_SYSTEM_BARS, config.ignoreSystemBars)
            intent.putExtra(EXTRA_DETECT_REVISITS, config.detectRevisits)
            intent.putExtra(EXTRA_REQUIRE_SETTLE, config.requireSettleFrame)
            intent.putExtra(EXTRA_SKIP_BLANK, config.skipBlankFrames)
            intent.putExtra(EXTRA_AUTO_SPOTLIGHT, config.autoSpotlightDiff)
            intent.putExtra(EXTRA_MAX_SESSION_STEPS, config.maxSessionSteps)
            intent.putExtra(EXTRA_IDLE_AUTO_PAUSE_MS, config.idleAutoPauseMs)
        }

        fun readSmartConfigExtras(intent: Intent): SmartCaptureConfig = SmartCaptureConfig(
            ignoreSystemBars = intent.getBooleanExtra(EXTRA_IGNORE_SYSTEM_BARS, true),
            detectRevisits = intent.getBooleanExtra(EXTRA_DETECT_REVISITS, true),
            requireSettleFrame = intent.getBooleanExtra(EXTRA_REQUIRE_SETTLE, true),
            skipBlankFrames = intent.getBooleanExtra(EXTRA_SKIP_BLANK, true),
            autoSpotlightDiff = intent.getBooleanExtra(EXTRA_AUTO_SPOTLIGHT, false),
            maxSessionSteps = intent.getIntExtra(EXTRA_MAX_SESSION_STEPS, SmartCaptureConfig.DEFAULT_MAX_SESSION_STEPS),
            idleAutoPauseMs = intent.getLongExtra(EXTRA_IDLE_AUTO_PAUSE_MS, SmartCaptureConfig.DEFAULT_IDLE_AUTO_PAUSE_MS),
        )

        fun createStartIntent(
            context: Context,
            resultCode: Int,
            resultData: Intent,
            tutorialId: Long,
            tutorialTitle: String,
            consentMode: CaptureConsentMode,
            intervalMs: Long = SAMPLE_INTERVAL_MS,
            smartConfig: SmartCaptureConfig = SmartCaptureConfig(),
        ): Intent {
            return Intent(context, TutorialCaptureService::class.java).apply {
                action = ACTION_START_CAPTURE
                putExtra(EXTRA_RESULT_CODE, resultCode)
                putExtra(EXTRA_RESULT_DATA, resultData)
                putExtra(EXTRA_TUTORIAL_ID, tutorialId)
                putExtra(EXTRA_TUTORIAL_TITLE, tutorialTitle)
                putExtra(EXTRA_CONSENT_MODE, consentMode.name)
                putExtra(EXTRA_INTERVAL_MS, intervalMs.coerceIn(MIN_SAMPLE_INTERVAL_MS, MAX_SAMPLE_INTERVAL_MS))
                putSmartConfigExtras(this, smartConfig)
            }
        }
    }
}
