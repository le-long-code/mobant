package com.example.data.export

import com.example.data.local.TutorialProjectEntity
import com.example.data.local.TutorialStepEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PdfRepoCodecTest {

    @Test
    fun manifestEncodeDecodeRoundTripPreservesAllFields() {
        val step = TutorialRepoStepManifest(
            stepUid = "step-uid-1",
            orderIndex = 0,
            stepTitle = "Open Settings",
            actionInstruction = "Tap the gear icon in the top-right corner.",
            focusX = 0.72f,
            focusY = 0.08f,
            focusWidth = 0.14f,
            focusHeight = 0.09f,
            isIncluded = true,
            ocrText = "Settings",
            ocrStatus = "DONE",
            assetEntryName = "step_001_step-uid.png",
            assetSha256 = "abc123",
            assetMimeType = "image/png",
            stepHash = "hash-1",
        )
        val manifest = TutorialRepoManifest(
            tutorialUid = "tut-uid-1",
            revision = 3,
            parentRevision = 2,
            contentHash = "proj-hash-3",
            title = "Setup Guide",
            targetAppName = "MOBANT",
            captureIntervalMs = 5000L,
            renderedSlideCount = 1,
            exportedAtEpochMs = 1_700_000_000_000L,
            exportOptionsSummary = "Full Walkthrough, A4, Auto",
            steps = listOf(step),
        )

        val decoded = PdfRepoCodec.decodeManifest(PdfRepoCodec.encodeManifest(manifest))
        assertNotNull(decoded)
        assertEquals(manifest.tutorialUid, decoded!!.tutorialUid)
        assertEquals(3, decoded.revision)
        assertEquals(2, decoded.parentRevision)
        assertEquals("Setup Guide", decoded.title)
        assertEquals(1, decoded.steps.size)
        assertEquals(0.72f, decoded.steps.first().focusX!!, 0.0001f)
        assertEquals("Settings", decoded.steps.first().ocrText)
    }

    @Test
    fun projectHashIsStableRegardlessOfExportTimestamp() {
        val s1 = PdfRepoCodec.computeStepHash(
            stepUid = "u1",
            orderIndex = 0,
            stepTitle = "Intro",
            actionInstruction = "Tap Start",
            focusX = 0.1f,
            focusY = 0.2f,
            focusWidth = 0.3f,
            focusHeight = 0.4f,
            isIncluded = true,
            ocrText = "Start",
            assetSha256 = "deadbeef",
        )
        val s2 = PdfRepoCodec.computeStepHash(
            stepUid = "u1",
            orderIndex = 0,
            stepTitle = " Intro ",
            actionInstruction = "Tap Start",
            focusX = 0.10001f,
            focusY = 0.2f,
            focusWidth = 0.3f,
            focusHeight = 0.4f,
            isIncluded = true,
            ocrText = "Start",
            assetSha256 = "deadbeef",
        )
        assertEquals(s1, s2)
    }

    @Test
    fun diffManifestDetectsAddedModifiedRemovedAndUnchanged() {
        val localProject = TutorialProjectEntity(
            id = 1L,
            title = "Old Title",
            targetAppName = "App",
            sessionFolder = "s1",
            tutorialUid = "tut-1",
            revision = 2,
        )
        val unchangedStep = TutorialStepEntity(
            id = 10L,
            tutorialId = 1L,
            orderIndex = 0,
            imageRelativePath = "tutorials/s1/a.png",
            stepTitle = "Same",
            actionInstruction = "Do same",
            stepUid = "uid-same",
            sourceContentHash = "h1",
        )
        val modifiedStep = TutorialStepEntity(
            id = 11L,
            tutorialId = 1L,
            orderIndex = 1,
            imageRelativePath = "tutorials/s1/b.png",
            stepTitle = "Before",
            actionInstruction = "Old instruction",
            stepUid = "uid-mod",
            sourceContentHash = "h2",
        )
        val removedStep = TutorialStepEntity(
            id = 12L,
            tutorialId = 1L,
            orderIndex = 2,
            imageRelativePath = "tutorials/s1/c.png",
            stepTitle = "Local Only",
            stepUid = "uid-removed",
            sourceContentHash = "h3",
        )

        val manifest = TutorialRepoManifest(
            tutorialUid = "tut-1",
            revision = 3,
            parentRevision = 2,
            contentHash = "new-hash",
            title = "New Title",
            targetAppName = "App",
            captureIntervalMs = 10_000L,
            renderedSlideCount = 3,
            exportedAtEpochMs = 0L,
            exportOptionsSummary = "",
            steps = listOf(
                TutorialRepoStepManifest("uid-same", 0, "Same", "Do same", null, null, null, null, true, "", "", "a.png", "h1", "image/png", ""),
                TutorialRepoStepManifest("uid-mod", 1, "After", "New instruction", null, null, null, null, true, "", "", "b.png", "h2", "image/png", ""),
                TutorialRepoStepManifest("uid-added", 2, "Brand New", "Welcome", null, null, null, null, true, "", "", "d.png", "h4", "image/png", ""),
            ),
        )

        val diff = PdfRepoCodec.diffManifestAgainstLocal(
            manifest = manifest,
            localProject = localProject,
            localSteps = listOf(unchangedStep, modifiedStep, removedStep),
            resolveFile = { null },
        )
        assertEquals(1, diff.addedCount)
        assertEquals(1, diff.modifiedCount)
        assertEquals(1, diff.removedCount)
        assertEquals(1, diff.unchangedCount)
        assertTrue(diff.metadataChanged)
    }

    @Test
    fun syncStatusClassifiesRepoStatesCorrectly() {
        val header = PdfManifestHeader("uid", revision = 2, contentHash = "hash2", slideCount = 3, title = "T", schemaVersion = "v1", pageCount = 3)
        val projectSynced = TutorialProjectEntity(id = 1, title = "T", sessionFolder = "s", tutorialUid = "uid", revision = 2, lastSyncedHash = "hash2", lastSyncedRevision = 2)

        assertEquals(RepoSyncStatus.EXTERNAL, PdfRepoCodec.computeSyncStatus(null, projectSynced, "hash2"))
        assertEquals(RepoSyncStatus.NOT_IMPORTED, PdfRepoCodec.computeSyncStatus(header, null, null))
        assertEquals(RepoSyncStatus.IN_SYNC, PdfRepoCodec.computeSyncStatus(header, projectSynced, "hash2"))
        assertEquals(RepoSyncStatus.LOCAL_CHANGES, PdfRepoCodec.computeSyncStatus(header, projectSynced, "hash-edited"))

        val headerNewer = header.copy(revision = 3, contentHash = "hash3")
        assertEquals(RepoSyncStatus.PDF_NEWER, PdfRepoCodec.computeSyncStatus(headerNewer, projectSynced, "hash2"))
        assertEquals(RepoSyncStatus.DIVERGED, PdfRepoCodec.computeSyncStatus(headerNewer, projectSynced, "hash-edited"))
    }

    @Test
    fun splitPageTextSkipsPageNumbersAndExtractsTitleAndBody() {
        val raw = """
            Page 2 of 10
            Configure Network Access
            Enable Wi-Fi debugging on the tablet.
            Verify the IP address shown below.
            2/10
        """.trimIndent()
        val (title, body) = TutorialPdfImporter.splitPageTextIntoTitleAndBody(raw, pageNumber = 2)
        assertEquals("Configure Network Access", title)
        assertTrue(body.contains("Enable Wi-Fi debugging"))
        assertFalse(body.contains("Page 2 of 10"))
    }
}
