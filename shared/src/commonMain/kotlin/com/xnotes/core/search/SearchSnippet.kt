package com.xnotes.core.search

class SearchSnippet(val text: String, val matchStart: Int, val matchEnd: Int) {
    companion object {
        private const val ELLIPSIS = "…"

        fun of(hit: SearchHit, before: Int = 28, after: Int = 64): SearchSnippet {
            val t = hit.text.text
            var from = maxOf(0, hit.start - before)
            if (from > 0) {
                val space = t.indexOf(' ', from)
                if (space in from until hit.start) from = space + 1 else if (t[from].isLowSurrogate()) from--
            }
            var to = minOf(t.length, hit.end + after)
            if (to < t.length) {
                val space = t.lastIndexOf(' ', to)
                if (space >= hit.end) to = space else if (t[to].isLowSurrogate()) to++
            }
            val lead = if (from > 0) ELLIPSIS else ""
            val tail = if (to < t.length) ELLIPSIS else ""
            return SearchSnippet(lead + t.substring(from, to) + tail, lead.length + hit.start - from, lead.length + hit.end - from)
        }
    }
}
