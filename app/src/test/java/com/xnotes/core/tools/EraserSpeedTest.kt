package com.xnotes.core.tools

import com.xnotes.core.geometry.Pt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EraserSpeedTest {

    /** Move [speed] at [dpPerFrame] for [frames] 8 ms frames. */
    private fun sweep(speed: EraserSpeed, dpPerFrame: Double, frames: Int) {
        for (i in 0..frames) speed.move(Pt(i * dpPerFrame, 0.0), i * 8_000_000L)
    }

    @Test fun aSlowEraserKeepsItsSize() {
        val s = EraserSpeed()
        sweep(s, 2.0, 60) // 250 dp/s
        assertEquals(1.0, s.factor, 1e-9)
    }

    @Test fun aFastEraserGrowsButNotPastTheCap() {
        val s = EraserSpeed()
        sweep(s, 40.0, 60) // 5000 dp/s
        assertTrue(s.factor > 3.5)
        assertTrue(s.factor <= EraserSpeed.MAX_GROWTH)
    }

    @Test fun samplesOfOneFrameAreNotReadAsSpeed() {
        val s = EraserSpeed()
        s.move(Pt(0.0, 0.0), 0L)
        s.move(Pt(10.0, 0.0), 1_000L)
        assertEquals(1.0, s.factor, 1e-9)
    }

    @Test fun resetGoesBackToTheBaseSize() {
        val s = EraserSpeed()
        sweep(s, 40.0, 60)
        s.reset()
        assertEquals(1.0, s.factor, 1e-9)
    }
}
