package com.xnotes.core.search

import com.xnotes.core.model.Labelled
import com.xnotes.core.model.TextItem

sealed interface SearchTarget {
    object Pdf : SearchTarget

    data class Flow(val para: Int) : SearchTarget

    data class Box(val item: TextItem) : SearchTarget

    data class Label(val item: Labelled) : SearchTarget
}

class SearchHit(val page: Int, val target: SearchTarget, val text: SearchText, val start: Int, val end: Int) {
    val sourceStart: Int get() = text.sourceStart(start)

    val sourceEnd: Int get() = text.sourceEnd(end)
}

class SearchResults internal constructor(
    val query: SearchQuery,
    private val byPage: Array<List<SearchHit>>,
    private val complete: BooleanArray,
    val read: Int,
    val toRead: Int,
    val done: Boolean,
    val capped: Boolean,
) {
    private val starts = IntArray(byPage.size + 1).also { s ->
        for (p in byPage.indices) s[p + 1] = s[p] + byPage[p].size
    }

    val count: Int get() = starts[byPage.size]

    val pagesWithHits: List<Int> by lazy { byPage.indices.filter { byPage[it].isNotEmpty() } }

    fun hitsOn(page: Int): List<SearchHit> = byPage.getOrNull(page).orEmpty()

    fun hit(index: Int): SearchHit {
        var lo = 0
        var hi = byPage.size - 1
        while (lo < hi) {
            val mid = (lo + hi + 1) ushr 1
            if (starts[mid] <= index) lo = mid else hi = mid - 1
        }
        return byPage[lo][index - starts[lo]]
    }

    fun indexOf(hit: SearchHit): Int {
        val list = byPage.getOrNull(hit.page) ?: return -1
        val k = list.indexOfFirst { it === hit }
        return if (k < 0) -1 else starts[hit.page] + k
    }

    fun firstFrom(page: Int): Int? {
        val n = byPage.size
        for (step in 0 until n) {
            val p = (page.coerceIn(0, maxOf(n - 1, 0)) + step) % n
            if (!complete[p] && !done) return null
            if (byPage[p].isNotEmpty()) return starts[p]
        }
        return -1
    }
}
