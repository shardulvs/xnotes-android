package com.xnotes.map

class MapModel(initial: MapState = MapState.EMPTY, collapsed: Set<NodeId> = emptySet()) {

    fun interface Listener {
        fun onMapChanged(model: MapModel)
    }

    var state: MapState = initial
        private set

    var collapsed: Set<NodeId> = collapsed
        private set

    private val listeners = ArrayList<Listener>()

    fun addListener(l: Listener) { listeners += l }
    fun removeListener(l: Listener) { listeners -= l }

    fun setCollapsed(id: NodeId, value: Boolean): Boolean {
        val node = state.nodes[id] ?: return false
        if (state.childrenOf(node.id).isEmpty()) return false
        if ((id in collapsed) == value) return false
        collapsed = if (value) collapsed + id else collapsed - id
        notifyChanged()
        return true
    }

    fun prunedCollapsed(): Set<NodeId> = collapsed.filterTo(HashSet()) { state.childrenOf(it).isNotEmpty() }

    fun showDraft(next: MapState, id: NodeId) {
        if (collapsed.isNotEmpty()) {
            val path = generateSequence(next.parent[id]) { next.parent[it] }
            val expand = path.filter { it in collapsed }.toList()
            if (expand.isNotEmpty()) collapsed = collapsed - expand
        }
        replace(next)
    }

    fun replace(next: MapState) {
        if (next == state) return
        state = next
        notifyChanged()
    }

    private fun notifyChanged() {
        for (l in listeners.toList()) l.onMapChanged(this)
    }
}
