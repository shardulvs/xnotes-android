package com.xnotes.core.text

import com.xnotes.edit.characterSpan

/** Where a caret may stand: between whole user-perceived characters, never inside a cluster. */
object Graphemes {
    /** Offsets in [from]..[to] of [text] that fall inside a cluster (a mark after its letter, a surrogate's second half). */
    fun inner(text: String, from: Int = 0, to: Int = text.length): IntArray {
        if (!(from until to).any { text[it].code >= 0x300 }) return IntArray(0)
        val out = ArrayList<Int>()
        var k = from
        while (k < to) {
            val span = characterSpan(text, k)
            for (m in maxOf(k, span.first) + 1..minOf(span.last, to - 1)) out += m
            k = maxOf(k + 1, span.last + 1)
        }
        return out.toIntArray()
    }

    /** The boundary one whole character from [offset] in [text], [delta] = +1 or -1. */
    fun step(text: String, offset: Int, delta: Int): Int {
        val at = offset.coerceIn(0, text.length)
        if (delta > 0) return if (at >= text.length) at else characterSpan(text, at).last + 1
        return if (at <= 0) at else characterSpan(text, at - 1).first
    }
}
