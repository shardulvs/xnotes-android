package com.xnotes.core.pdf

import com.xnotes.core.util.appendCodePoint

object TextWords {

    fun wordAt(text: PageText, index: Int): IntRange {
        if (text.isLineBreak(index)) return index..index
        var from = index
        while (from > 0 && !text.isLineBreak(from - 1)) from--
        var to = index + 1
        while (to < text.length && !text.isLineBreak(to)) to++
        // Where each character's UTF-16 units start, then where the last ends. A line-end hyphen
        // and a glyph without text add none, so the word around them stays whole.
        val starts = IntArray(to - from + 1)
        val sb = StringBuilder(to - from)
        for (k in from until to) {
            starts[k - from] = sb.length
            val cp = text.codepoint(k)
            if (cp != 0 && !text.isHyphen(k)) sb.appendCodePoint(cp)
        }
        starts[to - from] = sb.length
        val at = starts[index - from]
        if (at == sb.length) return index..index
        val word = wordRange(sb.toString(), at) ?: return index..index
        val start = word.first
        val end = word.last + 1
        val first = starts.indexOfFirst { it >= start }
        var last = starts.indexOfFirst { it >= end }
        // Glyphs without units right after the word belong to it, as those before it already do.
        while (last < to - from && starts[last + 1] == starts[last]) last++
        return from + first until from + last
    }
}

internal expect fun wordRange(text: String, at: Int): IntRange?
