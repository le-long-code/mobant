package com.example.ui.camera

import android.annotation.SuppressLint
import android.view.MotionEvent
import androidx.camera.core.CameraControl
import androidx.camera.core.CameraInfo
import androidx.camera.core.FocusMeteringAction
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.camera.CameraStreamSettings
import com.example.core.camera.FrameOutputFormat
import com.example.core.camera.FrameSensitivity
import com.example.core.camera.StreamAspectRatio
import com.example.core.camera.StreamResolutionPreset
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/**
 * Attaches tap-to-focus & auto-exposure metering to any CameraX [PreviewView].
 */
@SuppressLint("ClickableViewAccessibility")
fun attachTapToFocus(
    previewView: PreviewView,
    cameraControlProvider: () -> CameraControl?,
    onFocusTriggered: (xPx: Float, yPx: Float) -> Unit = { _, _ -> },
) {
    previewView.setOnTouchListener { view, event ->
        if (event.action == MotionEvent.ACTION_UP) {
            val control = cameraControlProvider()
            if (control != null) {
                val point = previewView.meteringPointFactory.createPoint(event.x, event.y)
                val action = FocusMeteringAction.Builder(
                    point,
                    FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE,
                )
                    .setAutoCancelDuration(3, TimeUnit.SECONDS)
                    .build()
                control.startFocusAndMetering(action)
                onFocusTriggered(event.x, event.y)
            }
            view.performClick()
        }
        true
    }
}

@Composable
fun CameraZoomAndExposurePanel(
    linearZoom: Float,
    zoomRatioLabel: String,
    onLinearZoomChange: (Float) -> Unit,
    exposureSupported: Boolean,
    exposureIndex: Int,
    exposureRange: ClosedFloatingPointRange<Float>?,
    exposureStep: Float,
    onExposureIndexChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Zoom ($zoomRatioLabel)", style = MaterialTheme.typography.labelLarge)
                if (linearZoom > 0.01f) {
                    TextButton(onClick = { onLinearZoomChange(0f) }) {
                        Text("Reset")
                    }
                }
            }
            Slider(
                value = linearZoom.coerceIn(0f, 1f),
                onValueChange = onLinearZoomChange,
                valueRange = 0f..1f,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("camera_zoom_slider"),
            )

            if (exposureSupported && exposureRange != null && exposureRange.endInclusive > exposureRange.start) {
                val evValue = exposureIndex * exposureStep
                val evLabel = String.format(Locale.US, "%+.1f EV", evValue)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Exposure ($evLabel)", style = MaterialTheme.typography.labelLarge)
                    if (exposureIndex != 0) {
                        TextButton(onClick = { onExposureIndexChange(0) }) {
                            Text("Reset")
                        }
                    }
                }
                Slider(
                    value = exposureIndex.toFloat().coerceIn(exposureRange.start, exposureRange.endInclusive),
                    onValueChange = { raw -> onExposureIndexChange(raw.roundToInt()) },
                    valueRange = exposureRange,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("camera_exposure_slider"),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CameraStreamSettingsPanel(
    settings: CameraStreamSettings,
    onSettingsChange: (CameraStreamSettings) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        modifier = modifier
            .fillMaxWidth()
            .testTag("camera_stream_settings_panel"),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Stream Resolution", style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    StreamResolutionPreset.entries.forEach { preset ->
                        FilterChip(
                            selected = settings.resolution == preset,
                            onClick = { onSettingsChange(settings.copy(resolution = preset)) },
                            label = { Text(preset.shortLabel) },
                            modifier = Modifier.testTag("stream_res_${preset.name}"),
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Aspect Ratio", style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    StreamAspectRatio.entries.forEach { ratio ->
                        FilterChip(
                            selected = settings.aspectRatio == ratio,
                            onClick = { onSettingsChange(settings.copy(aspectRatio = ratio)) },
                            label = { Text(ratio.label) },
                            modifier = Modifier.testTag("stream_ratio_${ratio.name}"),
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Duplicate-Skip Sensitivity", style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    FrameSensitivity.entries.forEach { sens ->
                        FilterChip(
                            selected = settings.sensitivity == sens,
                            onClick = { onSettingsChange(settings.copy(sensitivity = sens)) },
                            label = { Text(sens.label) },
                            modifier = Modifier.testTag("stream_sens_${sens.name}"),
                        )
                    }
                }
                Text(
                    text = settings.sensitivity.description,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Saved Frame Format", style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    FrameOutputFormat.entries.forEach { fmt ->
                        FilterChip(
                            selected = settings.outputFormat == fmt,
                            onClick = { onSettingsChange(settings.copy(outputFormat = fmt)) },
                            label = { Text(fmt.label) },
                            modifier = Modifier.testTag("stream_format_${fmt.name}"),
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Mirror Front Camera", style = MaterialTheme.typography.labelLarge)
                Switch(
                    checked = settings.mirrorFrontCamera,
                    onCheckedChange = { checked ->
                        onSettingsChange(settings.copy(mirrorFrontCamera = checked))
                    },
                    modifier = Modifier.testTag("stream_mirror_front_switch"),
                )
            }
        }
    }
}

fun readExposureMeta(cameraInfo: CameraInfo?): Triple<Boolean, ClosedFloatingPointRange<Float>?, Float> {
    val state = cameraInfo?.exposureState ?: return Triple(false, null, 0f)
    if (!state.isExposureCompensationSupported) return Triple(false, null, 0f)
    val range = state.exposureCompensationRange
    if (range.upper <= range.lower) return Triple(false, null, 0f)
    val step = state.exposureCompensationStep.toFloat()
    return Triple(true, range.lower.toFloat()..range.upper.toFloat(), step)
}
