package com.example.ui.tutorials

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Matrix
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Camera
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.capture.PerceptualFrameHasher
import com.example.capture.PerceptualSignature
import com.example.capture.formatCaptureInterval
import com.example.core.camera.CameraStreamSettings
import com.example.core.camera.FrameOutputFormat
import com.example.ui.camera.CameraStreamSettingsPanel
import com.example.ui.camera.CameraZoomAndExposurePanel
import com.example.ui.camera.attachTapToFocus
import com.example.ui.camera.readExposureMeta
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt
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

@Composable
private fun CameraStreamPreviewBox(
    previewView: PreviewView,
    autoCaptureEnabled: Boolean,
    intervalMs: Long,
    dimsLabel: String,
    focusRingPoint: Pair<Float, Float>?,
    shutterFlash: Boolean,
    cameraError: String?,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    Surface(
        modifier = modifier.clip(RoundedCornerShape(20.dp)),
        shape = RoundedCornerShape(20.dp),
        color = Color.Black,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            AndroidView(
                factory = { previewView },
                modifier = Modifier.fillMaxSize(),
            )
            Surface(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(12.dp),
                shape = RoundedCornerShape(999.dp),
                color = Color.Black.copy(alpha = 0.65f),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(
                                if (autoCaptureEnabled) MaterialTheme.colorScheme.primary
                                else Color.LightGray,
                            ),
                    )
                    Text(
                        text = buildString {
                            if (autoCaptureEnabled) {
                                append("AUTO ${formatCaptureInterval(intervalMs)}")
                            } else {
                                append("STREAM LIVE")
                            }
                            if (dimsLabel.isNotBlank()) {
                                append(" • $dimsLabel")
                            }
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White,
                    )
                }
            }
            focusRingPoint?.let { (fx, fy) ->
                val ringPx = with(density) { 56.dp.toPx() }
                Box(
                    modifier = Modifier
                        .offset {
                            IntOffset(
                                x = (fx - ringPx / 2f).roundToInt(),
                                y = (fy - ringPx / 2f).roundToInt(),
                            )
                        }
                        .size(56.dp)
                        .border(2.dp, MaterialTheme.colorScheme.secondary, CircleShape),
                )
            }
            cameraError?.let { err ->
                Surface(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(16.dp),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                ) {
                    Text(
                        text = err,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }
            AnimatedVisibility(visible = shutterFlash, enter = fadeIn(), exit = fadeOut()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.White.copy(alpha = 0.45f)),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CameraStreamControlsColumn(
    settings: CameraStreamSettings,
    onSettingsChange: (CameraStreamSettings) -> Unit,
    useFrontCamera: Boolean,
    onToggleCamera: () -> Unit,
    torchEnabled: Boolean,
    onToggleTorch: () -> Unit,
    autoCaptureEnabled: Boolean,
    onToggleAutoCapture: (Boolean) -> Unit,
    intervalMs: Long,
    onIntervalChange: (Long) -> Unit,
    showTimerPicker: Boolean,
    onToggleTimerPicker: () -> Unit,
    showSettingsPanel: Boolean,
    onToggleSettingsPanel: () -> Unit,
    linearZoom: Float,
    zoomRatioLabel: String,
    onLinearZoomChange: (Float) -> Unit,
    exposureSupported: Boolean,
    exposureIndex: Int,
    exposureRange: ClosedFloatingPointRange<Float>?,
    exposureStep: Float,
    onExposureIndexChange: (Int) -> Unit,
    capturedCount: Int,
    skippedCount: Int,
    statusText: String,
    onSnapNow: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Auto-Capture Steps", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "${settings.sensitivity.label} duplicate filter",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = autoCaptureEnabled,
                    onCheckedChange = onToggleAutoCapture,
                    modifier = Modifier.testTag("camera_stream_auto_switch"),
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                FilterChip(
                    selected = showSettingsPanel,
                    onClick = onToggleSettingsPanel,
                    label = { Text("Settings (${settings.resolution.shortLabel})") },
                    leadingIcon = { Icon(Icons.Filled.Tune, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    modifier = Modifier.testTag("camera_stream_settings_chip"),
                )
                FilterChip(
                    selected = showTimerPicker,
                    onClick = onToggleTimerPicker,
                    label = { Text("Every ${formatCaptureInterval(intervalMs)}") },
                    leadingIcon = { Icon(Icons.Filled.Timer, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    modifier = Modifier.testTag("camera_stream_timer_chip"),
                )
                FilledTonalButton(
                    onClick = onToggleCamera,
                    modifier = Modifier.testTag("camera_stream_flip_button"),
                ) {
                    Icon(Icons.Filled.Cameraswitch, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (useFrontCamera) "Front" else "Rear")
                }
                FilledTonalButton(
                    onClick = onToggleTorch,
                    enabled = !useFrontCamera,
                    modifier = Modifier.testTag("camera_stream_torch_button"),
                ) {
                    Icon(
                        if (torchEnabled) Icons.Filled.FlashOn else Icons.Filled.FlashOff,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(if (torchEnabled) "Flash On" else "Flash")
                }
            }

            AnimatedVisibility(visible = showSettingsPanel) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    CameraStreamSettingsPanel(
                        settings = settings,
                        onSettingsChange = onSettingsChange,
                    )
                    CameraZoomAndExposurePanel(
                        linearZoom = linearZoom,
                        zoomRatioLabel = zoomRatioLabel,
                        onLinearZoomChange = onLinearZoomChange,
                        exposureSupported = exposureSupported,
                        exposureIndex = exposureIndex,
                        exposureRange = exposureRange,
                        exposureStep = exposureStep,
                        onExposureIndexChange = onExposureIndexChange,
                    )
                }
            }

            AnimatedVisibility(visible = showTimerPicker) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    CaptureIntervalPicker(
                        intervalMs = intervalMs,
                        onIntervalChange = onIntervalChange,
                        modifier = Modifier.padding(10.dp),
                    )
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                ) {
                    Text(
                        text = "Captured: $capturedCount",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                ) {
                    Text(
                        text = "Skipped: $skippedCount",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }

            Text(
                text = statusText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = onSnapNow,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("camera_stream_snap_button"),
                ) {
                    Icon(Icons.Filled.Camera, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Snap Frame")
                }
                OutlinedButton(
                    onClick = { onToggleAutoCapture(!autoCaptureEnabled) },
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("camera_stream_pause_button"),
                ) {
                    Icon(
                        if (autoCaptureEnabled) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(if (autoCaptureEnabled) "Pause" else "Auto")
                }
            }
        }
    }
}

private fun imageProxyToRotatedBitmap(
    imageProxy: ImageProxy,
    mirrorHorizontal: Boolean,
): Bitmap? {
    val raw = runCatching { imageProxy.toBitmap() }.getOrNull() ?: return null
    val rotation = imageProxy.imageInfo.rotationDegrees
    if (rotation == 0 && !mirrorHorizontal) return raw
    val matrix = Matrix().apply {
        if (rotation != 0) postRotate(rotation.toFloat())
        if (mirrorHorizontal) postScale(-1f, 1f)
    }
    return try {
        val transformed = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
        if (transformed !== raw) raw.recycle()
        transformed
    } catch (_: Throwable) {
        raw
    }
}
