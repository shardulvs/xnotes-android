package com.xnotes.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AuroraTest {

    @Test fun phaseZeroIsTheStillDeskThatShipped() {
        for (dark in listOf(true, false)) {
            val seats = Aurora.glowsAt(dark, 0f)
            assertEquals(3, seats.size)
            // A lap later the light is home again, to float precision.
            for ((a, b) in seats.zip(Aurora.glowsAt(dark, 1f))) {
                assertEquals(a.x, b.x, 0.0001f)
                assertEquals(a.y, b.y, 0.0001f)
                assertEquals(a.radius, b.radius, 0.0001f)
            }
        }
    }

    @Test fun theGlowsActuallyWanderAndStayNearTheirSeats() {
        val seats = Aurora.glowsAt(true, 0f)
        var moved = 0f
        for (step in 1..20) {
            for ((seat, glow) in seats.zip(Aurora.glowsAt(true, step / 20f))) {
                moved = maxOf(moved, kotlin.math.abs(glow.x - seat.x), kotlin.math.abs(glow.y - seat.y))
                // A drift, not a migration: never more than an eighth of the desk away,
                // and the radius only breathes.
                assertTrue(kotlin.math.abs(glow.x - seat.x) < 0.125f)
                assertTrue(kotlin.math.abs(glow.y - seat.y) < 0.125f)
                assertTrue(glow.radius in seat.radius * 0.8f..seat.radius * 1.2f)
            }
        }
        assertTrue("the light should visibly move", moved > 0.03f)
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
}
