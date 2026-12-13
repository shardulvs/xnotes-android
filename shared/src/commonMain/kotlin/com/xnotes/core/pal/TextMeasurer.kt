package com.xnotes.core.pal

import com.xnotes.core.geometry.Rect
import com.xnotes.core.vector.VectorContour

data class LineMetrics(val ascent: Double, val descent: Double) {
    val height: Double get() = ascent + descent
}

interface TextMeasurer {
    fun measure(text: String, font: FontSpec, wrapWidth: Double, flags: TextFlags = TextFlags()): Rect

    fun lineHeight(font: FontSpec): Double

    fun metrics(font: FontSpec): LineMetrics

    fun advances(text: String, font: FontSpec): DoubleArray

    fun outline(text: String, font: FontSpec, wrapWidth: Double, flags: TextFlags = TextFlags()): List<VectorContour> = emptyList()
}

interface BoxTextHost {
    val math: MathTypesetter? get() = null

    fun autoColor(): com.xnotes.core.model.Rgba? = null
}
