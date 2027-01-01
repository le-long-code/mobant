package com.example.mcp

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.core.profile.UserProfileLevel
import com.example.core.session.SessionActionResult
import com.example.core.session.SessionDefaults
import com.example.core.session.SessionManager
import com.example.core.session.SessionPreferencesAdapter
import com.example.core.session.WorkspaceRole
import com.example.data.local.MobantDatabase
import com.example.data.mcp.McpActivityKind
import com.example.data.mcp.McpActivityStatus
import com.example.data.mcp.McpAuthMode
import com.example.data.mcp.McpServerConfigDraft
import com.example.data.mcp.McpToolAnnotations
import com.example.data.mcp.McpToolDefinition
import com.example.data.mcp.McpToolRisk
import com.example.data.mcp.McpTransportType
import com.example.data.remote.EncryptedBlob
import com.example.data.remote.RemoteSecretVault
import com.example.data.remote.VaultCipherProvider
import com.example.data.repository.McpRepoResult
import com.example.data.repository.McpRepository
import com.example.data.storage.WorkspaceStorageEngine
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private class FakeVaultCipherProvider : VaultCipherProvider {
    override fun encrypt(plaintext: ByteArray): EncryptedBlob =
        EncryptedBlob("iv", android.util.Base64.encodeToString(plaintext, android.util.Base64.NO_WRAP))

    override fun decrypt(blob: EncryptedBlob): ByteArray =
        android.util.Base64.decode(blob.ciphertextBase64, android.util.Base64.NO_WRAP)
}

private class TestMcpSessionPrefs : SessionPreferencesAdapter {
    var userId = SessionDefaults.DEFAULT_USER_ID
    var workspaceId = SessionDefaults.DEFAULT_WORKSPACE_ID
    var lastActivity = 0L
    override suspend fun readActiveUserId() = userId
    override suspend fun readActiveWorkspaceId() = workspaceId
    override suspend fun readLastActivityMs() = lastActivity
    override suspend fun saveSelection(userId: Long, workspaceId: Long, activityMs: Long) {
        this.userId = userId; this.workspaceId = workspaceId; this.lastActivity = activityMs
    }
    override suspend fun updateLastActivity(activityMs: Long) { lastActivity = activityMs }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class McpMigration16To17AndRepositoryTest {

    private var db: MobantDatabase? = null

    @After
    fun tearDown() {
        db?.close()
        db = null
    }

    @Test
    fun migration16To17AddsMcpTablesWithoutLosingSessionData(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "test_mig_16_17_${System.nanoTime()}.db"
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()

        val tempDb = Room.databaseBuilder(context, MobantDatabase::class.java, dbName)
            .addMigrations(MobantDatabase.MIGRATION_15_16, MobantDatabase.MIGRATION_16_17)
            .allowMainThreadQueries()
            .build()
        db = tempDb

        // Trigger creation and confirm tables & indexes work end-to-end via DAOs
        val sessionManager = SessionManager(
            userDao = tempDb.localUserDao(),
            workspaceDao = tempDb.workspaceDao(),
            membershipDao = tempDb.workspaceMembershipDao(),
            prefs = TestMcpSessionPrefs(),
        )
        sessionManager.initialize()

        val vaultFile = File(context.cacheDir, "mcp_test_vault_${System.nanoTime()}.json")
        val vault = RemoteSecretVault(vaultFile, FakeVaultCipherProvider())
        val repo = McpRepository(
            serverDao = tempDb.mcpServerDao(),
            capabilityDao = tempDb.mcpCapabilityDao(),
            activityLogDao = tempDb.mcpActivityLogDao(),
            artifactDao = tempDb.artifactDao(),
            storageEngine = WorkspaceStorageEngine(
                context = context,
                activeSubdirProvider = {
                    sessionManager.activeSession.value.activeWorkspace?.storageSubdir.orEmpty()
                },
            ),
            secretVault = vault,
            sessionManager = sessionManager,
        )

        // Create workspace-scoped server with Bearer token
        val wsServerRes = repo.saveServer(
            McpServerConfigDraft(
                name = "Workspace API",
                isPersonalGlobal = false,
                transportType = McpTransportType.STREAMABLE_HTTP,
                endpointUrl = "https://ws.example.com/mcp",
                authMode = McpAuthMode.BEARER,
                bearerTokenInput = "secret-ws-token-999",
                customHeaders = mapOf(
                    "X-Trace" to "1",
                    "Authorization" to "should-be-stripped",
                ),
            ),
        )
        assertTrue(wsServerRes is McpRepoResult.Success)
        val wsServer = (wsServerRes as McpRepoResult.Success).value
        assertEquals(SessionDefaults.DEFAULT_WORKSPACE_ID, wsServer.workspaceId)
        assertEquals("secret-ws-token-999", repo.getBearerToken(wsServer))
        assertFalse(wsServer.customHeadersJson.contains("should-be-stripped"))
        assertTrue(wsServer.customHeadersJson.contains("X-Trace"))

        // Create personal/global server
        val personalRes = repo.saveServer(
            McpServerConfigDraft(
                name = "Personal CLI",
                isPersonalGlobal = true,
                transportType = McpTransportType.STREAMABLE_HTTP,
                endpointUrl = "https://me.example.com/mcp",
            ),
        )
        val personalServer = (personalRes as McpRepoResult.Success).value
        assertNull(personalServer.workspaceId)

        // Cache tool and record redacted log
        repo.cacheTools(
            wsServer.id,
            listOf(
                McpToolDefinition(
                    name = "ping",
                    title = "Ping",
                    description = "Health check",
                    inputSchemaJson = "{\"type\":\"object\",\"properties\":{}}",
                    annotations = McpToolAnnotations(readOnlyHint = true),
                ),
            ),
        )
        assertEquals(1, repo.observeCapabilities(wsServer.id).first().size)

        repo.recordActivity(
            server = wsServer,
            kind = McpActivityKind.TOOL_CALL,
            targetName = "ping",
            status = McpActivityStatus.SUCCESS,
            durationMs = 42,
            payloadSizeBytes = 128,
            summaryOrJson = """{"token":"leak_me","ok":true}""",
        )
        val logs = repo.workspaceActivityLogs.first()
        assertEquals(1, logs.size)
        assertFalse(logs.first().redactedSummary.contains("leak_me"))
        assertTrue(logs.first().redactedSummary.contains("[REDACTED]"))

        // Switch to second workspace: workspace-scoped server disappears, personal server remains visible
        val ws2 = (sessionManager.createWorkspace("Client B", "indigo") as SessionActionResult.Success).value
        sessionManager.switchWorkspace(ws2.id)
        val visibleInWs2 = repo.accessibleServers.first().map { it.name }
        assertEquals(listOf("Personal CLI"), visibleInWs2)

        // Add Viewer user in Client B and verify RBAC blocks writes & mutating MCP tools
        val viewer = (
            sessionManager.createLocalUser(
                displayName = "Observer",
                defaultTier = UserProfileLevel.MASTER,
                grantDefaultWorkspaceRole = WorkspaceRole.VIEWER,
            ) as SessionActionResult.Success
            ).value
        sessionManager.assignMemberRole(ws2.id, viewer.id, WorkspaceRole.VIEWER)
        sessionManager.switchUser(viewer.id)
        sessionManager.switchWorkspace(ws2.id)

        assertTrue(repo.canInvokeTool(McpToolRisk.READ_ONLY))
        assertFalse(repo.canInvokeTool(McpToolRisk.MUTATING))
        assertFalse(repo.canInvokeTool(McpToolRisk.DESTRUCTIVE))
        assertNotNull(repo.toolInvocationDenialReason(McpToolRisk.MUTATING))
        val deniedSave = repo.saveServer(
            McpServerConfigDraft(
                name = "Unauthorized",
                endpointUrl = "https://bad.example.com/mcp",
            ),
        )
        assertTrue(deniedSave is McpRepoResult.Denied)

        // Delete workspace server as Owner removes vaulted token
        sessionManager.switchUser(SessionDefaults.DEFAULT_USER_ID)
        sessionManager.switchWorkspace(SessionDefaults.DEFAULT_WORKSPACE_ID)
        val delRes = repo.deleteServer(wsServer)
        assertTrue(delRes is McpRepoResult.Success)
        assertFalse(vault.hasSecret(wsServer.secretKeyAlias))
        assertEquals(0, repo.observeCapabilities(wsServer.id).first().size)

        vaultFile.delete()
        dbFile.delete()
    }

    @Test
    fun migration16To17SqlMatchesRoomEntitySchema(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "test_real_mig_16_17_${System.nanoTime()}.db"
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()

        // Create a v16 SQLite DB by running MIGRATION_15_16 against minimal v15 tables,
        // then let Room validate upgrading it to v17 via MIGRATION_16_17.
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(16) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL("CREATE TABLE IF NOT EXISTS `workspace_artifacts` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `folderName` TEXT NOT NULL, `relativePath` TEXT NOT NULL, `kind` TEXT NOT NULL, `mimeType` TEXT NOT NULL, `sizeBytes` INTEGER NOT NULL, `sourceMiniApp` TEXT NOT NULL, `metadataSummary` TEXT NOT NULL, `tags` TEXT NOT NULL, `createdAtEpochMs` INTEGER NOT NULL, `updatedAtEpochMs` INTEGER NOT NULL, `workspaceId` INTEGER NOT NULL DEFAULT 1, `ownerUserId` INTEGER NOT NULL DEFAULT 1)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_workspace_artifacts_workspaceId` ON `workspace_artifacts` (`workspaceId`)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `pinned_folders` (`treeUri` TEXT NOT NULL, `displayName` TEXT NOT NULL, `pinnedAtEpochMs` INTEGER NOT NULL, `workspaceId` INTEGER NOT NULL DEFAULT 1, PRIMARY KEY(`treeUri`))")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_pinned_folders_workspaceId` ON `pinned_folders` (`workspaceId`)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `handoff_events` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `fromMiniApp` TEXT NOT NULL, `toMiniApp` TEXT NOT NULL, `actionLabel` TEXT NOT NULL, `artifactName` TEXT NOT NULL, `timestampEpochMs` INTEGER NOT NULL, `workspaceId` INTEGER NOT NULL DEFAULT 1, `ownerUserId` INTEGER NOT NULL DEFAULT 1)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_handoff_events_workspaceId` ON `handoff_events` (`workspaceId`)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `tutorial_projects` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `targetAppName` TEXT NOT NULL, `sessionFolder` TEXT NOT NULL, `status` TEXT NOT NULL, `captureIntervalMs` INTEGER NOT NULL, `tutorialUid` TEXT NOT NULL, `revision` INTEGER NOT NULL, `lastSyncedHash` TEXT NOT NULL, `lastSyncedRevision` INTEGER NOT NULL, `lastSyncedPdfPath` TEXT NOT NULL, `createdAtEpochMs` INTEGER NOT NULL, `updatedAtEpochMs` INTEGER NOT NULL, `workspaceId` INTEGER NOT NULL DEFAULT 1, `ownerUserId` INTEGER NOT NULL DEFAULT 1)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_tutorial_projects_workspaceId` ON `tutorial_projects` (`workspaceId`)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `tutorial_steps` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `tutorialId` INTEGER NOT NULL, `orderIndex` INTEGER NOT NULL, `artifactId` INTEGER, `imageRelativePath` TEXT NOT NULL, `stepTitle` TEXT NOT NULL, `actionInstruction` TEXT NOT NULL, `focusX` REAL, `focusY` REAL, `focusWidth` REAL, `focusHeight` REAL, `isIncluded` INTEGER NOT NULL, `ocrText` TEXT NOT NULL, `ocrStatus` TEXT NOT NULL, `stepUid` TEXT NOT NULL, `sourceContentHash` TEXT NOT NULL, `safeZoneX` REAL, `safeZoneY` REAL, `safeZoneWidth` REAL, `safeZoneHeight` REAL, `safeZoneStatus` TEXT NOT NULL, `level` INTEGER NOT NULL, `extraSafeZonesJson` TEXT NOT NULL, `outlineLevel` INTEGER NOT NULL, `isDivider` INTEGER NOT NULL, `subjectCutoutsJson` TEXT NOT NULL, `subjectCutoutStatus` TEXT NOT NULL, `createdAtEpochMs` INTEGER NOT NULL, FOREIGN KEY(`tutorialId`) REFERENCES `tutorial_projects`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_tutorial_steps_tutorialId` ON `tutorial_steps` (`tutorialId`)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `image_edit_recipes` (`sourceKey` TEXT NOT NULL, `displayName` TEXT NOT NULL, `recipeJson` TEXT NOT NULL, `exportFormat` TEXT NOT NULL, `exportQuality` INTEGER NOT NULL, `exportResize` TEXT NOT NULL, `updatedAtEpochMs` INTEGER NOT NULL, `workspaceId` INTEGER NOT NULL DEFAULT 1, PRIMARY KEY(`sourceKey`))")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_image_edit_recipes_workspaceId` ON `image_edit_recipes` (`workspaceId`)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `pdf_edit_recipes` (`sourceKey` TEXT NOT NULL, `displayName` TEXT NOT NULL, `recipeJson` TEXT NOT NULL, `exportPreset` TEXT NOT NULL, `hasEmbeddedManifest` INTEGER NOT NULL, `pageCount` INTEGER NOT NULL, `updatedAtEpochMs` INTEGER NOT NULL, `workspaceId` INTEGER NOT NULL DEFAULT 1, PRIMARY KEY(`sourceKey`))")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_pdf_edit_recipes_workspaceId` ON `pdf_edit_recipes` (`workspaceId`)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `text_documents` (`sourceKey` TEXT NOT NULL, `sourceType` TEXT NOT NULL, `uriOrPath` TEXT NOT NULL, `displayName` TEXT NOT NULL, `format` TEXT NOT NULL, `isPinned` INTEGER NOT NULL, `contentHash` TEXT NOT NULL, `sizeBytes` INTEGER NOT NULL, `lineEnding` TEXT NOT NULL, `hasBom` INTEGER NOT NULL, `lastCursorIndex` INTEGER NOT NULL, `isReadOnly` INTEGER NOT NULL, `lastOpenedAtEpochMs` INTEGER NOT NULL, `draftText` TEXT, `updatedAtEpochMs` INTEGER NOT NULL, `workspaceId` INTEGER NOT NULL DEFAULT 1, `ownerUserId` INTEGER NOT NULL DEFAULT 1, PRIMARY KEY(`sourceKey`))")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_text_documents_workspaceId` ON `text_documents` (`workspaceId`)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `remote_servers` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `host` TEXT NOT NULL, `sshPort` INTEGER NOT NULL, `protocolMode` TEXT NOT NULL, `username` TEXT NOT NULL, `authMethod` TEXT NOT NULL, `baseRemotePath` TEXT NOT NULL, `httpsBaseUrl` TEXT NOT NULL, `allowCleartextHttp` INTEGER NOT NULL, `requireBiometric` INTEGER NOT NULL, `isPinned` INTEGER NOT NULL, `lastStatus` TEXT NOT NULL, `lastLatencyMs` INTEGER, `lastConnectedAtEpochMs` INTEGER, `secretKeyAlias` TEXT NOT NULL, `createdAtEpochMs` INTEGER NOT NULL, `updatedAtEpochMs` INTEGER NOT NULL, `workspaceId` INTEGER NOT NULL DEFAULT 1, `ownerUserId` INTEGER NOT NULL DEFAULT 1)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_remote_servers_workspaceId` ON `remote_servers` (`workspaceId`)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `remote_host_keys` (`hostPortKey` TEXT NOT NULL, `algorithm` TEXT NOT NULL, `fingerprintSha256` TEXT NOT NULL, `publicKeyBase64` TEXT NOT NULL, `trustedAtEpochMs` INTEGER NOT NULL, `lastVerifiedAtEpochMs` INTEGER NOT NULL, PRIMARY KEY(`hostPortKey`))")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `remote_ssh_snippets` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `serverId` INTEGER, `label` TEXT NOT NULL, `category` TEXT NOT NULL, `commandTemplate` TEXT NOT NULL, `workingDir` TEXT NOT NULL, `confirmBeforeRun` INTEGER NOT NULL, `timeoutSeconds` INTEGER NOT NULL, `lastRunAtEpochMs` INTEGER, `createdAtEpochMs` INTEGER NOT NULL, FOREIGN KEY(`serverId`) REFERENCES `remote_servers`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_remote_ssh_snippets_serverId` ON `remote_ssh_snippets` (`serverId`)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `remote_https_presets` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `serverId` INTEGER NOT NULL, `label` TEXT NOT NULL, `method` TEXT NOT NULL, `relativePath` TEXT NOT NULL, `headersJson` TEXT NOT NULL, `bodyTemplate` TEXT NOT NULL, `timeoutSeconds` INTEGER NOT NULL, `lastRunAtEpochMs` INTEGER, `createdAtEpochMs` INTEGER NOT NULL, FOREIGN KEY(`serverId`) REFERENCES `remote_servers`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_remote_https_presets_serverId` ON `remote_https_presets` (`serverId`)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `remote_activity_logs` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `serverId` INTEGER NOT NULL, `serverName` TEXT NOT NULL, `kind` TEXT NOT NULL, `summary` TEXT NOT NULL, `targetPathOrUrl` TEXT NOT NULL, `status` TEXT NOT NULL, `bytesTransferred` INTEGER NOT NULL, `durationMs` INTEGER NOT NULL, `savedArtifactId` INTEGER, `timestampEpochMs` INTEGER NOT NULL)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `browser_bookmarks` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `url` TEXT NOT NULL, `title` TEXT NOT NULL, `folder` TEXT NOT NULL, `createdAtEpochMs` INTEGER NOT NULL, `updatedAtEpochMs` INTEGER NOT NULL, `workspaceId` INTEGER NOT NULL DEFAULT 1, `ownerUserId` INTEGER NOT NULL DEFAULT 1)")
                        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_browser_bookmarks_workspaceId_url` ON `browser_bookmarks` (`workspaceId`, `url`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_browser_bookmarks_workspaceId` ON `browser_bookmarks` (`workspaceId`)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `browser_downloads` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `url` TEXT NOT NULL, `fileName` TEXT NOT NULL, `mimeType` TEXT NOT NULL, `sizeBytes` INTEGER NOT NULL, `status` TEXT NOT NULL, `errorMessage` TEXT NOT NULL, `artifactId` INTEGER, `relativePath` TEXT NOT NULL, `sourcePageUrl` TEXT NOT NULL, `createdAtEpochMs` INTEGER NOT NULL, `completedAtEpochMs` INTEGER, `workspaceId` INTEGER NOT NULL DEFAULT 1, `ownerUserId` INTEGER NOT NULL DEFAULT 1)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_browser_downloads_workspaceId` ON `browser_downloads` (`workspaceId`)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `local_users` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `userUid` TEXT NOT NULL, `displayName` TEXT NOT NULL, `avatarColorKey` TEXT NOT NULL, `roleDefaultTier` TEXT NOT NULL, `pinHashBase64` TEXT NOT NULL, `pinSaltBase64` TEXT NOT NULL, `biometricEnabled` INTEGER NOT NULL, `isAdmin` INTEGER NOT NULL, `autoLockMinutes` INTEGER NOT NULL, `createdAtEpochMs` INTEGER NOT NULL, `lastActiveAtEpochMs` INTEGER NOT NULL)")
                        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_local_users_userUid` ON `local_users` (`userUid`)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `workspaces` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `workspaceUid` TEXT NOT NULL, `name` TEXT NOT NULL, `slug` TEXT NOT NULL, `accentColorKey` TEXT NOT NULL, `isDefault` INTEGER NOT NULL, `storageSubdir` TEXT NOT NULL, `createdByUserId` INTEGER NOT NULL DEFAULT 1, `createdAtEpochMs` INTEGER NOT NULL, `updatedAtEpochMs` INTEGER NOT NULL)")
                        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_workspaces_workspaceUid` ON `workspaces` (`workspaceUid`)")
                        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_workspaces_slug` ON `workspaces` (`slug`)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `workspace_memberships` (`workspaceId` INTEGER NOT NULL, `userId` INTEGER NOT NULL, `role` TEXT NOT NULL, `joinedAtEpochMs` INTEGER NOT NULL, PRIMARY KEY(`workspaceId`, `userId`), FOREIGN KEY(`workspaceId`) REFERENCES `workspaces`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE, FOREIGN KEY(`userId`) REFERENCES `local_users`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_workspace_memberships_workspaceId` ON `workspace_memberships` (`workspaceId`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_workspace_memberships_userId` ON `workspace_memberships` (`userId`)")
                        MobantDatabase.seedDefaultSessionSql(db, 1000L)
                    }
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build(),
        )
        helper.writableDatabase.close()

        val upgraded = Room.databaseBuilder(context, MobantDatabase::class.java, dbName)
            .addMigrations(MobantDatabase.MIGRATION_16_17, MobantDatabase.MIGRATION_17_18)
            .allowMainThreadQueries()
            .build()
        db = upgraded

        // Opening writableDatabase triggers Room schema validation against MIGRATION_16_17 + MIGRATION_17_18
        val users = upgraded.localUserDao().getAllSync()
        assertEquals(1, users.size)
        assertEquals(SessionDefaults.DEFAULT_USER_NAME, users.first().displayName)
        assertTrue(upgraded.mcpServerDao().getForWorkspaceSync(1L).isEmpty())

        dbFile.delete()
    }
}
