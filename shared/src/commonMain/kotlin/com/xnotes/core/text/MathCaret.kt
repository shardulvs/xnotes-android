package com.xnotes.core.text

object MathCaret {

    fun within(para: Paragraph, off: Int): Int {
        forEachMath(para) { start, end ->
            if (off > start && off < end) return start
        }
        return -1
    }

    fun edgeAt(para: Paragraph, off: Int, delta: Int): Int {
        if (delta == 0) return -1
        forEachMath(para) { start, end ->
            if (if (delta < 0) off == end else off == start) return start
        }
        return -1
    }

    fun exitAt(para: Paragraph, off: Int, delta: Int, held: Int): Int {
        if (held < 0 || delta == 0) return -1
        forEachMath(para) { start, end ->
            if (start == held && (if (delta < 0) off == start else off == end)) return start
        }
        return -1
    }

    fun revealed(para: Paragraph, off: Int, held: Int): Int {
        forEachMath(para) { start, end ->
            if (off > start && off < end) return start
            if (held == start && off in start..end) return start
        }
        return -1
    }

    fun holds(para: Paragraph, off: Int, held: Int): Boolean {
        if (held < 0) return false
        forEachMath(para) { start, end ->
            if (start == held) return off in start..end
        }
        return false
    }

    fun heldStyle(para: Paragraph, off: Int, held: Int): CharStyle? {
        if (held < 0) return null
        var at = 0
        for (run in para.runs) {
            val end = at + run.text.length
            if (at == held) return if (run.style.math && off in at..end) run.style else null
            at = end
        }
        return null
    }

    private inline fun forEachMath(para: Paragraph, body: (start: Int, end: Int) -> Unit) {
        var at = 0
        for (run in para.runs) {
            val end = at + run.text.length
            if (run.style.math) body(at, end)
            at = end
        }
    }
}
