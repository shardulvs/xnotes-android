package com.xnotes.explorer

import com.xnotes.core.util.NaturalOrder

fun <E : ExplorerEntry> explorerComparator(
    key: ExplorerSortKey,
    descending: Boolean,
    foldersFirst: Boolean = true,
    createdOf: (E) -> Long = { it.created },
): Comparator<E> {
    val base: Comparator<E> = when (key) {
        ExplorerSortKey.NAME -> compareBy(NaturalOrder) { it.name }
        ExplorerSortKey.MODIFIED -> compareBy({ it.modified }, { createdOf(it) })
        ExplorerSortKey.CREATED -> compareBy({ createdOf(it) }, { it.modified })
        ExplorerSortKey.SIZE -> compareBy({ it.size }, { createdOf(it) })
    }
    val within = (if (descending) base.reversed() else base).thenBy(NaturalOrder) { it.name }
    if (!foldersFirst) return within
    return Comparator { a, b ->
        when {
            a.isDir && !b.isDir -> -1
            !a.isDir && b.isDir -> 1
            else -> within.compare(a, b)
        }
    }
}
