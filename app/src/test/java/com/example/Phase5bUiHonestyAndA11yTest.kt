package com.example

import com.example.ui.camera.lutChipLabel
import com.example.ui.studio.galleryLutLabel
import org.junit.Assert.assertEquals
import org.junit.Test

class Phase5bUiHonestyAndA11yTest {

    @Test
    fun `lutChipLabel labels video mode as preview only`() {
        assertEquals(
            "LUT preview only: Kodak 2383",
            lutChipLabel("Kodak 2383", isVideo = true)
        )
    }

    @Test
    fun `lutChipLabel keeps plain LUT label for photo mode`() {
        assertEquals(
            "LUT: Kodak 2383",
            lutChipLabel("Kodak 2383", isVideo = false)
        )
    }

    @Test
    fun `galleryLutLabel marks non-default video LUT as preview only`() {
        assertEquals(
            "Kodak 2383 (preview only)",
            galleryLutLabel("Kodak 2383", "VIDEO")
        )
        assertEquals(
            "Rec.709 Natural",
            galleryLutLabel("Rec.709 Natural", "VIDEO")
        )
    }

    @Test
    fun `galleryLutLabel leaves photo LUT label unchanged`() {
        assertEquals(
            "Kodak 2383",
            galleryLutLabel("Kodak 2383", "PHOTO")
        )
    }
}
