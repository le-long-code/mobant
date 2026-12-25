package com.example

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.pressKey
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.export.PdfContentMode
import com.example.data.export.PdfDocumentWriter
import com.example.data.export.PdfPageOrientation
import com.example.data.export.PdfPageSizePreset
import com.example.data.export.TutorialExportFormat
import com.example.data.export.TutorialPdfExportOptions
import com.example.data.local.MobantDatabase
import com.example.data.local.TutorialProjectEntity
import com.example.data.local.TutorialStepEntity
import com.example.data.repository.TutorialRepository
import com.example.data.storage.WorkspaceStorageEngine
import com.example.ui.theme.MobantTheme
import com.example.ui.tutorials.NormalizedFocusRect
import com.example.ui.tutorials.SpotlightHandle
import com.example.ui.tutorials.TutorialExportOptionsDialog
import com.example.ui.tutorials.TutorialSlideshowPlayer
import com.example.ui.tutorials.TutorialStepEditorPane
import com.example.ui.viewmodel.MobantViewModel
import java.io.File
import java.util.zip.ZipInputStream
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MobantTutorialSprint3Test {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `normalizedFocusRect clamps moves and resizes all four corners within bounds`() {
        val raw = NormalizedFocusRect(x = -0.2f, y = 0.9f, width = 0.4f, height = 0.4f).clamped()
        assertEquals(0f, raw.x, 0.0001f)
        assertEquals(0.6f, raw.y, 0.0001f)
        assertEquals(0.4f, raw.width, 0.0001f)
        assertEquals(0.4f, raw.height, 0.0001f)

        val moved = raw.moveBy(dxNormalized = 0.8f, dyNormalized = -0.7f)
        assertEquals(0.6f, moved.x, 0.0001f)
        assertEquals(0f, moved.y, 0.0001f)
        assertEquals(0.4f, moved.width, 0.0001f)

        val resizedBr = NormalizedFocusRect(0.2f, 0.2f, 0.3f, 0.3f)
            .resizeHandle(SpotlightHandle.BOTTOM_RIGHT, dxNormalized = 0.1f, dyNormalized = -0.1f)
        assertEquals(0.4f, resizedBr.width, 0.0001f)
        assertEquals(0.2f, resizedBr.height, 0.0001f)

        val resizedTl = NormalizedFocusRect(0.2f, 0.2f, 0.3f, 0.3f)
            .resizeHandle(SpotlightHandle.TOP_LEFT, dxNormalized = -0.1f, dyNormalized = 0.05f)
        assertEquals(0.1f, resizedTl.x, 0.0001f)
        assertEquals(0.4f, resizedTl.width, 0.0001f)
        assertEquals(0.25f, resizedTl.y, 0.0001f)
        assertEquals(0.25f, resizedTl.height, 0.0001f)
    }

    @Test
    fun `tutorialRepository persists and clears focus coordinates on TutorialStepEntity`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, MobantDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val storage = WorkspaceStorageEngine(context)
        val repo = TutorialRepository(context = context, database = db, storageEngine = storage)

        val project = repo.createProject("Focus Persistence", "MOBANT")
        val bmp = createSolidTestBitmap(160, 120, Color.rgb(30, 40, 50))
        val step = repo.addCapturedFrameStep(project.id, bmp, "Tap button")!!
        bmp.recycle()

        val focused = repo.updateStepFocus(
            step = step,
            focusX = 0.15f,
            focusY = 0.25f,
            focusWidth = 0.40f,
            focusHeight = 0.30f,
        )
        assertEquals(0.15f, focused.focusX!!, 0.0001f)
        assertEquals(0.25f, focused.focusY!!, 0.0001f)
        assertEquals(0.40f, focused.focusWidth!!, 0.0001f)
        assertEquals(0.30f, focused.focusHeight!!, 0.0001f)

        val reloaded = db.tutorialDao().getStepsForProjectSync(project.id).first()
        assertNotNull(NormalizedFocusRect.fromStep(reloaded))

        val cleared = repo.updateStepFocus(reloaded, null, null, null, null)
        assertNull(cleared.focusX)
        assertNull(cleared.focusY)
        assertNull(cleared.focusWidth)
        assertNull(cleared.focusHeight)

        repo.deleteProject(project)
        db.close()
    }

    @Test
    fun `tutorialExporter renders PDF and Markdown for included steps and records handoff`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, MobantDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val storage = WorkspaceStorageEngine(context)
        var renderedPages = 0
        var pagesHadNonWhiteContent = true
        val testPdfWriter = PdfDocumentWriter { outputFile, pageWidth, pageHeight, pageCount, drawPage ->
            renderedPages = pageCount
            for (i in 0 until pageCount) {
                val pageBmp = Bitmap.createBitmap(pageWidth, pageHeight, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(pageBmp)
                drawPage(i, canvas)
                // Verify TutorialExporter actually drew content (not a blank page)
                val centerPixel = pageBmp.getPixel(pageWidth / 2, pageHeight / 3)
                if (centerPixel == Color.WHITE) {
                    pagesHadNonWhiteContent = false
                }
                pageBmp.recycle()
            }
            outputFile.writeText("%PDF-1.4\n%MOBANT test pages=$pageCount\n%%EOF\n")
        }
        val repo = TutorialRepository(
            context = context,
            database = db,
            storageEngine = storage,
            pdfWriter = testPdfWriter,
        )

        val project = repo.createProject("Tablet Onboarding", "MOBANT")
        val bmp1 = createSolidTestBitmap(320, 200, Color.rgb(18, 52, 86))
        val bmp2 = createSolidTestBitmap(320, 200, Color.rgb(90, 40, 20))
        val bmp3 = createSolidTestBitmap(320, 200, Color.rgb(20, 90, 60))

        val s1 = repo.addCapturedFrameStep(project.id, bmp1)!!
        val s2 = repo.addCapturedFrameStep(project.id, bmp2)!!
        val s3 = repo.addCapturedFrameStep(project.id, bmp3)!!
        bmp1.recycle()
        bmp2.recycle()
        bmp3.recycle()

        repo.updateStep(
            step = s1,
            stepTitle = "Open Workspace",
            actionInstruction = "Tap the Files tab on the rail.",
            isIncluded = true,
            focusX = 0.1f,
            focusY = 0.2f,
            focusWidth = 0.3f,
            focusHeight = 0.25f,
        )
        repo.updateStep(
            step = s2,
            stepTitle = "Skipped Frame",
            actionInstruction = "Should not export.",
            isIncluded = false,
        )
        repo.updateStep(
            step = s3,
            stepTitle = "Share Artifact",
            actionInstruction = "Tap Share to open Android Sharesheet.",
            isIncluded = true,
        )

        val result = repo.exportSlideshow(project)
        val pdfArtifact = result.pdfArtifact!!
        val mdArtifact = result.markdownArtifact!!
        assertEquals(2, renderedPages)
        assertTrue(pagesHadNonWhiteContent)
        assertEquals(2, result.slideCount)
        assertEquals("application/pdf", pdfArtifact.mimeType)
        assertEquals("text/markdown", mdArtifact.mimeType)

        val pdfFile = storage.resolveFile(pdfArtifact.relativePath)
        assertTrue(pdfFile.exists())
        assertTrue(pdfFile.length() > 10L)
        val pdfHeader = pdfFile.inputStream().use { input ->
            val buf = ByteArray(5)
            input.read(buf)
            String(buf, Charsets.US_ASCII)
        }
        assertEquals("%PDF-", pdfHeader)

        val mdText = storage.readTextFile(mdArtifact.relativePath)
        assertTrue(mdText.contains("# Tablet Onboarding"))
        assertTrue(mdText.contains("## Step 1: Open Workspace"))
        assertTrue(mdText.contains("## Step 2: Share Artifact"))
        assertFalse(mdText.contains("Skipped Frame"))
        assertTrue(mdText.contains("Spotlight Callout"))

        // Verify FileProvider URIs resolve cleanly for both artifacts
        val pdfUri = storage.getShareUri(pdfArtifact.relativePath)
        val mdUri = storage.getShareUri(mdArtifact.relativePath)
        assertEquals("content", pdfUri.scheme)
        assertEquals("content", mdUri.scheme)

        // Verify cross-app handoff event recorded
        val handoffs = db.handoffEventDao().observeRecent().first()
        assertTrue(
            handoffs.any {
                it.fromMiniApp == "Tutorials" &&
                    it.toMiniApp == "File Manager" &&
                    it.artifactName.contains(pdfArtifact.name)
            },
        )

        repo.deleteProject(project)
        db.close()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `slideshowPlayer plays only included steps renders spotlight and supports tap and keyboard nav`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val storage = WorkspaceStorageEngine(context)
        val imgFile = storage.createTargetFile(WorkspaceStorageEngine.FOLDER_TUTORIALS, "slide_test.png")
        val bmp = createSolidTestBitmap(320, 180, Color.rgb(16, 24, 32))
        imgFile.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()
        val relPath = storage.relativePathFor(imgFile)

        val project = TutorialProjectEntity(
            id = 1L,
            title = "Camera Handoff Tour",
            targetAppName = "MOBANT",
            sessionFolder = "camera_tour",
        )
        val steps = listOf(
            TutorialStepEntity(
                id = 10L,
                tutorialId = 1L,
                orderIndex = 0,
                imageRelativePath = relPath,
                stepTitle = "First Included Slide",
                actionInstruction = "Tap the highlighted target.",
                focusX = 0.2f,
                focusY = 0.2f,
                focusWidth = 0.35f,
                focusHeight = 0.25f,
                isIncluded = true,
            ),
            TutorialStepEntity(
                id = 11L,
                tutorialId = 1L,
                orderIndex = 1,
                imageRelativePath = relPath,
                stepTitle = "Excluded Reference Slide",
                actionInstruction = "Should stay hidden.",
                isIncluded = false,
            ),
            TutorialStepEntity(
                id = 12L,
                tutorialId = 1L,
                orderIndex = 2,
                imageRelativePath = relPath,
                stepTitle = "Second Included Slide",
                actionInstruction = "Confirm saved QR file.",
                isIncluded = true,
            ),
        )

        var closed = false
        composeTestRule.setContent {
            MobantTheme {
                TutorialSlideshowPlayer(
                    project = project,
                    steps = steps,
                    resolveImageFile = { path -> storage.resolveFile(path) },
                    onClose = { closed = true },
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("slideshow_counter_text").assertTextContains("SLIDE 1 / 2")
        composeTestRule.onNodeWithTag("slideshow_step_title").assertTextContains("First Included Slide")
        composeTestRule.onNodeWithTag("slideshow_spotlight_overlay_10").assertExists()
        composeTestRule.onNodeWithTag("slideshow_prev_button").assertIsNotEnabled()
        composeTestRule.onNodeWithTag("slideshow_next_button").assertIsEnabled()

        // Advance via Next button -> skips excluded slide 11, lands on slide 12
        composeTestRule.onNodeWithTag("slideshow_next_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("slideshow_counter_text").assertTextContains("SLIDE 2 / 2")
        composeTestRule.onNodeWithTag("slideshow_step_title").assertTextContains("Second Included Slide")
        composeTestRule.onNodeWithTag("slideshow_prev_button").assertIsEnabled()
        composeTestRule.onNodeWithTag("slideshow_next_button").assertIsNotEnabled()

        // Navigate back via Left Arrow keyboard key
        composeTestRule.onNodeWithTag("slideshow_player_root").performKeyInput {
            pressKey(Key.DirectionLeft)
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("slideshow_counter_text").assertTextContains("SLIDE 1 / 2")

        // Close slideshow
        composeTestRule.onNodeWithTag("slideshow_close_button").performClick()
        composeTestRule.waitForIdle()
        assertTrue(closed)

        imgFile.delete()
    }

    @Test
    fun `stepEditorPane clear focus button clears spotlight and enables add spotlight`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val viewModel = MobantViewModel(app)
        val storage = viewModel.tutorialRepository.storageEngine
        val project = viewModel.tutorialRepository.createProject("Editor Focus UI", "MOBANT")
        val bmp = createSolidTestBitmap(240, 160, Color.rgb(30, 50, 70))
        val rawStep = viewModel.tutorialRepository.addCapturedFrameStep(project.id, bmp)!!
        bmp.recycle()

        val focusedStep = viewModel.tutorialRepository.updateStepFocus(
            step = rawStep,
            focusX = 0.25f,
            focusY = 0.25f,
            focusWidth = 0.4f,
            focusHeight = 0.3f,
        )

        composeTestRule.setContent {
            MobantTheme {
                TutorialStepEditorPane(
                    step = focusedStep,
                    totalSteps = 1,
                    viewModel = viewModel,
                    showBackButton = false,
                    onBack = {},
                    onPickMoreScreenshots = {},
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("tutorial_layer_spotlight_chip").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("tutorial_dimmed_preview_chip").assertIsEnabled()
        composeTestRule.onNodeWithTag("tutorial_clear_focus_button").assertIsEnabled()

        composeTestRule.onNodeWithTag("tutorial_clear_focus_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("tutorial_clear_focus_button").assertIsNotEnabled()
        composeTestRule.onNodeWithTag("tutorial_add_focus_button").assertExists()

        // Cleanup
        viewModel.tutorialRepository.deleteProject(project)
        Unit
    }

    @Test
    fun `tutorialExporter supports imagesOnly mode without header or footer and respects resolution and orientation`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, MobantDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val storage = WorkspaceStorageEngine(context)

        val capturedPageSizes = mutableListOf<Pair<Int, Int>>()
        var textCallCount = 0
        var lineCallCount = 0
        var bitmapCallCount = 0
        var lastBitmapDst: android.graphics.RectF? = null

        val writer = object : PdfDocumentWriter {
            override fun writePdf(
                outputFile: File,
                pageWidth: Int,
                pageHeight: Int,
                pageCount: Int,
                drawPage: (pageIndex: Int, canvas: Canvas) -> Unit,
            ) = Unit

            override fun writePdfWithPageSizes(
                outputFile: File,
                pageSizes: List<Pair<Int, Int>>,
                drawPage: (pageIndex: Int, pageWidth: Int, pageHeight: Int, canvas: Canvas) -> Unit,
            ) {
                capturedPageSizes.addAll(pageSizes)
                pageSizes.forEachIndexed { idx, (w, h) ->
                    val recordingCanvas = object : Canvas() {
                        override fun drawText(text: String, x: Float, y: Float, paint: Paint) {
                            textCallCount++
                        }

                        override fun drawLine(startX: Float, startY: Float, stopX: Float, stopY: Float, paint: Paint) {
                            lineCallCount++
                        }

                        override fun drawBitmap(bitmap: Bitmap, src: android.graphics.Rect?, dst: android.graphics.RectF, paint: Paint?) {
                            bitmapCallCount++
                            lastBitmapDst = android.graphics.RectF(dst)
                        }
                    }
                    drawPage(idx, w, h, recordingCanvas)
                }
                outputFile.writeText("%PDF-1.4\n%%EOF\n")
            }
        }

        val repo = TutorialRepository(
            context = context,
            database = db,
            storageEngine = storage,
            pdfWriter = writer,
        )
        val project = repo.createProject("Images Only Export", "MOBANT")
        val landscapeBmp = createSolidTestBitmap(640, 360, Color.rgb(12, 75, 110))
        val step = repo.addCapturedFrameStep(project.id, landscapeBmp)!!
        landscapeBmp.recycle()
        repo.updateStep(step, "Should Not Render Text", "Should Not Render Footer", isIncluded = true)

        val options1080Landscape = TutorialPdfExportOptions(
            contentMode = PdfContentMode.IMAGES_ONLY,
            orientation = PdfPageOrientation.LANDSCAPE,
            pageSizePreset = PdfPageSizePreset.SCREEN_1080P,
        )
        val result1080 = repo.exportSlideshow(project, options1080Landscape)
        assertEquals(listOf(1920 to 1080), capturedPageSizes)
        assertEquals(0, textCallCount)
        assertEquals(0, lineCallCount)
        assertEquals(1, bitmapCallCount)
        assertTrue((lastBitmapDst?.width() ?: 0f) > 1800f)
        assertEquals(PdfContentMode.IMAGES_ONLY, result1080.options.contentMode)

        capturedPageSizes.clear()
        bitmapCallCount = 0
        val optionsNative = TutorialPdfExportOptions(
            contentMode = PdfContentMode.IMAGES_ONLY,
            orientation = PdfPageOrientation.AUTO,
            pageSizePreset = PdfPageSizePreset.NATIVE_IMAGE,
        )
        repo.exportSlideshow(project, optionsNative)
        assertEquals(listOf(640 to 360), capturedPageSizes)
        assertEquals(0, textCallCount)
        assertEquals(0, lineCallCount)
        assertEquals(1, bitmapCallCount)
        assertEquals(640f, lastBitmapDst?.width() ?: 0f, 0.5f)
        assertEquals(360f, lastBitmapDst?.height() ?: 0f, 0.5f)

        repo.deleteProject(project)
        db.close()
    }

    @Test
    fun `exportOptionsDialog lets user pick imagesOnly landscape and 1080p preset`() {
        var confirmed: TutorialPdfExportOptions? = null

        composeTestRule.setContent {
            MobantTheme {
                TutorialExportOptionsDialog(
                    projectTitle = "Demo Tour",
                    slideCount = 4,
                    initialOptions = TutorialPdfExportOptions(),
                    onDismiss = {},
                    onConfirmExport = { confirmed = it },
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("export_mode_IMAGES_ONLY").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("export_size_SCREEN_1080P").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("export_orientation_LANDSCAPE").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("tutorial_export_confirm_button").performClick()
        composeTestRule.waitForIdle()

        assertEquals(
            TutorialPdfExportOptions(
                contentMode = PdfContentMode.IMAGES_ONLY,
                orientation = PdfPageOrientation.LANDSCAPE,
                pageSizePreset = PdfPageSizePreset.SCREEN_1080P,
            ),
            confirmed,
        )
    }

    @Test
    fun `tutorialExporter zipArchive mode nests PDF portable Markdown and images inside root subfolder`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, MobantDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val storage = WorkspaceStorageEngine(context)
        val writer = PdfDocumentWriter { outputFile, _, _, pageCount, _ ->
            outputFile.writeText("%PDF-1.4\n%MOBANT zip test pages=$pageCount\n%%EOF\n")
        }
        val repo = TutorialRepository(
            context = context,
            database = db,
            storageEngine = storage,
            pdfWriter = writer,
        )

        val project = repo.createProject("Organized Zip Guide", "MOBANT")
        val bmp1 = createSolidTestBitmap(240, 160, Color.rgb(18, 52, 86))
        val bmp2 = createSolidTestBitmap(240, 160, Color.rgb(20, 90, 60))
        val s1 = repo.addCapturedFrameStep(project.id, bmp1, "First Step")!!
        val s2 = repo.addCapturedFrameStep(project.id, bmp2, "Second Step")!!
        bmp1.recycle()
        bmp2.recycle()
        repo.updateStep(s1, "First Step", "Tap Save.", isIncluded = true)
        repo.updateStep(s2, "Second Step", "Confirm export.", isIncluded = true)

        val result = repo.exportSlideshow(
            project,
            TutorialPdfExportOptions(exportFormat = TutorialExportFormat.ZIP_ARCHIVE),
        )

        assertNull(result.pdfArtifact)
        assertNull(result.markdownArtifact)
        val zipArtifact = result.zipArtifact!!
        val rootFolder = result.zipRootFolderName!!
        assertEquals("application/zip", zipArtifact.mimeType)
        assertEquals(2, result.zipImageCount)
        assertTrue(rootFolder.startsWith("organized_zip_guide_"))

        val zipFile = storage.resolveFile(zipArtifact.relativePath)
        assertTrue(zipFile.exists())

        val entries = mutableMapOf<String, ByteArray>()
        ZipInputStream(zipFile.inputStream().buffered()).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                entries[entry.name] = zis.readBytes()
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }

        // Every single archive entry must live under the top-level subfolder.
        assertTrue(entries.isNotEmpty())
        assertTrue(entries.keys.all { it.startsWith("$rootFolder/") })
        assertTrue(entries.containsKey("$rootFolder/"))
        assertTrue(entries.containsKey("$rootFolder/$rootFolder.pdf"))
        assertTrue(entries.containsKey("$rootFolder/$rootFolder.md"))
        assertTrue(entries.containsKey("$rootFolder/images/"))

        val imageEntries = entries.keys.filter { it.startsWith("$rootFolder/images/") && it != "$rootFolder/images/" }
        assertEquals(2, imageEntries.size)

        val mdInsideZip = entries["$rootFolder/$rootFolder.md"]!!.toString(Charsets.UTF_8)
        assertTrue(mdInsideZip.contains("# Organized Zip Guide"))
        assertTrue(mdInsideZip.contains("](images/step_01_"))
        assertTrue(mdInsideZip.contains("](images/step_02_"))
        assertFalse(mdInsideZip.contains("../tutorials/"))

        repo.deleteProject(project)
        db.close()
    }

    @Test
    fun `exportOptionsDialog lets user pick zip archive format and shows subfolder preview`() {
        var confirmed: TutorialPdfExportOptions? = null

        composeTestRule.setContent {
            MobantTheme {
                TutorialExportOptionsDialog(
                    projectTitle = "Organized Zip Guide",
                    slideCount = 3,
                    initialOptions = TutorialPdfExportOptions(),
                    onDismiss = {},
                    onConfirmExport = { confirmed = it },
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("export_format_ZIP_ARCHIVE").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("export_zip_structure_preview").assertExists()
        composeTestRule.onNodeWithTag("tutorial_export_confirm_button").performClick()
        composeTestRule.waitForIdle()

        assertEquals(TutorialExportFormat.ZIP_ARCHIVE, confirmed?.exportFormat)
    }

    private fun createSolidTestBitmap(width: Int, height: Int, color: Int): Bitmap {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(color)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = Color.WHITE }
        canvas.drawRect(width * 0.2f, height * 0.2f, width * 0.8f, height * 0.7f, paint)
        return bmp
    }
}
