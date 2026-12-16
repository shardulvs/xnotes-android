package com.xnotes.canvas

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScrollbarMathTest {
    private val band = 16f
    private val slop = 8f

    @Test
    fun thumbTravelsTheTrack() {
        assertEquals(100f, ScrollbarMath.thumbStart(100f, 1000f, 200f, 0f), 0f)
        assertEquals(500f, ScrollbarMath.thumbStart(100f, 1000f, 200f, 0.5f), 0f)
        assertEquals(900f, ScrollbarMath.thumbStart(100f, 1000f, 200f, 1f), 0f)
        assertEquals(900f, ScrollbarMath.thumbStart(100f, 1000f, 200f, 2f), 0f)
    }

    @Test
    fun onlyTheThumbGrabs() {
        val start = 400f
        val thumb = 100f
        assertTrue(ScrollbarMath.onThumb(450f, 4f, start, thumb, band, slop))
        assertTrue(ScrollbarMath.onThumb(395f, 4f, start, thumb, band, slop))
        assertTrue(ScrollbarMath.onThumb(507f, 4f, start, thumb, band, slop))
        assertFalse(ScrollbarMath.onThumb(380f, 4f, start, thumb, band, slop))
        assertFalse(ScrollbarMath.onThumb(520f, 4f, start, thumb, band, slop))
        assertFalse(ScrollbarMath.onThumb(100f, 4f, start, thumb, band, slop))
    }

    @Test
    fun aTouchTooFarInFromTheEdgeMisses() {
        assertTrue(ScrollbarMath.onThumb(450f, 16f, 400f, 100f, band, slop))
        assertFalse(ScrollbarMath.onThumb(450f, 17f, 400f, 100f, band, slop))
    }
}
