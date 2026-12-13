package com.xnotes.core.infinite

import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect

object Minimap {

    const val WIDTH_PX = 168.0
    const val HEIGHT_PX = 120.0
    const val MARGIN_PX = 14.0

    const val PAD_PX = 8.0

    fun panel(viewportW: Int, viewportH: Int, insetRight: Double = 0.0, insetBottom: Double = 0.0): Rect = Rect(
        viewportW - insetRight - WIDTH_PX - MARGIN_PX,
        viewportH - insetBottom - HEIGHT_PX - MARGIN_PX,
        WIDTH_PX,
        HEIGHT_PX,
    )

    fun mappedExtent(contentBounds: Rect?, visible: Rect): Rect {
        val union = contentBounds?.union(visible) ?: visible
        // A degenerate extent (a single dot, an empty canvas) still needs an area to map into.
        val w = if (union.w > 1e-6) union.w else visible.w.coerceAtLeast(1.0)
        val h = if (union.h > 1e-6) union.h else visible.h.coerceAtLeast(1.0)
        return Rect(union.centerX - w / 2.0, union.centerY - h / 2.0, w, h)
    }

    fun scaleFor(extent: Rect, panel: Rect): Double {
        if (extent.w <= 0.0 || extent.h <= 0.0) return 1.0
        val availW = (panel.w - 2 * PAD_PX).coerceAtLeast(1.0)
        val availH = (panel.h - 2 * PAD_PX).coerceAtLeast(1.0)
        return minOf(availW / extent.w, availH / extent.h)
    }

    fun toPanel(p: Pt, extent: Rect, panel: Rect): Pt {
        val scale = scaleFor(extent, panel)
        return Pt(
            panel.centerX + (p.x - extent.centerX) * scale,
            panel.centerY + (p.y - extent.centerY) * scale,
        )
    }

    fun toPanel(r: Rect, extent: Rect, panel: Rect): Rect {
        val scale = scaleFor(extent, panel)
        val topLeft = toPanel(Pt(r.left, r.top), extent, panel)
        return Rect(topLeft.x, topLeft.y, r.w * scale, r.h * scale)
    }

    fun toContent(p: Pt, extent: Rect, panel: Rect): Pt {
        val scale = scaleFor(extent, panel)
        if (scale <= 0.0) return Pt(extent.centerX, extent.centerY)
        return Pt(
            extent.centerX + (p.x - panel.centerX) / scale,
            extent.centerY + (p.y - panel.centerY) / scale,
        )
    }
}
