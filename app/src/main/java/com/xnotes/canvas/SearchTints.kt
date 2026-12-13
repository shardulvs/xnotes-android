package com.xnotes.canvas

import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect
import com.xnotes.core.model.Labelled
import com.xnotes.core.model.Rgba
import com.xnotes.core.model.ShapeLabel
import com.xnotes.core.model.TextItem
import com.xnotes.core.pal.Pen
import com.xnotes.core.pal.Renderer
import com.xnotes.core.pdf.PageText
import com.xnotes.core.pdf.TextQuads
import com.xnotes.core.search.SearchHit
import com.xnotes.core.search.SearchResults
import com.xnotes.core.search.SearchTarget
import com.xnotes.core.text.FlowFrame
import com.xnotes.core.text.FlowPos
import com.xnotes.core.text.FlowRange
import com.xnotes.platform.AndroidText
import java.util.WeakHashMap
import com.xnotes.core.model.displayRects

class SearchTints(
    private val state: CanvasState,
    private val texts: PdfTextSource,
    private val frame: () -> FlowFrame?,
    private val onViewChanged: () -> Unit,
    private val requestRender: () -> Unit,
) {
    private class Boxes(val pages: IntArray, val rects: Array<Rect>, val width: Double = 0.0)

    private var results: SearchResults? = null
    private var current: SearchHit? = null
    private val boxes = WeakHashMap<SearchHit, Boxes>()

    private var boxFrame: FlowFrame? = null

    private val reading = HashSet<Int>()
    private val unreadable = HashSet<Int>()

    private var revealing: SearchHit? = null

    fun show(results: SearchResults?, current: SearchHit?) {
        if (results == null || results.query != this.results?.query) {
            boxes.clear()
            reading.clear()
            unreadable.clear()
            revealing = null
        }
        this.results = results
        this.current = current
        requestRender()
    }

    fun draw(r: Renderer) {
        val res = results ?: return
        if (res.count == 0) return
        val f = frame()
        if (f !== boxFrame) {
            boxes.clear()
            boxFrame = f
        }
        val visible = state.visiblePageRange() ?: return
        val accent = state.palette.accent
        val faint = accent.withAlpha(FAINT_ALPHA)
        for (page in visible) {
            for (hit in res.hitsOn(page)) if (hit !== current) paint(r, hit, faint, null)
        }
        current?.let { paint(r, it, accent.withAlpha(CURRENT_ALPHA), Pen(accent, state.devicePxPerDp)) }
    }

    fun reveal(hit: SearchHit) {
        val shown = state.visiblePageRange()
        val bounds = boundsOf(hit)
        if (bounds != null) {
            revealing = null
            if (hit.page !in state.drawablePageRange()) state.goToPage(hit.page)
            scrollIntoView(bounds)
        } else {
            revealing = hit.takeIf { it.target == SearchTarget.Pdf && it.page !in unreadable }
            if (shown == null || hit.page !in shown) state.goToPage(hit.page)
        }
        onViewChanged()
        requestRender()
    }

    private fun paint(r: Renderer, hit: SearchHit, color: Rgba, outline: Pen?) {
        val b = boxesOf(hit) ?: return
        val target = hit.target
        if (target is SearchTarget.Label) {
            // A label turns with its shape, so its pieces are drawn as turned quads.
            for (k in b.rects.indices) {
                val quad = labelQuad(hit, target.item, b.rects[k]) ?: continue
                r.fillPolygon(quad, color)
                if (outline != null) r.strokePolygon(quad, outline)
            }
            return
        }
        for (k in b.rects.indices) {
            val rect = contentRect(hit, b, k) ?: continue
            r.fillRect(rect, color)
            if (outline != null) r.strokeRect(rect, outline)
        }
    }

    private fun boundsOf(hit: SearchHit): Rect? {
        val b = boxesOf(hit) ?: return null
        val target = hit.target
        if (target is SearchTarget.Label) {
            val corners = b.rects.mapNotNull { labelQuad(hit, target.item, it) }.flatten()
            return if (corners.isEmpty()) null else Rect.bounding(corners)
        }
        var acc: Rect? = null
        for (k in b.rects.indices) contentRect(hit, b, k)?.let { acc = acc?.union(it) ?: it }
        return acc
    }

    private fun contentRect(hit: SearchHit, b: Boxes, k: Int): Rect? {
        val target = hit.target
        if (target is SearchTarget.Box) {
            if (state.pageRects.getOrNull(hit.page) == null) return null
            val rel = b.rects[k]
            return state.fromPageSpaceRect(hit.page, Rect(target.item.pos.x + rel.left, target.item.pos.y + rel.top, rel.w, rel.h))
        }
        val page = b.pages[k]
        if (state.pageRects.getOrNull(page) == null) return null
        return state.fromPageSpaceRect(page, b.rects[k])
    }

    private fun boxesOf(hit: SearchHit): Boxes? {
        val target = hit.target
        boxes[hit]?.let { b ->
            val fresh = when (target) {
                is SearchTarget.Box -> b.width == target.item.textRect().w
                is SearchTarget.Label -> b.width == target.item.labelFrame()?.w
                else -> true
            }
            if (fresh) return b
        }
        val b = when (target) {
            SearchTarget.Pdf -> {
                val text = texts.peek(hit.page) ?: return readPage(hit.page)
                pdfBoxes(hit, text)
            }
            is SearchTarget.Flow -> flowBoxes(hit, target.para)
            is SearchTarget.Box -> textBoxBoxes(hit, target.item)
            is SearchTarget.Label -> labelBoxes(hit, target.item) ?: return null
        }
        boxes[hit] = b
        return b
    }

    private fun readPage(page: Int): Boxes? {
        if (page in unreadable || !reading.add(page)) return null
        val asked = results?.query
        texts.request(page) { text ->
            reading.remove(page)
            val res = results
            if (res == null || res.query != asked) return@request
            // Every match on the page at once, while its text is at hand: the cache keeps only a few pages.
            if (text == null) unreadable += page
            else for (hit in res.hitsOn(page)) if (hit.target == SearchTarget.Pdf) boxes[hit] = pdfBoxes(hit, text)
            revealing?.takeIf { it.page == page }?.let(::reveal)
            requestRender()
        }
        return null
    }

    private fun pdfBoxes(hit: SearchHit, text: PageText): Boxes {
        val quads = TextQuads.of(text, hit.sourceStart, hit.sourceEnd)
        val s = state.document.dpi / 72.0
        val page = state.document.pages.getOrNull(hit.page)
        // Text lies on the page as it was, so a match room cuts across shows in pieces.
        val rects = quads.flatMap { q ->
            val r = Rect(q.left * s, q.top * s, (q.right - q.left) * s, (q.bottom - q.top) * s)
            page?.displayRects(r) ?: listOf(r)
        }
        return Boxes(IntArray(rects.size) { hit.page }, rects.toTypedArray())
    }

    private fun flowBoxes(hit: SearchHit, para: Int): Boxes {
        val rects = frame()?.selectionRects(FlowRange(FlowPos(para, hit.sourceStart), FlowPos(para, hit.sourceEnd))).orEmpty()
        return Boxes(IntArray(rects.size) { rects[it].first }, Array(rects.size) { rects[it].second })
    }

    private fun textBoxBoxes(hit: SearchHit, item: TextItem): Boxes {
        val c = item.content
        val range = FlowRange(c.frozen.posAtGlobal(hit.sourceStart), c.frozen.posAtGlobal(hit.sourceEnd))
        val rects = c.frame.selectionRects(range).map { it.second }
        return Boxes(IntArray(0), rects.toTypedArray(), c.w)
    }

    private fun labelBoxes(hit: SearchHit, item: Labelled): Boxes? {
        val label = item.label ?: return null
        val frame = item.labelFrame() ?: return null
        val text = label.text
        val l = AndroidText.layout(text, frame.w.toInt(), AndroidText.textPaint(label.font), ShapeLabel.FLAGS)
        val a = hit.sourceStart.coerceIn(0, text.length)
        val b = hit.sourceEnd.coerceIn(a, text.length)
        val out = ArrayList<Rect>()
        if (b > a) {
            for (line in l.getLineForOffset(a)..l.getLineForOffset(b - 1)) {
                val s = maxOf(a, l.getLineStart(line))
                val e = minOf(b, l.getLineEnd(line))
                if (e <= s) continue
                val x0 = l.getPrimaryHorizontal(s).toDouble()
                val x1 = if (e == l.getLineEnd(line) && line + 1 < l.lineCount) l.getLineRight(line).toDouble() else l.getPrimaryHorizontal(e).toDouble()
                val top = l.getLineTop(line).toDouble()
                out += Rect(minOf(x0, x1), top, kotlin.math.abs(x1 - x0), l.getLineBottom(line) - top)
            }
        }
        return Boxes(IntArray(0), out.toTypedArray(), frame.w)
    }

    private fun labelQuad(hit: SearchHit, item: Labelled, rel: Rect): List<Pt>? {
        if (state.pageRects.getOrNull(hit.page) == null) return null
        val frame = item.labelFrame() ?: return null
        val r = Rect(frame.left + rel.left, frame.top + rel.top, rel.w, rel.h)
        return listOf(r.topLeft, Pt(r.right, r.top), Pt(r.right, r.bottom), Pt(r.left, r.bottom))
            .map { state.fromPageSpace(hit.page, item.labelToPage(it)) }
    }

    private fun scrollIntoView(c: Rect) = state.scrollIntoView(c, REVEAL_MARGIN_DP * state.devicePxPerDp)

    private companion object {
        const val FAINT_ALPHA = 64
        const val CURRENT_ALPHA = 115

        const val REVEAL_MARGIN_DP = 48.0
    }
}
