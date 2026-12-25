package com.example

import com.example.data.local.TutorialStepEntity
import com.example.ui.tutorials.resolveNextStepIdAfterDelete
import com.example.ui.viewmodel.SlideMapLayer
import com.example.ui.viewmodel.SlideReviewLayersState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SlideReviewLayersAndDeleteTest {

    private fun fakeStep(id: Long, orderIndex: Int) = TutorialStepEntity(
        id = id,
        tutorialId = 1L,
        orderIndex = orderIndex,
        imageRelativePath = "steps/s$id.png",
        stepTitle = "Step $id",
    )

    @Test
    fun `layers state allows independent multi-layer visibility`() {
        val initial = SlideReviewLayersState()
        assertTrue(initial.showFreeZones)
        assertFalse(initial.showSpotlight)
        assertFalse(initial.showCutouts)
        assertEquals(1, initial.visibleCount)

        val withSpotlight = initial.withVisibility(SlideMapLayer.SPOTLIGHT, true)
        assertTrue(withSpotlight.showFreeZones)
        assertTrue(withSpotlight.showSpotlight)
        assertEquals(SlideMapLayer.SPOTLIGHT, withSpotlight.activeLayer)
        assertEquals(2, withSpotlight.visibleCount)

        val withAll = withSpotlight.withAllVisible(true)
        assertEquals(3, withAll.visibleCount)
        assertTrue(withAll.showCutouts)

        val hidActive = withAll.withVisibility(SlideMapLayer.SPOTLIGHT, false)
        assertFalse(hidActive.showSpotlight)
        assertTrue(hidActive.showFreeZones)
        assertTrue(hidActive.showCutouts)
        assertEquals(SlideMapLayer.FREE_ZONES, hidActive.activeLayer)
    }

    @Test
    fun `selecting a hidden layer makes it visible and active`() {
        val hiddenAll = SlideReviewLayersState().withAllVisible(false)
        assertEquals(0, hiddenAll.visibleCount)

        val selected = hiddenAll.selectingLayer(SlideMapLayer.CUTOUTS)
        assertTrue(selected.showCutouts)
        assertFalse(selected.showFreeZones)
        assertFalse(selected.showSpotlight)
        assertEquals(SlideMapLayer.CUTOUTS, selected.activeLayer)
    }

    @Test
    fun `deleting middle slide selects next available slide`() {
        val steps = listOf(fakeStep(10, 0), fakeStep(20, 1), fakeStep(30, 2), fakeStep(40, 3))
        val remaining = listOf(fakeStep(10, 0), fakeStep(30, 1), fakeStep(40, 2))
        val nextId = resolveNextStepIdAfterDelete(steps, setOf(20L), remaining)
        assertEquals(30L, nextId)
    }

    @Test
    fun `deleting first slide selects new first slide`() {
        val steps = listOf(fakeStep(10, 0), fakeStep(20, 1), fakeStep(30, 2))
        val remaining = listOf(fakeStep(20, 0), fakeStep(30, 1))
        val nextId = resolveNextStepIdAfterDelete(steps, setOf(10L), remaining)
        assertEquals(20L, nextId)
    }

    @Test
    fun `deleting last slide falls back to previous slide`() {
        val steps = listOf(fakeStep(10, 0), fakeStep(20, 1), fakeStep(30, 2))
        val remaining = listOf(fakeStep(10, 0), fakeStep(20, 1))
        val nextId = resolveNextStepIdAfterDelete(steps, setOf(30L), remaining)
        assertEquals(20L, nextId)
    }

    @Test
    fun `deleting branch selects slide right after branch`() {
        val steps = listOf(fakeStep(1, 0), fakeStep(2, 1), fakeStep(3, 2), fakeStep(4, 3))
        val remaining = listOf(fakeStep(1, 0), fakeStep(4, 1))
        val nextId = resolveNextStepIdAfterDelete(steps, setOf(2L, 3L), remaining)
        assertEquals(4L, nextId)
    }

    @Test
    fun `deleting only remaining slide returns null`() {
        val steps = listOf(fakeStep(10, 0))
        val nextId = resolveNextStepIdAfterDelete(steps, setOf(10L), emptyList())
        assertNull(nextId)
    }
}
