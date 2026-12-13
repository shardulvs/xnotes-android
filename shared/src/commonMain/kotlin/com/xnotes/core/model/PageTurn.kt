package com.xnotes.core.model

import com.xnotes.core.geometry.Affine
import com.xnotes.core.geometry.Pt
import com.xnotes.core.pdf.TextQuad

object PageTurn {

    fun normalize(turns: Int): Int = ((turns % 4) + 4) % 4

    fun affine(w: Double, h: Double, turns: Int): Affine = when (normalize(turns)) {
        1 -> Affine(0.0, 1.0, -1.0, 0.0, h, 0.0)
        2 -> Affine(-1.0, 0.0, 0.0, -1.0, w, h)
        3 -> Affine(0.0, -1.0, 1.0, 0.0, 0.0, w)
        else -> Affine.IDENTITY
    }

    fun margins(m: PageMargins, turns: Int): PageMargins = when (normalize(turns)) {
        1 -> PageMargins(left = m.bottom, top = m.left, right = m.top, bottom = m.right, color = m.color)
        2 -> PageMargins(left = m.right, top = m.bottom, right = m.left, bottom = m.top, color = m.color)
        3 -> PageMargins(left = m.top, top = m.right, right = m.bottom, bottom = m.left, color = m.color)
        else -> m
    }

    fun markup(m: TextMarkup, wPts: Double, hPts: Double, turns: Int): TextMarkup {
        val q = normalize(turns)
        if (q == 0) return m
        val t = affine(wPts, hPts, q)
        val quads = m.quads.map { quad ->
            val a = t.apply(Pt(quad.left.toDouble(), quad.top.toDouble()))
            val b = t.apply(Pt(quad.right.toDouble(), quad.bottom.toDouble()))
            TextQuad(
                minOf(a.x, b.x).toFloat(), minOf(a.y, b.y).toFloat(), maxOf(a.x, b.x).toFloat(), maxOf(a.y, b.y).toFloat(),
                (quad.quarter + q) % 4,
            )
        }
        return TextMarkup(m.id, m.type, m.color, m.intensity, quads, m.text, m.note, m.created, m.modified)
    }

    fun turn(page: Page, doc: Document, turns: Int) {
        val q = normalize(turns)
        if (q == 0) return
        val t = affine(page.width, page.height, q)
        if (page.pdfPage != null) {
            val toPts = 72.0 / doc.dpi
            page.markups = page.markups.map { markup(it, page.sourceWidth * toPts, page.sourceHeight * toPts, q) }
            page.pdfTurn = normalize(page.pdfTurn + q)
        }
        page.rooms = Rooms.turned(page.rooms, page.width, page.height, q)
        for (item in page.items) {
            if (item is TextItem || item is AudioItem) {
                val c = item.bounds().center
                val to = t.apply(c)
                item.translate(to.x - c.x, to.y - c.y)
            } else {
                item.applyTransform(t)
            }
        }
        val resolved = page.resolvedMargins(doc)
        val turned = margins(resolved, q)
        if (turned != resolved) page.margins = turned
        if (q % 2 == 1) {
            val w = page.width
            page.width = page.height
            page.height = w
        }
    }
}

class PageShape private constructor(
    private val width: Double,
    private val height: Double,
    private val margins: PageMargins,
    private val markups: List<TextMarkup>,
    private val pdfTurn: Int,
    private val rooms: List<Room>,
    private val geometry: List<Pair<CanvasItem, GeometrySnapshot>>,
) {
    fun restore(page: Page) {
        page.width = width
        page.height = height
        page.margins = margins
        page.markups = markups
        page.pdfTurn = pdfTurn
        page.rooms = rooms
        for ((item, snap) in geometry) item.restoreGeometry(snap)
    }

    companion object {
        fun of(page: Page) = PageShape(
            page.width, page.height, page.margins, page.markups, page.pdfTurn, page.rooms, page.items.map { it to it.snapshotGeometry() },
        )

        fun bare(page: Page) = PageShape(page.width, page.height, page.margins, page.markups, page.pdfTurn, page.rooms, emptyList())
    }
}
