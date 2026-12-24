package com.example

import com.example.ui.tutorials.FreeZoneHistory
import com.example.ui.tutorials.FreeZoneSnapMath
import com.example.ui.tutorials.NormalizedFocusRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FreeZoneHistoryAndSnapTest {

    @Test
    fun undoRedo_restoresPriorZoneStatesAndClearsRedoOnNewEdit() {
        val history = FreeZoneHistory(maxEntries = 10, coalesceWindowMs = 0L)
        val z1 = NormalizedFocusRect(0.1f, 0.1f, 0.3f, 0.2f)
        val z2 = NormalizedFocusRect(0.5f, 0.5f, 0.3f, 0.2f)

        assertFalse(history.canUndo)
        assertFalse(history.canRedo)

        history.recordBeforeChange(emptyList(), 0, listOf(z1), nowMs = 100L)
        history.recordBeforeChange(listOf(z1), 0, listOf(z1, z2), nowMs = 200L)

        assertTrue(history.canUndo)
        val afterUndo1 = history.undo(listOf(z1, z2), 1)
        assertNotNull(afterUndo1)
        assertEquals(listOf(z1), afterUndo1!!.zones)
        assertTrue(history.canRedo)

        val afterUndo2 = history.undo(afterUndo1.zones, afterUndo1.selectedIndex)
        assertNotNull(afterUndo2)
        assertTrue(afterUndo2!!.zones.isEmpty())
        assertFalse(history.canUndo)

        val afterRedo = history.redo(afterUndo2.zones, afterUndo2.selectedIndex)
        assertNotNull(afterRedo)
        assertEquals(listOf(z1), afterRedo!!.zones)

        // New edit clears redo stack
        val z3 = NormalizedFocusRect(0.2f, 0.2f, 0.25f, 0.25f)
        history.recordBeforeChange(listOf(z1), 0, listOf(z3), nowMs = 300L)
        assertFalse(history.canRedo)
    }

    @Test
    fun undoRedo_coalescesRapidNudgesWithinWindow() {
        val history = FreeZoneHistory(maxEntries = 10, coalesceWindowMs = 350L)
        val start = listOf(NormalizedFocusRect(0.10f, 0.10f, 0.30f, 0.20f))
        val nudge1 = listOf(NormalizedFocusRect(0.11f, 0.10f, 0.30f, 0.20f))
        val nudge2 = listOf(NormalizedFocusRect(0.12f, 0.10f, 0.30f, 0.20f))

        history.recordBeforeChange(start, 0, nudge1, canCoalesce = true, nowMs = 1_000L)
        history.recordBeforeChange(nudge1, 0, nudge2, canCoalesce = true, nowMs = 1_150L)

        val undone = history.undo(nudge2, 0)
        assertNotNull(undone)
        assertEquals(start, undone!!.zones)
        assertFalse(history.canUndo)
    }

    @Test
    fun snapMove_snapsToCanvasCenterAndSiblingEdges() {
        val sibling = NormalizedFocusRect(0.10f, 0.20f, 0.20f, 0.20f) // right = 0.30
        val moving = NormalizedFocusRect(0.308f, 0.40f, 0.20f, 0.20f) // left near sibling.right (0.30), centerY = 0.50

        val snapped = FreeZoneSnapMath.snapMove(moving, listOf(sibling))
        assertEquals(0.30f, snapped.rect.x, 0.0001f)
        assertEquals(0.30f, snapped.verticalGuideNorm!!, 0.0001f)
        assertEquals(0.40f, snapped.rect.y, 0.0001f)
        assertEquals(0.50f, snapped.horizontalGuideNorm!!, 0.0001f)

        val far = NormalizedFocusRect(0.14f, 0.14f, 0.10f, 0.10f)
        val noSnap = FreeZoneSnapMath.snapMove(far, emptyList())
        assertNull(noSnap.verticalGuideNorm)
        assertNull(noSnap.horizontalGuideNorm)
    }
}
