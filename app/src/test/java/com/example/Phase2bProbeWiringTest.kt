package com.example

import android.media.MediaFormat
import com.example.data.local.MediaTakeEntity
import com.example.engine.MediaProbeResult
import com.example.viewmodel.CameraViewModel
import org.junit.Assert.assertEquals
import org.junit.Test

class Phase2bProbeWiringTest {

  private fun baseTake(mediaType: String = "VIDEO"): MediaTakeEntity = MediaTakeEntity(
    projectId = 7L,
    mediaStoreUri = "content://media/external/video/media/1",
    fileName = "take.mp4",
    mediaType = mediaType,
    mimeType = if (mediaType == "VIDEO") "video/mp4" else "image/jpeg",
    resolution = "4K",
    fps = 60,
    hdrProfile = "HLG 10",
    audioSource = "Internal Mic",
    fileSizeBytes = 0L,
    requestedResolution = "4K",
    requestedFps = 60,
    requestedHdr = "HLG 10"
  )

  @Test
  fun `unmeasured probe marks fields unverified and preserves requested metadata`() {
    val result = CameraViewModel.applyProbeToTakeEntity(
      base = baseTake(),
      probe = MediaProbeResult(measured = false, byteSize = 0L)
    )

    assertEquals("Unverified", result.resolution)
    assertEquals("Unverified", result.hdrProfile)
    assertEquals("Unverified", result.audioSource)
    assertEquals(0, result.fps)
    assertEquals("HLG 10", result.requestedHdr)
    assertEquals("4K", result.requestedResolution)
    assertEquals(60, result.requestedFps)
    assertEquals(0L, result.fileSizeBytes)
  }

  @Test
  fun `measured probe with missing colour transfer reports unknown hdr and unknown audio`() {
    val result = CameraViewModel.applyProbeToTakeEntity(
      base = baseTake(),
      probe = MediaProbeResult(
        width = 1920,
        height = 1080,
        frameRate = 0f,
        colourTransfer = -1,
        audioChannelCount = 0,
        audioSampleRate = 0,
        byteSize = 4096L,
        measured = true
      )
    )

    assertEquals("1920x1080", result.resolution)
    assertEquals("Unknown", result.hdrProfile)
    assertEquals("Unknown", result.audioSource)
    assertEquals(0, result.fps)
    assertEquals(4096L, result.fileSizeBytes)
    assertEquals("HLG 10", result.requestedHdr)
  }

  @Test
  fun `measured probe with hlg transfer maps hdr fps audio and byte size`() {
    val result = CameraViewModel.applyProbeToTakeEntity(
      base = baseTake(),
      probe = MediaProbeResult(
        width = 3840,
        height = 2160,
        frameRate = 29.97f,
        colourTransfer = MediaFormat.COLOR_TRANSFER_HLG,
        audioChannelCount = 2,
        audioSampleRate = 48000,
        byteSize = 123456789L,
        measured = true
      )
    )

    assertEquals("3840x2160", result.resolution)
    assertEquals("HLG 10", result.hdrProfile)
    assertEquals(30, result.fps)
    assertEquals("2ch 48000Hz", result.audioSource)
    assertEquals(123456789L, result.fileSizeBytes)
    assertEquals("4K", result.requestedResolution)
    assertEquals(60, result.requestedFps)
    assertEquals("HLG 10", result.requestedHdr)
  }
}
