package com.example.capture

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import com.google.mlkit.common.MlKitException
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

sealed interface FaceDetectionResult {
    data class Success(val boxes: List<NormalizedRect>) : FaceDetectionResult
    data class ModelPending(val message: String) : FaceDetectionResult
    data class Failed(val message: String) : FaceDetectionResult
}

/**
 * Pure-Kotlin helpers + unbundled ML Kit Face Detection wrapper for [FramePipelineEngine].
 * Pure helper methods are safe to execute directly inside JVM/Robolectric unit tests.
 */
object FramePipelineDetectors {

    private const val FACE_DETECT_MAX_EDGE_PX = 720
    private const val QR_DETECT_MAX_EDGE_PX = 960
    private const val SAMPLE_GRID_SIZE = 64

    @Volatile
    private var cachedFaceDetector: com.google.mlkit.vision.face.FaceDetector? = null

    private fun getOrCreateFaceDetector(): com.google.mlkit.vision.face.FaceDetector? {
        cachedFaceDetector?.let { return it }
        return synchronized(this) {
            cachedFaceDetector ?: runCatching {
                FaceDetection.getClient(
                    FaceDetectorOptions.Builder()
                        .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                        .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_NONE)
                        .setContourMode(FaceDetectorOptions.CONTOUR_MODE_NONE)
                        .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_NONE)
                        .setMinFaceSize(0.08f)
                        .build(),
                )
            }.getOrNull().also { created ->
                cachedFaceDetector = created
            }
        }
    }

    suspend fun detectFaces(bitmap: Bitmap): FaceDetectionResult = withContext(Dispatchers.Default) {
        if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) {
            return@withContext FaceDetectionResult.Success(emptyList())
        }
        val detector = getOrCreateFaceDetector()
            ?: return@withContext FaceDetectionResult.ModelPending("Face detector unavailable on this device")
        val scaled = resizeBitmapIfNeeded(bitmap, FACE_DETECT_MAX_EDGE_PX)
        val input = scaled ?: bitmap
        try {
            val image = InputImage.fromBitmap(input, 0)
            val widthF = input.width.toFloat().coerceAtLeast(1f)
            val heightF = input.height.toFloat().coerceAtLeast(1f)
            suspendCancellableCoroutine<FaceDetectionResult> { cont ->
                detector.process(image)
                    .addOnSuccessListener { faces ->
                        val boxes = faces.mapNotNull { face ->
                            val b = face.boundingBox
                            val left = (b.left / widthF).coerceIn(0f, 1f)
                            val top = (b.top / heightF).coerceIn(0f, 1f)
                            val right = (b.right / widthF).coerceIn(0f, 1f)
                            val bottom = (b.bottom / heightF).coerceIn(0f, 1f)
                            if (right > left && bottom > top) {
                                NormalizedRect(left, top, right, bottom)
                            } else {
                                null
                            }
                        }
                        if (cont.isActive) cont.resume(FaceDetectionResult.Success(boxes))
                    }
                    .addOnFailureListener { error ->
                        val isPending = (error is MlKitException && (
                            error.errorCode == MlKitException.UNAVAILABLE ||
                                error.errorCode == MlKitException.NOT_FOUND
                            )) || error.message?.contains("model", ignoreCase = true) == true
                        val result = if (isPending) {
                            FaceDetectionResult.ModelPending("Face model downloading via Play Services")
                        } else {
                            FaceDetectionResult.Failed(error.message ?: "Face detection failed")
                        }
                        if (cont.isActive) cont.resume(result)
                    }
            }
        } finally {
            if (scaled != null && !scaled.isRecycled) {
                scaled.recycle()
            }
        }
    }

    /**
     * Filters normalized boxes to those covering at least [minAreaPercent] of the frame (`0..100`).
     */
    fun filterFacesByArea(
        boxes: List<NormalizedRect>,
        minAreaPercent: Float,
    ): List<NormalizedRect> {
        val threshold = (minAreaPercent.coerceIn(0f, 100f)) / 100f
        return boxes.filter { box ->
            val area = box.width * box.height
            area >= threshold
        }
    }

    /**
     * Returns a new bitmap with pixelate mosaic applied over each normalized face box.
     * Caller owns the returned bitmap when it differs from [source].
     */
    fun applyFaceBlurBoxes(
        source: Bitmap,
        boxes: List<NormalizedRect>,
        paddingFraction: Float = 0.08f,
    ): Bitmap {
        if (boxes.isEmpty()) return source
        val padded = boxes.map { b ->
            val padX = b.width * paddingFraction
            val padY = b.height * paddingFraction
            NormalizedRect(
                left = (b.left - padX).coerceIn(0f, 1f),
                top = (b.top - padY).coerceIn(0f, 1f),
                right = (b.right + padX).coerceIn(0f, 1f),
                bottom = (b.bottom + padY).coerceIn(0f, 1f),
            )
        }
        return OcrAndRedactionEngine.applyRedactionBoxes(
            source = source,
            rects = padded,
            style = RedactionStyle.PIXELATE,
        )
    }

    /**
     * Returns a newly scaled bitmap if `max(width, height) > maxEdgePx`, or `null` if no resize needed.
     */
    fun resizeBitmapIfNeeded(source: Bitmap, maxEdgePx: Int): Bitmap? {
        val safeMax = maxEdgePx.coerceAtLeast(64)
        val longEdge = max(source.width, source.height)
        if (longEdge <= safeMax) return null
        val scale = safeMax.toFloat() / longEdge.toFloat()
        val targetW = (source.width * scale).roundToInt().coerceAtLeast(1)
        val targetH = (source.height * scale).roundToInt().coerceAtLeast(1)
        return runCatching {
            Bitmap.createScaledBitmap(source, targetW, targetH, true)
        }.getOrNull()
    }

    /**
     * Fast mean luma estimate (`0..255`) using a coarse sampled grid.
     */
    fun computeMeanLuma(bitmap: Bitmap): Int {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 0 || h <= 0) return 0
        val stepX = max(1, w / SAMPLE_GRID_SIZE)
        val stepY = max(1, h / SAMPLE_GRID_SIZE)
        var sum = 0L
        var count = 0L
        var y = 0
        while (y < h) {
            var x = 0
            while (x < w) {
                val px = bitmap.getPixel(x, y)
                val r = (px ushr 16) and 0xFF
                val g = (px ushr 8) and 0xFF
                val b = px and 0xFF
                sum += (r * 299 + g * 587 + b * 114) / 1000
                count++
                x += stepX
            }
            y += stepY
        }
        return if (count == 0L) 0 else (sum / count).toInt().coerceIn(0, 255)
    }

    /**
     * Fast sharpness score (`0..100`) derived from average horizontal+vertical luma gradients
     * on a coarse grid. Uniform/blurred frames score low; crisp UI/text frames score higher.
     */
    fun computeSharpnessScore(bitmap: Bitmap): Int {
        val w = bitmap.width
        val h = bitmap.height
        if (w < 4 || h < 4) return 0
        val gridW = min(SAMPLE_GRID_SIZE, w)
        val gridH = min(SAMPLE_GRID_SIZE, h)
        val small = Bitmap.createScaledBitmap(bitmap, gridW, gridH, true)
        return try {
            val luma = IntArray(gridW * gridH)
            val pixels = IntArray(gridW * gridH)
            small.getPixels(pixels, 0, gridW, 0, 0, gridW, gridH)
            for (i in pixels.indices) {
                val px = pixels[i]
                val r = (px ushr 16) and 0xFF
                val g = (px ushr 8) and 0xFF
                val b = px and 0xFF
                luma[i] = (r * 299 + g * 587 + b * 114) / 1000
            }
            var edgeSum = 0L
            var count = 0L
            for (y in 0 until gridH - 1) {
                val row = y * gridW
                for (x in 0 until gridW - 1) {
                    val c = luma[row + x]
                    val dx = abs(luma[row + x + 1] - c)
                    val dy = abs(luma[row + gridW + x] - c)
                    edgeSum += dx + dy
                    count++
                }
            }
            if (count == 0L) 0 else ((edgeSum.toFloat() / count.toFloat()) * 2.5f).roundToInt().coerceIn(0, 100)
        } finally {
            if (small !== bitmap && !small.isRecycled) {
                small.recycle()
            }
        }
    }

    /**
     * Checks a downscaled copy of [bitmap] for a QR/Barcode payload using bundled ZXing.
     */
    fun detectQrPayload(bitmap: Bitmap): String? {
        if (bitmap.isRecycled || bitmap.width < 16 || bitmap.height < 16) return null
        val scaled = resizeBitmapIfNeeded(bitmap, QR_DETECT_MAX_EDGE_PX)
        val target = scaled ?: bitmap
        return try {
            val w = target.width
            val h = target.height
            val pixels = IntArray(w * h)
            target.getPixels(pixels, 0, w, 0, 0, w, h)
            val source = RGBLuminanceSource(w, h, pixels)
            val binary = BinaryBitmap(HybridBinarizer(source))
            val hints = mapOf(DecodeHintType.TRY_HARDER to false)
            runCatching { MultiFormatReader().decode(binary, hints).text }.getOrNull()
        } finally {
            if (scaled != null && !scaled.isRecycled) {
                scaled.recycle()
            }
        }
    }
}
