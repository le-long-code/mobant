package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.util.Size
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.camera.CameraStreamSettings
import com.example.core.camera.FrameOutputFormat
import com.example.core.camera.FrameSensitivity
import com.example.core.camera.StreamAspectRatio
import com.example.core.camera.StreamResolutionPreset
import com.example.core.camera.VideoExtractorSettings
import com.example.core.camera.VideoMaxResolution
import com.example.core.camera.VideoQualityOption
import com.example.core.miniapp.MiniAppId
import com.example.core.miniapp.MiniAppRegistry
import com.example.data.local.MobantDatabase
import com.example.data.repository.TutorialRepository
import com.example.data.storage.WorkspaceStorageEngine
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MobantFrameworkAndSettingsTest {

    @Test
    fun `miniAppRegistry modules are unique complete and drive navigation and descriptors`() {
        val modules = MiniAppRegistry.modules
        assertEquals(MiniAppId.entries.size, modules.size)
        assertEquals(modules.size, modules.map { it.id }.toSet().size)
        assertEquals(modules.size, modules.map { it.id.route }.toSet().size)

        assertTrue(MiniAppRegistry.navigationModules.any { it.id == MiniAppId.HUB })
        assertEquals(
            modules.mapNotNull { it.descriptor },
            MiniAppRegistry.registeredMiniApps,
        )

        val pairs = MiniAppRegistry.registerableDescriptorsWithIcons()
        assertEquals(MiniAppRegistry.registeredMiniApps.size, pairs.size)
        pairs.forEach { (descriptor, module) ->
            assertEquals(descriptor.id, module.id)
        }

        MiniAppId.entries.forEach { id ->
            assertEquals(id, MiniAppRegistry.moduleFor(id).id)
        }
    }

    @Test
    fun `streamResolutionPreset computes target sizes for 16_9 and 4_3 and null for auto`() {
        assertNull(StreamResolutionPreset.AUTO.targetSizeFor(StreamAspectRatio.RATIO_16_9))
        assertNull(StreamResolutionPreset.AUTO.targetSizeFor(StreamAspectRatio.RATIO_4_3))

        assertEquals(
            Size(854, 480),
            StreamResolutionPreset.SD_480P.targetSizeFor(StreamAspectRatio.RATIO_16_9),
        )
        assertEquals(
            Size(640, 480),
            StreamResolutionPreset.SD_480P.targetSizeFor(StreamAspectRatio.RATIO_4_3),
        )
        assertEquals(
            Size(1280, 720),
            StreamResolutionPreset.HD_720P.targetSizeFor(StreamAspectRatio.RATIO_16_9),
        )
        assertEquals(
            Size(960, 720),
            StreamResolutionPreset.HD_720P.targetSizeFor(StreamAspectRatio.RATIO_4_3),
        )
        assertEquals(
            Size(1920, 1080),
            StreamResolutionPreset.FHD_1080P.targetSizeFor(StreamAspectRatio.RATIO_16_9),
        )
        assertEquals(
            Size(1440, 1080),
            StreamResolutionPreset.FHD_1080P.targetSizeFor(StreamAspectRatio.RATIO_4_3),
        )
    }

    @Test
    fun `capture settings enums enforce ordering mappings and safe fallbacks`() {
        assertTrue(FrameSensitivity.HIGH.dHashThreshold < FrameSensitivity.BALANCED.dHashThreshold)
        assertTrue(FrameSensitivity.BALANCED.dHashThreshold < FrameSensitivity.LOW.dHashThreshold)
        assertTrue(FrameSensitivity.HIGH.cellRatioThreshold < FrameSensitivity.BALANCED.cellRatioThreshold)
        assertTrue(FrameSensitivity.BALANCED.cellRatioThreshold < FrameSensitivity.LOW.cellRatioThreshold)
        assertTrue(FrameSensitivity.HIGH.meanLumaThreshold < FrameSensitivity.BALANCED.meanLumaThreshold)
        assertTrue(FrameSensitivity.BALANCED.meanLumaThreshold < FrameSensitivity.LOW.meanLumaThreshold)
        assertEquals(FrameSensitivity.BALANCED, FrameSensitivity.fromStored("UNKNOWN"))
        assertEquals(FrameSensitivity.HIGH, FrameSensitivity.fromStored(FrameSensitivity.HIGH.name))

        assertEquals("png", FrameOutputFormat.PNG.extension)
        assertEquals("image/png", FrameOutputFormat.PNG.mimeType)
        assertEquals("jpg", FrameOutputFormat.JPEG_92.extension)
        assertEquals("image/jpeg", FrameOutputFormat.JPEG_92.mimeType)
        assertEquals("jpg", FrameOutputFormat.JPEG_80.extension)
        assertEquals("image/jpeg", FrameOutputFormat.JPEG_80.mimeType)
        assertEquals(FrameOutputFormat.PNG, FrameOutputFormat.fromStored("INVALID"))

        assertEquals(VideoQualityOption.FHD, VideoQualityOption.fromStored(null))
        assertEquals(VideoQualityOption.UHD, VideoQualityOption.fromStored("UHD"))
        assertEquals(VideoMaxResolution.P1080, VideoMaxResolution.fromStored("INVALID"))
        assertEquals(VideoMaxResolution.P720, VideoMaxResolution.fromStored("P720"))

        val streamSummary = CameraStreamSettings().summaryLabel
        assertTrue(streamSummary.contains("720p"))
        assertTrue(streamSummary.contains("16:9"))
        assertTrue(streamSummary.contains("PNG"))

        val extractorSummary = VideoExtractorSettings().summaryLabel
        assertTrue(extractorSummary.contains("1080p"))
        assertTrue(extractorSummary.contains("PNG"))
        assertTrue(extractorSummary.contains("30"))
    }

    @Test
    fun `workspaceStorageEngine saves real png and jpeg bitmaps with matching mime types`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val storage = WorkspaceStorageEngine(context)
        val slug = "format_test_session"
        val bitmap = Bitmap.createBitmap(128, 72, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(42, 120, 180))
        }

        val png = storage.saveBitmapToTutorialSession(
            bitmap = bitmap,
            sessionSlug = slug,
            desiredName = "sample.png",
            compressFormat = FrameOutputFormat.PNG.compressFormat,
            quality = FrameOutputFormat.PNG.quality,
            mimeType = FrameOutputFormat.PNG.mimeType,
        )
        val jpeg = storage.saveBitmapToTutorialSession(
            bitmap = bitmap,
            sessionSlug = slug,
            desiredName = "sample.jpg",
            compressFormat = FrameOutputFormat.JPEG_92.compressFormat,
            quality = FrameOutputFormat.JPEG_92.quality,
            mimeType = FrameOutputFormat.JPEG_92.mimeType,
        )
        bitmap.recycle()

        assertNotNull(png)
        assertNotNull(jpeg)
        assertTrue(png!!.file.exists() && png.file.name.endsWith(".png") && png.sizeBytes > 0L)
        assertEquals("image/png", png.mimeType)
        assertTrue(jpeg!!.file.exists() && jpeg.file.name.endsWith(".jpg") && jpeg.sizeBytes > 0L)
        assertEquals("image/jpeg", jpeg.mimeType)

        storage.deleteTutorialSessionDir(slug)
    }

    @Test
    fun `tutorialRepository persists jpeg outputFormat for captured frame steps`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, MobantDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val storage = WorkspaceStorageEngine(context)
        val repo = TutorialRepository(context = context, database = db, storageEngine = storage)

        val project = repo.createProject("JPEG Capture Guide", "Camera Rig")
        val frame = Bitmap.createBitmap(160, 90, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(20, 90, 140))
        }

        val step = repo.addCapturedFrameStep(
            tutorialId = project.id,
            bitmap = frame,
            captureNote = "Compressed camera frame",
            sourceMiniApp = "CAMERA_STREAM",
            sourceTag = "camera_video_frame",
            metadataLabel = "CameraX live stream frame (JPEG 92%)",
            filePrefix = "cam",
            outputFormat = FrameOutputFormat.JPEG_92,
        )
        frame.recycle()

        assertNotNull(step)
        assertTrue(step!!.imageRelativePath.endsWith(".jpg"))
        val artifact = db.artifactDao().getById(step.artifactId!!)
        assertNotNull(artifact)
        assertEquals("image/jpeg", artifact!!.mimeType)
        assertTrue(artifact.name.endsWith(".jpg"))

        repo.deleteProject(project)
        db.close()
    }
}
