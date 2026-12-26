package com.example

import com.example.data.model.ManualCameraSettings
import com.example.engine.FrameAnalyzer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase6FrameAnalyzerTest {

    @Test
    fun `normaliseBins scales against joint max and clamps to unit range`() {
        val bins = intArrayOf(4, 8, 2, 10)
        val normalised = FrameAnalyzer.normaliseBins(bins, 10)

        assertEquals(4, normalised.size)
        assertEquals(0.4f, normalised[0], 0f)
        assertEquals(0.8f, normalised[1], 0f)
        assertEquals(0.2f, normalised[2], 0f)
        assertEquals(1.0f, normalised[3], 0f)
        assertTrue(normalised.all { it in 0f..1f })
    }

    @Test
    fun `normaliseBins clamps values above max and never divides by zero`() {
        val clamped = FrameAnalyzer.normaliseBins(intArrayOf(20, 5), 10)
        assertEquals(1f, clamped[0], 0f)
        assertEquals(0.5f, clamped[1], 0f)

        val zeroMax = FrameAnalyzer.normaliseBins(intArrayOf(0, 1, 2), 0)
        assertEquals(0f, zeroMax[0], 0f)
        assertEquals(1f, zeroMax[1], 0f)
        assertEquals(1f, zeroMax[2], 0f)
        assertTrue(zeroMax.all { it in 0f..1f })
    }

    @Test
    fun `edgeThresholdFor maps sensitivities and clamps within bounds`() {
        val low = FrameAnalyzer.edgeThresholdFor(0f)
        val mid = FrameAnalyzer.edgeThresholdFor(0.55f)
        val high = FrameAnalyzer.edgeThresholdFor(1.5f)

        assertEquals(95, low)
        assertEquals(56, mid)
        assertEquals(22, high)
        assertTrue(listOf(low, mid, high).all { it in 22..95 })
        assertTrue(low > mid)
        assertTrue(mid > high)
    }

    @Test
    fun `close resets internal state safely and can be called repeatedly`() {
        val analyzer = FrameAnalyzer()
        analyzer.updateFlags(
            ManualCameraSettings(
                focusPeakingEnabled = true,
                zebraEnabled = true
            ),
            proHudExpanded = true
        )
        analyzer.setRecordingActive(true)
        analyzer.setThermalThrottled(true)

        analyzer.close()
        analyzer.close()

        assertFalse(readBoolean(analyzer, "recordingActiveFlag"))
        assertFalse(readBoolean(analyzer, "thermalThrottledFlag"))
        assertFalse(readBoolean(analyzer, "peakingEnabledFlag"))
        assertFalse(readBoolean(analyzer, "zebraEnabledFlag"))
        assertEquals(0L, readLong(analyzer, "lastAnalysisTimestamp"))
        assertTrue(readIntArray(analyzer, "lumaBinsScratch").all { it == 0 })
        assertTrue(readIntArray(analyzer, "rBinsScratch").all { it == 0 })
        assertTrue(readIntArray(analyzer, "gBinsScratch").all { it == 0 })
        assertTrue(readIntArray(analyzer, "bBinsScratch").all { it == 0 })
        assertTrue(readFloatArray(analyzer, "edgeScratch").all { it == 0f })
        assertTrue(readFloatArray(analyzer, "zebraScratch").all { it == 0f })

        analyzer.updateFlags(ManualCameraSettings(), proHudExpanded = false)
        assertFalse(analyzer.proHudExpanded)
    }

    private fun readBoolean(target: FrameAnalyzer, field: String): Boolean =
        target.javaClass.getDeclaredField(field).apply { isAccessible = true }.getBoolean(target)

    private fun readLong(target: FrameAnalyzer, field: String): Long =
        target.javaClass.getDeclaredField(field).apply { isAccessible = true }.getLong(target)

    private fun readIntArray(target: FrameAnalyzer, field: String): IntArray =
        target.javaClass.getDeclaredField(field).apply { isAccessible = true }.get(target) as IntArray

    private fun readFloatArray(target: FrameAnalyzer, field: String): FloatArray =
        target.javaClass.getDeclaredField(field).apply { isAccessible = true }.get(target) as FloatArray
}
