package com.xnotes.core.tabs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TabStripTest {

    private fun strip(vararg ids: Long): TabStrip = ids.fold(TabStrip()) { s, id -> s.open(id) }

    private fun paired(): TabStrip =
        TabStrip(order = listOf(1L, 5, 2, 3, 4), pairs = mapOf(1L to 5L), a = 1, b = 5, focusB = true)

    @Test fun openInsertsAfterTheCurrentTabAndShowsItAlone() {
        val s = strip(1, 2, 3).select(1).open(4)
        assertEquals(listOf(1L, 4, 2, 3), s.order)
        assertEquals(4L, s.a)
        assertNull(s.b)
        assertEquals(4L, s.current)
    }

    @Test fun openingAnOpenTabJumpsToIt() {
        val s = strip(1, 2, 3).open(1)
        assertEquals(listOf(1L, 2, 3), s.order)
        assertEquals(1L, s.current)
    }

    @Test fun openAfterAPairGoesAfterBothHalves() {
        val s = paired().open(9)
        assertEquals(listOf(1L, 5, 9, 2, 3, 4), s.order)
        assertFalse(s.split)
    }

    @Test fun tappingAnotherTabShowsItAloneAndThePairWaits() {
        val s = paired().select(3)
        assertEquals(3L, s.a)
        assertNull(s.b)
        assertEquals(mapOf(1L to 5L), s.pairs)
        assertEquals(listOf(listOf(1L, 5L), listOf(2L), listOf(3L), listOf(4L)), s.units())
    }

    @Test fun tappingAHalfBringsTheSplitBackFocusedOnIt() {
        val s = paired().select(3).select(1)
        assertEquals(1L, s.a)
        assertEquals(5L, s.b)
        assertFalse(s.focusB)
        val t = s.select(5)
        assertTrue(t.focusB)
        assertEquals(5L, t.current)
    }

    @Test fun closingAShownHalfLeavesItsMateAlone() {
        val s = paired().close(listOf(5L))
        assertEquals(1L, s.a)
        assertNull(s.b)
        assertTrue(s.pairs.isEmpty())
        assertEquals(listOf(1L, 2, 3, 4), s.order)
    }

    @Test fun closingTheShownTabShowsTheNextOrElseThePrevious() {
        val s = strip(1, 2, 3).select(2).close(listOf(2L))
        assertEquals(3L, s.current)
        val t = strip(1, 2, 3).select(3).close(listOf(3L))
        assertEquals(2L, t.current)
        val u = strip(1).close(listOf(1L))
        assertNull(u.current)
        assertTrue(u.order.isEmpty())
    }

    @Test fun closingAShownLoneTabNextToAPairShowsThePair() {
        val s = paired().select(2).close(listOf(2L))
        assertEquals(3L, s.current)
        val t = TabStrip(order = listOf(1L, 5, 2), pairs = mapOf(1L to 5L), a = 2).close(listOf(2L))
        assertEquals(1L, t.a)
        assertEquals(5L, t.b)
    }

    @Test fun closeOthersAndToTheRightCountPairsAsOne() {
        val s = paired()
        assertEquals(listOf(2L, 3, 4), s.othersThan(5))
        assertEquals(listOf(2L, 3, 4), s.rightOf(1))
        assertEquals(listOf(4L), s.rightOf(3))
        assertEquals(listOf(1L, 5, 2, 4), s.othersThan(3))
    }

    @Test fun joiningPairsWithTheTabOnScreen() {
        val s = strip(1, 2, 3).select(1).join(3, right = true)
        assertEquals(listOf(1L, 3, 2), s.order)
        assertEquals(mapOf(1L to 3L), s.pairs)
        assertEquals(1L, s.a)
        assertEquals(3L, s.b)
        assertTrue(s.focusB)
        val left = strip(1, 2, 3).select(1).join(3, right = false)
        assertEquals(listOf(3L, 1, 2), left.order)
        assertEquals(mapOf(3L to 1L), left.pairs)
        assertFalse(left.focusB)
    }

    @Test fun joiningTheTabOnScreenPairsItWithALoneNeighbour() {
        val s = strip(1, 2, 3).select(2).join(2, right = true)
        assertEquals(mapOf(3L to 2L), s.pairs)
        assertEquals(listOf(1L, 3, 2), s.order)
    }

    @Test fun joiningIntoAShownSplitReplacesThatSide() {
        val s = paired().join(3, right = true)
        assertEquals(listOf(1L, 3, 5, 2, 4), s.order)
        assertEquals(mapOf(1L to 3L), s.pairs)
        assertEquals(3L, s.current)
        val t = paired().join(3, right = false)
        assertEquals(listOf(3L, 5, 1, 2, 4), t.order)
        assertEquals(mapOf(3L to 5L), t.pairs)
        assertEquals(3L, t.current)
    }

    @Test fun joiningATabFromAnotherPairDissolvesThatPair() {
        val s = TabStrip(order = listOf(1L, 5, 2, 3), pairs = mapOf(1L to 5L, 2L to 3L), a = 1, b = 5).join(3, right = true)
        assertEquals(mapOf(1L to 3L), s.pairs)
        assertTrue(2L in s.order)
    }

    @Test fun besideJoinsAwayFromTheFocus() {
        val s = paired().beside(3)
        assertEquals(mapOf(3L to 5L), s.pairs)
        val t = paired().copy(focusB = false).beside(3)
        assertEquals(mapOf(1L to 3L), t.pairs)
    }

    @Test fun separatingLeavesTheMateOnScreenAlone() {
        val s = paired().separate(5)
        assertTrue(s.pairs.isEmpty())
        assertEquals(listOf(1L, 5, 2, 3, 4), s.order)
        assertEquals(1L, s.a)
        assertNull(s.b)
        val away = paired().select(3).separate(1)
        assertEquals(listOf(5L, 1, 2, 3, 4), away.order)
        assertEquals(3L, away.a)
    }

    @Test fun swappingSidesKeepsTheFocusOnItsTab() {
        val s = paired().swapSides(5)
        assertEquals(listOf(5L, 1, 2, 3, 4), s.order)
        assertEquals(mapOf(5L to 1L), s.pairs)
        assertEquals(5L, s.a)
        assertEquals(1L, s.b)
        assertEquals(5L, s.current)
    }

    @Test fun aPlainDragMovesAPairAsOne() {
        val s = paired().moveUnit(5, 2)
        assertEquals(listOf(2L, 3, 1, 5, 4), s.order)
        assertEquals(mapOf(1L to 5L), s.pairs)
        val t = paired().moveUnit(4, 0)
        assertEquals(listOf(4L, 1, 5, 2, 3), t.order)
    }

    @Test fun aHalfDroppedBackInPlaceCancels() {
        val s = paired()
        val (units, from) = s.withoutHalf(5)
        assertEquals(listOf(listOf(1L), listOf(2L), listOf(3L), listOf(4L)), units)
        assertEquals(1, from)
        assertEquals(s, s.detach(5, from))
    }

    @Test fun aHalfDroppedElsewhereBecomesItsOwnTab() {
        val s = paired().detach(5, 3)
        assertEquals(listOf(1L, 2, 3, 5, 4), s.order)
        assertTrue(s.pairs.isEmpty())
        assertEquals(1L, s.a)
        assertNull(s.b)
    }

    @Test fun leastRecentSkipsTheTabsOnScreen() {
        val s = strip(1, 2, 3, 4).select(2).select(1).select(4)
        assertEquals(listOf(3L, 2, 1), s.leastRecent())
    }

    @Test fun leavingEitherPaneKeepsAllTabSlotsInPlace() {
        val layout = StripLayout(start = 8f, gap = 4f, minW = 96f, maxW = 200f)
        val split = TabStrip(listOf(9L, 1, 5, 2, 3), mapOf(1L to 5L, 2L to 3L), a = 1, b = 5)
        for (width in listOf(430f, 720f, 1316f)) {
            fun slots(s: TabStrip): List<Triple<Long, Float, Float>> {
                val units = s.units()
                return layout.place(units, layout.widths(units, width)).tabs.map { Triple(it.id, it.x, it.w) }
            }
            for (remaining in split.shown) {
                val single = split.showAlone(remaining)
                assertEquals(listOf(remaining), single.shown)
                assertEquals(remaining, single.current)
                assertEquals(mapOf(2L to 3L), single.pairs)
                assertEquals(slots(split), slots(single))
            }
        }
    }

    @Test fun layoutUsesEqualWidthsWithinBounds() {
        val layout = StripLayout(start = 6f, gap = 4f, minW = 56f, maxW = 196f)
        val units = (1L..14L).map { listOf(it) }
        val w = layout.widths(units, 1316f)
        assertEquals(setOf(89f), w.values.toSet())
        assertTrue(layout.place(units, w).trackW <= 1316f)
        assertEquals(setOf(56f), layout.widths(units, 400f).values.toSet())
    }

    @Test fun pairsOccupyTwoSlotsForDrawingAndDragInsertion() {
        val layout = StripLayout(start = 6f, gap = 4f, minW = 56f, maxW = 196f)
        val units = listOf(listOf(1L, 5L), listOf(2L))
        val w = layout.widths(units, 1316f)
        assertEquals(196f, w.getValue(2L))
        val placed = layout.place(units, w)
        assertEquals(6f, placed.tabs[0].x)
        assertEquals(206f, placed.tabs[1].x)
        assertEquals(396f, placed.units[0].w)
        assertEquals(1, layout.insertionIndex(units, w, 416f))
        assertEquals(0, layout.insertionIndex(units, w, 20f))
        assertEquals(2, layout.insertionIndex(units, w, 600f))
    }
}
