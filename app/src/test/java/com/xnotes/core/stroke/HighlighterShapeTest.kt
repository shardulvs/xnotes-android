package com.xnotes.core.stroke

import com.xnotes.core.geometry.Pt
import com.xnotes.core.model.Stroke
import com.xnotes.core.shapes.ShapeKind
import com.xnotes.core.tools.Tool
import com.xnotes.core.tools.ToolConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HighlighterShapeTest {
    private val drawn = Stroke(Tool.HIGHLIGHTER, ToolConfig(), mutableListOf(Sample(0.0, 0.0, 0.4), Sample(50.0, 40.0, 0.6)))

    @Test
    fun aRectangleTracesItsCornersAndCloses() {
        val t = HighlighterShape.trace(drawn, RecognizedShape(ShapeKind.RECTANGLE, Pt(0.0, 0.0), Pt(100.0, 50.0)))!!
        assertEquals(Tool.HIGHLIGHTER, t.tool)
        assertTrue(t.straight)
        val pts = t.samples.map { it.pos }
        assertEquals(pts.first(), pts.last())
        for (c in listOf(Pt(0.0, 0.0), Pt(100.0, 0.0), Pt(100.0, 50.0), Pt(0.0, 50.0))) assertTrue(pts.any { it.distanceTo(c) < 1e-6 })
        assertTrue(t.samples.all { kotlin.math.abs(it.pressure - 0.5) < 1e-9 })
    }

    @Test
    fun anEllipseStaysOnItsCurve() {
        val t = HighlighterShape.trace(drawn, RecognizedShape(ShapeKind.ELLIPSE, Pt(0.0, 0.0), Pt(100.0, 100.0)))!!
        assertTrue(t.samples.size > 16)
        for (s in t.samples) assertEquals(50.0, s.pos.distanceTo(Pt(50.0, 50.0)), 0.5)
    }
}
