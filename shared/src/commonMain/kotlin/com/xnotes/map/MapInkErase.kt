package com.xnotes.map

import com.xnotes.core.geometry.Rect
import com.xnotes.core.history.Command
import com.xnotes.core.infinite.EraseSession
import com.xnotes.core.model.Stroke

class MapInkErase(
    private val model: MapModel,
    private val metrics: NodeMetrics,
    private val layout: () -> MapLayoutResult,
    private val editable: (NodeId) -> Boolean,
) : EraseSession.Also {

    private val before = model.state

    override fun erase(cx: Double, cy: Double, radius: Double, area: Boolean): Rect? {
        val state = model.state
        val square = Rect(cx - radius, cy - radius, 2 * radius, 2 * radius)
        val changed = HashMap<NodeId, MapNode>()
        var dirty: Rect? = null
        for ((id, placement) in layout().placements) {
            val box = placement.rect
            if (!box.intersects(square) || !editable(id)) continue
            val node = state.nodes[id] ?: continue
            if (node.ink.strokes.isEmpty()) continue
            val frame = metrics.frame(node, id !in state.parent, box.topLeft).ink ?: continue
            val ink = node.ink.erasedAt(cx - frame.left, cy - frame.top, radius, area) ?: continue
            changed[id] = node.copy(ink = ink)
            dirty = dirty?.union(box) ?: box
        }
        if (changed.isNotEmpty()) model.replace(state.copy(nodes = state.nodes + changed))
        return dirty
    }

    private fun NodeInk.erasedAt(cx: Double, cy: Double, radius: Double, area: Boolean): NodeInk? {
        var remaining: MutableList<Stroke>? = null
        for ((index, stroke) in strokes.withIndex()) {
            val pieces = when {
                !stroke.intersectsCircle(cx, cy, radius) -> null
                area -> stroke.erasedBy(cx, cy, radius)
                else -> emptyList()
            }
            if (pieces == null) {
                remaining?.add(stroke)
            } else {
                if (remaining == null) remaining = strokes.subList(0, index).toMutableList()
                remaining.addAll(pieces)
            }
        }
        return remaining?.let { copy(strokes = it) }
    }

    override fun command(): Command? {
        val after = model.state
        return if (before == after) null else MapStateCommand(model, before, after)
    }
}
