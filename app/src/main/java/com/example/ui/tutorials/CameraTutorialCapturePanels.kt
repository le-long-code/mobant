package com.example.ui.tutorials

import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.camera.core.ImageProxy
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Camera
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.capture.formatCaptureInterval
import com.example.core.camera.CameraStreamSettings
import com.example.ui.camera.CameraStreamSettingsPanel
import com.example.ui.camera.CameraZoomAndExposurePanel
import kotlin.math.roundToInt

@Composable
internal fun CameraStreamPreviewBox(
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
internal fun CameraStreamControlsColumn(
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

internal fun imageProxyToRotatedBitmap(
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
