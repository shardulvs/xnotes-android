package com.xnotes.core.tabs

/**
 * The window's tabs: their order, the split pairs among them, and what the two panes show.
 *
 * A split view is a pair of tabs that the strip draws joined, left pane's tab first. A pair stays a
 * pair while another tab is shown, so it comes back as a split; its two tabs always sit next to each
 * other in [order]. Immutable: every change returns the next strip, and the app maps ids to documents.
 */
data class TabStrip(
    val order: List<Long> = emptyList(),
    /** Split pairs, left tab to right tab. */
    val pairs: Map<Long, Long> = emptyMap(),
    /** The tab in the first pane, or null when nothing is shown. */
    val a: Long? = null,
    /** The tab in the second pane, while a pair is shown. */
    val b: Long? = null,
    /** Whether the second pane has the focus. */
    val focusB: Boolean = false,
    /** When each tab was last shown, by [tick]. */
    val used: Map<Long, Long> = emptyMap(),
    val tick: Long = 0,
) {
    val split: Boolean get() = b != null

    /** The focused tab. */
    val current: Long? get() = if (focusB && b != null) b else a

    /** The tabs on screen, first pane first. */
    val shown: List<Long> get() = listOfNotNull(a, b)

    operator fun contains(id: Long): Boolean = id in order

    /** The tab [id] is joined with, or null when it stands alone. */
    fun mateOf(id: Long): Long? = pairs[id] ?: pairs.entries.firstOrNull { it.value == id }?.key

    /** The key [pairs] holds [id]'s pair under: its left tab. */
    private fun pairKeyOf(id: Long): Long? = if (pairs.containsKey(id)) id else mateOf(id)

    /** [id] alone, or its pair, left first. */
    fun unitOf(id: Long): List<Long> {
        val mate = mateOf(id) ?: return listOf(id)
        return if (pairs.containsKey(id)) listOf(id, mate) else listOf(mate, id)
    }

    /** The strip's items in order: lone tabs and pairs. */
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

    /** The tabs not on screen, least recently shown first. */
    fun leastRecent(): List<Long> = order.filter { it !in shown }.sortedBy { used[it] ?: 0L }

    private fun touch(vararg ids: Long): TabStrip {
        var t = tick
        val next = HashMap(used)
        for (id in ids) next[id] = ++t
        return copy(used = next, tick = t)
    }

    /** Shows [id]: with its mate as a split, focused on it, or alone. */
    private fun show(id: Long): TabStrip {
        val mate = mateOf(id) ?: return copy(a = id, b = null, focusB = false).touch(id)
        val left = pairs.containsKey(id)
        return copy(a = if (left) id else mate, b = if (left) mate else id, focusB = !left).touch(mate, id)
    }

    /** A tap on [id]: the focus moves within the split on screen, or [id] is shown. */
    fun select(id: Long): TabStrip {
        if (id !in order) return this
        if (split && id in shown) return copy(focusB = id == b).touch(id)
        return show(id)
    }

    /** Opens [id], already a tab or new: a new one goes in right after the current tab and shows alone. */
    fun open(id: Long): TabStrip {
        if (id in order) return select(id)
        val cur = current
        val at = if (cur == null) order.size else order.indexOf(unitOf(cur).last()) + 1
        val next = order.toMutableList().apply { add(at, id) }
        return copy(order = next, a = id, b = null, focusB = false).touch(id)
    }

    /**
     * Closes [ids]. A closed tab's pair comes apart, and a closed tab on screen gives way to its
     * mate, or else to the tab after it, or before it. Nothing is shown once the last one goes.
     */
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

    /** The tabs Close others closes for [id]: all but its unit. */
    fun othersThan(id: Long): List<Long> {
        val unit = unitOf(id)
        return order.filter { it !in unit }
    }

    /** The tabs Close to the right closes for [id]: all after its unit. */
    fun rightOf(id: Long): List<Long> {
        val last = order.indexOf(unitOf(id).last())
        return if (last < 0) emptyList() else order.drop(last + 1)
    }

    /**
     * Joins [id] into a split on the [right] or left. With a split on screen [id] takes that side,
     * and the tab it replaces goes back to the strip on its own, right after the new pair. Otherwise
     * it pairs with the tab on screen, or, when it is that tab, with a lone neighbour.
     */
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

    /** Open beside: [id] joins on the side away from the focus. */
    fun beside(id: Long): TabStrip = join(id, right = !(split && focusB))

    /** Takes [id] out of its pair, just after its mate; on screen, the mate stays there alone. */
    fun separate(id: Long): TabStrip {
        val mate = mateOf(id) ?: return this
        val pairs = pairs - pairKeyOf(id)!!
        val order = (order - id).toMutableList().apply { add(indexOf(mate) + 1, id) }
        return copy(order = order, pairs = pairs).afterSeparate(id, mate)
    }

    private fun afterSeparate(id: Long, mate: Long): TabStrip =
        if (split && id in shown) copy(a = mate, b = null, focusB = false).touch(mate) else this

    /** Swaps the two tabs of [id]'s pair from side to side, the focus staying with its tab. */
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

    /** Where [id]'s unit sits among the strip's units. */
    fun unitIndexOf(id: Long): Int = units().indexOfFirst { id in it }

    /**
     * A plain drag dropped [id]'s whole unit at [slot], counted among the units left once it is
     * lifted out.
     */
    fun moveUnit(id: Long, slot: Int): TabStrip {
        val all = units()
        val unit = all.firstOrNull { id in it } ?: return this
        val rest = all.filter { it !== unit }.toMutableList()
        rest.add(slot.coerceIn(0, rest.size), unit)
        return copy(order = rest.flatten())
    }

    /**
     * The units the strip shows while [id], one half of a pair, is lifted out of it, and the slot it
     * left among them, which dropping it back on cancels.
     */
    fun withoutHalf(id: Long): Pair<List<List<Long>>, Int> {
        val all = units()
        val k = all.indexOfFirst { id in it }
        if (k < 0) return all to -1
        val unit = all[k]
        if (unit.size == 1) return all.filterIndexed { i, _ -> i != k } to k
        return all.map { u -> if (u === unit) u - id else u } to k + (if (unit[1] == id) 1 else 0)
    }

    /**
     * A long-press drag pulled [id] out of its pair and dropped it in the strip at [slot], counted
     * among [withoutHalf]'s units. Dropped back where it was, nothing changes; anywhere else it
     * becomes its own tab, its mate left on screen alone.
     */
    fun detach(id: Long, slot: Int): TabStrip {
        val mate = mateOf(id) ?: return this
        val (units, from) = withoutHalf(id)
        if (slot == from) return this
        val rest = units.toMutableList()
        rest.add(slot.coerceIn(0, rest.size), listOf(id))
        val pairs = pairs - pairKeyOf(id)!!
        return copy(order = rest.flatten(), pairs = pairs).afterSeparate(id, mate)
    }

    /** The strip with only the tabs that [keep] accepts. */
    fun retain(keep: (Long) -> Boolean): TabStrip = close(order.filterNot(keep))
}
