package com.xnotes.core.model

import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect
import com.xnotes.core.pal.FillRule
import com.xnotes.core.pal.Renderer
import com.xnotes.core.vector.VectorContour
import com.xnotes.core.vector.VectorSeg

class PaperStrips(val rects: List<Rect>, val color: Rgba)

fun Page.paperStrips(doc: Document, paper: Rgba): List<PaperStrips> {
    val margin = margins.color ?: doc.margins.color
    if (margin == null && rooms.none { it.color != null }) return emptyList()
    val ins = insets(doc)
    val cover = Rect(-ins.left, -ins.top, ins.left + width + ins.right, ins.top + height + ins.bottom)
    val out = ArrayList<PaperStrips>()
    if (margin != null) {
        val strips = marginStrips(cover, Rect(0.0, 0.0, width, height))
        if (strips.isNotEmpty()) out += PaperStrips(strips, margin)
    }
    for (r in rooms) {
        val color = r.color ?: paper.takeIf { margin != null } ?: continue
        val band = if (r.sideways) Rect(r.at, cover.top, r.size, cover.h) else Rect(cover.left, r.at, cover.w, r.size)
        out += PaperStrips(listOf(band), color)
    }
    return out
}

fun paintPaperStrips(r: Renderer, strips: List<PaperStrips>) {
    for (s in strips) {
        val path = s.rects.map { rect ->
            val corners = listOf(Pt(rect.right, rect.top), Pt(rect.right, rect.bottom), Pt(rect.left, rect.bottom))
            VectorContour(Pt(rect.left, rect.top), corners.map { VectorSeg.Line(it) }, closed = true)
        }
        r.fillPath(path, s.color, FillRule.NONZERO)
    }
}
