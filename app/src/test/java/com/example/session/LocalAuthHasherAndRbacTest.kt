package com.example.session

import com.example.core.session.AvatarAndAccentPalette
import com.example.core.session.LocalAuthHasher
import com.example.core.session.WorkspaceAction
import com.example.core.session.WorkspaceRbacPolicy
import com.example.core.session.WorkspaceRole
import com.example.core.session.WorkspaceSlugUtil
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalAuthHasherAndRbacTest {

    @Test
    fun pinFormatAcceptsOnlyFourToEightDigits() {
        assertTrue(LocalAuthHasher.isValidPinFormat("1234"))
        assertTrue(LocalAuthHasher.isValidPinFormat("00991122"))
        assertFalse(LocalAuthHasher.isValidPinFormat("123"))
        assertFalse(LocalAuthHasher.isValidPinFormat("123456789"))
        assertFalse(LocalAuthHasher.isValidPinFormat("12ab"))
        assertFalse(LocalAuthHasher.isValidPinFormat(""))
    }

    @Test
    fun pinHashUsesUniqueSaltAndVerifiesCorrectly() {
        val first = LocalAuthHasher.hashPin("4829", iterations = 1_000)
        val second = LocalAuthHasher.hashPin("4829", iterations = 1_000)

        assertNotEquals(first.saltBase64, second.saltBase64)
        assertNotEquals(first.hashBase64, second.hashBase64)
        assertTrue(LocalAuthHasher.verifyPin("4829", first.hashBase64, first.saltBase64, iterations = 1_000))
        assertTrue(LocalAuthHasher.verifyPin("4829", second.hashBase64, second.saltBase64, iterations = 1_000))
        assertFalse(LocalAuthHasher.verifyPin("4828", first.hashBase64, first.saltBase64, iterations = 1_000))
        assertFalse(LocalAuthHasher.verifyPin("4829", "not-base64!!!", first.saltBase64, iterations = 1_000))
        assertFalse(LocalAuthHasher.verifyPin("4829", "", "", iterations = 1_000))
    }

    @Test
    fun rbacMatrixSeparatesOwnerEditorViewerCapabilities() {
        // Owner can do everything
        WorkspaceAction.entries.forEach { action ->
            assertTrue("Owner should be allowed $action", WorkspaceRbacPolicy.isAllowed(WorkspaceRole.OWNER, action))
            assertNull(WorkspaceRbacPolicy.denialReason(WorkspaceRole.OWNER, action))
        }

        // Editor can write/delete/invoke mutating MCP, but not manage members or workspace
        assertTrue(WorkspaceRbacPolicy.isAllowed(WorkspaceRole.EDITOR, WorkspaceAction.WRITE_CONTENT))
        assertTrue(WorkspaceRbacPolicy.isAllowed(WorkspaceRole.EDITOR, WorkspaceAction.DELETE_CONTENT))
        assertTrue(WorkspaceRbacPolicy.isAllowed(WorkspaceRole.EDITOR, WorkspaceAction.INVOKE_MUTATING_MCP))
        assertFalse(WorkspaceRbacPolicy.isAllowed(WorkspaceRole.EDITOR, WorkspaceAction.MANAGE_MEMBERS))
        assertFalse(WorkspaceRbacPolicy.isAllowed(WorkspaceRole.EDITOR, WorkspaceAction.MANAGE_WORKSPACE))
        assertNotNull(WorkspaceRbacPolicy.denialReason(WorkspaceRole.EDITOR, WorkspaceAction.MANAGE_WORKSPACE))

        // Viewer is read-only + read-only MCP
        assertTrue(WorkspaceRbacPolicy.isAllowed(WorkspaceRole.VIEWER, WorkspaceAction.READ_CONTENT))
        assertTrue(WorkspaceRbacPolicy.isAllowed(WorkspaceRole.VIEWER, WorkspaceAction.EXPORT_CONTENT))
        assertTrue(WorkspaceRbacPolicy.isAllowed(WorkspaceRole.VIEWER, WorkspaceAction.INVOKE_READ_ONLY_MCP))
        assertFalse(WorkspaceRbacPolicy.isAllowed(WorkspaceRole.VIEWER, WorkspaceAction.WRITE_CONTENT))
        assertFalse(WorkspaceRbacPolicy.isAllowed(WorkspaceRole.VIEWER, WorkspaceAction.DELETE_CONTENT))
        assertFalse(WorkspaceRbacPolicy.isAllowed(WorkspaceRole.VIEWER, WorkspaceAction.INVOKE_MUTATING_MCP))
        assertFalse(WorkspaceRbacPolicy.isAllowed(WorkspaceRole.VIEWER, WorkspaceAction.MANAGE_MEMBERS))
        assertFalse(WorkspaceRbacPolicy.isAllowed(WorkspaceRole.VIEWER, WorkspaceAction.MANAGE_WORKSPACE))
    }

    @Test
    fun slugAndStorageSubdirSanitizeSafely() {
        assertEquals("client-alpha-2026", WorkspaceSlugUtil.slugify("  Client Alpha / 2026!!  "))
        assertEquals("workspace", WorkspaceSlugUtil.slugify("///"))
        assertEquals("personal-2", WorkspaceSlugUtil.uniqueSlug("Personal", setOf("personal")))
        assertEquals("personal-3", WorkspaceSlugUtil.uniqueSlug("Personal", setOf("personal", "personal-2")))
        assertEquals("workspaces/abc-123", WorkspaceSlugUtil.storageSubdirFor("../abc-123/"))
        assertEquals("teal", AvatarAndAccentPalette.normalize("unknown", "teal"))
        assertEquals("indigo", AvatarAndAccentPalette.normalize(" INDIGO ", "teal"))
    }
}
