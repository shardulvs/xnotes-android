package com.xnotes.core.model

object Groups {

    fun nextId(items: Iterable<CanvasItem>): Int = (items.maxOfOrNull { it.group ?: 0 } ?: 0) + 1

    fun refresh(copies: List<CanvasItem>, existing: Iterable<CanvasItem>) {
        var next = nextId(existing)
        val ids = HashMap<Int, Int>()
        for (c in copies) c.group?.let { c.group = ids.getOrPut(it) { next++ } }
    }

    fun hasGroup(items: List<CanvasItem>): Boolean =
        items.mapNotNull { it.group }.groupingBy { it }.eachCount().values.any { it >= 2 }

    fun canGroup(items: List<CanvasItem>): Boolean {
        if (items.size < 2) return false
        val id = items.first().group ?: return true
        return items.any { it.group != id }
    }

    fun <T> withMembers(picked: List<T>, all: Iterable<T>, item: (T) -> CanvasItem): List<T> {
        val ids = picked.mapNotNullTo(HashSet()) { item(it).group }
        if (ids.isEmpty()) return picked
        val have = picked.mapTo(HashSet()) { item(it) }
        val out = ArrayList(picked)
        for (t in all) {
            val i = item(t)
            if (i.group in ids && !i.locked && have.add(i)) out.add(t)
        }
        return out
    }
}
