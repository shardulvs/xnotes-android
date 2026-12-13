package com.xnotes.core.pdf

import com.xnotes.core.model.MarkupType
import com.xnotes.core.model.Rgba
import com.xnotes.core.model.TextMarkup

object Markups {

    fun of(
        sel: TextSelection,
        textOf: (Int) -> PageText?,
        type: MarkupType,
        color: Rgba,
        intensity: Double,
        now: Long,
    ): List<Pair<Int, TextMarkup>> {
        val out = ArrayList<Pair<Int, TextMarkup>>()
        for (page in sel.start.page..sel.end.page) {
            val text = textOf(page) ?: continue
            val range = sel.rangeOn(page, text)
            if (range.isEmpty()) continue
            val quads = TextQuads.of(text, range.first, range.last + 1)
            if (quads.isEmpty()) continue
            val marked = text.text(range.first, range.last + 1)
            out += page to TextMarkup(TextMarkup.newId(), type, color.withAlpha(255), intensity, quads, marked, null, now, now)
        }
        return out
    }
}
