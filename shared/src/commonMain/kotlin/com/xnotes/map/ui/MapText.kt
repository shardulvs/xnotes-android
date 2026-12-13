package com.xnotes.map.ui

import com.xnotes.core.pal.FontFace
import com.xnotes.core.pal.FontSpec
import com.xnotes.core.pal.TextMeasurer
import com.xnotes.core.vector.VectorContour
import com.xnotes.map.Size
import com.xnotes.map.TitleMeasure
import kotlin.math.ceil

class MapTitles(private val measurer: TextMeasurer) : TitleMeasure {

    override fun measure(text: String, textSize: Double, bold: Boolean, maxWidth: Double): Size {
        val font = font(textSize, bold)
        if (text.isEmpty()) return Size(0.0, measurer.lineHeight(font))
        val width = wrapWidth(text, font, maxWidth)
        return Size(width, measurer.measure(text, font, width).h)
    }

    fun outline(text: String, textSize: Double, bold: Boolean, maxWidth: Double): List<VectorContour> {
        if (text.isBlank()) return emptyList()
        val key = Key(text, textSize, bold, maxWidth)
        outlines.remove(key)?.let { outlines[key] = it; return it }
        val font = font(textSize, bold)
        return measurer.outline(text, font, wrapWidth(text, font, maxWidth)).also {
            outlines[key] = it
            if (outlines.size > CACHE) outlines.remove(outlines.keys.first())
        }
    }

    fun width(text: String, textSize: Double, bold: Boolean = false): Double =
        text.split('\n').maxOf { measurer.advances(it, font(textSize, bold)).sum() }

    fun fit(text: String, textSize: Double, maxWidth: Double): String {
        val line = text.replace('\n', ' ')
        val adv = measurer.advances(line, font(textSize, false))
        if (adv.sum() <= maxWidth) return line
        val budget = maxWidth - measurer.advances(ELLIPSIS, font(textSize, false)).sum()
        var used = 0.0
        var n = 0
        while (n < adv.size && used + adv[n] <= budget) used += adv[n++]
        return line.substring(0, n).trimEnd() + ELLIPSIS
    }

    fun lineHeight(textSize: Double, bold: Boolean = false): Double = measurer.lineHeight(font(textSize, bold))

    fun outlineLine(text: String, textSize: Double, bold: Boolean = false): List<VectorContour> =
        outline(text, textSize, bold, Double.MAX_VALUE / 4)

    private fun wrapWidth(text: String, font: FontSpec, maxWidth: Double): Double {
        val natural = text.split('\n').maxOf { measurer.advances(it, font).sum() }
        return minOf(ceil(natural) + 1.0, maxWidth)
    }

    private data class Key(val text: String, val size: Double, val bold: Boolean, val width: Double)

    private val outlines = LinkedHashMap<Key, List<VectorContour>>(64)

    companion object {
        const val PX_PER_POINT = 150.0 / 72.0
        private const val CACHE = 512
        private const val ELLIPSIS = "…"

        val FACE: FontFace = FontFace.SANS

        fun font(textSize: Double, bold: Boolean) = FontSpec(textSize / PX_PER_POINT, FACE, bold = bold)
    }
}
