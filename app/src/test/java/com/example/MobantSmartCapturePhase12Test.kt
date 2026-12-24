package com.example

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.capture.CaptureConsentMode
import com.example.capture.NormalizedRect
import com.example.capture.OcrAndRedactionEngine
import com.example.capture.OcrTextRegion
import com.example.capture.PerceptualFrameHasher
import com.example.capture.RedactionStyle
import com.example.capture.RollingSignatureWindow
import com.example.capture.SensitiveKind
import com.example.capture.SmartCaptureConfig
import com.example.capture.TriageFlagReason
import com.example.capture.TutorialCaptureService
import com.example.capture.TutorialSlideTriage
import com.example.data.local.MobantDatabase
import com.example.data.repository.TutorialRepository
import com.example.data.storage.WorkspaceStorageEngine
import com.example.ui.tutorials.NormalizedFocusRect
import kotlinx.coroutines.runBlocking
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
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MobantSmartCapturePhase12Test {

    @Test
    fun `system bar mask ignores top status bar clock jitter`() {
        val base = createUiBitmap(320, 400, statusColor = Color.BLACK, drawMiddleBadge = false)
        val clockChanged = createUiBitmap(320, 400, statusColor = Color.WHITE, drawMiddleBadge = false)
        val contentChanged = createUiBitmap(320, 400, statusColor = Color.BLACK, drawMiddleBadge = true)

        val sigBase = PerceptualFrameHasher.computeSignature(base, ignoreSystemBars = true)
        val sigClock = PerceptualFrameHasher.computeSignature(clockChanged, ignoreSystemBars = true)
        val sigContent = PerceptualFrameHasher.computeSignature(contentChanged, ignoreSystemBars = true)

        assertFalse(PerceptualFrameHasher.compare(sigBase, sigClock).hasChanged)
        assertTrue(PerceptualFrameHasher.compare(sigBase, sigContent).hasChanged)

        base.recycle()
        clockChanged.recycle()
        contentChanged.recycle()
    }

    @Test
    fun `blank frame detection and rolling revisit window work accurately`() {
        val blankBlack = Bitmap.createBitmap(240, 240, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.BLACK)
        }
        val sigBlank = PerceptualFrameHasher.computeSignature(blankBlack, ignoreSystemBars = true)
        assertTrue(PerceptualFrameHasher.isBlankOrSolidFrame(sigBlank))

        val screenA = createUiBitmap(240, 240, statusColor = Color.DKGRAY, drawMiddleBadge = false)
        val screenB = createUiBitmap(240, 240, statusColor = Color.DKGRAY, drawMiddleBadge = true)
        val sigA = PerceptualFrameHasher.computeSignature(screenA, ignoreSystemBars = true)
        val sigB = PerceptualFrameHasher.computeSignature(screenB, ignoreSystemBars = true)
        assertFalse(PerceptualFrameHasher.isBlankOrSolidFrame(sigA))

        val window = RollingSignatureWindow(capacity = 5)
        window.record(sigA)
        window.record(sigB)

        val revisitA = window.findMatch(sigA)
        assertNotNull(revisitA)
        assertEquals(1, revisitA!!.matchedIndexFromNewest)

        val dupA = PerceptualFrameHasher.computeSignature(screenA, ignoreSystemBars = true)
        assertTrue(PerceptualFrameHasher.isStableTransition(sigA, dupA))
        assertFalse(PerceptualFrameHasher.isStableTransition(sigA, sigB))

        blankBlack.recycle()
        screenA.recycle()
        screenB.recycle()
    }

    @Test
    fun `computeChangedRegion locates isolated UI change and skips full-screen replacement`() {
        val before = createUiBitmap(320, 320, statusColor = Color.DKGRAY, drawMiddleBadge = false)
        val after = createUiBitmap(320, 320, statusColor = Color.DKGRAY, drawMiddleBadge = true)
        val completelyDifferent = Bitmap.createBitmap(320, 320, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(240, 240, 240))
        }

        val sigBefore = PerceptualFrameHasher.computeSignature(before, ignoreSystemBars = true)
        val sigAfter = PerceptualFrameHasher.computeSignature(after, ignoreSystemBars = true)
        val sigAll = PerceptualFrameHasher.computeSignature(completelyDifferent, ignoreSystemBars = true)

        val region = PerceptualFrameHasher.computeChangedRegion(sigBefore, sigAfter)
        assertNotNull(region)
        assertTrue(region!!.x in 0f..0.6f)
        assertTrue(region.y in 0.2f..0.8f)
        assertTrue(region.width in 0.1f..0.7f)
        assertTrue(region.height in 0.1f..0.7f)

        assertNull(PerceptualFrameHasher.computeChangedRegion(sigBefore, sigBefore))
        assertNull(PerceptualFrameHasher.computeChangedRegion(sigBefore, sigAll))

        before.recycle()
        after.recycle()
        completelyDifferent.recycle()
    }

    @Test
    fun `sensitive text classifier and headline suggestion handle PII safely`() {
        val lines = listOf(
            OcrTextRegion("10:42 AM", NormalizedRect(0.02f, 0.01f, 0.18f, 0.04f)),
            OcrTextRegion("user@example.com", NormalizedRect(0.10f, 0.20f, 0.60f, 0.25f)),
            OcrTextRegion("sk-1234567890abcdefghijklmnop", NormalizedRect(0.10f, 0.30f, 0.80f, 0.35f)),
            OcrTextRegion("4111 1111 1111 1111", NormalizedRect(0.10f, 0.40f, 0.70f, 0.45f)),
            OcrTextRegion("Call (415) 555-0199 now", NormalizedRect(0.10f, 0.50f, 0.70f, 0.55f)),
            OcrTextRegion("Host: 192.168.1.42", NormalizedRect(0.10f, 0.60f, 0.60f, 0.65f)),
            OcrTextRegion("Workspace Settings", NormalizedRect(0.10f, 0.10f, 0.60f, 0.15f)),
        )

        val matches = OcrAndRedactionEngine.detectSensitiveRegions(lines)
        assertEquals(5, matches.size)
        val kinds = matches.map { it.kind }.toSet()
        assertTrue(SensitiveKind.EMAIL in kinds)
        assertTrue(SensitiveKind.API_KEY_OR_TOKEN in kinds)
        assertTrue(SensitiveKind.CARD_NUMBER in kinds)
        assertTrue(SensitiveKind.PHONE in kinds)
        assertTrue(SensitiveKind.IPV4 in kinds)

        val headline = OcrAndRedactionEngine.suggestHeadlineFromOcr(
            "10:42 AM\nuser@example.com\nWorkspace Settings\nTap to continue",
        )
        assertEquals("Workspace Settings", headline)
    }

    @Test
    fun `applyRedactionBoxes obscures target region in both solid and pixelate styles`() {
        val src = Bitmap.createBitmap(200, 120, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(src)
        canvas.drawColor(Color.WHITE)
        val stripePaint = Paint().apply { color = Color.RED }
        for (x in 20 until 120 step 8) {
            canvas.drawRect(x.toFloat(), 30f, (x + 4).toFloat(), 70f, stripePaint)
        }
        val box = listOf(NormalizedRect(0.10f, 0.25f, 0.60f, 0.58f))

        val solid = OcrAndRedactionEngine.applyRedactionBoxes(src, box, RedactionStyle.SOLID_BAR)
        assertNotEquals(Color.WHITE, solid.getPixel(40, 50))
        assertNotEquals(Color.RED, solid.getPixel(40, 50))

        val pix = OcrAndRedactionEngine.applyRedactionBoxes(src, box, RedactionStyle.PIXELATE)
        assertEquals(src.width, pix.width)
        assertEquals(src.height, pix.height)

        solid.recycle()
        pix.recycle()
        src.recycle()
    }

    @Test
    fun `smart capture config round-trips through service intent extras`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertTrue(SmartCaptureConfig().recursiveCropBorders)

        val cfg = SmartCaptureConfig(
            ignoreSystemBars = false,
            detectRevisits = true,
            requireSettleFrame = false,
            skipBlankFrames = true,
            autoSpotlightDiff = true,
            recursiveCropBorders = false,
            maxSessionSteps = 50,
            idleAutoPauseMs = 120_000L,
        )
        val intent = TutorialCaptureService.createStartIntent(
            context = context,
            resultCode = Activity.RESULT_OK,
            resultData = Intent("token"),
            tutorialId = 7L,
            tutorialTitle = "Smart Flow",
            consentMode = CaptureConsentMode.USER_CHOICE,
            intervalMs = 2_000L,
            smartConfig = cfg,
        )
        val decoded = TutorialCaptureService.readSmartConfigExtras(intent)
        assertEquals(cfg, decoded)
        assertFalse(decoded.recursiveCropBorders)
    }

    @Test
    fun `triage flags blank duplicate revisit and repository bulk ops persist cleanly`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, MobantDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val storage = WorkspaceStorageEngine(context)
        val repo = TutorialRepository(context = context, database = db, storageEngine = storage)

        val project = repo.createProject("Triage Demo", "MOBANT")
        val bmpA = createUiBitmap(240, 240, statusColor = Color.DKGRAY, drawMiddleBadge = false)
        val bmpB = createUiBitmap(240, 240, statusColor = Color.DKGRAY, drawMiddleBadge = true)
        val bmpBlank = Bitmap.createBitmap(240, 240, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.BLACK)
        }

        val s0 = repo.addCapturedFrameStep(project.id, bmpA)!! // accepted A
        val s1 = repo.addCapturedFrameStep(project.id, bmpA)!! // duplicate A
        val s2 = repo.addCapturedFrameStep(project.id, bmpBlank)!! // blank
        val s3 = repo.addCapturedFrameStep(project.id, bmpB)!! // accepted B (with focus candidate)
        val s4 = repo.addCapturedFrameStep(project.id, bmpA)!! // revisit A

        val report = TutorialSlideTriage.analyzeSteps(
            steps = listOf(s0, s1, s2, s3, s4),
            resolveFile = storage::resolveFile,
            ignoreSystemBars = true,
        )

        assertEquals(TriageFlagReason.DUPLICATE, report.items.first { it.stepId == s1.id }.flagReason)
        assertEquals(TriageFlagReason.BLANK, report.items.first { it.stepId == s2.id }.flagReason)
        assertNull(report.items.first { it.stepId == s3.id }.flagReason)
        assertNotNull(report.items.first { it.stepId == s3.id }.suggestedFocusRect)
        assertEquals(TriageFlagReason.REVISIT, report.items.first { it.stepId == s4.id }.flagReason)

        // Bulk exclude, OCR update, auto-focus apply, and purge re-indexing
        repo.setStepsIncluded(project.id, listOf(s1.id, s2.id), isIncluded = false)
        repo.updateStepOcr(s3.id, "Export Ready", "DONE")
        val focusRect = report.items.first { it.stepId == s3.id }.suggestedFocusRect!!
        repo.applyAutoFocusSuggestions(project.id, mapOf(s3.id to focusRect))

        val afterUpdate = db.tutorialDao().getStepsForProjectSync(project.id)
        assertFalse(afterUpdate.first { it.id == s1.id }.isIncluded)
        assertEquals("Export Ready", afterUpdate.first { it.id == s3.id }.ocrText)
        assertNotNull(NormalizedFocusRect.fromStep(afterUpdate.first { it.id == s3.id }))

        val remaining = repo.deleteStepsByIds(project.id, listOf(s1.id, s2.id))
        assertEquals(3, remaining.size)
        assertEquals(listOf(0, 1, 2), remaining.map { it.orderIndex })

        bmpA.recycle()
        bmpB.recycle()
        bmpBlank.recycle()
        repo.deleteProject(project)
        db.close()
    }

    private fun createUiBitmap(
        width: Int,
        height: Int,
        statusColor: Int,
        drawMiddleBadge: Boolean,
    ): Bitmap {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.rgb(24, 30, 42))
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        // Top status bar region (inside top 5%, should be masked out when ignoreSystemBars = true).
        paint.color = statusColor
        canvas.drawRect(0f, 0f, width.toFloat(), height * 0.045f, paint)

        // Main persistent layout card
        paint.color = Color.rgb(42, 54, 72)
        canvas.drawRect(width * 0.08f, height * 0.14f, width * 0.92f, height * 0.86f, paint)

        // Optional isolated UI change (e.g., modal badge/button in lower middle)
        if (drawMiddleBadge) {
            paint.color = Color.rgb(255, 214, 0)
            canvas.drawRect(width * 0.25f, height * 0.42f, width * 0.72f, height * 0.64f, paint)
        }
        return bmp
    }
}
