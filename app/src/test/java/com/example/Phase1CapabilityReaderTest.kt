package com.example

import android.util.Range
import android.util.Size
import com.example.engine.CameraCapabilityReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Phase1CapabilityReaderTest {

    @Test
    fun `30 30 fps range yields single range and no ten bit`() {
        val snapshot = CameraCapabilityReader.buildVideoSnapshot(
            videoSizes = listOf(Size(3840, 2160)),
            fpsRanges = listOf(Range(30, 30)),
            supportsHlg = false,
            supportsHdr10 = false,
            hardwareTenBit = false
        )
        assertEquals(1, snapshot.fpsRanges.size)
        assertEquals(Range(30, 30), snapshot.fpsRanges.first())
        assertFalse(snapshot.supportsTenBit)
    }

    @Test
    fun `30 60 fps range is preserved`() {
        val snapshot = CameraCapabilityReader.buildVideoSnapshot(
            videoSizes = listOf(Size(1920, 1080)),
            fpsRanges = listOf(Range(30, 60)),
            supportsHlg = false,
            supportsHdr10 = false,
            hardwareTenBit = false
        )
        assertEquals(1, snapshot.fpsRanges.size)
        assertEquals(Range(30, 60), snapshot.fpsRanges.first())
    }

    @Test
    fun `hlg with hardware ten bit yields ten bit and hlg`() {
        val snapshot = CameraCapabilityReader.buildVideoSnapshot(
            videoSizes = listOf(Size(3840, 2160)),
            fpsRanges = listOf(Range(30, 60)),
            supportsHlg = true,
            supportsHdr10 = false,
            hardwareTenBit = true
        )
        assertTrue(snapshot.supportsTenBit)
        assertTrue(snapshot.supportsHlg10Bit)
    }

    @Test
    fun `hlg without hardware ten bit yields no ten bit`() {
        val snapshot = CameraCapabilityReader.buildVideoSnapshot(
            videoSizes = listOf(Size(3840, 2160)),
            fpsRanges = listOf(Range(30, 60)),
            supportsHlg = true,
            supportsHdr10 = false,
            hardwareTenBit = false
        )
        assertFalse(snapshot.supportsTenBit)
        assertTrue(snapshot.supportsHlg10Bit)
    }
}
