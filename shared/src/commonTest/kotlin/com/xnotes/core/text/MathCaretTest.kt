package com.xnotes.core.text

import com.xnotes.core.testkit.assertEquals
import com.xnotes.core.testkit.assertFalse
import com.xnotes.core.testkit.assertNull
import com.xnotes.core.testkit.assertTrue
import kotlin.test.Test

class MathCaretTest {

    private val para = Paragraph(
        mutableListOf(
            Run("x^2", CharStyle(math = true)),
            Run("moretext", CharStyle.DEFAULT),
        ),
    )

    private fun arrow(p: Paragraph, from: Int, delta: Int, presses: Int): List<Pair<Int, Int>> {
        var off = from
        var held = -1
        val out = mutableListOf<Pair<Int, Int>>()
        val last = p.runs.sumOf { it.text.length }
        repeat(presses) {
            val exit = MathCaret.exitAt(p, off, delta, held)
            val edge = MathCaret.edgeAt(p, off, delta)
            when {
                exit >= 0 -> held = -1
                edge >= 0 && held != edge -> held = edge
                else -> {
                    off = (off + delta).coerceIn(0, last)
                    if (!MathCaret.holds(p, off, held)) held = -1
                }
            }
            out += off to MathCaret.revealed(p, off, held)
        }
        return out
    }

    private fun arrowLeft(from: Int, presses: Int) = arrow(para, from, -1, presses)

    @Test
    fun arrowingLeftStopsAtTheFormulaEdgeBeforeEnteringIt() {
        assertEquals(
            listOf(3 to -1, 3 to 0, 2 to 0, 1 to 0, 0 to 0),
            arrowLeft(from = 4, presses = 5),
        )
    }

    @Test
    fun theSecondPressOpensTheSourceWithoutMovingTheCaret() {
        val steps = arrowLeft(from = 4, presses = 2)
        assertEquals(3, steps[0].first)
        assertEquals(3, steps[1].first)
        assertEquals(-1, steps[0].second)
        assertEquals(0, steps[1].second)
    }

    @Test
    fun walkingOffTheFarEdgeReleasesTheFormula() {
        val before = Paragraph(
            mutableListOf(Run("ab"), Run("x^2", CharStyle(math = true)), Run("cd")),
        )
        assertTrue(MathCaret.holds(before, 2, 2))
        assertFalse(MathCaret.holds(before, 1, 2))
        assertEquals(-1, MathCaret.revealed(before, 1, -1))
    }

    @Test
    fun movingRightEntersAtTheFormulasStartInstead() {
        val before = Paragraph(
            mutableListOf(Run("ab"), Run("x^2", CharStyle(math = true)), Run("cd")),
        )
        assertEquals(2, MathCaret.edgeAt(before, 2, 1))
        assertEquals(-1, MathCaret.edgeAt(before, 2, -1))
        assertEquals(2, MathCaret.edgeAt(before, 5, -1))
        assertEquals(-1, MathCaret.edgeAt(before, 5, 1))
    }

    @Test
    fun anEdgeIsNotWithinTheFormulaOnItsOwn() {
        assertEquals(-1, MathCaret.within(para, 0))
        assertEquals(-1, MathCaret.within(para, 3))
        assertEquals(0, MathCaret.within(para, 1))
        assertEquals(0, MathCaret.within(para, 2))
    }

    @Test
    fun typingAtAHeldEdgeGoesIntoTheLatex() {
        assertTrue(MathCaret.heldStyle(para, 3, 0)!!.math)
        assertNull(MathCaret.heldStyle(para, 3, -1))
        assertNull(MathCaret.heldStyle(para, 4, 0))
    }

    @Test
    fun aHoldOnlyEverCoversItsOwnFormula() {
        val two = Paragraph(
            mutableListOf(
                Run("a", CharStyle(math = true)),
                Run(" and ", CharStyle.DEFAULT),
                Run("b", CharStyle(math = true)),
            ),
        )
        assertTrue(MathCaret.holds(two, 1, 0))
        assertFalse(MathCaret.holds(two, 6, 0))
        assertEquals(6, MathCaret.revealed(two, 6, 6))
        assertEquals(-1, MathCaret.revealed(two, 6, 0))
    }

    @Test
    fun aParagraphWithNoFormulasNeverHoldsAnything() {
        val plain = Paragraph(mutableListOf(Run("just words")))
        assertEquals(-1, MathCaret.within(plain, 4))
        assertEquals(-1, MathCaret.edgeAt(plain, 4, -1))
        assertEquals(-1, MathCaret.revealed(plain, 4, 0))
        assertFalse(MathCaret.holds(plain, 4, 0))
        assertNull(MathCaret.heldStyle(plain, 4, 0))
    }

    @Test
    fun steppingOutOfTheSourceCostsThePressThatSteppingInDid() {
        val mid = Paragraph(
            mutableListOf(Run("ab"), Run("x^2", CharStyle(math = true)), Run("cd")),
        )
        assertEquals(
            listOf(5 to -1, 5 to 2, 4 to 2, 3 to 2, 2 to 2, 2 to -1, 1 to -1),
            arrow(mid, from = 6, delta = -1, presses = 7),
        )
    }

    @Test
    fun leavingToTheRightWorksTheSameWayRound() {
        val mid = Paragraph(
            mutableListOf(Run("ab"), Run("x^2", CharStyle(math = true)), Run("cd")),
        )
        assertEquals(
            listOf(2 to 2, 3 to 2, 4 to 2, 5 to 2, 5 to -1, 6 to -1),
            arrow(mid, from = 2, delta = 1, presses = 6),
        )
    }

    @Test
    fun theFarEdgeReleasesAndTheNearEdgeDoesNot() {
        val mid = Paragraph(
            mutableListOf(Run("ab"), Run("x^2", CharStyle(math = true)), Run("cd")),
        )
        assertEquals(2, MathCaret.exitAt(mid, 2, -1, held = 2))
        assertEquals(-1, MathCaret.exitAt(mid, 2, 1, held = 2))
        assertEquals(2, MathCaret.exitAt(mid, 5, 1, held = 2))
        assertEquals(-1, MathCaret.exitAt(mid, 5, -1, held = 2))
        assertEquals(-1, MathCaret.exitAt(mid, 2, -1, held = -1))
    }

    @Test
    fun adjacentFormulasAreLeftAndEnteredOneAtATime() {
        val two = Paragraph(
            mutableListOf(
                Run("a", CharStyle(math = true)),
                Run("b", CharStyle(math = true)),
            ),
        )
        assertEquals(
            listOf(0 to 0, 1 to 0, 1 to -1, 1 to 1, 2 to 1, 2 to -1),
            arrow(two, from = 0, delta = 1, presses = 6),
        )
    }

    private fun backspace(p: Paragraph, from: Int, presses: Int): List<Pair<String, Int>> {
        val flow = TextFlow().apply { paragraphs.add(p) }
        var off = from
        var held = -1
        val out = mutableListOf<Pair<String, Int>>()
        repeat(presses) {
            val edge = MathCaret.edgeAt(p, off, -1)
            if (edge >= 0 && held != edge) {
                held = edge
            } else if (off > 0) {
                FlowEditor(flow).deleteRange(FlowRange(FlowPos(0, off - 1), FlowPos(0, off)))
                off--
                if (!MathCaret.holds(p, off, held)) held = -1
            }
            out += p.plainText() to MathCaret.revealed(p, off, held)
        }
        return out
    }

    @Test
    fun theFirstBackspaceOpensTheFormulaAndDeletesNothing() {
        val p = Paragraph(mutableListOf(Run("x^2", CharStyle(math = true))))
        val steps = backspace(p, from = 3, presses = 3)
        assertEquals("x^2" to 0, steps[0])
        assertEquals("x^" to 0, steps[1])
        assertEquals("x" to 0, steps[2])
    }

    @Test
    fun backspaceBesideAFormulaStillDeletesTheOrdinaryTextFirst() {
        val p = Paragraph(
            mutableListOf(Run("x^2", CharStyle(math = true)), Run("ab", CharStyle.DEFAULT)),
        )
        val steps = backspace(p, from = 5, presses = 3)
        assertEquals("x^2a" to -1, steps[0])
        assertEquals("x^2" to -1, steps[1])
        assertEquals("x^2" to 0, steps[2])
    }

    @Test
    fun forwardDeleteEntersAtTheStartTheWayBackspaceEntersAtTheEnd() {
        val p = Paragraph(
            mutableListOf(Run("ab"), Run("x^2", CharStyle(math = true))),
        )
        assertEquals(2, MathCaret.edgeAt(p, 2, 1))
        assertEquals(-1, MathCaret.edgeAt(p, 2, -1))
    }

    @Test
    fun aCaretLeftBehindAShrunkenFormulaIsNotOnItAnyMore() {
        val shrunk = Paragraph(mutableListOf(Run("x^", CharStyle(math = true))))
        assertFalse(MathCaret.holds(shrunk, 3, 0))
        assertEquals(-1, MathCaret.revealed(shrunk, 3, 0))
        assertTrue(MathCaret.holds(shrunk, 2, 0))
        assertEquals(0, MathCaret.revealed(shrunk, 2, 0))
    }

    @Test
    fun deletingTheLastOfTheLatexLetsTheFormulaGo() {
        val gone = Paragraph(mutableListOf(Run("after", CharStyle.DEFAULT)))
        assertFalse(MathCaret.holds(gone, 0, 0))
        assertEquals(-1, MathCaret.revealed(gone, 0, 0))
        assertNull(MathCaret.heldStyle(gone, 0, 0))
    }

}
