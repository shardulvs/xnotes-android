package com.xnotes.core.pal

data class FontFace(val id: String) {
    companion object {
        val SANS = FontFace("sans")
        val SERIF = FontFace("serif")
        val MONO = FontFace("mono")
        val HAND = FontFace("hand")

        fun fromId(id: String?): FontFace = if (id.isNullOrEmpty()) MONO else FontFace(id)
    }
}

data class FontSpec(
    val pointSize: Double,
    val face: FontFace = FontFace.MONO,
    val bold: Boolean = false,
    val italic: Boolean = false,
)

data class TextFlags(
    val wordWrap: Boolean = true,
    val alignLeft: Boolean = true,
    val alignTop: Boolean = true,
)
