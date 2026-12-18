package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        WorkspaceArtifactEntity::class,
        PinnedFolderEntity::class,
        HandoffEventEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class MobantDatabase : RoomDatabase() {
    abstract fun artifactDao(): WorkspaceArtifactDao
    abstract fun pinnedFolderDao(): PinnedFolderDao
    abstract fun handoffEventDao(): HandoffEventDao

    companion object {
        @Volatile
        private var INSTANCE: MobantDatabase? = null

        fun getInstance(context: Context): MobantDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    MobantDatabase::class.java,
                    "mobant_workspace.db",
                ).build().also { INSTANCE = it }
            }
        }
    }
}
