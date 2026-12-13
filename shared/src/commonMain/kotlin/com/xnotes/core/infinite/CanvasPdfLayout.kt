package com.xnotes.core.infinite

import com.xnotes.core.geometry.Rect
import com.xnotes.core.model.Orientation
import com.xnotes.core.model.PageSize

object CanvasPdfLayout {

    const val MAX_PAGE_POINTS = 14400.0

    private const val MARGIN_FRACTION = 0.02

    private const val MIN_MARGIN_INCHES = 0.08
    private const val MAX_MARGIN_INCHES = 0.5

    data class Layout(val cover: Rect, val scale: Double) {

        val widthPoints: Double get() = (cover.w * scale).coerceAtLeast(1.0)
        val heightPoints: Double get() = (cover.h * scale).coerceAtLeast(1.0)

        fun zoomEquivalent(dpi: Int): Double {
            val base = 72.0 / (if (dpi > 0) dpi else PageSize.DEFAULT_DPI)
            return if (base > 0.0) scale / base else 1.0
        }
    }

    fun of(content: Rect?, dpi: Int): Layout {
        val safeDpi = if (dpi > 0) dpi else PageSize.DEFAULT_DPI
        val base = 72.0 / safeDpi
        val body = content?.takeIf { it.isFinite() && it.w > 0.0 && it.h > 0.0 }
            ?: return Layout(blankPage(safeDpi), base)
        val cover = body.outset(marginFor(body, safeDpi))
        val overshoot = maxOf(cover.w * base, cover.h * base) / MAX_PAGE_POINTS
        return Layout(cover, if (overshoot > 1.0) base / overshoot else base)
    }

    private fun marginFor(body: Rect, dpi: Int): Double =
        (maxOf(body.w, body.h) * MARGIN_FRACTION)
            .coerceIn(MIN_MARGIN_INCHES * dpi, MAX_MARGIN_INCHES * dpi)

    private fun blankPage(dpi: Int): Rect {
        val (w, h) = PageSize.A4.pixels(Orientation.PORTRAIT, dpi)
        return Rect(0.0, 0.0, w, h)
    }
}
