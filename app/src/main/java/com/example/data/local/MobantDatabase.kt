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
    ],
    version = 3,
    exportSchema = false,
)
abstract class MobantDatabase : RoomDatabase() {
    abstract fun artifactDao(): WorkspaceArtifactDao
    abstract fun pinnedFolderDao(): PinnedFolderDao
    abstract fun handoffEventDao(): HandoffEventDao
    abstract fun tutorialDao(): TutorialDao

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

        @Volatile
        private var INSTANCE: MobantDatabase? = null

        fun getInstance(context: Context): MobantDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    MobantDatabase::class.java,
                    "mobant_workspace.db",
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}

