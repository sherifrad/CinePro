package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        ProjectEntity::class,
        MediaTakeEntity::class,
        LutProfileEntity::class,
        TeleprompterScriptEntity::class,
        BackupQueueEntity::class
    ],
    version = 2,
    exportSchema = true
)
abstract class StudioDatabase : RoomDatabase() {
    abstract fun projectDao(): ProjectDao
    abstract fun mediaTakeDao(): MediaTakeDao
    abstract fun lutProfileDao(): LutProfileDao
    abstract fun teleprompterScriptDao(): TeleprompterScriptDao
    abstract fun backupQueueDao(): BackupQueueDao

    companion object {
        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE media_takes ADD COLUMN status TEXT NOT NULL DEFAULT 'OK'")
                db.execSQL("ALTER TABLE media_takes ADD COLUMN errorCode TEXT")
                db.execSQL("ALTER TABLE media_takes ADD COLUMN errorMessage TEXT")
                db.execSQL("ALTER TABLE media_takes ADD COLUMN requestedResolution TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE media_takes ADD COLUMN requestedFps INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE media_takes ADD COLUMN requestedHdr TEXT NOT NULL DEFAULT ''")
            }
        }

        @Volatile
        private var INSTANCE: StudioDatabase? = null

        fun getInstance(context: Context): StudioDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    StudioDatabase::class.java,
                    "cinereel_pro_studio.db"
                ).addMigrations(MIGRATION_1_2).build()
                    .also { INSTANCE = it }
            }
        }
    }
}
