package com.example

import com.example.capture.SlideOutline
import com.example.capture.SlideOutlineItem
import com.example.capture.SlideOutlineTree
import com.example.data.export.PdfRepoCodec
import com.example.data.export.TutorialRepoManifest
import com.example.data.export.TutorialRepoStepManifest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SlideOutlineTreeTest {

    private fun sampleDeck(): List<SlideOutlineItem> = listOf(
        SlideOutlineItem(1L, "u1", "Setup", outlineLevel = 1, isDivider = true),
        SlideOutlineItem(2L, "u2", "Install App", outlineLevel = 0),
        SlideOutlineItem(3L, "u3", "Auth", outlineLevel = 2),
        SlideOutlineItem(4L, "u4", "Login Screen", outlineLevel = 0),
        SlideOutlineItem(5L, "u5", "Deep Tip", outlineLevel = 4), // skipped H3 -> attaches directly to H2 Auth
        SlideOutlineItem(6L, "u6", "MFA Detail", outlineLevel = 0),
        SlideOutlineItem(7L, "u7", "Usage", outlineLevel = 1),
        SlideOutlineItem(8L, "u8", "Dashboard", outlineLevel = 0),
    )

    @Test
    fun buildsImplicitHierarchyAndHandlesSkippedLevels() {
        val nodes = SlideOutlineTree.buildNodes(sampleDeck())

        assertNull(nodes[0].parentUid) // H1 Setup
        assertEquals(5, nodes[0].descendantCount)
        assertEquals(5, nodes[0].subtreeEndIndex)

        assertEquals("u1", nodes[1].parentUid) // Install App under Setup
        assertEquals(listOf("Setup"), nodes[1].breadcrumb)
        assertEquals(1, nodes[1].visualDepth)

        assertEquals("u1", nodes[2].parentUid) // H2 Auth under Setup
        assertEquals(3, nodes[2].descendantCount)

        assertEquals("u3", nodes[3].parentUid) // Login under Auth
        assertEquals(listOf("Setup", "Auth"), nodes[3].breadcrumb)

        assertEquals("u3", nodes[4].parentUid) // H4 Deep Tip attaches directly under H2 Auth
        assertEquals(1, nodes[4].descendantCount)
        assertEquals(listOf("Setup", "Auth"), nodes[4].breadcrumb)

        assertEquals("u5", nodes[5].parentUid) // MFA Detail under H4 Deep Tip
        assertEquals(listOf("Setup", "Auth", "Deep Tip"), nodes[5].breadcrumb)

        assertNull(nodes[6].parentUid) // H1 Usage
        assertEquals(1, nodes[6].descendantCount)
        assertEquals("u7", nodes[7].parentUid)
    }

    @Test
    fun visualIndentationCapsAtMaxVisualIndent() {
        val deepItems = listOf(
            SlideOutlineItem(1L, "u1", "H1", 1),
            SlideOutlineItem(2L, "u2", "H2", 2),
            SlideOutlineItem(3L, "u3", "H3", 3),
            SlideOutlineItem(4L, "u4", "H4", 4),
            SlideOutlineItem(5L, "u5", "H5", 5),
            SlideOutlineItem(6L, "u6", "H6", 6),
            SlideOutlineItem(7L, "u7", "Leaf", 0),
        )
        val nodes = SlideOutlineTree.buildNodes(deepItems)
        assertEquals(6, nodes.last().visualDepth)
        assertEquals(SlideOutline.MAX_VISUAL_INDENT, nodes.last().indentedSteps)
    }

    @Test
    fun collapseHidesDescendantsWithoutAffectingSiblings() {
        val nodes = SlideOutlineTree.buildNodes(sampleDeck())
        val visible = SlideOutlineTree.buildVisibleRows(
            nodes = nodes,
            collapsedUids = setOf("u1"),
        )
        assertEquals(listOf("u1", "u7", "u8"), visible.map { it.node.item.uid })
        assertTrue(visible.first().isCollapsed)
    }

    @Test
    fun ancestorPreservingFilterKeepsContextAndAutoExpands() {
        val nodes = SlideOutlineTree.buildNodes(sampleDeck())
        val visible = SlideOutlineTree.buildVisibleRows(
            nodes = nodes,
            collapsedUids = setOf("u1", "u3"), // should auto-expand when filtering
            isFilterActive = true,
            flatMatchesOnly = false,
            matchesPredicate = { it.item.uid == "u6" }, // MFA Detail
        )
        assertEquals(listOf("u1", "u3", "u5", "u6"), visible.map { it.node.item.uid })
        assertTrue(visible[0].isContextOnly)
        assertEquals(1, visible[0].matchedDescendantCount)
        assertFalse(visible[0].isCollapsed)
        assertTrue(visible[3].isDirectMatch)
        assertFalse(visible[3].isContextOnly)
    }

    @Test
    fun flatMatchModeReturnsOnlyDirectMatchesWithBreadcrumbs() {
        val nodes = SlideOutlineTree.buildNodes(sampleDeck())
        val visible = SlideOutlineTree.buildVisibleRows(
            nodes = nodes,
            isFilterActive = true,
            flatMatchesOnly = true,
            matchesPredicate = { it.item.uid == "u6" },
        )
        assertEquals(1, visible.size)
        assertEquals("u6", visible.single().node.item.uid)
        assertEquals(listOf("Setup", "Auth", "Deep Tip"), visible.single().node.breadcrumb)
    }

    @Test
    fun branchScopeRestrictsVisibleRowsAndComposesWithFilter() {
        val nodes = SlideOutlineTree.buildNodes(sampleDeck())
        val scoped = SlideOutlineTree.buildVisibleRows(
            nodes = nodes,
            scopeRootUid = "u3", // Auth branch (ids 3..6)
            isFilterActive = true,
            matchesPredicate = { it.item.title.contains("Login") },
        )
        assertEquals(listOf("u3", "u4"), scoped.map { it.node.item.uid })
        assertTrue(scoped.first().isScopeRoot)
        assertTrue(scoped.first().isContextOnly)
        assertEquals(1, scoped.first().matchedDescendantCount)
    }

    @Test
    fun moveSubtreeReordersWholeChaptersCleanly() {
        val items = sampleDeck()
        val movedUp = SlideOutlineTree.computeMoveSubtreeOrder(items, itemId = 7L, delta = -1)
        assertEquals(listOf(7L, 8L, 1L, 2L, 3L, 4L, 5L, 6L), movedUp)

        val movedDown = SlideOutlineTree.computeMoveSubtreeOrder(items, itemId = 1L, delta = +1)
        assertEquals(listOf(7L, 8L, 1L, 2L, 3L, 4L, 5L, 6L), movedDown)

        // Boundary no-ops
        assertEquals(items.map { it.id }, SlideOutlineTree.computeMoveSubtreeOrder(items, 1L, -1))
        assertEquals(items.map { it.id }, SlideOutlineTree.computeMoveSubtreeOrder(items, 7L, +1))
    }

    @Test
    fun promoteLevelsOnDeleteAndShiftSubtree() {
        val items = sampleDeck()
        val promoted = SlideOutlineTree.computePromoteLevelsOnDelete(items, headingItemId = 1L)
        assertEquals(1, promoted[3L]) // H2 Auth -> H1
        assertEquals(3, promoted[5L]) // H4 Deep Tip -> H3
        assertNull(promoted[2L]) // body slide stays 0

        val shifted = SlideOutlineTree.computeShiftSubtreeLevels(items, rootItemId = 3L, delta = +1)
        assertEquals(3, shifted.updatedLevels[3L]) // H2 -> H3
        assertEquals(5, shifted.updatedLevels[5L]) // H4 -> H5
        assertNull(shifted.updatedLevels[4L]) // body slide unchanged
    }

    @Test
    fun manifestHashBackwardCompatibleAndJsonRoundTripsOutlineFields() {
        val baselineHash = PdfRepoCodec.computeStepHash(
            stepUid = "step-1",
            orderIndex = 0,
            stepTitle = "Intro",
            actionInstruction = "Welcome",
            focusX = null,
            focusY = null,
            focusWidth = null,
            focusHeight = null,
            isIncluded = true,
            ocrText = "",
            assetSha256 = "abc",
            level = 0,
        )
        val explicitDefaultHash = PdfRepoCodec.computeStepHash(
            stepUid = "step-1",
            orderIndex = 0,
            stepTitle = "Intro",
            actionInstruction = "Welcome",
            focusX = null,
            focusY = null,
            focusWidth = null,
            focusHeight = null,
            isIncluded = true,
            ocrText = "",
            assetSha256 = "abc",
            level = 0,
            outlineLevel = 0,
            isDivider = false,
        )
        assertEquals(baselineHash, explicitDefaultHash)

        val headingHash = PdfRepoCodec.computeStepHash(
            stepUid = "step-1",
            orderIndex = 0,
            stepTitle = "Intro",
            actionInstruction = "Welcome",
            focusX = null,
            focusY = null,
            focusWidth = null,
            focusHeight = null,
            isIncluded = true,
            ocrText = "",
            assetSha256 = "abc",
            level = 0,
            outlineLevel = 2,
            isDivider = true,
        )
        assertNotEquals(baselineHash, headingHash)

        val manifest = TutorialRepoManifest(
            tutorialUid = "tut-1",
            revision = 1,
            parentRevision = 0,
            contentHash = "hash",
            title = "Deck",
            targetAppName = "App",
            captureIntervalMs = 5_000L,
            renderedSlideCount = 1,
            exportedAtEpochMs = 1_000L,
            exportOptionsSummary = "A4",
            steps = listOf(
                TutorialRepoStepManifest(
                    stepUid = "step-1",
                    orderIndex = 0,
                    stepTitle = "Chapter 1",
                    actionInstruction = "",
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
                    stepHash = headingHash,
                    level = 42,
                    outlineLevel = 2,
                    isDivider = true,
                ),
            ),
        )
        val encoded = PdfRepoCodec.encodeManifest(manifest)
        val decoded = PdfRepoCodec.decodeManifest(encoded)
        assertEquals(2, decoded?.steps?.single()?.outlineLevel)
        assertEquals(true, decoded?.steps?.single()?.isDivider)
        assertEquals(42, decoded?.steps?.single()?.level)
    }
}
