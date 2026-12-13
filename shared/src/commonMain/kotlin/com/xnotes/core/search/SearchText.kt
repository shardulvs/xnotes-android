package com.xnotes.core.search

import com.xnotes.core.util.codePointBefore
import com.xnotes.core.util.codePointAt
import com.xnotes.core.pdf.PageText

data class SearchQuery(val text: String, val matchCase: Boolean = false, val wholeWords: Boolean = false) {
    internal val pattern: String = SearchText.pattern(text, matchCase)

    val isEmpty: Boolean get() = pattern.isEmpty()
}

class SearchText private constructor(
    val text: String,
    private val restarts: IntArray,
    private val wide: IntArray,
) {
    val length: Int get() = text.length

    fun sourceIndex(i: Int): Int {
        var lo = 0
        var hi = restarts.size / 2 - 1
        while (lo < hi) {
            val mid = (lo + hi + 1) ushr 1
            if (restarts[2 * mid] <= i) lo = mid else hi = mid - 1
        }
        return restarts[2 * lo + 1] + (i - restarts[2 * lo])
    }

    fun sourceStart(from: Int): Int = sourceIndex(from)

    fun sourceEnd(to: Int): Int = sourceIndex(to - 1) + if (wide.isNotEmpty() && wide.asList().binarySearch(to - 1) >= 0) 2 else 1

    fun find(query: SearchQuery): IntArray {
        val p = query.pattern
        if (p.isEmpty()) return EMPTY
        val matchCase = query.matchCase
        var out = IntArray(8)
        var count = 0
        val n = text.length
        var i = 0
        while (i < n) {
            if (SearchFold.fold(text[i], matchCase) == p[0]) {
                val end = matchAt(i, p, matchCase)
                if (end > 0 && (!query.wholeWords || !touchesWord(i, end))) {
                    if (count + 2 > out.size) out = out.copyOf(2 * out.size)
                    out[count++] = i
                    out[count++] = end
                    i = end
                    continue
                }
            }
            i++
        }
        return out.copyOf(count)
    }

    private fun matchAt(start: Int, p: String, matchCase: Boolean): Int {
        val n = text.length
        var j = start + 1
        var k = 1
        while (k < p.length) {
            if (j >= n) return -1
            val f = SearchFold.fold(text[j], matchCase)
            j++
            if (f == SearchFold.IGNORE) continue
            if (f != p[k]) return -1
            k++
        }
        while (j < n && SearchFold.fold(text[j], matchCase) == SearchFold.IGNORE) j++
        return j
    }

    private fun touchesWord(from: Int, to: Int): Boolean =
        (from > 0 && SearchFold.isWordChar(text.codePointBefore(from))) ||
            (to < text.length && SearchFold.isWordChar(text.codePointAt(to)))

    private class Builder(capacity: Int) {
        private val sb = StringBuilder(capacity)
        private var restarts = IntArray(8)
        private var count = 0
        private var last = Int.MIN_VALUE
        private var wide = IntArray(0)

        fun add(cp: Int, src: Int, lowSrc: Int) {
            when (SearchFold.kind(cp)) {
                SearchFold.SPACE -> space(src)
                SearchFold.DROP -> Unit
                SearchFold.EXPAND -> {
                    val before = sb.length
                    for (c in SearchFold.expansion(cp)) if (c == ' ') space(src) else put(c, src)
                    if (lowSrc != src && sb.length > before) wide += sb.length - 1
                }
                else -> if (cp in 0..0xffff) {
                    put(cp.toChar(), src)
                } else {
                    put(com.xnotes.core.util.highUnit(cp), src)
                    put(com.xnotes.core.util.lowUnit(cp), lowSrc)
                }
            }
        }

        private fun space(src: Int) {
            if (sb.isNotEmpty() && sb[sb.length - 1] != ' ') put(' ', src)
        }

        private fun put(c: Char, src: Int) {
            if (src != last + 1) {
                if (count + 2 > restarts.size) restarts = restarts.copyOf(2 * restarts.size)
                restarts[count++] = sb.length
                restarts[count++] = src
            }
            sb.append(c)
            last = src
        }

        fun build(): SearchText {
            if (sb.isNotEmpty() && sb[sb.length - 1] == ' ') {
                sb.setLength(sb.length - 1)
                if (count > 0 && restarts[count - 2] == sb.length) count -= 2
                if (wide.isNotEmpty() && wide.last() == sb.length) wide = wide.copyOf(wide.size - 1)
            }
            return SearchText(sb.toString(), restarts.copyOf(count), wide)
        }
    }

    companion object {
        private val EMPTY = IntArray(0)

        fun of(page: PageText): SearchText = ofPdf(page.length, page::codepoint, page::isHyphen)

        fun ofPdf(codepoints: IntArray, flags: ByteArray): SearchText =
            ofPdf(codepoints.size, { codepoints[it] }, { flags[it].toInt() and PageText.HYPHEN != 0 })

        private inline fun ofPdf(length: Int, codepoint: (Int) -> Int, isHyphen: (Int) -> Boolean): SearchText {
            val b = Builder(length)
            for (i in 0 until length) {
                val cp = codepoint(i)
                if (cp == 0 || isHyphen(i)) continue
                b.add(cp, i, i)
            }
            return b.build()
        }

        fun of(source: String): SearchText {
            val b = Builder(source.length)
            var i = 0
            while (i < source.length) {
                val cp = source.codePointAt(i)
                val units = if (cp > 0xffff) 2 else 1
                b.add(cp, i, i + units - 1)
                i += units
            }
            return b.build()
        }

        internal fun pattern(query: String, matchCase: Boolean): String {
            val built = of(query).text
            val sb = StringBuilder(built.length)
            for (c in built) {
                val f = SearchFold.fold(c, matchCase)
                if (f != SearchFold.IGNORE) sb.append(f)
            }
            return sb.toString().trim(' ')
        }
    }
}
