package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.media.ExifInterface
import android.media.MediaFormat
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.example.engine.MediaProbe
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Phase2MediaProbeTest {

  @Test
  fun `hdrLabelFor maps transfer characteristics`() {
    assertEquals("SDR", MediaProbe.hdrLabelFor(-1))
    assertEquals("SDR", MediaProbe.hdrLabelFor(MediaFormat.COLOR_TRANSFER_SDR_VIDEO))
    assertEquals("HLG 10", MediaProbe.hdrLabelFor(MediaFormat.COLOR_TRANSFER_HLG))
    assertEquals("HDR10", MediaProbe.hdrLabelFor(MediaFormat.COLOR_TRANSFER_ST2084))
  }

  @Test
  fun `formatAudioSummary formats channels and sample rate`() {
    assertEquals("2ch 48000Hz", MediaProbe.formatAudioSummary(2, 48000))
    assertEquals("1ch 44100Hz", MediaProbe.formatAudioSummary(1, 44100))
    assertEquals("Unknown", MediaProbe.formatAudioSummary(0, 0))
  }

  @Test
  fun `displayDimensions swaps for 90 degree rotation`() {
    assertEquals(1080 to 1920, MediaProbe.displayDimensions(1920, 1080, 90))
    assertEquals(1920 to 1080, MediaProbe.displayDimensions(1920, 1080, 0))
  }

  @Test
  fun `probePhoto reads rotated jpeg dimensions and size`() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val file = File.createTempFile("phase2_probe_", ".jpg", context.cacheDir)
    try {
      val width = 64
      val height = 32
      val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
      bitmap.eraseColor(Color.RED)
      FileOutputStream(file).use { out ->
        bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)
      }
      bitmap.recycle()

      val exif = ExifInterface(file.absolutePath)
      exif.setAttribute(
        ExifInterface.TAG_ORIENTATION,
        ExifInterface.ORIENTATION_ROTATE_90.toString(),
      )
      exif.saveAttributes()

      val result = MediaProbe(context).probePhoto(Uri.fromFile(file))

      assertEquals(height to width, result.width to result.height)
      assertEquals(90, result.rotationDegrees)
      assertTrue(result.byteSize > 0L)
    } finally {
      file.delete()
    }
  }
}
