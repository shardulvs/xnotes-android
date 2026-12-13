package com.xnotes.canvas

import android.os.Handler
import android.os.Looper
import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect
import com.xnotes.core.history.AddPageAuto
import com.xnotes.core.history.Command
import com.xnotes.core.history.CompositeCommand
import com.xnotes.core.history.FlowEditParagraph
import com.xnotes.core.history.History
import com.xnotes.core.history.ParaSnapshot
import com.xnotes.core.model.Page
import com.xnotes.core.model.Rgba
import com.xnotes.core.text.CellIndex
import com.xnotes.core.text.caretPreviewSpan
import com.xnotes.core.text.CharStyle
import com.xnotes.core.text.FlowEditor
import com.xnotes.core.text.FlowFrame
import com.xnotes.core.text.FlowHit
import com.xnotes.core.text.FlowPos
import com.xnotes.core.text.FlowRange
import com.xnotes.core.text.InputRules
import com.xnotes.core.text.Paragraph
import com.xnotes.core.text.SelShape
import com.xnotes.core.text.SlashCommands
import com.xnotes.core.text.TextFlow
import com.xnotes.core.text.wordRangeAt
import kotlin.math.abs

class FlowTextController(
    private val state: CanvasState,
    private val history: History,
    private val flow: () -> TextFlow,
    private val frame: () -> FlowFrame?,
    private val slotHeight: () -> Double,
    private val onChanged: (live: Boolean) -> Unit,
    private val onFlushed: () -> Unit,
    private val onSessionChanged: (Boolean) -> Unit,
    private val onViewChanged: () -> Unit,
    private val requestRender: () -> Unit,
) {
    private val pages = object : FlowSurface {
        override val flow: TextFlow get() = this@FlowTextController.flow()
        override val frame: FlowFrame? get() = this@FlowTextController.frame()

        override fun localAt(content: Pt): Pair<Int, Pt>? = state.pagePointAt(content)

        override fun toContent(page: Int, rect: Rect): Rect? =
            if (state.pageRects.getOrNull(page) == null) null else state.fromPageSpaceRect(page, rect)

        override fun lift(on: Boolean) {
            state.flowLifted = on
            invalidateFlowPages()
        }

        override fun changed(live: Boolean) = onChanged(live)

        override fun grow(): List<Command> = autoAppendPages()

        override fun fillHeight(): Double = slotHeight()
    }

    var surface: FlowSurface = pages
        private set

    val box: BoxSurface? get() = surface as? BoxSurface

    fun retarget(to: FlowSurface?) {
        endSession()
        surface = to ?: pages
        pendingStyle = null
        selection = FlowRange.caret(FlowPos.START)
    }

    var active = false
        private set

    var selection: FlowRange = FlowRange.caret(FlowPos.START)
        private set(value) {
            field = value
            onCaretChanged()
        }

    var onCaretChanged: () -> Unit = {}

    var onTransactionChanged: (() -> Unit)? = null

    val hasPendingBurst: Boolean get() = burstPara != null || pendingPrefix != null

    var pendingStyle: CharStyle? = null

    var styleAt: (FlowPos) -> CharStyle? = { null }

    var markdownInput = true

    var slashCommands = true

    var highlight: () -> Rgba = { CharStyle.DEFAULT_HIGHLIGHT }

    private val slash: Boolean get() = slashCommands && box == null

    private fun fits(rule: InputRules.Rule): Boolean = box == null || InputRules.fitsBox(rule)

    var onEmojiEnter: () -> Boolean = { false }

    var onSlashEnter: () -> Boolean = { false }

    var pendingPrefix: Command? = null
        set(value) {
            field = value
            onTransactionChanged?.invoke()
        }

    var imeSync: () -> Unit = {}

    var onEdited: () -> Unit = {}

    var onTyped: () -> Unit = {}

    var requestIme: () -> Unit = {}

    var onHaptic: () -> Unit = {}

    var onContextMenu: (Pt) -> Unit = {}

    var onTableHold: (com.xnotes.core.text.FlowTable) -> Unit = {}

    // a long press that held the table itself (a rule, padding, empty cell space): no text selection
    private var tableHold = false

    var gated: () -> Boolean = { false }

    var onGatedTap: () -> Unit = {}

    private var pressGated = false

    var mirrorStale = false

    var caretMetricsFor: ((CharStyle) -> com.xnotes.core.pal.LineMetrics)? = null

    private val handler = Handler(Looper.getMainLooper())
    private val idleFlush = Runnable { flushBurst() }

    // one coalesced typing burst: a single paragraph edited since the last flush
    private var burstPara: Paragraph? = null
    private var burstBefore: ParaSnapshot? = null
    private val burstExtras = mutableListOf<Command>()

    // press/drag gesture state: a short drag pans the document (handed back to the
    // interaction controller); selection arms only after a LONG PRESS, then extends by drag
    private var pressAnchor: FlowPos? = null
    private var pressHit: FlowHit? = null
    private var pressViewport = Pt(0.0, 0.0)
    private var pressContent = Pt(0.0, 0.0)
    private var selectionArmed = false
    private var armedAnchor: FlowRange? = null
    private var lastTapAtMs = 0L
    private var lastTapViewport = Pt(0.0, 0.0)
    private val longPressRun = Runnable { onLongPressFired() }

    // selection handles + edge autoscroll while extending a selection
    private val handles = TextHandles(state)
    private var draggingHandle: TextHandles.Handle? = null
    private var handleFixed: FlowPos? = null
    private var handleGrabOffset = Pt(0.0, 0.0)

    fun startSession(range: FlowRange) {
        if (active) {
            selection = range
            imeSync()
            requestRender()
            return
        }
        active = true
        selection = range
        surface.lift(true)
        onSessionChanged(true)
        requestRender()
    }

    fun endSession() = try { endSessionContent() } finally { onTransactionChanged?.invoke() }

    private fun endSessionContent() {
        handler.removeCallbacks(longPressRun)
        handles.stopAutoscroll()
        draggingHandle = null
        handleFixed = null
        flushPendingEdits()
        if (!active) return
        active = false
        surface.lift(false)
        onSessionChanged(false)
        requestRender()
    }

    private fun invalidateFlowPages() {
        val f = frame() ?: return
        val pages = state.document.pages
        f.pagesWithLines().forEach { i -> pages.getOrNull(i)?.let(state::invalidatePage) }
    }

    fun pressAt(content: Pt, viewport: Pt) {
        pressViewport = viewport
        pressContent = content
        pressGated = gated()
        tableHold = false
        if (pressGated) return
        selectionArmed = false
        armedAnchor = null
        // Grabbing a selection handle resizes the selection from its other end.
        if (active && !selection.collapsed) {
            grabHandle(viewport)?.let { h ->
                val r = selection.normalized()
                draggingHandle = h
                handleFixed = if (h == TextHandles.Handle.START) r.end else r.start
                val moving = if (h == TextHandles.Handle.START) r.start else r.end
                handleGrabOffset = caretAnchorViewport(moving)
                    ?.let { Pt(it.x - viewport.x, it.y - viewport.y) } ?: Pt(0.0, 0.0)
                return
            }
        }
        val (pi, local) = surface.localAt(content) ?: return
        val hit = surface.frame?.hitTest(pi, local) ?: return
        pressHit = hit
        pressAnchor = when (hit) {
            is FlowHit.Caret -> hit.pos
            is FlowHit.Checkbox -> FlowPos(hit.paraIndex, 0)
            FlowHit.BeyondEnd -> surface.flow.endPos()
        }
        handler.removeCallbacks(longPressRun)
        handler.postDelayed(longPressRun, LONG_PRESS_MS)
    }

    private fun onLongPressFired() {
        val anchor = pressAnchor ?: return
        val held = surface.localAt(pressContent)?.let { (pi, local) ->
            surface.frame?.tablePressAt(pi, local, TABLE_RULE_SLOP_DP * state.devicePxPerDp / state.zoom)
        }
        if (held != null && !held.second) {
            tableHold = true
            onHaptic()
            onTableHold(held.first)
            requestRender()
            return
        }
        if (!active) startSession(FlowRange.caret(anchor))
        if (pressHit == FlowHit.BeyondEnd) {
            // Below the text: place the caret on the pressed line (empty-line fill) instead.
            tapBeyondEnd(pressContent)
            selectionArmed = true
            armedAnchor = FlowRange.caret(selection.end)
        } else {
            val word = wordRangeAt(surface.flow, anchor).normalized()
            selectionArmed = true
            armedAnchor = word
            selection = if (word.collapsed) FlowRange.caret(anchor) else word
        }
        onHaptic()
        imeSync()
        requestRender()
    }

    fun dragTo(content: Pt, viewport: Pt): Boolean {
        if (pressGated) return viewport.distanceTo(pressViewport) > DRAG_SLOP
        if (tableHold) return false
        if (draggingHandle != null || selectionArmed) {
            updateDragSelection(viewport)
            handles.autoscroll(viewport) { vp ->
                onViewChanged()
                updateDragSelection(vp)
                requestRender()
            }
            requestRender()
            return false
        }
        if (viewport.distanceTo(pressViewport) <= DRAG_SLOP) return false
        handler.removeCallbacks(longPressRun)
        pressAnchor = null
        pressHit = null
        return true
    }

    private fun updateDragSelection(viewport: Pt) {
        if (draggingHandle != null) {
            // The teardrop hangs below its line: keep the grip offset from the grab, so
            // the caret follows the line the handle marks, not the line under the finger.
            val at = Pt(viewport.x + handleGrabOffset.x, viewport.y + handleGrabOffset.y)
            val pos = caretPosAt(state.viewportToContent(at)) ?: return
            selection = FlowRange(handleFixed ?: return, pos)
            return
        }
        val pos = caretPosAt(state.viewportToContent(viewport)) ?: return
        val a = armedAnchor ?: FlowRange.caret(pressAnchor ?: return)
        selection = if (pos < a.start) FlowRange(a.end, pos) else FlowRange(a.start, pos)
    }

    fun release(content: Pt, viewport: Pt, timeMs: Long) {
        handler.removeCallbacks(longPressRun)
        handles.stopAutoscroll()
        if (pressGated) {
            pressGated = false
            onGatedTap()
            requestRender()
            return
        }
        if (tableHold) {
            tableHold = false
            pressHit = null
            pressAnchor = null
            return
        }
        val hit = pressHit
        pressHit = null
        pressAnchor = null
        if (draggingHandle != null) {
            draggingHandle = null
            handleFixed = null
            imeSync()
            requestRender()
            onContextMenu(viewport)
            return
        }
        if (selectionArmed) {
            selectionArmed = false
            armedAnchor = null
            imeSync()
            requestRender()
            onContextMenu(viewport)
            return
        }
        when (hit) {
            null -> Unit
            is FlowHit.Checkbox -> {
                flushBurst()
                commitEdit(FlowEditor(surface.flow).toggleChecked(hit.paraIndex), null)
            }
            is FlowHit.Caret -> {
                val isDouble = timeMs - lastTapAtMs < DOUBLE_TAP_MS &&
                    viewport.distanceTo(lastTapViewport) < DOUBLE_TAP_SLOP
                lastTapAtMs = timeMs
                lastTapViewport = viewport
                val carry = typingStyle()
                if (active) placeCaret(hit.pos) else startSession(FlowRange.caret(hit.pos))
                carryOnto(hit.pos.para, carry)
                requestIme()
                if (isDouble) {
                    selection = wordRangeAt(surface.flow, hit.pos)
                    imeSync()
                    requestRender()
                }
            }
            FlowHit.BeyondEnd -> {
                lastTapAtMs = timeMs
                lastTapViewport = viewport
                tapBeyondEnd(content)
                requestIme()
            }
        }
    }

    fun tapAt(content: Pt) {
        val (pi, local) = surface.localAt(content) ?: return
        when (val hit = surface.frame?.hitTest(pi, local)) {
            null -> Unit
            is FlowHit.Caret ->
                if (active) placeCaret(hit.pos) else startSession(FlowRange.caret(hit.pos))
            is FlowHit.Checkbox ->
                if (active) placeCaret(FlowPos(hit.paraIndex, 0)) else startSession(FlowRange.caret(FlowPos(hit.paraIndex, 0)))
            FlowHit.BeyondEnd -> tapBeyondEnd(content)
        }
    }

    private fun tapBeyondEnd(content: Pt) {
        val flow = surface.flow
        val slot = surface.fillHeight()
        // A surface that does not fill takes the caret at its end instead.
        if (slot <= 0.0) {
            if (active) placeCaret(flow.endPos()) else startSession(FlowRange.caret(flow.endPos()))
            return
        }
        val (pi, local) = surface.localAt(content) ?: return
        val f = surface.frame ?: return
        var count = f.emptyLinesToReach(pi, local.y, slot)
        if (flow.paragraphs.isEmpty() && count <= 0) count = 1
        val carry = typingStyle()
        if (!active) startSession(FlowRange.caret(flow.endPos()))
        if (count <= 0) {
            placeCaret(flow.endPos())
            carryOnto(flow.endPos().para, carry)
            return
        }
        flushBurst()
        val (cmd, caret) = FlowEditor(flow).appendEmptyLines(count)
        commitEdit(cmd, caret)
        carryOnto(caret.para, carry)
    }

    private fun typingStyle(): CharStyle {
        val flow = surface.flow
        val s = (if (active) pendingStyle ?: FlowEditor(flow).charStyleAt(selection.end) else FlowEditor(flow).charStyleAt(flow.endPos()))
        return CharStyle(bold = s.bold, italic = s.italic, color = s.color, sizePt = s.sizePt, face = s.face)
    }

    private fun carryOnto(para: Int, style: CharStyle) {
        val p = surface.flow.paragraphs.getOrNull(para) ?: return
        if (p.length != 0 || p.codeLang != null || p.headingLevel > 0 || style == CharStyle.DEFAULT) return
        pendingStyle = style
        requestRender()
    }

    fun placeCaret(pos: FlowPos) {
        flushBurst()
        pendingStyle = null
        selection = FlowRange.caret(pos)
        imeSync()
        ensureCaretVisible()
        requestRender()
    }

    fun setSelection(range: FlowRange, syncIme: Boolean = true) {
        selection = range
        if (syncIme) imeSync()
        requestRender()
    }

    fun selectAll() {
        if (surface.flow.paragraphs.isEmpty()) return
        selection = FlowRange(FlowPos.START, surface.flow.endPos())
        imeSync()
        requestRender()
    }

    fun applyReplace(range: FlowRange, text: String, style: CharStyle? = null): FlowPos =
        try { applyReplaceContent(range, text, style) } finally { onTransactionChanged?.invoke() }

    private fun applyReplaceContent(range: FlowRange, text: String, style: CharStyle?): FlowPos {
        val r = range.normalized()
        if (r.start.para != r.end.para) {
            val cells = CellIndex(surface.flow.paragraphs)
            if (cells.shapeOf(r) != SelShape.Text) {
                // The model will not do what the mirror just did: resync it afterwards.
                mirrorStale = true
                // Only a selection the user made may cross cells; a caret's backspace or
                // delete eating a cell or table boundary is refused.
                if (r != selection.normalized()) return selection.end
            }
        }
        val flow = surface.flow
        val para = flow.paragraphs.getOrNull(r.start.para)
        if (text == "\n" && r.collapsed) {
            if (slash && onSlashEnter()) return selection.end
            if (markdownInput && onEmojiEnter()) return selection.end
            InputRules.forEnter(flow, r.start, markdownInput)?.takeIf { fits(it) }?.let { return applyRule(it, r.start) }
        }
        // The armed style is only spent on text that actually lands; a deletion keeps it.
        val effStyle = style
            ?: (if (text.isNotEmpty()) pendingStyle?.also { pendingStyle = null } else null)
            ?: (if (text.isNotEmpty()) styleAt(r.start) else null)
        if (r.start.para == r.end.para && '\n' !in text && para != null) {
            if (burstPara !== para) {
                flushBurst()
                burstPara = para
                burstBefore = ParaSnapshot.of(para)
            }
            val (_, caret) = FlowEditor(flow).replaceRange(r, text, effStyle)
            surface.changed(active)
            burstExtras += surface.grow()
            selection = FlowRange.caret(caret)
            onTyped()
            if (markdownInput) InputRules.forTyped(flow, caret, text)?.takeIf { fits(it) }?.let { return applyRule(it, caret) }
            if (slash && text == "/") {
                SlashCommands.escapeAt(flow, caret)?.let { return dropSlash(caret.para, it) }
            }
            handler.removeCallbacks(idleFlush)
            handler.postDelayed(idleFlush, BURST_IDLE_MS)
            ensureCaretVisible()
            requestRender()
            return caret
        }
        flushBurst()
        // A typed paragraph break lands the caret on a fresh line with no left
        // neighbour to inherit from, so carry the typing style over as pending
        // (commitEdit -> placeCaret clears it, hence re-armed after).
        val leavingHeading = para != null && para.headingLevel > 0 && r.start.offset >= para.length
        val carry = if (text.endsWith("\n") && !leavingHeading) {
            effStyle ?: FlowEditor(flow).charStyleAt(r.start)
        } else {
            null
        }
        val (cmd, caret) = FlowEditor(flow).replaceRange(r, text, effStyle)
        commitEdit(cmd, caret)
        if (carry != null && carry != CharStyle.DEFAULT) pendingStyle = carry
        return caret
    }

    private fun dropSlash(para: Int, offset: Int): FlowPos {
        flushBurst()
        val caret = FlowPos(para, offset)
        val cmd = FlowEditor(surface.flow).deleteRange(FlowRange(caret, FlowPos(para, offset + 1))).first
        mirrorStale = true
        commitEdit(cmd, caret)
        return caret
    }

    private fun applyRule(rule: InputRules.Rule, at: FlowPos): FlowPos {
        flushBurst()
        val result = InputRules.apply(surface.flow, at, rule, highlight())
        mirrorStale = true
        commitEdit(result.command, result.caret)
        pendingStyle = result.pending
        return result.caret
    }

    fun replaceExternal(range: FlowRange, text: String, style: CharStyle? = null): FlowPos {
        flushBurst()
        val (cmd, caret) = FlowEditor(surface.flow).replaceRange(range.normalized(), text, style)
        commitEdit(cmd, caret)
        return caret
    }

    fun commitEdit(cmd: Command?, caretTo: FlowPos?) =
        try { commitEditContent(cmd, caretTo) } finally { onTransactionChanged?.invoke() }

    private fun commitEditContent(cmd: Command?, caretTo: FlowPos?) {
        val prefix = pendingPrefix?.also { pendingPrefix = null }
        val head = when {
            prefix == null -> cmd
            cmd == null -> prefix
            else -> CompositeCommand(listOf(prefix, cmd))
        }
        if (head == null) {
            caretTo?.let { placeCaret(it) }
            return
        }
        surface.changed(active)
        val extras = surface.grow()
        history.push(surface.record(if (extras.isEmpty()) head else CompositeCommand(listOf(head) + extras)))
        caretTo?.let { selection = FlowRange.caret(it) }
        onEdited()
        onFlushed()
        ensureCaretVisible()
        requestRender()
    }

    fun flushBurst() = try { flushPendingBurst() } finally { onTransactionChanged?.invoke() }

    fun flushPendingEdits() {
        flushBurst()
        if (pendingPrefix != null) commitEdit(null, null)
    }

    private fun flushPendingBurst() {
        handler.removeCallbacks(idleFlush)
        val para = burstPara ?: return
        val before = burstBefore
        burstPara = null
        burstBefore = null
        val extras = burstExtras.toList()
        burstExtras.clear()
        val edit = if (before != null && !before.matches(para)) {
            FlowEditParagraph(para, before, ParaSnapshot.of(para))
        } else {
            null
        }
        val cmds = listOfNotNull(edit) + extras
        when {
            cmds.isEmpty() -> return
            cmds.size == 1 -> history.push(surface.record(cmds[0]))
            else -> history.push(surface.record(CompositeCommand(cmds)))
        }
        onFlushed()
    }

    private fun autoAppendPages(): List<Command> {
        val need = frame()?.extraPagesNeeded ?: 0
        if (need <= 0) return emptyList()
        val doc = state.document
        val out = mutableListOf<Command>()
        repeat(need) {
            val (w, h) = doc.blankPageSize(doc.pages.lastOrNull() ?: return out)
            out += AddPageAuto(doc, Page(w, h), doc.pages.size).also { it.redo() }
        }
        state.relayout()
        onChanged(active)
        return out
    }

    fun ensureCaretVisible() {
        if (!active) return
        val f = surface.frame ?: return
        val (pi, rect) = f.caretRect(selection.end) ?: return
        val cr = surface.toContent(pi, rect) ?: return
        val topV = state.contentToViewport(Pt(0.0, cr.top)).y
        val bottomV = state.contentToViewport(Pt(0.0, cr.bottom)).y
        val margin = CARET_MARGIN * state.devicePxPerDp
        val top = state.insetTop + margin
        val bottom = state.viewportH - state.insetBottom - margin
        if (bottom <= top) return
        val dy = when {
            bottomV > bottom -> bottomV - bottom
            topV < top -> topV - top
            else -> 0.0
        }
        if (abs(dy) < 1.0) return
        state.scrollBy(0.0, dy)
        onViewChanged()
        requestRender()
    }

    fun caretViewportRect(): Rect? {
        val f = surface.frame ?: return null
        val (pi, rect) = f.caretRect(selection.end) ?: return null
        val cr = surface.toContent(pi, rect) ?: return null
        val tl = state.contentToViewport(Pt(cr.left, cr.top))
        return Rect(tl.x, tl.y, cr.w * state.zoom, cr.h * state.zoom)
    }

    fun drawOverlay(r: com.xnotes.core.pal.Renderer) {
        if (!active) return
        val f = surface.frame ?: return
        val accent = state.palette.accent
        if (!selection.collapsed) {
            for ((pi, rect) in f.selectionRects(selection)) {
                r.fillRect(surface.toContent(pi, rect) ?: continue, accent.withAlpha(70))
            }
            val norm = selection.normalized()
            handleCenter(norm.start, isStart = true)?.let { handles.draw(r, it, isStart = true, accent) }
            handleCenter(norm.end, isStart = false)?.let { handles.draw(r, it, isStart = false, accent) }
        } else {
            val (pi, cr) = f.caretRect(selection.end) ?: return
            var top = cr.top
            var height = cr.h
            // A pending style (size bumped before typing) previews on the caret itself,
            // as the line box the first character it styles is going to leave behind.
            pendingStyle?.let { pending ->
                f.placedLineFor(selection.end)?.second?.let { line ->
                    caretMetricsFor?.invoke(pending)?.let { m ->
                        val span = caretPreviewSpan(line.top, line.held, m)
                        top = span.first
                        height = span.second
                    }
                }
            }
            val w = (FlowFrame.CARET_WIDTH / state.zoom).coerceAtLeast(0.75)
            surface.toContent(pi, Rect(cr.left - w / 2.0, top, w, height))?.let { r.fillRect(it, accent) }
        }
    }

    private fun caretAnchorViewport(pos: FlowPos): Pt? {
        val f = surface.frame ?: return null
        val (pi, cr) = f.caretRect(pos) ?: return null
        val at = surface.toContent(pi, Rect(cr.left, (cr.top + cr.bottom) / 2.0, 0.0, 0.0)) ?: return null
        return state.contentToViewport(Pt(at.left, at.top))
    }

    private fun handleCenter(pos: FlowPos, isStart: Boolean): Pt? {
        val f = surface.frame ?: return null
        val (pi, cr) = f.caretRect(pos) ?: return null
        // Hang the handle below the caret's *display* rect, so it reads screen-down even
        // when the page is rotated.
        val crC = surface.toContent(pi, cr) ?: return null
        return handles.center(Pt(crC.left, crC.bottom), isStart)
    }

    fun grabsHandle(viewport: Pt): Boolean = active && !selection.collapsed && grabHandle(viewport) != null

    private fun grabHandle(viewport: Pt): TextHandles.Handle? {
        val norm = selection.normalized()
        return handles.grab(viewport, handleCenter(norm.start, isStart = true), handleCenter(norm.end, isStart = false))
    }

    private fun caretPosAt(content: Pt): FlowPos? {
        val (pi, local) = surface.localAt(content) ?: return null
        return when (val hit = surface.frame?.hitTest(pi, local) ?: return null) {
            is FlowHit.Caret -> hit.pos
            is FlowHit.Checkbox -> FlowPos(hit.paraIndex, 0)
            FlowHit.BeyondEnd -> surface.flow.endPos()
        }
    }

    companion object {
        const val DRAG_SLOP = 14.0
        const val DOUBLE_TAP_MS = 350L
        const val DOUBLE_TAP_SLOP = 32.0
        const val CARET_MARGIN = 24.0
        const val BURST_IDLE_MS = 2000L
        val LONG_PRESS_MS = android.view.ViewConfiguration.getLongPressTimeout().toLong()

        const val TABLE_RULE_SLOP_DP = 6.0
    }
}
