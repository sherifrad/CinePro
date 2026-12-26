package com.example

import androidx.camera.extensions.ExtensionMode
import com.example.data.model.CameraSessionState
import com.example.engine.CameraEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Phase4SessionStateTest {

    @Test
    fun `CameraSessionState exposes safe defaults`() {
        val state = CameraSessionState()

        assertFalse(state.isBound)
        assertFalse(state.isRecording)
        assertEquals(0, state.extensionMode)
        assertEquals("NONE", state.extensionLabel)
        assertEquals("SDR", state.dynamicRangeLabel)
        assertEquals("", state.fpsRangeLabel)
        assertFalse(state.analyzerAttached)
        assertNull(state.manualControlsDisabledReason)
    }

    @Test
    fun `extensionLabelFor maps every extension mode`() {
        assertEquals("NONE", CameraEngine.extensionLabelFor(ExtensionMode.NONE))
        assertEquals("NIGHT", CameraEngine.extensionLabelFor(ExtensionMode.NIGHT))
        assertEquals("BOKEH", CameraEngine.extensionLabelFor(ExtensionMode.BOKEH))
        assertEquals("HDR", CameraEngine.extensionLabelFor(ExtensionMode.HDR))
        assertEquals("AUTO", CameraEngine.extensionLabelFor(ExtensionMode.AUTO))
        assertEquals("NONE", CameraEngine.extensionLabelFor(999))
    }

    @Test
    fun `manualControlsDisabledReasonFor is null without extension and names extension otherwise`() {
        assertNull(CameraEngine.manualControlsDisabledReasonFor(ExtensionMode.NONE))

        val modes = listOf(
            ExtensionMode.NIGHT to "NIGHT",
            ExtensionMode.BOKEH to "BOKEH",
            ExtensionMode.HDR to "HDR",
            ExtensionMode.AUTO to "AUTO"
        )
        modes.forEach { (mode, label) ->
            val reason = CameraEngine.manualControlsDisabledReasonFor(mode)
            assertNotNull("Expected disabled reason for $label", reason)
            assertTrue("Reason should name $label: $reason", reason!!.contains(label))
            assertTrue("Reason should explain manual dials: $reason", reason.contains("Manual dials disabled"))
        }
    }

    @Test
    fun `ensureAnalysisExecutor recreates executor after shutdown`() {
        val engine = CameraEngine(RuntimeEnvironment.getApplication())
        try {
            val first = engine.ensureAnalysisExecutor()
            assertFalse(first.isShutdown)
            first.shutdown()
            assertTrue(first.isShutdown)

            val second = engine.ensureAnalysisExecutor()
            assertNotSame(first, second)
            assertFalse(second.isShutdown)
            assertEquals(42, second.submit(java.util.concurrent.Callable { 42 }).get(5, TimeUnit.SECONDS))
            second.shutdown()
        } finally {
            engine.release()
        }
    }

    @Test
    fun `ensureAnalysisExecutor recreates executor after release`() {
        val engine = CameraEngine(RuntimeEnvironment.getApplication())
        val first = engine.ensureAnalysisExecutor()

        engine.release()
        assertTrue(first.isShutdown)

        val recreated = engine.ensureAnalysisExecutor()
        assertNotSame(first, recreated)
        assertFalse(recreated.isShutdown)
        assertEquals(7, recreated.submit(java.util.concurrent.Callable { 7 }).get(5, TimeUnit.SECONDS))

        engine.release()
    }
}
