package com.xnotes.core.model

import kotlin.concurrent.Volatile
import com.xnotes.core.geometry.Affine
import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect
import com.xnotes.core.pal.Mark
import com.xnotes.core.pal.Pen
import com.xnotes.core.pal.Renderer
import com.xnotes.core.shapes.ConnectionPoint
import com.xnotes.core.shapes.ConnectorPaths
import com.xnotes.core.shapes.Elbow
import com.xnotes.core.shapes.Head
import com.xnotes.core.shapes.PathRole
import com.xnotes.core.shapes.ShapePainter
import com.xnotes.core.shapes.ShapePath
import com.xnotes.core.vector.PathFlattener
import com.xnotes.core.vector.VectorContour
import com.xnotes.core.vector.VectorSeg
import kotlin.math.ceil
import kotlin.math.max

enum class Routing(val id: String) {
    STRAIGHT("straight"),

    ELBOW("elbow"),

    ROUNDED("rounded"),

    CURVED("curved");

    val orthogonal: Boolean get() = this != STRAIGHT

    companion object {
        fun fromId(id: String?): Routing? = entries.firstOrNull { it.id == id }
    }
}

class ConnectorEnd(val at: Pt, val target: CanvasItem? = null, val point: Int = -1) {

    val glued: Boolean get() = target != null

    fun at(p: Pt) = ConnectorEnd(p, target, point)

    fun loose() = ConnectorEnd(at)

    override fun equals(other: Any?): Boolean =
        other is ConnectorEnd && other.at == at && other.target === target && other.point == point

    override fun hashCode(): Int = at.hashCode()
}

class ConnectorItem(
    var routing: Routing,
    var start: ConnectorEnd,
    var end: ConnectorEnd,
    var strokeRgba: Rgba,
    var strokeWidth: Double = 3.0,
    var headStart: Head = Head.NONE,
    var headEnd: Head = Head.NONE,
    var dashed: Boolean = false,
    var dashLength: Double = 10.0,
    var dashGap: Double = 8.0,
    var neon: Boolean = false,
    var neonStrength: Double = 0.6,
) : CanvasItem, Labelled {

    override val kind = KIND
    override val resizable = true
    override var layerId: String? = null
    override var locked = false
    override var group: Int? = null
    override var sync: SyncMark? = null

    var waypoints: List<Pt> = emptyList()

    var elbow: Elbow = Elbow.PLAIN

    override var label: ShapeLabel? = null

    @Volatile
    override var labelHidden = false

    var labelAt: Double = 0.5

    fun route(): List<Pt> {
        val out = if (routing.orthogonal) {
            Elbow.corners(elbow.points(start.at, end.at)).toMutableList()
        } else {
            ArrayList<Pt>(waypoints.size + 2).also { out ->
                for (p in listOf(start.at) + waypoints + end.at) if (out.isEmpty() || out.last().distanceTo(p) > 1e-9) out += p
            }
        }
        if (out.size == 1) out += out[0]
        return out
    }

    fun body(): VectorContour {
        val pts = route()
        return when (routing) {
            Routing.STRAIGHT, Routing.ELBOW -> ConnectorPaths.straight(pts)
            Routing.ROUNDED -> ConnectorPaths.rounded(pts, max(MIN_CORNER, strokeWidth * CORNER_PER_WIDTH))
            Routing.CURVED -> ConnectorPaths.curved(pts)
        }
    }

    val clearance: Double get() = Head.length(strokeWidth) + strokeWidth * 2.0

    internal fun pen() =
        Pen(color = strokeRgba, width = strokeWidth, cosmetic = false, dashed = dashed, dashOn = dashLength, dashGap = dashGap)

    private fun drawn(): List<ShapePath> =
        Head.attach(listOf(ShapePath(listOf(body()), PathRole.STROKE_ONLY)), headStart, headEnd, strokeWidth)

    fun paths(): List<ShapePath> {
        val drawn = drawn()
        val gap = labelGap() ?: return drawn
        return drawn.map { p ->
            if (p.role != PathRole.STROKE_ONLY) p else ShapePath(p.contours.flatMap { ConnectorPaths.clipOut(it, gap) }, p.role, p.fillRule)
        }
    }

    override fun paint(r: Renderer) {
        paintBody(r)
        paintLabel(r)
    }

    fun paintBody(r: Renderer) {
        val paths = paths()
        if (neon) return Outline.paintNeon(r, paths, null, pen(), neonStrength, paintBounds())
        ShapePainter.fill(r, paths, null, strokeRgba)
        ShapePainter.stroke(r, paths, pen())
    }

    fun paintLabel(r: Renderer) {
        if (labelHidden) return
        val l = label ?: return
        val rect = labelRect() ?: return
        if (r.writesText) r.beginMark(Mark.TextBox(rect))
        r.drawText(l.text, rect, l.font, l.style.rgba, ShapeLabel.FLAGS)
        if (r.writesText) r.endMark()
    }

    override fun labelRect(): Rect? = label?.takeIf { it.text.isNotEmpty() }?.let(::frameOf)

    override fun labelFrame(): Rect? = label?.let(::frameOf)

    override val takesLabel: Boolean get() = true

    override fun labelToPage(p: Pt): Pt = p

    override val labelTurn: Double get() = 0.0

    override val labelSlides: Boolean get() = true

    override fun slideLabel(p: Pt) {
        labelAt = ConnectorPaths.shareNear(body(), p)
    }

    override val labelInk: Rgba get() = strokeRgba

    override val labelBackdrop: Rgba? get() = null

    private fun frameOf(l: ShapeLabel): Rect {
        val w = (ceil(l.naturalWidth) + LABEL_SLACK).coerceIn(l.lineHeight * ShapeLabel.MIN_WIDTH_LINES, l.lineHeight * MAX_WIDTH_LINES)
        val h = l.height(w)
        val c = ConnectorPaths.pointAt(body(), labelAt)
        return Rect(c.x - w / 2.0, c.y - h / 2.0, w, h)
    }

    private fun labelGap(): Rect? {
        val l = label ?: return null
        val r = (if (labelHidden) labelFrame() else labelRect()) ?: return null
        return r.outset(l.lineHeight * GAP_LINES)
    }

    fun labelAsTextBox(): TextItem? = labelRect()?.let { r -> label?.asTextBox(r) { it } }

    fun labelAsGlyphs(): ShapeItem? = labelRect()?.let { r -> label?.asGlyphs(r, { it }, 0.0) }

    override fun labelContains(p: Pt): Boolean = labelRect()?.contains(p) == true

    override fun bounds(): Rect {
        val pts = drawn().flatMap { p -> p.contours.flatMap { PathFlattener.flatten(it, BOUNDS_FLATTEN) } }
        val own = (if (pts.isEmpty()) Rect(start.at.x, start.at.y, 0.0, 0.0) else Rect.bounding(pts)).outset(strokeWidth / 2.0 + 1.0)
        return labelRect()?.let { own.union(it) } ?: own
    }

    override fun paintBounds(): Rect =
        if (neon) bounds().outset(Outline.glowRadius(strokeWidth, neonStrength) * 2.0 + 4.0) else bounds()

    override fun translate(dx: Double, dy: Double) {
        start = start.at(Pt(start.at.x + dx, start.at.y + dy))
        end = end.at(Pt(end.at.x + dx, end.at.y + dy))
        waypoints = waypoints.map { Pt(it.x + dx, it.y + dy) }
        elbow = elbow.translated(dx, dy)
    }

    override fun contains(p: Pt): Boolean = touches(p, ShapeItem.HIT_TOLERANCE)

    fun touches(p: Pt, tolerance: Double): Boolean =
        Outline.hits(paths(), p, max(strokeWidth / 2.0, tolerance), filled = false) || labelContains(p)

    override fun centroid(): Pt = bounds().center

    override fun intersectsCircle(cx: Double, cy: Double, radius: Double): Boolean {
        val c = Pt(cx, cy)
        if (bounds().distanceTo(c) > radius) return false
        return Outline.hits(paths(), c, radius + strokeWidth / 2.0, filled = false)
    }

    fun erasedBy(cx: Double, cy: Double, radius: Double): List<CanvasItem>? {
        val c = Pt(cx, cy)
        if (bounds().distanceTo(c) > radius) return null
        val (hit, ink) = Outline.cut(paths(), pen(), neon, neonStrength, c, radius) ?: return null
        return if (hit) ink else null
    }

    fun connectionPoints(): List<ConnectionPoint> {
        val b = body()
        val out = ArrayList<ConnectionPoint>(2 * b.segments.size)
        var from = b.start
        for ((i, seg) in b.segments.withIndex()) {
            val (mid, dir) = midOf(from, seg)
            if (dir.length() > 1e-9) out += ConnectionPoint(mid, listOf(dir.perp(), dir.perp() * -1.0))
            val next = b.segments.getOrNull(i + 1)
            if (next != null && routing != Routing.ROUNDED) {
                val u = exitOf(from, seg)
                val v = entryOf(seg.end, next)
                if (u.length() > 1e-9 && v.length() > 1e-9) {
                    val straight = u.x * v.x + u.y * v.y > COS_STRAIGHT
                    out += ConnectionPoint(seg.end, if (straight) listOf(u.perp(), u.perp() * -1.0) else listOf(u, v * -1.0))
                }
            }
            from = seg.end
        }
        return out
    }

    fun segmentHandles(): List<Pt> {
        if (!routing.orthogonal) return emptyList()
        val pts = elbow.points(start.at, end.at)
        val gap = labelGap()
        return (1..elbow.coords.size).map { i ->
            val mid = (pts[i] + pts[i + 1]) * 0.5
            // A handle the label covers moves to where the segment shows, so both stay in reach.
            if (gap == null) mid else ConnectorPaths.clearOf(pts[i], pts[i + 1], mid, gap)
        }
    }

    fun slideSegment(segment: Int, to: Pt) {
        elbow = elbow.withCoord(segment, elbow.axisOf(segment).across(to))
    }

    fun midpointDots(): List<Pt> {
        if (routing.orthogonal) return emptyList()
        val pts = listOf(start.at) + waypoints + end.at
        val gap = labelGap()
        return (0 until pts.size - 1).map {
            val mid = (pts[it] + pts[it + 1]) * 0.5
            if (gap == null) mid else ConnectorPaths.clearOf(pts[it], pts[it + 1], mid, gap)
        }
    }

    fun insertWaypoint(index: Int, to: Pt) {
        waypoints = waypoints.toMutableList().also { it.add(index.coerceIn(0, it.size), to) }
    }

    fun moveWaypoint(index: Int, to: Pt) {
        if (index in waypoints.indices) waypoints = waypoints.toMutableList().also { it[index] = to }
    }

    fun removeWaypoint(index: Int) {
        if (index in waypoints.indices) waypoints = waypoints.toMutableList().also { it.removeAt(index) }
    }

    fun letGo() {
        start = start.loose()
        end = end.loose()
    }

    override fun snapshotGeometry(): GeometrySnapshot = ConnectorSnapshot(start, end, waypoints, elbow, labelAt)

    override fun restoreGeometry(snap: GeometrySnapshot) {
        if (snap !is ConnectorSnapshot) return
        start = snap.start
        end = snap.end
        waypoints = snap.waypoints
        elbow = snap.elbow
        labelAt = snap.labelAt
    }

    override fun applyTransform(t: Affine) {
        elbow = elbow.transformed(t, start.at, end.at)
        waypoints = waypoints.map(t::apply)
        start = start.at(t.apply(start.at))
        end = end.at(t.apply(end.at))
    }

    companion object {
        const val KIND = "connector"

        private const val CORNER_PER_WIDTH = 4.0
        private const val MIN_CORNER = 10.0

        const val MAX_WIDTH_LINES = 16.0

        private const val LABEL_SLACK = 2.0

        private const val GAP_LINES = 0.2

        private const val BOUNDS_FLATTEN = 0.05

        private const val COS_STRAIGHT = 0.9998

        private fun midOf(from: Pt, seg: VectorSeg): Pair<Pt, Pt> = when (seg) {
            is VectorSeg.Line -> (from + seg.end) * 0.5 to (seg.end - from).normalized()
            is VectorSeg.Cubic -> {
                val mid = (from + seg.c1 * 3.0 + seg.c2 * 3.0 + seg.end) * 0.125
                mid to ((seg.end + seg.c2 - seg.c1 - from) * 0.75).normalized()
            }
        }

        private fun exitOf(from: Pt, seg: VectorSeg): Pt = when (seg) {
            is VectorSeg.Line -> (seg.end - from).normalized()
            is VectorSeg.Cubic -> (seg.end - (listOf(seg.c2, seg.c1).firstOrNull { it.distanceTo(seg.end) > 1e-9 } ?: from)).normalized()
        }

        private fun entryOf(at: Pt, seg: VectorSeg): Pt = when (seg) {
            is VectorSeg.Line -> (seg.end - at).normalized()
            is VectorSeg.Cubic -> ((listOf(seg.c1, seg.c2).firstOrNull { it.distanceTo(at) > 1e-9 } ?: seg.end) - at).normalized()
        }
    }
}

private class ConnectorSnapshot(
    val start: ConnectorEnd,
    val end: ConnectorEnd,
    val waypoints: List<Pt>,
    val elbow: Elbow,
    val labelAt: Double,
) : GeometrySnapshot {
    // Value equality, so a drag that changed nothing records nothing.
    override fun equals(other: Any?): Boolean = other is ConnectorSnapshot && start == other.start && end == other.end &&
        waypoints == other.waypoints && elbow == other.elbow && labelAt == other.labelAt

    override fun hashCode(): Int = start.hashCode() * 31 + end.hashCode()
}
