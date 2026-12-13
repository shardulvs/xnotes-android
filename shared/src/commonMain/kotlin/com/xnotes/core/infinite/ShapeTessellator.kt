package com.xnotes.core.infinite

import com.xnotes.core.vector.VectorContour
import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect
import com.xnotes.core.model.ConnectorItem
import com.xnotes.core.model.Rgba
import com.xnotes.core.model.ShapeItem
import com.xnotes.core.model.ShapeLabel
import com.xnotes.core.pal.FillRule
import com.xnotes.core.pal.Pen
import com.xnotes.core.shapes.PathRole
import com.xnotes.core.shapes.ShapePainter
import com.xnotes.core.shapes.ShapePath
import com.xnotes.core.vector.PathFlattener
import com.xnotes.core.vector.Triangulator
import kotlin.math.abs
import kotlin.math.atan2

object ShapeTessellator {

    fun tessellate(shape: ShapeItem, tolerance: Double = StrokeTessellator.DEFAULT_TOLERANCE): List<MeshPart> =
        tessellate(shape.paths(), shape.fillRgba, shape.pen(), tolerance)

    fun tessellate(connector: ConnectorItem, tolerance: Double = StrokeTessellator.DEFAULT_TOLERANCE): List<MeshPart> =
        tessellate(connector.paths(), null, connector.pen(), tolerance)

    internal fun tessellate(paths: List<ShapePath>, fill: Rgba?, pen: Pen, tolerance: Double): List<MeshPart> {
        val flat = flatten(paths, tolerance)
        val parts = ArrayList<MeshPart>(2)
        for (path in flat) {
            val color = ShapePainter.fillColor(path.role, fill, pen.color) ?: continue
            fillPart(path, color)?.let(parts::add)
        }
        val outline = outlineMesh(flat, pen, tolerance)
        if (!outline.isEmpty) parts.add(MeshPart(outline, pen.color, InkPass.OPAQUE))
        return parts
    }

    fun labelPart(shape: ShapeItem): MeshPart? {
        if (shape.labelHidden) return null
        return glyphPart(shape.label ?: return null, shape.labelRect() ?: return null, shape::toPage)
    }

    fun labelPart(connector: ConnectorItem): MeshPart? {
        if (connector.labelHidden) return null
        return glyphPart(connector.label ?: return null, connector.labelRect() ?: return null) { it }
    }

    private fun glyphPart(l: ShapeLabel, frame: Rect, toPage: (Pt) -> Pt): MeshPart? =
        textPart(l.outline(frame.w), l.style.rgba) { toPage(Pt(frame.left + it.x, frame.top + it.y)) }

    fun textPart(glyphs: List<VectorContour>, color: Rgba, place: (Pt) -> Pt): MeshPart? {
        if (glyphs.isEmpty()) return null
        val rings = glyphs.map { c -> PathFlattener.flatten(c, GLYPH_FLATTEN).map(place) }.filter { it.size >= 3 }
        if (rings.isEmpty()) return null
        Triangulator.triangulate(rings, FillRule.NONZERO)?.let { mesh ->
            val b = MeshBuilder(mesh.points.size, mesh.indices.size)
            into(b, mesh)
            if (!b.isEmpty) return MeshPart(b.build(), color, InkPass.OPAQUE)
        }
        return stencilPart(rings, color)
    }

    fun fillMesh(shape: ShapeItem, tolerance: Double): MeshData {
        val b = MeshBuilder()
        for (path in flatten(shape.paths(), tolerance)) {
            if (path.role != PathRole.OUTLINE && path.role != PathRole.FILL_ONLY) continue
            val rings = path.rings()
            if (rings.size == 1 && isConvex(rings[0])) fan(b, rings[0])
            else Triangulator.triangulate(rings, path.rule)?.let { into(b, it) }
        }
        return b.build()
    }

    fun outlineMesh(shape: ShapeItem, tolerance: Double): MeshData =
        outlineMesh(flatten(shape.paths(), tolerance), shape.pen(), tolerance)

    fun solidOutlineMesh(shape: ShapeItem, tolerance: Double): MeshData =
        outlineMesh(flatten(shape.paths(), tolerance), shape.pen().copy(dashed = false), tolerance, hidden = false)

    private fun outlineMesh(flat: List<FlatPath>, pen: Pen, tolerance: Double, hidden: Boolean = true): MeshData {
        val b = MeshBuilder()
        val half = pen.width / 2.0
        for (path in flat) {
            if (!hidden && path.role == PathRole.HIDDEN) continue
            val use = ShapePainter.strokePen(path.role, pen) ?: continue
            for (c in path.contours) {
                if (c.points.isEmpty()) continue
                if (!use.dashed || c.points.size < 2) {
                    b.polylineRibbon(c.points, half, c.closed, tolerance, StrokeTessellator.JOIN_DISC_ANGLE)
                    continue
                }
                for (run in MeshBuilder.dashRuns(c.points, use.dashOn, use.dashGap, c.closed)) {
                    b.polylineRibbon(run, half, closed = false, tolerance, StrokeTessellator.JOIN_DISC_ANGLE)
                }
            }
        }
        return b.build()
    }

    private class FlatContour(val points: List<Pt>, val closed: Boolean)

    private class FlatPath(val role: PathRole, val rule: FillRule, val contours: List<FlatContour>) {
        fun rings(): List<List<Pt>> = contours.map { it.points }.filter { it.size >= 3 }
    }

    private fun flatten(paths: List<ShapePath>, tolerance: Double): List<FlatPath> = paths.map { p ->
        FlatPath(p.role, p.fillRule, p.contours.map { FlatContour(PathFlattener.flatten(it, tolerance), it.closed) })
    }

    private fun fillPart(path: FlatPath, color: Rgba): MeshPart? {
        val rings = path.rings()
        if (rings.isEmpty()) return null
        if (rings.size == 1 && isConvex(rings[0])) {
            val b = MeshBuilder(rings[0].size, 3 * rings[0].size)
            fan(b, rings[0])
            return if (b.isEmpty) null else MeshPart(b.build(), color, InkPass.OPAQUE)
        }
        if (rings.sumOf { it.size } <= MAX_CLIPPED_VERTICES) {
            Triangulator.triangulate(rings, path.rule)?.let { mesh ->
                val b = MeshBuilder(mesh.points.size, mesh.indices.size)
                into(b, mesh)
                if (!b.isEmpty) return MeshPart(b.build(), color, InkPass.OPAQUE)
            }
        }
        return stencilPart(rings, color)
    }

    private fun stencilPart(rings: List<List<Pt>>, color: Rgba): MeshPart? {
        val b = MeshBuilder(64, 96)
        val pivot = b.vertex(rings[0][0].x, rings[0][0].y)
        for (ring in rings) {
            val first = b.vertex(ring[0].x, ring[0].y)
            var prev = first
            for (k in 1 until ring.size) {
                val v = b.vertex(ring[k].x, ring[k].y)
                b.triangle(pivot, prev, v)
                prev = v
            }
            b.triangle(pivot, prev, first)
        }
        return if (b.isEmpty) null else MeshPart(b.build(), color, InkPass.EVEN_ODD)
    }

    private fun fan(b: MeshBuilder, ring: List<Pt>) {
        val v = IntArray(ring.size) { b.vertex(ring[it].x, ring[it].y) }
        for (i in 1 until ring.size - 1) b.triangle(v[0], v[i], v[i + 1])
    }

    private fun into(b: MeshBuilder, mesh: Triangulator.Mesh) {
        if (mesh.points.isEmpty()) return
        val first = b.vertex(mesh.points[0].x, mesh.points[0].y)
        for (k in 1 until mesh.points.size) b.vertex(mesh.points[k].x, mesh.points[k].y)
        var i = 0
        while (i < mesh.indices.size) {
            b.triangle(first + mesh.indices[i], first + mesh.indices[i + 1], first + mesh.indices[i + 2])
            i += 3
        }
    }

    private fun isConvex(ring: List<Pt>): Boolean {
        val n = ring.size
        if (n < 3) return false
        var sign = 0
        var turning = 0.0
        for (i in 0 until n) {
            val a = ring[i]
            val b = ring[(i + 1) % n]
            val c = ring[(i + 2) % n]
            val ux = b.x - a.x
            val uy = b.y - a.y
            val vx = c.x - b.x
            val vy = c.y - b.y
            val cross = ux * vy - uy * vx
            if (abs(cross) > 1e-12) {
                val s = if (cross > 0.0) 1 else -1
                if (sign == 0) sign = s else if (s != sign) return false
            }
            turning += atan2(cross, ux * vx + uy * vy)
        }
        return sign != 0 && abs(abs(turning) - 2.0 * kotlin.math.PI) < 1e-6
    }

    private const val MAX_CLIPPED_VERTICES = 512

    private const val GLYPH_FLATTEN = 0.05
}
