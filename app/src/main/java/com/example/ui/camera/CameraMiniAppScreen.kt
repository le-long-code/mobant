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
import androidx.camera.view.PreviewView
import androidx.camera.view.video.AudioConfig
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Launch
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.FilterChip
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.camera.VideoQualityOption
import com.example.core.miniapp.ArtifactKind
import com.example.R
import com.example.ui.editor.isEditableImageFile
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusSuccess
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
                    onDismissQr = { viewModel.clearQrDetection() },
                    modifier = Modifier
                        .weight(0.85f)
                        .fillMaxHeight(),
                )
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val features = uiState.profile.features
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (features.cameraProControls) {
                        Box {
                            AssistChip(
                                onClick = { folderMenuExpanded = true },
                                leadingIcon = { Icon(Icons.Filled.Folder, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                label = { Text("Save -> /${uiState.activeTargetFolder}") },
                                modifier = Modifier.testTag("camera_target_folder_chip"),
                            )
                            TargetFolderMenu(
                                expanded = folderMenuExpanded,
                                folders = uiState.workspaceFolders,
                                onDismiss = { folderMenuExpanded = false },
                                onSelect = {
                                    viewModel.setCameraTargetFolder(it)
                                    folderMenuExpanded = false
                                },
                            )
                        }
                    } else {
                        Spacer(Modifier.width(4.dp))
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (features.cameraProControls) {
                            IconButton(
                                onClick = { showCameraSettings = !showCameraSettings },
                                modifier = Modifier.testTag("camera_settings_toggle_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Tune,
                                    contentDescription = "Camera settings",
                                    tint = if (showCameraSettings) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                        IconButton(
                            onClick = { torchEnabled = !torchEnabled },
                            enabled = !useFrontCamera,
                            modifier = Modifier.testTag("camera_torch_button"),
                        ) {
                            Icon(
                                imageVector = if (torchEnabled) Icons.Filled.FlashOn else Icons.Filled.FlashOff,
                                contentDescription = "Toggle flash",
                            )
                        }
                        IconButton(
                            onClick = { useFrontCamera = !useFrontCamera },
                            modifier = Modifier.testTag("camera_flip_button"),
                        ) {
                            Icon(Icons.Filled.Cameraswitch, contentDescription = "Switch camera")
                        }
                    }
                }

                AnimatedVisibility(visible = features.cameraProControls && showCameraSettings) {
                    val (expSupported, expRange, expStep) = readExposureMeta(cameraController.cameraInfo)
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (captureMode == CameraCaptureMode.VIDEO) {
                            VideoQualitySelectorRow(
                                selected = selectedVideoQuality,
                                onSelect = viewModel::setVideoQuality,
                            )
                        }
                        CameraZoomAndExposurePanel(
                            linearZoom = linearZoom,
                            zoomRatioLabel = String.format(Locale.US, "%.1fx", zoomRatio.coerceAtLeast(1f)),
                            onLinearZoomChange = { linearZoom = it },
                            exposureSupported = expSupported,
                            exposureIndex = exposureIndex,
                            exposureRange = expRange,
                            exposureStep = expStep,
                            onExposureIndexChange = { exposureIndex = it },
                        )
                    }
                }

                CameraPreviewStage(
                    cameraController = cameraController,
                    captureMode = captureMode,
                    isRecording = isRecording,
                    recordingSeconds = recordingSeconds,
                    shutterFlash = shutterFlash,
                    latestQr = uiState.latestQrDetection?.rawValue,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                )

                val qr = uiState.latestQrDetection
                if (captureMode == CameraCaptureMode.QR_SCAN && qr != null) {
                    QrResultBanner(
                        rawPayload = qr.rawValue,
                        payloadType = qr.payloadType,
                        showPayloadType = features.cameraRawQrJson,
                        onCopy = { clipboard.setText(AnnotatedString(qr.rawValue)) },
                        onSaveAndOpen = { viewModel.saveLatestQrToWorkspace(openAfterSave = true) },
                        onDismiss = { viewModel.clearQrDetection() },
                    )
                }

                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    CameraCaptureMode.entries.forEachIndexed { index, mode ->
                        SegmentedButton(
                            selected = captureMode == mode,
                            onClick = { captureMode = mode },
                            shape = SegmentedButtonDefaults.itemShape(index, CameraCaptureMode.entries.size),
                            modifier = Modifier.testTag("camera_mode_${mode.name.lowercase()}"),
                        ) {
                            Text(mode.label, maxLines = 1)
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (features.cameraProControls && captureMode == CameraCaptureMode.VIDEO) {
                        IconButton(
                            onClick = {
                                if (!recordAudio && !hasAudioPermission) {
                                    audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                }
                                recordAudio = !recordAudio
                            },
                            modifier = Modifier.testTag("camera_audio_toggle"),
                        ) {
                            Icon(
                                imageVector = if (recordAudio && hasAudioPermission) Icons.Filled.Mic else Icons.Filled.MicOff,
                                contentDescription = "Toggle audio recording",
                            )
                        }
                    } else {
                        Spacer(modifier = Modifier.size(48.dp))
                    }

                    CameraShutterButton(
                        mode = captureMode,
                        isRecording = isRecording,
                        enabled = captureMode != CameraCaptureMode.QR_SCAN || uiState.latestQrDetection != null,
                        onClick = {
                            when (captureMode) {
                                CameraCaptureMode.PHOTO -> takePhotoAction()
                                CameraCaptureMode.VIDEO -> toggleRecordingAction()
                                CameraCaptureMode.QR_SCAN -> viewModel.saveLatestQrToWorkspace(openAfterSave = false)
                            }
                        },
                    )

                    val last = uiState.lastCapturedArtifact
                    if (last != null) {
                        val canEdit = last.kind == ArtifactKind.PHOTO.name || isEditableImageFile(last.mimeType, last.name)
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (canEdit) {
                                IconButton(
                                    onClick = { viewModel.handoffEditWorkspaceImage(last, "Camera") },
                                    modifier = Modifier.testTag("camera_edit_last_image_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.AutoFixHigh,
                                        contentDescription = "Edit latest photo in Image Editor",
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                            FilledTonalButton(
                                onClick = { viewModel.handoffOpenArtifactInFiles(last, "Camera") },
                                modifier = Modifier.testTag("camera_open_last_button"),
                            ) {
                                Icon(Icons.AutoMirrored.Filled.Launch, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Files")
                            }
                        }
                    } else {
                        Spacer(modifier = Modifier.size(48.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun CameraPreviewStage(
    cameraController: LifecycleCameraController,
    captureMode: CameraCaptureMode,
    isRecording: Boolean,
    recordingSeconds: Int,
    shutterFlash: Boolean,
    latestQr: String?,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.clip(RoundedCornerShape(22.dp)),
        color = Color.Black,
        shape = RoundedCornerShape(22.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            AndroidView(
                factory = { ctx ->
                    PreviewView(ctx).apply {
                        scaleType = PreviewView.ScaleType.FILL_CENTER
                        implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                        controller = cameraController
                    }
                },
                update = { previewView ->
                    if (previewView.controller !== cameraController) {
                        previewView.controller = cameraController
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )

            // Status HUD pill
            Surface(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(14.dp),
                color = Color.Black.copy(alpha = 0.6f),
                shape = RoundedCornerShape(999.dp),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(
                                when {
                                    isRecording -> StatusError
                                    captureMode == CameraCaptureMode.QR_SCAN && latestQr != null -> StatusSuccess
                                    else -> MaterialTheme.colorScheme.primary
                                },
                            ),
                    )
                    Text(
                        text = when {
                            isRecording -> "REC %02d:%02d".format(recordingSeconds / 60, recordingSeconds % 60)
                            captureMode == CameraCaptureMode.QR_SCAN -> "QR ANALYZER LIVE"
                            captureMode == CameraCaptureMode.VIDEO -> "CAMERAX VIDEO"
                            else -> "CAMERAX PHOTO"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White,
                    )
                }
            }

            // QR reticle overlay
            if (captureMode == CameraCaptureMode.QR_SCAN) {
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(220.dp)
                        .border(
                            width = 2.dp,
                            color = if (latestQr != null) StatusSuccess else MaterialTheme.colorScheme.secondary,
                            shape = RoundedCornerShape(20.dp),
                        ),
                )
            }

            // Shutter flash feedback
            AnimatedVisibility(
                visible = shutterFlash,
                enter = fadeIn(),
                exit = fadeOut(),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.White.copy(alpha = 0.45f)),
                )
            }
        }
    }
}

@Composable
private fun CameraTabletControlRail(
    uiState: MobantUiState,
    captureMode: CameraCaptureMode,
    onModeChange: (CameraCaptureMode) -> Unit,
    selectedVideoQuality: VideoQualityOption,
    onVideoQualityChange: (VideoQualityOption) -> Unit,
    showCameraSettings: Boolean,
    onToggleCameraSettings: () -> Unit,
    linearZoom: Float,
    zoomRatioLabel: String,
    onLinearZoomChange: (Float) -> Unit,
    cameraController: LifecycleCameraController,
    exposureIndex: Int,
    onExposureIndexChange: (Int) -> Unit,
    useFrontCamera: Boolean,
    onFlipCamera: () -> Unit,
    torchEnabled: Boolean,
    onToggleTorch: () -> Unit,
    recordAudio: Boolean,
    hasAudioPermission: Boolean,
    onToggleAudio: () -> Unit,
    isRecording: Boolean,
    onPrimaryAction: () -> Unit,
    folderMenuExpanded: Boolean,
    onFolderMenuChange: (Boolean) -> Unit,
    onSelectTargetFolder: (String) -> Unit,
    onOpenLastInFiles: () -> Unit,
    onEditLastImage: () -> Unit,
    onCopyQr: (String) -> Unit,
    onSaveQr: (Boolean) -> Unit,
    onDismissQr: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            val features = uiState.profile.features
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    if (features.cameraProControls) "Camera & QR Deck" else "Camera",
                    style = MaterialTheme.typography.titleLarge,
                )
                if (features.cameraProControls) {
                    FilterChip(
                        selected = showCameraSettings,
                        onClick = onToggleCameraSettings,
                        label = { Text("Settings") },
                        leadingIcon = { Icon(Icons.Filled.Tune, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        modifier = Modifier.testTag("camera_settings_toggle_button"),
                    )
                }
            }

            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                CameraCaptureMode.entries.forEachIndexed { index, mode ->
                    SegmentedButton(
                        selected = captureMode == mode,
                        onClick = { onModeChange(mode) },
                        shape = SegmentedButtonDefaults.itemShape(index, CameraCaptureMode.entries.size),
                        modifier = Modifier.testTag("camera_mode_${mode.name.lowercase()}"),
                    ) {
                        Text(mode.label, maxLines = 1)
                    }
                }
            }

            if (features.cameraProControls) {
                Box {
                    OutlinedButton(
                        onClick = { onFolderMenuChange(true) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("camera_target_folder_chip"),
                    ) {
                        Icon(Icons.Filled.Folder, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Target Folder: /${uiState.activeTargetFolder}")
                    }
                    TargetFolderMenu(
                        expanded = folderMenuExpanded,
                        folders = uiState.workspaceFolders,
                        onDismiss = { onFolderMenuChange(false) },
                        onSelect = {
                            onSelectTargetFolder(it)
                            onFolderMenuChange(false)
                        },
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilledTonalButton(
                    onClick = onFlipCamera,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("camera_flip_button"),
                ) {
                    Icon(Icons.Filled.Cameraswitch, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (useFrontCamera) "Front" else "Rear")
                }

                FilledTonalButton(
                    onClick = onToggleTorch,
                    enabled = !useFrontCamera,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("camera_torch_button"),
                ) {
                    Icon(
                        if (torchEnabled) Icons.Filled.FlashOn else Icons.Filled.FlashOff,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(if (torchEnabled) "Flash On" else "Flash Off")
                }
            }

            if (features.cameraProControls && captureMode == CameraCaptureMode.VIDEO) {
                VideoQualitySelectorRow(
                    selected = selectedVideoQuality,
                    onSelect = onVideoQualityChange,
                )
                OutlinedButton(
                    onClick = onToggleAudio,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("camera_audio_toggle"),
                ) {
                    Icon(
                        if (recordAudio && hasAudioPermission) Icons.Filled.Mic else Icons.Filled.MicOff,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (recordAudio && hasAudioPermission) "Microphone Audio Enabled"
                        else "Audio Muted (Tap to Enable)",
                    )
                }
            }

            AnimatedVisibility(visible = features.cameraProControls && showCameraSettings) {
                val (expSupported, expRange, expStep) = readExposureMeta(cameraController.cameraInfo)
                CameraZoomAndExposurePanel(
                    linearZoom = linearZoom,
                    zoomRatioLabel = zoomRatioLabel,
                    onLinearZoomChange = onLinearZoomChange,
                    exposureSupported = expSupported,
                    exposureIndex = exposureIndex,
                    exposureRange = expRange,
                    exposureStep = expStep,
                    onExposureIndexChange = onExposureIndexChange,
                )
            }

            val qr = uiState.latestQrDetection
            if (captureMode == CameraCaptureMode.QR_SCAN && qr != null) {
                QrResultBanner(
                    rawPayload = qr.rawValue,
                    payloadType = qr.payloadType,
                    showPayloadType = features.cameraRawQrJson,
                    onCopy = { onCopyQr(qr.rawValue) },
                    onSaveAndOpen = { onSaveQr(true) },
                    onDismiss = onDismissQr,
                )
            }

            Spacer(modifier = Modifier.weight(1f))

            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                CameraShutterButton(
                    mode = captureMode,
                    isRecording = isRecording,
                    enabled = captureMode != CameraCaptureMode.QR_SCAN || qr != null,
                    onClick = onPrimaryAction,
                )
            }

            uiState.lastCapturedArtifact?.let { last ->
                val canEdit = last.kind == ArtifactKind.PHOTO.name || isEditableImageFile(last.mimeType, last.name)
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenLastInFiles() }
                        .testTag("camera_open_last_button"),
                ) {
                    Row(
                        modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Latest Artifact", style = MaterialTheme.typography.labelSmall)
                            Text(
                                last.name,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (canEdit) {
                            IconButton(
                                onClick = onEditLastImage,
                                modifier = Modifier.testTag("camera_edit_last_image_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.AutoFixHigh,
                                    contentDescription = "Edit latest photo in Image Editor",
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                        IconButton(
                            onClick = onOpenLastInFiles,
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Launch, contentDescription = "Open in File Manager")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CameraShutterButton(
    mode: CameraCaptureMode,
    isRecording: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val containerColor = when {
        isRecording -> StatusError
        mode == CameraCaptureMode.QR_SCAN -> MaterialTheme.colorScheme.secondary
        else -> MaterialTheme.colorScheme.primary
    }
    val contentColor = when {
        isRecording -> Color.White
        mode == CameraCaptureMode.QR_SCAN -> MaterialTheme.colorScheme.onSecondary
        else -> MaterialTheme.colorScheme.onPrimary
    }

    FilledIconButton(
        onClick = onClick,
        enabled = enabled,
        colors = IconButtonDefaults.filledIconButtonColors(
            containerColor = containerColor,
            contentColor = contentColor,
        ),
        modifier = Modifier
            .size(72.dp)
            .semantics(mergeDescendants = true) {}
            .testTag("camera_shutter_button"),
    ) {
        Icon(
            imageVector = when {
                isRecording -> Icons.Filled.Stop
                mode == CameraCaptureMode.VIDEO -> Icons.Filled.Videocam
                mode == CameraCaptureMode.QR_SCAN -> Icons.Filled.Save
                else -> Icons.Filled.PhotoCamera
            },
            contentDescription = when {
                isRecording -> "Stop recording"
                mode == CameraCaptureMode.VIDEO -> "Start video recording"
                mode == CameraCaptureMode.QR_SCAN -> "Save QR artifact"
                else -> "Capture photo"
            },
            modifier = Modifier.size(30.dp),
        )
    }
}

@Composable
private fun QrResultBanner(
    rawPayload: String,
    payloadType: String,
    showPayloadType: Boolean = true,
    onCopy: () -> Unit,
    onSaveAndOpen: () -> Unit,
    onDismiss: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(Icons.Filled.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text(
                        if (showPayloadType) "QR (${payloadType.uppercase()})" else "QR Detected",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Filled.Close, contentDescription = "Dismiss QR result", modifier = Modifier.size(18.dp))
                }
            }

            Text(
                text = rawPayload,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onCopy,
                    modifier = Modifier.testTag("qr_copy_button"),
                ) {
                    Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Copy")
                }
                Button(
                    onClick = onSaveAndOpen,
                    modifier = Modifier.testTag("qr_save_open_button"),
                ) {
                    Icon(Icons.AutoMirrored.Filled.Launch, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Save & Open")
                }
            }
        }
    }
}

@Composable
private fun TargetFolderMenu(
    expanded: Boolean,
    folders: List<String>,
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit,
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        folders.forEach { folder ->
            DropdownMenuItem(
                text = { Text("/$folder") },
                leadingIcon = { Icon(Icons.Filled.Folder, contentDescription = null) },
                onClick = { onSelect(folder) },
            )
        }
    }
}

@Composable
private fun CameraPermissionEmptyState(
    onRequestPermission: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Card(
            modifier = Modifier.widthIn(max = 520.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.PhotoCamera,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(40.dp),
                )
                Text(
                    text = stringResource(R.string.camera_permission_title),
                    style = MaterialTheme.typography.headlineSmall,
                )
                Text(
                    text = stringResource(R.string.camera_permission_rationale),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(
                        onClick = onRequestPermission,
                        modifier = Modifier.testTag("grant_camera_permission_button"),
                    ) {
                        Text(stringResource(R.string.grant_camera_permission))
                    }
                    OutlinedButton(
                        onClick = onOpenSettings,
                        modifier = Modifier.testTag("open_camera_settings_button"),
                    ) {
                        Text(stringResource(R.string.open_app_settings))
                    }
                }
            }
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun VideoQualitySelectorRow(
    selected: VideoQualityOption,
    onSelect: (VideoQualityOption) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Video Quality", style = MaterialTheme.typography.labelLarge)
        androidx.compose.foundation.layout.FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            VideoQualityOption.entries.forEach { option ->
                FilterChip(
                    selected = selected == option,
                    onClick = { onSelect(option) },
                    label = { Text(option.label) },
                    modifier = Modifier.testTag("camera_video_quality_${option.name}"),
                )
            }
        }
    }
}
