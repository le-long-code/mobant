package com.example.ui.camera

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Recording
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.video.AudioConfig
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.viewmodel.MobantUiState
import com.example.ui.viewmodel.MobantViewModel
import java.util.Locale
import java.util.concurrent.Executors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class CameraCaptureMode(val label: String) {
    PHOTO("Photo"),
    VIDEO("Video"),
    QR_SCAN("QR Scan"),
}

@Composable
fun CameraMiniAppScreen(
    uiState: MobantUiState,
    viewModel: MobantViewModel,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    var hasAudioPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasCameraPermission = granted
    }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasAudioPermission = granted
    }

    if (!hasCameraPermission) {
        CameraPermissionEmptyState(
            onRequestPermission = { cameraPermissionLauncher.launch(Manifest.permission.CAMERA) },
            onOpenSettings = {
                val intent = Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", context.packageName, null),
                )
                context.startActivity(intent)
            },
            modifier = modifier,
        )
        return
    }

    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val selectedVideoQuality by viewModel.videoQualityPreference.collectAsStateWithLifecycle()

    var captureMode by rememberSaveable { mutableStateOf(CameraCaptureMode.PHOTO) }
    var useFrontCamera by rememberSaveable { mutableStateOf(false) }
    var torchEnabled by rememberSaveable { mutableStateOf(false) }
    var recordAudio by rememberSaveable { mutableStateOf(false) }
    var isRecording by remember { mutableStateOf(false) }
    var recordingSeconds by remember { mutableStateOf(0) }
    var activeRecording by remember { mutableStateOf<Recording?>(null) }
    var shutterFlash by remember { mutableStateOf(false) }
    var folderMenuExpanded by remember { mutableStateOf(false) }
    var showCameraSettings by remember { mutableStateOf(false) }
    var linearZoom by remember { mutableFloatStateOf(0f) }
    var zoomRatio by remember { mutableFloatStateOf(1f) }
    var exposureIndex by remember { mutableIntStateOf(0) }

    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    val cameraController = remember {
        LifecycleCameraController(context).apply {
            setEnabledUseCases(CameraController.IMAGE_CAPTURE)
        }
    }

    LaunchedEffect(selectedVideoQuality) {
        cameraController.videoCaptureQualitySelector = selectedVideoQuality.toQualitySelector()
    }

    LaunchedEffect(useFrontCamera) {
        cameraController.cameraSelector = if (useFrontCamera) {
            CameraSelector.DEFAULT_FRONT_CAMERA
        } else {
            CameraSelector.DEFAULT_BACK_CAMERA
        }
        if (useFrontCamera) torchEnabled = false
    }

    LaunchedEffect(torchEnabled) {
        cameraController.enableTorch(torchEnabled)
    }

    LaunchedEffect(linearZoom) {
        runCatching {
            cameraController.setLinearZoom(linearZoom.coerceIn(0f, 1f))
            zoomRatio = cameraController.zoomState.value?.zoomRatio ?: (1f + linearZoom * 3f)
        }
    }

    LaunchedEffect(exposureIndex) {
        val info = cameraController.cameraInfo
        if (info?.exposureState?.isExposureCompensationSupported == true) {
            runCatching { cameraController.cameraControl?.setExposureCompensationIndex(exposureIndex) }
        }
    }

    LaunchedEffect(captureMode) {
        if (isRecording) {
            activeRecording?.stop()
            activeRecording = null
            isRecording = false
        }
        when (captureMode) {
            CameraCaptureMode.PHOTO -> {
                cameraController.clearImageAnalysisAnalyzer()
                cameraController.setEnabledUseCases(CameraController.IMAGE_CAPTURE)
            }
            CameraCaptureMode.VIDEO -> {
                cameraController.clearImageAnalysisAnalyzer()
                cameraController.setEnabledUseCases(CameraController.VIDEO_CAPTURE)
            }
            CameraCaptureMode.QR_SCAN -> {
                cameraController.setEnabledUseCases(CameraController.IMAGE_ANALYSIS)
                cameraController.setImageAnalysisAnalyzer(
                    analysisExecutor,
                    QrCodeAnalyzer { decoded ->
                        ContextCompat.getMainExecutor(context).execute {
                            viewModel.onQrDecoded(decoded)
                        }
                    },
                )
            }
        }
    }

    LaunchedEffect(isRecording) {
        if (isRecording) {
            recordingSeconds = 0
            while (isRecording) {
                delay(1_000L)
                recordingSeconds++
            }
        } else {
            recordingSeconds = 0
        }
    }

    LaunchedEffect(shutterFlash) {
        if (shutterFlash) {
            delay(140L)
            shutterFlash = false
        }
    }

    DisposableEffect(lifecycleOwner) {
        cameraController.bindToLifecycle(lifecycleOwner)
        onDispose {
            activeRecording?.stop()
            cameraController.clearImageAnalysisAnalyzer()
            cameraController.unbind()
            analysisExecutor.shutdown()
        }
    }

    val takePhotoAction: () -> Unit = {
        scope.launch {
            val (file, folderName) = viewModel.allocatePhotoFile()
            shutterFlash = true
            val outputOptions = ImageCapture.OutputFileOptions.Builder(file).build()
            cameraController.takePicture(
                outputOptions,
                ContextCompat.getMainExecutor(context),
                object : ImageCapture.OnImageSavedCallback {
                    override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                        viewModel.onPhotoSaved(file, folderName)
                    }

                    override fun onError(exception: ImageCaptureException) {
                        file.delete()
                    }
                },
            )
        }
    }

    val toggleRecordingAction: () -> Unit = {
        if (isRecording) {
            activeRecording?.stop()
            activeRecording = null
        } else {
            scope.launch {
                val (file, folderName) = viewModel.allocateVideoFile()
                val enableAudio = recordAudio && hasAudioPermission
                val outputOptions = FileOutputOptions.Builder(file).build()
                val audioConfig = AudioConfig.create(enableAudio)
                activeRecording = cameraController.startRecording(
                    outputOptions,
                    audioConfig,
                    ContextCompat.getMainExecutor(context),
                ) { event ->
                    when (event) {
                        is VideoRecordEvent.Start -> isRecording = true
                        is VideoRecordEvent.Finalize -> {
                            isRecording = false
                            activeRecording = null
                            if (!event.hasError()) {
                                viewModel.onVideoSaved(file, folderName, enableAudio)
                            } else {
                                file.delete()
                            }
                        }
                    }
                }
            }
        }
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val isWideTablet = maxWidth >= 840.dp

        if (isWideTablet) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                CameraPreviewStage(
                    cameraController = cameraController,
                    captureMode = captureMode,
                    isRecording = isRecording,
                    recordingSeconds = recordingSeconds,
                    shutterFlash = shutterFlash,
                    latestQr = uiState.latestQrDetection?.rawValue,
                    modifier = Modifier
                        .weight(1.35f)
                        .fillMaxHeight(),
                )

                CameraTabletControlRail(
                    uiState = uiState,
                    captureMode = captureMode,
                    onModeChange = { captureMode = it },
                    selectedVideoQuality = selectedVideoQuality,
                    onVideoQualityChange = viewModel::setVideoQuality,
                    showCameraSettings = showCameraSettings,
                    onToggleCameraSettings = { showCameraSettings = !showCameraSettings },
                    linearZoom = linearZoom,
                    zoomRatioLabel = String.format(Locale.US, "%.1fx", zoomRatio.coerceAtLeast(1f)),
                    onLinearZoomChange = { linearZoom = it },
                    cameraController = cameraController,
                    exposureIndex = exposureIndex,
                    onExposureIndexChange = { exposureIndex = it },
                    useFrontCamera = useFrontCamera,
                    onFlipCamera = { useFrontCamera = !useFrontCamera },
                    torchEnabled = torchEnabled,
                    onToggleTorch = { torchEnabled = !torchEnabled },
                    recordAudio = recordAudio,
                    hasAudioPermission = hasAudioPermission,
                    onToggleAudio = {
                        if (!recordAudio && !hasAudioPermission) {
                            audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }
                        recordAudio = !recordAudio
                    },
                    isRecording = isRecording,
                    onPrimaryAction = {
                        when (captureMode) {
                            CameraCaptureMode.PHOTO -> takePhotoAction()
                            CameraCaptureMode.VIDEO -> toggleRecordingAction()
                            CameraCaptureMode.QR_SCAN -> viewModel.saveLatestQrToWorkspace(openAfterSave = false)
                        }
                    },
                    folderMenuExpanded = folderMenuExpanded,
                    onFolderMenuChange = { folderMenuExpanded = it },
                    onSelectTargetFolder = { viewModel.setCameraTargetFolder(it) },
                    onOpenLastInFiles = {
                        uiState.lastCapturedArtifact?.let { viewModel.handoffOpenArtifactInFiles(it, "Camera") }
                    },
                    onEditLastImage = {
                        uiState.lastCapturedArtifact?.let { viewModel.handoffEditWorkspaceImage(it, "Camera") }
                    },
                    onCopyQr = { raw -> clipboard.setText(AnnotatedString(raw)) },
                    onSaveQr = { open -> viewModel.saveLatestQrToWorkspace(openAfterSave = open) },
                    onOpenQrInBrowser = { url -> viewModel.handoffOpenUrlInBrowser(url, "Camera QR") },
                    onSendQrToMcp = { raw -> viewModel.handoffSendQrToMcp(raw, "Camera QR") },
                    onDismissQr = { viewModel.clearQrDetection() },
                    modifier = Modifier
                        .weight(0.85f)
                        .fillMaxHeight(),
                )
            }
        } else {
            CameraCompactPortraitLayout(
                uiState = uiState,
                cameraController = cameraController,
                captureMode = captureMode,
                onModeChange = { captureMode = it },
                selectedVideoQuality = selectedVideoQuality,
                onVideoQualityChange = viewModel::setVideoQuality,
                showCameraSettings = showCameraSettings,
                onToggleCameraSettings = { showCameraSettings = !showCameraSettings },
                linearZoom = linearZoom,
                zoomRatioLabel = String.format(Locale.US, "%.1fx", zoomRatio.coerceAtLeast(1f)),
                onLinearZoomChange = { linearZoom = it },
                exposureIndex = exposureIndex,
                onExposureIndexChange = { exposureIndex = it },
                useFrontCamera = useFrontCamera,
                onFlipCamera = { useFrontCamera = !useFrontCamera },
                torchEnabled = torchEnabled,
                onToggleTorch = { torchEnabled = !torchEnabled },
                recordAudio = recordAudio,
                hasAudioPermission = hasAudioPermission,
                onToggleAudio = {
                    if (!recordAudio && !hasAudioPermission) {
                        audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    }
                    recordAudio = !recordAudio
                },
                isRecording = isRecording,
                recordingSeconds = recordingSeconds,
                shutterFlash = shutterFlash,
                folderMenuExpanded = folderMenuExpanded,
                onFolderMenuChange = { folderMenuExpanded = it },
                onSelectTargetFolder = { viewModel.setCameraTargetFolder(it) },
                onPrimaryAction = {
                    when (captureMode) {
                        CameraCaptureMode.PHOTO -> takePhotoAction()
                        CameraCaptureMode.VIDEO -> toggleRecordingAction()
                        CameraCaptureMode.QR_SCAN -> viewModel.saveLatestQrToWorkspace(openAfterSave = false)
                    }
                },
                onOpenLastInFiles = {
                    uiState.lastCapturedArtifact?.let { viewModel.handoffOpenArtifactInFiles(it, "Camera") }
                },
                onEditLastImage = {
                    uiState.lastCapturedArtifact?.let { viewModel.handoffEditWorkspaceImage(it, "Camera") }
                },
                onCopyQr = { raw -> clipboard.setText(AnnotatedString(raw)) },
                onSaveQrAndOpen = { viewModel.saveLatestQrToWorkspace(openAfterSave = true) },
                onOpenQrInBrowser = { url -> viewModel.handoffOpenUrlInBrowser(url, "Camera QR") },
                onSendQrToMcp = { raw -> viewModel.handoffSendQrToMcp(raw, "Camera QR") },
                onDismissQr = { viewModel.clearQrDetection() },
            )
        }
    }
}
