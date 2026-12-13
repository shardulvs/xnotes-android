package com.xnotes.core.model

import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect
import com.xnotes.core.shapes.ConnectionPoint
import com.xnotes.core.shapes.ConnectorRouter
import com.xnotes.core.shapes.Elbow
import com.xnotes.core.shapes.ShapeKind
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

object Glue {

    fun points(item: CanvasItem): List<ConnectionPoint> = when (item) {
        is ShapeItem -> if (item.shape == ShapeKind.GLYPHS || item.isFill) emptyList() else item.connectionPoints()
        is TextItem -> box(item.bounds(), 0.0)
        is ImageItem -> box(item.rect, item.angle)
        is ConnectorItem -> item.connectionPoints()
        else -> emptyList()
    }

    fun point(item: CanvasItem, index: Int): ConnectionPoint? = if (index < 0) null else points(item).getOrNull(index)

    fun accepts(item: CanvasItem): Boolean = when (item) {
        is TextItem, is ImageItem, is ConnectorItem -> true
        is ShapeItem -> points(item).isNotEmpty()
        else -> false
    }

    class Hit(val target: CanvasItem, val index: Int, val point: ConnectionPoint)

    fun nearest(items: List<CanvasItem>, p: Pt, reach: Double, skip: CanvasItem? = null): Hit? {
        var best: Hit? = null
        var bestDist = reach
        for (item in items) {
            if (item === skip || (skip != null && item is ConnectorItem && (item.start.target === skip || item.end.target === skip))) continue
            if (item.bounds().distanceTo(p) > reach) continue
            for ((i, cp) in points(item).withIndex()) {
                val d = cp.at.distanceTo(p)
                if (d <= bestDist) {
                    bestDist = d
                    best = Hit(item, i, cp)
                }
            }
        }
        return best
    }

    fun port(end: ConnectorEnd): ConnectorRouter.Port {
        val t = end.target ?: return ConnectorRouter.Port(end.at)
        val cp = point(t, end.point) ?: return ConnectorRouter.Port(end.at)
        return ConnectorRouter.Port(end.at, cp.normals, if (t is ConnectorItem) null else t.bounds())
    }

    fun reroute(c: ConnectorItem, nearby: List<CanvasItem>, margin: Double) {
        if (!c.routing.orthogonal) {
            c.waypoints = emptyList()
            return
        }
        val mid = (c.start.at + c.end.at) * 0.5
        val obstacles = nearby
            .filter { it !== c && it !== c.start.target && it !== c.end.target && it !is ConnectorItem && accepts(it) }
            .map { it.bounds() }
            .sortedBy { it.distanceTo(mid) }
            .take(MAX_OBSTACLES)
        c.elbow = Elbow.of(ConnectorRouter.route(port(c.start), port(c.end), obstacles, max(margin, c.clearance)))
    }

    fun routeArea(a: Pt, b: Pt, margin: Double): Rect {
        val r = Rect.fromPoints(a, b)
        return r.outset(max(margin * AREA_MARGINS, max(r.w, r.h) / 2.0))
    }

    private const val MAX_OBSTACLES = 80
    private const val AREA_MARGINS = 8.0

    private fun box(r: Rect, angle: Double): List<ConnectionPoint> {
        val corners = listOf(r.topLeft, Pt(r.right, r.top), Pt(r.right, r.bottom), Pt(r.left, r.bottom))
        if (angle == 0.0) return ShapeKind.polygonConnections(corners)
        val c = r.center
        val cs = cos(angle)
        val sn = sin(angle)
        return ShapeKind.polygonConnections(corners.map { Pt(c.x + (it.x - c.x) * cs - (it.y - c.y) * sn, c.y + (it.x - c.x) * sn + (it.y - c.y) * cs) })
    }
}
