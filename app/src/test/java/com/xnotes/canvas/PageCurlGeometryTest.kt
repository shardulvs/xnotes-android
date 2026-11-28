package com.xnotes.canvas

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PageCurlGeometryTest {
    private val w = 400.0
    private val h = 600.0

    private fun at(p: Double, u: Double, v: Double, grab: Double = 0.5, lift: Double = 0.0, front: Boolean = true): Pair<Double, Double> {
        val g = PageCurl.Geometry(w, h, p, grab, lift)
        g.place(u, v, front, -0.34)
        return g.x to g.y
    }

    @Test fun atRestTheSheetLiesFlat() {
        val (x, y) = at(0.0, 100.0, 250.0)
        assertEquals(100.0, x, 0.5)
        assertEquals(250.0, y, 0.5)
    }

    @Test fun turnedOverTheSheetLiesMirroredPastItsBinding() {
        val (x, y) = at(1.0, 300.0, 200.0, front = false)
        assertEquals(-300.0, x, 2.0)
        assertEquals(200.0, y, 2.0)
    }

    @Test fun theBindingNeverLiftsHoweverTheCornerIsHeld() {
        for (p in listOf(0.1, 0.3, 0.5, 0.7, 0.9)) for (grab in listOf(0.0, 1.0)) for (lift in listOf(-0.5, 0.5)) {
            for (v in listOf(0.0, h)) {
                val (x, y) = at(p, 0.0, v, grab, lift)
                assertEquals(0.0, x, 1.0)
                assertEquals(v, y, 1.0)
            }
        }
    }

    @Test fun midTurnTheFreeEdgeHasMovedTowardTheBinding() {
        val (x, _) = at(0.5, w, h / 2, front = false)
        assertTrue("free edge at $x", x < w * 0.25)
    }
}
