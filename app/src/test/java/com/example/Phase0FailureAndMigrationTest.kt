package com.example

import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.engine.CapturedMediaResult
import com.example.data.local.StudioDatabase
import com.example.viewmodel.CameraViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
    fun `failed captured result maps error fields and salvaged media uri`() {
        val result = CapturedMediaResult(
            mediaUri = "content://media/video/42",
            fileName = "REEL_20260101_120000.mp4",
            mediaType = "VIDEO",
            mimeType = "video/mp4",
            durationMs = 850L,
            resolution = "4K UHD 60",
            fps = 60,
            status = "FAILED",
            errorCode = "1",
            errorMessage = "Audio error"
        )

        val failed = CameraViewModel.mapCapturedResultToTakeEntity(
            result = result,
            projectId = 3L,
            requestedResolution = "4K UHD 60",
            requestedFps = 60,
            requestedHdr = "HLG",
            iso = 400,
            shutterDisplay = "1/120",
            lensLabel = "1.0×",
            lutName = "Rec.709 Natural",
            audioSource = "Internal Mic"
        )

        assertEquals("FAILED", failed.status)
        assertEquals("1", failed.errorCode)
        assertEquals("Audio error", failed.errorMessage)
        assertEquals("content://media/video/42", failed.mediaStoreUri)
        assertEquals(3L, failed.projectId)
        assertEquals("REEL_20260101_120000.mp4", failed.fileName)
        assertEquals("VIDEO", failed.mediaType)
        assertEquals("video/mp4", failed.mimeType)
        assertEquals(850L, failed.durationMs)
        assertEquals("4K UHD 60", failed.resolution)
        assertEquals(60, failed.fps)
        assertEquals("HLG", failed.hdrProfile)
        assertEquals(400, failed.iso)
        assertEquals("1/120", failed.shutterDisplay)
        assertEquals("1.0×", failed.lensLabel)
        assertEquals("Rec.709 Natural", failed.lutName)
        assertEquals("Internal Mic", failed.audioSource)
        assertEquals("4K UHD 60", failed.requestedResolution)
        assertEquals(60, failed.requestedFps)
        assertEquals("HLG", failed.requestedHdr)
    }

    @Test
    fun `successful captured result maps to OK take entity`() {
        val result = CapturedMediaResult(
            mediaUri = "content://media/video/43",
            fileName = "REEL_20260101_120500.mp4",
            mediaType = "VIDEO",
            mimeType = "video/mp4",
            durationMs = 4200L,
            resolution = "4K UHD 60",
            fps = 60,
            status = "OK"
        )

        val ok = CameraViewModel.mapCapturedResultToTakeEntity(
            result = result,
            projectId = 3L,
            requestedResolution = "4K UHD 60",
            requestedFps = 60,
            requestedHdr = "HLG",
            iso = 0,
            shutterDisplay = "AUTO",
            lensLabel = "1.0×",
            lutName = "Rec.709 Natural",
            audioSource = "Internal Mic"
        )

        assertEquals("OK", ok.status)
        assertNull(ok.errorCode)
        assertNull(ok.errorMessage)
        assertEquals("content://media/video/43", ok.mediaStoreUri)
        assertEquals("REEL_20260101_120500.mp4", ok.fileName)
        assertEquals("4K UHD 60", ok.requestedResolution)
        assertEquals(60, ok.requestedFps)
        assertEquals("HLG", ok.requestedHdr)
    }

    @Test
    fun `precondition errors are separated from failed captures`() {
        assertTrue(CameraViewModel.isPreconditionError("Camera is still initializing."))
        assertTrue(CameraViewModel.isPreconditionError("Switch to VIDEO or SLOW-MO mode to record."))
        assertFalse(CameraViewModel.isPreconditionError("Recording stopped with error (4)."))
    }
}
