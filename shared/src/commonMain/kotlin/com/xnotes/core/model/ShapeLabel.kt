package com.xnotes.core.model

import kotlin.concurrent.Volatile
import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect
import com.xnotes.core.pal.FontFace
import com.xnotes.core.pal.FontSpec
import com.xnotes.core.pal.TextFlags
import com.xnotes.core.pal.TextMeasurer
import com.xnotes.core.shapes.FreePath
import com.xnotes.core.shapes.ShapeKind
import com.xnotes.core.vector.VectorContour

class ShapeLabel(val text: String, val style: TextStyle, val measurer: TextMeasurer) {

    val font: FontSpec get() = FontSpec(style.pointSize, style.face)

    val lineHeight: Double by lazy { measurer.lineHeight(font) }

    val naturalWidth: Double by lazy { text.split('\n').maxOf { measurer.advances(it, font).sum() } }

    @Volatile
    private var measured: Measured? = null

    private class Measured(val width: Double, val height: Double)

    fun height(width: Double): Double {
        measured?.let { if (it.width == width) return it.height }
        val h = measurer.measure(text.ifEmpty { " " }, font, width, FLAGS).h
        measured = Measured(width, h)
        return h
    }

    @Volatile
    private var outlined: Outlined? = null

    private class Outlined(val width: Double, val contours: List<VectorContour>)

    fun outline(width: Double): List<VectorContour> {
        outlined?.let { if (it.width == width) return it.contours }
        val c = measurer.outline(text, font, width, FLAGS)
        outlined = Outlined(width, c)
        return c
    }

    fun asTextBox(frame: Rect, toPage: (Pt) -> Pt): TextItem? {
        if (text.isBlank()) return null
        val c = toPage(frame.center)
        return TextItem(Pt(c.x - frame.w / 2.0, c.y - frame.h / 2.0), frame.w, text, style.rgba, style.pointSize, style.face, measurer)
    }

    fun asGlyphs(frame: Rect, toPage: (Pt) -> Pt, turn: Double): ShapeItem? {
        val glyphs = outline(frame.w)
        if (glyphs.isEmpty()) return null
        val local = FreePath.map(glyphs) { Pt(frame.left + it.x, frame.top + it.y) }
        val lb = FreePath.bounds(local) ?: return null
        if (lb.w <= 0.0 || lb.h <= 0.0) return null
        val c = toPage(lb.center)
        return ShapeItem(
            ShapeKind.GLYPHS,
            Pt(c.x - lb.w / 2.0, c.y - lb.h / 2.0),
            Pt(c.x + lb.w / 2.0, c.y + lb.h / 2.0),
            strokeRgba = style.rgba,
            strokeWidth = GLYPH_PEN,
            fillRgba = style.rgba,
            path = FreePath.normalize(local, lb),
            rotation = turn,
        )
    }

    fun withText(text: String) = ShapeLabel(text, style, measurer)

    fun withStyle(style: TextStyle) = ShapeLabel(text, style, measurer)

    fun sameAs(other: ShapeLabel?): Boolean = other != null && other.text == text && other.style == style

    companion object {
        fun styleFor(item: Labelled, pointSize: Double, face: FontFace): TextStyle {
            val outline = item.labelInk.withAlpha(255)
            val fill = item.labelBackdrop
            val swallowed = fill != null && fill.a >= SOLID_FILL_ALPHA && fill.r == outline.r && fill.g == outline.g && fill.b == outline.b
            val color = if (!swallowed) outline else if (outline.luminance() > 0.55) Rgba(0, 0, 0) else Rgba(255, 255, 255)
            return TextStyle(color, pointSize, face)
        }

        private const val GLYPH_PEN = 0.5

        private const val SOLID_FILL_ALPHA = 160

        val FLAGS = TextFlags(wordWrap = true, alignLeft = false, alignTop = true)

        const val MIN_WIDTH_LINES = 2.0
    }
}
