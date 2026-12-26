package com.example

import android.util.Range
import android.util.Size
import androidx.camera.core.AspectRatio
import androidx.camera.video.Quality
import com.example.data.model.HdrProfile
import com.example.data.model.ReelPresets
import com.example.data.model.SafeZoneType
import com.example.data.model.VideoAspect
import com.example.data.model.VideoCapabilitySnapshot
import com.example.data.model.VideoResolution
import com.example.engine.CameraCapabilityReader
import com.example.engine.CameraEngine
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
class Phase3ReelPresetContractTest {

    @Test
    fun `default preset is social 1080p30 with honest typed contract`() {
        val preset = ReelPresets.all.first()
        assertEquals("social_1080p30", preset.id)
        assertEquals("Social Crisp 1080p30", preset.title)
        assertEquals("SOCIAL 30", preset.badge)
        assertEquals(VideoAspect.PORTRAIT_9_16, preset.aspect)
        assertEquals("9:16 held portrait", preset.aspectLabel)
        assertEquals(9f / 16f, preset.aspectRatio, 0.0001f)
        assertEquals(30, preset.targetFps)
        assertEquals(VideoResolution.FHD, preset.resolution)
        assertEquals("1080p FHD", preset.resolutionLabel)
        assertEquals(10_000_000, preset.bitrateBitsPerSecond)
        assertEquals(HdrProfile.SDR_REC709, preset.hdrProfile)
        assertEquals(SafeZoneType.REELS_TIKTOK, preset.safeZone)
        assertEquals("1/60s", preset.shutterAngleRule)
    }

    @Test
    fun `all presets keep typed metadata consistent and do not claim camera Log`() {
        assertTrue(ReelPresets.all.isNotEmpty())
        for (preset in ReelPresets.all) {
            assertTrue("${preset.id} bitrate must be positive", preset.bitrateBitsPerSecond > 0)
            assertEquals(preset.resolution.label, preset.resolutionLabel)
            assertEquals(preset.aspect.label, preset.aspectLabel)
            assertEquals(preset.aspect.ratio, preset.aspectRatio, 0.0001f)

            val displayMetadata = listOf(
                preset.title,
                preset.badge,
                preset.hdrProfile.label,
                preset.hdrProfile.shortBadge,
                preset.hdrProfile.description
            )
            assertFalse(
                "${preset.id} must not claim LOG: $displayMetadata",
                displayMetadata.any { it.contains("LOG") || it.contains("CineLog") }
            )
        }
        val cinema = ReelPresets.all.firstOrNull { it.id == "cinema_log_24" }
        assertTrue("cinema_log_24 preset must remain present", cinema != null)
        assertEquals(VideoAspect.LANDSCAPE_16_9, cinema!!.aspect)
        assertEquals("16:9", cinema.aspectLabel)
        assertEquals(16f / 9f, cinema.aspectRatio, 0.0001f)
        assertEquals("Cinema 24fps Flat HLG", cinema.title)
        assertEquals("HLG Soft", HdrProfile.CINE_LOG_FLAT.label)
        assertEquals("HLG SOFT", HdrProfile.CINE_LOG_FLAT.shortBadge)
    }

    @Test
    fun `selectDynamicRange returns SDR for SDR request`() {
        val snapshot = tenBitSnapshot(hlg = true, hdr10 = true)
        assertEquals(
            androidx.camera.core.DynamicRange.SDR,
            CameraEngine.selectDynamicRange(snapshot, HdrProfile.SDR_REC709)
        )
    }

    @Test
    fun `selectDynamicRange falls back to SDR when ten bit is unsupported`() {
        val snapshot = VideoCapabilitySnapshot(
            supportsHlg10Bit = true,
            supportsHdr10Bit = true,
            supportsTenBit = false
        )
        assertEquals(
            androidx.camera.core.DynamicRange.SDR,
            CameraEngine.selectDynamicRange(snapshot, HdrProfile.HLG_10BIT)
        )
        assertEquals(
            androidx.camera.core.DynamicRange.SDR,
            CameraEngine.selectDynamicRange(snapshot, HdrProfile.CINE_LOG_FLAT)
        )
        assertEquals(
            androidx.camera.core.DynamicRange.SDR,
            CameraEngine.selectDynamicRange(snapshot, HdrProfile.HDR10_CINEMA)
        )
    }

    @Test
    fun `selectDynamicRange prefers HLG for HLG and flat HLG profiles`() {
        val snapshot = tenBitSnapshot(hlg = true, hdr10 = true)
        assertEquals(
            androidx.camera.core.DynamicRange.HLG_10_BIT,
            CameraEngine.selectDynamicRange(snapshot, HdrProfile.HLG_10BIT)
        )
        assertEquals(
            androidx.camera.core.DynamicRange.HLG_10_BIT,
            CameraEngine.selectDynamicRange(snapshot, HdrProfile.CINE_LOG_FLAT)
        )
    }

    @Test
    fun `selectDynamicRange prefers HDR10 for HDR10 profile`() {
        val snapshot = tenBitSnapshot(hlg = true, hdr10 = true)
        assertEquals(
            androidx.camera.core.DynamicRange.HDR10_10_BIT,
            CameraEngine.selectDynamicRange(snapshot, HdrProfile.HDR10_CINEMA)
        )
    }

    @Test
    fun `selectDynamicRange falls back to whichever ten bit format is available`() {
        val hdr10Only = tenBitSnapshot(hlg = false, hdr10 = true)
        assertEquals(
            androidx.camera.core.DynamicRange.HDR10_10_BIT,
            CameraEngine.selectDynamicRange(hdr10Only, HdrProfile.HLG_10BIT)
        )
        assertEquals(
            androidx.camera.core.DynamicRange.HDR10_10_BIT,
            CameraEngine.selectDynamicRange(hdr10Only, HdrProfile.CINE_LOG_FLAT)
        )

        val hlgOnly = tenBitSnapshot(hlg = true, hdr10 = false)
        assertEquals(
            androidx.camera.core.DynamicRange.HLG_10_BIT,
            CameraEngine.selectDynamicRange(hlgOnly, HdrProfile.HDR10_CINEMA)
        )
    }

    @Test
    fun `selectBestFpsRange prefers exact match`() {
        val available = listOf(Range(30, 30), Range(60, 60))
        assertEquals(
            Range(30, 30),
            CameraEngine.selectBestFpsRange(available, targetFps = 30, preferSlowMo = false)
        )
        assertEquals(
            Range(60, 60),
            CameraEngine.selectBestFpsRange(available, targetFps = 60, preferSlowMo = false)
        )
    }

    @Test
    fun `selectBestFpsRange matches by upper bound when no exact range exists`() {
        val available = listOf(Range(24, 30), Range(24, 60))
        assertEquals(
            Range(24, 30),
            CameraEngine.selectBestFpsRange(available, targetFps = 30, preferSlowMo = false)
        )
    }

    @Test
    fun `selectBestFpsRange picks closest range when no exact or upper match exists`() {
        val available = listOf(Range(24, 24), Range(60, 60))
        assertEquals(
            Range(24, 24),
            CameraEngine.selectBestFpsRange(available, targetFps = 25, preferSlowMo = false)
        )
    }

    @Test
    fun `selectBestFpsRange prefers 60 in slow motion`() {
        val available = listOf(Range(30, 30), Range(30, 60), Range(60, 60))
        assertEquals(
            Range(60, 60),
            CameraEngine.selectBestFpsRange(available, targetFps = 30, preferSlowMo = true)
        )
        assertEquals(
            Range(30, 30),
            CameraEngine.selectBestFpsRange(available, targetFps = 30, preferSlowMo = false)
        )
    }

    @Test
    fun `buildVideoSnapshot sorts fpsRanges by lower then upper`() {
        val snapshot = CameraCapabilityReader.buildVideoSnapshot(
            videoSizes = emptyList(),
            fpsRanges = listOf(Range(30, 30), Range(15, 30), Range(24, 60), Range(15, 24)),
            supportsHlg = false,
            supportsHdr10 = false,
            hardwareTenBit = false
        )
        assertEquals(
            listOf(Range(15, 24), Range(15, 30), Range(24, 60), Range(30, 30)),
            snapshot.fpsRanges
        )
    }

    @Test
    fun `selectBestFpsRange prefers variable range covering desired when no exact or upper match exists`() {
        val available = listOf(Range(30, 30), Range(15, 30))
        assertEquals(
            Range(15, 30),
            CameraEngine.selectBestFpsRange(available, targetFps = 24, preferSlowMo = false)
        )
    }

    @Test
    fun `hasUhdSize detects UHD in both orientations and rejects non UHD`() {
        assertTrue(CameraEngine.hasUhdSize(listOf(Size(3840, 2160))))
        assertTrue(CameraEngine.hasUhdSize(listOf(Size(2160, 3840))))
        assertFalse(CameraEngine.hasUhdSize(listOf(Size(1920, 1080))))
        assertFalse(CameraEngine.hasUhdSize(emptyList()))
    }

    @Test
    fun `aspectRatioFor maps both 9x16 and 16x9 to RATIO_16_9`() {
        assertEquals(
            AspectRatio.RATIO_16_9,
            CameraEngine.aspectRatioFor(VideoAspect.PORTRAIT_9_16)
        )
        assertEquals(
            AspectRatio.RATIO_16_9,
            CameraEngine.aspectRatioFor(VideoAspect.LANDSCAPE_16_9)
        )
    }

    @Test
    fun `selectBestFpsRange returns null for empty list`() {
        assertNull(CameraEngine.selectBestFpsRange(emptyList(), targetFps = 30, preferSlowMo = false))
    }

    @Test
    fun `preferredQualitiesFor UHD includes UHD only when 4K is supported`() {
        assertEquals(
            listOf(Quality.UHD, Quality.FHD, Quality.HD, Quality.SD),
            CameraEngine.preferredQualitiesFor(VideoResolution.UHD, supports4k = true)
        )
        assertEquals(
            listOf(Quality.FHD, Quality.HD, Quality.SD),
            CameraEngine.preferredQualitiesFor(VideoResolution.UHD, supports4k = false)
        )
    }

    @Test
    fun `preferredQualitiesFor FHD starts at FHD regardless of 4K support`() {
        assertEquals(
            listOf(Quality.FHD, Quality.HD, Quality.SD),
            CameraEngine.preferredQualitiesFor(VideoResolution.FHD, supports4k = true)
        )
        assertEquals(
            listOf(Quality.FHD, Quality.HD, Quality.SD),
            CameraEngine.preferredQualitiesFor(VideoResolution.FHD, supports4k = false)
        )
    }

    private fun tenBitSnapshot(hlg: Boolean, hdr10: Boolean): VideoCapabilitySnapshot =
        VideoCapabilitySnapshot(
            supportsHlg10Bit = hlg,
            supportsHdr10Bit = hdr10,
            supportsTenBit = hlg || hdr10
        )
}
