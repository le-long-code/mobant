package com.example.ui.tutorials

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesomeMotion
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Camera
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.capture.VideoAutoExtractProgress
import com.example.capture.VideoFrameExtractor
import com.example.capture.VideoSourceMetadata
import com.example.capture.formatVideoTimestamp
import com.example.core.camera.FrameOutputFormat
import com.example.core.camera.FrameSensitivity
import com.example.core.camera.VideoExtractorSettings
import com.example.core.camera.VideoMaxResolution
import kotlinx.coroutines.launch

private val AUTO_EXTRACT_INTERVALS_MS = listOf(1_000L, 2_000L, 5_000L, 10_000L)
private val MAX_FRAME_CAPS = listOf(15, 30, 60)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VideoFrameExtractorDialog(
    videoUri: Uri,
    videoName: String,
    projectTitle: String,
    onSaveFrame: suspend (bitmap: Bitmap, timestampMs: Long, outputFormat: FrameOutputFormat) -> Boolean,
    onDone: (savedCount: Int) -> Unit,
    onDismiss: () -> Unit,
    onEditFrame: ((bitmap: Bitmap, timestampMs: Long) -> Unit)? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var metadata by remember(videoUri) { mutableStateOf<VideoSourceMetadata?>(null) }
    var isLoadingMeta by remember(videoUri) { mutableStateOf(true) }
    var loadError by remember(videoUri) { mutableStateOf<String?>(null) }

    var settings by remember { mutableStateOf(VideoExtractorSettings()) }
    var showSettings by remember { mutableStateOf(false) }
    var positionMs by remember(videoUri) { mutableLongStateOf(0L) }
    var previewBitmap by remember(videoUri) { mutableStateOf<Bitmap?>(null) }
    var isLoadingFrame by remember(videoUri) { mutableStateOf(false) }
    var isGrabbing by remember { mutableStateOf(false) }
    var isAutoExtracting by remember { mutableStateOf(false) }
    var autoProgress by remember { mutableStateOf<VideoAutoExtractProgress?>(null) }
    var savedCount by remember { mutableIntStateOf(0) }
    var statusText by remember { mutableStateOf("Scrub the timeline to grab exact frames or auto-extract unique steps.") }

    LaunchedEffect(videoUri) {
        isLoadingMeta = true
        loadError = null
        val info = VideoFrameExtractor.inspectVideo(context, videoUri, videoName)
        metadata = info
        isLoadingMeta = false
        if (info == null || info.durationMs <= 0L) {
            loadError = "Unable to read video metadata from this file."
        }
    }

    LaunchedEffect(videoUri, positionMs, metadata?.durationMs) {
        if (metadata == null || isAutoExtracting) return@LaunchedEffect
        isLoadingFrame = true
        val frame = VideoFrameExtractor.extractFrame(
            context = context,
            uri = videoUri,
            positionMs = positionMs,
            highPrecision = false,
        )
        val old = previewBitmap
        previewBitmap = frame
        if (old != null && old !== frame && !old.isRecycled) {
            old.recycle()
        }
        isLoadingFrame = false
    }

    DisposableEffect(Unit) {
        onDispose {
            previewBitmap?.let { if (!it.isRecycled) it.recycle() }
            previewBitmap = null
        }
    }

    Dialog(
        onDismissRequest = { if (!isAutoExtracting) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .heightIn(max = 780.dp)
                .testTag("video_frame_extractor_dialog"),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.background,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Movie,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(28.dp),
                        )
                        Column {
                            Text("Extract Video Frames", style = MaterialTheme.typography.titleLarge)
                            Text(
                                text = buildString {
                                    append(videoName)
                                    metadata?.let {
                                        append(" • ${it.durationLabel} • ${it.resolutionLabel}")
                                    }
                                    append(" • ${settings.summaryLabel}")
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        FilterChip(
                            selected = showSettings,
                            onClick = { showSettings = !showSettings },
                            label = { Text("Settings") },
                            leadingIcon = { Icon(Icons.Filled.Tune, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            enabled = !isAutoExtracting,
                            modifier = Modifier.testTag("video_extractor_settings_chip"),
                        )
                        Button(
                            onClick = { onDone(savedCount) },
                            enabled = !isAutoExtracting,
                            modifier = Modifier.testTag("video_extractor_done_button"),
                        ) {
                            Text(if (savedCount > 0) "Done ($savedCount)" else "Close")
                        }
                        IconButton(
                            onClick = onDismiss,
                            enabled = !isAutoExtracting,
                        ) {
                            Icon(Icons.Filled.Close, contentDescription = "Close video frame extractor")
                        }
                    }
                }

                AnimatedVisibility(visible = showSettings) {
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
                                            onClick = { settings = settings.copy(maxResolution = res) },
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
                                            onClick = { settings = settings.copy(outputFormat = fmt) },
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
                                            onClick = { settings = settings.copy(sensitivity = sens) },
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
                                            onClick = { settings = settings.copy(maxFrames = cap) },
                                            label = { Text("Max $cap") },
                                            modifier = Modifier.testTag("video_cap_$cap"),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Frame preview stage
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
                                text = loadError.orEmpty(),
                                color = Color.White,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(20.dp),
                            )
                            previewBitmap != null && !previewBitmap!!.isRecycled -> {
                                Image(
                                    bitmap = previewBitmap!!.asImageBitmap(),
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
                                text = "${formatVideoTimestamp(positionMs)} / ${metadata?.durationLabel ?: "00:00.0"}",
                                style = MaterialTheme.typography.labelMedium,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                    }
                }

                val meta = metadata
                if (meta != null && meta.durationMs > 0L) {
                    Slider(
                        value = positionMs.toFloat().coerceIn(0f, meta.durationMs.toFloat()),
                        onValueChange = { positionMs = it.toLong() },
                        valueRange = 0f..meta.durationMs.toFloat(),
                        enabled = !isAutoExtracting,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("video_extractor_slider"),
                    )

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        OutlinedButton(
                            onClick = { positionMs = (positionMs - 5_000L).coerceAtLeast(0L) },
                            enabled = !isAutoExtracting && positionMs > 0L,
                        ) {
                            Icon(Icons.Filled.FastRewind, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("-5s")
                        }
                        OutlinedButton(
                            onClick = { positionMs = (positionMs - 1_000L).coerceAtLeast(0L) },
                            enabled = !isAutoExtracting && positionMs > 0L,
                        ) { Text("-1s") }
                        OutlinedButton(
                            onClick = { positionMs = (positionMs + 1_000L).coerceAtMost(meta.durationMs) },
                            enabled = !isAutoExtracting && positionMs < meta.durationMs,
                        ) { Text("+1s") }
                        OutlinedButton(
                            onClick = { positionMs = (positionMs + 5_000L).coerceAtMost(meta.durationMs) },
                            enabled = !isAutoExtracting && positionMs < meta.durationMs,
                        ) {
                            Text("+5s")
                            Spacer(Modifier.width(4.dp))
                            Icon(Icons.Filled.FastForward, contentDescription = null, modifier = Modifier.size(16.dp))
                        }

                        Button(
                            onClick = {
                                scope.launch {
                                    isGrabbing = true
                                    val fullFrame = VideoFrameExtractor.extractFrame(
                                        context = context,
                                        uri = videoUri,
                                        positionMs = positionMs,
                                        highPrecision = true,
                                        maxDimension = settings.maxResolution.maxDimensionPx,
                                    )
                                    if (fullFrame != null) {
                                        try {
                                            val ok = onSaveFrame(fullFrame, positionMs, settings.outputFormat)
                                            if (ok) {
                                                savedCount++
                                                statusText = "Saved ${settings.outputFormat.extension.uppercase()} frame at ${formatVideoTimestamp(positionMs)} to \"$projectTitle\"."
                                            } else {
                                                statusText = "Could not save frame at ${formatVideoTimestamp(positionMs)}."
                                            }
                                        } finally {
                                            if (!fullFrame.isRecycled) fullFrame.recycle()
                                        }
                                    } else {
                                        statusText = "No decodable frame found at ${formatVideoTimestamp(positionMs)}."
                                    }
                                    isGrabbing = false
                                }
                            },
                            enabled = !isGrabbing && !isAutoExtracting,
                            modifier = Modifier.testTag("video_extractor_grab_frame_button"),
                        ) {
                            Icon(Icons.Filled.Camera, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (isGrabbing) "Saving…" else "Grab Frame")
                        }

                        if (onEditFrame != null && previewBitmap != null && previewBitmap?.isRecycled == false) {
                            FilledTonalButton(
                                onClick = {
                                    scope.launch {
                                        isGrabbing = true
                                        val fullFrame = VideoFrameExtractor.extractFrame(
                                            context = context,
                                            uri = videoUri,
                                            positionMs = positionMs,
                                            highPrecision = true,
                                            maxDimension = settings.maxResolution.maxDimensionPx,
                                        )
                                        isGrabbing = false
                                        if (fullFrame != null) {
                                            onEditFrame(fullFrame, positionMs)
                                        } else {
                                            statusText = "No decodable frame found at ${formatVideoTimestamp(positionMs)}."
                                        }
                                    }
                                },
                                enabled = !isGrabbing && !isAutoExtracting,
                                modifier = Modifier.testTag("video_extractor_edit_frame_button"),
                            ) {
                                Icon(Icons.Filled.AutoFixHigh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Edit Frame")
                            }
                        }
                    }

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
                                AUTO_EXTRACT_INTERVALS_MS.forEach { preset ->
                                    FilterChip(
                                        selected = settings.intervalMs == preset,
                                        onClick = { settings = settings.copy(intervalMs = preset) },
                                        enabled = !isAutoExtracting,
                                        label = { Text("${preset / 1_000L}s") },
                                        modifier = Modifier.testTag("video_auto_interval_$preset"),
                                    )
                                }
                                FilledTonalButton(
                                    onClick = {
                                        scope.launch {
                                            isAutoExtracting = true
                                            autoProgress = null
                                            val result = VideoFrameExtractor.extractUniqueFrames(
                                                context = context,
                                                uri = videoUri,
                                                durationMs = meta.durationMs,
                                                intervalMs = settings.intervalMs,
                                                maxFrames = settings.maxFrames,
                                                maxDimension = settings.maxResolution.maxDimensionPx,
                                                dHashThreshold = settings.sensitivity.dHashThreshold,
                                                cellRatioThreshold = settings.sensitivity.cellRatioThreshold,
                                                meanLumaThreshold = settings.sensitivity.meanLumaThreshold,
                                                onProgress = { prog -> autoProgress = prog },
                                                onFrameAccepted = { ts, bmp ->
                                                    val ok = onSaveFrame(bmp, ts, settings.outputFormat)
                                                    if (ok) savedCount++
                                                    ok
                                                },
                                            )
                                            autoProgress = result
                                            statusText = "Auto-extracted ${result.savedCount} step(s) (${result.skippedDuplicateCount} duplicate(s) skipped)."
                                            isAutoExtracting = false
                                        }
                                    },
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

                Text(
                    text = statusText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
