package com.xnotes.core.model

import com.xnotes.core.pdf.TextQuad

enum class MarkupType(val id: String) {
    HIGHLIGHT("highlight"),
    UNDERLINE("underline"),
    STRIKEOUT("strikeout"),
    SQUIGGLY("squiggly");

    companion object {
        fun fromId(id: String?): MarkupType? = entries.firstOrNull { it.id == id }
    }
}

class TextMarkup(
    val id: String,
    val type: MarkupType,
    val color: Rgba,
    val intensity: Double,
    val quads: List<TextQuad>,
    val text: String,
    val note: String?,
    val created: Long,
    val modified: Long,
) {
    fun copy(
        type: MarkupType = this.type,
        color: Rgba = this.color,
        note: String? = this.note,
        modified: Long = this.modified,
    ): TextMarkup = TextMarkup(id, type, color, intensity, quads, text, note, created, modified)

    companion object {
        fun newId(): String = com.xnotes.kio.Uuids.random()
    }
}
