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
    assertEquals("Unknown", MediaProbe.hdrLabelFor(-1))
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
  fun `resolveFrameRate prefers frame count over capture rate`() {
    assertEquals(30f, MediaProbe.resolveFrameRate(300L, 10_000L, 24f), 0.01f)
    assertEquals(29.97f, MediaProbe.resolveFrameRate(2997L, 100_000L, 25f), 0.01f)
  }

  @Test
  fun `resolveFrameRate falls back to capture rate when frame count or duration is missing`() {
    assertEquals(24f, MediaProbe.resolveFrameRate(0L, 10_000L, 24f), 0.01f)
    assertEquals(24f, MediaProbe.resolveFrameRate(300L, 0L, 24f), 0.01f)
    assertEquals(0f, MediaProbe.resolveFrameRate(0L, 0L, 0f), 0.01f)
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
      assertEquals("image/jpeg", result.codecMime)
      assertTrue(result.measured)
      assertTrue(result.errorMessage.isNullOrBlank())
      assertTrue(result.byteSize > 0L)
    } finally {
      file.delete()
    }
  }

  @Test
  fun `probeVideo reports failure for non-existent file uri`() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val missing = File(context.cacheDir, "does_not_exist.mp4")
    if (missing.exists()) missing.delete()

    val result = MediaProbe(context).probeVideo(Uri.fromFile(missing))

    assertEquals(false, result.measured)
    assertTrue(!result.errorMessage.isNullOrBlank())
    assertEquals(0, result.width)
    assertEquals(0, result.height)
    assertEquals(0L, result.byteSize)
  }
}
