package com.xnotes.map

import com.xnotes.core.geometry.Pt

fun MapState.nudged(id: NodeId, delta: Vec): MapState {
    if (delta.isZero || id !in nodes) return this
    val origin = rootOrigin[id]
    if (origin != null) return copy(rootOrigin = rootOrigin + (id to Pt(origin.x + delta.dx, origin.y + delta.dy)))
    val offset = (offsets[id] ?: Vec.ZERO) + delta
    return copy(offsets = if (offset.isZero) offsets - id else offsets + (id to offset))
}

fun MapState.withoutSubtrees(ids: Collection<NodeId>): MapState {
    val removed = subtreeIds(ids)
    if (removed.isEmpty()) return this
    val remainingChildren = children.toMutableMap()
    remainingChildren.keys.removeAll(removed)
    val survivingParents = removed.mapNotNullTo(HashSet()) { parent[it] } - removed
    for (id in survivingParents) remainingChildren[id] = childrenOf(id).filterNot { it in removed }
    return copy(
        nodes = nodes - removed,
        roots = roots.filterNot { it in removed },
        parent = parent - removed,
        children = remainingChildren,
        rootOrigin = rootOrigin - removed,
        layout = layout - removed,
        offsets = offsets - removed,
        layers = layers - removed,
        relations = relations.filterValues { it.from !in removed && it.to !in removed },
    )
}

fun MapState.rootsOnLayer(layer: String, isDefault: Boolean): List<NodeId> = roots.filter { id ->
    val assigned = layers[id]
    assigned == layer || (isDefault && assigned == null)
}
