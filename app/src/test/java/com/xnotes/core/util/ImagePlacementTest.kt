package com.xnotes.core.util

import org.junit.Assert.assertEquals
import org.junit.Test

class ImagePlacementTest {
    @Test fun smallPictureIsNotEnlargedAndIsCentred() {
        val r = ImagePlacement.centered(1000.0, 1400.0, 200, 100)
        assertEquals(200.0, r.w, 1e-9)
        assertEquals(100.0, r.h, 1e-9)
        assertEquals(400.0, r.left, 1e-9)
        assertEquals(650.0, r.top, 1e-9)
    }

    @Test fun largePictureScalesToSixtyPercentOfThePage() {
        val r = ImagePlacement.centered(1000.0, 1400.0, 4000, 2000)
        assertEquals(600.0, r.w, 1e-9)
        assertEquals(300.0, r.h, 1e-9)
        assertEquals(200.0, r.left, 1e-9)
    }

    @Test fun quarterTurnSwapsThePictureBeforeFitting() {
        val r = ImagePlacement.centered(1000.0, 1400.0, 2000, 4000, turn = 90)
        assertEquals(600.0, r.w, 1e-9)
        assertEquals(300.0, r.h, 1e-9)
    }
}
