package com.example.capture

import java.util.Locale
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Status values persisted on [com.example.data.local.TutorialStepEntity.subjectCutoutStatus].
 */
object SubjectCutoutStatus {
    const val NONE = ""
    const val DONE = "DONE"
    const val EMPTY = "EMPTY"
    const val MODEL_PENDING = "MODEL_PENDING"
    const val FAILED = "FAILED"
}

/**
 * Normalized 2D vertex used to describe an extracted subject's simplified silhouette/zone shape.
 */
data class CutoutPoint(
    val x: Float,
    val y: Float,
)

/**
 * Configuration governing strict confidence thresholding and stray-text edge suppression
 * during multi-subject segmentation.
 */
data class SubjectCutoutConfig(
    val confidenceThreshold: Float = DEFAULT_CONFIDENCE_THRESHOLD,
    val dropStrayEdgeSubjects: Boolean = true,
    val edgeMarginFraction: Float = DEFAULT_EDGE_MARGIN,
    val minAreaFraction: Float = DEFAULT_MIN_AREA_FRACTION,
    val pruneOcrTextOverlap: Boolean = true,
    val maxOcrOverlapFraction: Float = DEFAULT_MAX_OCR_OVERLAP,
    val webpMode: CutoutWebpMode = CutoutWebpMode.LOSSLESS,
) {
    fun normalized(): SubjectCutoutConfig = copy(
        confidenceThreshold = confidenceThreshold.coerceIn(MIN_CONFIDENCE_THRESHOLD, MAX_CONFIDENCE_THRESHOLD),
        edgeMarginFraction = edgeMarginFraction.coerceIn(0f, 0.25f),
        minAreaFraction = minAreaFraction.coerceIn(0.001f, 0.25f),
        maxOcrOverlapFraction = maxOcrOverlapFraction.coerceIn(0.10f, 0.95f),
    )

    companion object {
        const val MIN_CONFIDENCE_THRESHOLD = 0.40f
        const val MAX_CONFIDENCE_THRESHOLD = 0.90f
        const val DEFAULT_CONFIDENCE_THRESHOLD = 0.60f
        const val DEFAULT_EDGE_MARGIN = 0.04f
        const val DEFAULT_MIN_AREA_FRACTION = 0.012f
        const val DEFAULT_MAX_OCR_OVERLAP = 0.45f
    }
}

/**
 * WebP encoding preset for transparent subject cutout exports.
 */
enum class CutoutWebpMode(
    val label: String,
    val shortLabel: String,
    val quality: Int,
    val isLossless: Boolean,
) {
    LOSSLESS(label = "Lossless WebP", shortLabel = "Lossless", quality = 100, isLossless = true),
    LOSSY_90(label = "WebP 90%", shortLabel = "90%", quality = 90, isLossless = false),
    LOSSY_80(label = "WebP 80%", shortLabel = "80%", quality = 80, isLossless = false),
}

/**
 * Pure-Kotlin result of evaluating one subject confidence mask against [SubjectCutoutConfig].
 */
data class CutoutMaskEvaluation(
    val accepted: Boolean,
    val rejectReason: String? = null,
    val foregroundPixelCount: Int,
    val areaFraction: Float,
    val meanConfidence: Float,
    val peakConfidence: Float,
    val cropRectPx: PixelCropRect?,
    val normBounds: NormalizedRect?,
    val alphaBytes: ByteArray?,
    val contourPoints: List<CutoutPoint> = emptyList(),
)

/**
 * Persisted metadata for a single extracted subject cutout attached to a slide.
 */
data class SubjectCutoutRecord(
    val id: String,
    val subjectIndex: Int,
    val imageRelativePath: String,
    val normBounds: NormalizedRect,
    val cropRectPx: PixelCropRect,
    val sourceWidth: Int,
    val sourceHeight: Int,
    val areaFraction: Float,
    val meanConfidence: Float,
    val peakConfidence: Float,
    val thresholdUsed: Float,
    val contourPoints: List<CutoutPoint> = emptyList(),
)

data class SubjectCutoutBatchSummary(
    val processedCount: Int,
    val slidesWithCutouts: Int,
    val totalCutoutsSaved: Int,
    val droppedStrayCount: Int,
    val emptyCount: Int,
    val skippedCount: Int,
    val failedCount: Int,
    val modelPendingCount: Int,
    val cancelled: Boolean,
)

/**
 * Pure-Kotlin math, stray-edge filtering, simplified silhouette contour extraction,
 * filename sanitization, and dependency-free JSON/compact serialization for Subject Cutouts.
 * Kept strictly Android-free so JVM unit tests execute reliably without mocks or an emulator.
 */
object SubjectCutoutMath {

    private const val RECORD_SEP = "\n"
    private const val FIELD_SEP = "|"
    private const val POINT_SEP = ";"
    private const val COORD_SEP = ","
    private const val CONTOUR_ROWS = 14
    private const val MAX_EDGE_THICKNESS_AREA = 0.035f

    /**
     * Evaluates a row-major float confidence mask (`width * height` entries in `0f..1f`)
     * positioned inside the full source image at `[startX, startY]`, applying strict
     * thresholding (`>= config.confidenceThreshold`), tight bounding-box computation,
     * stray edge-text suppression, minimum-area check, and optional OCR overlap pruning.
     */
    fun evaluateMask(
        confidences: FloatArray,
        maskWidth: Int,
        maskHeight: Int,
        startX: Int,
        startY: Int,
        sourceWidth: Int,
        sourceHeight: Int,
        config: SubjectCutoutConfig = SubjectCutoutConfig(),
        ocrWordRects: List<NormalizedRect> = emptyList(),
    ): CutoutMaskEvaluation {
        val cfg = config.normalized()
        if (maskWidth <= 0 || maskHeight <= 0 || sourceWidth <= 0 || sourceHeight <= 0 ||
            confidences.size < maskWidth * maskHeight
        ) {
            return CutoutMaskEvaluation(
                accepted = false,
                rejectReason = "invalid_mask",
                foregroundPixelCount = 0,
                areaFraction = 0f,
                meanConfidence = 0f,
                peakConfidence = 0f,
                cropRectPx = null,
                normBounds = null,
                alphaBytes = null,
            )
        }

        val threshold = cfg.confidenceThreshold
        val featherRange = 0.08f
        var minX = maskWidth
        var minY = maskHeight
        var maxX = -1
        var maxY = -1
        var fgCount = 0
        var confSum = 0.0
        var peakConf = 0f

        for (y in 0 until maskHeight) {
            val rowOffset = y * maskWidth
            for (x in 0 until maskWidth) {
                val c = confidences[rowOffset + x].coerceIn(0f, 1f)
                if (c >= threshold) {
                    fgCount++
                    confSum += c
                    if (c > peakConf) peakConf = c
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }

        val totalSourcePixels = (sourceWidth.toLong() * sourceHeight.toLong()).coerceAtLeast(1L)
        if (fgCount == 0 || maxX < minX || maxY < minY) {
            return CutoutMaskEvaluation(
                accepted = false,
                rejectReason = "below_threshold",
                foregroundPixelCount = 0,
                areaFraction = 0f,
                meanConfidence = 0f,
                peakConfidence = peakConf,
                cropRectPx = null,
                normBounds = null,
                alphaBytes = null,
            )
        }

        val absLeft = (startX + minX).coerceIn(0, sourceWidth - 1)
        val absTop = (startY + minY).coerceIn(0, sourceHeight - 1)
        val absRight = (startX + maxX + 1).coerceIn(absLeft + 1, sourceWidth)
        val absBottom = (startY + maxY + 1).coerceIn(absTop + 1, sourceHeight)
        val cropW = (absRight - absLeft).coerceAtLeast(1)
        val cropH = (absBottom - absTop).coerceAtLeast(1)
        val cropRect = PixelCropRect(left = absLeft, top = absTop, width = cropW, height = cropH)
        val normBounds = NormalizedRect(
            left = (absLeft.toFloat() / sourceWidth.toFloat()).coerceIn(0f, 1f),
            top = (absTop.toFloat() / sourceHeight.toFloat()).coerceIn(0f, 1f),
            right = (absRight.toFloat() / sourceWidth.toFloat()).coerceIn(0f, 1f),
            bottom = (absBottom.toFloat() / sourceHeight.toFloat()).coerceIn(0f, 1f),
        )

        val areaFraction = (fgCount.toDouble() / totalSourcePixels.toDouble()).toFloat().coerceIn(0f, 1f)
        val meanConfidence = (confSum / fgCount.toDouble()).toFloat().coerceIn(0f, 1f)

        if (areaFraction < cfg.minAreaFraction) {
            return CutoutMaskEvaluation(
                accepted = false,
                rejectReason = "too_small",
                foregroundPixelCount = fgCount,
                areaFraction = areaFraction,
                meanConfidence = meanConfidence,
                peakConfidence = peakConf,
                cropRectPx = cropRect,
                normBounds = normBounds,
                alphaBytes = null,
            )
        }

        if (cfg.dropStrayEdgeSubjects && isStrayEdgeSubject(normBounds, areaFraction, cfg.edgeMarginFraction)) {
            return CutoutMaskEvaluation(
                accepted = false,
                rejectReason = "stray_edge",
                foregroundPixelCount = fgCount,
                areaFraction = areaFraction,
                meanConfidence = meanConfidence,
                peakConfidence = peakConf,
                cropRectPx = cropRect,
                normBounds = normBounds,
                alphaBytes = null,
            )
        }

        if (cfg.pruneOcrTextOverlap && ocrWordRects.isNotEmpty()) {
            val overlap = computeOcrOverlapFraction(normBounds, ocrWordRects)
            if (overlap >= cfg.maxOcrOverlapFraction) {
                return CutoutMaskEvaluation(
                    accepted = false,
                    rejectReason = "ocr_text_overlap",
                    foregroundPixelCount = fgCount,
                    areaFraction = areaFraction,
                    meanConfidence = meanConfidence,
                    peakConfidence = peakConf,
                    cropRectPx = cropRect,
                    normBounds = normBounds,
                    alphaBytes = null,
                )
            }
        }

        // Build cropped alpha map aligned to [cropRect] with soft antialiasing right above threshold.
        val alphaBytes = ByteArray(cropW * cropH)
        for (cy in 0 until cropH) {
            val srcY = (absTop + cy) - startY
            if (srcY !in 0 until maskHeight) continue
            val srcRow = srcY * maskWidth
            val dstRow = cy * cropW
            for (cx in 0 until cropW) {
                val srcX = (absLeft + cx) - startX
                if (srcX !in 0 until maskWidth) continue
                val c = confidences[srcRow + srcX].coerceIn(0f, 1f)
                val alpha = when {
                    c < threshold -> 0
                    c >= threshold + featherRange -> 255
                    else -> {
                        val t = ((c - threshold) / featherRange).coerceIn(0f, 1f)
                        (t * 255f).roundToInt().coerceIn(0, 255)
                    }
                }
                alphaBytes[dstRow + cx] = alpha.toByte()
            }
        }

        val contour = extractSimplifiedContour(
            alphaBytes = alphaBytes,
            cropWidth = cropW,
            cropHeight = cropH,
            offsetLeft = absLeft,
            offsetTop = absTop,
            sourceWidth = sourceWidth,
            sourceHeight = sourceHeight,
            maxRows = CONTOUR_ROWS,
        )

        return CutoutMaskEvaluation(
            accepted = true,
            foregroundPixelCount = fgCount,
            areaFraction = areaFraction,
            meanConfidence = meanConfidence,
            peakConfidence = peakConf,
            cropRectPx = cropRect,
            normBounds = normBounds,
            alphaBytes = alphaBytes,
            contourPoints = contour,
        )
    }

    /**
     * Drops small or thin subject blobs that hug the outer frame borders (typical of
     * stray slide captions, watermarks, corner logos, or status-bar text fragments).
     */
    fun isStrayEdgeSubject(
        bounds: NormalizedRect,
        areaFraction: Float,
        edgeMargin: Float,
    ): Boolean {
        val margin = edgeMargin.coerceIn(0f, 0.25f)
        if (margin <= 0f) return false
        val touchesLeft = bounds.left <= margin
        val touchesRight = bounds.right >= 1f - margin
        val touchesTop = bounds.top <= margin
        val touchesBottom = bounds.bottom >= 1f - margin
        val nearAnyEdge = touchesLeft || touchesRight || touchesTop || touchesBottom
        if (!nearAnyEdge) return false

        val entirelyInEdgeBand =
            bounds.right <= margin * 3f ||
                bounds.left >= 1f - margin * 3f ||
                bounds.bottom <= margin * 3f ||
                bounds.top >= 1f - margin * 3f

        if (entirelyInEdgeBand && areaFraction < 0.08f) return true

        val aspect = if (bounds.height > 0.0001f) bounds.width / bounds.height else 10f
        val isThinStrip = (aspect > 4.5f || aspect < 0.22f) && areaFraction < MAX_EDGE_THICKNESS_AREA
        if (isThinStrip) return true

        return areaFraction < MAX_EDGE_THICKNESS_AREA && entirelyInEdgeBand
    }

    /**
     * Estimates how much of [subjectBounds] is covered by the union/sum (capped at 1.0)
     * of intersecting OCR word rectangles. High coverage strongly indicates a text banner
     * or stray label rather than a person silhouette.
     */
    fun computeOcrOverlapFraction(
        subjectBounds: NormalizedRect,
        ocrWordRects: List<NormalizedRect>,
    ): Float {
        val subjectArea = subjectBounds.width * subjectBounds.height
        if (subjectArea <= 0.00001f || ocrWordRects.isEmpty()) return 0f
        var coveredArea = 0f
        for (word in ocrWordRects) {
            val ixLeft = max(subjectBounds.left, word.left)
            val ixTop = max(subjectBounds.top, word.top)
            val ixRight = min(subjectBounds.right, word.right)
            val ixBottom = min(subjectBounds.bottom, word.bottom)
            if (ixRight > ixLeft && ixBottom > ixTop) {
                coveredArea += (ixRight - ixLeft) * (ixBottom - ixTop)
            }
        }
        return (coveredArea / subjectArea).coerceIn(0f, 1f)
    }

    /**
     * Samples the left/right silhouette hull across horizontal bands to build a compact
     * closed polygon in normalized `[0..1]` slide coordinates for Canvas overlay drawing.
     */
    fun extractSimplifiedContour(
        alphaBytes: ByteArray,
        cropWidth: Int,
        cropHeight: Int,
        offsetLeft: Int,
        offsetTop: Int,
        sourceWidth: Int,
        sourceHeight: Int,
        maxRows: Int = CONTOUR_ROWS,
    ): List<CutoutPoint> {
        if (cropWidth <= 0 || cropHeight <= 0 || sourceWidth <= 0 || sourceHeight <= 0) {
            return emptyList()
        }
        val bands = maxRows.coerceIn(4, 32).coerceAtMost(cropHeight)
        val bandHeight = max(1, ceil(cropHeight.toFloat() / bands.toFloat()).toInt())
        val leftSide = mutableListOf<CutoutPoint>()
        val rightSide = mutableListOf<CutoutPoint>()

        var y = 0
        while (y < cropHeight) {
            val yEnd = min(cropHeight, y + bandHeight)
            var minX = cropWidth
            var maxX = -1
            var midY = (y + yEnd - 1) / 2
            var foundAny = false
            for (row in y until yEnd) {
                val base = row * cropWidth
                for (x in 0 until cropWidth) {
                    val a = alphaBytes[base + x].toInt() and 0xFF
                    if (a > 0) {
                        foundAny = true
                        if (x < minX) minX = x
                        if (x > maxX) maxX = x
                        midY = row
                    }
                }
            }
            if (foundAny && maxX >= minX) {
                val ny = ((offsetTop + midY).toFloat() / sourceHeight.toFloat()).coerceIn(0f, 1f)
                val nxL = ((offsetLeft + minX).toFloat() / sourceWidth.toFloat()).coerceIn(0f, 1f)
                val nxR = ((offsetLeft + maxX + 1).toFloat() / sourceWidth.toFloat()).coerceIn(0f, 1f)
                leftSide.add(CutoutPoint(nxL, ny))
                rightSide.add(CutoutPoint(nxR, ny))
            }
            y += bandHeight
        }
        return if (leftSide.isEmpty()) emptyList() else leftSide + rightSide.asReversed()
    }

    /**
     * Generates a clean, filesystem-safe ZIP entry path for a transparent WebP cutout.
     */
    fun sanitizeCutoutEntryName(
        displayNumber: Int,
        subjectNumber: Int,
        sourceNameWithoutExtension: String,
    ): String {
        val safeBase = sourceNameWithoutExtension
            .trim()
            .lowercase(Locale.US)
            .replace(Regex("[^a-z0-9_\\-]"), "_")
            .trim('_')
            .take(28)
            .ifEmpty { "slide" }
        val stepPart = String.format(Locale.US, "step_%02d", displayNumber.coerceAtLeast(1))
        val subjectPart = String.format(Locale.US, "subject_%02d", subjectNumber.coerceAtLeast(1))
        return "images/${stepPart}_${subjectPart}_${safeBase}.webp"
    }

    /**
     * Dependency-free compact serializer for Room persistence (`TutorialStepEntity.subjectCutoutsJson`),
     * safe to invoke inside plain JVM unit tests without Robolectric or `org.json` stubs.
     */
    fun encodeCutoutRecords(records: List<SubjectCutoutRecord>): String {
        if (records.isEmpty()) return ""
        return records.joinToString(RECORD_SEP) { rec ->
            val cleanPath = rec.imageRelativePath.replace(FIELD_SEP, "_").replace(RECORD_SEP, "")
            val cleanId = rec.id.replace(FIELD_SEP, "_").replace(RECORD_SEP, "")
            val contourStr = rec.contourPoints.joinToString(POINT_SEP) { pt ->
                "${fmt(pt.x)}$COORD_SEP${fmt(pt.y)}"
            }
            listOf(
                cleanId,
                rec.subjectIndex.toString(),
                cleanPath,
                fmt(rec.normBounds.left),
                fmt(rec.normBounds.top),
                fmt(rec.normBounds.right),
                fmt(rec.normBounds.bottom),
                rec.cropRectPx.left.toString(),
                rec.cropRectPx.top.toString(),
                rec.cropRectPx.width.toString(),
                rec.cropRectPx.height.toString(),
                rec.sourceWidth.toString(),
                rec.sourceHeight.toString(),
                fmt(rec.areaFraction),
                fmt(rec.meanConfidence),
                fmt(rec.peakConfidence),
                fmt(rec.thresholdUsed),
                contourStr,
            ).joinToString(FIELD_SEP)
        }
    }

    fun decodeCutoutRecords(raw: String): List<SubjectCutoutRecord> {
        if (raw.isBlank()) return emptyList()
        return raw.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .mapNotNull { line ->
                val parts = line.split(FIELD_SEP)
                if (parts.size < 17) return@mapNotNull null
                val left = parts[3].toFloatOrNull() ?: return@mapNotNull null
                val top = parts[4].toFloatOrNull() ?: return@mapNotNull null
                val right = parts[5].toFloatOrNull() ?: return@mapNotNull null
                val bottom = parts[6].toFloatOrNull() ?: return@mapNotNull null
                val cropL = parts[7].toIntOrNull() ?: return@mapNotNull null
                val cropT = parts[8].toIntOrNull() ?: return@mapNotNull null
                val cropW = parts[9].toIntOrNull() ?: return@mapNotNull null
                val cropH = parts[10].toIntOrNull() ?: return@mapNotNull null
                val srcW = parts[11].toIntOrNull() ?: return@mapNotNull null
                val srcH = parts[12].toIntOrNull() ?: return@mapNotNull null
                val area = parts[13].toFloatOrNull() ?: return@mapNotNull null
                val meanConf = parts[14].toFloatOrNull() ?: return@mapNotNull null
                val peakConf = parts[15].toFloatOrNull() ?: return@mapNotNull null
                val threshold = parts[16].toFloatOrNull() ?: SubjectCutoutConfig.DEFAULT_CONFIDENCE_THRESHOLD
                val contour = parts.getOrNull(17)
                    ?.takeIf { it.isNotBlank() }
                    ?.split(POINT_SEP)
                    ?.mapNotNull { pair ->
                        val xy = pair.split(COORD_SEP)
                        if (xy.size != 2) return@mapNotNull null
                        val px = xy[0].toFloatOrNull() ?: return@mapNotNull null
                        val py = xy[1].toFloatOrNull() ?: return@mapNotNull null
                        CutoutPoint(px.coerceIn(0f, 1f), py.coerceIn(0f, 1f))
                    }
                    .orEmpty()
                SubjectCutoutRecord(
                    id = parts[0],
                    subjectIndex = parts[1].toIntOrNull() ?: 1,
                    imageRelativePath = parts[2],
                    normBounds = NormalizedRect(
                        left = left.coerceIn(0f, 1f),
                        top = top.coerceIn(0f, 1f),
                        right = right.coerceIn(0f, 1f),
                        bottom = bottom.coerceIn(0f, 1f),
                    ),
                    cropRectPx = PixelCropRect(cropL, cropT, max(1, cropW), max(1, cropH)),
                    sourceWidth = max(1, srcW),
                    sourceHeight = max(1, srcH),
                    areaFraction = area.coerceIn(0f, 1f),
                    meanConfidence = meanConf.coerceIn(0f, 1f),
                    peakConfidence = peakConf.coerceIn(0f, 1f),
                    thresholdUsed = threshold.coerceIn(0f, 1f),
                    contourPoints = contour,
                )
            }
            .toList()
    }

    private fun fmt(value: Float): String = String.format(Locale.US, "%.4f", value)
}
