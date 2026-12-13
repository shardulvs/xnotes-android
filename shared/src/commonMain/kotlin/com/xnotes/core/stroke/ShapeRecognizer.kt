package com.xnotes.core.stroke

import com.xnotes.core.geometry.Geometry
import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect
import com.xnotes.core.model.Rgba
import com.xnotes.core.model.ShapeItem
import com.xnotes.core.shapes.ShapeKind
import com.xnotes.core.vector.VectorContour
import com.xnotes.core.vector.VectorSeg
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

data class RecognizedShape(
    val kind: ShapeKind,
    val start: Pt,
    val end: Pt,
    val vertices: List<Pt>? = null,
    val controls: List<Pt>? = null,
    val rotation: Double = 0.0,
) {
    fun toShape(
        color: Rgba,
        width: Double,
        fill: Rgba?,
        neon: Boolean,
        neonStrength: Double,
        dashed: Boolean,
        dashLength: Double,
        dashGap: Double,
    ): ShapeItem {
        val c = controls
        val v = vertices
        val shape = when {
            c != null && c.size == 4 ->
                ShapeItem.free(kind, listOf(VectorContour(c[0], listOf(VectorSeg.Cubic(c[1], c[2], c[3])), false)), color, width)
            v != null -> ShapeItem.poly(kind, v, color, width)
            else -> ShapeItem(kind, start, end, color, width, rotation = rotation)
        }
        return shape.also {
            it.fillRgba = fill
            it.neon = neon
            it.neonStrength = neonStrength
            it.dashed = dashed
            it.dashLength = dashLength
            it.dashGap = dashGap
        }
    }
}

object ShapeRecognizer {

    private const val MIN_POINTS = 8

    private const val MIN_DIAGONAL = 24.0

    private const val CLOSED_GAP_FRAC = 0.22

    private const val LINE_DEV_FRAC = 0.08

    private const val RESAMPLE_N = 64

    private const val FINE_RESAMPLE_N = 128

    private val FINE_CORNER_K = intArrayOf(5, 3, 2)

    private const val FINE_MAX_VERTS = 6

    private const val ELLIPSE_RESIDUAL_FRAC = 0.11

    private const val CORNER_ANGLE_DEG = 50.0

    private val CORNER_ANGLE_RAD = CORNER_ANGLE_DEG * PI / 180.0

    private const val SHARP_CORNER_DEG = 42.0

    private val SHARP_CORNER_RAD = SHARP_CORNER_DEG * PI / 180.0

    private const val CIRCLE_ASPECT_MIN = 0.80

    private const val RECT_CORNER_FRAC = 0.12

    private const val RECT_CORNER_SHORT_FRAC = 0.35

    private const val AXIS_SNAP_DEG = 8.0

    private val AXIS_SNAP_RAD = AXIS_SNAP_DEG * PI / 180.0

    private const val EDGE_DEV_FRAC = 0.06

    private const val EDGE_DEV_SHORT_FRAC = 0.25

    private const val CORNER_FIT_TRIM = 0.25

    private const val CORNER_FIT_MIN_SIN = 0.25

    private const val CORNER_FIT_REACH = 0.4

    private const val MAX_POLY_VERTS = 12

    private const val CURVE_FIT_TOL_FRAC = 0.09

    private const val CURVE_SAMPLES = 64

    private const val CAPSULE_MAX_ASPECT = 0.75

    private const val CAPSULE_FIT = 0.15

    private const val CAPSULE_OVER_BOX = 0.45

    private const val CAPSULE_MIN_END_POINTS = 4

    fun recognize(samples: List<Sample>): RecognizedShape? = recognizePoints(samples.map { it.pos })

    fun recognizePoints(points: List<Pt>): RecognizedShape? {
        if (points.size < MIN_POINTS) return null
        val bbox = Rect.bounding(points)
        val diag = hypot(bbox.w, bbox.h)
        if (diag < MIN_DIAGONAL) return null

        val closed = points.first().distanceTo(points.last()) <= CLOSED_GAP_FRAC * diag
        return if (closed) recognizeClosed(points, bbox, diag) else recognizeOpen(points, bbox, diag)
    }

    private fun recognizeOpen(points: List<Pt>, bbox: Rect, diag: Double): RecognizedShape? {
        val tol = edgeTol(bbox, diag)
        val first = points.first()
        val last = points.last()
        // A stroke hugging its chord snaps to a straight line.
        val chord = first.distanceTo(last)
        if (chord > 1e-6) {
            val maxDev = points.maxOf { Geometry.distancePointToSegment(it, first, last) }
            if (maxDev / chord <= LINE_DEV_FRAC) {
                val ends = snapAxisAligned(listOf(first, last), closed = false)
                return RecognizedShape(ShapeKind.LINE, ends[0], ends[1])
            }
        }
        val path = resample(points, RESAMPLE_N)
        // A multi-segment zig-zag has sharp corners joined by straight runs -> polyline.
        polylineFrom(path, cornerPeaks(path, wrap = false), tol)?.let { return it }
        // Otherwise a smooth freehand curve (a C, an S, a flowing open stroke): snap it to a single
        // clean cubic Bézier, or leave it as ink if one cubic can't follow it.
        curveFrom(path, diag)?.let { return it }
        // Neither: retry the corner reading at tighter windows, which is what a run with a short
        // edge (a flat staircase riser, a traced long rectangle left open) needs.
        val fine = resample(points, FINE_RESAMPLE_N)
        for (k in FINE_CORNER_K) {
            polylineFrom(fine, cornerPeaks(fine, wrap = false, window = k), tol, FINE_MAX_VERTS - 2)
                ?.let { return it }
        }
        return null
    }

    private fun polylineFrom(
        path: List<Pt>,
        peaks: List<Int>,
        tol: Double,
        maxCorners: Int = MAX_POLY_VERTS,
    ): RecognizedShape? {
        if (peaks.isEmpty() || peaks.size > maxCorners) return null
        val vertIdx = listOf(0) + peaks + listOf(path.size - 1)
        if (!edgesStraight(path, vertIdx, wrap = false, tol)) return null
        val kept = dropCollinear(refineCorners(path, vertIdx, wrap = false), closed = false, tol)
        val verts = snapAxisAligned(kept, closed = false)
        val box = Rect.bounding(verts)
        if (min(box.w, box.h) < 1e-9) return null // snapped flat: a straight line, not a zig-zag
        return RecognizedShape(ShapeKind.POLYLINE, box.topLeft, Pt(box.right, box.bottom), verts)
    }

    private fun curveFrom(path: List<Pt>, diag: Double): RecognizedShape? {
        val controls = CubicFit.fit(path, CURVE_FIT_TOL_FRAC * diag) ?: return null
        val box = Rect.bounding(CubicFit.sample(controls, CURVE_SAMPLES))
        return RecognizedShape(ShapeKind.CURVE, box.topLeft, Pt(box.right, box.bottom), controls = controls)
    }

    private fun recognizeClosed(points: List<Pt>, bbox: Rect, diag: Double): RecognizedShape? {
        // Resample evenly around the loop (including the closing segment) so the corner/roundness
        // tests are insensitive to where the stroke started and to uneven sampling speed.
        val loop = resampleClosed(points, RESAMPLE_N)
        // On its own axes, minus any lap past the start, and dense enough for a thin loop's ends.
        val axes = principalFrame(resampleClosed(withoutLap(points), FINE_RESAMPLE_N))

        // Before the corners, since a thin capsule's round ends can read as a box's corners.
        if (axes != null && isCapsule(axes)) return axes.shape(ShapeKind.CAPSULE)

        // Sharp, straight-edged corners win: that is what tells a hexagon from a circle.
        polygonFrom(loop, cornerPeaks(loop, wrap = true), bbox, diag)?.let { return it }

        // No clean corners: a round outline snaps to an ellipse (a circle when nearly round).
        roundFrom(loop, bbox, axes)?.let { return it }

        // Neither corners nor a round fit, so the corner window may have swallowed a short edge:
        // retry on a denser loop with tighter windows. This is what recovers a long thin rectangle,
        // whose two ends are closer together than one default window is wide.
        val fine = resampleClosed(points, FINE_RESAMPLE_N)
        for (k in FINE_CORNER_K) {
            polygonFrom(fine, cornerPeaks(fine, wrap = true, window = k), bbox, diag, FINE_MAX_VERTS)
                ?.let { return it }
        }
        return null
    }

    private fun polygonFrom(
        loop: List<Pt>,
        peaks: List<Int>,
        bbox: Rect,
        diag: Double,
        maxCorners: Int = MAX_POLY_VERTS,
    ): RecognizedShape? {
        if (peaks.size !in 3..maxCorners) return null
        val tol = edgeTol(bbox, diag)
        if (!edgesStraight(loop, peaks, wrap = true, tol)) return null
        val verts = dropCollinear(refineCorners(loop, peaks, wrap = true), closed = true, tol)
        if (verts.size < 3) return null
        if (verts.size == 4 && isAxisAlignedRect(verts, bbox, diag)) {
            return RecognizedShape(ShapeKind.RECTANGLE, bbox.topLeft, Pt(bbox.right, bbox.bottom))
        }
        // A 4-gon that the stroke agrees is a box becomes an exact one, squared on its long edges.
        val squared = if (verts.size == 4) rectangleFit(loop, verts, tol) else null
        val snapped = snapAxisAligned(squared ?: verts, closed = true)
        val box = Rect.bounding(snapped)
        if (min(box.w, box.h) < 1e-9) return null // snapped flat: the corners were never a shape
        // Every edge straightened flat: the 4-gon is a rectangle, so hand it over as one.
        if (snapped.size == 4 && isUprightQuad(snapped)) {
            return RecognizedShape(ShapeKind.RECTANGLE, box.topLeft, Pt(box.right, box.bottom))
        }
        return RecognizedShape(ShapeKind.POLYGON, box.topLeft, Pt(box.right, box.bottom), snapped)
    }

    private fun roundFrom(loop: List<Pt>, bbox: Rect, axes: Frame?): RecognizedShape? {
        val upright = ellipseResidual(loop, bbox)
        val along = if (axes != null) ellipseResidual(axes.local, axes.box) else Double.MAX_VALUE
        if (axes != null && along <= ELLIPSE_RESIDUAL_FRAC) {
            if (abs(axes.turn) > AXIS_SNAP_RAD && axes.aspect < CIRCLE_ASPECT_MIN && along < upright) {
                return axes.shape(ShapeKind.ELLIPSE)
            }
            // Nearly upright, but too thin for its bounds to read it: set upright on its own axes.
            if (upright > ELLIPSE_RESIDUAL_FRAC) return ellipseOrCircle(axes.upright)
        }
        return if (upright <= ELLIPSE_RESIDUAL_FRAC) ellipseOrCircle(bbox) else null
    }

    private fun isCapsule(f: Frame): Boolean {
        if (f.aspect > CAPSULE_MAX_ASPECT) return false
        val box = f.box
        val capsule = rms(f.local) { toCapsule(it, box) }
        if (capsule > CAPSULE_FIT * min(box.w, box.h) / 2.0) return false
        if (capsule > rms(f.local) { toOval(it, box) }) return false
        // A box's rounded corners fit as well elsewhere; only each end's diagonal tells them apart.
        val half = abs(box.w - box.h) / 2.0
        val long = box.w >= box.h
        val diagonals = f.local.filter {
            val along = abs(if (long) it.x - box.centerX else it.y - box.centerY) - half
            val turn = atan2(abs(if (long) it.y - box.centerY else it.x - box.centerX), along)
            along > 0.0 && turn in PI / 8.0..3.0 * PI / 8.0
        }
        if (diagonals.size < CAPSULE_MIN_END_POINTS) return false
        return rms(diagonals) { toCapsule(it, box) } <= CAPSULE_OVER_BOX * rms(diagonals) { toBox(it, box) }
    }

    private fun toCapsule(p: Pt, box: Rect): Double {
        val r = min(box.w, box.h) / 2.0
        val long = box.w >= box.h
        val along = abs(if (long) p.x - box.centerX else p.y - box.centerY)
        val across = if (long) p.y - box.centerY else p.x - box.centerX
        return hypot(max(along - (max(box.w, box.h) / 2.0 - r), 0.0), across) - r
    }

    private fun toBox(p: Pt, box: Rect): Double {
        val dx = abs(p.x - box.centerX) - box.w / 2.0
        val dy = abs(p.y - box.centerY) - box.h / 2.0
        return if (dx <= 0.0 && dy <= 0.0) max(dx, dy) else hypot(max(dx, 0.0), max(dy, 0.0))
    }

    private fun toOval(p: Pt, box: Rect): Double {
        val rx = box.w / 2.0
        val ry = box.h / 2.0
        val x = p.x - box.centerX
        val y = p.y - box.centerY
        val grad = 2.0 * hypot(x / (rx * rx), y / (ry * ry))
        return if (grad > 1e-12) (x * x / (rx * rx) + y * y / (ry * ry) - 1.0) / grad else min(rx, ry)
    }

    private inline fun rms(points: List<Pt>, dist: (Pt) -> Double): Double {
        var sumSq = 0.0
        for (p in points) {
            val d = dist(p)
            sumSq += d * d
        }
        return sqrt(sumSq / points.size)
    }

    private class Frame(val turn: Double, val local: List<Pt>, val box: Rect) {
        val aspect: Double get() = min(box.w, box.h) / max(box.w, box.h)

        val upright: Rect
            get() {
                val c = box.center
                val x = c.x * cos(turn) - c.y * sin(turn)
                val y = c.x * sin(turn) + c.y * cos(turn)
                return Rect(x - box.w / 2.0, y - box.h / 2.0, box.w, box.h)
            }

        fun shape(kind: ShapeKind): RecognizedShape {
            val r = upright
            return RecognizedShape(kind, r.topLeft, Pt(r.right, r.bottom), rotation = if (abs(turn) <= AXIS_SNAP_RAD) 0.0 else turn)
        }
    }

    private fun principalFrame(loop: List<Pt>): Frame? {
        var sx = 0.0
        var sy = 0.0
        for (p in loop) {
            sx += p.x
            sy += p.y
        }
        val cx = sx / loop.size
        val cy = sy / loop.size
        var xx = 0.0
        var yy = 0.0
        var xy = 0.0
        for (p in loop) {
            val dx = p.x - cx
            val dy = p.y - cy
            xx += dx * dx
            yy += dy * dy
            xy += dx * dy
        }
        var turn = 0.5 * atan2(2.0 * xy, xx - yy)
        if (turn > PI / 4.0) turn -= PI / 2.0 else if (turn < -PI / 4.0) turn += PI / 2.0
        val cs = cos(turn)
        val sn = sin(turn)
        val local = loop.map { Pt(it.x * cs + it.y * sn, -it.x * sn + it.y * cs) }
        val box = Rect.bounding(local)
        if (min(box.w, box.h) < 1e-6) return null
        return Frame(turn, local, box)
    }

    private fun withoutLap(points: List<Pt>): List<Pt> {
        val total = pathLength(points)
        var walked = 0.0
        var best = points.size - 1
        var bestD = Double.MAX_VALUE
        for (i in 1 until points.size) {
            walked += points[i - 1].distanceTo(points[i])
            if (walked < total / 2.0) continue
            val d = points[i].distanceTo(points[0])
            if (d < bestD) {
                bestD = d
                best = i
            }
        }
        return if (best < points.size - 1) points.subList(0, best + 1) else points
    }

    private fun ellipseOrCircle(bbox: Rect): RecognizedShape {
        val longAxis = max(bbox.w, bbox.h)
        val shortAxis = min(bbox.w, bbox.h)
        val aspect = if (longAxis > 1e-9) shortAxis / longAxis else 1.0
        if (aspect < CIRCLE_ASPECT_MIN) {
            return RecognizedShape(ShapeKind.ELLIPSE, bbox.topLeft, Pt(bbox.right, bbox.bottom))
        }
        val r = (bbox.w + bbox.h) / 4.0
        val cx = bbox.centerX
        val cy = bbox.centerY
        return RecognizedShape(ShapeKind.ELLIPSE, Pt(cx - r, cy - r), Pt(cx + r, cy + r))
    }

    private fun refineCorners(path: List<Pt>, vertIdx: List<Int>, wrap: Boolean): List<Pt> {
        val m = vertIdx.size
        val raw = vertIdx.map { path[it] }
        if (m < 3) return raw
        val edges = if (wrap) m else m - 1
        val lines = arrayOfNulls<Pair<Pt, Pt>>(edges) // (a point on the line, its unit direction)
        for (e in 0 until edges) lines[e] = fitEdgeLine(path, vertIdx[e], vertIdx[(e + 1) % m], wrap)
        return List(m) { i ->
            val inEdge = if (wrap) (i - 1 + m) % m else i - 1
            if (inEdge < 0 || i >= edges) return@List raw[i] // an open path's two ends
            val a = lines[inEdge] ?: return@List raw[i]
            val b = lines[i] ?: return@List raw[i]
            val cross = a.second.x * b.second.y - a.second.y * b.second.x
            if (abs(cross) < CORNER_FIT_MIN_SIN) return@List raw[i]
            val wx = b.first.x - a.first.x
            val wy = b.first.y - a.first.y
            val t = (wx * b.second.y - wy * b.second.x) / cross
            val hit = Pt(a.first.x + t * a.second.x, a.first.y + t * a.second.y)
            val reach = CORNER_FIT_REACH * min(
                raw[i].distanceTo(raw[(i - 1 + m) % m]),
                raw[i].distanceTo(raw[(i + 1) % m]),
            )
            if (hit.distanceTo(raw[i]) > reach) raw[i] else hit
        }
    }

    private fun fitEdgeLine(path: List<Pt>, i0: Int, i1: Int, wrap: Boolean): Pair<Pt, Pt>? {
        val n = path.size
        val span = if (wrap) (i1 - i0 + n) % n else i1 - i0
        if (span < 3) return null
        val trim = (span * CORNER_FIT_TRIM).toInt().coerceAtLeast(1)
        val from = trim
        val to = span - trim
        if (to - from < 1) return null
        var sx = 0.0
        var sy = 0.0
        val count = to - from + 1
        for (s in from..to) {
            val p = path[(i0 + s) % n]
            sx += p.x
            sy += p.y
        }
        val cx = sx / count
        val cy = sy / count
        var xx = 0.0
        var yy = 0.0
        var xy = 0.0
        for (s in from..to) {
            val p = path[(i0 + s) % n]
            val dx = p.x - cx
            val dy = p.y - cy
            xx += dx * dx
            yy += dy * dy
            xy += dx * dy
        }
        if (xx + yy < 1e-12) return null
        val theta = 0.5 * atan2(2.0 * xy, xx - yy)
        return Pt(cx, cy) to Pt(cos(theta), sin(theta))
    }

    private fun dropCollinear(verts: List<Pt>, closed: Boolean, tol: Double): List<Pt> {
        val floor = if (closed) 3 else 2
        val out = ArrayList(verts)
        var i = if (closed) 0 else 1
        while (out.size > floor && i < out.size - (if (closed) 0 else 1)) {
            val prev = out[(i - 1 + out.size) % out.size]
            val next = out[(i + 1) % out.size]
            if (Geometry.distancePointToSegment(out[i], prev, next) <= tol) out.removeAt(i) else i++
        }
        return out
    }

    private fun rectangleFit(loop: List<Pt>, verts: List<Pt>, tol: Double): List<Pt>? {
        val edges = List(4) { verts[(it + 1) % 4] - verts[it] }
        val evenPair = edges[0].length() + edges[2].length() >= edges[1].length() + edges[3].length()
        val a = if (evenPair) edges[0] else edges[1]
        val b = if (evenPair) edges[2] else edges[3] // the opposite edge, which runs the other way
        val dx = a.x - b.x
        val dy = a.y - b.y
        val len = hypot(dx, dy)
        if (len < 1e-9) return null
        val ux = dx / len
        val uy = dy / len
        var minU = Double.MAX_VALUE
        var maxU = -Double.MAX_VALUE
        var minV = Double.MAX_VALUE
        var maxV = -Double.MAX_VALUE
        for (p in loop) {
            val pu = p.x * ux + p.y * uy
            val pv = -p.x * uy + p.y * ux
            minU = min(minU, pu)
            maxU = max(maxU, pu)
            minV = min(minV, pv)
            maxV = max(maxV, pv)
        }
        for (p in loop) {
            val pu = p.x * ux + p.y * uy
            val pv = -p.x * uy + p.y * ux
            val toOutline = min(min(pu - minU, maxU - pu), min(pv - minV, maxV - pv))
            if (toOutline > tol) return null
        }
        return listOf(
            Pt(minU, minV), Pt(maxU, minV), Pt(maxU, maxV), Pt(minU, maxV),
        ).map { Pt(it.x * ux - it.y * uy, it.x * uy + it.y * ux) }
    }

    private fun isUprightQuad(verts: List<Pt>): Boolean {
        for (i in verts.indices) {
            val a = verts[i]
            val b = verts[(i + 1) % verts.size]
            val horiz = abs(a.y - b.y) < 1e-9 && abs(a.x - b.x) > 1e-9
            val vert = abs(a.x - b.x) < 1e-9 && abs(a.y - b.y) > 1e-9
            if (!horiz && !vert) return false
        }
        // Two of each is the only way four axis-aligned edges close up, so it is a box.
        return verts.indices.count { abs(verts[it].y - verts[(it + 1) % verts.size].y) < 1e-9 } == 2
    }

    private fun isAxisAlignedRect(verts: List<Pt>, bbox: Rect, diag: Double): Boolean {
        val corners = listOf(
            Pt(bbox.left, bbox.top), Pt(bbox.right, bbox.top),
            Pt(bbox.right, bbox.bottom), Pt(bbox.left, bbox.bottom),
        )
        val tol = min(RECT_CORNER_FRAC * diag, RECT_CORNER_SHORT_FRAC * min(bbox.w, bbox.h))
        val used = BooleanArray(corners.size)
        for (v in verts) {
            var best = -1
            var bestD = Double.MAX_VALUE
            for (c in corners.indices) {
                if (used[c]) continue
                val d = v.distanceTo(corners[c])
                if (d < bestD) {
                    bestD = d
                    best = c
                }
            }
            if (best < 0 || bestD > tol) return false
            used[best] = true
        }
        return true
    }

    private fun cornerPeaks(path: List<Pt>, wrap: Boolean, window: Int = 0): List<Int> {
        val n = path.size
        if (n < 8) return emptyList()
        val k = if (window > 0) window else (n / 12).coerceAtLeast(2)
        val turns = DoubleArray(n) { i ->
            if (!wrap && (i - k < 0 || i + k >= n)) {
                0.0
            } else {
                val prev = path[(i - k + n) % n]
                val cur = path[i]
                val next = path[(i + k) % n]
                angleBetween(cur - prev, next - cur)
            }
        }
        val corner = BooleanArray(n) { turns[it] >= CORNER_ANGLE_RAD && isSharpCorner(path, it, wrap) }
        val startAt = if (wrap) {
            var minIdx = 0
            for (i in 1 until n) if (turns[i] < turns[minIdx]) minIdx = i
            minIdx
        } else {
            0
        }
        val peaks = ArrayList<Int>()
        var i = 0
        while (i < n) {
            val gi = (startAt + i) % n
            if (corner[gi]) {
                var bestIdx = gi
                var bestTurn = turns[gi]
                i++
                while (i < n) {
                    val gj = (startAt + i) % n
                    if (!corner[gj]) break
                    if (turns[gj] > bestTurn) {
                        bestTurn = turns[gj]
                        bestIdx = gj
                    }
                    i++
                }
                peaks.add(bestIdx)
            } else {
                i++
            }
        }
        peaks.sort()
        return peaks
    }

    private fun isSharpCorner(path: List<Pt>, i: Int, wrap: Boolean): Boolean {
        val n = path.size
        val kt = 2
        if (!wrap && (i - kt < 0 || i + kt >= n)) return true // at an open end; endpoints handled elsewhere
        val prev = path[(i - kt + n) % n]
        val cur = path[i]
        val next = path[(i + kt) % n]
        return angleBetween(cur - prev, next - cur) >= SHARP_CORNER_RAD
    }

    private fun edgeTol(bbox: Rect, diag: Double): Double =
        min(EDGE_DEV_FRAC * diag, EDGE_DEV_SHORT_FRAC * min(bbox.w, bbox.h))

    private fun edgesStraight(path: List<Pt>, vertIdx: List<Int>, wrap: Boolean, tol: Double): Boolean {
        val n = path.size
        val m = vertIdx.size
        if (m < 2) return false
        val edges = if (wrap) m else m - 1
        for (e in 0 until edges) {
            val i0 = vertIdx[e]
            val i1 = vertIdx[(e + 1) % m]
            val a = path[i0]
            val b = path[i1]
            var j = i0
            while (j != i1) {
                if (Geometry.distancePointToSegment(path[j], a, b) > tol) return false
                j = (j + 1) % n
                if (!wrap && j == 0) break // an open path never wraps past its end
            }
        }
        return true
    }

    private fun snapAxisAligned(verts: List<Pt>, closed: Boolean): List<Pt> {
        val m = verts.size
        if (m < 2) return verts
        val xGroup = IntArray(m) { it }
        val yGroup = IntArray(m) { it }
        val edges = if (closed) m else m - 1
        for (e in 0 until edges) {
            val a = verts[e]
            val b = verts[(e + 1) % m]
            val dx = b.x - a.x
            val dy = b.y - a.y
            if (hypot(dx, dy) < 1e-9) continue
            val fromHoriz = atan2(abs(dy), abs(dx)) // 0 = horizontal, PI/2 = vertical
            when {
                fromHoriz <= AXIS_SNAP_RAD -> ufUnion(yGroup, e, (e + 1) % m)
                fromHoriz >= PI / 2.0 - AXIS_SNAP_RAD -> ufUnion(xGroup, e, (e + 1) % m)
            }
        }
        val xMean = groupMeans(xGroup, DoubleArray(m) { verts[it].x })
        val yMean = groupMeans(yGroup, DoubleArray(m) { verts[it].y })
        return List(m) { Pt(xMean[it], yMean[it]) }
    }

    private fun ufFind(group: IntArray, i: Int): Int {
        var root = i
        while (group[root] != root) root = group[root]
        var cur = i
        while (group[cur] != cur) {
            val next = group[cur]
            group[cur] = root
            cur = next
        }
        return root
    }

    private fun ufUnion(group: IntArray, a: Int, b: Int) {
        group[ufFind(group, a)] = ufFind(group, b)
    }

    private fun groupMeans(group: IntArray, coords: DoubleArray): DoubleArray {
        val sum = HashMap<Int, Double>()
        val count = HashMap<Int, Int>()
        for (i in coords.indices) {
            val root = ufFind(group, i)
            sum[root] = (sum[root] ?: 0.0) + coords[i]
            count[root] = (count[root] ?: 0) + 1
        }
        return DoubleArray(coords.size) { val root = ufFind(group, it); sum[root]!! / count[root]!! }
    }

    private fun ellipseResidual(loop: List<Pt>, bbox: Rect): Double {
        val cx = bbox.center.x
        val cy = bbox.center.y
        val rx = (bbox.w / 2.0).coerceAtLeast(1e-6)
        val ry = (bbox.h / 2.0).coerceAtLeast(1e-6)
        var sumSq = 0.0
        for (p in loop) {
            val nx = (p.x - cx) / rx
            val ny = (p.y - cy) / ry
            val d = sqrt(nx * nx + ny * ny) - 1.0
            sumSq += d * d
        }
        return sqrt(sumSq / loop.size)
    }

    private fun angleBetween(u: Pt, v: Pt): Double {
        val lu = u.length()
        val lv = v.length()
        if (lu < 1e-9 || lv < 1e-9) return 0.0
        val cos = ((u.x * v.x + u.y * v.y) / (lu * lv)).coerceIn(-1.0, 1.0)
        return acos(cos)
    }

    private fun resampleClosed(points: List<Pt>, n: Int): List<Pt> =
        resample(points + points.first(), n + 1).let { if (it.size > n) it.subList(0, n) else it }

    private fun resample(points: List<Pt>, n: Int): List<Pt> {
        if (points.size <= 1 || n <= 1) return points
        val total = pathLength(points)
        if (total < 1e-9) return List(n) { points.first() }
        val step = total / (n - 1)
        val out = ArrayList<Pt>(n)
        out.add(points.first())
        var prev = points.first()
        var accum = 0.0
        var i = 1
        while (i < points.size && out.size < n) {
            val curr = points[i]
            val seg = prev.distanceTo(curr)
            if (seg < 1e-12) {
                i++
                continue
            }
            if (accum + seg >= step) {
                val t = (step - accum) / seg
                val np = Pt(prev.x + t * (curr.x - prev.x), prev.y + t * (curr.y - prev.y))
                out.add(np)
                prev = np
                accum = 0.0
            } else {
                accum += seg
                prev = curr
                i++
            }
        }
        while (out.size < n) out.add(points.last())
        return out
    }

    private fun pathLength(points: List<Pt>): Double {
        var len = 0.0
        for (i in 1 until points.size) len += points[i - 1].distanceTo(points[i])
        return len
    }
}
