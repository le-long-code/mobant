package com.example

import com.example.capture.SlideCamera3D
import com.example.capture.SlideSpatial
import com.example.capture.SlideSpatialItem
import com.example.capture.SlideSpatialLayoutMode
import com.example.capture.SlideSpatialMath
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
class SlideSpatial3DTest {

    @Test
    fun clampAndFormatRespectBounds() {
        assertEquals(-100, SlideSpatial.clamp(-250))
        assertEquals(100, SlideSpatial.clamp(250))
        assertEquals(0, SlideSpatial.clamp(0))
        assertTrue(SlideSpatial.isDefault(0, 0, 0))
        assertFalse(SlideSpatial.isDefault(0, 0, 1))
        assertEquals("dx +15 · dy -8 · dz +40", SlideSpatial.formatCompact(15, -8, 40))
        assertEquals("(-100, 0, 100)", SlideSpatial.formatTuple(-999, 0, 999))
    }

    @Test
    fun offsetToWorldDeltaMapsAxesIntuitively() {
        val zero = SlideSpatialMath.offsetToWorldDelta(0, 0, 0, cardWidth = 200f)
        assertEquals(0f, zero.x, 0.001f)
        assertEquals(0f, zero.y, 0.001f)
        assertEquals(0f, zero.z, 0.001f)

        val pos = SlideSpatialMath.offsetToWorldDelta(100, 50, -100, cardWidth = 200f)
        assertTrue("dx > 0 moves right", pos.x > 0f)
        assertTrue("dy > 0 moves up", pos.y > 0f)
        assertTrue("dz < 0 moves deeper", pos.z < 0f)
        assertEquals(300f, pos.x, 0.01f) // 100 * 0.015 * 200
        assertEquals(150f, pos.y, 0.01f) // 50 * 0.015 * 200
        assertEquals(-440f, pos.z, 0.01f) // -100 * 0.022 * 200
    }

    @Test
    fun manualLayoutStartsAtOriginAndAddsOffsetOnly() {
        val items = listOf(
            SlideSpatialItem(id = 1L, uid = "a", index = 0, title = "A", dx = 0, dy = 0, dz = 0),
            SlideSpatialItem(id = 2L, uid = "b", index = 1, title = "B", dx = 20, dy = -10, dz = 30),
        )
        val laidOut = SlideSpatialMath.layoutItems(items, SlideSpatialLayoutMode.MANUAL, 200f, 140f)
        assertEquals(0f, laidOut[0].worldPos.x, 0.001f)
        assertEquals(0f, laidOut[0].worldPos.y, 0.001f)
        assertEquals(0f, laidOut[0].worldPos.z, 0.001f)
        assertTrue(laidOut[1].worldPos.x > 0f)
        assertTrue(laidOut[1].worldPos.y < 0f)
        assertTrue(laidOut[1].worldPos.z > 0f)
    }

    @Test
    fun autoSpreadGroupsOutlineHeadingsIntoDepthLanes() {
        val items = listOf(
            SlideSpatialItem(id = 1L, uid = "h1", index = 0, title = "Intro", outlineLevel = 1, isDivider = true),
            SlideSpatialItem(id = 2L, uid = "s1", index = 1, title = "Step 1", outlineLevel = 0),
            SlideSpatialItem(id = 3L, uid = "h2", index = 2, title = "Setup", outlineLevel = 1, isDivider = true),
            SlideSpatialItem(id = 4L, uid = "s2", index = 3, title = "Step 2", outlineLevel = 0),
        )
        val laidOut = SlideSpatialMath.layoutItems(items, SlideSpatialLayoutMode.AUTO_SPREAD, 200f, 140f)
        assertEquals(0, laidOut[0].laneIndex)
        assertEquals(0, laidOut[1].laneIndex)
        assertEquals(1, laidOut[2].laneIndex)
        assertEquals(1, laidOut[3].laneIndex)
        assertTrue("Later chapter sits deeper along -Z", laidOut[2].worldPos.z < laidOut[0].worldPos.z)
        assertTrue("Siblings spread horizontally along X", laidOut[1].worldPos.x > laidOut[0].worldPos.x)
    }

    @Test
    fun projectSceneSortsBackToFrontAndBuildsSpinesAndGrid() {
        val items = listOf(
            SlideSpatialItem(id = 1L, uid = "back", index = 0, title = "Back", dz = -90),
            SlideSpatialItem(id = 2L, uid = "front", index = 1, title = "Front", dz = 90),
        )
        val scene = SlideSpatialMath.projectScene(
            items = items,
            layoutMode = SlideSpatialLayoutMode.MANUAL,
            camera = SlideCamera3D.front(),
            viewportWidth = 1000f,
            viewportHeight = 800f,
            cardWidth = 200f,
            cardHeight = 140f,
            selectedStepId = 2L,
            showSelectedAxes = true,
        )
        assertEquals(2, scene.cardsBackToFront.size)
        assertEquals("back", scene.cardsBackToFront.first().item.uid)
        assertEquals("front", scene.cardsBackToFront.last().item.uid)
        assertTrue(
            "Closer card has larger perspective scale",
            scene.cardsBackToFront.last().perspectiveScale > scene.cardsBackToFront.first().perspectiveScale,
        )
        assertTrue(scene.floorGridSegments.isNotEmpty())
        assertEquals(1, scene.spineSegments.size)
        assertEquals(3, scene.selectedAxesSegments.size)
    }

    @Test
    fun projectWorldPointClipsBehindNearPlane() {
        val behind = SlideSpatialMath.projectWorldPoint(
            world = com.example.capture.Vec3f(0f, 0f, 9999f),
            camera = SlideCamera3D.front(),
            cameraDistance = 500f,
            focalLengthPx = 800f,
            viewportWidth = 1000f,
            viewportHeight = 800f,
            nearClip = 20f,
        )
        assertNull(behind)
    }

    @Test
    fun screenDragToSpatialDeltaRespectsSignAndOrientation() {
        val deltaFront = SlideSpatialMath.screenDragToSpatialDelta(
            dragXPx = 60f,
            dragYPx = -30f, // upward drag on screen
            camera = SlideCamera3D.front(),
            cardWidth = 200f,
            cardViewZ = 800f,
            focalLengthPx = 800f,
        )
        assertTrue("Right drag yields +dx", deltaFront.x > 0f)
        assertTrue("Upward drag yields +dy", deltaFront.y > 0f)

        val deltaYaw = SlideSpatialMath.screenDragToSpatialDelta(
            dragXPx = 60f,
            dragYPx = 0f,
            camera = SlideCamera3D(yawDeg = 45f, pitchDeg = 0f),
            cardWidth = 200f,
            cardViewZ = 800f,
            focalLengthPx = 800f,
        )
        assertTrue("Rotated right drag distributes into X and Z", deltaYaw.x > 0f && deltaYaw.z > 0f)
    }

    @Test
    fun stepHashRemainsInvariantForZeroOffsetsAndChangesForNonZero() {
        val baseHash = PdfRepoCodec.computeStepHash(
            stepUid = "uid-1",
            orderIndex = 0,
            stepTitle = "Title",
            actionInstruction = "Do thing",
            focusX = null,
            focusY = null,
            focusWidth = null,
            focusHeight = null,
            isIncluded = true,
            ocrText = "",
            assetSha256 = "abc",
        )
        val explicitZeroHash = PdfRepoCodec.computeStepHash(
            stepUid = "uid-1",
            orderIndex = 0,
            stepTitle = "Title",
            actionInstruction = "Do thing",
            focusX = null,
            focusY = null,
            focusWidth = null,
            focusHeight = null,
            isIncluded = true,
            ocrText = "",
            assetSha256 = "abc",
            spatialDx = 0,
            spatialDy = 0,
            spatialDz = 0,
        )
        val movedHash = PdfRepoCodec.computeStepHash(
            stepUid = "uid-1",
            orderIndex = 0,
            stepTitle = "Title",
            actionInstruction = "Do thing",
            focusX = null,
            focusY = null,
            focusWidth = null,
            focusHeight = null,
            isIncluded = true,
            ocrText = "",
            assetSha256 = "abc",
            spatialDx = 12,
            spatialDy = -5,
            spatialDz = 40,
        )
        assertEquals(baseHash, explicitZeroHash)
        assertNotEquals(baseHash, movedHash)
    }

    @Test
    fun manifestRoundTripPreservesAndClampsSpatialOffsets() {
        val manifest = TutorialRepoManifest(
            tutorialUid = "tut-3d",
            revision = 1,
            parentRevision = 0,
            contentHash = "hash",
            title = "3D Deck",
            targetAppName = "MOBANT",
            captureIntervalMs = 10_000L,
            renderedSlideCount = 2,
            exportedAtEpochMs = 1234L,
            exportOptionsSummary = "PDF",
            steps = listOf(
                TutorialRepoStepManifest(
                    stepUid = "u1",
                    orderIndex = 0,
                    stepTitle = "Origin",
                    actionInstruction = "",
                    focusX = null,
                    focusY = null,
                    focusWidth = null,
                    focusHeight = null,
                    isIncluded = true,
                    ocrText = "",
                    ocrStatus = "",
                    assetEntryName = "a.png",
                    assetSha256 = "s1",
                    assetMimeType = "image/png",
                    stepHash = "h1",
                    spatialDx = 0,
                    spatialDy = 0,
                    spatialDz = 0,
                ),
                TutorialRepoStepManifest(
                    stepUid = "u2",
                    orderIndex = 1,
                    stepTitle = "Shifted",
                    actionInstruction = "",
                    focusX = null,
                    focusY = null,
                    focusWidth = null,
                    focusHeight = null,
                    isIncluded = true,
                    ocrText = "",
                    ocrStatus = "",
                    assetEntryName = "b.png",
                    assetSha256 = "s2",
                    assetMimeType = "image/png",
                    stepHash = "h2",
                    spatialDx = -140, // clamped to -100
                    spatialDy = 45,
                    spatialDz = 220, // clamped to 100
                ),
            ),
        )
        val json = PdfRepoCodec.encodeManifest(manifest)
        val decoded = PdfRepoCodec.decodeManifest(json)!!
        assertEquals(0, decoded.steps[0].spatialDx)
        assertEquals(0, decoded.steps[0].spatialDy)
        assertEquals(0, decoded.steps[0].spatialDz)
        assertEquals(-100, decoded.steps[1].spatialDx)
        assertEquals(45, decoded.steps[1].spatialDy)
        assertEquals(100, decoded.steps[1].spatialDz)
    }
}
