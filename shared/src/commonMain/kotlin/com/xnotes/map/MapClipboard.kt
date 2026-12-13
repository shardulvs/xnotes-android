package com.xnotes.map

import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect

data class MapFragment(val state: MapState, val bounds: Rect?) {
    val isEmpty: Boolean get() = state.roots.isEmpty()
}

object MapClipboard {
    fun copy(state: MapState, layout: MapLayoutResult, ids: Collection<NodeId>): MapFragment {
        val selected = ids.toSet()
        if (selected.none { it in state.nodes }) return MapFragment(MapState.EMPTY, null)
        val nodes = LinkedHashMap<NodeId, MapNode>()
        val origins = LinkedHashMap<NodeId, Pt>()
        val kinds = LinkedHashMap<NodeId, LayoutKind>()
        val hiddenOrigins = HashMap<NodeId, Pt>()
        var bounds: Rect? = null
        for (root in state.roots) {
            state.walkTrees(listOf(root)) { id ->
                val rect = layout.rectOf(id)
                val parent = state.parent[id]
                val origin = rect?.topLeft ?: run {
                    val ancestor = layout.rectOf(checkNotNull(parent))?.topLeft ?: hiddenOrigins.getValue(parent)
                    hiddenOrigins[id] = ancestor
                    ancestor
                }
                if (id in selected || parent in nodes) {
                    nodes[id] = state.nodes.getValue(id)
                    if (parent !in nodes) {
                        origins[id] = origin
                        kinds[id] = state.layout.getValue(root)
                    }
                    if (rect != null) bounds = bounds?.union(rect) ?: rect
                }
                true
            }
        }
        val fragment = MapState(
            nodes = nodes,
            roots = origins.keys.toList(),
            parent = state.parent.filter { (id, parent) -> id in nodes && parent in nodes },
            children = state.children.filterKeys { it in nodes },
            rootOrigin = origins,
            layout = kinds,
            offsets = state.offsets.filterKeys { it in nodes && it !in origins },
            relations = state.relations.filterValues { it.from in nodes && it.to in nodes },
        )
        return MapFragment(fragment, bounds)
    }
}
