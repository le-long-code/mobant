package com.example

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.test.core.app.ApplicationProvider
import com.example.capture.CaptureConsentMode
import com.example.capture.FaceDetectionResult
import com.example.capture.FaceLayerMode
import com.example.capture.FrameLayerConfig
import com.example.capture.FrameLayerType
import com.example.capture.FramePipelineConfig
import com.example.capture.FramePipelineDetectors
import com.example.capture.FramePipelineEngine
import com.example.capture.FramePipelineLayers
import com.example.capture.FramePipelinePreset
import com.example.capture.FramePipelineResult
import com.example.capture.FramePipelineSessionState
import com.example.capture.MatchGateMode
import com.example.capture.NormalizedRect
import com.example.capture.OcrExtractionResult
import com.example.capture.OcrTextRegion
import com.example.capture.OrientationGateMode
import com.example.capture.SensitiveKind
import com.example.capture.SensitiveMatch
import com.example.capture.SmartCaptureConfig
import com.example.capture.TutorialCaptureService
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FramePipelineEngineTest {

    @Test
    fun `pipeline config JSON and intent round-trip preserves order and params`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val pipeline = FramePipelineConfig.fromPreset(FramePipelinePreset.NO_FACES).let { base ->
            base.copy(
                layers = base.layers + FrameLayerConfig.defaultFor(FrameLayerType.OCR_GATE).copy(
                    matchMode = MatchGateMode.SKIP_IF_FOUND,
                    keywordFilter = "loading|spinner",
                    autoTitleFromOcr = true,
                ),
            )
        }
        val decoded = FramePipelineConfig.fromJsonOrNull(pipeline.toJson())
        assertEquals(pipeline, decoded)

        val smart = SmartCaptureConfig().withPipelineConfig(pipeline)
        val intent = TutorialCaptureService.createStartIntent(
            context = context,
            resultCode = Activity.RESULT_OK,
            resultData = Intent("token"),
            tutorialId = 99L,
            tutorialTitle = "Pipeline Deck",
            consentMode = CaptureConsentMode.USER_CHOICE,
            intervalMs = 5_000L,
            smartConfig = smart,
        )
        val readBack = TutorialCaptureService.readSmartConfigExtras(intent)
        assertEquals(pipeline, readBack.pipelineConfig)
        assertTrue(readBack.detectRevisits)
        assertFalse(readBack.autoSpotlightDiff)
    }

    @Test
    fun `legacy quick toggles synchronize cleanly into pipeline config`() {
        val base = SmartCaptureConfig(
            recursiveCropBorders = true,
            skipBlankFrames = true,
            autoSpotlightDiff = false,
        )
        val toggled = base.copy(
            recursiveCropBorders = false,
            autoSpotlightDiff = true,
        ).syncedFromLegacyToggles()

        assertFalse(toggled.pipelineConfig.isEnabled(FrameLayerType.BORDER_CROP))
        assertTrue(toggled.pipelineConfig.isEnabled(FrameLayerType.AUTO_SPOTLIGHT))
    }

    @Test
    fun `face detection gate short-circuits downstream layers and respects area threshold`() = runBlocking {
        var ocrCalls = 0
        val registry = FramePipelineLayers.defaultRegistry(
            faceDetector = {
                FaceDetectionResult.Success(
                    listOf(NormalizedRect(0.20f, 0.20f, 0.60f, 0.60f)), // 16% area
                )
            },
            ocrExtractor = {
                ocrCalls++
                OcrExtractionResult("", emptyList(), emptyList(), null, true)
            },
            qrDetector = { null },
        )
        val engine = FramePipelineEngine(registry)
        val session = FramePipelineSessionState()
        val bmp = createTestFrame(320, 320, Color.rgb(60, 80, 110))

        // Threshold 4% -> 16% face triggers SKIP and prevents OCR from running.
        val skipCfg = FramePipelineConfig(
            listOf(
                FrameLayerConfig.defaultFor(FrameLayerType.FACE_DETECTION).copy(
                    faceMode = FaceLayerMode.SKIP_IF_PRESENT,
                    minFaceAreaPercent = 4f,
                ),
                FrameLayerConfig.defaultFor(FrameLayerType.OCR_GATE),
            ),
        )
        val skipResult = engine.evaluate(
            rawBitmap = bmp,
            config = skipCfg,
            ignoreSystemBars = true,
            forceCapture = false,
            triggerLabel = "test",
            sessionState = session,
        )
        assertTrue(skipResult is FramePipelineResult.Skipped)
        assertEquals(FrameLayerType.FACE_DETECTION, (skipResult as FramePipelineResult.Skipped).layerType)
        assertEquals(0, ocrCalls)

        // Threshold 25% -> 16% face is ignored and OCR runs normally.
        val passCfg = FramePipelineConfig(
            listOf(
                FrameLayerConfig.defaultFor(FrameLayerType.FACE_DETECTION).copy(
                    faceMode = FaceLayerMode.SKIP_IF_PRESENT,
                    minFaceAreaPercent = 25f,
                ),
                FrameLayerConfig.defaultFor(FrameLayerType.OCR_GATE),
            ),
        )
        val passResult = engine.evaluate(
            rawBitmap = bmp,
            config = passCfg,
            ignoreSystemBars = true,
            forceCapture = false,
            triggerLabel = "test",
            sessionState = session,
        )
        assertTrue(passResult is FramePipelineResult.Accepted)
        assertEquals(1, ocrCalls)
        (passResult as FramePipelineResult.Accepted).releaseIfOwned(bmp)
        bmp.recycle()
    }

    @Test
    fun `face detection fails open when model pending and blurs on BLUR_FACES mode`() = runBlocking {
        val bmp = createTestFrame(200, 200, Color.rgb(200, 100, 60))
        val session = FramePipelineSessionState()

        val pendingEngine = FramePipelineEngine(
            FramePipelineLayers.defaultRegistry(
                faceDetector = { FaceDetectionResult.ModelPending("Downloading model") },
            ),
        )
        val pendingCfg = FramePipelineConfig(
            listOf(FrameLayerConfig.defaultFor(FrameLayerType.FACE_DETECTION)),
        )
        val pendingRes = pendingEngine.evaluate(bmp, pendingCfg, true, false, "t", session)
        assertTrue(pendingRes is FramePipelineResult.Accepted)
        assertEquals("Downloading model", (pendingRes as FramePipelineResult.Accepted).modelPendingNotice)
        assertEquals("PENDING", pendingRes.metrics.first().outcome)

        val blurEngine = FramePipelineEngine(
            FramePipelineLayers.defaultRegistry(
                faceDetector = {
                    FaceDetectionResult.Success(listOf(NormalizedRect(0.25f, 0.25f, 0.75f, 0.75f)))
                },
            ),
        )
        val blurCfg = FramePipelineConfig(
            listOf(
                FrameLayerConfig.defaultFor(FrameLayerType.FACE_DETECTION).copy(
                    faceMode = FaceLayerMode.BLUR_FACES,
                    minFaceAreaPercent = 2f,
                ),
            ),
        )
        // Even with forceCapture=true, BLUR_FACES transform still executes!
        val blurRes = blurEngine.evaluate(bmp, blurCfg, true, true, "Manual", session)
        assertTrue(blurRes is FramePipelineResult.Accepted)
        val accepted = blurRes as FramePipelineResult.Accepted
        assertTrue(accepted.tags.contains("face_blurred"))
        assertTrue(accepted.ownsBitmap)
        accepted.releaseIfOwned(bmp)
        bmp.recycle()
    }

    @Test
    fun `OCR cache is reused by PII redaction and auto-title propagates`() = runBlocking {
        var ocrCalls = 0
        val fakeOcr = OcrExtractionResult(
            fullText = "Account Settings\nuser@example.com",
            lines = listOf(
                OcrTextRegion("Account Settings", NormalizedRect(0.1f, 0.1f, 0.6f, 0.2f)),
                OcrTextRegion("user@example.com", NormalizedRect(0.1f, 0.3f, 0.7f, 0.4f)),
            ),
            sensitiveMatches = listOf(
                SensitiveMatch(SensitiveKind.EMAIL, "user@example.com", NormalizedRect(0.1f, 0.3f, 0.7f, 0.4f)),
            ),
            suggestedHeadline = "Account Settings",
            succeeded = true,
        )
        val engine = FramePipelineEngine(
            FramePipelineLayers.defaultRegistry(
                ocrExtractor = {
                    ocrCalls++
                    fakeOcr
                },
            ),
        )
        val cfg = FramePipelineConfig(
            listOf(
                FrameLayerConfig.defaultFor(FrameLayerType.OCR_GATE).copy(autoTitleFromOcr = true),
                FrameLayerConfig.defaultFor(FrameLayerType.PII_REDACT),
            ),
        )
        val bmp = createTestFrame(240, 240, Color.WHITE)
        val res = engine.evaluate(bmp, cfg, true, false, "test", FramePipelineSessionState())
        assertTrue(res is FramePipelineResult.Accepted)
        val accepted = res as FramePipelineResult.Accepted
        assertEquals(1, ocrCalls)
        assertEquals("Account Settings", accepted.suggestedTitle)
        assertTrue(accepted.tags.contains("ocr"))
        assertTrue(accepted.tags.contains("redacted"))
        accepted.releaseIfOwned(bmp)
        bmp.recycle()
    }

    @Test
    fun `pure-kotlin brightness orientation blur resize and QR helpers work accurately`() = runBlocking {
        val dark = Bitmap.createBitmap(160, 100, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLACK) }
        val bright = Bitmap.createBitmap(160, 100, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        val crisp = createTestFrame(300, 180, Color.WHITE)

        assertTrue(FramePipelineDetectors.computeMeanLuma(dark) < 5)
        assertTrue(FramePipelineDetectors.computeMeanLuma(bright) > 250)
        assertTrue(FramePipelineDetectors.computeSharpnessScore(crisp) > FramePipelineDetectors.computeSharpnessScore(bright))

        val resized = FramePipelineDetectors.resizeBitmapIfNeeded(crisp, 150)
        assertNotNull(resized)
        assertEquals(150, maxOf(resized!!.width, resized.height))
        resized.recycle()

        val engine = FramePipelineEngine(
            FramePipelineLayers.defaultRegistry(qrDetector = { "https://example.com" }),
        )
        val session = FramePipelineSessionState()

        // Landscape bitmap skipped when PORTRAIT_ONLY
        val orientCfg = FramePipelineConfig(
            listOf(
                FrameLayerConfig.defaultFor(FrameLayerType.ORIENTATION_GATE).copy(
                    orientationMode = OrientationGateMode.PORTRAIT_ONLY,
                ),
            ),
        )
        assertTrue(engine.evaluate(crisp, orientCfg, true, false, "t", session) is FramePipelineResult.Skipped)

        // QR_GATE REQUIRE_FOUND accepts when QR present
        val qrCfg = FramePipelineConfig(
            listOf(
                FrameLayerConfig.defaultFor(FrameLayerType.QR_GATE).copy(
                    matchMode = MatchGateMode.REQUIRE_FOUND,
                ),
            ),
        )
        val qrRes = engine.evaluate(crisp, qrCfg, true, false, "t", session)
        assertTrue(qrRes is FramePipelineResult.Accepted)
        assertTrue((qrRes as FramePipelineResult.Accepted).tags.contains("qr"))

        // Manual snap bypasses ORIENTATION_GATE
        val manualRes = engine.evaluate(crisp, orientCfg, true, true, "Manual", session)
        assertTrue(manualRes is FramePipelineResult.Accepted)
        assertEquals("BYPASSED", (manualRes as FramePipelineResult.Accepted).metrics.first().outcome)

        // Face blur helper produces distinct pixels in the target box
        val blurred = FramePipelineDetectors.applyFaceBlurBoxes(
            crisp,
            listOf(NormalizedRect(0.2f, 0.2f, 0.6f, 0.6f)),
        )
        var changedPixels = 0
        for (y in 40 until 100 step 4) {
            for (x in 65 until 175 step 4) {
                if (crisp.getPixel(x, y) != blurred.getPixel(x, y)) changedPixels++
            }
        }
        assertTrue(changedPixels > 0)
        blurred.recycle()

        dark.recycle()
        bright.recycle()
        crisp.recycle()
    }

    private fun createTestFrame(width: Int, height: Int, bgColor: Int): Bitmap {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(bgColor)
        val paint = Paint().apply { color = Color.rgb(20, 40, 120) }
        for (y in height / 6 until height * 5 / 6 step 12) {
            canvas.drawRect(width * 0.15f, y.toFloat(), width * 0.85f, (y + 5).toFloat(), paint)
        }
        paint.color = Color.rgb(230, 80, 40)
        canvas.drawRect(width * 0.30f, height * 0.30f, width * 0.55f, height * 0.50f, paint)
        return bmp
    }
}
