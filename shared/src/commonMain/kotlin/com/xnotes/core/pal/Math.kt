package com.xnotes.core.pal

sealed interface MathSize {
    data object Pending : MathSize

    data object Refused : MathSize
}

data class MathBox(val width: Double, val ascent: Double, val descent: Double) : MathSize {
    val height: Double get() = ascent + descent

    fun metrics(): LineMetrics = LineMetrics(ascent, descent)
}

interface MathTypesetter {
    fun measure(latex: String, sizePt: Double, display: Boolean = false): MathBox?

    fun size(latex: String, sizePt: Double, display: Boolean = false): MathSize =
        measure(latex, sizePt, display) ?: MathSize.Refused

    fun beginLayout() {}

    fun ready(): Boolean = true
}
