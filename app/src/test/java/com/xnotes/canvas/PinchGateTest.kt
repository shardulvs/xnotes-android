package com.xnotes.canvas

import com.xnotes.core.geometry.Pt
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PinchGateTest {

    private fun gate() = PinchGate().apply { start(Pt(100.0, 300.0), Pt(500.0, 300.0)) }

    @Test
    fun fingersThatStayPutAreStillATap() {
        val g = gate()
        assertFalse(g.passes(Pt(105.0, 302.0), Pt(497.0, 299.0)))
        assertFalse(g.engaged)
    }

    @Test
    fun aSmallSpreadIsAPinch() {
        // Each finger moves 8 px, under a single finger's slop, but the gap grows 16 px.
        assertTrue(gate().passes(Pt(92.0, 300.0), Pt(508.0, 300.0)))
    }

    @Test
    fun aTwoFingerSlideIsAPinch() {
        assertTrue(gate().passes(Pt(100.0, 315.0), Pt(500.0, 315.0)))
    }

    @Test
    fun onceEngagedItStaysEngaged() {
        val g = gate()
        assertTrue(g.passes(Pt(80.0, 300.0), Pt(520.0, 300.0)))
        assertTrue(g.passes(Pt(100.0, 300.0), Pt(500.0, 300.0)))
    }

    @Test
    fun startingAgainMeasuresFromThere() {
        val g = gate()
        g.passes(Pt(80.0, 300.0), Pt(520.0, 300.0))
        g.start(Pt(80.0, 300.0), Pt(520.0, 300.0))
        assertFalse(g.engaged)
        assertFalse(g.passes(Pt(82.0, 300.0), Pt(518.0, 300.0)))
    }
}
