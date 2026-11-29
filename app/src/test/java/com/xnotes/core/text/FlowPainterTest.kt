package com.xnotes.core.text

import com.xnotes.core.FakeMathTypesetter
import com.xnotes.core.FakeRenderer
import com.xnotes.core.FakeTextMeasurer
import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect
import com.xnotes.core.model.Rgba
import com.xnotes.core.pal.FontSpec
import com.xnotes.core.pal.Mark
import com.xnotes.core.pal.Renderer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FlowPainterTest {

    private val layout = FlowLayout(FakeTextMeasurer())

    private fun frameOf(flow: TextFlow): FlowFrame {
        flow.margins = FlowMargins(0.0, 0.0, 0.0, 0.0)
        return layout.layout(flow, listOf(PageBox(200.0, 100.0)), 150)
    }

    private fun paint(frame: FlowFrame, region: Rect = Rect(0.0, 0.0, 200.0, 100.0)): FakeRenderer {
        val r = FakeRenderer()
        FlowPainter.paintPage(r, frame, 0, region)
        return r
    }

    /** The recorded (x, baseline) of the drawTextRun op for [text], parsed tolerance-friendly. */
    private fun runAt(ops: List<String>, text: String): Pair<Double, Double> {
        val op = ops.first { it.startsWith("drawTextRun:$text@") }
        val (x, y) = op.substringAfter('@').split(',')
        return x.toDouble() to y.toDouble()
    }

    @Test
    fun drawsWordsAtTheirAdvancePositions() {
        val flow = TextFlow().apply { paragraphs.add(Paragraph(mutableListOf(Run("ab cd")))) }
        val ops = paint(frameOf(flow)).ops
        val (abX, abY) = runAt(ops, "ab")
        assertEquals(0.0, abX, 1e-9)
        assertEquals(12.0, abY, 1e-9)
        val (cdX, cdY) = runAt(ops, "cd")
        assertEquals(21.6, cdX, 1e-9)
        assertEquals(12.0, cdY, 1e-9)
    }

    @Test
    fun highlightPaintsUnderTextAndUnderlineOverIt() {
        val flow = TextFlow().apply {
            paragraphs.add(
                Paragraph(
                    mutableListOf(Run("hi", CharStyle(underline = true, highlight = Rgba(255, 255, 0, 255)))),
                ),
            )
        }
        val ops = paint(frameOf(flow)).ops
        assertEquals(listOf("fillRect", "drawTextRun:hi@0.0,12.0", "fillRect"), ops)
    }

    @Test
    fun codeLinesGetABackgroundChipFirst() {
        val flow = TextFlow().apply {
            paragraphs.add(Paragraph(mutableListOf(Run("x = 1")), codeLang = "python"))
        }
        val ops = paint(frameOf(flow)).ops
        assertEquals("fillRect", ops.first())
        assertTrue(ops.any { it.startsWith("drawTextRun:x@") })
    }

    @Test
    fun aCodeBlockPaintsOneSeamlessChip() {
        val flow = TextFlow().apply {
            paragraphs.add(Paragraph(mutableListOf(Run("a")), codeLang = "python"))
            paragraphs.add(Paragraph(mutableListOf(Run("b")), codeLang = "python"))
            paragraphs.add(Paragraph(mutableListOf(Run("plain"))))
            paragraphs.add(Paragraph(mutableListOf(Run("c")), codeLang = "python"))
        }
        val ops = paint(frameOf(flow)).ops
        // One rect for the two-line block, one for the separate single-line block.
        assertEquals(2, ops.count { it == "fillRect" })
    }

    @Test
    fun orderedMarkersDrawTheirMeasuredLabel() {
        val flow = TextFlow().apply {
            paragraphs.add(Paragraph(mutableListOf(Run("x")), list = ListKind.ORDERED))
        }
        val ops = paint(frameOf(flow)).ops
        assertEquals(15.6, runAt(ops, "1.").first, 1e-9)
        assertEquals(40.0, runAt(ops, "x").first, 1e-9)
    }

    @Test
    fun checkboxesStrokeTheBoxAndFillWhenChecked() {
        val unchecked = TextFlow().apply {
            paragraphs.add(Paragraph(mutableListOf(Run("todo")), list = ListKind.CHECK))
        }
        val ops1 = paint(frameOf(unchecked)).ops
        assertTrue(ops1.contains("strokeRect"))
        assertFalse(ops1.contains("fillRect"))

        val checked = TextFlow().apply {
            paragraphs.add(Paragraph(mutableListOf(Run("done")), list = ListKind.CHECK, checked = true))
        }
        val ops2 = paint(frameOf(checked)).ops
        assertTrue(ops2.contains("strokeRect"))
        assertTrue(ops2.contains("fillRect"))
    }

    @Test
    fun regionCullingSkipsLinesOutsideIt() {
        val flow = TextFlow().apply {
            paragraphs.add(Paragraph(mutableListOf(Run("one"))))
            paragraphs.add(Paragraph(mutableListOf(Run("two"))))
        }
        val ops = paint(frameOf(flow), Rect(0.0, 0.0, 200.0, 10.0)).ops
        assertTrue(ops.any { it.startsWith("drawTextRun:one@") })
        assertFalse(ops.any { it.startsWith("drawTextRun:two@") })
    }

    /** A backend that writes real text, recording like [FakeRenderer] and noting each text mark. */
    private class TextWriter(val inner: FakeRenderer = FakeRenderer()) : Renderer by inner {
        override val writesText: Boolean get() = true

        override fun beginMark(mark: Mark) {
            if (mark is Mark.FlowText) inner.ops += "mark:${mark.para},${mark.start},${mark.end}"
        }
    }

    private fun write(frame: FlowFrame): List<String> {
        val r = TextWriter()
        FlowPainter.paintPage(r, frame, 0, Rect(0.0, 0.0, 200.0, 100.0))
        return r.inner.ops.filter { it.startsWith("drawTextRun:") }
    }

    @Test
    fun aTextWriterGetsEachSpaceInReadingOrder() {
        val flow = TextFlow().apply { paragraphs.add(Paragraph(mutableListOf(Run("ab  cd")))) }
        val runs = write(frameOf(flow))
        assertEquals(listOf("ab", " ", " ", "cd"), runs.map { it.substringAfter(':').substringBefore('@') })
        val xs = runs.map { it.substringAfter('@').substringBefore(',').toDouble() }
        listOf(0.0, 14.4, 21.6, 28.8).forEachIndexed { i, x -> assertEquals(x, xs[i], 1e-9) }
    }

    @Test
    fun theScreenNeverSeesSpaces() {
        val flow = TextFlow().apply { paragraphs.add(Paragraph(mutableListOf(Run("ab  cd")))) }
        assertFalse(paint(frameOf(flow)).ops.any { it.startsWith("drawTextRun: @") })
    }

    @Test
    fun codeIndentationAndBlankLinesReachATextWriter() {
        val flow = TextFlow().apply {
            paragraphs.add(Paragraph(mutableListOf(Run("  x")), codeLang = ""))
            paragraphs.add(Paragraph(mutableListOf(Run("")), codeLang = ""))
            paragraphs.add(Paragraph(mutableListOf(Run("y")), codeLang = ""))
        }
        val runs = write(frameOf(flow)).map { it.substringBefore('@') }
        assertEquals(listOf("drawTextRun: ", "drawTextRun: ", "drawTextRun:x", "drawTextRun: ", "drawTextRun:y"), runs)
    }

    @Test
    fun breaksCutAWordIntoPiecesMarkedApart() {
        val flow = TextFlow().apply { paragraphs.add(Paragraph(mutableListOf(Run("go (a.io).")))) }
        val r = TextWriter()
        FlowPainter.paintPage(r, frameOf(flow), 0, Rect(0.0, 0.0, 200.0, 100.0), mapOf(0 to intArrayOf(4, 8)))
        val ops = r.inner.ops.filter { it.startsWith("mark:") || it.startsWith("drawTextRun:") }
            .map { it.substringBefore('@') }
        assertEquals(
            listOf(
                "mark:0,0,2", "drawTextRun:go", "mark:0,2,3", "drawTextRun: ",
                "mark:0,3,4", "drawTextRun:(", "mark:0,4,8", "drawTextRun:a.io", "mark:0,8,10", "drawTextRun:).",
            ),
            ops,
        )
        // FakeTextMeasurer: 7.2 px a character, so each piece starts at its own character's x.
        assertEquals(4 * 7.2, runAt(r.inner.ops, "a.io").first, 1e-9)
        assertEquals(8 * 7.2, runAt(r.inner.ops, ").").first, 1e-9)
    }

    @Test
    fun aLineWrappedAtASpaceEndsInIt() {
        // 16 characters fit a line, so the paragraph wraps at the space after its first word.
        val flow = TextFlow().apply { paragraphs.add(Paragraph(mutableListOf(Run("abcdefghijklm nopq")))) }
        flow.margins = FlowMargins(0.0, 0.0, 0.0, 0.0)
        val frame = layout.layout(flow, listOf(PageBox(16 * 7.2, 100.0)), 150)
        val r = TextWriter()
        FlowPainter.paintPage(r, frame, 0, Rect(0.0, 0.0, 200.0, 100.0))
        val runs = r.inner.ops.filter { it.startsWith("drawTextRun:") }.map { it.substringAfter(':').substringBefore('@') }
        assertEquals(listOf("abcdefghijklm", " ", "nopq"), runs)
    }

    @Test
    fun aRuleDrawsOneLineAcrossTheColumn() {
        val flow = TextFlow().apply { paragraphs.add(Paragraph(rule = true, indent = 1)) }
        val frame = frameOf(flow)
        val line = frame.pages[0].lines.single()
        assertTrue(line.rule)
        assertEquals(FlowLayout.INDENT_STEP_PX, line.codeLeft, 1e-9)
        val ops = paint(frame).ops
        assertEquals(1, ops.count { it == "fillRect" })
        assertTrue(ops.none { it.startsWith("drawTextRun") })
    }

    @Test
    fun aLinkIsFoundUnderAFingerAndDrawsUnderlined() {
        val flow = TextFlow().apply {
            paragraphs.add(Paragraph(mutableListOf(Run("ab "), Run("cd", CharStyle(link = "https://x.org")))))
        }
        val frame = frameOf(flow)
        val line = frame.pages[0].lines.single()
        val mid = (line.caretX(3) + line.caretX(5)) / 2.0
        assertEquals("https://x.org", frame.linkAt(0, com.xnotes.core.geometry.Pt(mid, line.baseline), 2.0))
        assertEquals(null, frame.linkAt(0, com.xnotes.core.geometry.Pt(line.caretX(1), line.baseline), 2.0))
        assertEquals(1, paint(frame).ops.count { it == "fillRect" })
    }

    @Test
    fun aCalloutPaintsItsBarIconAndTitle() {
        val flow = TextFlow().apply {
            paragraphs.add(Paragraph(mutableListOf(Run("x")), quote = FlowQuote(CalloutKind.WARNING)))
        }
        val ops = paint(frameOf(flow)).ops
        assertTrue(ops.any { it.startsWith("drawTextRun:Warning@") })
        assertTrue(ops.any { it.startsWith("strokePolygon") })
        assertTrue(ops.indexOfFirst { it == "fillRect" } < ops.indexOfFirst { it.startsWith("drawTextRun:x@") })
    }

    @Test
    fun listMarkersUseProseAscentOnTallMathLines() {
        val mathLayout = FlowLayout(FakeTextMeasurer(), FakeMathTypesetter())
        val flow = TextFlow().apply {
            margins = FlowMargins(0.0, 0.0, 0.0, 0.0)
            paragraphs.add(Paragraph(mutableListOf(Run("plain")), list = ListKind.BULLET))
            paragraphs.add(Paragraph(mutableListOf(Run("x^2", CharStyle(math = true))), list = ListKind.BULLET))
            paragraphs.add(Paragraph(mutableListOf(Run("todo")), list = ListKind.CHECK))
            paragraphs.add(Paragraph(mutableListOf(Run("x^2", CharStyle(math = true))), list = ListKind.CHECK))
        }
        val frame = mathLayout.layout(flow, listOf(PageBox(200.0, 200.0)), 150)
        val lines = frame.pages[0].lines
        assertTrue(lines[1].baseline - lines[1].top > lines[0].textAscent)
        assertEquals(lines[0].textAscent, lines[1].textAscent, 1e-9)

        val bullets = mutableListOf<Pair<Pt, Double>>()
        val boxes = mutableListOf<Rect>()
        val inner = FakeRenderer()
        val recorder = object : Renderer by inner {
            override fun drawBullet(center: Pt, radius: Double, baseline: Double, font: FontSpec, color: Rgba) {
                bullets += center to radius
                inner.drawBullet(center, radius, baseline, font, color)
            }

            override fun drawCheckbox(
                box: Rect,
                stroke: Double,
                checked: Boolean,
                baseline: Double,
                font: FontSpec,
                color: Rgba,
            ) {
                boxes += box
                inner.drawCheckbox(box, stroke, checked, baseline, font, color)
            }
        }
        FlowPainter.paintPage(recorder, frame, 0, Rect(0.0, 0.0, 200.0, 200.0))

        assertEquals(2, bullets.size)
        assertEquals(bullets[0].second, bullets[1].second, 1e-9)
        assertEquals(lines[0].baseline - bullets[0].first.y, lines[1].baseline - bullets[1].first.y, 1e-9)

        assertEquals(2, boxes.size)
        assertEquals(boxes[0].w, boxes[1].w, 1e-9)
        assertEquals(boxes[0].h, boxes[1].h, 1e-9)
    }
}
