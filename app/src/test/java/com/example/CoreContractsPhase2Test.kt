package com.example

import com.example.core.miniapp.HandoffAction
import com.example.core.miniapp.HandoffRouter
import com.example.core.miniapp.MiniAppId
import com.example.core.state.UndoRedoStack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreContractsPhase2Test {

    @Test
    fun undoRedoStackSupportsBoundsCoalescingAndRedoClear() {
        val stack = UndoRedoStack<String>(maxEntries = 3, coalesceWindowMs = 500L)
        assertFalse(stack.canUndo)
        assertFalse(stack.canRedo)

        // Rapid coalescable edits keep a single entry
        stack.record("a", canCoalesce = true, nowMs = 1_000L)
        stack.record("ab", canCoalesce = true, nowMs = 1_200L)
        assertEquals(1, stack.undoSize)

        // Force boundary creates a new entry even inside window
        stack.record("abc", forceBoundary = true, canCoalesce = true, nowMs = 1_300L)
        assertEquals(2, stack.undoSize)

        // Beyond maxEntries evicts oldest
        stack.record("d", canCoalesce = false, nowMs = 2_000L)
        stack.record("e", canCoalesce = false, nowMs = 3_000L)
        assertEquals(3, stack.undoSize)

        assertEquals("e", stack.undo("current"))
        assertTrue(stack.canRedo)
        assertEquals("current", stack.redo("e"))
        assertFalse(stack.canRedo)

        // New edit after undo clears redo branch
        assertEquals("e", stack.undo("current"))
        stack.record("branch", forceBoundary = true, nowMs = 4_000L)
        assertFalse(stack.canRedo)

        stack.clear()
        assertNull(stack.undo("x"))
        assertNull(stack.redo("x"))
    }

    @Test
    fun handoffRouterNavigatesLogsAndRespectsActionFlags() {
        val navigated = mutableListOf<MiniAppId>()
        val logged = mutableListOf<List<String>>()
        val capturedFolders = mutableListOf<String>()

        val router = HandoffRouter(
            navigateTo = { navigated += it },
            logHandoff = { from, to, action, artifact -> logged += listOf(from, to, action, artifact) },
            displayNameFor = { id ->
                when (id) {
                    MiniAppId.FILES -> "File Manager"
                    MiniAppId.CAMERA -> "Camera & QR"
                    MiniAppId.IMAGE_EDITOR -> "Image Editor"
                    MiniAppId.REMOTE_SERVERS -> "Remote Servers"
                    else -> id.route
                }
            },
            onCaptureIntoFolder = { capturedFolders += it.folderName },
        )

        // Capture handoff navigates and logs centrally
        router.dispatch(
            source = MiniAppId.FILES,
            action = HandoffAction.CaptureIntoFolder(folderName = "captures"),
        )
        assertEquals(listOf("captures"), capturedFolders)
        assertEquals(listOf(MiniAppId.CAMERA), navigated)
        assertEquals(1, logged.size)
        assertEquals(listOf("File Manager", "Camera & QR", "Capture into /captures", "/captures"), logged[0])

        // Image edit handoff navigates without duplicating controller log
        router.dispatch(
            source = MiniAppId.FILES,
            action = HandoffAction.EditImageInEditor(sourceLabel = "photo.png", fromMiniApp = "File Manager"),
        )
        assertEquals(listOf(MiniAppId.CAMERA, MiniAppId.IMAGE_EDITOR), navigated)
        assertEquals(1, logged.size)

        // Send to server keeps current route and skips duplicate log
        router.dispatch(
            source = MiniAppId.FILES,
            action = HandoffAction.SendToRemoteServer(fileName = "guide.pdf", fromMiniApp = "File Manager"),
        )
        assertEquals(2, navigated.size)
        assertEquals(1, logged.size)
    }
}
