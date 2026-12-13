package com.xnotes.core.text

import com.xnotes.core.FakeMathTypesetter
import com.xnotes.core.FakeRenderer
import com.xnotes.core.FakeTextMeasurer
import com.xnotes.core.geometry.Rect
import com.xnotes.core.pal.FontFace
import com.xnotes.core.pal.FontSpec
import com.xnotes.core.pal.LineMetrics
import com.xnotes.core.pal.TextFlags
import com.xnotes.core.pal.TextMeasurer
import com.xnotes.core.testkit.assertEquals
import com.xnotes.core.testkit.assertFalse
import com.xnotes.core.testkit.assertTrue
import kotlin.test.Test

class FlowMathLayoutTest {

    private val math = FakeMathTypesetter()

    private fun layout(t: FakeMathTypesetter? = math) = FlowLayout(FakeTextMeasurer(), t)

    private fun flowWith(para: Paragraph): TextFlow = TextFlow().apply { paragraphs.add(para) }

    private fun mathPara(latex: String) =
        Paragraph(mutableListOf(Run(latex, CharStyle(math = true))))

    private fun decosOf(flow: TextFlow, l: FlowLayout): List<Deco> {
        flow.margins = FlowMargins(0.0, 0.0, 0.0, 0.0)
        return l.layout(flow, listOf(PageBox(400.0, 200.0)), 150).pages[0].lines[0].decos
    }

    private fun paint(flow: TextFlow, l: FlowLayout): List<String> {
        flow.margins = FlowMargins(0.0, 0.0, 0.0, 0.0)
        val frame = l.layout(flow, listOf(PageBox(400.0, 200.0)), 150)
        val r = FakeRenderer()
        FlowPainter.paintPage(r, frame, 0, Rect(0.0, 0.0, 400.0, 200.0))
        return r.ops
    }

    @Test
    fun aDrawnFormulaGoesToThePainterWholeAndAsLatex() {
        val p = mathPara("a + b")
        val l = layout()
        val ops = paint(flowWith(p), l)
        assertEquals(listOf("drawMath:a + b@0.0,36.0"), ops.filter { it.startsWith("drawMath:") })
        assertTrue(ops.none { it.startsWith("drawTextRun:") })
    }

    @Test
    fun aRevealedFormulaIsPaintedAsTheTextItIs() {
        val p = mathPara("a + b")
        val l = layout()
        l.revealedMath = { 0 }
        val ops = paint(flowWith(p), l)
        assertTrue(ops.none { it.startsWith("drawMath:") })
        assertTrue(ops.any { it.startsWith("drawTextRun:a@") })
        assertTrue(ops.any { it.startsWith("drawTextRun:b@") })
    }

    @Test
    fun aFormulaMeasuresAsOneBoxNotAsItsCharacters() {
        val p = mathPara("x^2")
        val lines = layout().breakLines(flowWith(p), p, 1000.0)
        assertEquals(1, lines.size)
        assertEquals(43.2, lines[0].width, 1e-9)
    }

    @Test
    fun aFormulaNeverBreaksApartEvenWithSpacesInIt() {
        val p = mathPara("a + b")
        val lines = layout().breakLines(flowWith(p), p, 40.0)
        assertEquals(1, lines.size)
        assertEquals(0, lines[0].startChar)
        assertEquals(5, lines[0].endChar)
        assertEquals(72.0, lines[0].width, 1e-9)
    }

    @Test
    fun aFormulaStillLetsTheTextAroundItWrap() {
        val p = Paragraph(mutableListOf(Run("aaa ", CharStyle.DEFAULT), Run("x^2", CharStyle(math = true))))
        val lines = layout().breakLines(flowWith(p), p, 50.0)
        assertEquals(2, lines.size)
        assertEquals(4, lines[1].startChar)
        assertEquals(43.2, lines[1].width, 1e-9)
    }

    @Test
    fun aTallFormulaRaisesTheLineItSitsOn() {
        val p = mathPara("x^2")
        val lines = layout().breakLines(flowWith(p), p, 1000.0)
        assertEquals(36.0, lines[0].ascent, 1e-9)
        assertTrue(lines[0].ascent > FakeTextMeasurer().metrics(resolveFont(TextFlow(), p, CharStyle.DEFAULT)).ascent)
    }

    @Test
    fun theCaretInsideAFormulaBringsItsSourceBack() {
        val p = mathPara("a + b")
        val l = layout()
        l.revealedMath = { 0 }
        val lines = l.breakLines(flowWith(p), p, 1000.0)
        assertEquals(36.0, lines[0].width, 1e-9)
        assertEquals(2, lines[0].spaceCount)
    }

    @Test
    fun revealingAndHidingReshapesTheSameParagraph() {
        val p = mathPara("a + b")
        val l = layout()
        var revealed = false
        l.revealedMath = { if (revealed) 0 else -1 }
        val flow = flowWith(p)
        assertEquals(72.0, l.breakLines(flow, p, 1000.0)[0].width, 1e-9)
        revealed = true
        assertEquals(36.0, l.breakLines(flow, p, 1000.0)[0].width, 1e-9)
        revealed = false
        assertEquals(72.0, l.breakLines(flow, p, 1000.0)[0].width, 1e-9)
    }

    @Test
    fun aFormulaTheTypesetterRejectsStaysReadableAsItsSource() {
        val p = mathPara("\\nope")
        val lines = FlowLayout(FakeTextMeasurer(), FakeMathTypesetter(rejects = setOf("\\nope")))
            .breakLines(flowWith(p), p, 1000.0)
        assertEquals(36.0, lines[0].width, 1e-9)
    }

    @Test
    fun withNoTypesetterAtAllMathRunsAreOrdinaryText() {
        val p = mathPara("x^2")
        val lines = FlowLayout(FakeTextMeasurer()).breakLines(flowWith(p), p, 1000.0)
        assertEquals(21.6, lines[0].width, 1e-9)
    }
    @Test
    fun aDisplayEquationIsSetLargerThanTheInlineOne() {
        val inline = mathPara("x^2")
        val display = Paragraph(mutableListOf(Run("x^2", CharStyle(math = true, mathDisplay = true))))
        val a = layout().breakLines(flowWith(inline), inline, 1000.0)[0]
        val b = layout().breakLines(flowWith(display), display, 1000.0)[0]
        assertTrue(b.width > a.width)
        assertTrue(b.ascent > a.ascent)
    }

    @Test
    fun thePainterIsToldWhichFormItIs() {
        val display = Paragraph(mutableListOf(Run("x^2", CharStyle(math = true, mathDisplay = true))))
        val ops = paint(flowWith(display), layout())
        assertTrue(ops.any { it.startsWith("drawMathDisplay:x^2@") })
    }

    @Test
    fun aDrawnFormulaNeedsNoChipBecauseItLooksLikeAFormula() {
        val p = mathPara("x^2")
        assertTrue(decosOf(flowWith(p), layout()).isEmpty())
    }

    @Test
    fun aRevealedFormulaIsChippedSoItCannotReadAsProse() {
        val p = mathPara("x^2")
        val l = layout()
        l.revealedMath = { 0 }
        val deco = decosOf(flowWith(p), l).single()
        assertEquals(MathShow.SOURCE, deco.math)
    }

    @Test
    fun latexTheTypesetterRefusesIsMarkedBrokenNotMerelyOpened() {
        val p = mathPara("\\frac{")
        val l = FlowLayout(FakeTextMeasurer(), FakeMathTypesetter(rejects = setOf("\\frac{")))
        val deco = decosOf(flowWith(p), l).single()
        assertEquals(MathShow.ERROR, deco.math)
    }

    @Test
    fun aTypesetterThatIsNotReadyYetBreaksNothing() {
        val p = mathPara("x^2")
        val l = FlowLayout(FakeTextMeasurer(), FakeMathTypesetter(ready = false))
        assertEquals(MathShow.SOURCE, decosOf(flowWith(p), l).single().math)
    }

    @Test
    fun revealedSourceSetsInTheMonoFace() {
        val flow = TextFlow()
        val p = mathPara("x^2")
        assertEquals(flow.monoFace, resolveFont(flow, p, CharStyle(math = true)).face)
        assertEquals(flow.defaultFace, resolveFont(flow, p, CharStyle.DEFAULT).face)
    }

    private fun styleTypedAt(para: Paragraph, offset: Int): CharStyle {
        val flow = flowWith(para)
        FlowEditor(flow).replaceRange(FlowRange.caret(FlowPos(0, offset)), "Z")
        return flow.paragraphs[0].runs.first { "Z" in it.text }.style
    }

    private fun revealAt(para: Paragraph, offset: Int): Int {
        var at = 0
        for (run in para.runs) {
            val end = at + run.text.length
            if (run.style.math && offset > at && offset < end) return at
            at = end
        }
        return -1
    }

    @Test
    fun theOffsetJustPastAFormulaIsOutsideIt() {
        val p = mathPara("x^2")
        assertEquals(-1, revealAt(p, 3))
        assertFalse(styleTypedAt(mathPara("x^2"), 3).math)
    }

    @Test
    fun typingACharacterAndDeletingItLeavesTheFormulaDrawn() {
        val flow = TextFlow()
        val ed = FlowEditor(flow)
        ed.replaceRange(FlowRange.caret(FlowPos.START), "x^2", CharStyle(math = true))
        ed.replaceRange(FlowRange.caret(FlowPos(0, 3)), "c")
        assertEquals(2, flow.paragraphs[0].runs.size)
        ed.deleteRange(FlowRange(FlowPos(0, 3), FlowPos(0, 4)))
        val p = flow.paragraphs[0]
        assertEquals("x^2", p.runs.single().text)
        assertEquals(-1, revealAt(p, 3))
    }

    @Test
    fun theOffsetInsideAFormulaIsInsideIt() {
        val p = mathPara("x^2")
        assertEquals(0, revealAt(p, 2))
        assertTrue(styleTypedAt(mathPara("x^2"), 2).math)
    }

    @Test
    fun theOpeningEdgeOfAFormulaBelongsToWhatComesBefore() {
        val p = mathPara("x^2")
        assertEquals(-1, revealAt(p, 0))
        assertFalse(styleTypedAt(mathPara("x^2"), 0).math)
    }

    @Test
    fun aTapAnywhereInsideADrawnFormulaOpensIt() {
        val p = mathPara("x^2")
        flowWith(p).let { flow ->
            flow.margins = FlowMargins(0.0, 0.0, 0.0, 0.0)
            val line = layout().layout(flow, listOf(PageBox(400.0, 200.0)), 150).pages[0].lines[0]
            assertEquals(1, line.offsetAt(5.0))
            assertEquals(1, line.offsetAt(40.0))
            assertEquals(0, line.offsetAt(0.0))
        }
    }

    @Test
    fun revealingChangesTheWholeLaidOutFrameNotJustTheLineBreaks() {
        val p = mathPara("a + b")
        val l = layout()
        val flow = flowWith(p)
        flow.margins = FlowMargins(0.0, 0.0, 0.0, 0.0)
        val boxes = listOf(PageBox(400.0, 200.0))
        var revealed = false
        l.revealedMath = { if (revealed) 0 else -1 }

        val drawn = l.layout(flow, boxes, 150).pages[0].lines[0]
        assertEquals(1, drawn.segs.count { it.math })
        assertTrue(drawn.decos.isEmpty())

        revealed = true
        val opened = l.layout(flow, boxes, 150).pages[0].lines[0]
        assertTrue(opened.segs.none { it.math })
        assertEquals(MathShow.SOURCE, opened.decos.single().math)
        assertTrue(opened.xs.last() < drawn.xs.last())
    }

    private val shortMath = FakeMathTypesetter(tall = 0.5)

    @Test
    fun aFormulaShorterThanTextStillSitsOnTheTextBaseline() {
        val l = FlowLayout(FakeTextMeasurer(), shortMath)
        val alone = mathPara("x^2")
        val withText = Paragraph(
            mutableListOf(Run("x^2", CharStyle(math = true)), Run(" a", CharStyle.DEFAULT)),
        )
        val a = l.breakLines(flowWith(alone), alone, 1000.0)[0]
        val b = l.breakLines(flowWith(withText), withText, 1000.0)[0]
        assertEquals(12.0, a.ascent, 1e-9)
        assertEquals(b.ascent, a.ascent, 1e-9)
        assertEquals(b.descent, a.descent, 1e-9)
    }

    @Test
    fun typingBesideAShortFormulaDoesNotMoveIt() {
        val l = FlowLayout(FakeTextMeasurer(), shortMath)
        val before = mathPara("x^2")
        val after = Paragraph(
            mutableListOf(Run("x^2", CharStyle(math = true)), Run(" ", CharStyle.DEFAULT)),
        )
        assertEquals(
            l.layout(flowWith(before).also { it.margins = FlowMargins(0.0, 0.0, 0.0, 0.0) }, listOf(PageBox(400.0, 200.0)), 150)
                .pages[0].lines[0].baseline,
            l.layout(flowWith(after).also { it.margins = FlowMargins(0.0, 0.0, 0.0, 0.0) }, listOf(PageBox(400.0, 200.0)), 150)
                .pages[0].lines[0].baseline,
            1e-9,
        )
    }

    @Test
    fun aFormulaTallerThanTextStillGrowsItsLine() {
        val p = mathPara("x^2")
        assertEquals(36.0, layout().breakLines(flowWith(p), p, 1000.0)[0].ascent, 1e-9)
    }

    private class TwoFaceMeasurer : TextMeasurer {
        override fun measure(text: String, font: FontSpec, wrapWidth: Double, flags: TextFlags): Rect =
            Rect(0.0, 0.0, wrapWidth, lineHeight(font))

        override fun lineHeight(font: FontSpec): Double = metrics(font).height

        override fun metrics(font: FontSpec): LineMetrics = LineMetrics(
            ascent = font.pointSize * (if (font.face == FontFace.MONO) 0.8 else 1.0),
            descent = font.pointSize * 0.3,
        )

        override fun advances(text: String, font: FontSpec): DoubleArray =
            DoubleArray(text.length) { font.pointSize * FakeTextMeasurer.ADVANCE_PER_POINT }
    }

    @Test
    fun theRoomAFormulaAsksForIsMeasuredInTheProseFace() {
        val l = FlowLayout(TwoFaceMeasurer(), FakeMathTypesetter(tall = 0.5))
        val alone = mathPara("x^2")
        val withText = Paragraph(
            mutableListOf(Run("x^2", CharStyle(math = true)), Run(" a", CharStyle.DEFAULT)),
        )
        val a = l.breakLines(flowWith(alone), alone, 1000.0)[0]
        val b = l.breakLines(flowWith(withText), withText, 1000.0)[0]
        assertEquals(12.0, a.ascent, 1e-9)
        assertEquals(b.ascent, a.ascent, 1e-9)
    }

    private fun lineOfPara(p: Paragraph, l: FlowLayout, width: Double = 400.0): PlacedLine {
        val flow = flowWith(p)
        flow.margins = FlowMargins(0.0, 0.0, 0.0, 0.0)
        return l.layout(flow, listOf(PageBox(width, 200.0)), 150).pages[0].lines[0]
    }

    private fun displayPara(latex: String) =
        Paragraph(mutableListOf(Run(latex, CharStyle(math = true, mathDisplay = true))))

    @Test
    fun aDisplayEquationAloneOnItsLineIsCentredWithoutAnyAlignmentSet() {
        val p = displayPara("x^2")
        assertEquals(ParaAlign.LEFT, p.align)
        val line = lineOfPara(p, layout())
        assertEquals((400.0 - 64.8) / 2.0, line.xs.first(), 1e-9)
    }

    @Test
    fun anInlineFormulaAloneOnItsLineIsNotCentred() {
        val line = lineOfPara(mathPara("x^2"), layout())
        assertEquals(0.0, line.xs.first(), 1e-9)
    }

    @Test
    fun aDisplayEquationWithTextBesideItStaysWhereItIs() {
        val p = Paragraph(
            mutableListOf(
                Run("see ", CharStyle.DEFAULT),
                Run("x^2", CharStyle(math = true, mathDisplay = true)),
            ),
        )
        assertEquals(0.0, lineOfPara(p, layout()).xs.first(), 1e-9)
    }

    @Test
    fun anAlignmentTheUserChoseStillWins() {
        val p = displayPara("x^2").also { it.align = ParaAlign.RIGHT }
        assertEquals(400.0 - 64.8, lineOfPara(p, layout()).xs.first(), 1e-9)
    }

    @Test
    fun aRevealedDisplayEquationIsNotCentredBecauseItIsSourceNow() {
        val p = displayPara("x^2")
        val l = layout()
        l.revealedMath = { 0 }
        assertEquals(0.0, lineOfPara(p, l).xs.first(), 1e-9)
    }

    private fun frameOf(p: Paragraph, width: Double = 400.0): FlowFrame {
        val flow = flowWith(p)
        flow.margins = FlowMargins(0.0, 0.0, 0.0, 0.0)
        return layout().layout(flow, listOf(PageBox(width, 200.0)), 150)
    }

    @Test
    fun aFormulaWiderThanTheColumnWidensWhatTheExportCropsTo() {
        val frame = frameOf(mathPara("x".repeat(40)))
        val line = frame.pages[0].lines[0]
        assertTrue(line.xs.last() > 400.0)
        assertTrue(frame.pageFlowBounds(0)!!.right >= line.xs.last())
    }

    @Test
    fun textThatFitsStillCropsToTheColumn() {
        val frame = frameOf(Paragraph(mutableListOf(Run("hello", CharStyle.DEFAULT))))
        val bounds = frame.pageFlowBounds(0)!!
        val content = frame.pages[0].contentRect
        assertEquals(content.left - FlowPainter.CODE_PAD, bounds.left, 1e-9)
        assertEquals(content.w + 2 * FlowPainter.CODE_PAD, bounds.w, 1e-9)
    }

}
