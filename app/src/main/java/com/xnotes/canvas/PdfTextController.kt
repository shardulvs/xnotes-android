package com.xnotes.canvas

import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect
import com.xnotes.core.pal.Renderer
import com.xnotes.core.pdf.PageText
import com.xnotes.core.pdf.TextHit
import com.xnotes.core.pdf.TextPos
import com.xnotes.core.pdf.TextQuad
import com.xnotes.core.pdf.TextSelection
import com.xnotes.core.pdf.TextWords
import com.xnotes.core.model.sourcePoint
import com.xnotes.core.model.displayPoint
import com.xnotes.core.model.displayRects

interface PdfTextSource {
    fun peek(page: Int): PageText?

    fun prefetch(page: Int)

    fun request(page: Int, onReady: (PageText?) -> Unit)
}

class PdfTextController(
    private val state: CanvasState,
    private val texts: PdfTextSource,
    private val onViewChanged: () -> Unit,
    private val requestRender: () -> Unit,
) {
    var selection: TextSelection? = null
        private set

    var onSettled: () -> Unit = {}

    var onCleared: () -> Unit = {}

    var onHaptic: () -> Unit = {}

    var onMarked: (TextSelection) -> Unit = {}

    var drawMark: ((Renderer, Int, List<TextQuad>) -> Unit)? = null

    private val handles = TextHandles(state)
    private var dragging: TextHandles.Handle? = null
    private var fixed: TextPos? = null
    private var grabOffset = Pt(0.0, 0.0)

    private var word: TextSelection? = null

    private var toolDrag = false
    private var anchor: TextPos? = null
    var marking = false
        private set
    private var pressing = false
    private var dragAt: Pt? = null

    private var pressGen = 0

    private val reading = HashSet<Int>()
    private val readForSelection = HashSet<Int>()

    private val ptPerPx: Double get() = 72.0 / state.document.dpi

    fun prefetch(page: Int) = texts.prefetch(page)

    fun longPress(page: Int, pageLocal: Pt, noText: () -> Unit) {
        pressing = true
        val gen = ++pressGen
        texts.peek(page)?.let { return selectWord(page, it, pageLocal, noText) }
        texts.request(page) {
            if (gen != pressGen) return@request
            val text = texts.peek(page)
            if (text == null) noText() else selectWord(page, text, pageLocal, noText)
            if (!pressing && selection != null) onSettled()
        }
    }

    fun beginToolDrag(page: Int, pageLocal: Pt, mark: Boolean) {
        pressing = true
        toolDrag = true
        marking = mark
        val gen = ++pressGen
        texts.peek(page)?.let { return anchorAt(page, it, pageLocal) }
        texts.request(page) { text ->
            if (gen != pressGen || text == null) return@request
            anchorAt(page, text, pageLocal)
            dragAt?.let { follow(it) }
            requestRender()
        }
    }

    private fun anchorAt(page: Int, text: PageText, pageLocal: Pt) {
        val at = state.document.pages.getOrNull(page)?.sourcePoint(pageLocal) ?: return
        val x = (at.x * ptPerPx).toFloat()
        val y = (at.y * ptPerPx).toFloat()
        val slop = (TOUCH_SLOP_DP * state.devicePxPerDp / state.zoom * ptPerPx).toFloat()
        val offset = TextHit.offsetAt(text, x, y, slop)
        if (offset < 0) return
        val pos = TextPos(page, offset)
        readForSelection.clear()
        anchor = pos
        selection = TextSelection(pos, pos)
    }

    private fun selectWord(page: Int, text: PageText, pageLocal: Pt, noText: () -> Unit) {
        // A press in room inserted into the page is off its text.
        val at = state.document.pages.getOrNull(page)?.sourcePoint(pageLocal) ?: return noText()
        val x = (at.x * ptPerPx).toFloat()
        val y = (at.y * ptPerPx).toFloat()
        val slop = (TOUCH_SLOP_DP * state.devicePxPerDp / state.zoom * ptPerPx).toFloat()
        var i = TextHit.charAt(text, x, y, slop)
        if (i < 0) return noText()
        if (isBlank(text, i)) i = besideBlank(text, i, x, y)
        val range = TextWords.wordAt(text, i)
        val sel = TextSelection(TextPos(page, range.first), TextPos(page, range.last + 1))
        readForSelection.clear()
        word = sel.takeIf { pressing }
        selection = sel
        onHaptic()
        requestRender()
    }

    fun press(viewport: Pt): Boolean {
        val sel = selection ?: return false
        val start = caret(sel, atEnd = false)
        val end = caret(sel, atEnd = true)
        val h = handles.grab(
            viewport, start?.let { handles.center(it.tip, isStart = true) }, end?.let { handles.center(it.tip, isStart = false) },
        ) ?: return false
        dragging = h
        fixed = if (h == TextHandles.Handle.START) sel.end else sel.start
        // Aim the drag at the caret the handle hangs from, not at the finger below it, so the end
        // follows the line the handle marks.
        val held = if (h == TextHandles.Handle.START) start else end
        grabOffset = held?.let { state.contentToViewport(it.middle) }?.let { Pt(it.x - viewport.x, it.y - viewport.y) } ?: Pt(0.0, 0.0)
        pressing = true
        return true
    }

    fun dragTo(viewport: Pt) {
        if (dragging == null && word == null && !toolDrag) return
        dragAt = viewport
        follow(viewport)
        if (state.verticalScroll) {
            handles.autoscroll(viewport) { at ->
                onViewChanged()
                follow(at)
                requestRender()
            }
        }
        requestRender()
    }

    fun release() {
        handles.stopAutoscroll()
        val selecting = dragging != null || word != null
        val tool = toolDrag
        val marked = marking
        dragging = null
        fixed = null
        word = null
        dragAt = null
        pressing = false
        toolDrag = false
        anchor = null
        val sel = selection
        when {
            tool && (sel == null || sel.isEmpty) -> clear()
            tool && marked -> onMarked(sel!!)
            (selecting || tool) && sel != null -> onSettled()
        }
    }

    fun interrupt() {
        if (toolDrag && marking) clear() else release()
    }

    fun clear() {
        pressGen++
        pressing = false
        if (selection == null && dragging == null && word == null && !toolDrag) return
        handles.stopAutoscroll()
        selection = null
        dragging = null
        fixed = null
        word = null
        dragAt = null
        toolDrag = false
        anchor = null
        marking = false
        reading.clear()
        readForSelection.clear()
        onCleared()
        requestRender()
    }

    private fun follow(viewport: Pt) {
        val h = dragging
        val target = if (h != null) Pt(viewport.x + grabOffset.x, viewport.y + grabOffset.y) else viewport
        val pos = posAt(state.viewportToContent(target)) ?: return
        val a = anchor
        selection = if (h != null) {
            val f = fixed ?: return
            if (pos == f) return
            TextSelection.between(f, pos)
        } else if (toolDrag) {
            TextSelection.between(a ?: return, pos)
        } else {
            val w = word ?: return
            if (pos < w.start) TextSelection(pos, w.end) else TextSelection(w.start, maxOf(pos, w.end))
        }
    }

    private fun posAt(content: Pt): TextPos? {
        val (page, local) = state.pagePointAt(content) ?: return null
        val text = texts.peek(page)
        if (text == null) {
            if (state.document.pages[page].pdfPage != null && reading.add(page)) {
                texts.request(page) {
                    reading.remove(page)
                    dragAt?.let { follow(it) }
                    requestRender()
                }
            }
            return null
        }
        // Dragged across room, the selection runs on from where the room opened.
        val at = state.document.pages[page].sourcePoint(local, clamp = true) ?: local
        val x = (at.x * ptPerPx).toFloat()
        val y = (at.y * ptPerPx).toFloat()
        val offset = TextHit.offsetAt(text, x, y, reach = Float.POSITIVE_INFINITY)
        return if (offset < 0) null else TextPos(page, offset)
    }

    fun drawOverlay(r: Renderer) {
        val sel = selection ?: return
        val mark = drawMark
        if (marking && mark != null) {
            val visible = state.visiblePageRange() ?: return
            for (page in maxOf(sel.start.page, visible.first)..minOf(sel.end.page, visible.last)) {
                val text = texts.peek(page) ?: continue
                val quads = sel.quads(page, text)
                if (quads.isNotEmpty()) mark(r, page, quads)
            }
            return
        }
        val accent = state.palette.accent
        val tint = accent.withAlpha(70)
        forEachQuad(sel) { page, q -> for (c in contentRects(page, q)) r.fillRect(c, tint) }
        caret(sel, atEnd = false)?.let { handles.draw(r, handles.center(it.tip, isStart = true), isStart = true, accent) }
        caret(sel, atEnd = true)?.let { handles.draw(r, handles.center(it.tip, isStart = false), isStart = false, accent) }
    }

    fun menuAnchor(): Rect? {
        val sel = selection ?: return null
        var l = Double.MAX_VALUE
        var t = Double.MAX_VALUE
        var r = -Double.MAX_VALUE
        var b = -Double.MAX_VALUE
        forEachQuad(sel) { page, q ->
            for (c in contentRects(page, q)) {
                l = minOf(l, c.left)
                t = minOf(t, c.top)
                r = maxOf(r, c.right)
                b = maxOf(b, c.bottom)
            }
        }
        if (l > r) return null
        val tl = state.contentToViewport(Pt(l, t))
        val br = state.contentToViewport(Pt(r, b))
        return Rect(tl.x, tl.y, br.x - tl.x, br.y - tl.y)
    }

    private inline fun forEachQuad(sel: TextSelection, each: (Int, TextQuad) -> Unit) {
        val visible = state.visiblePageRange() ?: return
        for (page in maxOf(sel.start.page, visible.first)..minOf(sel.end.page, visible.last)) {
            val text = texts.peek(page)
            if (text == null) {
                if (readForSelection.add(page)) texts.request(page) { requestRender() }
                continue
            }
            for (q in sel.quads(page, text)) each(page, q)
        }
    }

    private fun contentRects(page: Int, q: TextQuad): List<Rect> {
        val s = 1 / ptPerPx
        val src = Rect(q.left * s, q.top * s, (q.right - q.left) * s, (q.bottom - q.top) * s)
        val p = state.document.pages.getOrNull(page) ?: return emptyList()
        return p.displayRects(src).map { state.fromPageSpaceRect(page, it) }
    }

    private class Caret(val tip: Pt, val middle: Pt)

    private fun caret(sel: TextSelection, atEnd: Boolean): Caret? {
        val pos = if (atEnd) sel.end else sel.start
        if (pos.page !in state.drawablePageRange()) return null
        val text = texts.peek(pos.page) ?: return null
        val c = (if (atEnd) sel.endCaret(text) else sel.startCaret(text)) ?: return null
        val s = 1 / ptPerPx
        val p = state.document.pages[pos.page]
        val top = state.fromPageSpace(pos.page, p.displayPoint(Pt(c.topX * s, c.topY * s)))
        val bottom = state.fromPageSpace(pos.page, p.displayPoint(Pt(c.bottomX * s, c.bottomY * s)))
        return Caret(if (top.y > bottom.y) top else bottom, Pt((top.x + bottom.x) / 2, (top.y + bottom.y) / 2))
    }

    private fun isBlank(text: PageText, i: Int): Boolean = Character.isSpaceChar(text.codepoint(i)) || Character.isWhitespace(text.codepoint(i))

    private fun besideBlank(text: PageText, i: Int, x: Float, y: Float): Int {
        var best = i
        var bestDist = Float.MAX_VALUE
        for (j in intArrayOf(i - 1, i + 1)) {
            if (j !in 0 until text.length || !text.hasBox(j) || isBlank(text, j)) continue
            val dx = maxOf(text.left(j) - x, 0f, x - text.right(j))
            val dy = maxOf(text.top(j) - y, 0f, y - text.bottom(j))
            val dist = dx * dx + dy * dy
            if (dist < bestDist) {
                best = j
                bestDist = dist
            }
        }
        return best
    }

    companion object {
        const val TOUCH_SLOP_DP = 12.0
    }
}
