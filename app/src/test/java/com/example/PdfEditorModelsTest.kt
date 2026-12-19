package com.example

import com.example.capture.RedactionStyle
import com.example.capture.SensitiveKind
import com.example.data.export.TutorialRepoManifest
import com.example.data.pdf.PdfFormatAuditEngine
import com.example.data.pdf.PdfFormatDetectorRegistry
import com.example.data.pdf.PdfInspectionEngine
import com.example.ui.pdfeditor.PdfAnnotation
import com.example.ui.pdfeditor.PdfDraftRecipe
import com.example.ui.pdfeditor.PdfEmbeddedFileInfo
import com.example.ui.pdfeditor.PdfInspectionReport
import com.example.ui.pdfeditor.PdfMarkupTool
import com.example.ui.pdfeditor.PdfNormPoint
import com.example.ui.pdfeditor.PdfNormRect
import com.example.ui.pdfeditor.PdfPageAnatomy
import com.example.ui.pdfeditor.PdfPageBoxInfo
import com.example.ui.pdfeditor.PdfPageEntry
import com.example.ui.pdfeditor.PdfPageOps
import com.example.ui.pdfeditor.PdfRecipeCodec
import com.example.ui.pdfeditor.PdfRedactionBox
import com.example.ui.pdfeditor.PdfRedactionOrigin
import com.example.ui.pdfeditor.PdfSourceOrigin
import com.example.ui.pdfeditor.PdfSourceRef
import com.example.ui.pdfeditor.PrivacySeverity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PdfEditorModelsTest {

    @Test
    fun pageOps_reorderRotateDuplicateDeleteInsert() {
        val p1 = PdfPageEntry(pageUid = "u1", sourceId = "s1", sourcePageIndex = 0)
        val p2 = PdfPageEntry(pageUid = "u2", sourceId = "s1", sourcePageIndex = 1)
        val p3 = PdfPageEntry(pageUid = "u3", sourceId = "s1", sourcePageIndex = 2)
        val initial = listOf(p1, p2, p3)

        val moved = PdfPageOps.movePage(initial, 0, 2)
        assertEquals(listOf("u2", "u3", "u1"), moved.map { it.pageUid })

        val rotated = PdfPageOps.rotatePage(moved, 1, 5)
        assertEquals(1, rotated[1].rotationQuarterTurns)

        val duplicated = PdfPageOps.duplicatePage(rotated, 1)
        assertEquals(4, duplicated.size)
        assertEquals(1, duplicated[2].rotationQuarterTurns)

        val deleted = PdfPageOps.deletePage(duplicated, 0)
        assertEquals(3, deleted.size)

        val single = listOf(p1)
        assertEquals(1, PdfPageOps.deletePage(single, 0).size)

        val withBlank = PdfPageOps.insertBlankPage(single, 0)
        assertEquals(2, withBlank.size)
        assertTrue(withBlank[1].isBlankPage)
    }

    @Test
    fun pushUndo_capsAtMaxDepth() {
        val src = PdfSourceRef("s1", PdfSourceOrigin.WORKSPACE, "/tmp/a.pdf", "a.pdf", 1)
        var stack = emptyList<PdfDraftRecipe>()
        for (i in 1..60) {
            stack = PdfPageOps.pushUndo(
                stack,
                PdfDraftRecipe(primarySourceKey = "k$i", displayName = "d$i", sources = listOf(src), pages = emptyList()),
            )
        }
        assertEquals(PdfPageOps.MAX_UNDO_DEPTH, stack.size)
        assertEquals("k60", stack.last().primarySourceKey)
    }

    @Test
    fun normalizedCoords_roundTripAcrossAllRotations() {
        val pt = PdfNormPoint(0.22f, 0.71f)
        for (turns in 0..3) {
            val disp = PdfPageOps.unrotatedToDisplay(pt, turns)
            val back = PdfPageOps.displayToUnrotated(disp, turns)
            assertEquals("x mismatch at turns=$turns", pt.x, back.x, 1e-4f)
            assertEquals("y mismatch at turns=$turns", pt.y, back.y, 1e-4f)
        }

        val rect = PdfNormRect(0.1f, 0.2f, 0.6f, 0.8f)
        for (turns in 0..3) {
            val dispR = PdfPageOps.unrotatedRectToDisplay(rect, turns)
            val backR = PdfPageOps.displayRectToUnrotated(dispR, turns)
            assertEquals(rect.left, backR.left, 1e-4f)
            assertEquals(rect.top, backR.top, 1e-4f)
            assertEquals(rect.right, backR.right, 1e-4f)
            assertEquals(rect.bottom, backR.bottom, 1e-4f)
        }
    }

    @Test
    fun recipeCodec_roundTripsSourcesAnnotationsAndRedactions() {
        val src = PdfSourceRef("s1", PdfSourceOrigin.WORKSPACE, "/ws/doc.pdf", "doc.pdf", 2, 12345L, hasManifest = true)
        val ann = PdfAnnotation(
            tool = PdfMarkupTool.ARROW,
            colorArgb = 0xFF4DD0E1.toInt(),
            strokeWidthFraction = 0.01f,
            points = listOf(PdfNormPoint(0.1f, 0.2f), PdfNormPoint(0.8f, 0.9f)),
            text = "Check here",
        )
        val red = PdfRedactionBox(
            rect = PdfNormRect(0.2f, 0.3f, 0.5f, 0.4f),
            style = RedactionStyle.PIXELATE,
            origin = PdfRedactionOrigin.OCR_AUTO,
            sensitiveKind = SensitiveKind.EMAIL,
            previewLabel = "a@b.com",
        )
        val recipe = PdfDraftRecipe(
            primarySourceKey = "ws:doc.pdf",
            displayName = "doc.pdf",
            sources = listOf(src),
            pages = listOf(
                PdfPageEntry(
                    pageUid = "p1",
                    sourceId = "s1",
                    sourcePageIndex = 0,
                    rotationQuarterTurns = 2,
                    annotations = listOf(ann),
                    redactions = listOf(red),
                ),
            ),
        )
        val json = PdfRecipeCodec.encode(recipe)
        val decoded = PdfRecipeCodec.decode(json)
        assertNotNull(decoded)
        assertEquals(recipe.displayName, decoded!!.displayName)
        assertEquals(1, decoded.sources.size)
        assertTrue(decoded.sources.first().hasManifest)
        assertEquals(2, decoded.pages.first().rotationQuarterTurns)
        assertEquals(PdfMarkupTool.ARROW, decoded.pages.first().annotations.first().tool)
        assertEquals(SensitiveKind.EMAIL, decoded.pages.first().redactions.first().sensitiveKind)
    }

    @Test
    fun formatDetectorRegistry_detectsMobantV2AndCustomAndStandard() {
        val v2 = PdfFormatDetectorRegistry.detectAll(
            infoStandard = emptyMap(),
            infoCustom = mapOf(TutorialRepoManifest.INFO_KEY_SCHEMA to TutorialRepoManifest.SCHEMA_VERSION_V2),
            embeddedFileNames = listOf(TutorialRepoManifest.MANIFEST_ENTRY_NAME, TutorialRepoManifest.ASSETS_ZIP_ENTRY_NAME),
        )
        assertTrue(v2.any { it.detectorId == "mobant_tutorial_v2" })

        val custom = PdfFormatDetectorRegistry.detectAll(
            infoStandard = emptyMap(),
            infoCustom = mapOf("X-Team-Deck" to "42"),
            embeddedFileNames = listOf("extra_meta.json"),
        )
        assertTrue(custom.any { it.detectorId == "custom_embedded_format" })

        val std = PdfFormatDetectorRegistry.detectAll(
            infoStandard = mapOf("Title" to "Plain"),
            infoCustom = emptyMap(),
            embeddedFileNames = emptyList(),
        )
        assertEquals(listOf("standard_pdf"), std.map { it.detectorId })
    }

    @Test
    fun privacyAudit_flagsDarkBoxesOverLiveTextAndEmbeddedFiles() {
        val page = PdfPageAnatomy(
            pageIndex = 0,
            rotationDeg = 0,
            mediaBox = PdfPageBoxInfo("MediaBox", 0f, 0f, 595f, 842f),
            cropBox = null,
            bleedBox = null,
            trimBox = null,
            artBox = null,
            images = emptyList(),
            fonts = emptyList(),
            formXObjectCount = 0,
            annotationCount = 0,
            annotationSubtypes = emptyList(),
            contentStreamBytes = 100L,
            contentStreamSnippet = "0 0 0 rg 10 10 50 20 re f",
            extractedText = "secret@example.com",
            hasDarkFillOperators = true,
        )
        val ef = PdfEmbeddedFileInfo("mobant_manifest.json", "application/json", 100, 300, "abc")
        val findings = PdfInspectionEngine.evaluatePrivacyFindings(
            infoStandard = mapOf("Author" to "Alice"),
            infoCustom = mapOf("MOBANT-UID" to "u1"),
            embeddedFiles = listOf(ef),
            pages = listOf(page),
            xmpPresent = true,
        )
        assertTrue(findings.any { it.severity == PrivacySeverity.HIGH && it.code == "POSSIBLE_UNREDACTED_BOX" })
        assertTrue(findings.any { it.code == "EMBEDDED_FILES_PRESENT" })
    }

    @Test
    fun diffReports_computesInfoAndSizeDeltas() {
        val left = PdfInspectionReport(
            fileName = "v1.pdf",
            fileSizeBytes = 1000L,
            pdfVersion = "PDF 1.4",
            pageCount = 2,
            isEncrypted = false,
            permissionSummary = "Unrestricted",
            eofMarkerCount = 1,
            hasIncrementalUpdates = false,
            infoStandard = mapOf("Title" to "Deck"),
            infoCustom = mapOf("MOBANT-Revision" to "1"),
            xmpMetadataXml = null,
            embeddedFiles = emptyList(),
            pages = emptyList(),
            byteBreakdown = emptyList(),
            privacyFindings = emptyList(),
            cosRoot = null,
            detectedFormatIds = listOf("mobant_tutorial_v1"),
        )
        val right = left.copy(
            fileName = "v2.pdf",
            fileSizeBytes = 1400L,
            pageCount = 3,
            infoCustom = mapOf("MOBANT-Revision" to "2"),
        )
        val diff = PdfFormatAuditEngine.diffReports(left, right)
        assertEquals(400L, diff.byteDelta)
        assertEquals(1, diff.infoDiffs.size)
        assertEquals("MOBANT-Revision", diff.infoDiffs.first().first)
    }
}
