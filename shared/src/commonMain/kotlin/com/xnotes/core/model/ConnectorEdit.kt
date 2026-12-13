package com.xnotes.core.model

import com.xnotes.core.geometry.Pt

class ConnectorEdit private constructor(val connector: ConnectorItem, val grab: Grab, val index: Int) {

    enum class Grab { START, END, SEGMENT, WAYPOINT, MIDPOINT }

    val before: GeometrySnapshot = connector.snapshotGeometry()

    private val draft = when (grab) {
        Grab.START -> ConnectorDraft(connector, movesStart = true)
        Grab.END -> ConnectorDraft(connector)
        else -> null
    }

    val hot: Glue.Hit? get() = draft?.hot

    fun drag(to: Pt, items: List<CanvasItem>, reach: Double, margin: Double) {
        connector.restoreGeometry(before)
        when (grab) {
            Grab.START, Grab.END -> draft?.drag(to, items, reach, margin)
            Grab.SEGMENT -> connector.slideSegment(index, to)
            Grab.WAYPOINT -> connector.moveWaypoint(index, to)
            Grab.MIDPOINT -> connector.insertWaypoint(index, to)
        }
    }

    fun restore() = connector.restoreGeometry(before)

    companion object {
        fun grab(c: ConnectorItem, p: Pt, reach: Double): ConnectorEdit? {
            val toStart = c.start.at.distanceTo(p)
            val toEnd = c.end.at.distanceTo(p)
            if (minOf(toStart, toEnd) <= reach) return ConnectorEdit(c, if (toStart <= toEnd) Grab.START else Grab.END, 0)
            nearestIndex(c.segmentHandles(), p, reach)?.let { return ConnectorEdit(c, Grab.SEGMENT, it + 1) }
            nearestIndex(c.waypoints, p, reach)?.let { return ConnectorEdit(c, Grab.WAYPOINT, it) }
            nearestIndex(c.midpointDots(), p, reach)?.let { return ConnectorEdit(c, Grab.MIDPOINT, it) }
            return null
        }

        private fun nearestIndex(points: List<Pt>, p: Pt, reach: Double): Int? =
            points.withIndex().minByOrNull { it.value.distanceTo(p) }?.takeIf { it.value.distanceTo(p) <= reach }?.index
    }
}
