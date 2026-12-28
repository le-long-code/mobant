package com.example.ui.camera

import androidx.camera.view.LifecycleCameraController
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.camera.VideoQualityOption
import com.example.core.miniapp.ArtifactKind
import com.example.data.image.isEditableImageFile
import com.example.ui.viewmodel.MobantUiState

@Composable
internal fun CameraCompactPortraitLayout(
    uiState: MobantUiState,
    cameraController: LifecycleCameraController,
    captureMode: CameraCaptureMode,
    onModeChange: (CameraCaptureMode) -> Unit,
    selectedVideoQuality: VideoQualityOption,
    onVideoQualityChange: (VideoQualityOption) -> Unit,
    showCameraSettings: Boolean,
    onToggleCameraSettings: () -> Unit,
    linearZoom: Float,
    zoomRatioLabel: String,
    onLinearZoomChange: (Float) -> Unit,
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
    recordingSeconds: Int,
    shutterFlash: Boolean,
    folderMenuExpanded: Boolean,
    onFolderMenuChange: (Boolean) -> Unit,
    onSelectTargetFolder: (String) -> Unit,
    onPrimaryAction: () -> Unit,
    onOpenLastInFiles: () -> Unit,
    onEditLastImage: () -> Unit,
    onCopyQr: (String) -> Unit,
    onSaveQrAndOpen: () -> Unit,
    onOpenQrInBrowser: (String) -> Unit = {},
    onSendQrToMcp: (String) -> Unit = {},
    onDismissQr: () -> Unit,
) {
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
                        onClick = { onFolderMenuChange(true) },
                        leadingIcon = { Icon(Icons.Filled.Folder, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        label = { Text("Save -> /${uiState.activeTargetFolder}") },
                        modifier = Modifier.testTag("camera_target_folder_chip"),
                    )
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
            } else {
                Spacer(Modifier.width(4.dp))
            }

            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (features.cameraProControls) {
                    IconButton(
                        onClick = onToggleCameraSettings,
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
                    onClick = onToggleTorch,
                    enabled = !useFrontCamera,
                    modifier = Modifier.testTag("camera_torch_button"),
                ) {
                    Icon(
                        imageVector = if (torchEnabled) Icons.Filled.FlashOn else Icons.Filled.FlashOff,
                        contentDescription = "Toggle flash",
                    )
                }
                IconButton(
                    onClick = onFlipCamera,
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
                        onSelect = onVideoQualityChange,
                    )
                }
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
                onCopy = { onCopyQr(qr.rawValue) },
                onSaveAndOpen = onSaveQrAndOpen,
                onOpenInBrowser = { onOpenQrInBrowser(qr.rawValue) },
                onSendToMcp = { onSendQrToMcp(qr.rawValue) },
                onDismiss = onDismissQr,
            )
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

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (features.cameraProControls && captureMode == CameraCaptureMode.VIDEO) {
                IconButton(
                    onClick = onToggleAudio,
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
                onClick = onPrimaryAction,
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
                    FilledTonalButton(
                        onClick = onOpenLastInFiles,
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
