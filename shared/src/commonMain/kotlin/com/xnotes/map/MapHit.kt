package com.xnotes.map

import com.xnotes.core.geometry.Pt

sealed interface DropAction {
    data class Reparent(val parent: NodeId, val index: Int) : DropAction

    data class Nudge(val delta: Vec) : DropAction

    data object None : DropAction
}

object MapHit {

    const val EDGE_BAND = 0.25

    fun nodeAt(state: MapState, layout: MapLayoutResult, p: Pt): NodeId? =
        topmost(state, layout, p, skip = null)

    private fun topmost(state: MapState, layout: MapLayoutResult, p: Pt, skip: NodeId?): NodeId? {
        var hit: NodeId? = null
        state.walkTrees(state.roots) { id ->
            val rect = layout.rectOf(id)
            if (id == skip || rect == null) return@walkTrees false
            if (rect.contains(p)) hit = id
            true
        }
        return hit
    }

    fun drop(state: MapState, layout: MapLayoutResult, dragged: NodeId, pointer: Pt, delta: Vec): DropAction {
        if (dragged !in state.nodes) return DropAction.None
        val target = topmost(state, layout, pointer, skip = dragged)
            ?: return if (delta.isZero) DropAction.None else DropAction.Nudge(delta)
        val targetParent = state.parent[target]
        var parent = target
        var slot = state.childrenOf(target).size
        if (targetParent != null) {
            val box = layout.placements.getValue(target).rect
            val horizontal = layout.placements.getValue(targetParent).side == GrowSide.DOWN
            val pos = if (horizontal) pointer.x - box.left else pointer.y - box.top
            val extent = if (horizontal) box.w else box.h
            val before = pos <= extent * EDGE_BAND
            if (before || pos >= extent * (1.0 - EDGE_BAND)) {
                parent = targetParent
                slot = state.childrenOf(parent).indexOf(target) + if (before) 0 else 1
            }
        }
        if (state.parent[dragged] == parent) {
            val old = state.childrenOf(parent).indexOf(dragged)
            if (old < slot) slot--
            if (old == slot) return DropAction.None
        }
        return DropAction.Reparent(parent, slot)
    }
}
