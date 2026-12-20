package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.StudioPreferences
import com.example.data.local.StudioSettings
import com.example.data.model.CaptureMode
import com.example.engine.CameraEngine
import com.example.engine.LutColorEngine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Sprint2Honor400Test {

    private val identityMatrix = floatArrayOf(
        1f, 0f, 0f, 0f, 0f,
        0f, 1f, 0f, 0f, 0f,
        0f, 0f, 1f, 0f, 0f,
        0f, 0f, 0f, 1f, 0f
    )

    private val sampleMatrixValues = floatArrayOf(
        1.2f, 0.1f, -0.05f, 0f, 10f,
        -0.05f, 1.1f, 0.05f, 0f, -4f,
        0.0f, -0.1f, 1.3f, 0f, 6f,
        0f, 0f, 0f, 1f, 0f
    )

    private val sampleMatrixCsv = sampleMatrixValues.joinToString(",")

    @Test
    fun `ORACLE-S2-01 StudioSettings defaults highResPhotoEnabled to false`() {
        val settings = StudioSettings()
        assertFalse(settings.highResPhotoEnabled)
    }

    @Test
    fun `ORACLE-S2-02 StudioPreferences persists setHighResPhoto true`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val preferences = StudioPreferences(context)

        preferences.setHighResPhoto(true)
        assertTrue(preferences.settingsFlow.first().highResPhotoEnabled)
    }

    @Test
    fun `ORACLE-S2-03 parseColorMatrix returns identity matrix at zero intensity`() {
        val result = LutColorEngine.parseColorMatrix(sampleMatrixCsv, 0f)
        assertEquals(20, result.size)
        assertArrayEquals(identityMatrix, result, 0.0001f)
    }

    @Test
    fun `ORACLE-S2-04 parseColorMatrix matches target at full intensity and interpolates halfway`() {
        val full = LutColorEngine.parseColorMatrix(sampleMatrixCsv, 1f)
        assertArrayEquals(sampleMatrixValues, full, 0.0001f)

        val half = LutColorEngine.parseColorMatrix(sampleMatrixCsv, 0.5f)
        val expectedHalf = FloatArray(20) { i ->
            identityMatrix[i] + (sampleMatrixValues[i] - identityMatrix[i]) * 0.5f
        }
        assertArrayEquals(expectedHalf, half, 0.0001f)
    }

    @Test
    fun `ORACLE-S2-05 shouldMaximizePhotoQuality handles modes and highResEnabled`() {
        assertTrue(CameraEngine.shouldMaximizePhotoQuality(CaptureMode.PHOTO, highResEnabled = true))
        assertFalse(CameraEngine.shouldMaximizePhotoQuality(CaptureMode.PHOTO, highResEnabled = false))
        assertTrue(CameraEngine.shouldMaximizePhotoQuality(CaptureMode.NIGHT, highResEnabled = false))
        assertTrue(CameraEngine.shouldMaximizePhotoQuality(CaptureMode.NIGHT, highResEnabled = true))
        assertTrue(CameraEngine.shouldMaximizePhotoQuality(CaptureMode.PORTRAIT, highResEnabled = false))
        assertTrue(CameraEngine.shouldMaximizePhotoQuality(CaptureMode.PORTRAIT, highResEnabled = true))
    }
}
