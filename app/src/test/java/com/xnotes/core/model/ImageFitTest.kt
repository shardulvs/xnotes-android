package com.xnotes.core.model

import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ImageFitTest {

    private fun assertRect(expected: Rect, actual: Rect?) {
        requireNotNull(actual)
        assertEquals(expected.x, actual.x, 1e-9)
        assertEquals(expected.y, actual.y, 1e-9)
        assertEquals(expected.w, actual.w, 1e-9)
        assertEquals(expected.h, actual.h, 1e-9)
    }

    @Test fun tallAreaLimitsByWidth() {
        // 1000x1200 into 800x5000: as wide as the area, 1.2 times as tall.
        val r = ImageFit.into(Rect(0.0, 0.0, 800.0, 5000.0), 1000.0, 1200.0, Pt.ZERO)
        assertRect(Rect(0.0, 0.0, 800.0, 960.0), r)
    }

    @Test fun wideAreaLimitsByHeight() {
        val r = ImageFit.into(Rect(10.0, 20.0, 900.0, 300.0), 400.0, 200.0, Pt(10.0, 20.0))
        assertRect(Rect(10.0, 20.0, 600.0, 300.0), r)
    }

    @Test fun smallImageGrowsToFill() {
        val r = ImageFit.into(Rect(0.0, 0.0, 500.0, 500.0), 50.0, 100.0, Pt.ZERO)
        assertRect(Rect(0.0, 0.0, 250.0, 500.0), r)
    }

    @Test fun keepsToTheCornerTheDragBegan() {
        val area = Rect(0.0, 0.0, 800.0, 5000.0)
        assertRect(Rect(0.0, 4040.0, 800.0, 960.0), ImageFit.into(area, 1000.0, 1200.0, Pt(800.0, 5000.0)))
        val wide = Rect(0.0, 0.0, 900.0, 300.0)
        assertRect(Rect(300.0, 0.0, 600.0, 300.0), ImageFit.into(wide, 400.0, 200.0, Pt(900.0, 0.0)))
    }

    @Test fun nothingToFit() {
        assertNull(ImageFit.into(Rect(0.0, 0.0, 0.0, 100.0), 10.0, 10.0, Pt.ZERO))
        assertNull(ImageFit.into(Rect(0.0, 0.0, 100.0, 100.0), 0.0, 10.0, Pt.ZERO))
    }
}
