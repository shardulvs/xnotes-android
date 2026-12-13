package com.xnotes.canvas

import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect
import com.xnotes.core.model.TextMarkup
import com.xnotes.core.pal.Pen
import com.xnotes.core.pal.Renderer
import com.xnotes.core.pdf.NoteIcon
import com.xnotes.core.model.displayRects

class NoteIcons(private val state: CanvasState) {

    class Icon(val page: Int, val markup: TextMarkup, val tip: Pt)

    fun draw(r: Renderer) {
        val dp = state.devicePxPerDp
        for (icon in shown()) {
            val colors = NoteIcon.colorsOf(icon.markup.color)
            val outline = NoteIcon.outline(icon.tip, dp)
            r.fillPolygon(outline, colors.fill)
            r.strokePolygon(outline, Pen(colors.edge, NoteIcon.EDGE_DP * dp))
            val pen = Pen(colors.lines, NoteIcon.LINE_DP * dp)
            for ((a, b) in NoteIcon.lines(icon.tip, dp)) r.strokePolyline(listOf(a, b), pen)
        }
    }

    fun at(p: Pt): Icon? = shown().lastOrNull { NoteIcon.target(it.tip, state.devicePxPerDp).contains(p) }

    fun bounds(icon: Icon): Rect = NoteIcon.bounds(icon.tip, state.devicePxPerDp)

    fun iconOf(page: Int, m: TextMarkup): Icon? {
        val q = m.quads.firstOrNull() ?: return null
        if (page !in state.pageRects.indices) return null
        val s = state.document.dpi / 72.0
        val shown = state.document.pages.getOrNull(page)?.displayRects(Rect.ltrb(q.left * s, q.top * s, q.right * s, q.bottom * s))?.firstOrNull() ?: return null
        val c = state.fromPageSpaceRect(page, shown)
        return Icon(page, m, NoteIcon.tipFor(state.contentToViewport(Pt(c.left, c.top)), state.devicePxPerDp))
    }

    private fun shown(): List<Icon> {
        val view = state.visibleContentRect()
        // An icon stands above its markup, so a page starting just below the view can show one.
        val reach = NoteIcon.REACH_DP * state.devicePxPerDp / state.zoom
        val near = Rect(view.x, view.y, view.w, view.h + reach)
        val out = ArrayList<Icon>()
        for (i in state.drawablePageRange()) {
            val pr = state.pageRects.getOrNull(i) ?: continue
            if (!pr.intersects(near)) continue
            val page = state.document.pages.getOrNull(i) ?: continue
            for (m in page.markups) if (m.note != null) iconOf(i, m)?.let { out += it }
        }
        return out
    }
}
