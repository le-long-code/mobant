package com.example

import com.example.capture.CutoutPoint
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
        // Place a solid high-confidence person block in the center [30..60, 20..80)
        for (y in 20 until 80) {
            for (x in 30 until 60) {
                mask[y * srcW + x] = 0.85f
            }
        }
        // Add stray low-confidence text noise near the top-left corner (0.55 < 0.60)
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
            config = SubjectCutoutConfig(confidenceThreshold = 0.60f),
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
    fun evaluateMask_dropsStrayHighConfidenceTextAtEdge() {
        val srcW = 100
        val srcH = 100
        val mask = FloatArray(srcW * srcH)
        // Thin banner hugging the very bottom edge [10..90, 95..99)
        for (y in 95 until 99) {
            for (x in 10 until 90) {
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
            config = SubjectCutoutConfig(
                confidenceThreshold = 0.60f,
                dropStrayEdgeSubjects = true,
                edgeMarginFraction = 0.04f,
                minAreaFraction = 0.01f,
            ),
        )

        assertFalse(eval.accepted)
        assertEquals("stray_edge", eval.rejectReason)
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
    fun cutoutRecords_encodeDecodeRoundTripPreservesFieldsAndContours() {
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
