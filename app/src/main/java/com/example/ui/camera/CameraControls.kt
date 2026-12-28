package com.example.ui.camera

import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Launch
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusSuccess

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
    onOpenInBrowser: (() -> Unit)? = null,
    onSendToMcp: (() -> Unit)? = null,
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

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = onCopy,
                    modifier = Modifier.testTag("qr_copy_button"),
                ) {
                    Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Copy")
                }
                if (payloadType.equals("url", ignoreCase = true) && onOpenInBrowser != null) {
                    OutlinedButton(
                        onClick = onOpenInBrowser,
                        modifier = Modifier.testTag("qr_open_browser_button"),
                    ) {
                        Text("Browser")
                    }
                }
                if (onSendToMcp != null) {
                    OutlinedButton(
                        onClick = onSendToMcp,
                        modifier = Modifier.testTag("qr_send_mcp_button"),
                    ) {
                        Text("MCP")
                    }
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
