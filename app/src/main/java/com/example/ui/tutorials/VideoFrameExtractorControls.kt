package com.example.ui.tutorials

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesomeMotion
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.capture.VideoAutoExtractProgress
import com.example.capture.formatVideoTimestamp
import com.example.core.camera.FrameOutputFormat
import com.example.core.camera.FrameSensitivity
import com.example.core.camera.VideoExtractorSettings
import com.example.core.camera.VideoMaxResolution

internal val VIDEO_AUTO_EXTRACT_INTERVALS_MS = listOf(1_000L, 2_000L, 5_000L, 10_000L)
private val MAX_FRAME_CAPS = listOf(15, 30, 60)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun VideoExtractorSettingsPanel(
    settings: VideoExtractorSettings,
    onSettingsChange: (VideoExtractorSettings) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("video_extractor_settings_panel"),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Output Max Resolution", style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    VideoMaxResolution.entries.forEach { res ->
                        FilterChip(
                            selected = settings.maxResolution == res,
                            onClick = { onSettingsChange(settings.copy(maxResolution = res)) },
                            label = { Text(res.label) },
                            modifier = Modifier.testTag("video_res_${res.name}"),
                        )
                    }
                }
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
                            modifier = Modifier.testTag("video_fmt_${fmt.name}"),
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
                            modifier = Modifier.testTag("video_sens_${sens.name}"),
                        )
                    }
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Auto-Extract Frame Cap", style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    MAX_FRAME_CAPS.forEach { cap ->
                        FilterChip(
                            selected = settings.maxFrames == cap,
                            onClick = { onSettingsChange(settings.copy(maxFrames = cap)) },
                            label = { Text("Max $cap") },
                            modifier = Modifier.testTag("video_cap_$cap"),
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun VideoFramePreviewStage(
    isLoadingMeta: Boolean,
    loadError: String?,
    previewBitmap: Bitmap?,
    isLoadingFrame: Boolean,
    positionMs: Long,
    durationLabel: String?,
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = Color.Black,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .height(300.dp),
    ) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            when {
                isLoadingMeta -> CircularProgressIndicator(color = Color.White)
                loadError != null -> Text(
                    text = loadError,
                    color = Color.White,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(20.dp),
                )
                previewBitmap != null && !previewBitmap.isRecycled -> {
                    Image(
                        bitmap = previewBitmap.asImageBitmap(),
                        contentDescription = "Video frame at ${formatVideoTimestamp(positionMs)}",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                else -> Text(
                    text = "Preview unavailable at ${formatVideoTimestamp(positionMs)}",
                    color = Color.LightGray,
                    style = MaterialTheme.typography.bodySmall,
                )
            }

            if (isLoadingFrame && !isLoadingMeta) {
                CircularProgressIndicator(
                    strokeWidth = 2.dp,
                    color = Color.White,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(12.dp)
                        .size(20.dp),
                )
            }

            Surface(
                shape = RoundedCornerShape(999.dp),
                color = Color.Black.copy(alpha = 0.7f),
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(12.dp),
            ) {
                Text(
                    text = "${formatVideoTimestamp(positionMs)} / ${durationLabel ?: "00:00.0"}",
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun VideoAutoExtractCard(
    settings: VideoExtractorSettings,
    isAutoExtracting: Boolean,
    isGrabbing: Boolean,
    autoProgress: VideoAutoExtractProgress?,
    onIntervalSelected: (Long) -> Unit,
    onStartAutoExtract: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("Auto-Extract Unique Steps", style = MaterialTheme.typography.titleSmall)
            Text(
                text = "Samples every ${settings.intervalMs / 1_000L}s (max ${settings.maxFrames}, ${settings.sensitivity.label} filter, ${settings.maxResolution.label}).",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                VIDEO_AUTO_EXTRACT_INTERVALS_MS.forEach { preset ->
                    FilterChip(
                        selected = settings.intervalMs == preset,
                        onClick = { onIntervalSelected(preset) },
                        enabled = !isAutoExtracting,
                        label = { Text("${preset / 1_000L}s") },
                        modifier = Modifier.testTag("video_auto_interval_$preset"),
                    )
                }
                FilledTonalButton(
                    onClick = onStartAutoExtract,
                    enabled = !isAutoExtracting && !isGrabbing,
                    modifier = Modifier.testTag("video_auto_extract_button"),
                ) {
                    Icon(Icons.Filled.AutoAwesomeMotion, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (isAutoExtracting) "Extracting…" else "Auto-Extract")
                }
            }

            autoProgress?.let { prog ->
                val fraction = if (prog.totalSamples > 0) {
                    prog.sampledCount.toFloat() / prog.totalSamples.toFloat()
                } else {
                    0f
                }
                LinearProgressIndicator(
                    progress = { fraction.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp)),
                )
                Text(
                    text = "Sampled ${prog.sampledCount}/${prog.totalSamples} • Saved ${prog.savedCount} • Skipped ${prog.skippedDuplicateCount}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
