package com.xnotes.core.glass

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

class GlassOpticsTest {
    private val bezel = 16.0
    private val thick = 14.0

    @Test fun nothingBendsOutsideTheRim() {
        assertEquals(0.0, GlassOptics.shift(0.0, bezel, thick), 0.0)
        assertEquals(0.0, GlassOptics.shift(-3.0, bezel, thick), 0.0)
        assertEquals(0.0, GlassOptics.shift(bezel, bezel, thick), 0.0)
        assertEquals(0.0, GlassOptics.shift(40.0, bezel, thick), 0.0)
    }

    @Test fun theRimBendsMostAtItsOuterEdgeAndFadesToTheTop() {
        val shifts = (1 until 16).map { GlassOptics.shift(it - 0.5, bezel, thick) }
        assertTrue(shifts.all { it > 0.0 })
        for (i in 1 until shifts.size) assertTrue("shift rises at $i", shifts[i] <= shifts[i - 1] + 1e-9)
        assertTrue(shifts.first() > 4.0)
        assertTrue(shifts.last() < 0.5)
    }

    @Test fun theShiftIsSnellsLawThroughTheSquircle() {
        val s = 4.0
        val x = s / bezel
        val t1 = Math.atan(thick / bezel * GlassOptics.profileSlope(x))
        val t2 = Math.asin(Math.sin(t1) / 1.5)
        assertEquals(thick * GlassOptics.profile(x) * Math.tan(t1 - t2), GlassOptics.shift(s, bezel, thick), 1e-12)
        assertEquals(1.0, GlassOptics.profile(1.0), 1e-12)
        assertEquals(0.0, GlassOptics.profileSlope(1.0), 1e-12)
    }

    @Test fun theLightComesFromTheUpperLeftAndKicksBackOnTheFarSide() {
        assertEquals(1.0, hypot(GlassOptics.LIGHT_X, GlassOptics.LIGHT_Y), 1e-3)
        assertEquals(1.0, GlassOptics.rimLight(1.0), 1e-12)
        assertEquals(GlassOptics.FAR_SIDE, GlassOptics.rimLight(-1.0), 1e-12)
        assertEquals(0.0, GlassOptics.rimLight(0.0), 1e-12)
        assertTrue(GlassOptics.glance(0.5, bezel, thick) > GlassOptics.glance(8.0, bezel, thick))
    }

    @Test fun theSliderRunsFromClearThroughDefaultToTinted() {
        for (dark in listOf(true, false)) {
            val clear = GlassTuning.at(0.0, dark)
            val mid = GlassTuning.at(0.5, dark)
            val tinted = GlassTuning.at(1.0, dark)
            assertTrue(clear.blurDp < mid.blurDp && mid.blurDp < tinted.blurDp)
            assertTrue(clear.tintMatching < mid.tintMatching && mid.tintMatching < tinted.tintMatching)
            assertTrue(clear.tintContrasting < mid.tintContrasting && mid.tintContrasting < tinted.tintContrasting)
            assertTrue(clear.rim > tinted.rim)
            assertEquals(mid, GlassTuning.at(0.5, dark))
            assertEquals(clear, GlassTuning.at(-1.0, dark))
            assertTrue("the refraction stays when tinted", tinted.bend > 0.5f)
        }
    }

    @Test fun menusAreTheBarsGlassNotAPanel() {
        for (dark in listOf(true, false)) for (level in listOf(0.0, 0.25, 0.5, 0.75, 1.0)) {
            val t = GlassTuning.at(level, dark)
            assertTrue("$dark $level blur", t.sheetBlurDp <= t.blurDp * 1.5f + 1f)
            assertTrue("$dark $level matching", t.sheetTintMatching - t.tintMatching in 0f..0.1f)
            assertTrue("$dark $level contrasting", t.sheetTintContrasting - t.tintContrasting in 0f..0.1f)
        }
    }

    @Test fun atDefaultLightIconsReadOverAWhitePageThroughDarkGlass() {
        val icon = GlassOptics.luminance(230, 225, 233)
        val page = intArrayOf(244, 243, 240)
        val tint = intArrayOf(26, 24, 32)
        val mid = GlassTuning.at(0.5, dark = true)
        val bg = GlassOptics.through(page, tint, mid.tintContrasting.toDouble())
        assertTrue(GlassOptics.contrast(icon, GlassOptics.luminance(bg[0], bg[1], bg[2])) >= 3.0)
        val clear = GlassTuning.at(0.0, dark = true)
        val bgClear = GlassOptics.through(page, tint, clear.tintContrasting.toDouble())
        assertTrue("more clear trades contrast away", GlassOptics.contrast(icon, GlassOptics.luminance(bgClear[0], bgClear[1], bgClear[2])) < 3.0)
    }
}
