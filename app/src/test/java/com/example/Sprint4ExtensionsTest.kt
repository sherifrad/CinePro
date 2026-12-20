package com.example

import androidx.camera.extensions.ExtensionMode
import com.example.data.model.CameraHardwareCapabilities
import com.example.data.model.CaptureMode
import com.example.engine.CameraEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Sprint4ExtensionsTest {

    @Test
    fun `CameraHardwareCapabilities defaults supportedExtensions to empty list`() {
        val caps = CameraHardwareCapabilities()
        assertTrue(caps.supportedExtensions.isEmpty())
    }

    @Test
    fun `resolveExtensionMode activates NIGHT and BOKEH only when supported and RAW is off`() {
        val allSupported = listOf("NIGHT", "BOKEH", "HDR", "AUTO")
        assertEquals(ExtensionMode.NIGHT, CameraEngine.resolveExtensionMode(CaptureMode.NIGHT, rawEnabled = false, allSupported))
        assertEquals(ExtensionMode.BOKEH, CameraEngine.resolveExtensionMode(CaptureMode.PORTRAIT, rawEnabled = false, allSupported))
        assertEquals(ExtensionMode.NONE, CameraEngine.resolveExtensionMode(CaptureMode.PHOTO, rawEnabled = false, allSupported))

        // RAW dual-format must suppress vendor extensions (Lane B safety rule)
        assertEquals(ExtensionMode.NONE, CameraEngine.resolveExtensionMode(CaptureMode.NIGHT, rawEnabled = true, allSupported))
        assertEquals(ExtensionMode.NONE, CameraEngine.resolveExtensionMode(CaptureMode.PORTRAIT, rawEnabled = true, allSupported))

        // Missing extension falls back gracefully to NONE
        assertEquals(ExtensionMode.NONE, CameraEngine.resolveExtensionMode(CaptureMode.NIGHT, rawEnabled = false, listOf("HDR")))
    }
}
