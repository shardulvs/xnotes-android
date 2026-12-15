package com.xnotes.core.sync

/**
 * The entry merges for helper files changed on two devices: colour codes and colour names are maps,
 * pins a list. Each entry keeps whichever side changed it since [base], the content both last
 * agreed on; one both sides changed keeps the newer side's. With no [base], both are taken as new.
 */
object HelperMerge {

    /** [mine] and [theirs] merged entry by entry; [mineNewer] settles an entry both changed. */
    fun maps(base: Map<String, String>?, mine: Map<String, String>, theirs: Map<String, String>, mineNewer: Boolean): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        val keys = LinkedHashSet<String>().apply {
            addAll(mine.keys)
            addAll(theirs.keys)
            base?.let { addAll(it.keys) }
        }
        for (k in keys) {
            val b = base?.get(k)
            val m = mine[k]
            val t = theirs[k]
            val kept = when {
                m == t -> m
                base != null && m == b -> t
                base != null && t == b -> m
                base == null && m == null -> t
                base == null && t == null -> m
                mineNewer -> m
                else -> t
            }
            if (kept != null) out[k] = kept
        }
        return out
    }

    /** [mine] and [theirs] merged as lists of distinct entries: what either side removed goes, what either added stays. */
    fun lists(base: List<String>?, mine: List<String>, theirs: List<String>): List<String> {
        val removed = HashSet<String>()
        if (base != null) {
            for (b in base) if (b !in mine || b !in theirs) removed += b
        }
        val out = LinkedHashSet<String>()
        for (m in mine) if (m !in removed) out += m
        for (t in theirs) if (t !in removed) out += t
        return out.toList()
    }

    /**
     * [mine] and [theirs] merged as lines over [base], each line counted as often as it appears:
     * a line either side added is kept, once when both added it; a line either removed goes. Mine's
     * order comes first, then the lines only theirs added, as Don't sync appends them.
     */
    fun lines(base: List<String>?, mine: List<String>, theirs: List<String>): List<String> {
        fun counts(lines: List<String>) = HashMap<String, Int>().also { m -> for (l in lines) m[l] = (m[l] ?: 0) + 1 }
        val b = counts(base.orEmpty())
        val m = counts(mine)
        val t = counts(theirs)
        val wanted = HashMap<String, Int>()
        for (line in m.keys + t.keys) {
            val had = b[line] ?: 0
            val dm = (m[line] ?: 0) - had
            val dt = (t[line] ?: 0) - had
            val change = when {
                dm > 0 && dt > 0 -> maxOf(dm, dt)
                dm < 0 && dt < 0 -> minOf(dm, dt)
                else -> dm + dt
            }
            wanted[line] = (had + change).coerceAtLeast(0)
        }
        val out = ArrayList<String>()
        val used = HashMap<String, Int>()
        for (line in mine + theirs) {
            val n = used[line] ?: 0
            if (n < (wanted[line] ?: 0)) {
                out += line
                used[line] = n + 1
            }
        }
        return out
    }
}
