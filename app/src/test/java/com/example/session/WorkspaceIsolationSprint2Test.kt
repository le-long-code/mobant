package com.example.session

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.session.SessionDefaults
import com.example.data.local.BrowserBookmarkEntity
import com.example.data.local.LocalUserEntity
import com.example.data.local.MobantDatabase
import com.example.data.local.RemoteServerEntity
import com.example.data.local.TutorialProjectEntity
import com.example.data.local.TutorialStepEntity
import com.example.data.local.WorkspaceArtifactEntity
import com.example.data.local.WorkspaceEntity
import com.example.data.remote.EncryptedBlob
import com.example.data.remote.RemoteSecretPayload
import com.example.data.remote.RemoteSecretVault
import com.example.data.remote.VaultCipherProvider
import com.example.data.storage.WorkspaceStorageEngine
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WorkspaceIsolationSprint2Test {

    private class FakeVaultCipherProvider : VaultCipherProvider {
        override fun encrypt(plaintext: ByteArray): EncryptedBlob {
            val encoded = org.bouncycastle.util.encoders.Base64.toBase64String(plaintext.reversedArray())
            return EncryptedBlob(ivBase64 = "fake-iv", ciphertextBase64 = encoded)
        }

        override fun decrypt(blob: EncryptedBlob): ByteArray {
            return org.bouncycastle.util.encoders.Base64.decode(blob.ciphertextBase64).reversedArray()
        }
    }

    @Test
    fun storagePartitioningBlocksTraversalAndSeparatesWorkspaces() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        var activeSubdir = ""
        val engine = WorkspaceStorageEngine(context) { activeSubdir }
        // Clean test root before running
        engine.storageRootDir.deleteRecursively()

        // Legacy default workspace ("") writes directly under storageRootDir
        val legacyFile = engine.writeTextFile("notes", "personal.md", "hello personal")
        val legacyRel = engine.relativePathFor(legacyFile)
        assertEquals("notes/personal.md", legacyRel)
        assertTrue(engine.resolveFile(legacyRel).exists())

        // Secondary workspace writes under workspaces/<uid>/
        activeSubdir = "workspaces/ws-alpha-123"
        val alphaFile = engine.writeTextFile("notes", "alpha.md", "hello alpha secret data")
        val alphaRel = engine.relativePathFor(alphaFile)
        assertEquals("workspaces/ws-alpha-123/notes/alpha.md", alphaRel)
        assertTrue(engine.resolveFile(alphaRel).exists())
        // Both paths remain resolvable via storageRootDir anchor
        assertTrue(engine.resolveFile(legacyRel).exists())

        // Legacy root hides reserved "workspaces" directory and excludes its bytes
        activeSubdir = ""
        assertFalse(engine.listFolders().contains(WorkspaceStorageEngine.RESERVED_WORKSPACES_DIR))
        assertEquals(WorkspaceStorageEngine.FOLDER_CAPTURES, engine.sanitizeFolderName("workspaces"))
        val legacyUsage = engine.computeWorkspaceUsageBytes("")
        val alphaUsage = engine.computeWorkspaceUsageBytes("workspaces/ws-alpha-123")
        assertEquals("hello personal".toByteArray().size.toLong(), legacyUsage)
        assertEquals("hello alpha secret data".toByteArray().size.toLong(), alphaUsage)

        // Path traversal including sibling prefix attack must be rejected
        val siblingTrap = File(engine.storageRootDir.parentFile, "mobant_workspace_evil/leak.txt")
        siblingTrap.parentFile?.mkdirs()
        siblingTrap.writeText("evil")
        try {
            var threwSibling = false
            try {
                engine.resolveFile("../mobant_workspace_evil/leak.txt")
            } catch (_: IllegalArgumentException) {
                threwSibling = true
            }
            assertTrue("Sibling-prefix path traversal must be rejected", threwSibling)

            var threwParent = false
            try {
                engine.resolveFile("../../secret.txt")
            } catch (_: IllegalArgumentException) {
                threwParent = true
            }
            assertTrue("Parent path traversal must be rejected", threwParent)
        } finally {
            siblingTrap.parentFile?.deleteRecursively()
        }

        // Cross-workspace copy & move
        val copiedToAlpha = engine.copyFileBetweenWorkspaces(
            sourceRelativePath = legacyRel,
            targetStorageSubdir = "workspaces/ws-alpha-123",
            targetFolderName = "notes",
        )
        assertNotNull(copiedToAlpha)
        assertTrue(engine.resolveFile(legacyRel).exists())
        assertTrue(copiedToAlpha!!.relativePath.startsWith("workspaces/ws-alpha-123/notes/"))

        val movedToBeta = engine.moveFileBetweenWorkspaces(
            sourceRelativePath = copiedToAlpha.relativePath,
            targetStorageSubdir = "workspaces/ws-beta-456",
            targetFolderName = "notes",
        )
        assertNotNull(movedToBeta)
        assertFalse(copiedToAlpha.file.exists())
        assertTrue(movedToBeta!!.relativePath.startsWith("workspaces/ws-beta-456/notes/"))

        // deleteWorkspaceDir removes only target workspace and refuses blank/root
        assertFalse(engine.deleteWorkspaceDir(""))
        assertFalse(engine.deleteWorkspaceDir("   "))
        assertTrue(engine.deleteWorkspaceDir("workspaces/ws-beta-456"))
        assertFalse(movedToBeta.file.exists())
        assertTrue(engine.resolveFile(legacyRel).exists())
        assertTrue(engine.resolveFile(alphaRel).exists())

        engine.storageRootDir.deleteRecursively()
    }

    @Test
    fun secretVaultNamespacesAliasesAndDeletesByPrefixOnly() {
        val tempDir = Files.createTempDirectory("mobant_vault_s2").toFile()
        try {
            val vault = RemoteSecretVault(File(tempDir, "vault.json"), FakeVaultCipherProvider())
            val u1w1 = RemoteSecretVault.scopedAlias(userId = 1L, workspaceId = 1L, entryUid = "srv-a")
            val u1w2 = RemoteSecretVault.scopedAlias(userId = 1L, workspaceId = 2L, entryUid = "srv-b")
            val u2w2 = RemoteSecretVault.scopedAlias(userId = 2L, workspaceId = 2L, entryUid = "srv-c")

            assertEquals("u:1:w:1:s:srv-a", u1w1)
            assertEquals("u:1:w:2:s:srv-b", u1w2)
            assertEquals("u:2:w:2:s:srv-c", u2w2)

            vault.saveSecret(u1w1, RemoteSecretPayload(password = "p1"))
            vault.saveSecret(u1w2, RemoteSecretPayload(bearerToken = "t2"))
            vault.saveSecret(u2w2, RemoteSecretPayload(bearerToken = "t3"))

            assertEquals(listOf(u1w2), vault.listAliasesWithPrefix(RemoteSecretVault.workspacePrefix(1L, 2L)))
            val removed = vault.deleteAliasesWithPrefix(RemoteSecretVault.workspacePrefix(1L, 2L))
            assertEquals(1, removed)

            assertNotNull(vault.getSecret(u1w1))
            assertNull(vault.getSecret(u1w2))
            assertNotNull(vault.getSecret(u2w2))
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun roomScopedDaoQueriesIsolateAllCoreTables(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, MobantDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val userId = db.localUserDao().insert(
                LocalUserEntity(
                    userUid = "u-1",
                    displayName = "Operator",
                ),
            )
            val ws1 = db.workspaceDao().insert(
                WorkspaceEntity(
                    workspaceUid = "ws-1",
                    name = "Personal",
                    slug = "personal",
                    storageSubdir = "",
                    createdByUserId = userId,
                ),
            )
            val ws2 = db.workspaceDao().insert(
                WorkspaceEntity(
                    workspaceUid = "ws-2",
                    name = "Client",
                    slug = "client",
                    storageSubdir = "workspaces/ws-2",
                    createdByUserId = userId,
                ),
            )

            // Artifacts
            db.artifactDao().insert(
                WorkspaceArtifactEntity(
                    workspaceId = ws1,
                    ownerUserId = userId,
                    name = "a1.md",
                    folderName = "notes",
                    relativePath = "notes/a1.md",
                    kind = "DOCUMENT",
                    mimeType = "text/markdown",
                    sizeBytes = 10,
                    sourceMiniApp = "FILES",
                ),
            )
            db.artifactDao().insert(
                WorkspaceArtifactEntity(
                    workspaceId = ws2,
                    ownerUserId = userId,
                    name = "a2.md",
                    folderName = "notes",
                    relativePath = "workspaces/ws-2/notes/a2.md",
                    kind = "DOCUMENT",
                    mimeType = "text/markdown",
                    sizeBytes = 20,
                    sourceMiniApp = "FILES",
                ),
            )
            assertEquals(listOf("a1.md"), db.artifactDao().observeForWorkspace(ws1).first().map { it.name })
            assertEquals(listOf("a2.md"), db.artifactDao().observeForWorkspace(ws2).first().map { it.name })
            assertEquals(1, db.artifactDao().countForWorkspace(ws1))
            assertEquals(1, db.artifactDao().countForWorkspace(ws2))

            // Bookmarks with identical URL across workspaces
            val sharedUrl = "https://example.com/docs"
            db.browserBookmarkDao().upsert(
                BrowserBookmarkEntity(workspaceId = ws1, ownerUserId = userId, url = sharedUrl, title = "WS1 Docs"),
            )
            db.browserBookmarkDao().upsert(
                BrowserBookmarkEntity(workspaceId = ws2, ownerUserId = userId, url = sharedUrl, title = "WS2 Docs"),
            )
            assertEquals("WS1 Docs", db.browserBookmarkDao().getByUrlInWorkspace(ws1, sharedUrl)?.title)
            assertEquals("WS2 Docs", db.browserBookmarkDao().getByUrlInWorkspace(ws2, sharedUrl)?.title)
            db.browserBookmarkDao().deleteByUrlInWorkspace(ws1, sharedUrl)
            assertNull(db.browserBookmarkDao().getByUrlInWorkspace(ws1, sharedUrl))
            assertNotNull(db.browserBookmarkDao().getByUrlInWorkspace(ws2, sharedUrl))

            // Tutorial projects & steps INNER JOIN isolation
            val proj1 = db.tutorialDao().insertProject(
                TutorialProjectEntity(
                    workspaceId = ws1,
                    ownerUserId = userId,
                    title = "P1",
                    sessionFolder = "p1_001",
                ),
            )
            val proj2 = db.tutorialDao().insertProject(
                TutorialProjectEntity(
                    workspaceId = ws2,
                    ownerUserId = userId,
                    title = "P2",
                    sessionFolder = "p2_002",
                ),
            )
            db.tutorialDao().insertStep(
                TutorialStepEntity(
                    tutorialId = proj1,
                    orderIndex = 0,
                    imageRelativePath = "tutorials/p1.png",
                    stepTitle = "Step 1",
                ),
            )
            db.tutorialDao().insertStep(
                TutorialStepEntity(
                    tutorialId = proj2,
                    orderIndex = 0,
                    imageRelativePath = "workspaces/ws-2/tutorials/p2.png",
                    stepTitle = "Step 1",
                ),
            )
            assertEquals(listOf("P1"), db.tutorialDao().observeProjectsForWorkspace(ws1).first().map { it.title })
            assertEquals(listOf("P2"), db.tutorialDao().observeProjectsForWorkspace(ws2).first().map { it.title })
            assertEquals(listOf(proj1), db.tutorialDao().observeStepsForWorkspace(ws1).first().map { it.tutorialId })
            assertEquals(listOf(proj2), db.tutorialDao().observeStepsForWorkspace(ws2).first().map { it.tutorialId })

            // Remote servers
            db.remoteServerDao().insert(
                RemoteServerEntity(
                    workspaceId = ws1,
                    ownerUserId = userId,
                    name = "Home SSH",
                    host = "10.0.0.1",
                    protocolMode = "SSH_SFTP",
                    authMethod = "SSH_KEY",
                ),
            )
            db.remoteServerDao().insert(
                RemoteServerEntity(
                    workspaceId = ws2,
                    ownerUserId = userId,
                    name = "Client API",
                    host = "api.client.example",
                    protocolMode = "HTTPS",
                    authMethod = "BEARER_TOKEN",
                ),
            )
            assertEquals(listOf("Home SSH"), db.remoteServerDao().observeForWorkspace(ws1).first().map { it.name })
            assertEquals(listOf("Client API"), db.remoteServerDao().observeForWorkspace(ws2).first().map { it.name })

            assertEquals(SessionDefaults.DEFAULT_WORKSPACE_ID, ws1)
        } finally {
            db.close()
        }
    }
}
