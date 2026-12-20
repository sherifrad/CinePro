package com.example

import android.graphics.Bitmap
import android.graphics.Color
import com.example.engine.LutColorEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Sprint5LutBakeAndPolishTest {

    @Test
    fun `bakeColorMatrixToBitmap preserves pixels with identity matrix`() {
        val src = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
        src.eraseColor(Color.rgb(100, 150, 200))

        val identity = LutColorEngine.parseColorMatrix("1,0,0,0,0, 0,1,0,0,0, 0,0,1,0,0, 0,0,0,1,0", 1.0f)
        val out = LutColorEngine.bakeColorMatrixToBitmap(src, identity)
        val p = out.getPixel(2, 2)

        assertEquals(100, Color.red(p))
        assertEquals(150, Color.green(p))
        assertEquals(200, Color.blue(p))

        src.recycle()
        out.recycle()
    }

    @Test
    fun `bakeColorMatrixToBitmap shifts channels with warm LUT matrix`() {
        val src = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
        src.eraseColor(Color.rgb(120, 120, 120))

        val warm = LutColorEngine.parseColorMatrix("1.2,0,0,0,15, 0,1.0,0,0,0, 0,0,0.8,0,-15, 0,0,0,1,0", 1.0f)
        val out = LutColorEngine.bakeColorMatrixToBitmap(src, warm)
        val p = out.getPixel(1, 1)

        assertTrue("Expected boosted red channel", Color.red(p) > 120)
        assertTrue("Expected cooled blue channel", Color.blue(p) < 120)

        src.recycle()
        out.recycle()
    }

    @Test
    fun `bakeColorMatrixToBitmap returns source untouched on invalid matrix size`() {
        val src = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)
        val out = LutColorEngine.bakeColorMatrixToBitmap(src, floatArrayOf(1f, 0f))
        assertTrue(out === src)
        src.recycle()
    }
}
