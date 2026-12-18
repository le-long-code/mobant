package com.example.ui.camera

import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.NotFoundException
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer

class QrCodeAnalyzer(
    private val onQrDetected: (String) -> Unit,
) : ImageAnalysis.Analyzer {

    private val reader = MultiFormatReader().apply {
        setHints(
            mapOf(
                DecodeHintType.POSSIBLE_FORMATS to listOf(
                    BarcodeFormat.QR_CODE,
                    BarcodeFormat.DATA_MATRIX,
                    BarcodeFormat.AZTEC,
                ),
                DecodeHintType.TRY_HARDER to true,
            ),
        )
    }

    private var lastAnalyzedTimestampMs: Long = 0L

    override fun analyze(image: ImageProxy) {
        try {
            val now = System.currentTimeMillis()
            if (now - lastAnalyzedTimestampMs < 250L) {
                return
            }
            lastAnalyzedTimestampMs = now

            val plane = image.planes.firstOrNull() ?: return
            val buffer = plane.buffer
            val bytes = ByteArray(buffer.remaining())
            buffer.get(bytes)

            val width = image.width
            val height = image.height
            val rowStride = plane.rowStride

            val luminanceData = if (rowStride == width) {
                bytes
            } else {
                ByteArray(width * height).also { compact ->
                    for (row in 0 until height) {
                        val srcOffset = row * rowStride
                        val length = minOf(width, bytes.size - srcOffset)
                        if (length > 0) {
                            System.arraycopy(bytes, srcOffset, compact, row * width, length)
                        }
                    }
                }
            }

            val source = PlanarYUVLuminanceSource(
                luminanceData,
                width,
                height,
                0,
                0,
                width,
                height,
                false,
            )
            val bitmap = BinaryBitmap(HybridBinarizer(source))
            val result = reader.decodeWithState(bitmap)
            if (result.text.isNotBlank()) {
                onQrDetected(result.text)
            }
        } catch (_: NotFoundException) {
            // Normal frame without QR code.
        } catch (_: Exception) {
            // Ignore transient decode/buffer errors on dropped frames.
        } finally {
            reader.reset()
            image.close()
        }
    }
}
