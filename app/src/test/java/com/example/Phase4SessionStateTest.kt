package com.example

import android.graphics.ImageFormat
import android.graphics.Rect
import androidx.camera.core.ImageInfo
import androidx.camera.core.ImageProxy
import androidx.camera.core.impl.TagBundle
import androidx.camera.core.impl.utils.ExifData
import androidx.camera.extensions.ExtensionMode
import com.example.data.model.CameraSessionState
import com.example.data.model.HistogramData
import com.example.data.model.ManualCameraSettings
import com.example.data.model.PeakingOverlayData
import com.example.engine.CameraEngine
import com.example.engine.FrameAnalyzer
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
import java.nio.ByteBuffer
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Phase4SessionStateTest {

    @Test
    fun `CameraSessionState exposes safe defaults`() {
        val state = CameraSessionState()

        assertFalse(state.isRecording)
        assertEquals(0, state.extensionMode)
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

    @Test
    fun `unbind resets non-default sessionState to defaults`() {
        val engine = CameraEngine(RuntimeEnvironment.getApplication())
        try {
            val active = CameraSessionState(
                isRecording = true,
                extensionMode = ExtensionMode.NIGHT,
                manualControlsDisabledReason = CameraEngine.manualControlsDisabledReasonFor(ExtensionMode.NIGHT)
            )
            engine.applySessionState(active)
            assertEquals(active, engine.sessionState.value)

            engine.unbind()
            assertEquals(CameraSessionState(), engine.sessionState.value)
        } finally {
            engine.release()
        }
    }

    @Test
    fun `calling unbind twice does not throw`() {
        val engine = CameraEngine(RuntimeEnvironment.getApplication())
        try {
            engine.unbind()
            engine.unbind()
            assertEquals(CameraSessionState(), engine.sessionState.value)
        } finally {
            engine.release()
        }
    }

    @Test
    fun `60x60 synthetic luma frame regression keeps histogram and peaking sane`() {
        val normalised = FrameAnalyzer.normaliseBins(intArrayOf(0, 4, 10, 2), 10)
        assertEquals(1f, normalised[2], 0f)
        assertTrue(normalised.all { it in 0f..1f })
        assertTrue(FrameAnalyzer.edgeThresholdFor(0f) in 22..95)
        assertTrue(FrameAnalyzer.edgeThresholdFor(0.55f) in 22..95)
        assertTrue(FrameAnalyzer.edgeThresholdFor(1f) in 22..95)

        val analyzer = FrameAnalyzer()
        analyzer.updateFlags(
            ManualCameraSettings(
                focusPeakingEnabled = true,
                zebraEnabled = true,
                histogramEnabled = true
            ),
            proHudExpanded = true
        )
        var histogram: HistogramData? = null
        var peaking: PeakingOverlayData? = null
        val image = fakeLumaImage(60, 60)
        try {
            analyzer.analyze(image) { hist, peak ->
                histogram = hist
                peaking = peak
            }
            assertTrue("analyze should close the image proxy", image.closed)
            val hist = histogram ?: error("Expected histogram telemetry")
            assertEquals(1f, hist.luma.max(), 0.0001f)
            assertTrue(hist.luma.all { it in 0f..1f })
            assertTrue(hist.red.any { it > 0f })
            assertTrue(hist.overexposedPercent > 0f)
            val peak = peaking ?: error("Expected peaking telemetry")
            assertEquals(32, hist.luma.size)
            assertEquals(11, hist.luma.indexOfFirst { it == 1f })
            assertEquals(0.5f, hist.luma[0], 0.001f)
            assertEquals(1.0f, hist.luma[16], 0.001f)
            assertEquals(0.5f, hist.luma[31], 0.001f)
            assertEquals(2.7777777f, hist.overexposedPercent, 0.001f)
            assertEquals(60, peak.width)
            assertEquals(60, peak.height)
            assertEquals(72, peak.edgePoints.size)
            assertEquals(2, peak.zebraBlocks.size)
        } finally {
            analyzer.close()
        }
    }

    @Test
    fun `recoverUnboundAnalyzer increments analyzerRebindEpoch once and is idempotent`() {
        val engine = CameraEngine(RuntimeEnvironment.getApplication())
        try {
            assertEquals(0, engine.sessionState.value.analyzerRebindEpoch)
            engine.recoverUnboundAnalyzer("no pending unbind")
            assertEquals(0, engine.sessionState.value.analyzerRebindEpoch)

            engine.analyzerUnboundForPendingTake = true
            engine.recoverUnboundAnalyzer("stopped during settle window")
            assertEquals(1, engine.sessionState.value.analyzerRebindEpoch)
            assertFalse(engine.analyzerUnboundForPendingTake)
            assertFalse(engine.sessionState.value.isRecording)

            engine.recoverUnboundAnalyzer("duplicate call")
            assertEquals(1, engine.sessionState.value.analyzerRebindEpoch)
        } finally {
            engine.release()
        }
    }

    private fun fakeLumaImage(width: Int, height: Int): FakeImageProxy {
        val luma = ByteArray(width * height) { index ->
            val x = index % width
            val y = index / width
            val value = if (x >= width - 12 && y >= height - 12) {
                255
            } else {
                (x * 3 + y * 2) % 200
            }
            value.toByte()
        }
        val neutral = ByteArray(width * height) { 128.toByte() }
        val planes = arrayOf<ImageProxy.PlaneProxy>(
            FakePlane(ByteBuffer.wrap(luma), width),
            FakePlane(ByteBuffer.wrap(neutral), width),
            FakePlane(ByteBuffer.wrap(neutral), width)
        )
        return FakeImageProxy(width, height, planes)
    }

    private class FakeImageProxy(
        private val width: Int,
        private val height: Int,
        private val planes: Array<ImageProxy.PlaneProxy>
    ) : ImageProxy {
        var closed = false
            private set

        override fun close() {
            closed = true
        }

        override fun getCropRect(): Rect = Rect(0, 0, width, height)

        override fun setCropRect(rect: Rect?) = Unit

        override fun getFormat(): Int = ImageFormat.YUV_420_888

        override fun getHeight(): Int = height

        override fun getWidth(): Int = width

        override fun getPlanes(): Array<ImageProxy.PlaneProxy> = planes

        override fun getImageInfo(): ImageInfo = object : ImageInfo {
            override fun getTagBundle(): TagBundle = TagBundle.emptyBundle()
            override fun getTimestamp(): Long = 0L
            override fun getRotationDegrees(): Int = 0
            override fun populateExifData(builder: ExifData.Builder) = Unit
        }

        override fun getImage(): android.media.Image? = null
    }

    private class FakePlane(
        private val data: ByteBuffer,
        private val stride: Int,
        private val pixelStep: Int = 1
    ) : ImageProxy.PlaneProxy {
        override fun getRowStride(): Int = stride
        override fun getPixelStride(): Int = pixelStep
        override fun getBuffer(): ByteBuffer = data
    }
}
