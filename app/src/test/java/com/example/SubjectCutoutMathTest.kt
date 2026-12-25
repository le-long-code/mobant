package com.example

import com.example.capture.CutoutPoint
import com.example.capture.CutoutWebpMode
import com.example.capture.NormalizedRect
import com.example.capture.PixelCropRect
import com.example.capture.SubjectCutoutConfig
import com.example.capture.SubjectCutoutMath
import com.example.capture.SubjectCutoutRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SubjectCutoutMathTest {

    @Test
    fun evaluateMask_acceptsHighConfidenceCenteredSubject_andDropsSubThresholdPixels() {
        val srcW = 100
        val srcH = 100
        val mask = FloatArray(srcW * srcH) { 0.1f }
        for (y in 20 until 80) {
            for (x in 30 until 60) {
                mask[y * srcW + x] = 0.85f
            }
        }
        for (y in 0 until 8) {
            for (x in 0 until 20) {
                mask[y * srcW + x] = 0.55f
            }
        }

        val eval = SubjectCutoutMath.evaluateMask(
            confidences = mask,
            maskWidth = srcW,
            maskHeight = srcH,
            startX = 0,
            startY = 0,
            sourceWidth = srcW,
            sourceHeight = srcH,
            config = SubjectCutoutConfig(confidenceThreshold = 0.60f, cropPaddingPx = 0),
        )

        assertTrue(eval.accepted)
        assertNotNull(eval.cropRectPx)
        assertEquals(PixelCropRect(left = 30, top = 20, width = 30, height = 60), eval.cropRectPx)
        assertEquals(1800, eval.foregroundPixelCount)
        assertEquals(0.85f, eval.meanConfidence, 0.001f)
        assertEquals(0.85f, eval.peakConfidence, 0.001f)
        assertTrue(eval.contourPoints.size >= 4)
        assertNotNull(eval.alphaBytes)
        assertEquals(255, eval.alphaBytes!![0].toInt() and 0xFF)
    }

    @Test
    fun evaluateMask_appliesConfigurableCropPaddingAndClampsToSource() {
        val srcW = 100
        val srcH = 100
        val mask = FloatArray(srcW * srcH)
        for (y in 20 until 50) {
            for (x in 30 until 60) {
                mask[y * srcW + x] = 0.90f
            }
        }
        val eval = SubjectCutoutMath.evaluateMask(
            confidences = mask,
            maskWidth = srcW,
            maskHeight = srcH,
            startX = 0,
            startY = 0,
            sourceWidth = srcW,
            sourceHeight = srcH,
            config = SubjectCutoutConfig(cropPaddingPx = 6),
        )
        assertTrue(eval.accepted)
        assertEquals(PixelCropRect(left = 24, top = 14, width = 42, height = 42), eval.cropRectPx)
        assertEquals(6, eval.cropPaddingPx)
    }

    @Test
    fun evaluateMask_dropsStrayHighConfidenceTextAtEdge_andCanForceRestore() {
        val srcW = 100
        val srcH = 100
        val mask = FloatArray(srcW * srcH)
        for (y in 95 until 99) {
            for (x in 10 until 90) {
                mask[y * srcW + x] = 0.90f
            }
        }
        val cfg = SubjectCutoutConfig(
            confidenceThreshold = 0.60f,
            dropStrayEdgeSubjects = true,
            edgeMarginFraction = 0.04f,
            minAreaFraction = 0.01f,
            cropPaddingPx = 0,
        )

        val rejected = SubjectCutoutMath.evaluateMask(
            confidences = mask,
            maskWidth = srcW,
            maskHeight = srcH,
            startX = 0,
            startY = 0,
            sourceWidth = srcW,
            sourceHeight = srcH,
            config = cfg,
        )
        assertFalse(rejected.accepted)
        assertEquals("stray_edge", rejected.rejectReason)
        assertNotNull(rejected.normBounds)

        val restored = SubjectCutoutMath.evaluateMask(
            confidences = mask,
            maskWidth = srcW,
            maskHeight = srcH,
            startX = 0,
            startY = 0,
            sourceWidth = srcW,
            sourceHeight = srcH,
            config = cfg,
            ignoreFilters = true,
        )
        assertTrue(restored.accepted)
    }

    @Test
    fun evaluateMask_prunesSubjectOverlappingOcrText() {
        val srcW = 100
        val srcH = 100
        val mask = FloatArray(srcW * srcH)
        for (y in 30 until 55) {
            for (x in 20 until 80) {
                mask[y * srcW + x] = 0.92f
            }
        }
        val ocrWords = listOf(
            NormalizedRect(left = 0.22f, top = 0.32f, right = 0.78f, bottom = 0.52f),
        )

        val eval = SubjectCutoutMath.evaluateMask(
            confidences = mask,
            maskWidth = srcW,
            maskHeight = srcH,
            startX = 0,
            startY = 0,
            sourceWidth = srcW,
            sourceHeight = srcH,
            config = SubjectCutoutConfig(
                confidenceThreshold = 0.60f,
                pruneOcrTextOverlap = true,
                maxOcrOverlapFraction = 0.45f,
            ),
            ocrWordRects = ocrWords,
        )

        assertFalse(eval.accepted)
        assertEquals("ocr_text_overlap", eval.rejectReason)
    }

    @Test
    fun evaluateMask_lShapeSubjectNextToOcrText_isNotFalselyPruned() {
        val srcW = 100
        val srcH = 100
        val mask = FloatArray(srcW * srcH)
        // L-shape occupying left vertical leg [20..35, 20..80) and bottom horizontal leg [20..80, 65..80)
        for (y in 20 until 80) {
            for (x in 20 until 35) {
                mask[y * srcW + x] = 0.9f
            }
        }
        for (y in 65 until 80) {
            for (x in 20 until 80) {
                mask[y * srcW + x] = 0.9f
            }
        }
        // OCR block sitting cleanly in the EMPTY upper-right notch of the L's bounding box [38..80, 20..62)
        val ocrWords = listOf(
            NormalizedRect(left = 0.38f, top = 0.20f, right = 0.80f, bottom = 0.62f),
        )
        val eval = SubjectCutoutMath.evaluateMask(
            confidences = mask,
            maskWidth = srcW,
            maskHeight = srcH,
            startX = 0,
            startY = 0,
            sourceWidth = srcW,
            sourceHeight = srcH,
            config = SubjectCutoutConfig(
                pruneOcrTextOverlap = true,
                maxOcrOverlapFraction = 0.30f,
            ),
            ocrWordRects = ocrWords,
        )
        assertTrue("L-shape subject should not be dropped when OCR only covers its empty bbox corner", eval.accepted)
        assertEquals(0f, eval.ocrOverlapFraction, 0.001f)
    }

    @Test
    fun computeOcrOverlapFraction_doesNotDoubleCountOverlappingWordRects() {
        val bounds = NormalizedRect(0f, 0f, 1f, 1f)
        val identicalRects = listOf(
            NormalizedRect(0.2f, 0.2f, 0.6f, 0.6f),
            NormalizedRect(0.2f, 0.2f, 0.6f, 0.6f),
            NormalizedRect(0.2f, 0.2f, 0.6f, 0.6f),
        )
        val coverage = SubjectCutoutMath.computeOcrOverlapFraction(bounds, identicalRects)
        // Area of [0.2..0.6] x [0.2..0.6] is 0.16, not 0.48
        assertEquals(0.16f, coverage, 0.001f)
    }

    @Test
    fun evaluateMask_despeckleRemovesIsolatedNoise_andErodeChokesBoundary() {
        val srcW = 100
        val srcH = 100
        val mask = FloatArray(srcW * srcH)
        for (y in 30 until 60) {
            for (x in 30 until 60) {
                mask[y * srcW + x] = 0.9f
            }
        }
        // Tiny 2x2 stray speckle far from the subject
        mask[5 * srcW + 5] = 0.95f
        mask[5 * srcW + 6] = 0.95f
        mask[6 * srcW + 5] = 0.95f
        mask[6 * srcW + 6] = 0.95f

        val cleaned = SubjectCutoutMath.evaluateMask(
            confidences = mask,
            maskWidth = srcW,
            maskHeight = srcH,
            startX = 0,
            startY = 0,
            sourceWidth = srcW,
            sourceHeight = srcH,
            config = SubjectCutoutConfig(despeckle = true, cropPaddingPx = 0, erodeIterations = 0),
        )
        assertTrue(cleaned.accepted)
        assertEquals(PixelCropRect(30, 30, 30, 30), cleaned.cropRectPx)

        val eroded = SubjectCutoutMath.evaluateMask(
            confidences = mask,
            maskWidth = srcW,
            maskHeight = srcH,
            startX = 0,
            startY = 0,
            sourceWidth = srcW,
            sourceHeight = srcH,
            config = SubjectCutoutConfig(despeckle = true, cropPaddingPx = 0, erodeIterations = 1),
        )
        assertTrue(eroded.accepted)
        assertEquals(PixelCropRect(31, 31, 28, 28), eroded.cropRectPx)
    }

    @Test
    fun evaluateMask_dropsTinyBelowMinAreaMask() {
        val srcW = 100
        val srcH = 100
        val mask = FloatArray(srcW * srcH)
        for (y in 45 until 50) {
            for (x in 45 until 50) {
                mask[y * srcW + x] = 0.95f
            }
        }
        val eval = SubjectCutoutMath.evaluateMask(
            confidences = mask,
            maskWidth = srcW,
            maskHeight = srcH,
            startX = 0,
            startY = 0,
            sourceWidth = srcW,
            sourceHeight = srcH,
            config = SubjectCutoutConfig(minAreaFraction = 0.01f),
        )
        assertFalse(eval.accepted)
        assertEquals("too_small", eval.rejectReason)
    }

    @Test
    fun cutoutRecords_encodeDecodeRoundTripPreservesExtendedAndLegacyFields() {
        val records = listOf(
            SubjectCutoutRecord(
                id = "12_1_0_991234",
                subjectIndex = 1,
                imageRelativePath = "tutorials/demo/cutouts/cutout_12_s1.webp",
                normBounds = NormalizedRect(0.15f, 0.20f, 0.65f, 0.90f),
                cropRectPx = PixelCropRect(150, 200, 500, 700),
                sourceWidth = 1000,
                sourceHeight = 1000,
                areaFraction = 0.215f,
                meanConfidence = 0.842f,
                peakConfidence = 0.985f,
                thresholdUsed = 0.60f,
                contourPoints = listOf(
                    CutoutPoint(0.30f, 0.20f),
                    CutoutPoint(0.20f, 0.55f),
                    CutoutPoint(0.60f, 0.55f),
                    CutoutPoint(0.50f, 0.20f),
                ),
                label = "Presenter",
                scaleToOriginal = 2.0f,
                originalWidth = 2000,
                originalHeight = 2000,
                cropPaddingPx = 8,
            ),
        )
        val encoded = SubjectCutoutMath.encodeCutoutRecords(records)
        val decoded = SubjectCutoutMath.decodeCutoutRecords(encoded)
        assertEquals(1, decoded.size)
        val item = decoded.first()
        assertEquals("12_1_0_991234", item.id)
        assertEquals("tutorials/demo/cutouts/cutout_12_s1.webp", item.imageRelativePath)
        assertEquals(PixelCropRect(150, 200, 500, 700), item.cropRectPx)
        assertEquals(0.842f, item.meanConfidence, 0.001f)
        assertEquals(0.60f, item.thresholdUsed, 0.001f)
        assertEquals(4, item.contourPoints.size)
        assertEquals("Presenter", item.label)
        assertEquals(2.0f, item.scaleToOriginal, 0.001f)
        assertEquals(2000, item.originalWidth)
        assertEquals(8, item.cropPaddingPx)

        // Legacy 17-field row (no contour, no extended metadata) must remain decodable.
        val legacy = "legacy_1|1|tutorials/old.webp|0.1000|0.2000|0.5000|0.6000|100|200|400|400|1000|1000|0.1600|0.8000|0.9000|0.6000"
        val legacyDecoded = SubjectCutoutMath.decodeCutoutRecords(legacy)
        assertEquals(1, legacyDecoded.size)
        assertEquals("", legacyDecoded.first().label)
        assertEquals(1.0f, legacyDecoded.first().scaleToOriginal, 0.001f)
        assertEquals(1000, legacyDecoded.first().originalWidth)
    }

    @Test
    fun cutoutConfig_encodeDecodeRoundTrip() {
        val cfg = SubjectCutoutConfig(
            confidenceThreshold = 0.75f,
            dropStrayEdgeSubjects = false,
            edgeMarginFraction = 0.06f,
            minAreaFraction = 0.02f,
            pruneOcrTextOverlap = true,
            maxOcrOverlapFraction = 0.55f,
            webpMode = CutoutWebpMode.LOSSY_90,
            cropPaddingPx = 10,
            featherRange = 0.12f,
            erodeIterations = 2,
            despeckle = false,
        )
        val decoded = SubjectCutoutMath.decodeConfig(SubjectCutoutMath.encodeConfig(cfg))
        assertEquals(0.75f, decoded.confidenceThreshold, 0.001f)
        assertFalse(decoded.dropStrayEdgeSubjects)
        assertEquals(0.06f, decoded.edgeMarginFraction, 0.001f)
        assertEquals(CutoutWebpMode.LOSSY_90, decoded.webpMode)
        assertEquals(10, decoded.cropPaddingPx)
        assertEquals(0.12f, decoded.featherRange, 0.001f)
        assertEquals(2, decoded.erodeIterations)
        assertFalse(decoded.despeckle)
    }

    @Test
    fun sanitizeCutoutEntryName_producesSafeWebpArchivePath() {
        val path = SubjectCutoutMath.sanitizeCutoutEntryName(
            displayNumber = 3,
            subjectNumber = 2,
            sourceNameWithoutExtension = "My Slide: Intro #1!",
        )
        assertEquals("images/step_03_subject_02_my_slide__intro__1.webp", path)
    }
}
