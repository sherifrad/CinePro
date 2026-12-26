package com.example

import com.example.data.model.ManualCameraSettings
import com.example.data.model.ReelPresets
import com.example.engine.CameraEngine
import com.example.viewmodel.CameraUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase7LiveAuditFixesTest {

    @Test
    fun `CameraUiState default hdrProfile matches default activePreset`() {
        val state = CameraUiState()
        assertEquals(ReelPresets.all.first().id, state.activePreset.id)
        assertEquals(state.activePreset.hdrProfile, state.hdrProfile)
    }

    @Test
    fun `shouldAttachVideoAnalyzer is false by default and true only for peaking or zebra`() {
        assertFalse(CameraEngine.shouldAttachVideoAnalyzer(ManualCameraSettings()))
        assertTrue(CameraEngine.shouldAttachVideoAnalyzer(ManualCameraSettings(focusPeakingEnabled = true)))
        assertTrue(CameraEngine.shouldAttachVideoAnalyzer(ManualCameraSettings(zebraEnabled = true)))
        assertTrue(
            CameraEngine.shouldAttachVideoAnalyzer(
                ManualCameraSettings(focusPeakingEnabled = true, zebraEnabled = true)
            )
        )
    }
}
