package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.example.engine.LutColorEngine
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Phase5aSafeLutBakeTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val warmMatrixCsv =
        "1.2,0,0,0,15, 0,1.0,0,0,0, 0,0,0.8,0,-15, 0,0,0,1,0"

    private fun context(): Context = ApplicationProvider.getApplicationContext()

    private fun createSourceJpeg(name: String): File {
        val file = tempFolder.newFile(name)
        val bitmap = Bitmap.createBitmap(16, 12, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.rgb(110, 140, 190))
        file.outputStream().use { out ->
            assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 95, out))
        }
        bitmap.recycle()
        assertTrue(file.length() > 0L)
        return file
    }

    @Test
    fun `isWithinBakeLimit rejects 200MP resolution`() {
        assertFalse(LutColorEngine.isWithinBakeLimit(16256, 12192))
        assertFalse(LutColorEngine.isWithinBakeLimit(16256, 12192, LutColorEngine.MAX_BAKE_PIXELS))
    }

    @Test
    fun `isWithinBakeLimit accepts 12MP binned resolution`() {
        assertTrue(LutColorEngine.isWithinBakeLimit(4064, 3048))
    }

    @Test
    fun `isWithinBakeLimit rejects non-positive dimensions`() {
        assertFalse(LutColorEngine.isWithinBakeLimit(0, 100))
        assertFalse(LutColorEngine.isWithinBakeLimit(-1, 100))
        assertFalse(LutColorEngine.isWithinBakeLimit(100, 0))
        assertFalse(LutColorEngine.isWithinBakeLimit(100, -1))
    }

    @Test
    fun `bakeLutIntoImageUriDetailed applies LUT and leaves no stray cache temp files`() = runBlocking {
        val context = context()
        val sourceFile = createSourceJpeg("source_apply.jpg")
        val uri = Uri.fromFile(sourceFile)
        val engine = LutColorEngine(context)

        val cacheBefore = context.cacheDir.listFiles()?.map { it.name }?.toSet() ?: emptySet()

        val result = engine.bakeLutIntoImageUriDetailed(uri, warmMatrixCsv, 1.0f)

        assertEquals(LutColorEngine.BakeResult.APPLIED, result)
        assertTrue("Expected written JPEG to be non-empty", sourceFile.length() > 0L)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(sourceFile.absolutePath, bounds)
        assertTrue("Expected written file to be a valid JPEG", bounds.outWidth > 0 && bounds.outHeight > 0)

        val cacheAfter = context.cacheDir.listFiles()?.map { it.name }?.toSet() ?: emptySet()
        assertEquals(cacheBefore, cacheAfter)
    }

    @Test
    fun `bakeLutIntoImageUriDetailed with zero intensity returns NO_OP and preserves original bytes`() = runBlocking {
        val context = context()
        val sourceFile = createSourceJpeg("source_noop.jpg")
        val originalBytes = sourceFile.readBytes()
        val uri = Uri.fromFile(sourceFile)
        val engine = LutColorEngine(context)

        val result = engine.bakeLutIntoImageUriDetailed(uri, warmMatrixCsv, 0f)

        assertEquals(LutColorEngine.BakeResult.NO_OP, result)
        assertArrayEquals(originalBytes, sourceFile.readBytes())
    }
}
