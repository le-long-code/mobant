package com.example.data.export

import android.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TutorialPatchCodecTest {

    private fun solidFrame(w: Int, h: Int, color: Int): DecodedPixelFrame =
        DecodedPixelFrame(w, h, IntArray(w * h) { color })

    @Test
    fun pixelSha256IsDeterministicAndDimensionSensitive() {
        val f1 = solidFrame(16, 16, Color.rgb(12, 34, 56))
        val f2 = solidFrame(16, 16, Color.rgb(12, 34, 56))
        val fDiffDim = solidFrame(8, 32, Color.rgb(12, 34, 56))
        val fDiffPixel = solidFrame(16, 16, Color.rgb(12, 34, 56)).also {
            it.pixels[5] = Color.rgb(200, 10, 10)
        }

        val h1 = TutorialPatchCodec.computePixelSha256(f1.width, f1.height, f1.pixels)
        val h2 = TutorialPatchCodec.computePixelSha256(f2.width, f2.height, f2.pixels)
        val hDim = TutorialPatchCodec.computePixelSha256(fDiffDim.width, fDiffDim.height, fDiffDim.pixels)
        val hPx = TutorialPatchCodec.computePixelSha256(fDiffPixel.width, fDiffPixel.height, fDiffPixel.pixels)

        assertEquals(h1, h2)
        assertNotEquals(h1, hDim)
        assertNotEquals(h1, hPx)
    }

    @Test
    fun dirtyRectAndAlphaPatchReconstructBitExactly() {
        val w = 64
        val h = 64
        val base = solidFrame(w, h, Color.rgb(240, 244, 248))
        val current = base.copy(pixels = base.pixels.copyOf())

        // Simulate status bar clock change at top + button highlight at bottom.
        for (x in 4..12) current.pixels[2 * w + x] = Color.rgb(10, 10, 10)
        for (y in 52..60) {
            for (x in 40..58) {
                current.pixels[y * w + x] = Color.rgb(0, 120, 140)
            }
        }

        val bbox = TutorialPatchCodec.computeDirtyBoundingBox(base, current)
        assertNotNull(bbox)
        bbox!!
        assertEquals(4, bbox.x)
        assertEquals(2, bbox.y)
        assertEquals(55, bbox.width)
        assertEquals(59, bbox.height)
        assertFalse(bbox.hasTransparentBlackCollision)
        assertTrue(bbox.dirtyPixelRatio < 0.1f)
        assertTrue(bbox.bboxAreaRatio > 0.7f)

        val expectedHash = TutorialPatchCodec.computePixelSha256(w, h, current.pixels)

        val rectPatch = TutorialPatchCodec.buildDirtyRectPatchFrame(current, bbox)
        val rebuiltRect = TutorialPatchCodec.reconstructPatchFrame(
            baseFrame = base,
            patchFrame = rectPatch,
            encoding = StepAssetEncoding.DIRTY_RECT,
            patchX = bbox.x,
            patchY = bbox.y,
            patchW = bbox.width,
            patchH = bbox.height,
        )
        assertEquals(expectedHash, TutorialPatchCodec.computePixelSha256(w, h, rebuiltRect.pixels))

        val alphaPatch = TutorialPatchCodec.buildAlphaMaskedPatchFrame(base, current, bbox)
        // Middle untouched pixel must be zeroed to transparent sentinel.
        val midIdx = (30 - bbox.y) * bbox.width + (30 - bbox.x)
        assertEquals(TutorialPatchCodec.TRANSPARENT_SENTINEL, alphaPatch.pixels[midIdx])

        val rebuiltAlpha = TutorialPatchCodec.reconstructPatchFrame(
            baseFrame = base,
            patchFrame = alphaPatch,
            encoding = StepAssetEncoding.ALPHA_PATCH,
            patchX = bbox.x,
            patchY = bbox.y,
            patchW = bbox.width,
            patchH = bbox.height,
        )
        assertEquals(expectedHash, TutorialPatchCodec.computePixelSha256(w, h, rebuiltAlpha.pixels))
    }

    @Test
    fun identicalFramesReturnNullBoundingBoxAndTransparentBlackTriggersCollision() {
        val base = solidFrame(16, 16, Color.WHITE)
        assertNull(TutorialPatchCodec.computeDirtyBoundingBox(base, solidFrame(16, 16, Color.WHITE)))

        val withZero = solidFrame(16, 16, Color.WHITE).also {
            it.pixels[10] = TutorialPatchCodec.TRANSPARENT_SENTINEL
        }
        val bbox = TutorialPatchCodec.computeDirtyBoundingBox(base, withZero)
        assertNotNull(bbox)
        assertTrue(bbox!!.hasTransparentBlackCollision)
    }

    @Test
    fun encodeStepAssetRespectsDimensionNoiseAndKeyframeIntervalFallbacks() {
        val base = solidFrame(40, 40, Color.WHITE)
        val baseHash = TutorialPatchCodec.computePixelSha256(40, 40, base.pixels)

        // Dimension mismatch -> FALLBACK_DIM
        val resized = solidFrame(30, 50, Color.WHITE)
        val dimRes = TutorialPatchCodec.encodeStepAsset(
            strategy = RepoAssetEncoding.ALPHA_MASKED_PATCH,
            currentFrame = resized,
            currentPixelSha256 = TutorialPatchCodec.computePixelSha256(30, 50, resized.pixels),
            activeKeyframe = base,
            activeKeyframeStepUid = "kf-1",
            stepsSinceKeyframe = 1,
        )
        assertEquals(PatchStepRole.FALLBACK_DIM, dimRes.role)
        assertEquals(StepAssetEncoding.FULL, dimRes.stepEncoding)

        // High dirty ratio -> FALLBACK_NOISE
        val noisy = solidFrame(40, 40, Color.BLACK)
        val noiseRes = TutorialPatchCodec.encodeStepAsset(
            strategy = RepoAssetEncoding.DIRTY_RECT_PATCH,
            currentFrame = noisy,
            currentPixelSha256 = TutorialPatchCodec.computePixelSha256(40, 40, noisy.pixels),
            activeKeyframe = base,
            activeKeyframeStepUid = "kf-1",
            stepsSinceKeyframe = 1,
        )
        assertEquals(PatchStepRole.FALLBACK_NOISE, noiseRes.role)
        assertEquals(StepAssetEncoding.FULL, noiseRes.stepEncoding)

        // Keyframe interval reached -> KEYFRAME
        val kfRes = TutorialPatchCodec.encodeStepAsset(
            strategy = RepoAssetEncoding.ALPHA_MASKED_PATCH,
            currentFrame = base,
            currentPixelSha256 = baseHash,
            activeKeyframe = base,
            activeKeyframeStepUid = "kf-1",
            stepsSinceKeyframe = TutorialPatchCodec.DEFAULT_KEYFRAME_INTERVAL,
        )
        assertEquals(PatchStepRole.KEYFRAME, kfRes.role)
        assertEquals(StepAssetEncoding.FULL, kfRes.stepEncoding)
    }

    @Test
    fun manifestV2RoundTripsAndDecodesLegacyV1Safely() {
        val v2 = TutorialRepoManifest(
            schemaVersion = TutorialRepoManifest.SCHEMA_VERSION_V2,
            tutorialUid = "uid-v2",
            revision = 4,
            parentRevision = 3,
            contentHash = "hash-v2",
            title = "Patch Demo",
            targetAppName = "MOBANT",
            captureIntervalMs = 3000L,
            renderedSlideCount = 2,
            exportedAtEpochMs = 1_700_000_000_000L,
            exportOptionsSummary = "Full Walkthrough, A4, Auto",
            repoAssetEncoding = RepoAssetEncoding.ALPHA_MASKED_PATCH.name,
            keyframeInterval = 6,
            minPatchSavingsRatio = 0.20,
            steps = listOf(
                TutorialRepoStepManifest(
                    stepUid = "s1",
                    orderIndex = 0,
                    stepTitle = "Step 1",
                    actionInstruction = "Open",
                    focusX = null,
                    focusY = null,
                    focusWidth = null,
                    focusHeight = null,
                    isIncluded = true,
                    ocrText = "",
                    ocrStatus = "",
                    assetEntryName = "step_001.webp",
                    assetSha256 = "sha1",
                    assetMimeType = "image/webp",
                    stepHash = "sh1",
                    assetEncoding = StepAssetEncoding.FULL.name,
                    pixelWidth = 1080,
                    pixelHeight = 2400,
                    pixelSha256 = "px1",
                ),
                TutorialRepoStepManifest(
                    stepUid = "s2",
                    orderIndex = 1,
                    stepTitle = "Step 2",
                    actionInstruction = "Tap",
                    focusX = null,
                    focusY = null,
                    focusWidth = null,
                    focusHeight = null,
                    isIncluded = true,
                    ocrText = "",
                    ocrStatus = "",
                    assetEntryName = "step_002_alpha.webp",
                    assetSha256 = "sha2",
                    assetMimeType = "image/webp",
                    stepHash = "sh2",
                    assetEncoding = StepAssetEncoding.ALPHA_PATCH.name,
                    baseStepUid = "s1",
                    patchX = 10,
                    patchY = 20,
                    patchW = 100,
                    patchH = 80,
                    pixelWidth = 1080,
                    pixelHeight = 2400,
                    pixelSha256 = "px2",
                ),
            ),
        )

        val decodedV2 = PdfRepoCodec.decodeManifest(PdfRepoCodec.encodeManifest(v2))
        assertNotNull(decodedV2)
        decodedV2!!
        assertEquals(TutorialRepoManifest.SCHEMA_VERSION_V2, decodedV2.schemaVersion)
        assertEquals(RepoAssetEncoding.ALPHA_MASKED_PATCH.name, decodedV2.repoAssetEncoding)
        assertEquals(6, decodedV2.keyframeInterval)
        assertEquals("ALPHA_PATCH", decodedV2.steps[1].assetEncoding)
        assertEquals("s1", decodedV2.steps[1].baseStepUid)
        assertEquals(10, decodedV2.steps[1].patchX)
        assertEquals("px2", decodedV2.steps[1].pixelSha256)

        val legacyV1Json = """
            {
              "schemaVersion": "mobant.tutorial.manifest/v1",
              "tutorialUid": "uid-v1",
              "revision": 1,
              "steps": [
                {
                  "stepUid": "old-1",
                  "orderIndex": 0,
                  "stepTitle": "Legacy Slide",
                  "assetEntryName": "step_001.png",
                  "assetSha256": "legacysha",
                  "assetMimeType": "image/png"
                }
              ]
            }
        """.trimIndent()
        val decodedV1 = PdfRepoCodec.decodeManifest(legacyV1Json)
        assertNotNull(decodedV1)
        assertEquals(StepAssetEncoding.FULL.name, decodedV1!!.steps.first().assetEncoding)
        assertNull(decodedV1.steps.first().baseStepUid)
    }

    @Test
    fun benchmarkReportSerializesValidJsonAndCsv() {
        val stepMetric = PatchBenchmarkStepMetric(
            stepIndex = 0,
            stepUid = "s1",
            stepTitle = "Open, \"Menu\"",
            width = 1080,
            height = 2400,
            role = PatchStepRole.KEYFRAME,
            stepEncoding = StepAssetEncoding.FULL,
            baseStepUid = null,
            dirtyPixelRatio = 1f,
            bboxAreaRatio = 1f,
            fullEncodedBytes = 1000,
            patchCandidateBytes = null,
            storedBytes = 1000,
            encodeMs = 5,
            decodeMs = 3,
            hashVerified = true,
        )
        val report = TutorialPatchBenchmarkReport(
            tutorialUid = "t1",
            projectTitle = "Demo, Tutorial",
            totalSteps = 1,
            includedSteps = 1,
            resolutionSummary = "1080×2400",
            deviceSdkInt = 34,
            keyframeInterval = 6,
            minSavingsRatio = 0.20,
            generatedAtEpochMs = 1_700_000_000_000L,
            strategies = listOf(
                PatchBenchmarkStrategyResult(
                    strategy = RepoAssetEncoding.FULL_PNG,
                    actualCodecLabel = "PNG",
                    totalRawEntryBytes = 1000L,
                    totalArchiveBytes = 1100L,
                    savedBytesVsPng = 0L,
                    savingsPercentVsPng = 0.0,
                    encodeTotalMs = 5L,
                    decodeTotalMs = 3L,
                    keyframeCount = 1,
                    patchCount = 0,
                    fallbackDimCount = 0,
                    fallbackGateCount = 0,
                    fallbackNoiseCount = 0,
                    fallbackAlphaCollisionCount = 0,
                    verifiedStepCount = 1,
                    totalStepCount = 1,
                    stepMetrics = listOf(stepMetric),
                ),
            ),
        )

        val json = TutorialPatchBenchmark.toJson(report)
        val parsed = org.json.JSONObject(json)
        assertEquals("mobant.patch_benchmark/v1", parsed.getString("schemaVersion"))
        assertEquals("FULL_PNG", parsed.getJSONArray("strategies").getJSONObject(0).getString("strategy"))

        val csv = TutorialPatchBenchmark.toCsv(report)
        assertTrue(csv.contains("SUMMARY,FULL_PNG"))
        assertTrue(csv.contains("\"Open, \"\"Menu\"\"\""))
    }
}
