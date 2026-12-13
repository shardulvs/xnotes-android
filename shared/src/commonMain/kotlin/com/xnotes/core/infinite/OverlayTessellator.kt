package com.xnotes.core.infinite

import com.xnotes.core.geometry.Obb
import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect
import com.xnotes.core.model.Rgba

object OverlayTessellator {

    const val HALO_PX = 1.0

    fun haloFor(accent: Rgba): Rgba =
        if (accent.luminance() > 0.5) Rgba(NEAR_BLACK, NEAR_BLACK, NEAR_BLACK, accent.a) else Rgba(255, 255, 255, accent.a)

    private const val NEAR_BLACK = 1

    private class Haloed(private val grow: Double) {
        val main = MeshBuilder()
        private val halo = MeshBuilder()
        val isEmpty: Boolean get() = main.isEmpty

        fun ribbon(points: List<Pt>, half: Double, closed: Boolean, tolerance: Double) {
            main.polylineRibbon(points, half, closed = closed, tolerance = tolerance)
            halo.polylineRibbon(points, half + grow, closed = closed, tolerance = tolerance)
        }

        fun rect(x: Double, y: Double, w: Double, h: Double) {
            main.rect(x, y, w, h)
            halo.rect(x - grow, y - grow, w + 2 * grow, h + 2 * grow)
        }

        fun circle(cx: Double, cy: Double, r: Double, tolerance: Double) {
            main.circle(cx, cy, r, tolerance)
            halo.circle(cx, cy, r + grow, tolerance)
        }

        fun addTo(parts: MutableList<MeshPart>, color: Rgba) {
            if (main.isEmpty) return
            parts.add(MeshPart(halo.build(), haloFor(color), InkPass.OPAQUE))
            parts.add(MeshPart(main.build(), color, InkPass.OPAQUE))
        }
    }

    const val OUTLINE_PX = 1.6

    const val HANDLE_PX = 11.0

    const val GRIP_PX = 13.0

    const val GRIP_ARM_PX = 34.0

    const val MARQUEE_PX = 1.4

    const val FRAME_MARGIN_PX = 14.0

    const val VERTEX_DOT_PX = 12.0
    const val VERTEX_CORE_PX = 6.0

    const val EDGE_DOT_PX = 9.0

    const val EDGE_DOT_MIN_PX = 48.0

    const val DOT_TOUCH_PX = 20.0

    const val KNOB_PX = 22.0
    const val KNOB_EDGE_PX = 1.5

    val KNOB_FILL = Rgba(255, 196, 0, 255)
    val KNOB_EDGE = Rgba(110, 72, 0, 255)

    fun knobDiamond(c: Pt, r: Double): List<Pt> = listOf(Pt(c.x, c.y - r), Pt(c.x + r, c.y), Pt(c.x, c.y + r), Pt(c.x - r, c.y))

    const val DASH_ON_DP = 8.0
    const val DASH_GAP_DP = 5.0

    fun selection(
        box: Obb,
        zoom: Double,
        accent: Rgba,
        tolerance: Double,
        devicePxPerDp: Double = 1.0,
        handles: List<Pt>? = null,
        vertexDots: List<Pt> = emptyList(),
        edgeDots: List<Pt> = emptyList(),
        knobs: List<Pt> = emptyList(),
        grip: Boolean = true,
    ): List<MeshPart> {
        if (zoom <= 0.0) return emptyList()
        val grow = HALO_PX / zoom
        val outline = Haloed(grow)
        val half = OUTLINE_PX / zoom / 2.0
        dashInto(outline, box.corners(), half, closed = true, zoom = zoom, devicePxPerDp = devicePxPerDp, tolerance = tolerance)

        val marks = Haloed(grow)
        val handleHalf = HANDLE_PX / zoom / 2.0
        for (c in handles ?: com.xnotes.canvas.ResizeMath.obbHandles(box).map { it.content }) {
            marks.rect(c.x - handleHalf, c.y - handleHalf, handleHalf * 2, handleHalf * 2)
        }
        if (grip) {
            // The stem out to the grip, so it reads as attached rather than floating. Solid: it is a
            // join, not a boundary, and a dashed one at this length would be two ticks and a gap.
            val top = com.xnotes.canvas.ResizeMath.obbTopMid(box)
            val at = com.xnotes.canvas.ResizeMath.obbRotateGrip(box, GRIP_ARM_PX / zoom)
            outline.ribbon(listOf(top, at), half, closed = false, tolerance = tolerance)
            marks.circle(at.x, at.y, GRIP_PX / zoom / 2.0, tolerance)
        }

        val parts = ArrayList<MeshPart>(10)
        outline.addTo(parts, accent)
        marks.addTo(parts, accent)
        if (edgeDots.isNotEmpty()) {
            val faint = Haloed(grow)
            for (d in edgeDots) faint.circle(d.x, d.y, EDGE_DOT_PX / zoom / 2.0, tolerance)
            faint.addTo(parts, accent.withAlpha(EDGE_DOT_ALPHA))
        }
        if (vertexDots.isNotEmpty()) {
            val dots = Haloed(grow)
            val cores = MeshBuilder()
            for (d in vertexDots) {
                dots.circle(d.x, d.y, VERTEX_DOT_PX / zoom / 2.0, tolerance)
                cores.circle(d.x, d.y, VERTEX_CORE_PX / zoom / 2.0, tolerance)
            }
            dots.addTo(parts, accent)
            parts.add(MeshPart(cores.build(), coreFor(accent), InkPass.OPAQUE))
        }
        if (knobs.isNotEmpty()) {
            val fill = MeshBuilder()
            val edge = MeshBuilder()
            for (k in knobs) {
                val d = knobDiamond(k, KNOB_PX / zoom / 2.0)
                val v = d.map { fill.vertex(it.x, it.y) }
                fill.triangle(v[0], v[1], v[2])
                fill.triangle(v[0], v[2], v[3])
                edge.polylineRibbon(d, KNOB_EDGE_PX / zoom / 2.0, closed = true, tolerance = tolerance)
            }
            parts.add(MeshPart(fill.build(), KNOB_FILL, InkPass.OPAQUE))
            parts.add(MeshPart(edge.build(), KNOB_EDGE, InkPass.OPAQUE))
        }
        return parts
    }

    const val MARK_PX = 9.0
    const val MARK_LINE_PX = 1.4

    const val HOT_PX = 15.0
    const val HOT_CORE_PX = 7.0

    fun connectionMarks(points: List<Pt>, hot: List<Pt>, zoom: Double, accent: Rgba, tolerance: Double): List<MeshPart> {
        if (zoom <= 0.0) return emptyList()
        val grow = HALO_PX / zoom
        val parts = ArrayList<MeshPart>(6)
        if (points.isNotEmpty()) {
            val b = Haloed(grow)
            val r = MARK_PX / zoom / 2.0
            val half = MARK_LINE_PX / zoom / 2.0
            for (p in points) {
                b.ribbon(listOf(Pt(p.x - r, p.y - r), Pt(p.x + r, p.y + r)), half, closed = false, tolerance = tolerance)
                b.ribbon(listOf(Pt(p.x - r, p.y + r), Pt(p.x + r, p.y - r)), half, closed = false, tolerance = tolerance)
            }
            b.addTo(parts, accent)
        }
        if (hot.isNotEmpty()) {
            val rings = Haloed(grow)
            val cores = MeshBuilder()
            for (h in hot) {
                rings.circle(h.x, h.y, HOT_PX / zoom / 2.0, tolerance)
                cores.circle(h.x, h.y, HOT_CORE_PX / zoom / 2.0, tolerance)
            }
            rings.addTo(parts, accent)
            parts.add(MeshPart(cores.build(), coreFor(accent), InkPass.OPAQUE))
        }
        return parts
    }

    const val END_PX = 14.0
    const val END_CORE_PX = 7.0

    fun connectorChrome(
        ends: List<Pair<Pt, Boolean>>,
        segments: List<Pt>,
        waypoints: List<Pt>,
        midpoints: List<Pt>,
        zoom: Double,
        accent: Rgba,
        tolerance: Double,
    ): List<MeshPart> {
        if (zoom <= 0.0) return emptyList()
        val grow = HALO_PX / zoom
        val parts = ArrayList<MeshPart>(8)
        if (midpoints.isNotEmpty()) {
            val faint = Haloed(grow)
            for (d in midpoints) faint.circle(d.x, d.y, EDGE_DOT_PX / zoom / 2.0, tolerance)
            faint.addTo(parts, accent.withAlpha(EDGE_DOT_ALPHA))
        }
        if (segments.isNotEmpty()) {
            val squares = Haloed(grow)
            val half = HANDLE_PX / zoom / 2.0
            for (c in segments) squares.rect(c.x - half, c.y - half, half * 2, half * 2)
            squares.addTo(parts, accent)
        }
        val dots = Haloed(grow)
        val cores = MeshBuilder()
        for (d in waypoints) {
            dots.circle(d.x, d.y, VERTEX_DOT_PX / zoom / 2.0, tolerance)
            cores.circle(d.x, d.y, VERTEX_CORE_PX / zoom / 2.0, tolerance)
        }
        for ((at, glued) in ends) {
            dots.circle(at.x, at.y, END_PX / zoom / 2.0, tolerance)
            if (!glued) cores.circle(at.x, at.y, END_CORE_PX / zoom / 2.0, tolerance)
        }
        dots.addTo(parts, accent)
        if (!cores.isEmpty) parts.add(MeshPart(cores.build(), coreFor(accent), InkPass.OPAQUE))
        return parts
    }

    fun band(
        rect: Rect,
        zoom: Double,
        accent: Rgba,
        tolerance: Double,
        devicePxPerDp: Double = 1.0,
    ): List<MeshPart> {
        if (zoom <= 0.0 || rect.w <= 0.0 && rect.h <= 0.0) return emptyList()
        val b = Haloed(HALO_PX / zoom)
        val corners = listOf(
            Pt(rect.left, rect.top),
            Pt(rect.right, rect.top),
            Pt(rect.right, rect.bottom),
            Pt(rect.left, rect.bottom),
        )
        dashInto(b, corners, MARQUEE_PX / zoom / 2.0, closed = true, zoom = zoom, devicePxPerDp = devicePxPerDp, tolerance = tolerance)
        return ArrayList<MeshPart>(2).also { b.addTo(it, accent) }
    }

    fun lasso(
        points: List<Pt>,
        zoom: Double,
        accent: Rgba,
        tolerance: Double,
        devicePxPerDp: Double = 1.0,
    ): List<MeshPart> = lassoRun(points, 0, points.size, zoom, accent, tolerance, 0.0, devicePxPerDp)

    fun lassoRun(
        points: List<Pt>,
        from: Int,
        count: Int,
        zoom: Double,
        accent: Rgba,
        tolerance: Double,
        phase: Double,
        devicePxPerDp: Double = 1.0,
    ): List<MeshPart> {
        if (zoom <= 0.0 || count < 2 || from < 0 || from + count > points.size) return emptyList()
        val b = Haloed(HALO_PX / zoom)
        val half = MARQUEE_PX / zoom / 2.0
        val span = points.subList(from, from + count)
        dashInto(b, span, half, closed = false, zoom = zoom, devicePxPerDp = devicePxPerDp, tolerance = tolerance, phase = phase)
        return ArrayList<MeshPart>(2).also { b.addTo(it, accent) }
    }

    fun lassoTail(
        points: List<Pt>,
        from: Int,
        zoom: Double,
        accent: Rgba,
        tolerance: Double,
        phase: Double,
        devicePxPerDp: Double = 1.0,
    ): List<MeshPart> {
        if (from < 0 || from >= points.size) return emptyList()
        return lassoRun(points, from, points.size - from, zoom, accent, tolerance, phase, devicePxPerDp)
    }

    private fun dashInto(
        b: Haloed,
        points: List<Pt>,
        half: Double,
        closed: Boolean,
        zoom: Double,
        devicePxPerDp: Double,
        tolerance: Double,
        phase: Double = 0.0,
    ) {
        val on = DASH_ON_DP * devicePxPerDp / zoom
        val gap = DASH_GAP_DP * devicePxPerDp / zoom
        for (run in MeshBuilder.dashRuns(points, on, gap, closed = closed, phase = phase)) {
            b.ribbon(run, half, closed = false, tolerance = tolerance)
        }
    }

    const val MAP_OUTLINE_PX = 2.5
    const val MAP_OUTLINE_GAP_PX = 5.0

    const val MAP_HANDLE_PX = 22.0

    fun mapChrome(
        outline: Rect?,
        handles: List<Pt>,
        dropTarget: Rect?,
        relationLine: Pair<Pt, Pt>?,
        relation: Pair<Pt, Pt>?,
        zoom: Double,
        accent: Rgba,
        tolerance: Double,
        devicePxPerDp: Double = 1.0,
        resize: Pt? = null,
    ): List<MeshPart> {
        if (zoom <= 0.0) return emptyList()
        val parts = ArrayList<MeshPart>(7)
        val lines = Haloed(HALO_PX / zoom)
        fun ring(r: Rect): List<Pt> = listOf(Pt(r.left, r.top), Pt(r.right, r.top), Pt(r.right, r.bottom), Pt(r.left, r.bottom))
        outline?.let { lines.ribbon(ring(it.outset(MAP_OUTLINE_GAP_PX / zoom)), MAP_OUTLINE_PX / zoom / 2.0, closed = true, tolerance = tolerance) }
        dropTarget?.let {
            dashInto(lines, ring(it.outset(MAP_OUTLINE_GAP_PX / zoom)), MAP_OUTLINE_PX / zoom / 2.0, closed = true, zoom = zoom, devicePxPerDp = devicePxPerDp, tolerance = tolerance)
        }
        relationLine?.let { (a, b) ->
            dashInto(lines, listOf(a, b), MAP_OUTLINE_PX / zoom / 2.0, closed = false, zoom = zoom, devicePxPerDp = devicePxPerDp, tolerance = tolerance)
        }
        relation?.let { (a, b) ->
            lines.ribbon(listOf(a, b), MAP_OUTLINE_PX / zoom, closed = false, tolerance = tolerance)
        }
        lines.addTo(parts, accent)
        resize?.let { c ->
            val grip = Haloed(HALO_PX / zoom)
            val half = HANDLE_PX / zoom / 2.0
            grip.rect(c.x - half, c.y - half, half * 2, half * 2)
            grip.addTo(parts, accent)
        }
        if (handles.isNotEmpty()) {
            val dots = Haloed(HALO_PX / zoom)
            val r = MAP_HANDLE_PX / zoom / 2.0
            for (c in handles) dots.circle(c.x, c.y, r, tolerance)
            dots.addTo(parts, accent)
            val plus = MeshBuilder()
            val arm = r * 0.55
            val half = r * 0.12
            for (c in handles) {
                plus.rect(c.x - arm, c.y - half, 2 * arm, 2 * half)
                plus.rect(c.x - half, c.y - arm, 2 * half, 2 * arm)
            }
            parts.add(MeshPart(plus.build(), coreFor(accent), InkPass.OPAQUE))
        }
        return parts
    }

    private const val EDGE_DOT_ALPHA = 140

    val DOT_CORE = Rgba(255, 255, 255, 255)

    fun coreFor(accent: Rgba): Rgba = haloFor(accent).let { Rgba(it.r, it.g, it.b, 255) }

    fun selectionBounds(box: Obb, zoom: Double): Rect {
        val pad = (GRIP_ARM_PX + GRIP_PX + HANDLE_PX) / maxOf(zoom, 1e-9)
        var acc = Rect.bounding(box.corners())
        acc = acc.outset(pad)
        return acc
    }
}
