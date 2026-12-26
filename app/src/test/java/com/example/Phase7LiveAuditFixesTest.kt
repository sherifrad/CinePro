package com.example

import com.example.data.model.HdrProfile
import com.example.data.model.ManualCameraSettings
import com.example.data.model.ReelPresets
import com.example.engine.CameraEngine
import com.example.engine.CapturedMediaResult
import com.example.ui.camera.effectiveHdrBadge
import com.example.ui.camera.hdrUnavailableReason
import com.example.viewmodel.CameraUiState
import com.example.viewmodel.CameraViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase7LiveAuditFixesTest {

    private fun capturedResult(mediaType: String): CapturedMediaResult = CapturedMediaResult(
        mediaUri = "content://media/external/${mediaType.lowercase()}/1",
        rawDngUri = if (mediaType == "RAW_PHOTO") "content://media/external/raw/1" else null,
        fileName = when (mediaType) {
            "VIDEO" -> "REEL_20260101_120000.mp4"
            "RAW_PHOTO" -> "CINEREEL_20260101_120000.jpg"
            else -> "CINEREEL_20260101_120000.jpg"
        },
        mediaType = mediaType,
        mimeType = when (mediaType) {
            "VIDEO" -> "video/mp4"
            "RAW_PHOTO" -> "image/x-adobe-dng"
            else -> "image/jpeg"
        },
        resolution = if (mediaType == "VIDEO") "4K UHD" else "Hi-Res Photo",
        fps = if (mediaType == "VIDEO") 60 else 0
    )

    private fun mappedEntity(mediaType: String) = CameraViewModel.mapCapturedResultToTakeEntity(
        result = capturedResult(mediaType),
        projectId = 1L,
        requestedResolution = "4K UHD",
        requestedFps = 60,
        requestedHdr = "HLG 10",
        iso = 200,
        shutterDisplay = "1/120s",
        lensLabel = "1.0x",
        lutName = "Rec.709 Natural",
        audioSource = if (mediaType == "VIDEO") "Internal Mic" else "None"
    )

    private fun failedEntity(mediaType: String) = CameraViewModel.buildFailedTakeEntity(
        projectId = 1L,
        mediaType = mediaType,
        mimeType = if (mediaType == "VIDEO") "video/mp4" else "image/jpeg",
        requestedResolution = "4K UHD",
        requestedFps = 60,
        requestedHdr = "HLG 10",
        iso = 200,
        shutterDisplay = "1/120s",
        lensLabel = "1.0x",
        lutName = "Rec.709 Natural",
        errorMessage = "failure",
        timestampMs = 1234L
    )

    @Test
    fun `CameraUiState default hdrProfile and safeZone match default activePreset`() {
        val state = CameraUiState()
        val defaultPreset = ReelPresets.all.first()
        assertEquals(defaultPreset.id, state.activePreset.id)
        assertEquals(defaultPreset.hdrProfile, state.hdrProfile)
        assertEquals(defaultPreset.safeZone, state.safeZone)
    }

    @Test
    fun `shouldAttachVideoAnalyzer follows peaking zebra and expanded histogram`() {
        assertFalse(CameraEngine.shouldAttachVideoAnalyzer(ManualCameraSettings(), proHudExpanded = false))
        assertTrue(
            CameraEngine.shouldAttachVideoAnalyzer(
                ManualCameraSettings(histogramEnabled = true),
                proHudExpanded = true
            )
        )
        assertFalse(
            CameraEngine.shouldAttachVideoAnalyzer(
                ManualCameraSettings(histogramEnabled = false),
                proHudExpanded = true
            )
        )
        assertTrue(
            CameraEngine.shouldAttachVideoAnalyzer(
                ManualCameraSettings(focusPeakingEnabled = true),
                proHudExpanded = false
            )
        )
        assertTrue(
            CameraEngine.shouldAttachVideoAnalyzer(
                ManualCameraSettings(zebraEnabled = true),
                proHudExpanded = false
            )
        )
    }

    @Test
    fun `mapCapturedResultToTakeEntity preserves requested metadata for video and clears it for photos`() {
        val video = mappedEntity("VIDEO")
        assertEquals("4K UHD", video.requestedResolution)
        assertEquals(60, video.requestedFps)
        assertEquals("HLG 10", video.requestedHdr)

        val photo = mappedEntity("PHOTO")
        assertEquals("", photo.requestedResolution)
        assertEquals(0, photo.requestedFps)
        assertEquals("", photo.requestedHdr)

        val rawPhoto = mappedEntity("RAW_PHOTO")
        assertEquals("", rawPhoto.requestedResolution)
        assertEquals(0, rawPhoto.requestedFps)
        assertEquals("", rawPhoto.requestedHdr)
    }

    @Test
    fun `buildFailedTakeEntity preserves requested metadata for video and clears it for photos`() {
        val video = failedEntity("VIDEO")
        assertEquals("4K UHD", video.requestedResolution)
        assertEquals(60, video.requestedFps)
        assertEquals("HLG 10", video.requestedHdr)

        val photo = failedEntity("PHOTO")
        assertEquals("", photo.requestedResolution)
        assertEquals(0, photo.requestedFps)
        assertEquals("", photo.requestedHdr)

        val rawPhoto = failedEntity("RAW_PHOTO")
        assertEquals("", rawPhoto.requestedResolution)
        assertEquals(0, rawPhoto.requestedFps)
        assertEquals("", rawPhoto.requestedHdr)
    }

    @Test
    fun `hdrUnavailableReason reports unavailable only for 10-bit when device lacks 10-bit HDR`() {
        assertEquals(
            "10-bit HDR unavailable on this device (records SDR)",
            hdrUnavailableReason(is10Bit = true, supports10BitHdr = false)
        )
        assertNull(hdrUnavailableReason(is10Bit = true, supports10BitHdr = true))
        assertNull(hdrUnavailableReason(is10Bit = false, supports10BitHdr = false))
        assertNull(hdrUnavailableReason(is10Bit = false, supports10BitHdr = true))
    }

    @Test
    fun `effectiveHdrBadge shows SDR fallback when 10-bit HDR is unsupported`() {
        assertEquals("HDR10 → SDR", effectiveHdrBadge(HdrProfile.HDR10_CINEMA, supports10BitHdr = false))
        assertEquals("HLG 10 → SDR", effectiveHdrBadge(HdrProfile.HLG_10BIT, supports10BitHdr = false))
        assertEquals("HDR10", effectiveHdrBadge(HdrProfile.HDR10_CINEMA, supports10BitHdr = true))
        assertEquals("SDR", effectiveHdrBadge(HdrProfile.SDR_REC709, supports10BitHdr = false))
    }
}
