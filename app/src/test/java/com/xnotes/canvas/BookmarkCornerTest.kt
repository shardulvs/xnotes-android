package com.xnotes.canvas

import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BookmarkCornerTest {

    private val page = Rect(100.0, 50.0, 800.0, 1100.0)

    @Test fun theZoneIsTheTopRightCorner() {
        val zone = BookmarkCorner.zone(page, 2.0)
        assertTrue(zone.contains(Pt(895.0, 55.0)))
        assertFalse(zone.contains(Pt(105.0, 55.0)))
        assertFalse(zone.contains(Pt(895.0, 200.0)))
        assertEquals(96.0, zone.w, 1e-9)
    }

    @Test fun theRibbonHangsFromTheTopEdgeInsideThePage() {
        val ribbon = BookmarkCorner.ribbon(page, 2.0)
        assertEquals(page.top, ribbon.minOf { it.y }, 1e-9)
        assertTrue(ribbon.all { it.x < page.right && it.x > page.right - 96.0 })
        assertTrue(ribbon.all { BookmarkCorner.zone(page, 2.0).contains(it) })
    }

    @Test fun aSmallPageShrinksBoth() {
        val small = Rect(0.0, 0.0, 80.0, 110.0)
        assertTrue(BookmarkCorner.zone(small, 2.0).w < 96.0)
        assertTrue(BookmarkCorner.ribbon(small, 2.0).all { it.x > 0.0 })
    }
}
