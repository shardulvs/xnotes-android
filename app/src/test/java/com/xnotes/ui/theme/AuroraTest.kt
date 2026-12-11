package com.xnotes.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AuroraTest {

    @Test fun phaseZeroIsTheStillDeskAndALapReturnsToIt() {
        for (dark in listOf(true, false)) {
            val seats = Aurora.glowsAt(dark, 0f)
            assertEquals(5, seats.size)
            // A lap later the light is home again, to float precision.
            for ((a, b) in seats.zip(Aurora.glowsAt(dark, 1f))) {
                assertEquals(a.x, b.x, 0.0001f)
                assertEquals(a.y, b.y, 0.0001f)
                assertEquals(a.radius, b.radius, 0.0001f)
                assertEquals(a.colour, b.colour)
            }
        }
    }

    @Test fun theGlowsSweepTheWholeDeskAndPulse() {
        for (dark in listOf(true, false)) {
            val seats = Aurora.glowsAt(dark, 0f)
            var moved = 0f
            var colourSwing = 0
            var thinned = 255
            for (step in 1..40) {
                for ((seat, glow) in seats.zip(Aurora.glowsAt(dark, step / 40f))) {
                    moved = maxOf(moved, kotlin.math.abs(glow.x - seat.x), kotlin.math.abs(glow.y - seat.y))
                    colourSwing = maxOf(colourSwing,
                        kotlin.math.abs(glow.colour.r - seat.colour.r),
                        kotlin.math.abs(glow.colour.g - seat.colour.g),
                        kotlin.math.abs(glow.colour.b - seat.colour.b))
                    thinned = minOf(thinned, glow.colour.a)
                    // Lavish, not lost: every glow stays on or beside the desk, and its
                    // radius breathes rather than collapsing.
                    assertTrue(glow.x in -0.15f..1.15f)
                    assertTrue(glow.y in -0.25f..1.25f)
                    assertTrue(glow.radius in 0.35f..1.0f)
                }
            }
            // The owner asked twice for more: a third of the desk of travel, a colour
            // pulse worth the name, and turns taken in the dim.
            assertTrue("the light should sweep, not sway: $moved", moved > 0.30f)
            assertTrue("the colour should pulse: $colourSwing", colourSwing > 60)
            assertTrue("glows should take turns thinning out: $thinned", thinned <= 160)
        }
    }

    @Test fun theBottomPairLapsTwiceWhileTheTopLapsOnce() {
        val start = Aurora.glowsAt(true, 0f)
        val half = Aurora.glowsAt(true, 0.5f)
        // Half a period on, cyan and fuchsia are home again...
        for (i in 3..4) {
            assertEquals(start[i].x, half[i].x, 0.0001f)
            assertEquals(start[i].y, half[i].y, 0.0001f)
            assertEquals(start[i].colour, half[i].colour)
        }
        // ...and the top three are as far from home as they get, so the desk never
        // settles into one sway everything agrees on.
        assertTrue((0..2).any { kotlin.math.abs(half[it].x - start[it].x) > 0.2f })
    }

    @Test fun oneSecondIsUnmistakable() {
        // Eight seconds a lap: what a glance of one second is owed. The polite version
        // moved a pixel by single RGB counts in three; this one moves glows by a tenth
        // of the desk or recolours them by dozens of counts, from any starting phase.
        for (start in 0..7) {
            val a = Aurora.glowsAt(true, start / 8f)
            val b = Aurora.glowsAt(true, start / 8f + 1f / 8f)
            val travel = a.zip(b).maxOf { (g, h) -> kotlin.math.abs(h.x - g.x) + kotlin.math.abs(h.y - g.y) }
            val recolour = a.zip(b).maxOf { (g, h) ->
                maxOf(kotlin.math.abs(h.colour.r - g.colour.r), kotlin.math.abs(h.colour.g - g.colour.g),
                    kotlin.math.abs(h.colour.b - g.colour.b), kotlin.math.abs(h.colour.a - g.colour.a))
            }
            assertTrue("one second from $start/8: travel $travel, recolour $recolour",
                travel > 0.10f || recolour > 40)
        }
    }

    @Test fun theClockHoldsForAStrokeAndNeverTeleports() {
        val clock = AuroraClock(40_000L)
        assertEquals(0f, clock.phase(1_000L), 0f)
        val running = clock.phase(1_125L)
        assertTrue(running > 0f)
        // A pointer down: time passes, the light does not.
        clock.hold()
        assertEquals(running, clock.phase(9_000L), 0f)
        clock.release()
        // Nor does it jump to catch up: one look advances at most the capped step.
        val resumed = clock.phase(60_000L)
        assertTrue(resumed > running)
        assertTrue(resumed - running <= 250f / 40_000f + 0.0001f)
        // Not running (battery saver, nobody watching) is a hold by another name.
        assertEquals(resumed, clock.phase(90_000L, running = false), 0f)
    }

    @Test fun twoSurfacesLookingDoNotDoubleCountTime() {
        val clock = AuroraClock(40_000L)
        clock.phase(0L)
        val home = clock.phase(125L)
        // The editor looks at the same instant: same hour, not twice the drift.
        assertEquals(home, clock.phase(125L), 0f)
    }

    @Test fun aHiddenSurfaceDoesNotSwallowTheVisibleOnesTime() {
        val clock = AuroraClock(Aurora.PERIOD_MS)
        clock.phase(0L)
        // A hidden canvas ticks just before the visible home screen does, every time.
        var at = 0f
        for (tick in 1..20) {
            clock.phase(tick * Aurora.TICK_MS - 1L, running = false)
            at = clock.phase(tick * Aurora.TICK_MS)
        }
        // The visible surface still gets its full second of sweep.
        assertEquals(20f * Aurora.TICK_MS / Aurora.PERIOD_MS, at, 0.0001f)
    }
}
