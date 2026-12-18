package com.example.capture

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class VideoSourceMetadata(
    val uri: Uri,
    val displayName: String,
    val durationMs: Long,
    val width: Int,
    val height: Int,
) {
    val durationLabel: String
        get() = formatVideoTimestamp(durationMs)

    val resolutionLabel: String
        get() = if (width > 0 && height > 0) "${width}×${height}" else "Unknown"
}

data class VideoAutoExtractProgress(
    val sampledCount: Int,
    val totalSamples: Int,
    val savedCount: Int,
    val skippedDuplicateCount: Int,
)

object VideoFrameExtractor {

    private const val MAX_SCALED_PREVIEW_DIM = 960
    private const val MAX_AUTO_EXTRACT_DIM = 1920

    suspend fun inspectVideo(
        context: Context,
        uri: Uri,
        fallbackName: String = "Video",
    ): VideoSourceMetadata? = withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()
                ?.coerceAtLeast(0L)
                ?: return@withContext null
            val rawW = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                ?.toIntOrNull()
                ?: 0
            val rawH = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                ?.toIntOrNull()
                ?: 0
            val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                ?.toIntOrNull()
                ?: 0
            val (effectiveW, effectiveH) = if (rotation == 90 || rotation == 270) {
                rawH to rawW
            } else {
                rawW to rawH
            }
            VideoSourceMetadata(
                uri = uri,
                displayName = fallbackName,
                durationMs = durationMs,
                width = effectiveW,
                height = effectiveH,
            )
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    suspend fun extractFrame(
        context: Context,
        uri: Uri,
        positionMs: Long,
        highPrecision: Boolean = true,
        maxDimension: Int = if (highPrecision) MAX_AUTO_EXTRACT_DIM else MAX_SCALED_PREVIEW_DIM,
    ): Bitmap? = withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            val timeUs = positionMs.coerceAtLeast(0L) * 1_000L
            val option = if (highPrecision) {
                MediaMetadataRetriever.OPTION_CLOSEST
            } else {
                MediaMetadataRetriever.OPTION_CLOSEST_SYNC
            }
            val raw = retriever.getFrameAtTime(timeUs, option)
                ?: retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: return@withContext null
            scaleDownIfNeeded(raw, maxDimension)
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    suspend fun extractUniqueFrames(
        context: Context,
        uri: Uri,
        durationMs: Long,
        intervalMs: Long,
        maxFrames: Int = 30,
        maxDimension: Int = MAX_AUTO_EXTRACT_DIM,
        dHashThreshold: Int = PerceptualFrameHasher.CAMERA_DHASH_THRESHOLD,
        cellRatioThreshold: Double = PerceptualFrameHasher.CAMERA_CELL_RATIO_THRESHOLD,
        meanLumaThreshold: Double = PerceptualFrameHasher.CAMERA_MEAN_LUMA_THRESHOLD,
        onProgress: (VideoAutoExtractProgress) -> Unit = {},
        onFrameAccepted: suspend (timestampMs: Long, bitmap: Bitmap) -> Boolean,
    ): VideoAutoExtractProgress = withContext(Dispatchers.IO) {
        val safeInterval = intervalMs.coerceAtLeast(500L)
        val timestamps = buildSampleTimestamps(durationMs, safeInterval, maxFrames)
        if (timestamps.isEmpty()) {
            return@withContext VideoAutoExtractProgress(0, 0, 0, 0)
        }

        val retriever = MediaMetadataRetriever()
        var sampled = 0
        var saved = 0
        var skipped = 0
        var previousSignature: PerceptualSignature? = null

        try {
            retriever.setDataSource(context, uri)
            for (timestampMs in timestamps) {
                val timeUs = timestampMs * 1_000L
                val raw = retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST)
                    ?: retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                sampled++
                if (raw == null) {
                    onProgress(VideoAutoExtractProgress(sampled, timestamps.size, saved, skipped))
                    continue
                }
                val scaled = scaleDownIfNeeded(raw, maxDimension)
                try {
                    val sig = PerceptualFrameHasher.computeSignature(scaled)
                    val diff = PerceptualFrameHasher.compare(
                        previous = previousSignature,
                        current = sig,
                        dHashThreshold = dHashThreshold,
                        cellRatioThreshold = cellRatioThreshold,
                        meanLumaThreshold = meanLumaThreshold,
                    )
                    if (!diff.hasChanged) {
                        skipped++
                    } else if (onFrameAccepted(timestampMs, scaled)) {
                        previousSignature = sig
                        saved++
                    }
                } finally {
                    if (!scaled.isRecycled) {
                        scaled.recycle()
                    }
                }
                onProgress(VideoAutoExtractProgress(sampled, timestamps.size, saved, skipped))
            }
        } catch (_: Throwable) {
            // Return partial progress collected so far.
        } finally {
            runCatching { retriever.release() }
        }
        VideoAutoExtractProgress(sampled, timestamps.size, saved, skipped)
    }

    internal fun buildSampleTimestamps(
        durationMs: Long,
        intervalMs: Long,
        maxFrames: Int,
    ): List<Long> {
        if (durationMs <= 0L) return emptyList()
        val safeInterval = intervalMs.coerceAtLeast(500L)
        val result = mutableListOf<Long>()
        var current = 0L
        while (current <= durationMs && result.size < maxFrames) {
            result.add(current)
            current += safeInterval
        }
        if (result.isEmpty()) {
            result.add(0L)
        }
        return result
    }

    private fun scaleDownIfNeeded(source: Bitmap, maxDimension: Int): Bitmap {
        val largest = maxOf(source.width, source.height)
        if (largest <= maxDimension || maxDimension <= 0) {
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && source.config == Bitmap.Config.HARDWARE) {
                source.copy(Bitmap.Config.ARGB_8888, false).also { source.recycle() }
            } else {
                source
            }
        }
        val ratio = maxDimension.toFloat() / largest.toFloat()
        val targetW = (source.width * ratio).toInt().coerceAtLeast(1)
        val targetH = (source.height * ratio).toInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(source, targetW, targetH, true)
        if (scaled !== source) {
            source.recycle()
        }
        return scaled
    }
}

fun formatVideoTimestamp(positionMs: Long): String {
    val clamped = positionMs.coerceAtLeast(0L)
    val totalSeconds = clamped / 1_000L
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    val tenths = (clamped % 1_000L) / 100L
    return String.format(Locale.US, "%02d:%02d.%d", minutes, seconds, tenths)
}
