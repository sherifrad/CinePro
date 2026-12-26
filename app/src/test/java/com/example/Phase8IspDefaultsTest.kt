package com.example

import com.example.data.model.ManualCameraSettings
import com.example.engine.CameraEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase8IspDefaultsTest {

    @Test
    fun `default settings produce no manual override mask`() {
        val settings = ManualCameraSettings()
        assertEquals(0, CameraEngine.manualOverrideMask(settings))
        assertFalse(CameraEngine.hasAnyManualOverride(settings))
    }

    @Test
    fun `manual ISO and shutter both set only the AE bit`() {
        val iso = ManualCameraSettings(isManualIso = true)
        assertEquals(CameraEngine.OVERRIDE_AE, CameraEngine.manualOverrideMask(iso))
        assertTrue(CameraEngine.hasAnyManualOverride(iso))

        val shutter = ManualCameraSettings(isManualShutter = true)
        assertEquals(CameraEngine.OVERRIDE_AE, CameraEngine.manualOverrideMask(shutter))
        assertTrue(CameraEngine.hasAnyManualOverride(shutter))

        val both = ManualCameraSettings(isManualIso = true, isManualShutter = true)
        assertEquals(CameraEngine.OVERRIDE_AE, CameraEngine.manualOverrideMask(both))
    }

    @Test
    fun `manual focus sets only the AF bit`() {
        val settings = ManualCameraSettings(isManualFocus = true)
        assertEquals(CameraEngine.OVERRIDE_AF, CameraEngine.manualOverrideMask(settings))
        assertTrue(CameraEngine.hasAnyManualOverride(settings))
    }

    @Test
    fun `manual white balance sets only the AWB bit`() {
        val settings = ManualCameraSettings(isManualWb = true)
        assertEquals(CameraEngine.OVERRIDE_AWB, CameraEngine.manualOverrideMask(settings))
        assertTrue(CameraEngine.hasAnyManualOverride(settings))
    }

    @Test
    fun `tonemap bit is set only when shadow lift exceeds deadzone`() {
        val insidePositive = ManualCameraSettings(shadowLift = 0.04f)
        assertEquals(0, CameraEngine.manualOverrideMask(insidePositive))
        assertFalse(CameraEngine.hasAnyManualOverride(insidePositive))

        val insideNegative = ManualCameraSettings(shadowLift = -0.04f)
        assertEquals(0, CameraEngine.manualOverrideMask(insideNegative))
        assertFalse(CameraEngine.hasAnyManualOverride(insideNegative))

        val positive = ManualCameraSettings(shadowLift = 0.05f)
        assertEquals(CameraEngine.OVERRIDE_TONEMAP, CameraEngine.manualOverrideMask(positive))
        assertTrue(CameraEngine.hasAnyManualOverride(positive))

        val negative = ManualCameraSettings(shadowLift = -0.05f)
        assertEquals(CameraEngine.OVERRIDE_TONEMAP, CameraEngine.manualOverrideMask(negative))
        assertTrue(CameraEngine.hasAnyManualOverride(negative))
    }

    @Test
    fun `combined manual controls OR their bits cleanly`() {
        val all = ManualCameraSettings(
            isManualIso = true,
            isManualFocus = true,
            isManualWb = true,
            shadowLift = 0.2f
        )
        val expectedAll = CameraEngine.OVERRIDE_AE or
            CameraEngine.OVERRIDE_AF or
            CameraEngine.OVERRIDE_AWB or
            CameraEngine.OVERRIDE_TONEMAP
        assertEquals(expectedAll, CameraEngine.manualOverrideMask(all))

        val partial = ManualCameraSettings(
            isManualShutter = true,
            isManualWb = true,
            shadowLift = -0.1f
        )
        val expectedPartial = CameraEngine.OVERRIDE_AE or
            CameraEngine.OVERRIDE_AWB or
            CameraEngine.OVERRIDE_TONEMAP
        assertEquals(expectedPartial, CameraEngine.manualOverrideMask(partial))
    }
}
