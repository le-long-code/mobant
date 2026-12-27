package com.example

import com.example.capture.FreeZoneCropMath
import com.example.capture.SlideLevel
import com.example.data.export.CropImageFormat
import com.example.data.export.CroppedZoneExportEntry
import com.example.data.export.CroppedZoneZipSummary
import com.example.data.export.PdfRepoCodec
import com.example.data.export.TutorialCroppedZoneZipExporter
import com.example.data.export.TutorialExporter
import com.example.data.export.TutorialRepoManifest
import com.example.data.export.TutorialRepoStepManifest
import com.example.data.local.HandoffEventDao
import com.example.data.local.TutorialProjectEntity
import com.example.data.local.TutorialStepEntity
import com.example.data.local.WorkspaceArtifactDao
import com.example.data.storage.WorkspaceStorageEngine
import com.example.ui.tutorials.NormalizedFocusRect
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SlideLevelAndCropExportTest {

    @Test
    fun slideLevelRoundsClampsNormalizesAndFormats() {
        assertEquals(50, SlideLevel.fromAreaFraction(0.499f))
        assertEquals(0, SlideLevel.fromAreaFraction(Float.NaN))
        assertEquals(0, SlideLevel.fromAreaFraction(Float.POSITIVE_INFINITY))
        assertEquals(0, SlideLevel.fromAreaFraction(-0.25f))
        assertEquals(100, SlideLevel.fromAreaFraction(1.4f))

        assertEquals(0, SlideLevel.clamp(-10))
        assertEquals(100, SlideLevel.clamp(142))
        assertEquals(37, SlideLevel.clamp(37))

        assertEquals(20 to 80, SlideLevel.normalizeRange(80, 20))
        assertEquals(0 to 100, SlideLevel.normalizeRange(-5, 150))

        assertTrue(SlideLevel.matchesRange(50, 25, 75))
        assertTrue(SlideLevel.matchesRange(25, 75, 25))
        assertFalse(SlideLevel.matchesRange(24, 25, 75))

        assertFalse(SlideLevel.isRangeActive(0, 100))
        assertTrue(SlideLevel.isRangeActive(1, 100))
        assertTrue(SlideLevel.isRangeActive(0, 99))

        assertEquals("All (0–100)", SlideLevel.formatRangeLabel(0, 100))
        assertEquals("Lvl 40", SlideLevel.formatRangeLabel(40, 40))
        assertEquals("Lvl 25–75", SlideLevel.formatRangeLabel(75, 25))
    }

    @Test
    fun freeZoneCropMathClampsBoundsAndSanitizesNames() {
        assertNull(FreeZoneCropMath.computeSafePixelCropRect(0.1f, 0.1f, 0f, 0.2f, 1000, 800))
        assertNull(FreeZoneCropMath.computeSafePixelCropRect(0.1f, 0.1f, 0.2f, -0.1f, 1000, 800))
        assertNull(FreeZoneCropMath.computeSafePixelCropRect(Float.NaN, 0f, 0.5f, 0.5f, 1000, 800))
        assertNull(FreeZoneCropMath.computeSafePixelCropRect(0.1f, 0.1f, 0.2f, 0.2f, 0, 800))

        val overflow = FreeZoneCropMath.computeSafePixelCropRect(
            normX = 0.8f,
            normY = 0.9f,
            normWidth = 0.5f,
            normHeight = 0.5f,
            bitmapWidth = 1000,
            bitmapHeight = 500,
        )
        assertNotNull(overflow)
        assertEquals(800, overflow!!.left)
        assertEquals(450, overflow.top)
        assertEquals(200, overflow.width)
        assertEquals(50, overflow.height)
        assertTrue(overflow.right <= 1000 && overflow.bottom <= 500)

        val tiny = FreeZoneCropMath.computeSafePixelCropRect(
            normX = 0.9999f,
            normY = 0.9999f,
            normWidth = 0.00001f,
            normHeight = 0.00001f,
            bitmapWidth = 100,
            bitmapHeight = 100,
        )
        assertNotNull(tiny)
        assertTrue(tiny!!.width >= 1 && tiny.height >= 1)
        assertTrue(tiny.right <= 100 && tiny.bottom <= 100)

        assertEquals(
            "images/step_03_My_Slide_crop.png",
            FreeZoneCropMath.sanitizeCropEntryName(3, "My Slide!!", "PNG", isCropped = true),
        )
        assertEquals(
            "images/step_03_z2_My_Slide_crop.png",
            FreeZoneCropMath.sanitizeCropEntryName(3, "My Slide!!", "PNG", isCropped = true, zoneIndex = 2),
        )
        assertEquals(
            "images/step_01_slide_full.jpg",
            FreeZoneCropMath.sanitizeCropEntryName(0, "   ", "jpg", isCropped = false),
        )
    }

    @Test
    fun manifestRoundTripPreservesAndDefaultsLevelAndHashesConditionally() {
        val step = TutorialRepoStepManifest(
            stepUid = "s-lvl-1",
            orderIndex = 0,
            stepTitle = "Hero",
            actionInstruction = "Review copy",
            focusX = null,
            focusY = null,
            focusWidth = null,
            focusHeight = null,
            isIncluded = true,
            ocrText = "",
            ocrStatus = "",
            assetEntryName = "step_001.png",
            assetSha256 = "abc",
            assetMimeType = "image/png",
            stepHash = "h",
            level = 64,
        )
        val manifest = TutorialRepoManifest(
            tutorialUid = "t-lvl",
            revision = 1,
            parentRevision = 0,
            contentHash = "ch",
            title = "Levels Deck",
            targetAppName = "MOBANT",
            captureIntervalMs = 10_000L,
            renderedSlideCount = 1,
            exportedAtEpochMs = 1000L,
            exportOptionsSummary = "Full",
            steps = listOf(step),
        )
        val encoded = PdfRepoCodec.encodeManifest(manifest)
        val decoded = PdfRepoCodec.decodeManifest(encoded)
        assertNotNull(decoded)
        assertEquals(64, decoded!!.steps.first().level)

        // Legacy manifest without "level" defaults to 0; out-of-range values clamp to 0..100.
        val legacyJson = JSONObject(encoded).apply {
            getJSONArray("steps").getJSONObject(0).remove("level")
        }.toString()
        assertEquals(0, PdfRepoCodec.decodeManifest(legacyJson)!!.steps.first().level)

        val highJson = JSONObject(encoded).apply {
            getJSONArray("steps").getJSONObject(0).put("level", 150)
        }.toString()
        assertEquals(100, PdfRepoCodec.decodeManifest(highJson)!!.steps.first().level)

        val lowJson = JSONObject(encoded).apply {
            getJSONArray("steps").getJSONObject(0).put("level", -5)
        }.toString()
        assertEquals(0, PdfRepoCodec.decodeManifest(lowJson)!!.steps.first().level)

        val baseHash = PdfRepoCodec.computeStepHash("u", 0, "T", "I", null, null, null, null, true, "", "sha")
        val zeroLevelHash = PdfRepoCodec.computeStepHash("u", 0, "T", "I", null, null, null, null, true, "", "sha", level = 0)
        val nonZeroLevelHash = PdfRepoCodec.computeStepHash("u", 0, "T", "I", null, null, null, null, true, "", "sha", level = 42)
        assertEquals(baseHash, zeroLevelHash)
        assertNotEquals(baseHash, nonZeroLevelHash)
    }

    @Test
    fun croppedZoneIndexJsonMatchesSchemaAndCounts() {
        val summary = CroppedZoneZipSummary(
            exportedCount = 2,
            croppedCount = 1,
            fallbackFullImageCount = 1,
            skippedNoZoneCount = 3,
            failedCropCount = 0,
        )
        val entries = listOf(
            CroppedZoneExportEntry(
                entryPath = "images/step_01_intro_crop.png",
                stepUid = "u1",
                orderIndex = 0,
                stepTitle = "Intro",
                level = 48,
                safeZoneStatus = "FOUND",
                cropped = true,
                sourceWidth = 1000,
                sourceHeight = 500,
                cropRectPx = FreeZoneCropMath.computeSafePixelCropRect(0.1f, 0.2f, 0.6f, 0.8f, 1000, 500)!!,
                cropRectNormalized = NormalizedFocusRect(0.1f, 0.2f, 0.6f, 0.8f),
                zoneIndex = 2,
                totalZonesForStep = 3,
            ),
        )
        val jsonText = TutorialCroppedZoneZipExporter.buildIndexJson(
            tutorialTitle = "Demo",
            targetAppName = "MOBANT",
            exportedAtMs = 123456L,
            minLevel = 60,
            maxLevel = 20,
            cropImageFormat = CropImageFormat.JPEG,
            includeUnzonedFallback = true,
            summary = summary,
            entries = entries,
        )
        val root = JSONObject(jsonText)
        assertEquals(TutorialCroppedZoneZipExporter.INDEX_SCHEMA_VERSION, root.getString("schema"))
        assertEquals(20, root.getInt("levelFilterMin"))
        assertEquals(60, root.getInt("levelFilterMax"))
        assertEquals("JPEG", root.getString("cropImageFormat"))
        assertTrue(root.getBoolean("includeUnzonedFallback"))
        assertEquals(2, root.getInt("exportedCount"))
        assertEquals(1, root.getInt("croppedCount"))
        assertEquals(1, root.getInt("fallbackCount"))
        assertEquals(3, root.getInt("skippedNoZoneCount"))
        assertEquals(0, root.getInt("failedCount"))
        val item = root.getJSONArray("items").getJSONObject(0)
        assertEquals(48, item.getInt("level"))
        assertEquals(2, item.getInt("zoneIndex"))
        assertEquals(3, item.getInt("totalZonesForStep"))
        assertTrue(item.getBoolean("cropped"))
        assertEquals(600, item.getJSONObject("cropRectPx").getInt("width"))
    }

    @Test
    fun markdownWalkthroughIncludesLevelFilterAndPerStepLevel() {
        val context = RuntimeEnvironment.getApplication()
        val exporter = TutorialExporter(
            context = context,
            storageEngine = WorkspaceStorageEngine(context),
            artifactDao = DummyArtifactDao,
            handoffEventDao = DummyHandoffDao,
        )
        val project = TutorialProjectEntity(id = 1L, title = "Field Guide", targetAppName = "MOBANT", sessionFolder = "fg")
        val steps = listOf(
            TutorialStepEntity(
                id = 1L,
                tutorialId = 1L,
                orderIndex = 0,
                imageRelativePath = "tutorials/fg/a.png",
                stepTitle = "Cover",
                actionInstruction = "Start here",
                level = 72,
            ),
            TutorialStepEntity(
                id = 2L,
                tutorialId = 1L,
                orderIndex = 1,
                imageRelativePath = "tutorials/fg/b.png",
                stepTitle = "Summary",
                actionInstruction = "Finish",
                level = 15,
            ),
        )
        val md = exporter.buildMarkdownWalkthrough(
            project = project,
            steps = steps,
            pdfFileName = "field_guide.pdf",
            exportedAtMs = 1_700_000_000_000L,
            levelFilterRange = 10 to 80,
        )
        assertTrue(md.contains("- **Level Filter:** 10–80"))
        assertTrue(md.contains("- **Level:** 72/100"))
        assertTrue(md.contains("- **Level:** 15/100"))

        val unfilteredMd = exporter.buildMarkdownWalkthrough(
            project = project,
            steps = steps,
            pdfFileName = "field_guide.pdf",
            exportedAtMs = 1_700_000_000_000L,
            levelFilterRange = null,
        )
        assertFalse(unfilteredMd.contains("- **Level Filter:**"))
    }
}

private object DummyArtifactDao : WorkspaceArtifactDao {
    override fun observeAll() = throw UnsupportedOperationException()
    override fun observeForWorkspace(workspaceId: Long) = throw UnsupportedOperationException()
    override suspend fun getById(id: Long) = null
    override suspend fun getByRelativePath(relativePath: String) = null
    override suspend fun getByWorkspaceAndRelativePath(workspaceId: Long, relativePath: String) = null
    override suspend fun count() = 0
    override suspend fun countForWorkspace(workspaceId: Long) = 0
    override suspend fun insert(artifact: com.example.data.local.WorkspaceArtifactEntity) = 0L
    override suspend fun update(artifact: com.example.data.local.WorkspaceArtifactEntity) = Unit
    override suspend fun deleteById(id: Long) = Unit
}

private object DummyHandoffDao : HandoffEventDao {
    override fun observeRecent() = throw UnsupportedOperationException()
    override fun observeRecentForWorkspace(workspaceId: Long) = throw UnsupportedOperationException()
    override suspend fun insert(event: com.example.data.local.HandoffEventEntity) = Unit
    override suspend fun clearAll() = Unit
    override suspend fun clearForWorkspace(workspaceId: Long) = Unit
}
