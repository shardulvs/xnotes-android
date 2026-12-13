package com.xnotes.core.stroke

import com.xnotes.core.model.Stroke
import com.xnotes.core.vector.PathFlattener

object HighlighterShape {
    private const val TOLERANCE = 0.25

    fun trace(stroke: Stroke, rec: RecognizedShape): Stroke? {
        val shape = rec.toShape(stroke.config.rgba, stroke.config.baseWidth, null, false, 0.0, false, 0.0, 0.0)
        val contour = shape.paths().firstOrNull()?.contours?.firstOrNull() ?: return null
        val pts = PathFlattener.flatten(contour, TOLERANCE).toMutableList()
        if (contour.closed && pts.size > 1) pts += pts.first()
        if (pts.size < 2) return null
        val samples = stroke.samples
        val pressure = if (samples.isEmpty()) 1.0 else samples.sumOf { it.pressure } / samples.size
        return Stroke(stroke.tool, stroke.config, pts.map { Sample(it.x, it.y, pressure) }, stroke.speedScale, straight = true, stroke.smoothScale)
    }
}
