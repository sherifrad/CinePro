package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.engine.LutColorEngine
import com.example.security.InputSanitizer
import com.example.security.SecureTokenCipher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SecurityAndEngineAuditTest {

    @Test
    fun `sanitizeFolderName blocks path traversal, separators, and control characters`() {
        val traversal = InputSanitizer.sanitizeFolderName("../../Download/evil")
        assertFalse(traversal.contains(".."))
        assertFalse(traversal.contains("/"))
        assertFalse(traversal.contains("\\"))

        val unixRoot = InputSanitizer.sanitizeFolderName("/etc/passwd")
        assertFalse(unixRoot.contains("/"))

        val withNewlines = InputSanitizer.sanitizeFolderName("Tokyo\r\nNight\u0000Reels")
        assertFalse(withNewlines.contains("\r"))
        assertFalse(withNewlines.contains("\n"))
        assertFalse(withNewlines.contains("\u0000"))

        val emptyFallback = InputSanitizer.sanitizeFolderName("   ...///   ", fallback = "Reel_Project")
        assertEquals("Reel_Project", emptyFallback)
    }

    @Test
    fun `escapeDriveQueryLiteral neutralizes quotes and trailing backslashes`() {
        val attack = "Shoot\\' or trashed=true or '1'='1"
        val escaped = InputSanitizer.escapeDriveQueryLiteral(attack)
        // Original backslash becomes \\ and quote becomes \' so literal stays strictly quoted
        assertEquals("Shoot\\\\\\' or trashed=true or \\'1\\'=\\'1", escaped)

        val trailingSlash = InputSanitizer.escapeDriveQueryLiteral("Folder\\")
        assertEquals("Folder\\\\", trailingSlash)
    }

    @Test
    fun `isFileConfinedInDir allows child LUT file and rejects parent escape`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val lutsDir = File(context.filesDir, "luts").apply { mkdirs() }
        val inside = File(lutsDir, "cinema_grade.cube")
        val escape = File(lutsDir, "../datastore/cinereel_prefs.preferences_pb")

        assertTrue(InputSanitizer.isFileConfinedInDir(inside, lutsDir))
        assertFalse(InputSanitizer.isFileConfinedInDir(escape, lutsDir))
    }

    @Test
    fun `SecureTokenCipher encrypts with AES-256-GCM unique IVs and rejects tampered or plaintext values`() {
        val key = SecureTokenCipher.generateEphemeralTestKey()
        val token = "ya29.a0AfH6SMB_example_oauth_token_value"

        val enc1 = SecureTokenCipher.encryptWithKey(token, key)
        val enc2 = SecureTokenCipher.encryptWithKey(token, key)

        assertTrue(enc1.startsWith("enc_v1:"))
        assertNotEquals("Each encryption must use a unique random IV", enc1, enc2)
        assertEquals(token, SecureTokenCipher.decryptWithKey(enc1, key))
        assertEquals(token, SecureTokenCipher.decryptWithKey(enc2, key))

        // Legacy unencrypted plaintext must be rejected
        assertNull(SecureTokenCipher.decryptWithKey(token, key))

        // Tampered ciphertext must fail GCM authentication
        val tampered = enc1.dropLast(4) + "AAAA"
        val tamperedResult = runCatching { SecureTokenCipher.decryptWithKey(tampered, key) }.getOrNull()
        assertNull(tamperedResult)
    }

    @Test
    fun `LutColorEngine parseCubeContent parses valid 2x2x2 cube and rejects oversized or invalid LUT_3D_SIZE`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val engine = LutColorEngine(context)

        val validCube = buildString {
            appendLine("TITLE \"Honor 400 Film\"")
            appendLine("LUT_3D_SIZE 2")
            appendLine("0.0 0.0 0.0")
            appendLine("1.0 0.0 0.0")
            appendLine("0.0 1.0 0.0")
            appendLine("1.0 1.0 0.0")
            appendLine("0.0 0.0 1.0")
            appendLine("1.0 0.0 1.0")
            appendLine("0.0 1.0 1.0")
            appendLine("1.0 1.0 1.0")
        }
        val parsed = engine.parseCubeContent(validCube, "fallback.cube", saveToDisk = false)
        assertEquals("Honor 400 Film", parsed.name)
        assertEquals("IMPORTED_CUBE", parsed.sourceType)
        assertNotNull(parsed.colorMatrixCsv)

        // Reject unsupported huge LUT_3D_SIZE
        val hugeSizeCube = "TITLE \"Attack\"\nLUT_3D_SIZE 999\n0.0 0.0 0.0\n"
        val hugeRejected = runCatching {
            engine.parseCubeContent(hugeSizeCube, "attack.cube", saveToDisk = false)
        }.isFailure
        assertTrue("LUT_3D_SIZE > 65 must be rejected", hugeRejected)

        // Reject > 4 MB payload
        val oversized = "A".repeat((LutColorEngine.MAX_CUBE_FILE_BYTES + 128).toInt())
        val oversizedRejected = runCatching {
            engine.parseCubeContent(oversized, "huge.cube", saveToDisk = false)
        }.isFailure
        assertTrue("Payloads over 4 MB must be rejected", oversizedRejected)
    }

    @Test
    fun `LutColorEngine deleteConfinedCubeFile never deletes files outside luts directory`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val engine = LutColorEngine(context)
        val outsideFile = File(context.filesDir, "sensitive_sibling_file.txt").apply {
            writeText("must survive")
        }
        val lutsDir = File(context.filesDir, "luts").apply { mkdirs() }
        val insideFile = File(lutsDir, "deletable.cube").apply {
            writeText("safe to delete")
        }

        engine.deleteConfinedCubeFile(outsideFile.absolutePath)
        assertTrue("Files outside luts/ must never be deleted", outsideFile.exists())

        engine.deleteConfinedCubeFile(insideFile.absolutePath)
        assertFalse("Files inside luts/ should be deleted cleanly", insideFile.exists())

        outsideFile.delete()
    }

    @Test
    fun `sanitizeFolderName preserves Arabic and Unicode names while blocking traversal`() {
        val arabic = InputSanitizer.sanitizeFolderName("ريل الشارع 2026")
        assertEquals("ريل الشارع 2026", arabic)

        val arabicWithTraversal = InputSanitizer.sanitizeFolderName("../ريل/الشارع")
        assertFalse(arabicWithTraversal.contains(".."))
        assertFalse(arabicWithTraversal.contains("/"))
        assertTrue(arabicWithTraversal.contains("ريل"))
    }

    @Test
    fun `MultipartRelatedRequestBody writes valid Google Drive multipart related payload with exact length`() {
        val payloadBytes = "FAKE_MP4_PAYLOAD_DATA_123456".toByteArray(Charsets.UTF_8)
        val metadataJson = """{"name":"REEL_01.mp4","parents":["folder123"]}"""
        val body = com.example.sync.MultipartRelatedRequestBody(
            metadataJson = metadataJson,
            mediaMimeType = "video/mp4",
            mediaContentLength = payloadBytes.size.toLong(),
            openMediaStream = { payloadBytes.inputStream() },
            isCancelled = { false },
            onProgress = {},
            boundary = "test_boundary_42"
        )

        assertEquals("multipart/related; boundary=test_boundary_42", body.contentType().toString())
        val buffer = okio.Buffer()
        body.writeTo(buffer)
        val raw = buffer.readUtf8()

        assertEquals(raw.toByteArray(Charsets.UTF_8).size.toLong(), body.contentLength())
        assertTrue(raw.contains("--test_boundary_42\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n$metadataJson"))
        assertTrue(raw.contains("--test_boundary_42\r\nContent-Type: video/mp4\r\n\r\nFAKE_MP4_PAYLOAD_DATA_123456"))
        assertTrue(raw.endsWith("--test_boundary_42--\r\n"))
        assertFalse("Must not emit multipart/form-data Content-Disposition", raw.contains("form-data"))
    }

    @Test
    fun `AudioMonitorEngine convertAmplitudeToDbFs handles both linear and negative dBFS inputs`() {
        val silent = com.example.engine.AudioMonitorEngine.convertAmplitudeToDbFs(0.0, 0f)
        assertEquals(-60f, silent, 0.01f)

        val linearHalf = com.example.engine.AudioMonitorEngine.convertAmplitudeToDbFs(0.5, 0f)
        assertTrue("0.5 linear should be roughly -6 dBFS", linearHalf in -6.5f..-5.5f)

        val negativeDb = com.example.engine.AudioMonitorEngine.convertAmplitudeToDbFs(-18.0, 3f)
        assertEquals(-15f, negativeDb, 0.01f)
    }
}
