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
        assertEquals(200.0, r.left, 1e-9)
        assertEquals(550.0, r.top, 1e-9)
    }

    @Test fun threeQuarterTurnSwapsThePictureBeforeFitting() {
        val r = ImagePlacement.centered(1000.0, 1400.0, 2000, 4000, turn = 270)
        assertEquals(600.0, r.w, 1e-9)
        assertEquals(300.0, r.h, 1e-9)
    }

    @Test fun halfTurnKeepsThePictureAsIs() {
        val r = ImagePlacement.centered(1000.0, 1400.0, 2000, 4000, turn = 180)
        assertEquals(420.0, r.w, 1e-9)
        assertEquals(840.0, r.h, 1e-9)
        assertEquals(290.0, r.left, 1e-9)
        assertEquals(280.0, r.top, 1e-9)
    }

    @Test fun tallPictureScalesToSixtyPercentOfThePageHeight() {
        val r = ImagePlacement.centered(1000.0, 1400.0, 1000, 4000)
        assertEquals(210.0, r.w, 1e-9)
        assertEquals(840.0, r.h, 1e-9)
        assertEquals(395.0, r.left, 1e-9)
        assertEquals(280.0, r.top, 1e-9)
    }
}
