package com.xnotes.core.shapes

import com.xnotes.core.geometry.Flip
import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect
import com.xnotes.core.pal.FillRule
import com.xnotes.core.vector.VectorContour
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

class ConnectionPoint(val at: Pt, val normals: List<Pt>)

class ShapeGeometry(
    val paths: List<ShapePath>,
    val corners: List<Pt> = emptyList(),
    val connections: List<ConnectionPoint> = emptyList(),
    val textRect: Rect,
) {
    fun flipped(flip: Flip, box: Rect): ShapeGeometry {
        if (flip == Flip.NONE) return this
        val f = { p: Pt -> flip.map(p, box) }
        return ShapeGeometry(
            paths.map { it.mapped(f) },
            corners.map(f),
            connections.map { c -> ConnectionPoint(f(c.at), c.normals.map(flip::direction)) },
            flip.map(textRect, box),
        )
    }
}

class KnobDef(
    val position: (box: Rect, adj: DoubleArray, n: Int) -> Pt,
    val drag: (to: Pt, box: Rect, adj: DoubleArray, n: Int) -> DoubleArray,
    val reframe: ((to: Pt, box: Rect) -> Rect)? = null,
)

class ShapeParams(
    val adj: DoubleArray = DoubleArray(0),
    val n: Int = 0,
    val path: List<VectorContour>? = null,
    val width: Double = 2.0,
)

enum class CountKind { SIDES, POINTS, TICKS, CELLS }

abstract class ShapeKind internal constructor(val id: String) {

    abstract val isClosed: Boolean
    val isOpen: Boolean get() = !isClosed

    open val isEndpointShape: Boolean get() = false

    open val isFree: Boolean get() = false

    open val pointEditable: Boolean get() = true

    open val takesLabel: Boolean get() = true

    open val keepsAspect: Boolean get() = false

    open val iconAspect: Double get() = 1.0

    open fun perfectAspect(n: Int): Double = 1.0

    open val staysInBox: Boolean get() = true

    open val defaultAdj: DoubleArray get() = NO_ADJ
    open val defaultN: Int get() = 0

    open val nRange: IntRange? get() = null

    open val countKind: CountKind get() = CountKind.SIDES

    open val defaultHeadStart: Head get() = Head.NONE
    open val defaultHeadEnd: Head get() = Head.NONE

    open val knobs: List<KnobDef> get() = emptyList()

    open val flips: Flip get() = Flip.XY

    open val dragFlips: Flip get() = flips

    fun adjOf(adj: DoubleArray, i: Int): Double = adj.getOrNull(i)?.takeIf { it.isFinite() } ?: defaultAdj[i]

    val isLegacy: Boolean get() = id in LEGACY_IDS

    abstract fun build(box: Rect, p: ShapeParams): ShapeGeometry

    override fun toString(): String = id

    companion object {
        private val NO_ADJ = DoubleArray(0)
        private val LEGACY_IDS = setOf("line", "arrow", "rectangle", "ellipse", "circle", "triangle", "polygon", "polyline", "curve")

        val LINE: ShapeKind = EndpointKind("line", Head.NONE)
        val ARROW: ShapeKind = EndpointKind("arrow", Head.OPEN)
        val RECTANGLE: ShapeKind = RectangleKind("rectangle", keepsAspect = false)
        val ELLIPSE: ShapeKind = EllipseKind("ellipse", keepsAspect = false)
        val CIRCLE: ShapeKind = EllipseKind("circle", keepsAspect = true)
        val TRIANGLE: ShapeKind = TriangleKind("triangle")
        val POLYGON: ShapeKind = FreeKind("polygon", closed = true)
        val POLYLINE: ShapeKind = FreeKind("polyline", closed = false)
        val CURVE: ShapeKind = FreeKind("curve", closed = false)

        val ROUNDED_RECT: ShapeKind = RoundedRectKind("rounded_rect", capsule = false)
        val SQUARE: ShapeKind = RectangleKind("square", keepsAspect = true)
        val CAPSULE: ShapeKind = RoundedRectKind("capsule", capsule = true)
        val RIGHT_TRIANGLE: ShapeKind = RightTriangleKind("right_triangle")
        val DIAMOND: ShapeKind = DiamondKind("diamond")
        val PARALLELOGRAM: ShapeKind = ParallelogramKind("parallelogram")
        val TRAPEZOID: ShapeKind = TrapezoidKind("trapezoid")
        val REGULAR_POLYGON: ShapeKind = RegularPolygonKind("regular_polygon")
        val STAR: ShapeKind = StarKind("star")
        val CROSS: ShapeKind = CrossKind("cross")
        val HEART: ShapeKind = HeartKind("heart")
        val CLOUD: ShapeKind = CloudKind("cloud")
        val RING: ShapeKind = RingKind("ring")
        val PIE: ShapeKind = SliceKind("pie", pie = true)
        val ARC: ShapeKind = SliceKind("arc", pie = false)

        val GLYPHS: ShapeKind = GlyphsKind("glyphs")

        val FILL: ShapeKind = FillKind("fill")

        val all: List<ShapeKind> by lazy {
            listOf(
                LINE, ARROW, RECTANGLE, ELLIPSE, CIRCLE, TRIANGLE, POLYGON, POLYLINE, CURVE,
                ROUNDED_RECT, SQUARE, CAPSULE, RIGHT_TRIANGLE, DIAMOND, PARALLELOGRAM, TRAPEZOID,
                REGULAR_POLYGON, STAR, CROSS, HEART, CLOUD, RING, PIE, ARC, GLYPHS, FILL,
            ) + FlowchartKinds.all + ArrowKinds.all + SolidMathKinds.all
        }

        private val byId: Map<String, ShapeKind> by lazy { all.associateBy { it.id } }

        val DRAW_TOOL_KINDS = listOf(LINE, ARROW, RECTANGLE, ELLIPSE, CIRCLE, TRIANGLE)

        fun fromId(id: String?): ShapeKind = fromIdOrNull(id) ?: RECTANGLE

        fun fromIdOrNull(id: String?): ShapeKind? = id?.let { byId[it] }

        internal fun inset(box: Rect, frac: Double = 0.06): Rect {
            val d = minOf(box.w, box.h) * frac
            return Rect(box.x + d, box.y + d, (box.w - 2 * d).coerceAtLeast(0.0), (box.h - 2 * d).coerceAtLeast(0.0))
        }

        internal fun polygonConnections(corners: List<Pt>): List<ConnectionPoint> {
            val n = corners.size
            if (n < 3) return corners.map { ConnectionPoint(it, emptyList()) }
            val area = signedArea(corners)
            val normals = List(n) { i -> edgeNormal(corners[i], corners[(i + 1) % n], area) }
            val out = ArrayList<ConnectionPoint>(2 * n)
            for (i in 0 until n) out.add(ConnectionPoint(corners[i], listOf(normals[(i + n - 1) % n], normals[i])))
            for (i in 0 until n) {
                val a = corners[i]
                val b = corners[(i + 1) % n]
                out.add(ConnectionPoint(Pt((a.x + b.x) / 2.0, (a.y + b.y) / 2.0), listOf(normals[i])))
            }
            return out
        }

        internal fun edgeNormal(a: Pt, b: Pt, area: Double): Pt {
            val dx = b.x - a.x
            val dy = b.y - a.y
            val len = hypot(dx, dy)
            if (len < 1e-12) return Pt.ZERO
            // Screen space is y-down, so a positive shoelace area runs clockwise on screen.
            return if (area >= 0.0) Pt(dy / len, -dx / len) else Pt(-dy / len, dx / len)
        }

        internal fun signedArea(pts: List<Pt>): Double {
            var a = 0.0
            for (i in pts.indices) {
                val p = pts[i]
                val q = pts[(i + 1) % pts.size]
                a += p.x * q.y - q.x * p.y
            }
            return a / 2.0
        }
    }
}

private class EndpointKind(id: String, override val defaultHeadEnd: Head) : ShapeKind(id) {
    override val isClosed get() = false
    override val isEndpointShape get() = true
    override val staysInBox get() = false
    override val flips get() = Flip.NONE
    override fun build(box: Rect, p: ShapeParams): ShapeGeometry =
        ShapeGeometry(listOf(ShapePath.polyline(listOf(box.topLeft, Pt(box.right, box.bottom)))), textRect = box)
}

internal class RectangleKind(id: String, override val keepsAspect: Boolean) : ShapeKind(id) {
    override val isClosed get() = true
    override val iconAspect get() = if (keepsAspect) 1.0 else 4.0 / 3.0
    override val flips get() = Flip.NONE
    override fun build(box: Rect, p: ShapeParams): ShapeGeometry {
        val corners = listOf(Pt(box.left, box.top), Pt(box.right, box.top), Pt(box.right, box.bottom), Pt(box.left, box.bottom))
        return ShapeGeometry(listOf(ShapePath.polygon(corners)), corners, polygonConnections(corners), inset(box))
    }
}

private class EllipseKind(id: String, override val keepsAspect: Boolean) : ShapeKind(id) {
    override val isClosed get() = true
    override val iconAspect get() = if (keepsAspect) 1.0 else 1.5
    override val flips get() = Flip.NONE
    override fun build(box: Rect, p: ShapeParams): ShapeGeometry {
        val cx = box.centerX
        val cy = box.centerY
        val rx = box.w / 2.0
        val ry = box.h / 2.0
        val connections = ellipseConnections(box)
        // The biggest box inside an ellipse is the one inscribed at 45 degrees.
        val k = 1.0 / sqrt(2.0)
        val text = Rect(cx - rx * k, cy - ry * k, 2 * rx * k, 2 * ry * k)
        return ShapeGeometry(listOf(ShapePath.ellipse(cx, cy, rx, ry)), emptyList(), connections, text)
    }
}

private class TriangleKind(id: String) : ShapeKind(id) {
    override val isClosed get() = true
    override val iconAspect get() = 1.2
    override val defaultAdj = doubleArrayOf(0.5)
    override val knobs = listOf(
        KnobDef(
            position = { box, adj, _ -> Pt(box.left + box.w * adjOf(adj, 0), box.top) },
            drag = { to, box, _, _ -> doubleArrayOf(if (box.w > 0.0) ((to.x - box.left) / box.w).coerceIn(0.0, 1.0) else 0.5) },
        ),
    )
    // Left to right it only changes once the knob slides the apex off centre.
    override val dragFlips get() = Flip.Y
    // Equilateral.
    override fun perfectAspect(n: Int) = 2.0 / sqrt(3.0)
    override fun build(box: Rect, p: ShapeParams): ShapeGeometry {
        val apex = Pt(box.left + box.w * adjOf(p.adj, 0), box.top)
        val corners = listOf(apex, Pt(box.right, box.bottom), Pt(box.left, box.bottom))
        // The widest box a triangle holds is half its width and half its height, on the base.
        val text = Rect(box.x + box.w / 4.0, box.y + box.h / 2.0, box.w / 2.0, box.h / 2.0)
        return ShapeGeometry(listOf(ShapePath.polygon(corners)), corners, polygonConnections(corners), text)
    }
}

private class GlyphsKind(id: String) : ShapeKind(id) {
    override val isClosed get() = true
    override val isFree get() = true
    override val pointEditable get() = false
    override val takesLabel get() = false
    override val flips get() = Flip.NONE
    override fun build(box: Rect, p: ShapeParams): ShapeGeometry =
        ShapeGeometry(listOf(ShapePath(FreePath.place(p.path.orEmpty(), box), PathRole.FILL_ONLY, FillRule.NONZERO)), textRect = box)
}

private class FillKind(id: String) : ShapeKind(id) {
    override val isClosed get() = true
    override val isFree get() = true
    override val pointEditable get() = false
    override val takesLabel get() = false
    override val flips get() = Flip.NONE
    override fun build(box: Rect, p: ShapeParams): ShapeGeometry =
        ShapeGeometry(listOf(ShapePath(FreePath.place(p.path.orEmpty(), box), PathRole.FILL_ONLY, FillRule.EVEN_ODD)), textRect = box)
}

private class FreeKind(id: String, private val closed: Boolean) : ShapeKind(id) {
    override val isClosed get() = closed
    override val isFree get() = true
    override val flips get() = Flip.NONE
    override fun build(box: Rect, p: ShapeParams): ShapeGeometry {
        val contours = FreePath.place(p.path.orEmpty(), box)
        val role = if (closed) PathRole.OUTLINE else PathRole.STROKE_ONLY
        val corners = contours.flatMap { FreePath.vertices(it) }
        val connections = if (closed && contours.size == 1) {
            polygonConnections(FreePath.vertices(contours[0]))
        } else {
            corners.map { ConnectionPoint(it, emptyList()) }
        }
        return ShapeGeometry(listOf(ShapePath(contours, role)), corners, connections, inset(box))
    }
}
