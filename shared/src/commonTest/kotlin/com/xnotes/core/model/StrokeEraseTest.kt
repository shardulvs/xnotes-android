package com.xnotes.core.model

import com.xnotes.core.stroke.Sample
import com.xnotes.core.tools.Tool
import com.xnotes.core.tools.ToolConfig
import com.xnotes.core.testkit.assertEquals
import com.xnotes.core.testkit.assertNotNull
import com.xnotes.core.testkit.assertNull
import com.xnotes.core.testkit.assertSame
import com.xnotes.core.testkit.assertTrue
import kotlin.test.Test

class StrokeEraseTest {

    private fun stroke(vararg pts: Pair<Double, Double>): Stroke =
        Stroke(Tool.PEN, ToolConfig(), pts.map { Sample(it.first, it.second, 1.0) }.toMutableList())

    @Test fun untouchedReturnsNull() {
        val s = stroke(0.0 to 0.0, 10.0 to 0.0, 20.0 to 0.0)
        assertNull(s.erasedBy(100.0, 100.0, 5.0))
    }

    @Test fun emptyStrokeReturnsNull() {
        assertNull(Stroke(Tool.PEN, ToolConfig()).erasedBy(0.0, 0.0, 5.0))
    }

    @Test fun fullCoverReturnsEmpty() {
        val s = stroke(0.0 to 0.0, 1.0 to 0.0, 2.0 to 0.0)
        val frags = s.erasedBy(1.0, 0.0, 10.0)
        assertNotNull(frags)
        assertTrue(frags!!.isEmpty())
    }

    @Test fun endTouchTrimsToOneFragment() {
        val s = stroke(0.0 to 0.0, 10.0 to 0.0, 20.0 to 0.0, 30.0 to 0.0, 40.0 to 0.0, 50.0 to 0.0)
        val frags = s.erasedBy(5.0, 0.0, 8.0)!!
        assertEquals(1, frags.size)
        assertEquals(listOf(20.0, 30.0, 40.0, 50.0), frags[0].samples.map { it.x })
    }

    @Test fun midHoleSplitsInTwo() {
        val s = stroke(0.0 to 0.0, 10.0 to 0.0, 20.0 to 0.0, 30.0 to 0.0, 40.0 to 0.0, 50.0 to 0.0)
        val frags = s.erasedBy(25.0, 0.0, 8.0)!!
        assertEquals(2, frags.size)
        assertEquals(listOf(0.0, 10.0), frags[0].samples.map { it.x })
        assertEquals(listOf(40.0, 50.0), frags[1].samples.map { it.x })
    }

    @Test fun multipleHolesProduceThreeFragments() {
        val s = stroke(
            10.0 to 0.0,
            0.0 to 0.0,
            -10.0 to 0.0,
            -10.0 to 1.0,
            0.0 to 1.0,
            10.0 to 1.0,
        )
        val frags = s.erasedBy(0.0, 0.0, 5.0)!!
        assertEquals(3, frags.size)
        assertEquals(listOf(1, 2, 1), frags.map { it.samples.size })
    }

    @Test fun singleSurvivingSamplesAreKept() {
        val s = stroke(0.0 to 0.0, 10.0 to 0.0, 20.0 to 0.0)
        val frags = s.erasedBy(10.0, 0.0, 5.0)!!
        assertEquals(2, frags.size)
        assertTrue(frags.all { it.samples.size == 1 })
    }

    @Test fun fragmentsShareToolConfigAndSpeedScale() {
        val cfg = ToolConfig(baseWidth = 7.0)
        val orig = Stroke(
            Tool.HIGHLIGHTER, cfg,
            mutableListOf(Sample(0.0, 0.0, 1.0), Sample(10.0, 0.0, 1.0), Sample(20.0, 0.0, 1.0)),
            speedScale = 2.5,
        )
        for (frag in orig.erasedBy(0.0, 0.0, 5.0)!!) {
            assertEquals(Tool.HIGHLIGHTER, frag.tool)
            assertSame(cfg, frag.config)
            assertEquals(2.5, frag.speedScale, 1e-12)
        }
    }

    @Test fun fragmentsAreIndependentCopies() {
        val orig = stroke(0.0 to 0.0, 10.0 to 0.0, 20.0 to 0.0)
        val frag = orig.erasedBy(0.0, 0.0, 5.0)!!.first()
        val sizeBefore = frag.samples.size
        orig.setSamples(emptyList())
        assertEquals(sizeBefore, frag.samples.size)
        assertEquals(10.0, frag.samples.first().x, 1e-12)
    }

    @Test fun agreesWithIntersectsCircle() {
        val s = stroke(0.0 to 0.0, 10.0 to 0.0, 20.0 to 10.0, 30.0 to 10.0)
        val cases = listOf(
            Triple(5.0, 0.0, 6.0),
            Triple(100.0, 100.0, 5.0),
            Triple(20.0, 10.0, 4.0),
            Triple(15.0, 5.0, 2.0),
            Triple(25.0, 10.0, 50.0),
        )
        for ((cx, cy, r) in cases) {
            assertEquals(
                "center=($cx,$cy) r=$r",
                s.intersectsCircle(cx, cy, r),
                s.erasedBy(cx, cy, r) != null,
            )
        }
    }

    private fun straight(x0: Double, x1: Double): Stroke =
        Stroke(Tool.HIGHLIGHTER, ToolConfig(), listOf(Sample(x0, 0.0, 1.0), Sample(x1, 0.0, 1.0)), straight = true)

    @Test fun aStraightLineLosesOnlyTheMiddle() {
        val frags = straight(0.0, 100.0).erasedBy(50.0, 0.0, 10.0)!!
        assertEquals(2, frags.size)
        assertEquals(listOf(0.0, 40.0), frags[0].samples.map { it.x })
        assertEquals(listOf(60.0, 100.0), frags[1].samples.map { it.x })
        assertTrue(frags.all { it.straight && it.tool == Tool.HIGHLIGHTER })
    }

    @Test fun aStraightLineTrimsAtAnEnd() {
        val frags = straight(0.0, 100.0).erasedBy(100.0, 0.0, 30.0)!!
        assertEquals(1, frags.size)
        assertEquals(listOf(0.0, 70.0), frags[0].samples.map { it.x })
    }

    @Test fun aStraightLineMissedOrSwallowed() {
        assertNull(straight(0.0, 100.0).erasedBy(50.0, 20.0, 10.0))
        assertTrue(straight(0.0, 10.0).erasedBy(5.0, 0.0, 20.0)!!.isEmpty())
    }
}
