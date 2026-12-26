package com.example

import com.example.data.model.HistogramData
import com.example.engine.FrameAnalyzer
import org.junit.Assert.assertEquals
import org.junit.Test

class Phase6FrameAnalyzerTest {

    @Test
    fun `uniform dark luma samples peak in bin 2 with no overexposure`() {
        val samples = IntArray(64) { 16 }
        val histogram = FrameAnalyzer().computeHistogramFromLumaSamples(samples)

        assertEquals(0f, histogram.overexposedPercent, 0f)
        assertEquals(1f, histogram.luma[2], 0f)
        for (i in 0 until 32) {
            if (i != 2) {
                assertEquals("bin $i should be empty", 0f, histogram.luma[i], 0f)
            }
        }
    }

    @Test
    fun `bright and midtone mix reports fifty percent overexposed`() {
        val samples = IntArray(100) { if (it < 50) 250 else 100 }
        val histogram = FrameAnalyzer().computeHistogramFromLumaSamples(samples)

        assertEquals(50f, histogram.overexposedPercent, 0.1f)
    }

    @Test
    fun `empty luma samples return default histogram`() {
        val histogram = FrameAnalyzer().computeHistogramFromLumaSamples(IntArray(0))

        assertEquals(HistogramData(), histogram)
        assertEquals(0f, histogram.overexposedPercent, 0f)
    }
}
