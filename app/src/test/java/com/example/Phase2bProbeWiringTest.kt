package com.example

import android.media.MediaFormat
import com.example.data.local.MediaTakeEntity
import com.example.engine.MediaProbe
import com.example.engine.MediaProbeResult
import com.example.ui.studio.resolutionLabelMatchesMeasured
import com.example.viewmodel.CameraViewModel
import org.junit.Assert.assertFalse
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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

  @Test
  fun `persistAndProbeTake runs record then onPersisted then probe then updateProbe`() = runBlocking {
    val events = mutableListOf<String>()
    var initiallyRecorded: MediaTakeEntity? = null
    var updated: MediaTakeEntity? = null
    val takeId = CameraViewModel.persistAndProbeTake(
      baseEntity = baseTake(),
      shouldProbe = true,
      record = {
        events += "record"
        initiallyRecorded = it
        42L
      },
      onPersisted = { events += "onPersisted" },
      probe = {
        events += "probe"
        MediaProbeResult(
          width = 3840,
          height = 2160,
          frameRate = 60f,
          colourTransfer = MediaFormat.COLOR_TRANSFER_HLG,
          audioChannelCount = 2,
          audioSampleRate = 48000,
          audioTrackPresent = true,
          byteSize = 2048L,
          measured = true
        )
      },
      updateProbe = {
        events += "updateProbe"
        updated = it
      }
    )

    assertEquals(42L, takeId)
    assertEquals(listOf("record", "onPersisted", "probe", "updateProbe"), events)
    val initial = requireNotNull(initiallyRecorded)
    assertEquals("Unverified", initial.resolution)
    assertEquals(0, initial.fps)
    assertEquals("Unverified", initial.hdrProfile)
    assertEquals("Unverified", initial.audioSource)
    assertEquals("4K", initial.requestedResolution)
    assertEquals(60, initial.requestedFps)
    assertEquals("HLG 10", initial.requestedHdr)
    val saved = requireNotNull(updated)
    assertEquals(42L, saved.id)
    assertEquals("3840x2160", saved.resolution)
    assertEquals(60, saved.fps)
    assertEquals("HLG 10", saved.hdrProfile)
    assertEquals("2ch 48000Hz", saved.audioSource)
    assertEquals(2048L, saved.fileSizeBytes)
  }

  @Test
  fun `persistAndProbeTake still persists and marks unverified when probe throws`() = runBlocking {
    val events = mutableListOf<String>()
    var updated: MediaTakeEntity? = null
    val takeId = CameraViewModel.persistAndProbeTake(
      baseEntity = baseTake(),
      shouldProbe = true,
      record = {
        events += "record"
        99L
      },
      onPersisted = { events += "onPersisted" },
      probe = {
        events += "probe"
        throw IllegalStateException("probe boom")
      },
      updateProbe = {
        events += "updateProbe"
        updated = it
      }
    )

    assertEquals(99L, takeId)
    assertTrue(events.contains("record"))
    assertTrue(events.contains("onPersisted"))
    assertEquals(listOf("record", "onPersisted", "probe", "updateProbe"), events)
    val saved = requireNotNull(updated)
    assertEquals(99L, saved.id)
    assertEquals("Unverified", saved.resolution)
    assertEquals(0, saved.fps)
    assertEquals("Unverified", saved.hdrProfile)
    assertEquals("Unverified", saved.audioSource)
  }

  @Test
  fun `silent video probe maps audio source to none`() {
    val result = CameraViewModel.applyProbeToTakeEntity(
      base = baseTake(),
      probe = MediaProbeResult(
        width = 1920,
        height = 1080,
        frameRate = 30f,
        colourTransfer = MediaFormat.COLOR_TRANSFER_SDR_VIDEO,
        audioTrackPresent = false,
        byteSize = 1000L,
        measured = true
      )
    )

    assertEquals("None", result.audioSource)
  }

  @Test
  fun `unrecognised positive colour transfer maps to unknown hdr`() {
    assertEquals("Unknown", MediaProbe.hdrLabelFor(99))
    val result = CameraViewModel.applyProbeToTakeEntity(
      base = baseTake(),
      probe = MediaProbeResult(
        width = 1920,
        height = 1080,
        colourTransfer = 99,
        measured = true
      )
    )

    assertEquals("Unknown", result.hdrProfile)
  }

  @Test
  fun `persistAndProbeTake records unverified even when shouldProbe is false`() = runBlocking {
    var initiallyRecorded: MediaTakeEntity? = null
    var probeCalled = false
    var updateCalled = false
    val takeId = CameraViewModel.persistAndProbeTake(
      baseEntity = baseTake(),
      shouldProbe = false,
      record = {
        initiallyRecorded = it
        77L
      },
      onPersisted = {},
      probe = {
        probeCalled = true
        MediaProbeResult(measured = true)
      },
      updateProbe = { updateCalled = true }
    )

    assertEquals(77L, takeId)
    val initial = requireNotNull(initiallyRecorded)
    assertEquals("Unverified", initial.resolution)
    assertEquals(0, initial.fps)
    assertEquals("Unverified", initial.hdrProfile)
    assertEquals("Unverified", initial.audioSource)
    assertEquals("4K", initial.requestedResolution)
    assertEquals(60, initial.requestedFps)
    assertEquals("HLG 10", initial.requestedHdr)
    assertFalse(probeCalled)
    assertFalse(updateCalled)
  }

  @Test
  fun `buildFailedTakeEntity writes unverified measured columns for video and photo`() {
    val videoFail = CameraViewModel.buildFailedTakeEntity(
      projectId = 7L,
      mediaType = "VIDEO",
      mimeType = "video/mp4",
      requestedResolution = "4K UHD",
      requestedFps = 60,
      requestedHdr = "HLG 10",
      iso = 200,
      shutterDisplay = "1/120s",
      lensLabel = "1.0x",
      lutName = "Rec.709 Natural",
      errorMessage = "encoder init failed",
      timestampMs = 1234L
    )
    assertEquals("FAILED", videoFail.status)
    assertEquals("", videoFail.mediaStoreUri)
    assertEquals("Unverified", videoFail.resolution)
    assertEquals(0, videoFail.fps)
    assertEquals("Unverified", videoFail.hdrProfile)
    assertEquals("Unverified", videoFail.audioSource)
    assertEquals("4K UHD", videoFail.requestedResolution)
    assertEquals(60, videoFail.requestedFps)
    assertEquals("HLG 10", videoFail.requestedHdr)
    assertEquals("encoder init failed", videoFail.errorMessage)

    val photoFail = CameraViewModel.buildFailedTakeEntity(
      projectId = 7L,
      mediaType = "PHOTO",
      mimeType = "image/jpeg",
      requestedResolution = "1080p FHD",
      requestedFps = 30,
      requestedHdr = "SDR",
      iso = 100,
      shutterDisplay = "1/250s",
      lensLabel = "1.0x",
      lutName = "Rec.709 Natural",
      errorMessage = "capture aborted",
      timestampMs = 5678L
    )
    assertEquals("FAILED", photoFail.status)
    assertEquals("", photoFail.mediaStoreUri)
    assertEquals("Unverified", photoFail.resolution)
    assertEquals(0, photoFail.fps)
    assertEquals("Unverified", photoFail.hdrProfile)
    assertEquals("None", photoFail.audioSource)
    assertEquals("1080p FHD", photoFail.requestedResolution)
    assertEquals(30, photoFail.requestedFps)
    assertEquals("SDR", photoFail.requestedHdr)
    assertEquals("capture aborted", photoFail.errorMessage)
  }

  @Test
  fun `resolutionLabelMatchesMeasured compares preset labels against pixel sizes`() {
    assertTrue(resolutionLabelMatchesMeasured("1080p FHD", "1080x1920"))
    assertTrue(resolutionLabelMatchesMeasured("1080p FHD", "1920x1080"))
    assertTrue(resolutionLabelMatchesMeasured("4K UHD", "3840x2160"))
    assertTrue(resolutionLabelMatchesMeasured("4K UHD", "2160x3840"))
    assertFalse(resolutionLabelMatchesMeasured("4K UHD", "1920x1080"))
    assertFalse(resolutionLabelMatchesMeasured("1080p FHD", "1280x720"))
  }
}
