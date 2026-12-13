package com.xnotes.platform

import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import com.xnotes.core.vector.GlyphOutliner
import com.xnotes.core.vector.GlyphRun
import com.xnotes.core.vector.GlyphStyle

class AndroidGlyphOutliner : GlyphOutliner {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()

    @Synchronized
    override fun outline(text: String, style: GlyphStyle): GlyphRun? {
        if (text.isEmpty() || style.size <= 0.0) return null
        apply(style)
        path.reset()
        runCatching { paint.getTextPath(text, 0, text.length, 0f, 0f, path) }.getOrNull() ?: return null
        val contours = GlyphPaths.contours(path, style.size)
        return GlyphRun(contours, paint.measureText(text).toDouble())
    }

    @Synchronized
    override fun measure(text: String, style: GlyphStyle): Double {
        if (text.isEmpty() || style.size <= 0.0) return 0.0
        apply(style)
        return paint.measureText(text).toDouble()
    }

    private fun apply(style: GlyphStyle) {
        val face = when {
            style.bold && style.italic -> Typeface.BOLD_ITALIC
            style.bold -> Typeface.BOLD
            style.italic -> Typeface.ITALIC
            else -> Typeface.NORMAL
        }
        paint.typeface = Typeface.create(style.family ?: "sans-serif", face)
        paint.textSize = style.size.toFloat()
        // Paint states tracking in ems; SVG states it in the same units as the font size.
        paint.letterSpacing = (style.letterSpacing / style.size).toFloat()
    }
}
