package com.example.capture

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class RedactionStyle(val label: String) {
    PIXELATE("Blur Mosaic"),
    SOLID_BAR("Solid Bar"),
}

enum class SensitiveKind(val label: String) {
    EMAIL("Email"),
    API_KEY_OR_TOKEN("Secret / Token"),
    CARD_NUMBER("Card Number"),
    PHONE("Phone"),
    IPV4("IP Address"),
}

data class NormalizedRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val width: Float get() = (right - left).coerceAtLeast(0f)
    val height: Float get() = (bottom - top).coerceAtLeast(0f)
}

data class OcrTextRegion(
    val text: String,
    val rect: NormalizedRect,
)

data class SensitiveMatch(
    val kind: SensitiveKind,
    val text: String,
    val rect: NormalizedRect,
)

data class OcrExtractionResult(
    val fullText: String,
    val lines: List<OcrTextRegion>,
    val sensitiveMatches: List<SensitiveMatch>,
    val suggestedHeadline: String?,
    val succeeded: Boolean,
    val errorMessage: String? = null,
    val words: List<OcrTextRegion> = emptyList(),
    val imageAspectRatio: Float = 9f / 16f,
)

data class RedactionResult(
    val bitmap: Bitmap,
    val redactedRegions: List<SensitiveMatch>,
    val ocrText: String,
)

object OcrAndRedactionEngine {

    private val EMAIL_REGEX = Regex("[a-zA-Z0-9._%+\\-]+@[a-zA-Z0-9.\\-]+\\.[a-zA-Z]{2,}")
    private val SECRET_PREFIX_REGEX = Regex(
        "\\b(?:sk-[a-zA-Z0-9_\\-]{12,}|AIza[0-9A-Za-z\\-_]{20,}|ghp_[a-zA-Z0-9]{16,}|gho_[a-zA-Z0-9]{16,}|xox[baprs]-[a-zA-Z0-9\\-]{12,}|eyJ[a-zA-Z0-9_\\-]{12,}\\.[a-zA-Z0-9_\\-]{8,})\\b",
    )
    private val BEARER_OR_KEY_VALUE_REGEX = Regex(
        "(?i)(?:bearer\\s+[a-zA-Z0-9._\\-]{12,}|(?:api[_\\-]?key|secret|token|password|passwd)\\s*[:=]\\s*\\S{4,})",
    )
    private val CARD_REGEX = Regex("\\b(?:\\d{4}[ \\-]?){3}\\d{1,7}\\b")
    private val PHONE_REGEX = Regex("(?:\\+?\\d{1,3}[\\s.\\-]?)?(?:\\(\\d{3}\\)|\\d{3})[\\s.\\-]\\d{3}[\\s.\\-]\\d{4}\\b")
    private val IPV4_REGEX = Regex("\\b(?:(?:25[0-5]|2[0-4]\\d|1?\\d?\\d)\\.){3}(?:25[0-5]|2[0-4]\\d|1?\\d?\\d)\\b")
    private val CLOCK_LINE_REGEX = Regex("^\\d{1,2}:\\d{2}(\\s?[APap][Mm])?$")

    /**
     * Pure Kotlin sensitive-text detector operating on OCR line bounding boxes.
     * Safe to run on JVM unit tests without ML Kit native binaries.
     */
    fun detectSensitiveRegions(lines: List<OcrTextRegion>): List<SensitiveMatch> {
        val matches = mutableListOf<SensitiveMatch>()
        val seenKeys = mutableSetOf<String>()

        for (line in lines) {
            val raw = line.text.trim()
            if (raw.isEmpty()) continue

            val kind = classifySensitiveText(raw) ?: continue
            val key = "${kind.name}|${raw.lowercase()}|${(line.rect.left * 100).roundToInt()}|${(line.rect.top * 100).roundToInt()}"
            if (seenKeys.add(key)) {
                matches.add(SensitiveMatch(kind = kind, text = raw, rect = line.rect))
            }
        }
        return matches
    }

    fun classifySensitiveText(text: String): SensitiveKind? {
        val candidate = text.trim()
        if (candidate.isEmpty()) return null
        return when {
            SECRET_PREFIX_REGEX.containsMatchIn(candidate) -> SensitiveKind.API_KEY_OR_TOKEN
            BEARER_OR_KEY_VALUE_REGEX.containsMatchIn(candidate) -> SensitiveKind.API_KEY_OR_TOKEN
            EMAIL_REGEX.containsMatchIn(candidate) -> SensitiveKind.EMAIL
            isLikelyCardNumber(candidate) -> SensitiveKind.CARD_NUMBER
            PHONE_REGEX.containsMatchIn(candidate) -> SensitiveKind.PHONE
            IPV4_REGEX.containsMatchIn(candidate) -> SensitiveKind.IPV4
            else -> null
        }
    }

    private fun isLikelyCardNumber(text: String): Boolean {
        val m = CARD_REGEX.find(text) ?: return false
        val digits = m.value.filter { it.isDigit() }
        return digits.length in 13..19
    }

    /**
     * Picks the first concise, human-readable line from OCR output as a suggested step headline.
     */
    fun suggestHeadlineFromOcr(fullText: String): String? {
        val lines = fullText.lineSequence()
            .map { it.trim().replace(Regex("\\s+"), " ") }
            .filter { it.length in 4..60 }
            .filter { !CLOCK_LINE_REGEX.matches(it) }
            .filter { line -> line.count { it.isLetter() } >= 3 }
            .filter { classifySensitiveText(it) == null }
        return lines.firstOrNull()
    }

    suspend fun recognizeFromFile(file: File, maxEdge: Int = 1600): OcrExtractionResult {
        val bitmap = withContext(Dispatchers.IO) {
            TutorialSlideTriage.decodeSampledBitmap(file, maxEdge)
        } ?: return OcrExtractionResult(
            fullText = "",
            lines = emptyList(),
            sensitiveMatches = emptyList(),
            suggestedHeadline = null,
            succeeded = false,
            errorMessage = "Unable to decode image file.",
        )
        return try {
            recognizeBitmap(bitmap)
        } finally {
            if (!bitmap.isRecycled) bitmap.recycle()
        }
    }

    suspend fun recognizeBitmap(bitmap: Bitmap): OcrExtractionResult = withContext(Dispatchers.Default) {
        val w = bitmap.width.coerceAtLeast(1).toFloat()
        val h = bitmap.height.coerceAtLeast(1).toFloat()
        try {
            val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            val visionText: Text = try {
                val inputImage = InputImage.fromBitmap(bitmap, 0)
                awaitMlKitText(recognizer, inputImage)
            } finally {
                runCatching { recognizer.close() }
            }

            val lineRegions = mutableListOf<OcrTextRegion>()
            val wordRegions = mutableListOf<OcrTextRegion>()
            for (block in visionText.textBlocks) {
                for (line in block.lines) {
                    val box = line.boundingBox ?: continue
                    val lineText = line.text.trim()
                    if (lineText.isEmpty()) continue
                    lineRegions.add(
                        OcrTextRegion(
                            text = lineText,
                            rect = NormalizedRect(
                                left = (box.left / w).coerceIn(0f, 1f),
                                top = (box.top / h).coerceIn(0f, 1f),
                                right = (box.right / w).coerceIn(0f, 1f),
                                bottom = (box.bottom / h).coerceIn(0f, 1f),
                            ),
                        ),
                    )
                    for (element in line.elements) {
                        val elBox = element.boundingBox ?: continue
                        val elText = element.text.trim()
                        if (elText.isEmpty()) continue
                        wordRegions.add(
                            OcrTextRegion(
                                text = elText,
                                rect = NormalizedRect(
                                    left = (elBox.left / w).coerceIn(0f, 1f),
                                    top = (elBox.top / h).coerceIn(0f, 1f),
                                    right = (elBox.right / w).coerceIn(0f, 1f),
                                    bottom = (elBox.bottom / h).coerceIn(0f, 1f),
                                ),
                            ),
                        )
                    }
                }
            }
            val fullText = visionText.text.trim()
            val sensitive = detectSensitiveRegions(lineRegions)
            OcrExtractionResult(
                fullText = fullText,
                lines = lineRegions,
                sensitiveMatches = sensitive,
                suggestedHeadline = suggestHeadlineFromOcr(fullText),
                succeeded = true,
                words = if (wordRegions.isNotEmpty()) wordRegions else lineRegions,
                imageAspectRatio = (w / h).coerceIn(0.25f, 4.0f),
            )
        } catch (t: Throwable) {
            OcrExtractionResult(
                fullText = "",
                lines = emptyList(),
                sensitiveMatches = emptyList(),
                suggestedHeadline = null,
                succeeded = false,
                errorMessage = t.message ?: "Offline OCR unavailable on this device.",
            )
        }
    }

    private suspend fun awaitMlKitText(
        recognizer: com.google.mlkit.vision.text.TextRecognizer,
        image: InputImage,
    ): Text = suspendCancellableCoroutine { cont ->
        recognizer.process(image)
            .addOnSuccessListener { result ->
                if (cont.isActive) cont.resume(result)
            }
            .addOnFailureListener { exc ->
                if (cont.isActive) cont.resumeWith(Result.failure(exc))
            }
            .addOnCanceledListener {
                if (cont.isActive) cont.cancel()
            }
    }

    /**
     * Runs offline OCR and applies redaction blocks to any detected sensitive regions.
     * Always returns a mutable copy when redactions are applied; otherwise returns the source bitmap.
     */
    suspend fun detectAndRedact(
        source: Bitmap,
        style: RedactionStyle = RedactionStyle.PIXELATE,
    ): RedactionResult = withContext(Dispatchers.Default) {
        val ocr = recognizeBitmap(source)
        if (!ocr.succeeded || ocr.sensitiveMatches.isEmpty()) {
            return@withContext RedactionResult(
                bitmap = source,
                redactedRegions = emptyList(),
                ocrText = ocr.fullText,
            )
        }
        val redacted = applyRedactionBoxes(
            source = source,
            rects = ocr.sensitiveMatches.map { it.rect },
            style = style,
        )
        RedactionResult(
            bitmap = redacted,
            redactedRegions = ocr.sensitiveMatches,
            ocrText = ocr.fullText,
        )
    }

    /**
     * Returns a new bitmap with all [rects] redacted using either a pixelated mosaic
     * or a solid dark bar. Padding expands each box slightly to avoid leaking edge glyphs.
     */
    fun applyRedactionBoxes(
        source: Bitmap,
        rects: List<NormalizedRect>,
        style: RedactionStyle = RedactionStyle.PIXELATE,
    ): Bitmap {
        if (rects.isEmpty()) return source.copy(Bitmap.Config.ARGB_8888, false)
        val output = source.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(output)
        val w = output.width
        val h = output.height

        val solidPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(18, 22, 30)
            this.style = Paint.Style.FILL
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(140, 255, 255, 255)
            this.style = Paint.Style.STROKE
            strokeWidth = max(1f, min(w, h) * 0.002f)
        }

        for (norm in rects) {
            val padX = (norm.width * 0.06f).coerceAtLeast(0.006f)
            val padY = (norm.height * 0.16f).coerceAtLeast(0.004f)
            val pxLeft = ((norm.left - padX) * w).roundToInt().coerceIn(0, (w - 2).coerceAtLeast(0))
            val pxTop = ((norm.top - padY) * h).roundToInt().coerceIn(0, (h - 2).coerceAtLeast(0))
            val pxRight = ((norm.right + padX) * w).roundToInt().coerceIn(pxLeft + 1, w)
            val pxBottom = ((norm.bottom + padY) * h).roundToInt().coerceIn(pxTop + 1, h)
            val dst = Rect(pxLeft, pxTop, pxRight, pxBottom)
            val dstF = RectF(dst)
            val radius = max(3f, min(dst.width(), dst.height()) * 0.18f)

            when (style) {
                RedactionStyle.SOLID_BAR -> {
                    canvas.drawRoundRect(dstF, radius, radius, solidPaint)
                }
                RedactionStyle.PIXELATE -> {
                    val cropW = dst.width().coerceAtLeast(1)
                    val cropH = dst.height().coerceAtLeast(1)
                    val blockW = max(3, (cropW / 14).coerceAtMost(18))
                    val blockH = max(2, (cropH / 4).coerceAtMost(10))
                    val region = Bitmap.createBitmap(output, dst.left, dst.top, cropW, cropH)
                    val tiny = Bitmap.createScaledBitmap(region, blockW, blockH, true)
                    val pixelated = Bitmap.createScaledBitmap(tiny, cropW, cropH, false)
                    canvas.drawBitmap(pixelated, null, dst, null)
                    canvas.drawRoundRect(dstF, radius, radius, borderPaint)
                    if (!pixelated.isRecycled) pixelated.recycle()
                    if (!tiny.isRecycled) tiny.recycle()
                    if (!region.isRecycled) region.recycle()
                }
            }
        }
        return output
    }
}
