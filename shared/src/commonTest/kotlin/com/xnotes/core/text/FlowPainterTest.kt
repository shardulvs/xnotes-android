package com.xnotes.core.text

import com.xnotes.core.FakeRenderer
import com.xnotes.core.FakeTextMeasurer
import com.xnotes.core.geometry.Rect
import com.xnotes.core.model.Rgba
import com.xnotes.core.pal.Mark
import com.xnotes.core.pal.Renderer
import com.xnotes.core.testkit.assertEquals
import com.xnotes.core.testkit.assertFalse
import com.xnotes.core.testkit.assertTrue
import kotlin.test.Test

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

    /** Records the colour each text run and bullet is painted in. */
    private class Inks(val inner: FakeRenderer = FakeRenderer()) : Renderer by inner {
        val texts = mutableMapOf<String, Rgba>()
        var bullet: Rgba? = null
        var fills = 0

        override fun drawTextRun(text: String, x: Double, baseline: Double, font: com.xnotes.core.pal.FontSpec, color: Rgba) {
            texts[text] = color
        }

        override fun drawBullet(center: com.xnotes.core.geometry.Pt, radius: Double, baseline: Double, font: com.xnotes.core.pal.FontSpec, color: Rgba) {
            bullet = color
        }

        override fun fillRect(rect: Rect, color: Rgba) { fills++ }
    }

    @Test
    fun aBulletWearsItsItemsColour() {
        val red = Rgba(220, 30, 30, 255)
        val flow = TextFlow().apply {
            paragraphs.add(Paragraph(mutableListOf(Run("item", CharStyle(color = red))), list = ListKind.BULLET))
        }
        val r = Inks()
        FlowPainter.paintPage(r, frameOf(flow), 0, Rect(0.0, 0.0, 200.0, 100.0))
        assertEquals(red, r.bullet)
    }

    @Test
    fun aTickedToDoFadesAndIsStruckThrough() {
        fun inks(checked: Boolean) = Inks().also {
            val flow = TextFlow().apply {
                paragraphs.add(Paragraph(mutableListOf(Run("task")), list = ListKind.CHECK, checked = checked))
            }
            FlowPainter.paintPage(it, frameOf(flow), 0, Rect(0.0, 0.0, 200.0, 100.0))
        }
        val open = inks(checked = false)
        val done = inks(checked = true)
        assertEquals(255, open.texts.getValue("task").a)
        assertTrue(done.texts.getValue("task").a < 255)
        assertEquals(open.fills + 1, done.fills)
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
}
