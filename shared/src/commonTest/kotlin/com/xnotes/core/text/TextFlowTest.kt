package com.xnotes.core.text

import com.xnotes.core.model.Rgba
import com.xnotes.core.testkit.assertEquals
import com.xnotes.core.testkit.assertFalse
import com.xnotes.core.testkit.assertNotSame
import com.xnotes.core.testkit.assertNull
import com.xnotes.core.testkit.assertTrue
import kotlin.test.Test

class TextFlowTest {

    private fun flowOf(vararg lines: String): TextFlow = TextFlow().apply {
        lines.forEach { paragraphs.add(Paragraph(mutableListOf(Run(it)))) }
    }

    @Test
    fun plainTextJoinsParagraphsWithNewlines() {
        assertEquals("one\ntwo\n", flowOf("one", "two", "").plainText())
        assertEquals("", TextFlow().plainText())
    }

    @Test
    fun globalOffsetRoundTripsThroughEveryPosition() {
        val flow = flowOf("ab", "", "cde")
        val text = flow.plainText()
        for (g in 0..text.length) {
            val pos = flow.posAtGlobal(g)
            assertEquals("global $g", g, flow.globalOffset(pos))
        }
        assertEquals(FlowPos(0, 0), flow.posAtGlobal(0))
        assertEquals(FlowPos(1, 0), flow.posAtGlobal(3))
        assertEquals(FlowPos(2, 3), flow.posAtGlobal(999))
        assertEquals(FlowPos(2, 3), flow.endPos())
    }

    @Test
    fun emptinessIgnoresASingleDefaultBlankParagraph() {
        assertTrue(TextFlow().isEmpty)
        assertTrue(flowOf("").isEmpty)
        assertFalse(flowOf("x").isEmpty)
        assertFalse(flowOf("", "").isEmpty)
        val styledBlank = TextFlow().apply {
            paragraphs.add(Paragraph(list = ListKind.BULLET))
        }
        assertFalse(styledBlank.isEmpty)
    }

    @Test
    fun deepCopyIsIndependent() {
        val flow = flowOf("hello")
        flow.paragraphs[0].runs[0].style = CharStyle(bold = true, color = Rgba(1, 2, 3, 255))
        flow.paragraphs[0].align = ParaAlign.CENTER
        val copy = flow.deepCopy()
        assertNotSame(flow.paragraphs[0], copy.paragraphs[0])
        assertNotSame(flow.paragraphs[0].runs[0], copy.paragraphs[0].runs[0])
        copy.paragraphs[0].runs[0].text = "changed"
        copy.paragraphs.add(Paragraph())
        assertEquals("hello", flow.paragraphs[0].plainText())
        assertEquals(1, flow.paragraphs.size)
        assertEquals(ParaAlign.CENTER, copy.paragraphs[0].align)
        assertEquals(CharStyle(bold = true, color = Rgba(1, 2, 3, 255)), copy.paragraphs[0].runs[0].style)
    }

    @Test
    fun wordBoundaryWalksForwardAcrossWordsPunctuationAndParagraphs() {
        val flow = flowOf("foo bar.baz", "next")
        fun fwd(g: Int) = flow.globalOffset(wordBoundary(flow, flow.posAtGlobal(g), forward = true))
        assertEquals(3, fwd(0))
        assertEquals(7, fwd(3))
        assertEquals(8, fwd(7))
        assertEquals(11, fwd(8))
        assertEquals(16, fwd(11))
        assertEquals(16, fwd(16))
    }

    @Test
    fun wordBoundaryWalksBackwardAcrossWordsPunctuationAndParagraphs() {
        val flow = flowOf("foo bar.baz", "next")
        fun back(g: Int) = flow.globalOffset(wordBoundary(flow, flow.posAtGlobal(g), forward = false))
        assertEquals(12, back(16))
        assertEquals(8, back(12))
        assertEquals(7, back(8))
        assertEquals(4, back(7))
        assertEquals(0, back(4))
        assertEquals(0, back(0))
    }

    @Test
    fun rangeNormalizationOrdersEndpoints() {
        val a = FlowPos(0, 2)
        val b = FlowPos(1, 0)
        assertEquals(FlowRange(a, b), FlowRange(b, a).normalized())
        assertTrue(FlowRange.caret(a).collapsed)
        assertTrue(a < b)
    }

    @Test
    fun everyHeadingLevelIsBiggerThanTheNextAndBiggerThanBody() {
        val body = TextFlow.DEFAULT_SIZE_PT
        val sizes = (1..Paragraph.MAX_HEADING).map { Paragraph.headingSizePt(it, body) }
        for (i in 0 until sizes.size - 1) {
            assertTrue("h${i + 1} vs h${i + 2}", sizes[i] > sizes[i + 1])
        }
        assertTrue(sizes.last() > body)
        assertEquals(2.0 * body, sizes.first(), 1e-9)
    }

    @Test
    fun factorySizeIsInverselyProportionalToTheScreensShorterSide() {
        assertEquals(12.0, FlowDefaults.sizeForScreen(1440 * 160 / 280.0), 0.0)
        assertEquals(24.0, FlowDefaults.sizeForScreen(1080 * 160 / 420.0), 0.0)
        assertEquals(8.0, FlowDefaults.sizeForScreen(823.0 * 1.5), 0.0)
        assertEquals(6.0, FlowDefaults.sizeForScreen(5000.0), 0.0)
        assertEquals(36.0, FlowDefaults.sizeForScreen(100.0), 0.0)
        assertEquals(TextFlow.DEFAULT_SIZE_PT, FlowDefaults.sizeForScreen(0.0), 0.0)
    }

    @Test
    fun headingsAreBoldAndScaleWithTheFlowsBaseSize() {
        val flow = TextFlow().apply { defaultSizePt = 10.0 }
        val heading = Paragraph(headingLevel = 3)
        val small = heading.textSizePt(flow)
        flow.defaultSizePt = 20.0
        assertEquals(2.0, heading.textSizePt(flow) / small, 1e-9)
        assertEquals(20.0, Paragraph().textSizePt(flow), 0.0)
        assertTrue(Paragraph.HEADING_STYLE.bold)
        assertNull(Paragraph.HEADING_STYLE.sizePt)
    }
}
