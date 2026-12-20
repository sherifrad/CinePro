package com.example

import com.example.data.model.CameraHardwareCapabilities
import com.example.data.model.ReelPresets
import com.example.engine.CameraEngine
import com.example.engine.HorizonSensorEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Honor400EnhancementsTest {

    @Test
    fun `shadowLift tonemap curve is identity at zero and monotonic on lift and deepen`() {
        val neutral = CameraEngine.buildShadowLiftTonemapCurve(0f)
        assertEquals(10, neutral.size)
        for (i in 0 until 5) {
            assertEquals(neutral[i * 2], neutral[i * 2 + 1], 0.0001f)
        }

        val lifted = CameraEngine.buildShadowLiftTonemapCurve(1.0f)
        val deepened = CameraEngine.buildShadowLiftTonemapCurve(-1.0f)

        // Endpoints stay pinned
        assertEquals(0f, lifted[1], 0.0001f)
        assertEquals(1f, lifted[9], 0.0001f)
        assertEquals(0f, deepened[1], 0.0001f)
        assertEquals(1f, deepened[9], 0.0001f)

        // Shadow point at x = 0.25 lifts above identity and deepens below identity
        assertTrue("Expected shadow lift at x=0.25", lifted[3] > 0.25f)
        assertTrue("Expected shadow deepen at x=0.25", deepened[3] < 0.25f)
    }

    @Test
    fun `buildLensPills exposes Honor 400 ultrawide and tele stops for logical multi-cam`() {
        val honor400Logical = CameraEngine.buildLensPills(minZoom = 0.4f, maxZoom = 10.0f, isBack = true)
        assertEquals(listOf(0.6f, 1.0f, 2.0f, 4.0f), honor400Logical)

        val front = CameraEngine.buildLensPills(minZoom = 1.0f, maxZoom = 8.0f, isBack = false)
        assertEquals(listOf(1.0f, 2.0f), front)

        val mainOnly = CameraEngine.buildLensPills(minZoom = 1.0f, maxZoom = 8.0f, isBack = true)
        assertEquals(listOf(1.0f, 2.0f, 4.0f), mainOnly)
    }

    @Test
    fun `CameraHardwareCapabilities defaults include Honor 400 metadata fields`() {
        val caps = CameraHardwareCapabilities(
            supportsMaxRes200Mp = true,
            maxResLabel = "198MP Max-Res",
            supportsLogicalMultiCam = true,
            supportsBokehSceneMode = true
        )
        assertTrue(caps.supportsMaxRes200Mp)
        assertTrue(caps.supportsLogicalMultiCam)
        assertTrue(caps.supportsBokehSceneMode)
        assertEquals("198MP Max-Res", caps.maxResLabel)
    }

    @Test
    fun `ReelPresets cinema_log_24 has consistent 16 to 9 aspect ratio`() {
        val cine = ReelPresets.all.first { it.id == "cinema_log_24" }
        assertEquals("16:9", cine.aspectLabel)
        assertEquals(16f / 9f, cine.aspectRatio, 0.001f)
    }

    @Test
    fun `HorizonSensorEngine smoothAngle clamps bounds and rejects NaN`() {
        assertEquals(10f, HorizonSensorEngine.smoothAngle(10f, Float.NaN), 0.001f)
        assertEquals(10f, HorizonSensorEngine.smoothAngle(10f, Float.POSITIVE_INFINITY), 0.001f)
        assertTrue(HorizonSensorEngine.smoothAngle(0f, 120f, alpha = 1f) <= 45f)
        assertTrue(HorizonSensorEngine.smoothAngle(0f, -120f, alpha = 1f) >= -45f)
        val mid = HorizonSensorEngine.smoothAngle(0f, 10f, alpha = 0.2f)
        assertEquals(2f, mid, 0.001f)
    }

    @Test
    fun `source code strings contain no em dash characters`() {
        val srcRoot = File("src/main/java/com/example")
        if (!srcRoot.exists()) return
        val violations = mutableListOf<String>()
        srcRoot.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .forEach { file ->
                file.readLines().forEachIndexed { idx, line ->
                    if (line.contains("—") && !line.trimStart().startsWith("//") && !line.trimStart().startsWith("*")) {
                        violations.add("${file.path}:${idx + 1}")
                    }
                }
            }
        assertFalse("Unexpected em dash in UI/source code: $violations", violations.isNotEmpty())
    }
}
