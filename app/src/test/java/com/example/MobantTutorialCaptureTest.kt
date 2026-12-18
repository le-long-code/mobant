package com.example

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.capture.CaptureConsentMode
import com.example.capture.LiveCaptureStatus
import com.example.capture.PerceptualFrameHasher
import com.example.capture.TutorialCaptureController
import com.example.capture.TutorialCaptureService
import com.example.capture.TutorialCaptureTileService
import com.example.capture.formatCaptureInterval
import com.example.data.local.MobantDatabase
import com.example.data.repository.TutorialRepository
import com.example.data.storage.WorkspaceStorageEngine
import com.example.ui.tutorials.intervalMsToSliderFraction
import com.example.ui.tutorials.sliderFractionToIntervalMs
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MobantTutorialCaptureTest {

    @Test
    fun `perceptualFrameHasher skips identical frames and detects UI changes and resizes`() {
        val frameA = createMockScreenBitmap(
            width = 320,
            height = 200,
            bgColor = Color.rgb(18, 24, 34),
            accentColor = Color.rgb(0, 188, 212),
            drawCard = false,
        )
        val sigA = PerceptualFrameHasher.computeSignature(frameA)

        // First frame always triggers capture.
        val firstComparison = PerceptualFrameHasher.compare(null, sigA)
        assertTrue(firstComparison.hasChanged)

        // Exact duplicate frame is skipped.
        val frameADuplicate = frameA.copy(Bitmap.Config.ARGB_8888, false)
        val sigADup = PerceptualFrameHasher.computeSignature(frameADuplicate)
        val dupComparison = PerceptualFrameHasher.compare(sigA, sigADup)
        assertFalse(dupComparison.hasChanged)
        assertEquals(0, dupComparison.hammingDistance)

        // Significant UI state change (new modal card drawn) is detected.
        val frameB = createMockScreenBitmap(
            width = 320,
            height = 200,
            bgColor = Color.rgb(18, 24, 34),
            accentColor = Color.rgb(255, 193, 7),
            drawCard = true,
        )
        val sigB = PerceptualFrameHasher.computeSignature(frameB)
        val uiChangeComparison = PerceptualFrameHasher.compare(sigA, sigB)
        assertTrue(uiChangeComparison.hasChanged)

        // Resized viewport (e.g. rotation or multi-window resize) is detected.
        val frameResized = createMockScreenBitmap(
            width = 200,
            height = 320,
            bgColor = Color.rgb(18, 24, 34),
            accentColor = Color.rgb(0, 188, 212),
            drawCard = false,
        )
        val sigResized = PerceptualFrameHasher.computeSignature(frameResized)
        val resizeComparison = PerceptualFrameHasher.compare(sigA, sigResized)
        assertTrue(resizeComparison.hasChanged)

        frameA.recycle()
        frameADuplicate.recycle()
        frameB.recycle()
        frameResized.recycle()
    }

    @Test
    fun `tutorialRepository auto-creates live project and persists captured PNG frames`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, MobantDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val storage = WorkspaceStorageEngine(context)
        val repo = TutorialRepository(context = context, database = db, storageEngine = storage)

        val project = repo.getOrCreateLiveCaptureProject(preferredTutorialId = null)
        assertEquals("Live Screen Tutorial", project.title)

        val bitmap = createMockScreenBitmap(
            width = 160,
            height = 100,
            bgColor = Color.rgb(25, 35, 45),
            accentColor = Color.rgb(77, 208, 225),
            drawCard = true,
        )
        val step = repo.addCapturedFrameStep(
            tutorialId = project.id,
            bitmap = bitmap,
            captureNote = "Auto-captured screen state",
        )
        bitmap.recycle()

        assertNotNull(step)
        assertEquals(0, step!!.orderIndex)
        assertTrue(step.imageRelativePath.endsWith(".png"))
        val savedFile = storage.resolveFile(step.imageRelativePath)
        assertTrue(savedFile.exists())
        assertTrue(savedFile.length() > 0L)

        repo.deleteProject(project)
        db.close()
    }

    @Test
    fun `manifest declares mediaProjection foreground service and Quick Settings tile`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val pm = context.packageManager

        val captureServiceInfo = pm.getServiceInfo(
            ComponentName(context, TutorialCaptureService::class.java),
            PackageManager.GET_META_DATA,
        )
        assertEquals(
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION,
            captureServiceInfo.foregroundServiceType,
        )
        assertFalse(captureServiceInfo.exported)

        val tileServiceInfo = pm.getServiceInfo(
            ComponentName(context, TutorialCaptureTileService::class.java),
            PackageManager.GET_META_DATA,
        )
        assertTrue(tileServiceInfo.exported)
        assertEquals("android.permission.BIND_QUICK_SETTINGS_TILE", tileServiceInfo.permission)
    }

    @Test
    fun `capture controller resets cleanly and creates valid service start intent`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val fakeConsentData = Intent("fake.projection.token")
        val startIntent = TutorialCaptureService.createStartIntent(
            context = context,
            resultCode = Activity.RESULT_OK,
            resultData = fakeConsentData,
            tutorialId = 99L,
            tutorialTitle = "Gemini Walkthrough",
            consentMode = CaptureConsentMode.USER_CHOICE,
            intervalMs = 500L,
        )
        assertEquals(TutorialCaptureService.ACTION_START_CAPTURE, startIntent.action)
        assertEquals(99L, startIntent.getLongExtra(TutorialCaptureService.EXTRA_TUTORIAL_ID, -1L))
        assertEquals("Gemini Walkthrough", startIntent.getStringExtra(TutorialCaptureService.EXTRA_TUTORIAL_TITLE))
        assertEquals(500L, startIntent.getLongExtra(TutorialCaptureService.EXTRA_INTERVAL_MS, -1L))

        TutorialCaptureController.updateState {
            it.copy(status = LiveCaptureStatus.CAPTURING, capturedCount = 3)
        }
        assertTrue(TutorialCaptureController.state.value.isActive)

        TutorialCaptureController.resetToIdle(summary = "Stopped")
        assertFalse(TutorialCaptureController.state.value.isActive)
        assertEquals(LiveCaptureStatus.IDLE, TutorialCaptureController.state.value.status)
    }

    @Test
    fun `tutorialRepository persists per-tutorial capture interval and clamps 0_1s to 60s bounds`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, MobantDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val repo = TutorialRepository(context = context, database = db, storageEngine = WorkspaceStorageEngine(context))

        val fastProject = repo.createProject("Rapid Flow", "Settings", captureIntervalMs = 50L)
        assertEquals(100L, fastProject.captureIntervalMs)

        val slowProject = repo.createProject("Long Idle", "Docs", captureIntervalMs = 90_000L)
        assertEquals(60_000L, slowProject.captureIntervalMs)

        val updated = repo.updateProjectCaptureInterval(fastProject.id, 2_500L)!!
        assertEquals(2_500L, updated.captureIntervalMs)

        assertEquals("0.1s", formatCaptureInterval(100L))
        assertEquals("0.5s", formatCaptureInterval(500L))
        assertEquals("2.5s", formatCaptureInterval(2_500L))
        assertEquals("60s", formatCaptureInterval(60_000L))

        assertEquals(100L, sliderFractionToIntervalMs(0f))
        assertEquals(60_000L, sliderFractionToIntervalMs(1f))
        assertTrue(intervalMsToSliderFraction(1_000L) in 0.3f..0.45f)

        repo.deleteProject(fastProject)
        repo.deleteProject(slowProject)
        db.close()
    }

    private fun createMockScreenBitmap(
        width: Int,
        height: Int,
        bgColor: Int,
        accentColor: Int,
        drawCard: Boolean,
    ): Bitmap {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(bgColor)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accentColor }
        canvas.drawRect(0f, 0f, width.toFloat(), height * 0.14f, paint)
        if (drawCard) {
            paint.color = Color.WHITE
            canvas.drawRect(
                width * 0.18f,
                height * 0.25f,
                width * 0.82f,
                height * 0.78f,
                paint,
            )
        }
        return bmp
    }
}
