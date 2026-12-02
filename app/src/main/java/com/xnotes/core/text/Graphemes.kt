package com.xnotes.core.text

import java.text.BreakIterator

/** Where a caret may stand: between whole user-perceived characters, never inside a cluster. */
object Graphemes {
    /** Offsets in [from]..[to] of [text] that fall inside a cluster (a mark after its letter, a surrogate's second half). */
    fun inner(text: String, from: Int = 0, to: Int = text.length): IntArray {
        if (!(from until to).any { text[it].code >= 0x300 }) return IntArray(0)
        val it = BreakIterator.getCharacterInstance()
        it.setText(text)
        val out = ArrayList<Int>()
        for (k in from + 1 until to) if (!it.isBoundary(k)) out += k
        return out.toIntArray()
    }

    /** The boundary one whole character from [offset] in [text], [delta] = +1 or -1. */
    fun step(text: String, offset: Int, delta: Int): Int {
        val it = BreakIterator.getCharacterInstance()
        it.setText(text)
        val at = offset.coerceIn(0, text.length)
        val next = if (delta > 0) it.following(at) else it.preceding(at)
        return if (next == BreakIterator.DONE) (at + delta).coerceIn(0, text.length) else next
    }
}
