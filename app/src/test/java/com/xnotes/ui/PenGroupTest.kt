package com.xnotes.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import com.xnotes.settings.ToolbarPosition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PenGroupTest {
    @Test fun allSixPensPointInwardAtEveryEdge() {
        for (edge in ToolbarPosition.entries) {
            val points = List(6) { penFanOffset(it, 6, edge, 100f) }
            for (point in points) {
                assertEquals(100f, point.getDistance(), 0.001f)
                assertTrue(when (edge) {
                    ToolbarPosition.TOP -> point.y > 0
                    ToolbarPosition.BOTTOM -> point.y < 0
                    ToolbarPosition.LEFT -> point.x > 0
                    ToolbarPosition.RIGHT -> point.x < 0
                })
            }
            assertTrue(points.zipWithNext().all { (a, b) -> (a - b).getDistance() > 50f })
        }
    }

    @Test fun hitTestChoosesNearestEvenBetweenOrBeyondIcons() {
        val centers = arrayOf<Offset?>(Offset(50f, 100f), Offset(100f, 100f), null)
        val origin = Offset(75f, 0f)
        assertEquals(0, penFanHit(Offset(55f, 100f), centers, origin, 30f))
        assertEquals(1, penFanHit(Offset(95f, 100f), centers, origin, 30f))
        assertEquals(0, penFanHit(Offset(74f, 50f), centers, origin, 30f))
        assertEquals(1, penFanHit(Offset(76f, 50f), centers, origin, 30f))
        assertEquals(1, penFanHit(Offset(150f, 200f), centers, origin, 30f))
    }

    @Test fun returningToLauncherCancelsAndUnmeasuredPensAreIgnored() {
        val origin = Offset(75f, 0f)
        val centers = arrayOf<Offset?>(Offset(50f, 100f), Offset(100f, 100f), null)
        assertNull(penFanHit(origin, centers, origin, 30f))
        assertNull(penFanHit(Offset(75f, 29f), centers, origin, 30f))
        assertNull(penFanHit(Offset(100f, 100f), arrayOfNulls(6), origin, 30f))
    }

    @Test fun popupFitsNearWindowEdges() {
        val window = IntSize(600, 400)
        val popup = IntSize(240, 140)
        val anchor = IntRect(550, 0, 592, 42)
        assertEquals(IntOffset(360, 42), PenFanPlacement(ToolbarPosition.TOP)
            .calculatePosition(anchor, window, LayoutDirection.Ltr, popup))
        assertEquals(IntOffset(310, 0), PenFanPlacement(ToolbarPosition.RIGHT)
            .calculatePosition(anchor, window, LayoutDirection.Rtl, popup))
        val bottom = IntRect(0, 358, 42, 400)
        assertEquals(IntOffset(0, 218), PenFanPlacement(ToolbarPosition.BOTTOM)
            .calculatePosition(bottom, window, LayoutDirection.Ltr, popup))
    }
}
