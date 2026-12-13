package com.xnotes.core.model

import com.xnotes.core.geometry.Pt

class ConnectorDraft(val connector: ConnectorItem, private val movesStart: Boolean = false) {

    var hot: Glue.Hit? = null
        private set

    fun drag(at: Pt, items: List<CanvasItem>, reach: Double, margin: Double) {
        val c = connector
        val other = if (movesStart) c.end else c.start
        val hit = Glue.nearest(items, at, reach, skip = c)?.takeUnless { it.target === other.target && it.index == other.point }
        hot = hit
        val moved = hit?.let { ConnectorEnd(it.point.at, it.target, it.index) } ?: ConnectorEnd(at)
        if (movesStart) c.start = moved else c.end = moved
        if (c.routing.orthogonal) Glue.reroute(c, items, margin)
    }

    fun worthKeeping(minLength: Double): Boolean {
        val c = connector
        val joins = c.start.glued && c.end.glued && !(c.start.target === c.end.target && c.start.point == c.end.point)
        return joins || c.start.at.distanceTo(c.end.at) >= minLength
    }

    companion object {
        fun startAt(at: Pt, items: List<CanvasItem>, reach: Double, make: (ConnectorEnd) -> ConnectorItem?): ConnectorDraft? {
            val hit = Glue.nearest(items, at, reach)
            val from = hit?.let { ConnectorEnd(it.point.at, it.target, it.index) } ?: ConnectorEnd(at)
            return make(from)?.let(::ConnectorDraft)
        }
    }
}
