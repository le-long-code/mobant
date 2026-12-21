package com.example.ui.camera

import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.R
import com.example.core.camera.VideoQualityOption
import com.example.core.designsystem.components.MobantEmptyState
import com.example.core.miniapp.ArtifactKind
import com.example.data.image.isEditableImageFile
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusSuccess
import com.example.ui.viewmodel.MobantUiState

@Composable
internal fun CameraPreviewStage(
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
internal fun CameraTabletControlRail(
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
internal fun CameraShutterButton(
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
internal fun QrResultBanner(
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
internal fun TargetFolderMenu(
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
internal fun CameraPermissionEmptyState(
    onRequestPermission: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    MobantEmptyState(
        icon = Icons.Filled.PhotoCamera,
        title = stringResource(R.string.camera_permission_title),
        description = stringResource(R.string.camera_permission_rationale),
        primaryActionLabel = stringResource(R.string.grant_camera_permission),
        onPrimaryAction = onRequestPermission,
        primaryActionTestTag = "grant_camera_permission_button",
        secondaryActionLabel = stringResource(R.string.open_app_settings),
        onSecondaryAction = onOpenSettings,
        secondaryActionTestTag = "open_camera_settings_button",
        centeredInCard = true,
        modifier = modifier,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun VideoQualitySelectorRow(
    selected: VideoQualityOption,
    onSelect: (VideoQualityOption) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Video Quality", style = MaterialTheme.typography.labelLarge)
        FlowRow(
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
