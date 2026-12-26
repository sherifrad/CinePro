package com.example

import androidx.compose.ui.graphics.Color
import com.example.ui.camera.lutChipLabel
import com.example.ui.theme.DarkroomSlate
import com.example.ui.theme.HairlineOptical
import com.example.ui.theme.OpticalBlack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

class Phase5bUiHonestyAndA11yTest {

    @Test
    fun `lutChipLabel is honest about preview-only LUT in video mode`() {
        assertEquals("LUT preview only: Kodak 2383", lutChipLabel("Kodak 2383", isVideo = true))
    }

    @Test
    fun `lutChipLabel keeps concise LUT label in photo mode`() {
        assertEquals("LUT: Kodak 2383", lutChipLabel("Kodak 2383", isVideo = false))
    }

    @Test
    fun `HairlineOptical meets 3 to 1 contrast against OpticalBlack`() {
        assertTrue(
            "Expected >= 3.0 contrast, was ${contrastRatio(HairlineOptical, OpticalBlack)}",
            contrastRatio(HairlineOptical, OpticalBlack) >= 3.0
        )
    }

    @Test
    fun `HairlineOptical meets 3 to 1 contrast against DarkroomSlate`() {
        assertTrue(
            "Expected >= 3.0 contrast, was ${contrastRatio(HairlineOptical, DarkroomSlate)}",
            contrastRatio(HairlineOptical, DarkroomSlate) >= 3.0
        )
    }

    private fun contrastRatio(foreground: Color, background: Color): Double {
        val l1 = relativeLuminance(foreground)
        val l2 = relativeLuminance(background)
        val lighter = maxOf(l1, l2)
        val darker = minOf(l1, l2)
        return (lighter + 0.05) / (darker + 0.05)
    }

    private fun relativeLuminance(color: Color): Double =
        0.2126 * linearize(color.red) +
            0.7152 * linearize(color.green) +
            0.0722 * linearize(color.blue)

    private fun linearize(channel: Float): Double {
        val c = channel.toDouble()
        return if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    }
}
