package com.xnotes.core.search

import com.xnotes.core.model.Labelled
import com.xnotes.core.model.Page
import com.xnotes.core.model.TextItem
import com.xnotes.core.text.FlowFrame
import com.xnotes.core.text.FlowPos
import com.xnotes.core.text.TextFlow

object TypedTexts {
    fun of(pages: List<Page>, flow: TextFlow, frame: FlowFrame?): List<TypedText> {
        val out = ArrayList<TypedText>()
        if (frame != null) {
            for ((i, para) in flow.paragraphs.withIndex()) {
                val text = para.plainText()
                if (text.isBlank()) continue
                out += TypedText(SearchTarget.Flow(i), text) { at -> frame.placedLineFor(FlowPos(i, at))?.first ?: -1 }
            }
        }
        for ((p, page) in pages.withIndex()) {
            for (item in page.items) {
                if (item is TextItem && item.text.isNotBlank()) out += TypedText(SearchTarget.Box(item), item.text) { p }
                val label = (item as? Labelled)?.label
                if (label != null && label.text.isNotBlank()) out += TypedText(SearchTarget.Label(item), label.text) { p }
            }
        }
        return out
    }
}
