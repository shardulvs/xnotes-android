package com.xnotes.core.vector

class GlyphStyle(
    val family: String?,
    val size: Double,
    val bold: Boolean,
    val italic: Boolean,
    val letterSpacing: Double,
)

class GlyphRun(val contours: List<VectorContour>, val advance: Double)

interface GlyphOutliner {

    fun outline(text: String, style: GlyphStyle): GlyphRun?

    fun measure(text: String, style: GlyphStyle): Double
}
