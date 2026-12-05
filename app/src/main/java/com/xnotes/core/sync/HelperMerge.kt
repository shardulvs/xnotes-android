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
}
