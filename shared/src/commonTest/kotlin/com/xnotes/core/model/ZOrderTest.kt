package com.xnotes.core.model

import com.xnotes.core.geometry.Rect
import com.xnotes.core.testkit.assertEquals
import kotlin.test.Test

class ZOrderTest {

    private class Box(val name: String, val rect: Rect) {
        override fun toString() = name
    }

    private fun box(name: String, x: Double) = Box(name, Rect(x, 0.0, 10.0, 10.0))

    private fun arrange(all: List<Box>, picked: Set<String>, how: Arrange): String =
        arrangeOrder(all, { it.name in picked }, how) { it.rect }.joinToString("") { it.name }

    private val a = box("a", 0.0)
    private val b = box("b", 100.0)
    private val c = box("c", 5.0)
    private val d = box("d", 8.0)
    private val stack = listOf(a, b, c, d)

    @Test fun frontAndBackMoveTheWholeSelection() {
        assertEquals("bcda", arrange(stack, setOf("a"), Arrange.FRONT))
        assertEquals("dabc", arrange(stack, setOf("d"), Arrange.BACK))
        assertEquals("bdac", arrange(stack, setOf("a", "c"), Arrange.FRONT))
        assertEquals("acbd", arrange(stack, setOf("c", "a"), Arrange.BACK))
    }

    @Test fun forwardSkipsWhatItDoesNotTouch() {
        assertEquals("bcad", arrange(stack, setOf("a"), Arrange.FORWARD))
        assertEquals("bcda", arrange(listOf(b, c, a, d), setOf("a"), Arrange.FORWARD))
    }

    @Test fun backwardSkipsWhatItDoesNotTouch() {
        assertEquals("adcb", arrange(listOf(a, c, b, d), setOf("d"), Arrange.BACKWARD))
        assertEquals("dacb", arrange(listOf(a, d, c, b), setOf("d"), Arrange.BACKWARD))
    }

    @Test fun nothingToPassLeavesTheOrderAlone() {
        assertEquals("abcd", arrange(stack, setOf("d"), Arrange.FORWARD))
        assertEquals("abcd", arrange(stack, setOf("a"), Arrange.BACKWARD))
        assertEquals("abcd", arrange(stack, setOf("b"), Arrange.FORWARD))
        assertEquals("abcd", arrange(stack, emptySet(), Arrange.FRONT))
    }

    @Test fun aSelectionStepsAsABlockKeepingItsOrder() {
        assertEquals("cabd", arrange(stack, setOf("a", "b"), Arrange.FORWARD))
        assertEquals("cdab", arrange(stack, setOf("c", "d"), Arrange.BACKWARD))
    }

    @Test fun pickedItemsAlreadyPastTheOneToPassStayPut() {
        assertEquals("bcad", arrange(stack, setOf("a", "d"), Arrange.FORWARD))
    }
}
