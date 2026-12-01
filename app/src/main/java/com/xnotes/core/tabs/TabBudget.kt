package com.xnotes.core.tabs

/** How much of the heap the tabs set aside off screen may hold before the least recent are unloaded. */
object TabBudget {
    /** What a user may set it to instead, in MB: from [MIN_MB] in steps of [STEP_MB], up to [maxMb]. */
    const val MIN_MB = 32
    const val STEP_MB = 32

    /** The most tabs a window keeps open; opening one more closes the least recently used. */
    const val MAX_TABS = 20

    /** An automatic budget: a quarter of the heap the app may grow to, [maxHeap] bytes. */
    fun automatic(maxHeap: Long): Long = maxHeap / 4

    /** The most a user may set on a heap of [maxHeap] bytes: half of it, a whole step, never under [MIN_MB]. */
    fun maxMb(maxHeap: Long): Int {
        val half = (maxHeap / 2 shr 20).toInt().coerceAtLeast(MIN_MB)
        return MIN_MB + (half - MIN_MB) / STEP_MB * STEP_MB
    }

    /**
     * Which of the tabs off screen to unload so the rest fit [budget]: [lru] least recently used
     * first, each with its [bytes]. Those [kept] says must stay are skipped; the walk stops at the
     * first that [asks], which is returned apart so the user can be asked about it.
     */
    fun unload(lru: List<Long>, bytes: (Long) -> Long, budget: Long, kept: (Long) -> Boolean, asks: (Long) -> Boolean): Pick {
        var total = lru.sumOf(bytes)
        val out = ArrayList<Long>()
        for (id in lru) {
            if (total <= budget) break
            if (kept(id)) continue
            if (asks(id)) return Pick(out, id)
            out += id
            total -= bytes(id)
        }
        return Pick(out, null)
    }

    class Pick(val unload: List<Long>, val ask: Long?)
}
