package com.example.ui.tutorials

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.capture.PerceptualFrameHasher
import com.example.capture.PerceptualSignature
import com.example.capture.formatCaptureInterval
import com.example.core.camera.CameraStreamSettings
import com.example.core.camera.FrameOutputFormat
import com.example.ui.camera.attachTapToFocus
import com.example.ui.camera.readExposureMeta
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

@Composable
fun CameraTutorialCaptureDialog(
    projectTitle: String,
    initialIntervalMs: Long,
    initialSettings: CameraStreamSettings = CameraStreamSettings(),
    onSettingsChange: (CameraStreamSettings) -> Unit = {},
    onSaveFrame: suspend (bitmap: Bitmap, note: String, outputFormat: FrameOutputFormat) -> Boolean,
    onDone: (capturedCount: Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasCameraPermission = granted
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp)
                .testTag("camera_tutorial_capture_dialog"),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.background,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            if (!hasCameraPermission) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Card(
                        modifier = Modifier.widthIn(max = 480.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Videocam,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(36.dp),
                            )
                            Text("Camera Stream Capture", style = MaterialTheme.typography.headlineSmall)
                            Text(
                                text = "Grant camera access to point your tablet at another screen, whiteboard, or hardware setup and capture tutorial steps directly from the live video stream.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Button(
                                    onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                                    modifier = Modifier.testTag("camera_stream_grant_permission_button"),
                                ) {
                                    Text("Enable Camera")
                                }
                                OutlinedButton(
                                    onClick = {
                                        val intent = Intent(
                                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                            Uri.fromParts("package", context.packageName, null),
                                        )
                                        context.startActivity(intent)
                                    },
                                ) {
                                    Text("Settings")
                                }
                                OutlinedButton(onClick = onDismiss) {
                                    Text("Close")
                                }
                            }
                        }
                    }
                }
            } else {
                CameraStreamCaptureContent(
                    projectTitle = projectTitle,
                    initialIntervalMs = initialIntervalMs,
                    initialSettings = initialSettings,
                    onSettingsChange = onSettingsChange,
                    onSaveFrame = onSaveFrame,
                    onDone = onDone,
                    onDismiss = onDismiss,
                )
            }
        }
    }
}

@Composable
private fun CameraStreamCaptureContent(
    projectTitle: String,
    initialIntervalMs: Long,
    initialSettings: CameraStreamSettings,
    onSettingsChange: (CameraStreamSettings) -> Unit,
    onSaveFrame: suspend (bitmap: Bitmap, note: String, outputFormat: FrameOutputFormat) -> Boolean,
    onDone: (capturedCount: Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FIT_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }

    val frameLock = remember { Any() }
    val processMutex = remember { Mutex() }
    val latestFrameRef = remember { arrayOfNulls<Bitmap>(1) }
    val lastCacheTimeRef = remember { LongArray(1) }
    val lastSignatureRef = remember { arrayOfNulls<PerceptualSignature>(1) }
    val snapRequested = remember { AtomicBoolean(false) }

    var streamSettings by remember(initialSettings) { mutableStateOf(initialSettings) }
    var activeCamera by remember { mutableStateOf<Camera?>(null) }
    var useFrontCamera by remember { mutableStateOf(false) }
    var torchEnabled by remember { mutableStateOf(false) }
    var linearZoom by remember { mutableFloatStateOf(0f) }
    var zoomRatio by remember { mutableFloatStateOf(1f) }
    var exposureIndex by remember { mutableIntStateOf(0) }
    var focusRingPoint by remember { mutableStateOf<Pair<Float, Float>?>(null) }

    var autoCaptureEnabled by remember { mutableStateOf(false) }
    var intervalMs by remember { mutableStateOf(initialIntervalMs.coerceIn(500L, 60_000L)) }
    var showTimerPicker by remember { mutableStateOf(false) }
    var showSettingsPanel by remember { mutableStateOf(false) }
    var capturedCount by remember { mutableIntStateOf(0) }
    var skippedCount by remember { mutableIntStateOf(0) }
    var shutterFlash by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf("Tap preview to focus • Snap Frame or enable Auto-Capture") }
    var lastFrameDims by remember { mutableStateOf("") }
    var cameraError by remember { mutableStateOf<String?>(null) }

    val updateSettings: (CameraStreamSettings) -> Unit = { updated ->
        streamSettings = updated
        onSettingsChange(updated)
    }

    suspend fun processLatestFrame(forceCapture: Boolean, triggerLabel: String) {
        processMutex.withLock {
            val copy: Bitmap = synchronized(frameLock) {
                val src = latestFrameRef[0] ?: return@withLock
                if (src.isRecycled) return@withLock
                src.copy(Bitmap.Config.ARGB_8888, false)
            }
            try {
                lastFrameDims = "${copy.width}×${copy.height}"
                val sensitivity = streamSettings.sensitivity
                val signature = PerceptualFrameHasher.computeSignature(copy)
                val diff = PerceptualFrameHasher.compare(
                    previous = lastSignatureRef[0],
                    current = signature,
                    dHashThreshold = sensitivity.dHashThreshold,
                    cellRatioThreshold = sensitivity.cellRatioThreshold,
                    meanLumaThreshold = sensitivity.meanLumaThreshold,
                )
                if (!forceCapture && !diff.hasChanged) {
                    skippedCount++
                    statusText = "Skipped similar frame ($triggerLabel, Δhash=${diff.hammingDistance})"
                    return@withLock
                }
                val fmt = streamSettings.outputFormat
                val note = if (forceCapture) {
                    "Camera snapshot (${copy.width}×${copy.height}, ${fmt.extension.uppercase()})"
                } else {
                    "Auto-captured (${copy.width}×${copy.height}, ${fmt.extension.uppercase()})"
                }
                if (onSaveFrame(copy, note, fmt)) {
                    lastSignatureRef[0] = signature
                    capturedCount++
                    shutterFlash = true
                    statusText = "Saved frame #$capturedCount ($triggerLabel)"
                } else {
                    statusText = "Failed to save frame"
                }
            } finally {
                if (!copy.isRecycled) {
                    copy.recycle()
                }
            }
        }
    }

    LaunchedEffect(previewView) {
        attachTapToFocus(
            previewView = previewView,
            cameraControlProvider = { activeCamera?.cameraControl },
            onFocusTriggered = { x, y -> focusRingPoint = x to y },
        )
    }

    LaunchedEffect(focusRingPoint) {
        if (focusRingPoint != null) {
            delay(900L)
            focusRingPoint = null
        }
    }

    LaunchedEffect(shutterFlash) {
        if (shutterFlash) {
            delay(140L)
            shutterFlash = false
        }
    }

    LaunchedEffect(torchEnabled, activeCamera) {
        runCatching { activeCamera?.cameraControl?.enableTorch(torchEnabled) }
    }

    LaunchedEffect(linearZoom, activeCamera) {
        val cam = activeCamera ?: return@LaunchedEffect
        runCatching {
            cam.cameraControl.setLinearZoom(linearZoom.coerceIn(0f, 1f))
            val zState = cam.cameraInfo.zoomState.value
            if (zState != null) {
                zoomRatio = zState.zoomRatio
            }
        }
    }

    LaunchedEffect(exposureIndex, activeCamera) {
        val cam = activeCamera ?: return@LaunchedEffect
        if (cam.cameraInfo.exposureState.isExposureCompensationSupported) {
            runCatching { cam.cameraControl.setExposureCompensationIndex(exposureIndex) }
        }
    }

    LaunchedEffect(autoCaptureEnabled, intervalMs, streamSettings.sensitivity) {
        if (!autoCaptureEnabled) return@LaunchedEffect
        statusText = "Auto-capture active every ${formatCaptureInterval(intervalMs)} (${streamSettings.sensitivity.label} filter)"
        while (isActive && autoCaptureEnabled) {
            processLatestFrame(forceCapture = false, triggerLabel = "${formatCaptureInterval(intervalMs)} timer")
            delay(intervalMs)
        }
    }

    // Rebind Preview + ImageAnalysis whenever camera lens, resolution preset, or aspect ratio changes.
    DisposableEffect(
        lifecycleOwner,
        useFrontCamera,
        streamSettings.resolution,
        streamSettings.aspectRatio,
    ) {
        val providerFuture = ProcessCameraProvider.getInstance(context)
        val listener = Runnable {
            runCatching {
                val cameraProvider = providerFuture.get()
                val resolutionSelector = streamSettings.resolution.toResolutionSelector(streamSettings.aspectRatio)
                val preview = Preview.Builder()
                    .setResolutionSelector(resolutionSelector)
                    .build()
                    .also { it.surfaceProvider = previewView.surfaceProvider }

                val imageAnalysis = ImageAnalysis.Builder()
                    .setResolutionSelector(resolutionSelector)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()

                imageAnalysis.setAnalyzer(analysisExecutor) { imageProxy ->
                    try {
                        val now = System.currentTimeMillis()
                        val needImmediate = snapRequested.get()
                        val hasCached = synchronized(frameLock) { latestFrameRef[0] != null }
                        if (!hasCached || needImmediate || now - lastCacheTimeRef[0] >= 250L) {
                            val shouldMirror = useFrontCamera && streamSettings.mirrorFrontCamera
                            val rotated = imageProxyToRotatedBitmap(imageProxy, mirrorHorizontal = shouldMirror)
                            if (rotated != null) {
                                lastFrameDims = "${rotated.width}×${rotated.height}"
                                synchronized(frameLock) {
                                    latestFrameRef[0]?.let { old -> if (!old.isRecycled) old.recycle() }
                                    latestFrameRef[0] = rotated
                                    lastCacheTimeRef[0] = now
                                }
                                if (snapRequested.compareAndSet(true, false)) {
                                    scope.launch {
                                        processLatestFrame(forceCapture = true, triggerLabel = "Manual Snap")
                                    }
                                }
                            }
                        }
                    } finally {
                        imageProxy.close()
                    }
                }

                val selector = if (useFrontCamera) {
                    CameraSelector.DEFAULT_FRONT_CAMERA
                } else {
                    CameraSelector.DEFAULT_BACK_CAMERA
                }
                cameraProvider.unbindAll()
                val cam = cameraProvider.bindToLifecycle(
                    lifecycleOwner,
                    selector,
                    preview,
                    imageAnalysis,
                )
                activeCamera = cam
                exposureIndex = cam.cameraInfo.exposureState.exposureCompensationIndex
                linearZoom = cam.cameraInfo.zoomState.value?.linearZoom ?: 0f
                zoomRatio = cam.cameraInfo.zoomState.value?.zoomRatio ?: 1f
                cameraError = null
            }.onFailure { err ->
                cameraError = err.message ?: "Unable to start CameraX preview"
            }
        }
        providerFuture.addListener(listener, ContextCompat.getMainExecutor(context))

        onDispose {
            runCatching {
                if (providerFuture.isDone) {
                    providerFuture.get().unbindAll()
                }
            }
            activeCamera = null
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            autoCaptureEnabled = false
            synchronized(frameLock) {
                latestFrameRef[0]?.let { if (!it.isRecycled) it.recycle() }
                latestFrameRef[0] = null
            }
            lastSignatureRef[0] = null
            analysisExecutor.shutdown()
        }
    }

    val (exposureSupported, exposureRange, exposureStep) = readExposureMeta(activeCamera?.cameraInfo)
    val zoomLabel = String.format(Locale.US, "%.1fx", zoomRatio.coerceAtLeast(1f))

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Camera Video Stream Capture", style = MaterialTheme.typography.titleLarge)
                Text(
                    text = "$projectTitle • ${streamSettings.summaryLabel}" +
                        if (lastFrameDims.isNotBlank()) " ($lastFrameDims)" else "",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(
                    onClick = { onDone(capturedCount) },
                    modifier = Modifier.testTag("camera_stream_done_button"),
                ) {
                    Text(if (capturedCount > 0) "Done ($capturedCount)" else "Close")
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("camera_stream_close_button"),
                ) {
                    Icon(Icons.Filled.Close, contentDescription = "Close camera capture")
                }
            }
        }

        BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxWidth()) {
            val isWide = maxWidth >= 720.dp
            val triggerSnap = {
                scope.launch {
                    val hasCached = synchronized(frameLock) { latestFrameRef[0] != null }
                    if (hasCached) {
                        processLatestFrame(forceCapture = true, triggerLabel = "Manual Snap")
                    } else {
                        snapRequested.set(true)
                    }
                }
                Unit
            }

            if (isWide) {
                Row(
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    CameraStreamPreviewBox(
                        previewView = previewView,
                        autoCaptureEnabled = autoCaptureEnabled,
                        intervalMs = intervalMs,
                        dimsLabel = lastFrameDims,
                        focusRingPoint = focusRingPoint,
                        shutterFlash = shutterFlash,
                        cameraError = cameraError,
                        modifier = Modifier.weight(1.3f).fillMaxHeight(),
                    )
                    CameraStreamControlsColumn(
                        settings = streamSettings,
                        onSettingsChange = updateSettings,
                        useFrontCamera = useFrontCamera,
                        onToggleCamera = {
                            useFrontCamera = !useFrontCamera
                            if (useFrontCamera) torchEnabled = false
                        },
                        torchEnabled = torchEnabled,
                        onToggleTorch = { torchEnabled = !torchEnabled },
                        autoCaptureEnabled = autoCaptureEnabled,
                        onToggleAutoCapture = { autoCaptureEnabled = it },
                        intervalMs = intervalMs,
                        onIntervalChange = { intervalMs = it.coerceIn(500L, 60_000L) },
                        showTimerPicker = showTimerPicker,
                        onToggleTimerPicker = { showTimerPicker = !showTimerPicker },
                        showSettingsPanel = showSettingsPanel,
                        onToggleSettingsPanel = { showSettingsPanel = !showSettingsPanel },
                        linearZoom = linearZoom,
                        zoomRatioLabel = zoomLabel,
                        onLinearZoomChange = { linearZoom = it },
                        exposureSupported = exposureSupported,
                        exposureIndex = exposureIndex,
                        exposureRange = exposureRange,
                        exposureStep = exposureStep,
                        onExposureIndexChange = { exposureIndex = it },
                        capturedCount = capturedCount,
                        skippedCount = skippedCount,
                        statusText = statusText,
                        onSnapNow = triggerSnap,
                        modifier = Modifier.weight(0.9f).fillMaxHeight(),
                    )
                }
            } else {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CameraStreamPreviewBox(
                        previewView = previewView,
                        autoCaptureEnabled = autoCaptureEnabled,
                        intervalMs = intervalMs,
                        dimsLabel = lastFrameDims,
                        focusRingPoint = focusRingPoint,
                        shutterFlash = shutterFlash,
                        cameraError = cameraError,
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    )
                    CameraStreamControlsColumn(
                        settings = streamSettings,
                        onSettingsChange = updateSettings,
                        useFrontCamera = useFrontCamera,
                        onToggleCamera = {
                            useFrontCamera = !useFrontCamera
                            if (useFrontCamera) torchEnabled = false
                        },
                        torchEnabled = torchEnabled,
                        onToggleTorch = { torchEnabled = !torchEnabled },
                        autoCaptureEnabled = autoCaptureEnabled,
                        onToggleAutoCapture = { autoCaptureEnabled = it },
                        intervalMs = intervalMs,
                        onIntervalChange = { intervalMs = it.coerceIn(500L, 60_000L) },
                        showTimerPicker = showTimerPicker,
                        onToggleTimerPicker = { showTimerPicker = !showTimerPicker },
                        showSettingsPanel = showSettingsPanel,
                        onToggleSettingsPanel = { showSettingsPanel = !showSettingsPanel },
                        linearZoom = linearZoom,
                        zoomRatioLabel = zoomLabel,
                        onLinearZoomChange = { linearZoom = it },
                        exposureSupported = exposureSupported,
                        exposureIndex = exposureIndex,
                        exposureRange = exposureRange,
                        exposureStep = exposureStep,
                        onExposureIndexChange = { exposureIndex = it },
                        capturedCount = capturedCount,
                        skippedCount = skippedCount,
                        statusText = statusText,
                        onSnapNow = triggerSnap,
                        modifier = Modifier.fillMaxWidth().height(if (showSettingsPanel || showTimerPicker) 320.dp else 240.dp),
                    )
                }
            }
        }
    }
}

