package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        WorkspaceArtifactEntity::class,
        PinnedFolderEntity::class,
        HandoffEventEntity::class,
        TutorialProjectEntity::class,
        TutorialStepEntity::class,
        ImageEditRecipeEntity::class,
        PdfEditRecipeEntity::class,
        TextDocumentEntity::class,
        RemoteServerEntity::class,
        TrustedHostKeyEntity::class,
        SshSnippetEntity::class,
        HttpsPresetEntity::class,
        RemoteActivityLogEntity::class,
        BrowserBookmarkEntity::class,
        BrowserDownloadEntity::class,
    ],
    version = 15,
    exportSchema = false,
)
abstract class MobantDatabase : RoomDatabase() {
    abstract fun artifactDao(): WorkspaceArtifactDao
    abstract fun pinnedFolderDao(): PinnedFolderDao
    abstract fun handoffEventDao(): HandoffEventDao
    abstract fun tutorialDao(): TutorialDao
    abstract fun imageEditRecipeDao(): ImageEditRecipeDao
    abstract fun pdfEditRecipeDao(): PdfEditRecipeDao
    abstract fun textDocumentDao(): TextDocumentDao
    abstract fun remoteServerDao(): RemoteServerDao
    abstract fun trustedHostKeyDao(): TrustedHostKeyDao
    abstract fun sshSnippetDao(): SshSnippetDao
    abstract fun httpsPresetDao(): HttpsPresetDao
    abstract fun remoteActivityLogDao(): RemoteActivityLogDao
    abstract fun browserBookmarkDao(): BrowserBookmarkDao
    abstract fun browserDownloadDao(): BrowserDownloadDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `tutorial_projects` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `title` TEXT NOT NULL,
                        `targetAppName` TEXT NOT NULL,
                        `sessionFolder` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `createdAtEpochMs` INTEGER NOT NULL,
                        `updatedAtEpochMs` INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `tutorial_steps` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `tutorialId` INTEGER NOT NULL,
                        `orderIndex` INTEGER NOT NULL,
                        `artifactId` INTEGER,
                        `imageRelativePath` TEXT NOT NULL,
                        `stepTitle` TEXT NOT NULL,
                        `actionInstruction` TEXT NOT NULL,
                        `focusX` REAL,
                        `focusY` REAL,
                        `focusWidth` REAL,
                        `focusHeight` REAL,
                        `isIncluded` INTEGER NOT NULL,
                        `createdAtEpochMs` INTEGER NOT NULL,
                        FOREIGN KEY(`tutorialId`) REFERENCES `tutorial_projects`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_tutorial_steps_tutorialId` ON `tutorial_steps` (`tutorialId`)",
                )
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `tutorial_projects` ADD COLUMN `captureIntervalMs` INTEGER NOT NULL DEFAULT 10000",
                )
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `image_edit_recipes` (
                        `sourceKey` TEXT NOT NULL,
                        `displayName` TEXT NOT NULL,
                        `recipeJson` TEXT NOT NULL,
                        `exportFormat` TEXT NOT NULL,
                        `exportQuality` INTEGER NOT NULL,
                        `exportResize` TEXT NOT NULL,
                        `updatedAtEpochMs` INTEGER NOT NULL,
                        PRIMARY KEY(`sourceKey`)
                    )
                    """.trimIndent(),
                )
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `tutorial_steps` ADD COLUMN `ocrText` TEXT NOT NULL DEFAULT ''",
                )
                db.execSQL(
                    "ALTER TABLE `tutorial_steps` ADD COLUMN `ocrStatus` TEXT NOT NULL DEFAULT ''",
                )
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `tutorial_projects` ADD COLUMN `tutorialUid` TEXT NOT NULL DEFAULT ''",
                )
                db.execSQL(
                    "ALTER TABLE `tutorial_projects` ADD COLUMN `revision` INTEGER NOT NULL DEFAULT 1",
                )
                db.execSQL(
                    "ALTER TABLE `tutorial_projects` ADD COLUMN `lastSyncedHash` TEXT NOT NULL DEFAULT ''",
                )
                db.execSQL(
                    "ALTER TABLE `tutorial_projects` ADD COLUMN `lastSyncedRevision` INTEGER NOT NULL DEFAULT 0",
                )
                db.execSQL(
                    "ALTER TABLE `tutorial_projects` ADD COLUMN `lastSyncedPdfPath` TEXT NOT NULL DEFAULT ''",
                )
                db.execSQL(
                    """
                    UPDATE `tutorial_projects`
                    SET `tutorialUid` = lower(hex(randomblob(4))) || '-' || lower(hex(randomblob(2))) || '-4' || substr(lower(hex(randomblob(2))),2) || '-' || substr('89ab',abs(random()) % 4 + 1, 1) || substr(lower(hex(randomblob(2))),2) || '-' || lower(hex(randomblob(6)))
                    WHERE `tutorialUid` = ''
                    """.trimIndent(),
                )
                db.execSQL(
                    "ALTER TABLE `tutorial_steps` ADD COLUMN `stepUid` TEXT NOT NULL DEFAULT ''",
                )
                db.execSQL(
                    "ALTER TABLE `tutorial_steps` ADD COLUMN `sourceContentHash` TEXT NOT NULL DEFAULT ''",
                )
                db.execSQL(
                    """
                    UPDATE `tutorial_steps`
                    SET `stepUid` = lower(hex(randomblob(4))) || '-' || lower(hex(randomblob(2))) || '-4' || substr(lower(hex(randomblob(2))),2) || '-' || substr('89ab',abs(random()) % 4 + 1, 1) || substr(lower(hex(randomblob(2))),2) || '-' || lower(hex(randomblob(6)))
                    WHERE `stepUid` = ''
                    """.trimIndent(),
                )
            }
        }

        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `pdf_edit_recipes` (
                        `sourceKey` TEXT NOT NULL,
                        `displayName` TEXT NOT NULL,
                        `recipeJson` TEXT NOT NULL,
                        `exportPreset` TEXT NOT NULL,
                        `hasEmbeddedManifest` INTEGER NOT NULL,
                        `pageCount` INTEGER NOT NULL,
                        `updatedAtEpochMs` INTEGER NOT NULL,
                        PRIMARY KEY(`sourceKey`)
                    )
                    """.trimIndent(),
                )
            }
        }

        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `text_documents` (
                        `sourceKey` TEXT NOT NULL,
                        `sourceType` TEXT NOT NULL,
                        `uriOrPath` TEXT NOT NULL,
                        `displayName` TEXT NOT NULL,
                        `format` TEXT NOT NULL,
                        `isPinned` INTEGER NOT NULL,
                        `contentHash` TEXT NOT NULL,
                        `sizeBytes` INTEGER NOT NULL,
                        `lineEnding` TEXT NOT NULL,
                        `hasBom` INTEGER NOT NULL,
                        `lastCursorIndex` INTEGER NOT NULL,
                        `isReadOnly` INTEGER NOT NULL,
                        `lastOpenedAtEpochMs` INTEGER NOT NULL,
                        `draftText` TEXT,
                        `updatedAtEpochMs` INTEGER NOT NULL,
                        PRIMARY KEY(`sourceKey`)
                    )
                    """.trimIndent(),
                )
            }
        }

        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `remote_servers` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `name` TEXT NOT NULL,
                        `host` TEXT NOT NULL,
                        `sshPort` INTEGER NOT NULL,
                        `protocolMode` TEXT NOT NULL,
                        `username` TEXT NOT NULL,
                        `authMethod` TEXT NOT NULL,
                        `baseRemotePath` TEXT NOT NULL,
                        `httpsBaseUrl` TEXT NOT NULL,
                        `allowCleartextHttp` INTEGER NOT NULL,
                        `requireBiometric` INTEGER NOT NULL,
                        `isPinned` INTEGER NOT NULL,
                        `lastStatus` TEXT NOT NULL,
                        `lastLatencyMs` INTEGER,
                        `lastConnectedAtEpochMs` INTEGER,
                        `secretKeyAlias` TEXT NOT NULL,
                        `createdAtEpochMs` INTEGER NOT NULL,
                        `updatedAtEpochMs` INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `remote_host_keys` (
                        `hostPortKey` TEXT NOT NULL,
                        `algorithm` TEXT NOT NULL,
                        `fingerprintSha256` TEXT NOT NULL,
                        `publicKeyBase64` TEXT NOT NULL,
                        `trustedAtEpochMs` INTEGER NOT NULL,
                        `lastVerifiedAtEpochMs` INTEGER NOT NULL,
                        PRIMARY KEY(`hostPortKey`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `remote_ssh_snippets` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `serverId` INTEGER,
                        `label` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `commandTemplate` TEXT NOT NULL,
                        `workingDir` TEXT NOT NULL,
                        `confirmBeforeRun` INTEGER NOT NULL,
                        `timeoutSeconds` INTEGER NOT NULL,
                        `lastRunAtEpochMs` INTEGER,
                        `createdAtEpochMs` INTEGER NOT NULL,
                        FOREIGN KEY(`serverId`) REFERENCES `remote_servers`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_remote_ssh_snippets_serverId` ON `remote_ssh_snippets` (`serverId`)",
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `remote_https_presets` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `serverId` INTEGER NOT NULL,
                        `label` TEXT NOT NULL,
                        `method` TEXT NOT NULL,
                        `relativePath` TEXT NOT NULL,
                        `headersJson` TEXT NOT NULL,
                        `bodyTemplate` TEXT NOT NULL,
                        `timeoutSeconds` INTEGER NOT NULL,
                        `lastRunAtEpochMs` INTEGER,
                        `createdAtEpochMs` INTEGER NOT NULL,
                        FOREIGN KEY(`serverId`) REFERENCES `remote_servers`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_remote_https_presets_serverId` ON `remote_https_presets` (`serverId`)",
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `remote_activity_logs` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `serverId` INTEGER NOT NULL,
                        `serverName` TEXT NOT NULL,
                        `kind` TEXT NOT NULL,
                        `summary` TEXT NOT NULL,
                        `targetPathOrUrl` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `bytesTransferred` INTEGER NOT NULL,
                        `durationMs` INTEGER NOT NULL,
                        `savedArtifactId` INTEGER,
                        `timestampEpochMs` INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
            }
        }

        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `tutorial_steps` ADD COLUMN `safeZoneX` REAL")
                db.execSQL("ALTER TABLE `tutorial_steps` ADD COLUMN `safeZoneY` REAL")
                db.execSQL("ALTER TABLE `tutorial_steps` ADD COLUMN `safeZoneWidth` REAL")
                db.execSQL("ALTER TABLE `tutorial_steps` ADD COLUMN `safeZoneHeight` REAL")
                db.execSQL("ALTER TABLE `tutorial_steps` ADD COLUMN `safeZoneStatus` TEXT NOT NULL DEFAULT ''")
            }
        }

        val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `tutorial_steps` ADD COLUMN `level` INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `tutorial_steps` ADD COLUMN `extraSafeZonesJson` TEXT NOT NULL DEFAULT ''")
            }
        }

        val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `tutorial_steps` ADD COLUMN `outlineLevel` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `tutorial_steps` ADD COLUMN `isDivider` INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_13_14 = object : Migration(13, 14) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `tutorial_steps` ADD COLUMN `subjectCutoutsJson` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `tutorial_steps` ADD COLUMN `subjectCutoutStatus` TEXT NOT NULL DEFAULT ''")
            }
        }

        val MIGRATION_14_15 = object : Migration(14, 15) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `browser_bookmarks` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `url` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `folder` TEXT NOT NULL,
                        `createdAtEpochMs` INTEGER NOT NULL,
                        `updatedAtEpochMs` INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_browser_bookmarks_url` ON `browser_bookmarks` (`url`)",
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `browser_downloads` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `url` TEXT NOT NULL,
                        `fileName` TEXT NOT NULL,
                        `mimeType` TEXT NOT NULL,
                        `sizeBytes` INTEGER NOT NULL,
                        `status` TEXT NOT NULL,
                        `errorMessage` TEXT NOT NULL,
                        `artifactId` INTEGER,
                        `relativePath` TEXT NOT NULL,
                        `sourcePageUrl` TEXT NOT NULL,
                        `createdAtEpochMs` INTEGER NOT NULL,
                        `completedAtEpochMs` INTEGER
                    )
                    """.trimIndent(),
                )
            }
        }

        @Volatile
        private var INSTANCE: MobantDatabase? = null

        fun getInstance(context: Context): MobantDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    MobantDatabase::class.java,
                    "mobant_workspace.db",
                )
                    .addMigrations(
                        MIGRATION_1_2,
                        MIGRATION_2_3,
                        MIGRATION_3_4,
                        MIGRATION_4_5,
                        MIGRATION_5_6,
                        MIGRATION_6_7,
                        MIGRATION_7_8,
                        MIGRATION_8_9,
                        MIGRATION_9_10,
                        MIGRATION_10_11,
                        MIGRATION_11_12,
                        MIGRATION_12_13,
                        MIGRATION_13_14,
                        MIGRATION_14_15,
                    )
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}

