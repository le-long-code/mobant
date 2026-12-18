package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.capture.PerceptualFrameHasher
import com.example.capture.TitleCardGenerator
import com.example.capture.TitleCardStyle
import com.example.capture.VideoFrameExtractor
import com.example.capture.formatVideoTimestamp
import com.example.data.local.MobantDatabase
import com.example.data.repository.TutorialRepository
import com.example.data.storage.WorkspaceStorageEngine
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MobantTutorialInputSourcesTest {

    @Test
    fun `camera perceptual thresholds are relaxed compared to screen capture defaults`() {
        assertTrue(PerceptualFrameHasher.CAMERA_DHASH_THRESHOLD > PerceptualFrameHasher.DEFAULT_DHASH_THRESHOLD)
        assertTrue(PerceptualFrameHasher.CAMERA_CELL_RATIO_THRESHOLD > PerceptualFrameHasher.DEFAULT_CELL_RATIO_THRESHOLD)
        assertTrue(PerceptualFrameHasher.CAMERA_MEAN_LUMA_THRESHOLD > PerceptualFrameHasher.DEFAULT_MEAN_LUMA_THRESHOLD)
    }

    @Test
    fun `video timestamp formatter and sample timestamp builder work cleanly`() {
        assertEquals("00:00.0", formatVideoTimestamp(0L))
        assertEquals("00:12.4", formatVideoTimestamp(12_400L))
        assertEquals("02:05.9", formatVideoTimestamp(125_900L))

        val samples = VideoFrameExtractor.buildSampleTimestamps(
            durationMs = 10_000L,
            intervalMs = 2_000L,
            maxFrames = 10,
        )
        assertEquals(listOf(0L, 2_000L, 4_000L, 6_000L, 8_000L, 10_000L), samples)

        val capped = VideoFrameExtractor.buildSampleTimestamps(
            durationMs = 60_000L,
            intervalMs = 1_000L,
            maxFrames = 5,
        )
        assertEquals(5, capped.size)
        assertTrue(VideoFrameExtractor.buildSampleTimestamps(0L, 1_000L, 10).isEmpty())
    }

    @Test
    fun `titleCardGenerator renders expected dimensions across all styles`() {
        TitleCardStyle.entries.forEach { style ->
            val bitmap = TitleCardGenerator.render(
                headline = "Getting Started",
                body = "Step overview and prerequisites.",
                badgeLabel = "INTRO",
                style = style,
                width = 640,
                height = 360,
            )
            assertEquals(640, bitmap.width)
            assertEquals(360, bitmap.height)
            bitmap.recycle()
        }
    }

    @Test
    fun `tutorialRepository persists source provenance for camera stream video frames and title cards`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, MobantDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val storage = WorkspaceStorageEngine(context)
        val repo = TutorialRepository(context = context, database = db, storageEngine = storage)

        val project = repo.createProject("Multi-Source Guide", "Hardware Rig")

        val fakeFrame = Bitmap.createBitmap(160, 90, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(30, 50, 70))
        }
        val camStep = repo.addCapturedFrameStep(
            tutorialId = project.id,
            bitmap = fakeFrame,
            captureNote = "Camera stream snapshot",
            sourceMiniApp = "CAMERA_STREAM",
            sourceTag = "camera_video_frame",
            metadataLabel = "CameraX live stream frame",
            filePrefix = "cam",
        )
        val videoStep = repo.addCapturedFrameStep(
            tutorialId = project.id,
            bitmap = fakeFrame,
            captureNote = "Extracted at 00:04.0",
            sourceMiniApp = "VIDEO_FRAME",
            sourceTag = "video_frame",
            metadataLabel = "Video frame (00:04.0)",
            filePrefix = "vframe",
        )
        fakeFrame.recycle()

        val cardStep = repo.addTitleCardStep(
            tutorialId = project.id,
            headline = "Safety Checklist",
            body = "• Wear eye protection",
            badgeLabel = "NOTE",
            style = TitleCardStyle.BLUEPRINT_TEAL,
        )

        assertNotNull(camStep)
        assertNotNull(videoStep)
        assertNotNull(cardStep)
        assertEquals("Safety Checklist", cardStep!!.stepTitle)
        assertTrue(camStep!!.imageRelativePath.contains("cam_"))
        assertTrue(videoStep!!.imageRelativePath.contains("vframe_"))
        assertTrue(cardStep.imageRelativePath.contains("card_"))

        val camArtifact = db.artifactDao().getById(camStep.artifactId!!)!!
        assertEquals("CAMERA_STREAM", camArtifact.sourceMiniApp)
        assertTrue(camArtifact.tags.contains("camera_video_frame"))

        val videoArtifact = db.artifactDao().getById(videoStep.artifactId!!)!!
        assertEquals("VIDEO_FRAME", videoArtifact.sourceMiniApp)
        assertTrue(videoArtifact.tags.contains("video_frame"))

        val cardArtifact = db.artifactDao().getById(cardStep.artifactId!!)!!
        assertEquals("TITLE_CARD", cardArtifact.sourceMiniApp)
        assertTrue(cardArtifact.tags.contains("title_card"))

        repo.deleteProject(project)
        db.close()
    }
}
