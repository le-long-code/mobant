package com.example.session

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
import com.example.data.local.BrowserBookmarkEntity
import com.example.data.local.MobantDatabase
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private class InMemorySessionPrefs : SessionPreferencesAdapter {
    var userId: Long = SessionDefaults.DEFAULT_USER_ID
    var workspaceId: Long = SessionDefaults.DEFAULT_WORKSPACE_ID
    var lastActivityMs: Long = 0L

    override suspend fun readActiveUserId(): Long = userId
    override suspend fun readActiveWorkspaceId(): Long = workspaceId
    override suspend fun readLastActivityMs(): Long = lastActivityMs
    override suspend fun saveSelection(userId: Long, workspaceId: Long, activityMs: Long) {
        this.userId = userId
        this.workspaceId = workspaceId
        this.lastActivityMs = activityMs
    }
    override suspend fun updateLastActivity(activityMs: Long) {
        this.lastActivityMs = activityMs
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Migration15To16AndSessionTest {
    private var openDb: MobantDatabase? = null

    @After
    fun tearDown() {
        openDb?.close()
        openDb = null
    }

    @Test
    fun migration15To16PreservesLegacyRowsAndSupportsScopedBookmarks(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "test_mig_15_16_${System.nanoTime()}.db"
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()

        // Create a real v15 database schema with legacy data
        val helperConfig = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(dbName)
            .callback(object : SupportSQLiteOpenHelper.Callback(15) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    createMinimalV15Schema(db)
                    db.execSQL(
                        "INSERT INTO `workspace_artifacts` (`id`, `name`, `folderName`, `relativePath`, `kind`, `mimeType`, `sizeBytes`, `sourceMiniApp`, `metadataSummary`, `tags`, `createdAtEpochMs`, `updatedAtEpochMs`) " +
                            "VALUES (10, 'legacy.png', 'captures', 'captures/legacy.png', 'PHOTO', 'image/png', 1024, 'CAMERA', '', '', 100, 100)",
                    )
                    db.execSQL(
                        "INSERT INTO `browser_bookmarks` (`id`, `url`, `title`, `folder`, `createdAtEpochMs`, `updatedAtEpochMs`) " +
                            "VALUES (5, 'https://example.com', 'Example', 'General', 100, 100)",
                    )
                }
                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()
        val rawHelper = FrameworkSQLiteOpenHelperFactory().create(helperConfig)
        rawHelper.writableDatabase.close()
        rawHelper.close()

        // Re-open through Room at current version (v17) running MIGRATION_15_16 -> MIGRATION_16_17 and schema validation
        val roomDb = Room.databaseBuilder(context, MobantDatabase::class.java, dbName)
            .addMigrations(MobantDatabase.MIGRATION_15_16, MobantDatabase.MIGRATION_16_17)
            .allowMainThreadQueries()
            .build()
        openDb = roomDb

        val defaultUser = roomDb.localUserDao().getById(SessionDefaults.DEFAULT_USER_ID)
        val defaultWs = roomDb.workspaceDao().getById(SessionDefaults.DEFAULT_WORKSPACE_ID)
        val defaultMembership = roomDb.workspaceMembershipDao().getMembership(1L, 1L)
        assertNotNull(defaultUser)
        assertEquals("Default Operator", defaultUser?.displayName)
        assertNotNull(defaultWs)
        assertEquals("Personal", defaultWs?.name)
        assertEquals("OWNER", defaultMembership?.role)

        val migratedArtifact = roomDb.artifactDao().getById(10L)
        assertNotNull(migratedArtifact)
        assertEquals(1L, migratedArtifact?.workspaceId)
        assertEquals(1L, migratedArtifact?.ownerUserId)

        val migratedBookmark = roomDb.browserBookmarkDao().getByUrl("https://example.com")
        assertNotNull(migratedBookmark)
        assertEquals(1L, migratedBookmark?.workspaceId)

        // Verify same URL can now be bookmarked inside a second workspace
        val secondWsId = roomDb.workspaceDao().insert(
            com.example.data.local.WorkspaceEntity(
                name = "Client B",
                slug = "client-b",
                storageSubdir = "workspaces/client-b",
            ),
        )
        roomDb.browserBookmarkDao().upsert(
            BrowserBookmarkEntity(
                url = "https://example.com",
                title = "Client B Example",
                workspaceId = secondWsId,
                ownerUserId = 1L,
            ),
        )
        val allBookmarks = roomDb.openHelper.readableDatabase.query("SELECT COUNT(*) FROM `browser_bookmarks`")
        allBookmarks.use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(2, cursor.getInt(0))
        }

        dbFile.delete()
        context.getDatabasePath("$dbName-shm").delete()
        context.getDatabasePath("$dbName-wal").delete()
    }

    @Test
    fun sessionManagerHandlesSwitchingPinLockAutoLockAndRbacGuards(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, MobantDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        openDb = db

        var fakeNowMs = 1_000_000L
        val prefs = InMemorySessionPrefs()
        val manager = SessionManager(
            userDao = db.localUserDao(),
            workspaceDao = db.workspaceDao(),
            membershipDao = db.workspaceMembershipDao(),
            prefs = prefs,
            clockMs = { fakeNowMs },
        )

        val initial = manager.initialize()
        assertTrue(initial.isInitialized)
        assertEquals("Default Operator", initial.activeUser?.displayName)
        assertEquals("Personal", initial.activeWorkspace?.name)
        assertEquals(WorkspaceRole.OWNER, initial.activeRole)
        assertFalse(initial.isLocked)

        // Cannot delete default workspace
        val delDefault = manager.deleteWorkspace(SessionDefaults.DEFAULT_WORKSPACE_ID)
        assertTrue(delDefault is SessionActionResult.Error)

        // Create second user with PIN + auto-lock
        val createdUser = manager.createLocalUser(
            displayName = "Alice Reviewer",
            avatarColorKey = "indigo",
            defaultTier = UserProfileLevel.MASTER,
            pin = "2468",
            biometricEnabled = true,
            autoLockMinutes = 5,
            grantDefaultWorkspaceRole = WorkspaceRole.VIEWER,
        )
        assertTrue(createdUser is SessionActionResult.Success)
        val alice = (createdUser as SessionActionResult.Success).value
        assertTrue(alice.hasPin)

        // Wrong PIN denied
        val badSwitch = manager.switchUser(alice.id, pin = "1111")
        assertTrue(badSwitch is SessionActionResult.Denied)

        // Correct PIN succeeds and preserves VIEWER role even though tier is MASTER
        val goodSwitch = manager.switchUser(alice.id, pin = "2468")
        assertTrue(goodSwitch is SessionActionResult.Success)
        val aliceSession = (goodSwitch as SessionActionResult.Success).value
        assertEquals(alice.id, aliceSession.activeUserId)
        assertEquals(WorkspaceRole.VIEWER, aliceSession.activeRole)
        assertEquals(UserProfileLevel.MASTER, aliceSession.activeUser?.roleDefaultTier)

        // VIEWER cannot rename Personal workspace or remove Owner
        val deniedRename = manager.renameWorkspace(1L, "Hijacked", "coral")
        assertTrue(deniedRename is SessionActionResult.Denied)

        // Idle auto-lock triggers after 5 minutes
        fakeNowMs += 5 * 60_000L
        assertTrue(manager.checkAutoLockIfIdle())
        assertTrue(manager.activeSession.value.isLocked)

        // Unlock with PIN clears lock
        val unlocked = manager.unlockWithPin("2468")
        assertTrue(unlocked is SessionActionResult.Success)
        assertFalse(manager.activeSession.value.isLocked)

        // Cannot remove last OWNER of workspace 1
        manager.switchUser(SessionDefaults.DEFAULT_USER_ID)
        val removeLastOwner = manager.removeMember(1L, SessionDefaults.DEFAULT_USER_ID)
        assertTrue(removeLastOwner is SessionActionResult.Error)

        // Create and switch into a second workspace
        val wsRes = manager.createWorkspace("Field Audit", "emerald")
        assertTrue(wsRes is SessionActionResult.Success)
        val fieldWs = (wsRes as SessionActionResult.Success).value
        assertTrue(fieldWs.storageSubdir.startsWith("workspaces/"))
        val switchWsRes = manager.switchWorkspace(fieldWs.id)
        assertTrue(switchWsRes is SessionActionResult.Success)
        assertEquals(fieldWs.id, manager.activeSession.value.activeWorkspaceId)

        // Alice (non-member) cannot switch into Field Audit without membership
        manager.switchUser(alice.id, pin = "2468")
        val deniedWs = manager.switchWorkspace(fieldWs.id)
        assertTrue(deniedWs is SessionActionResult.Denied)
    }

    private fun createMinimalV15Schema(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `workspace_artifacts` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `name` TEXT NOT NULL, `folderName` TEXT NOT NULL, `relativePath` TEXT NOT NULL,
                `kind` TEXT NOT NULL, `mimeType` TEXT NOT NULL, `sizeBytes` INTEGER NOT NULL,
                `sourceMiniApp` TEXT NOT NULL, `metadataSummary` TEXT NOT NULL, `tags` TEXT NOT NULL,
                `createdAtEpochMs` INTEGER NOT NULL, `updatedAtEpochMs` INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `pinned_folders` (`treeUri` TEXT NOT NULL, `displayName` TEXT NOT NULL, `pinnedAtEpochMs` INTEGER NOT NULL, PRIMARY KEY(`treeUri`))",
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `handoff_events` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `fromMiniApp` TEXT NOT NULL, `toMiniApp` TEXT NOT NULL, `actionLabel` TEXT NOT NULL, `artifactName` TEXT NOT NULL, `timestampEpochMs` INTEGER NOT NULL)",
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `tutorial_projects` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `title` TEXT NOT NULL, `targetAppName` TEXT NOT NULL, `sessionFolder` TEXT NOT NULL,
                `status` TEXT NOT NULL, `captureIntervalMs` INTEGER NOT NULL, `tutorialUid` TEXT NOT NULL,
                `revision` INTEGER NOT NULL, `lastSyncedHash` TEXT NOT NULL, `lastSyncedRevision` INTEGER NOT NULL,
                `lastSyncedPdfPath` TEXT NOT NULL, `createdAtEpochMs` INTEGER NOT NULL, `updatedAtEpochMs` INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `tutorial_steps` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `tutorialId` INTEGER NOT NULL, `orderIndex` INTEGER NOT NULL, `artifactId` INTEGER,
                `imageRelativePath` TEXT NOT NULL, `stepTitle` TEXT NOT NULL, `actionInstruction` TEXT NOT NULL,
                `focusX` REAL, `focusY` REAL, `focusWidth` REAL, `focusHeight` REAL, `isIncluded` INTEGER NOT NULL,
                `ocrText` TEXT NOT NULL, `ocrStatus` TEXT NOT NULL,
                `safeZoneX` REAL, `safeZoneY` REAL, `safeZoneWidth` REAL, `safeZoneHeight` REAL, `safeZoneStatus` TEXT NOT NULL,
                `extraSafeZonesJson` TEXT NOT NULL, `level` INTEGER NOT NULL, `outlineLevel` INTEGER NOT NULL, `isDivider` INTEGER NOT NULL,
                `stepUid` TEXT NOT NULL, `sourceContentHash` TEXT NOT NULL,
                `subjectCutoutsJson` TEXT NOT NULL, `subjectCutoutStatus` TEXT NOT NULL, `createdAtEpochMs` INTEGER NOT NULL,
                FOREIGN KEY(`tutorialId`) REFERENCES `tutorial_projects`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_tutorial_steps_tutorialId` ON `tutorial_steps` (`tutorialId`)")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `image_edit_recipes` (`sourceKey` TEXT NOT NULL, `displayName` TEXT NOT NULL, `recipeJson` TEXT NOT NULL, `exportFormat` TEXT NOT NULL, `exportQuality` INTEGER NOT NULL, `exportResize` TEXT NOT NULL, `updatedAtEpochMs` INTEGER NOT NULL, PRIMARY KEY(`sourceKey`))",
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `pdf_edit_recipes` (`sourceKey` TEXT NOT NULL, `displayName` TEXT NOT NULL, `recipeJson` TEXT NOT NULL, `exportPreset` TEXT NOT NULL, `hasEmbeddedManifest` INTEGER NOT NULL, `pageCount` INTEGER NOT NULL, `updatedAtEpochMs` INTEGER NOT NULL, PRIMARY KEY(`sourceKey`))",
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `text_documents` (
                `sourceKey` TEXT NOT NULL, `sourceType` TEXT NOT NULL, `uriOrPath` TEXT NOT NULL, `displayName` TEXT NOT NULL,
                `format` TEXT NOT NULL, `isPinned` INTEGER NOT NULL, `contentHash` TEXT NOT NULL, `sizeBytes` INTEGER NOT NULL,
                `lineEnding` TEXT NOT NULL, `hasBom` INTEGER NOT NULL, `lastCursorIndex` INTEGER NOT NULL, `isReadOnly` INTEGER NOT NULL,
                `lastOpenedAtEpochMs` INTEGER NOT NULL, `draftText` TEXT, `updatedAtEpochMs` INTEGER NOT NULL, PRIMARY KEY(`sourceKey`)
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `remote_servers` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `host` TEXT NOT NULL, `sshPort` INTEGER NOT NULL,
                `protocolMode` TEXT NOT NULL, `username` TEXT NOT NULL, `authMethod` TEXT NOT NULL, `baseRemotePath` TEXT NOT NULL,
                `httpsBaseUrl` TEXT NOT NULL, `allowCleartextHttp` INTEGER NOT NULL, `requireBiometric` INTEGER NOT NULL, `isPinned` INTEGER NOT NULL,
                `lastStatus` TEXT NOT NULL, `lastLatencyMs` INTEGER, `lastConnectedAtEpochMs` INTEGER, `secretKeyAlias` TEXT NOT NULL,
                `createdAtEpochMs` INTEGER NOT NULL, `updatedAtEpochMs` INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `remote_host_keys` (`hostPortKey` TEXT NOT NULL, `algorithm` TEXT NOT NULL, `fingerprintSha256` TEXT NOT NULL, `publicKeyBase64` TEXT NOT NULL, `trustedAtEpochMs` INTEGER NOT NULL, `lastVerifiedAtEpochMs` INTEGER NOT NULL, PRIMARY KEY(`hostPortKey`))",
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `remote_ssh_snippets` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `serverId` INTEGER, `label` TEXT NOT NULL, `category` TEXT NOT NULL,
                `commandTemplate` TEXT NOT NULL, `workingDir` TEXT NOT NULL, `confirmBeforeRun` INTEGER NOT NULL, `timeoutSeconds` INTEGER NOT NULL,
                `lastRunAtEpochMs` INTEGER, `createdAtEpochMs` INTEGER NOT NULL,
                FOREIGN KEY(`serverId`) REFERENCES `remote_servers`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_remote_ssh_snippets_serverId` ON `remote_ssh_snippets` (`serverId`)")
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `remote_https_presets` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `serverId` INTEGER NOT NULL, `label` TEXT NOT NULL, `method` TEXT NOT NULL,
                `relativePath` TEXT NOT NULL, `headersJson` TEXT NOT NULL, `bodyTemplate` TEXT NOT NULL, `timeoutSeconds` INTEGER NOT NULL,
                `lastRunAtEpochMs` INTEGER, `createdAtEpochMs` INTEGER NOT NULL,
                FOREIGN KEY(`serverId`) REFERENCES `remote_servers`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_remote_https_presets_serverId` ON `remote_https_presets` (`serverId`)")
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `remote_activity_logs` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `serverId` INTEGER NOT NULL, `serverName` TEXT NOT NULL, `kind` TEXT NOT NULL,
                `summary` TEXT NOT NULL, `targetPathOrUrl` TEXT NOT NULL, `status` TEXT NOT NULL, `bytesTransferred` INTEGER NOT NULL,
                `durationMs` INTEGER NOT NULL, `savedArtifactId` INTEGER, `timestampEpochMs` INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `browser_bookmarks` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `url` TEXT NOT NULL, `title` TEXT NOT NULL, `folder` TEXT NOT NULL, `createdAtEpochMs` INTEGER NOT NULL, `updatedAtEpochMs` INTEGER NOT NULL)",
        )
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_browser_bookmarks_url` ON `browser_bookmarks` (`url`)")
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `browser_downloads` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `url` TEXT NOT NULL, `fileName` TEXT NOT NULL, `mimeType` TEXT NOT NULL,
                `sizeBytes` INTEGER NOT NULL, `status` TEXT NOT NULL, `errorMessage` TEXT NOT NULL, `artifactId` INTEGER,
                `relativePath` TEXT NOT NULL, `sourcePageUrl` TEXT NOT NULL, `createdAtEpochMs` INTEGER NOT NULL, `completedAtEpochMs` INTEGER
            )
            """.trimIndent(),
        )
    }
}
