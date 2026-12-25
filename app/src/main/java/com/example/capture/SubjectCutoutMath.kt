package com.example.capture

import java.util.Locale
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
 * Configuration governing strict confidence thresholding, morphological cleanup, crop padding,
 * and stray-text edge suppression during multi-subject segmentation.
 */
data class SubjectCutoutConfig(
    val confidenceThreshold: Float = DEFAULT_CONFIDENCE_THRESHOLD,
    val dropStrayEdgeSubjects: Boolean = true,
    val edgeMarginFraction: Float = DEFAULT_EDGE_MARGIN,
    val minAreaFraction: Float = DEFAULT_MIN_AREA_FRACTION,
    val pruneOcrTextOverlap: Boolean = true,
    val maxOcrOverlapFraction: Float = DEFAULT_MAX_OCR_OVERLAP,
    val webpMode: CutoutWebpMode = CutoutWebpMode.LOSSLESS,
    val cropPaddingPx: Int = DEFAULT_CROP_PADDING_PX,
    val featherRange: Float = DEFAULT_FEATHER_RANGE,
    val erodeIterations: Int = DEFAULT_ERODE_ITERATIONS,
    val despeckle: Boolean = true,
) {
    fun normalized(): SubjectCutoutConfig = copy(
        confidenceThreshold = confidenceThreshold.coerceIn(MIN_CONFIDENCE_THRESHOLD, MAX_CONFIDENCE_THRESHOLD),
        edgeMarginFraction = edgeMarginFraction.coerceIn(0f, 0.25f),
        minAreaFraction = minAreaFraction.coerceIn(0.001f, 0.25f),
        maxOcrOverlapFraction = maxOcrOverlapFraction.coerceIn(0.10f, 0.95f),
        cropPaddingPx = cropPaddingPx.coerceIn(MIN_CROP_PADDING_PX, MAX_CROP_PADDING_PX),
        featherRange = featherRange.coerceIn(0f, MAX_FEATHER_RANGE),
        erodeIterations = erodeIterations.coerceIn(0, MAX_ERODE_ITERATIONS),
    )

    companion object {
        const val MIN_CONFIDENCE_THRESHOLD = 0.40f
        const val MAX_CONFIDENCE_THRESHOLD = 0.90f
        const val DEFAULT_CONFIDENCE_THRESHOLD = 0.60f
        const val DEFAULT_EDGE_MARGIN = 0.04f
        const val DEFAULT_MIN_AREA_FRACTION = 0.012f
        const val DEFAULT_MAX_OCR_OVERLAP = 0.45f
        const val MIN_CROP_PADDING_PX = 0
        const val MAX_CROP_PADDING_PX = 24
        const val DEFAULT_CROP_PADDING_PX = 4
        const val DEFAULT_FEATHER_RANGE = 0.08f
        const val MAX_FEATHER_RANGE = 0.25f
        const val DEFAULT_ERODE_ITERATIONS = 0
        const val MAX_ERODE_ITERATIONS = 3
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
    val ocrOverlapFraction: Float = 0f,
    val cropPaddingPx: Int = 0,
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
    val label: String = "",
    val scaleToOriginal: Float = 1f,
    val originalWidth: Int = sourceWidth,
    val originalHeight: Int = sourceHeight,
    val cropPaddingPx: Int = 0,
)

/**
 * In-memory metadata for a raw subject mask that was filtered out during extraction,
 * allowing subtle ghost overlays and 1-tap restore without re-running ML Kit.
 */
data class RejectedCutoutCandidate(
    val id: String,
    val rawIndex: Int,
    val rejectReason: String,
    val normBounds: NormalizedRect,
    val areaFraction: Float,
    val meanConfidence: Float,
    val peakConfidence: Float,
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
 * Pure-Kotlin math, stray-edge filtering, pixel-level OCR overlap pruning, morphological cleanup,
 * silhouette contour extraction, filename sanitization, and dependency-free serialization
 * for Subject Cutouts.
 */
object SubjectCutoutMath {

    private const val RECORD_SEP = "\n"
    private const val FIELD_SEP = "|"
    private const val POINT_SEP = ";"
    private const val COORD_SEP = ","
    private const val MAX_EDGE_THICKNESS_AREA = 0.035f
    private const val EDGE_BAND_AREA_LIMIT = 0.08f

    /**
     * Evaluates a row-major float confidence mask (`width * height` entries in `0f..1f`)
     * positioned inside the full source image at `[startX, startY]`, applying strict
     * thresholding (`>= config.confidenceThreshold`), optional despeckle/hole-fill & matte erode,
     * padded bounding-box computation, stray edge-text suppression, minimum-area check, and
     * pixel-level OCR overlap pruning.
     *
     * Pass [ignoreFilters] = true to force-accept a candidate when the user manually restores it.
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
        ignoreFilters: Boolean = false,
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
        val totalMaskPixels = maskWidth * maskHeight
        val fgMask = BooleanArray(totalMaskPixels)
        var rawPeak = 0f

        for (i in 0 until totalMaskPixels) {
            val c = confidences[i].coerceIn(0f, 1f)
            if (c > rawPeak) rawPeak = c
            fgMask[i] = c >= threshold
        }

        if (cfg.despeckle && totalMaskPixels >= 64) {
            val minIsland = (totalMaskPixels * 0.002f).roundToInt().coerceIn(3, 180)
            val maxHole = (totalMaskPixels * 0.0015f).roundToInt().coerceIn(2, 120)
            SubjectCutoutGeometry.despeckleAndFillHoles(fgMask, maskWidth, maskHeight, minIsland, maxHole)
        }

        val activeMask = if (cfg.erodeIterations > 0) {
            SubjectCutoutGeometry.erodeMask(fgMask, maskWidth, maskHeight, cfg.erodeIterations)
        } else {
            fgMask
        }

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
                val idx = rowOffset + x
                if (activeMask[idx]) {
                    val c = confidences[idx].coerceIn(0f, 1f)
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
                peakConfidence = rawPeak,
                cropRectPx = null,
                normBounds = null,
                alphaBytes = null,
            )
        }

        val pad = cfg.cropPaddingPx
        val absLeft = (startX + minX - pad).coerceIn(0, sourceWidth - 1)
        val absTop = (startY + minY - pad).coerceIn(0, sourceHeight - 1)
        val absRight = (startX + maxX + 1 + pad).coerceIn(absLeft + 1, sourceWidth)
        val absBottom = (startY + maxY + 1 + pad).coerceIn(absTop + 1, sourceHeight)
        val cropW = (absRight - absLeft).coerceAtLeast(1)
        val cropH = (absBottom - absTop).coerceAtLeast(1)
        val cropRect = PixelCropRect(left = absLeft, top = absTop, width = cropW, height = cropH)

        // Tight bounds (excluding visual bleed padding) drive filtering metrics and overlay accuracy.
        val tightL = (startX + minX).coerceIn(0, sourceWidth - 1)
        val tightT = (startY + minY).coerceIn(0, sourceHeight - 1)
        val tightR = (startX + maxX + 1).coerceIn(tightL + 1, sourceWidth)
        val tightB = (startY + maxY + 1).coerceIn(tightT + 1, sourceHeight)
        val tightNormBounds = NormalizedRect(
            left = (tightL.toFloat() / sourceWidth.toFloat()).coerceIn(0f, 1f),
            top = (tightT.toFloat() / sourceHeight.toFloat()).coerceIn(0f, 1f),
            right = (tightR.toFloat() / sourceWidth.toFloat()).coerceIn(0f, 1f),
            bottom = (tightB.toFloat() / sourceHeight.toFloat()).coerceIn(0f, 1f),
        )
        val cropNormBounds = NormalizedRect(
            left = (absLeft.toFloat() / sourceWidth.toFloat()).coerceIn(0f, 1f),
            top = (absTop.toFloat() / sourceHeight.toFloat()).coerceIn(0f, 1f),
            right = (absRight.toFloat() / sourceWidth.toFloat()).coerceIn(0f, 1f),
            bottom = (absBottom.toFloat() / sourceHeight.toFloat()).coerceIn(0f, 1f),
        )

        val areaFraction = (fgCount.toDouble() / totalSourcePixels.toDouble()).toFloat().coerceIn(0f, 1f)
        val meanConfidence = (confSum / fgCount.toDouble()).toFloat().coerceIn(0f, 1f)

        val ocrOverlap = if (ocrWordRects.isNotEmpty()) {
            SubjectCutoutGeometry.computeOcrPixelOverlapFraction(
                fg = activeMask,
                maskWidth = maskWidth,
                maskHeight = maskHeight,
                startX = startX,
                startY = startY,
                sourceWidth = sourceWidth,
                sourceHeight = sourceHeight,
                foregroundPixelCount = fgCount,
                ocrWordRects = ocrWordRects,
            )
        } else {
            0f
        }

        val rejectReason = if (ignoreFilters) {
            null
        } else {
            when {
                areaFraction < cfg.minAreaFraction -> "too_small"
                cfg.dropStrayEdgeSubjects && isStrayEdgeSubject(tightNormBounds, areaFraction, cfg.edgeMarginFraction) -> "stray_edge"
                cfg.pruneOcrTextOverlap && ocrWordRects.isNotEmpty() && ocrOverlap >= cfg.maxOcrOverlapFraction -> "ocr_text_overlap"
                else -> null
            }
        }

        // Build cropped alpha map aligned to padded [cropRect] with configurable feathering.
        val alphaBytes = ByteArray(cropW * cropH)
        val feather = cfg.featherRange
        for (cy in 0 until cropH) {
            val srcY = (absTop + cy) - startY
            if (srcY !in 0 until maskHeight) continue
            val srcRow = srcY * maskWidth
            val dstRow = cy * cropW
            for (cx in 0 until cropW) {
                val srcX = (absLeft + cx) - startX
                if (srcX !in 0 until maskWidth) continue
                val idx = srcRow + srcX
                if (!activeMask[idx]) continue
                val c = confidences[idx].coerceIn(0f, 1f)
                val alpha = when {
                    feather <= 0.001f -> 255
                    c >= threshold + feather -> 255
                    else -> {
                        val t = ((c - threshold) / feather).coerceIn(0f, 1f)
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
        )

        return CutoutMaskEvaluation(
            accepted = rejectReason == null,
            rejectReason = rejectReason,
            foregroundPixelCount = fgCount,
            areaFraction = areaFraction,
            meanConfidence = meanConfidence,
            peakConfidence = peakConf,
            cropRectPx = cropRect,
            normBounds = cropNormBounds,
            alphaBytes = alphaBytes,
            contourPoints = contour,
            ocrOverlapFraction = ocrOverlap,
            cropPaddingPx = pad,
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
        if (!touchesLeft && !touchesRight && !touchesTop && !touchesBottom) return false

        val entirelyInEdgeBand =
            bounds.right <= margin * 3f ||
                bounds.left >= 1f - margin * 3f ||
                bounds.bottom <= margin * 3f ||
                bounds.top >= 1f - margin * 3f

        if (entirelyInEdgeBand && areaFraction < EDGE_BAND_AREA_LIMIT) return true

        val aspect = if (bounds.height > 0.0001f) bounds.width / bounds.height else 10f
        val isThinStrip = (aspect > 4.5f || aspect < 0.22f) && areaFraction < MAX_EDGE_THICKNESS_AREA
        return isThinStrip
    }

    /**
     * Estimates how much of [subjectBounds] is covered by the exact union (never double-counted)
     * of intersecting OCR word rectangles. Prefer [SubjectCutoutGeometry.computeOcrPixelOverlapFraction]
     * when the foreground mask is available.
     */
    fun computeOcrOverlapFraction(
        subjectBounds: NormalizedRect,
        ocrWordRects: List<NormalizedRect>,
    ): Float = SubjectCutoutGeometry.computeBoxUnionCoverageFraction(subjectBounds, ocrWordRects)

    /**
     * Traces a faithful simplified closed silhouette polygon (Moore-neighbor + Douglas-Peucker)
     * in normalized `[0..1]` slide coordinates for Canvas overlay drawing.
     */
    fun extractSimplifiedContour(
        alphaBytes: ByteArray,
        cropWidth: Int,
        cropHeight: Int,
        offsetLeft: Int,
        offsetTop: Int,
        sourceWidth: Int,
        sourceHeight: Int,
        maxPoints: Int = 64,
    ): List<CutoutPoint> = SubjectCutoutGeometry.extractSilhouetteContour(
        alphaBytes = alphaBytes,
        cropWidth = cropWidth,
        cropHeight = cropHeight,
        offsetLeft = offsetLeft,
        offsetTop = offsetTop,
        sourceWidth = sourceWidth,
        sourceHeight = sourceHeight,
        maxPoints = maxPoints,
    )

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
     * Backward-compatible dependency-free compact serializer for Room persistence
     * (`TutorialStepEntity.subjectCutoutsJson`). Fields `0..17` match the v1 format so existing
     * saved decks continue decoding cleanly; optional extended fields are appended at `18..22`.
     */
    fun encodeCutoutRecords(records: List<SubjectCutoutRecord>): String {
        if (records.isEmpty()) return ""
        return records.joinToString(RECORD_SEP) { rec ->
            val cleanPath = rec.imageRelativePath.replace(FIELD_SEP, "_").replace(RECORD_SEP, "")
            val cleanId = rec.id.replace(FIELD_SEP, "_").replace(RECORD_SEP, "")
            val cleanLabel = rec.label.replace(FIELD_SEP, " ").replace(RECORD_SEP, " ").trim()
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
                cleanLabel,
                fmt(rec.scaleToOriginal),
                rec.originalWidth.toString(),
                rec.originalHeight.toString(),
                rec.cropPaddingPx.toString(),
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
                val label = parts.getOrNull(18).orEmpty()
                val scaleToOrig = parts.getOrNull(19)?.toFloatOrNull()?.takeIf { it > 0f } ?: 1f
                val origW = parts.getOrNull(20)?.toIntOrNull()?.takeIf { it > 0 } ?: max(1, srcW)
                val origH = parts.getOrNull(21)?.toIntOrNull()?.takeIf { it > 0 } ?: max(1, srcH)
                val padPx = parts.getOrNull(22)?.toIntOrNull()?.coerceAtLeast(0) ?: 0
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
                    label = label,
                    scaleToOriginal = scaleToOrig,
                    originalWidth = origW,
                    originalHeight = origH,
                    cropPaddingPx = padPx,
                )
            }
            .toList()
    }

    /**
     * Compact DataStore codec for persisting [SubjectCutoutConfig] across sessions.
     */
    fun encodeConfig(config: SubjectCutoutConfig): String {
        val c = config.normalized()
        return listOf(
            fmt(c.confidenceThreshold),
            c.dropStrayEdgeSubjects.toString(),
            fmt(c.edgeMarginFraction),
            fmt(c.minAreaFraction),
            c.pruneOcrTextOverlap.toString(),
            fmt(c.maxOcrOverlapFraction),
            c.webpMode.name,
            c.cropPaddingPx.toString(),
            fmt(c.featherRange),
            c.erodeIterations.toString(),
            c.despeckle.toString(),
        ).joinToString(FIELD_SEP)
    }

    fun decodeConfig(raw: String?): SubjectCutoutConfig {
        if (raw.isNullOrBlank()) return SubjectCutoutConfig()
        val p = raw.split(FIELD_SEP)
        if (p.size < 7) return SubjectCutoutConfig()
        return SubjectCutoutConfig(
            confidenceThreshold = p[0].toFloatOrNull() ?: SubjectCutoutConfig.DEFAULT_CONFIDENCE_THRESHOLD,
            dropStrayEdgeSubjects = p[1].toBooleanStrictOrNull() ?: true,
            edgeMarginFraction = p[2].toFloatOrNull() ?: SubjectCutoutConfig.DEFAULT_EDGE_MARGIN,
            minAreaFraction = p[3].toFloatOrNull() ?: SubjectCutoutConfig.DEFAULT_MIN_AREA_FRACTION,
            pruneOcrTextOverlap = p[4].toBooleanStrictOrNull() ?: true,
            maxOcrOverlapFraction = p[5].toFloatOrNull() ?: SubjectCutoutConfig.DEFAULT_MAX_OCR_OVERLAP,
            webpMode = CutoutWebpMode.entries.firstOrNull { it.name == p[6] } ?: CutoutWebpMode.LOSSLESS,
            cropPaddingPx = p.getOrNull(7)?.toIntOrNull() ?: SubjectCutoutConfig.DEFAULT_CROP_PADDING_PX,
            featherRange = p.getOrNull(8)?.toFloatOrNull() ?: SubjectCutoutConfig.DEFAULT_FEATHER_RANGE,
            erodeIterations = p.getOrNull(9)?.toIntOrNull() ?: SubjectCutoutConfig.DEFAULT_ERODE_ITERATIONS,
            despeckle = p.getOrNull(10)?.toBooleanStrictOrNull() ?: true,
        ).normalized()
    }

    private fun fmt(value: Float): String = String.format(Locale.US, "%.4f", value)
}
