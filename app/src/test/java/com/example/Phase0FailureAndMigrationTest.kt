package com.example

import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.MediaTakeEntity
import com.example.data.local.StudioDatabase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Phase0FailureAndMigrationTest {

    private fun createV1Database(context: Context, dbName: String): SupportSQLiteOpenHelper {
        return FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(1) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL(
                            "CREATE TABLE IF NOT EXISTS `media_takes` (" +
                                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                                "`projectId` INTEGER NOT NULL, " +
                                "`mediaStoreUri` TEXT NOT NULL, " +
                                "`rawDngUri` TEXT, " +
                                "`fileName` TEXT NOT NULL, " +
                                "`mediaType` TEXT NOT NULL, " +
                                "`mimeType` TEXT NOT NULL, " +
                                "`durationMs` INTEGER NOT NULL, " +
                                "`resolution` TEXT NOT NULL, " +
                                "`fps` INTEGER NOT NULL, " +
                                "`hdrProfile` TEXT NOT NULL, " +
                                "`iso` INTEGER NOT NULL, " +
                                "`shutterDisplay` TEXT NOT NULL, " +
                                "`lensLabel` TEXT NOT NULL, " +
                                "`lutName` TEXT NOT NULL, " +
                                "`audioSource` TEXT NOT NULL, " +
                                "`isFavorite` INTEGER NOT NULL, " +
                                "`fileSizeBytes` INTEGER NOT NULL, " +
                                "`capturedAt` INTEGER NOT NULL)"
                        )
                        db.execSQL(
                            "INSERT INTO `media_takes` (" +
                                "`id`, `projectId`, `mediaStoreUri`, `rawDngUri`, `fileName`, " +
                                "`mediaType`, `mimeType`, `durationMs`, `resolution`, `fps`, " +
                                "`hdrProfile`, `iso`, `shutterDisplay`, `lensLabel`, `lutName`, " +
                                "`audioSource`, `isFavorite`, `fileSizeBytes`, `capturedAt`) VALUES " +
                                "(7, 3, 'content://media/video/7', NULL, 'REEL_20260101.mp4', " +
                                "'VIDEO', 'video/mp4', 4200, '4K UHD 60', 60, " +
                                "'HLG', 400, '1/120', '1.0×', 'Rec.709 Natural', " +
                                "'Internal Mic', 1, 1048576, 1767225600000)"
                        )
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
        )
    }

    @Test
    fun `migration 1 to 2 adds all six columns and preserves existing row values`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "phase0_migration_test.db"
        context.deleteDatabase(dbName)

        val v1Helper = createV1Database(context, dbName)
        v1Helper.writableDatabase.close()
        v1Helper.close()

        val v2Helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(2) {
                    override fun onCreate(db: SupportSQLiteDatabase) = Unit
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                        if (oldVersion == 1 && newVersion == 2) {
                            StudioDatabase.MIGRATION_1_2.migrate(db)
                        }
                    }
                })
                .build()
        )

        val db = v2Helper.writableDatabase

        val columns = mutableMapOf<String, Pair<String, Int>>()
        db.query("PRAGMA table_info(`media_takes`)").use { cursor ->
            while (cursor.moveToNext()) {
                val name = cursor.getString(cursor.getColumnIndexOrThrow("name"))
                val type = cursor.getString(cursor.getColumnIndexOrThrow("type"))
                val notNull = cursor.getInt(cursor.getColumnIndexOrThrow("notnull"))
                columns[name] = type to notNull
            }
        }

        val expectedColumns = mapOf(
            "status" to ("TEXT" to 1),
            "errorCode" to ("TEXT" to 0),
            "errorMessage" to ("TEXT" to 0),
            "requestedResolution" to ("TEXT" to 1),
            "requestedFps" to ("INTEGER" to 1),
            "requestedHdr" to ("TEXT" to 1)
        )
        expectedColumns.forEach { (name, expected) ->
            assertEquals("Column $name metadata mismatch", expected, columns[name])
        }

        db.query(
            "SELECT `fileName`, `resolution`, `status`, `errorCode`, `errorMessage`, " +
                "`requestedResolution`, `requestedFps`, `requestedHdr` FROM `media_takes` WHERE `id` = 7"
        ).use { cursor ->
            assertTrue("Expected migrated row to exist", cursor.moveToFirst())
            assertEquals("REEL_20260101.mp4", cursor.getString(0))
            assertEquals("4K UHD 60", cursor.getString(1))
            assertEquals("OK", cursor.getString(2))
            assertTrue(cursor.isNull(3))
            assertTrue(cursor.isNull(4))
            assertEquals("", cursor.getString(5))
            assertEquals(0, cursor.getInt(6))
            assertEquals("", cursor.getString(7))
        }

        v2Helper.close()
        context.deleteDatabase(dbName)
    }

    @Test
    fun `failed take preserves error and requested settings with defaults`() {
        val failed = MediaTakeEntity(
            projectId = 1L,
            mediaStoreUri = "",
            fileName = "FAILED_1767225600000",
            mediaType = "VIDEO",
            mimeType = "video/mp4",
            resolution = "4K UHD 60",
            fps = 60,
            hdrProfile = "HLG",
            status = "FAILED",
            errorMessage = "Recording stopped with error (ERROR_SOURCE_INACTIVE).",
            requestedResolution = "4K UHD 60",
            requestedFps = 60,
            requestedHdr = "HLG"
        )

        assertEquals("FAILED", failed.status)
        assertEquals("Recording stopped with error (ERROR_SOURCE_INACTIVE).", failed.errorMessage)
        assertNull(failed.errorCode)
        assertEquals("4K UHD 60", failed.requestedResolution)
        assertEquals(60, failed.requestedFps)
        assertEquals("HLG", failed.requestedHdr)

        assertEquals(0L, failed.durationMs)
        assertEquals(0L, failed.fileSizeBytes)
        assertEquals(0, failed.iso)
        assertEquals("AUTO", failed.shutterDisplay)
        assertEquals("1.0×", failed.lensLabel)
        assertEquals("Natural", failed.lutName)
        assertEquals("Internal Mic", failed.audioSource)
        assertEquals(false, failed.isFavorite)
        assertTrue(failed.capturedAt > 0L)

        val ok = MediaTakeEntity(
            projectId = 1L,
            mediaStoreUri = "content://media/photo/1",
            fileName = "CINEREEL_20260101.jpg",
            mediaType = "PHOTO",
            mimeType = "image/jpeg",
            resolution = "Hi-Res Photo"
        )
        assertEquals("OK", ok.status)
        assertNull(ok.errorCode)
        assertNull(ok.errorMessage)
        assertEquals("", ok.requestedResolution)
        assertEquals(0, ok.requestedFps)
        assertEquals("", ok.requestedHdr)
    }
}
