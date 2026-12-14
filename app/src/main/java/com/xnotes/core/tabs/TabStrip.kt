package com.xnotes.core.tabs

data class TabStrip(
    val order: List<Long> = emptyList(),
    val pairs: Map<Long, Long> = emptyMap(),
    val a: Long? = null,
    val b: Long? = null,
    val focusB: Boolean = false,
    val used: Map<Long, Long> = emptyMap(),
    val tick: Long = 0,
) {
    val split: Boolean get() = b != null

    val current: Long? get() = if (focusB && b != null) b else a

    val shown: List<Long> get() = listOfNotNull(a, b)

    operator fun contains(id: Long): Boolean = id in order

    fun mateOf(id: Long): Long? = pairs[id] ?: pairs.entries.firstOrNull { it.value == id }?.key

    private fun pairKeyOf(id: Long): Long? = if (pairs.containsKey(id)) id else mateOf(id)

    fun unitOf(id: Long): List<Long> {
        val mate = mateOf(id) ?: return listOf(id)
        return if (pairs.containsKey(id)) listOf(id, mate) else listOf(mate, id)
    }

    fun units(): List<List<Long>> = unitsOf(order)

    private fun unitsOf(ids: List<Long>): List<List<Long>> {
        val out = ArrayList<List<Long>>()
        val seen = HashSet<Long>()
        for (id in ids) {
            if (!seen.add(id)) continue
            val right = pairs[id]
            if (right != null && right in ids && seen.add(right)) out += listOf(id, right) else out += listOf(id)
        }
        return out
    }

    fun leastRecent(): List<Long> = order.filter { it !in shown }.sortedBy { used[it] ?: 0L }

    private fun touch(vararg ids: Long): TabStrip {
        var t = tick
        val next = HashMap(used)
        for (id in ids) next[id] = ++t
        return copy(used = next, tick = t)
    }

    private fun show(id: Long): TabStrip {
        val mate = mateOf(id) ?: return copy(a = id, b = null, focusB = false).touch(id)
        val left = pairs.containsKey(id)
        return copy(a = if (left) id else mate, b = if (left) mate else id, focusB = !left).touch(mate, id)
    }

    fun select(id: Long): TabStrip {
        if (id !in order) return this
        if (split && id in shown) return copy(focusB = id == b).touch(id)
        return show(id)
    }

    fun open(id: Long): TabStrip {
        if (id in order) return select(id)
        val cur = current
        val at = if (cur == null) order.size else order.indexOf(unitOf(cur).last()) + 1
        val next = order.toMutableList().apply { add(at, id) }
        return copy(order = next, a = id, b = null, focusB = false).touch(id)
    }

    fun close(ids: Collection<Long>): TabStrip {
        var s = this
        for (id in ids) {
            val i = s.order.indexOf(id)
            if (i < 0) continue
            val mate = s.mateOf(id)
            val pairs = s.pairKeyOf(id)?.let { s.pairs - it } ?: s.pairs
            val order = s.order - id
            val wasShown = id in s.shown
            s = s.copy(order = order, pairs = pairs, used = s.used - id)
            if (!wasShown) continue
            val next = mate ?: order.getOrNull(i) ?: order.getOrNull(i - 1)
            s = if (next == null) s.copy(a = null, b = null, focusB = false) else s.copy(a = null, b = null).show(next)
        }
        return s
    }

    fun othersThan(id: Long): List<Long> {
        val unit = unitOf(id)
        return order.filter { it !in unit }
    }

    fun rightOf(id: Long): List<Long> {
        val last = order.indexOf(unitOf(id).last())
        return if (last < 0) emptyList() else order.drop(last + 1)
    }

    fun join(id: Long, right: Boolean): TabStrip {
        if (id !in order) return this
        val a = a ?: return this
        var order = order - id
        val pairs = HashMap(pairs)
        val left: Long
        val rightTab: Long
        val b = b
        if (b != null) {
            if (id == a || id == b) return this
            val kept = if (right) a else b
            val out = if (right) b else a
            val pos = order.indexOf(a)
            pairs.remove(a)
            pairKeyOf(id)?.let { pairs.remove(it) }
            order = order - a - b
            left = if (right) kept else id
            rightTab = if (right) id else kept
            order = order.toMutableList().apply { addAll(pos.coerceAtMost(size), listOf(left, rightTab, out)) }
        } else {
            var mate = a
            if (mate == id) {
                val i = this.order.indexOf(id)
                mate = listOfNotNull(this.order.getOrNull(i + 1), this.order.getOrNull(i - 1)).firstOrNull { mateOf(it) == null }
                    ?: this.order.firstOrNull { it != id && mateOf(it) == null }
                    ?: return this
            }
            pairKeyOf(id)?.let { pairs.remove(it) }
            val pos = order.indexOf(mate)
            order = order - mate
            left = if (right) mate else id
            rightTab = if (right) id else mate
            order = order.toMutableList().apply { addAll(pos.coerceAtMost(size), listOf(left, rightTab)) }
        }
        pairs[left] = rightTab
        return copy(order = order, pairs = pairs, a = left, b = rightTab, focusB = right).touch(id)
    }

    fun beside(id: Long): TabStrip = join(id, right = !(split && focusB))

    fun showAlone(id: Long): TabStrip {
        val key = pairKeyOf(id)
        return copy(pairs = if (key == null) pairs else pairs - key, a = id, b = null, focusB = false)
    }

    fun separate(id: Long): TabStrip {
        val mate = mateOf(id) ?: return this
        val pairs = pairs - pairKeyOf(id)!!
        val order = (order - id).toMutableList().apply { add(indexOf(mate) + 1, id) }
        return copy(order = order, pairs = pairs).afterSeparate(id, mate)
    }

    private fun afterSeparate(id: Long, mate: Long): TabStrip =
        if (split && id in shown) copy(a = mate, b = null, focusB = false).touch(mate) else this

    fun swapSides(id: Long): TabStrip {
        val mate = mateOf(id) ?: return this
        val left = if (pairs.containsKey(id)) id else mate
        val right = if (left == id) mate else id
        val order = order.toMutableList()
        val i = order.indexOf(left)
        order[i] = right
        order[i + 1] = left
        val pairs = pairs - left + (right to left)
        val next = copy(order = order, pairs = pairs)
        return if (a == left && b == right) next.copy(a = right, b = left, focusB = !focusB) else next
    }

    fun unitIndexOf(id: Long): Int = units().indexOfFirst { id in it }

    fun moveUnit(id: Long, slot: Int): TabStrip {
        val all = units()
        val unit = all.firstOrNull { id in it } ?: return this
        val rest = all.filter { it !== unit }.toMutableList()
        rest.add(slot.coerceIn(0, rest.size), unit)
        return copy(order = rest.flatten())
    }

    fun withoutHalf(id: Long): Pair<List<List<Long>>, Int> {
        val all = units()
        val k = all.indexOfFirst { id in it }
        if (k < 0) return all to -1
        val unit = all[k]
        if (unit.size == 1) return all.filterIndexed { i, _ -> i != k } to k
        return all.map { u -> if (u === unit) u - id else u } to k + (if (unit[1] == id) 1 else 0)
    }

    fun detach(id: Long, slot: Int): TabStrip {
        val mate = mateOf(id) ?: return this
        val (units, from) = withoutHalf(id)
        if (slot == from) return this
        val rest = units.toMutableList()
        rest.add(slot.coerceIn(0, rest.size), listOf(id))
        val pairs = pairs - pairKeyOf(id)!!
        return copy(order = rest.flatten(), pairs = pairs).afterSeparate(id, mate)
    }

    fun retain(keep: (Long) -> Boolean): TabStrip = close(order.filterNot(keep))
}
