package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        ProjectEntity::class,
        MediaTakeEntity::class,
        LutProfileEntity::class,
        TeleprompterScriptEntity::class,
        BackupQueueEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class StudioDatabase : RoomDatabase() {
    abstract fun projectDao(): ProjectDao
    abstract fun mediaTakeDao(): MediaTakeDao
    abstract fun lutProfileDao(): LutProfileDao
    abstract fun teleprompterScriptDao(): TeleprompterScriptDao
    abstract fun backupQueueDao(): BackupQueueDao

    companion object {
        @Volatile
        private var INSTANCE: StudioDatabase? = null

        fun getInstance(context: Context): StudioDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    StudioDatabase::class.java,
                    "cinereel_pro_studio.db"
                ).fallbackToDestructiveMigration(true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
