package com.example.ui.camera

import androidx.camera.view.LifecycleCameraController
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Launch
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.camera.VideoQualityOption
import com.example.core.miniapp.ArtifactKind
import com.example.data.image.isEditableImageFile
import com.example.ui.viewmodel.MobantUiState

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
    onOpenQrInBrowser: (String) -> Unit = {},
    onSendQrToMcp: (String) -> Unit = {},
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
                    onOpenInBrowser = { onOpenQrInBrowser(qr.rawValue) },
                    onSendToMcp = { onSendQrToMcp(qr.rawValue) },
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
