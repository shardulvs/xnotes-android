package com.xnotes.canvas

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import com.xnotes.R
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect
import com.xnotes.core.model.Page
import com.xnotes.core.model.Stroke
import com.xnotes.core.pal.BlendMode
import com.xnotes.platform.AndroidRenderer
import com.xnotes.platform.MathRendering
import kotlin.math.ceil
import kotlin.math.floor

class CanvasView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    var state: CanvasState? = null
        set(value) {
            field = value
            value?.let { st ->
                st.devicePxPerDp = resources.displayMetrics.density.toDouble()
                // Rasterize newly visible pages off the UI thread so scrolling never
                // stalls while a page is built; publish the surface back on the main
                // thread and ask for a repaint.
                st.runAsync = { work ->
                    val ex = cacheExecutor
                    if (ex != null && !ex.isShutdown) ex.execute(work) else work()
                }
                st.postToMain = { work -> mainHandler.post(work) }
                st.onCacheReady = { requestRender() }
            }
            invalidate()
        }

    private val mainHandler = Handler(Looper.getMainLooper())

    private var cacheExecutor: ExecutorService? = null

    var drawOverlay: ((renderer: AndroidRenderer, canvas: Canvas) -> Unit)? = null

    var input: ((MotionEvent) -> Boolean)? = null

    var onTwoFingerTap: (() -> Unit)? = null

    var onThreeFingerTap: (() -> Unit)? = null

    var onFourFingerTap: (() -> Unit)? = null

    var afterLayout: (() -> Unit)? = null

    var hover: ((MotionEvent) -> Boolean)? = null

    var genericMotion: ((MotionEvent) -> Unit)? = null

    var flowInput: FlowInput? = null

    var onKey: ((android.view.KeyEvent) -> Boolean)? = null

    override fun onCheckIsTextEditor(): Boolean = flowInput?.sessionActive == true

    override fun onCreateInputConnection(outAttrs: android.view.inputmethod.EditorInfo): android.view.inputmethod.InputConnection? {
        val input = flowInput
        if (input == null || !input.sessionActive) return null
        return input.createInputConnection(outAttrs)
    }

    override fun onKeyDown(keyCode: Int, event: android.view.KeyEvent): Boolean =
        onKey?.invoke(event) == true || super.onKeyDown(keyCode, event)

    val debugOverlay = DebugOverlay()
    fun toggleDebug() {
        debugOverlay.toggle()
        startDebugTick()
        requestRender()
    }

    var scrollbarEnabled = false

    var onScrollbarScrolled: (() -> Unit)? = null

    // Scrollbar drag state; the thumb is tracked as a fraction so fast drags don't drift.
    private var scrollbarDragging = false
    private var scrollbarFrac = 0.0
    private var scrollbarLastY = 0f
    private val scrollbarPaint = Paint()

    // The page outline sits on whole device pixels, so it needs no antialiasing.
    private val borderPaint = Paint()

    // Reused paints for the elastic "pull to add page" badge, so onDraw allocates nothing.
    private val overscrollStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val overscrollText = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val pullLabel = context.getString(R.string.pull_to_add_page)
    private val releaseLabel = context.getString(R.string.release_to_add_page)
    private val overscrollArc = RectF()

    private val debugTick = object : Runnable {
        override fun run() {
            if (!debugOverlay.enabled) return
            requestRender() // vsync-aligned repaint, like scroll/cache-ready; a plain invalidate() does
                            // not reliably repaint this Compose-hosted view while idle, which froze the HUD
            mainHandler.postDelayed(this, DEBUG_TICK_MS)
        }
    }

    private fun startDebugTick() {
        mainHandler.removeCallbacks(debugTick)
        if (debugOverlay.enabled) mainHandler.postDelayed(debugTick, DEBUG_TICK_MS)
    }

    private val fingerTaps = MultiFingerTap()

    init {
        isFocusableInTouchMode = true
        setWillNotDraw(false)
    }

    @Suppress("ClickableViewAccessibility")
    val crossPaneTouchGate = com.xnotes.pen.CrossPaneTouchGate()

    override fun onTouchEvent(event: MotionEvent): Boolean =
        crossPaneTouchGate.dispatch(event, ::deliverTouch)

    private fun deliverTouch(event: MotionEvent): Boolean {
        if (trackScrollbar(event)) return true
        if (trackFourFingerTap(event)) return true
        if (trackMultiFingerTap(event)) return true
        return input?.invoke(event) ?: super.onTouchEvent(event)
    }

    // Continuous mode: a vertical bar at the right edge mapping the scroll. Paginated mode: a
    // horizontal scrubber along the bottom whose thumb is the current row; dragging snaps per row.

    private fun scrollbarActive(st: CanvasState): Boolean = scrollbarEnabled &&
        if (st.verticalScroll) st.maxScrollY() > st.minScrollY() else st.rowRanges().size > 1

    private fun scrollbarThumb(st: CanvasState): Float {
        val minThumb = SCROLLBAR_MIN_THUMB_DP * resources.displayMetrics.density
        if (!st.verticalScroll) {
            val track = st.clearW.toFloat()
            val rows = st.rowRanges().size.coerceAtLeast(1)
            return (track / rows).coerceAtLeast(minThumb).coerceAtMost(track)
        }
        val track = st.clearH.toFloat()
        val share = (st.clearH / (st.contentH * st.zoom)).toFloat().coerceAtMost(1f)
        return (track * share).coerceAtLeast(minThumb).coerceAtMost(track)
    }

    private fun scrollbarFraction(st: CanvasState): Double =
        if (st.verticalScroll) {
            ((st.scrollY - st.minScrollY()) / (st.maxScrollY() - st.minScrollY())).coerceIn(0.0, 1.0)
        } else {
            val last = (st.rowRanges().size - 1).coerceAtLeast(1)
            st.currentRow.toDouble() / last
        }

    private fun trackScrollbar(e: MotionEvent): Boolean {
        val st = state ?: return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (!scrollbarActive(st)) return false
                val band = SCROLLBAR_TOUCH_DP * resources.displayMetrics.density
                val onBand = if (st.verticalScroll) e.x >= st.viewportW - st.insetRight - band else e.y >= st.viewportH - st.insetBottom - band
                if (!onBand) return false
                scrollbarDragging = true
                scrollbarLastY = if (st.verticalScroll) e.y else e.x
                scrollbarFrac = scrollbarFraction(st)
                requestRender()
                return true
            }
            MotionEvent.ACTION_MOVE -> if (scrollbarDragging) {
                val pos = if (st.verticalScroll) e.y else e.x
                val delta = pos - scrollbarLastY
                scrollbarLastY = pos
                val track = if (st.verticalScroll) st.clearH.toFloat() else st.clearW.toFloat()
                val travel = track - scrollbarThumb(st)
                if (delta != 0f && travel > 0f) {
                    scrollbarFrac = (scrollbarFrac + delta / travel).coerceIn(0.0, 1.0)
                    if (st.verticalScroll) {
                        st.scrollY = st.minScrollY() + scrollbarFrac * (st.maxScrollY() - st.minScrollY())
                        st.clampScroll()
                        onScrollbarScrolled?.invoke()
                    } else {
                        val rows = st.rowRanges()
                        val target = (scrollbarFrac * (rows.size - 1)).toInt().coerceIn(0, rows.lastIndex)
                        if (target != st.currentRow) {
                            st.goToPage(rows[target].first)
                            onScrollbarScrolled?.invoke()
                        }
                    }
                    requestRender()
                }
                return true
            }
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_POINTER_UP ->
                if (scrollbarDragging) return true // extra fingers never reach the canvas mid-drag
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (scrollbarDragging) {
                scrollbarDragging = false
                requestRender()
                return true
            }
        }
        return false
    }

    private fun drawScrollbar(canvas: Canvas, st: CanvasState) {
        if (!scrollbarActive(st)) return
        val d = resources.displayMetrics.density
        val barW = SCROLLBAR_WIDTH_DP * d
        val thumb = scrollbarThumb(st)
        val frac = scrollbarFraction(st).toFloat()
        scrollbarPaint.color = (if (scrollbarDragging) st.palette.accent else st.palette.textDim).toArgb()
        // Inside the clear area, so a floating toolbar never sits on it.
        val right = (st.viewportW - st.insetRight).toFloat()
        val bottom = (st.viewportH - st.insetBottom).toFloat()
        if (st.verticalScroll) {
            val top = st.insetTop.toFloat() + (st.clearH.toFloat() - thumb) * frac
            canvas.drawRect(right - barW, top, right, top + thumb, scrollbarPaint)
        } else {
            val left = st.insetLeft.toFloat() + (st.clearW.toFloat() - thumb) * frac
            canvas.drawRect(left, bottom - barW, left + thumb, bottom, scrollbarPaint)
        }
    }

    private val fourFingerTap = com.xnotes.pen.FourFingerTap(16f * resources.displayMetrics.density)

    private fun trackFourFingerTap(e: MotionEvent): Boolean {
        return when (fourFingerTap.track(e)) {
            com.xnotes.pen.FourFingerTap.Result.PASS -> false
            com.xnotes.pen.FourFingerTap.Result.CAPTURE -> { cancelInteraction(e); true }
            com.xnotes.pen.FourFingerTap.Result.CONSUME -> true
            com.xnotes.pen.FourFingerTap.Result.TRIGGER -> { onFourFingerTap?.invoke(); true }
        }
    }

    private fun cancelInteraction(e: MotionEvent) {
        val cancel = MotionEvent.obtain(e)
        cancel.action = MotionEvent.ACTION_CANCEL
        input?.invoke(cancel)
        cancel.recycle()
    }

    private fun trackMultiFingerTap(e: MotionEvent): Boolean {
        val cb = when (fingerTaps.tapEndedBy(e)) {
            2 -> onTwoFingerTap
            3 -> onThreeFingerTap
            else -> null
        } ?: return false
        cancelInteraction(e)
        cb()
        return true
    }

    override fun onHoverEvent(event: MotionEvent): Boolean =
        hover?.invoke(event) ?: super.onHoverEvent(event)

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        genericMotion?.invoke(event)
        return super.onGenericMotionEvent(event)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (cacheExecutor?.isShutdown != false) {
            cacheExecutor = Executors.newSingleThreadExecutor { r ->
                Thread(r, "xnotes-cache").apply { isDaemon = true }
            }
        }
        startDebugTick() // resume the HUD ticker if it was left enabled across a detach/reattach
    }

    var onInputLost: (() -> Unit)? = null

    override fun onDetachedFromWindow() {
        onInputLost?.invoke()
        cacheExecutor?.shutdown()
        mainHandler.removeCallbacks(debugTick)
        mainHandler.removeCallbacks(sharpDebounce)
        super.onDetachedFromWindow()
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        val st = state ?: return
        // Reused panes can reopen at exactly the same size: onSizeChanged will not run then.
        if (!st.didInitialFit && width > 0 && height > 0) {
            st.establishInitialView()
            afterLayout?.invoke()
            requestRender()
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val st = state ?: return
        st.viewportW = w
        st.viewportH = h
        st.relayout()
        st.followEdgeMove(oldw, oldh)
        if (!st.didInitialFit && w > 0 && h > 0) {
            st.establishInitialView()
        } else if (w != oldw && w > 0) {
            st.reflowFitWidthForResize() // sidebar opened/closed: re-fit to the new width
        }
        st.clampScroll()
        afterLayout?.invoke()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val st = state ?: return
        canvas.drawColor(st.palette.desk.toArgb())
        // Room made and its page's caches rebuilt to hold it: the page draws as any other again.
        st.roomView?.let { v -> if (!v.live && st.roomSettled(v.page)) st.roomView = null }
        val room = st.roomView

        val r = AndroidRenderer(canvas).apply { mathPace = MathRendering.Pace.LIVE }
        val origin = st.origin()
        r.save()
        r.translate(origin.x, origin.y)
        r.scale(st.zoom, st.zoom)

        val visible = st.visibleContentRect()
        // Paginated mode shows only the current row; neighbours never draw. Iterate the range
        // directly instead of scanning every page on every animation frame in a large document.
        val drawable = st.drawablePageRange()
        var visibleUserLayers = false

        for (i in drawable) {
            val pr = st.pageRects.getOrNull(i) ?: continue
            if (!pr.intersects(visible)) continue
            val page = st.document.pages[i]
            if (page.layers.entries.size > 1) visibleUserLayers = true
            if (room != null && room.page === page) {
                drawRoomPage(r, st, page, pr, room, visible)
                continue
            }

            drawPage(r, st, page, pr, visible)
        }
        r.restore()

        // Draw the adjacent spread throughout the gesture and settlement animation,
        // with clipping to the actual viewport and no stale sharp overlay.
        val neighbour = st.linkedNeighbourRow()?.let { it to st.linkedNeighbourOffset(it) }
        neighbour?.let { (neighbourRow, offset) ->
            // The neighbour is positioned relative to the current page and viewport;
            // clipping here avoids painting the offscreen part of the strip.
            canvas.save()
            canvas.clipRect(0f, 0f, st.viewportW.toFloat(), st.viewportH.toFloat())
            r.save()
                r.translate(origin.x + offset.x, origin.y + offset.y)
                r.scale(st.zoom, st.zoom)
                val neighbourOriginX = origin.x + offset.x
                val neighbourOriginY = origin.y + offset.y
                val neighbourVisible = Rect.fromPoints(
                    Pt(-neighbourOriginX / st.zoom, -neighbourOriginY / st.zoom),
                    Pt((st.viewportW - neighbourOriginX) / st.zoom, (st.viewportH - neighbourOriginY) / st.zoom),
                )
                for (i in st.rowRanges()[neighbourRow]) {
                    val pr = st.pageRects.getOrNull(i) ?: continue
                    if (!pr.intersects(neighbourVisible)) continue
                    drawPage(r, st, st.document.pages[i], pr, neighbourVisible)
                }
                r.restore()
                canvas.restore()
        }

        // Past the resolution cap, cover the (soft, capped) page caches with a razor-sharp,
        // full-resolution render of just the viewport. While panning we slide the previous sharp
        // render with the content (so short pans stay sharp) and let the soft cache show only in
        // the strip panning into view; once the view settles we re-render the sharp viewport for
        // the new area. A zoom change drops back to the soft caches until the settle re-render.
        // Room being drawn moves part of a page off what any sharp frame shows, so the soft caches serve until it settles.
        if (room == null && !visibleUserLayers && st.isPastResolutionCap() && !st.pageFlipAnimating && st.flipOffsetX == 0.0) {
            val blit = st.sharpViewportBlit()
            if (blit != null) {
                val dw = blit.base.width * blit.scale
                val dh = blit.base.height * blit.scale
                r.drawRaster(blit.base, Rect(blit.dx, blit.dy, dw, dh))
                // A lifted flow and the formulas are absent from the sharp ink layer
                // too: draw them live between the sharp base and sharp ink so the
                // stack order holds. Clipped to the blit's own rect: outside it the
                // page loop's live pass already painted them, and a second
                // (translucent) chip on top reads as a lighter band while the slid
                // sharp frame settles.
                if (st.flowLifted || st.paintMath != null || st.paintLiftedUnderText != null) {
                    r.withSave {
                        r.clipRect(Rect(blit.dx, blit.dy, dw, dh))
                        r.translate(origin.x, origin.y)
                        r.scale(st.zoom, st.zoom)
                        for (i in drawable) {
                            val pr = st.pageRects.getOrNull(i) ?: continue
                            if (!pr.intersects(visible)) continue
                            val page = st.document.pages[i]
                            r.withSave {
                                r.clipRect(pr)
                                r.translate(pr.left, pr.top)
                                paintUnderInk(r, st, page, st.displayRectToPage(page, visible.translate(-pr.left, -pr.top)))
                            }
                        }
                    }
                }
                r.drawRaster(blit.ink, Rect(blit.dx, blit.dy, dw, dh))
                mainHandler.removeCallbacks(sharpDebounce)
                // Off the exact rendered view (panned or zoomed): re-render for where we settle.
                val exact = blit.scale == 1.0 && blit.dx == 0.0 && blit.dy == 0.0
                if (!exact) mainHandler.postDelayed(sharpDebounce, SHARP_SETTLE_MS)
            } else {
                mainHandler.removeCallbacks(sharpDebounce)
                mainHandler.postDelayed(sharpDebounce, SHARP_SETTLE_MS)
            }
        } else if (!st.pageFlipAnimating && st.flipOffsetX == 0.0) {
            mainHandler.removeCallbacks(sharpDebounce)
            st.clearSharpViewport()
        }

        // Highlighters composite here, over the finished page (paper + background + ink), so
        // their MULTIPLY blend darkens against everything beneath instead of washing it out —
        // matching the live preview. They're few and drawn at screen resolution (so crisp at
        // any zoom); pen/calligraphy ink stays cached underneath.
        r.withSave {
            r.translate(origin.x, origin.y)
            r.scale(st.zoom, st.zoom)
            for (i in drawable) {
                val pr = st.pageRects.getOrNull(i) ?: continue
                if (!pr.intersects(visible)) continue
                val page = st.document.pages[i]
                // Page-space visible rect, so off-band highlighters on a tall page skip the composite.
                val visLocal = st.displayRectToPage(page, visible.translate(-pr.left, -pr.top))
                if (page.layers.entries.size > 1) continue
                if (room != null && room.live && room.page === page) {
                    drawRoomHighlighters(r, st, page, pr, room)
                    continue
                }
                r.withSave {
                    r.clipRect(pr)
                    r.translate(pr.left, pr.top)
                    st.applyPageTransform(r, page)
                    val items = page.visibleItems
                    val clipOut = r::clipOutPolygons
                    for (k in items.indices) st.drawHighlighter(r, page, items, k, visLocal, clipOut)
                }
            }
        }

        // Outlines go on last, over each page's soft edge and the sharp viewport alike.
        if (st.pageBorders) {
            borderPaint.color = st.palette.paperBorder.toArgb()
            for (i in drawable) {
                val pr = st.pageRects.getOrNull(i) ?: continue
                if (pr.intersects(visible)) drawPageBorder(canvas, pr, st.zoom, origin)
            }
            neighbour?.let { (row, offset) ->
                for (i in st.rowRanges()[row]) {
                    st.pageRects.getOrNull(i)?.let { drawPageBorder(canvas, it, st.zoom, origin + offset) }
                }
            }
        }

        drawOverlay?.invoke(r, canvas)

        // Elastic "pull past the end to add a page" affordance, on top of everything (viewport space).
        if (st.overscrollY > 1.0) {
            drawOverscrollIndicator(canvas, st)
        } else if (!st.readOnly && !st.verticalScroll && st.flipOffsetX > 1.0 && st.currentRow >= st.rowRanges().size - 1) {
            drawFlipAddPageIndicator(canvas, st)
        }

        drawScrollbar(canvas, st)

        st.prefetchAndPrune()

        // Debug HUD on top, reading the just-pruned cache state (viewport space).
        debugOverlay.sampleFrame(System.nanoTime())
        debugOverlay.draw(r, st)

        // A formula still being set shimmers in its place; keep the sweep moving until it lands.
        if (r.standIns > 0) postInvalidateDelayed(SHIMMER_FRAME_MS)
    }

    private fun drawPage(r: AndroidRenderer, st: CanvasState, page: Page, pr: Rect, visible: Rect) {
        st.fillPaper(r, page, pr)
        val seen = st.displayRectToPage(page, visible.translate(-pr.left, -pr.top))
        r.withSave {
            r.clipRect(pr)
            r.translate(pr.left, pr.top)
            st.applyPageTransform(r, page)
            st.drawBackground(r, page, seen)
        }
        // A live caret session lifts the flow out of the ink cache; paint it
        // immediate-mode here (under the ink, over the background) so every
        // keystroke shows without waiting for a cache rebuild. Formulas are
        // never cached, so one that finishes setting shows on the next frame.
        r.withSave {
            r.clipRect(pr)
            r.translate(pr.left, pr.top)
            paintUnderInk(r, st, page, seen)
        }
        r.withSave {
            r.clipRect(pr)
            r.translate(pr.left, pr.top)
            st.applyPageTransform(r, page)
            if (page.layers.entries.size > 1) st.drawUserLayers(r, page, seen, clipOut = r::clipOutPolygons)
            else st.drawInk(r, page, seen)
        }
    }

    private fun drawRoomPage(r: AndroidRenderer, st: CanvasState, page: Page, pr: Rect, v: RoomView, visible: Rect) {
        st.fillPaper(r, page, pr)
        val seen = st.displayRectToPage(page, visible.translate(-pr.left, -pr.top))
        // Asked for so a settled room's changed footprint schedules the rebuilds that end it.
        st.askFor(page, seen)
        val bg = st.roomBackground(page, v, seen)
        r.withSave {
            r.clipRect(pr)
            r.translate(pr.left, pr.top)
            st.applyPageTransform(r, page)
            when {
                bg == null -> st.drawBackground(r, page, seen)
                // A plain page's ruling is laid for the page, not carried by what is on it.
                page.pdfPage == null -> st.drawBands(r, bg)
                else -> v.drawCut(r, seen) { st.drawBands(r, bg) }
            }
            if (bg != null || !st.hasBackgroundBuilt(page)) st.paintRoomPaper?.invoke(v, r)
        }
        r.withSave {
            r.clipRect(pr)
            r.translate(pr.left, pr.top)
            paintUnderInk(r, st, page, seen, v.takeIf { page.layers.entries.size > 1 })
        }
        r.withSave {
            r.clipRect(pr)
            r.translate(pr.left, pr.top)
            st.applyPageTransform(r, page)
            if (page.layers.entries.size > 1) {
                st.drawUserLayers(r, page, seen, v, r::clipOutPolygons)
                return@withSave
            }
            // What stays put is out of the old ink layer, so it is drawn here until a layer that holds it lands.
            val ink = st.roomInk(page, v, seen)
            val old = ink != null || !st.hasInkBuilt(page)
            if (old) for (item in v.fills) st.paintItem(item, r, page)
            if (ink != null) v.drawCut(r, seen) { st.drawBands(r, ink) } else st.drawInk(r, page, seen)
            if (old) for (item in v.over) st.paintItem(item, r, page)
        }
    }

    private fun drawRoomHighlighters(r: AndroidRenderer, st: CanvasState, page: Page, pr: Rect, v: RoomView) {
        val far = 1e9
        r.withSave {
            r.clipRect(pr)
            r.translate(pr.left, pr.top)
            st.applyPageTransform(r, page)
            for (item in page.visibleItems) {
                if (item !is Stroke || !item.isHighlighterInk() || st.isLiftedItem(item)) continue
                val hc = st.highlighterCacheFor(item, page)
                val faint = if (st.fade?.fades(item) == true) com.xnotes.core.audio.InkFade.ALPHA else 1.0
                val alpha = item.renderColor.a / 255.0 * faint
                r.withSave {
                    r.clipRect(if (v.sideways) Rect.ltrb(-far, -far, v.split, far) else Rect.ltrb(-far, -far, far, v.split))
                    r.drawRasterBlended(hc.surface, hc.cover, alpha, item.blendMode)
                }
                r.withSave {
                    if (v.sideways) r.translate(v.shift, 0.0) else r.translate(0.0, v.shift)
                    r.clipRect(if (v.sideways) Rect.ltrb(v.resume, -far, far, far) else Rect.ltrb(-far, v.resume, far, far))
                    r.drawRasterBlended(hc.surface, hc.cover, alpha, item.blendMode)
                }
            }
        }
    }

    private fun paintUnderInk(r: AndroidRenderer, st: CanvasState, page: Page, region: Rect, room: RoomView? = null) {
        r.withSave {
            st.applyPageTransform(r, page)
            drawThroughRoom(r, room, region) { st.paintUnderText(page, r, it) }
            if (room?.live == true) for (item in room.fills) {
                if (st.isUnderText(page, item)) st.paintItem(item, r, page)
            }
        }
        st.paintLiftedUnderText?.invoke(page, r)
        r.withSave {
            st.applyPageTransform(r, page)
            drawThroughRoom(r, room, region) { seen ->
                if (page.layers.entries.size > 1) st.paintFlow?.invoke(page, st.inkRenderer(page, r), seen)
                else if (st.flowLifted) st.paintFlow?.invoke(page, r, seen)
                st.paintMath?.invoke(page, r, seen)
            }
        }
    }

    private val sharpDebounce = Runnable { state?.requestSharpViewport() }

    private fun drawPageBorder(canvas: Canvas, pr: Rect, zoom: Double, origin: Pt) {
        val l = ceil(pr.left * zoom + origin.x).toFloat() - 1f
        val t = ceil(pr.top * zoom + origin.y).toFloat() - 1f
        val r = floor(pr.right * zoom + origin.x).toFloat()
        val b = floor(pr.bottom * zoom + origin.y).toFloat()
        canvas.drawRect(l, t, r + 1f, t + 1f, borderPaint)
        canvas.drawRect(l, b, r + 1f, b + 1f, borderPaint)
        canvas.drawRect(l, t + 1f, l + 1f, b, borderPaint)
        canvas.drawRect(r, t + 1f, r + 1f, b, borderPaint)
    }

    private fun drawOverscrollIndicator(canvas: Canvas, st: CanvasState) {
        val over = st.overscrollY
        if (st.pageRects.isEmpty()) return
        val d = resources.displayMetrics.density
        val progress = (over / InteractionController.OVERSCROLL_TRIGGER).coerceIn(0.0, 1.0).toFloat()
        val radius = (16f * d) * (0.8f + 0.2f * progress)

        val last = st.pageRects.last()
        val anchor = st.contentToViewport(Pt(last.centerX, last.bottom))
        val cx = anchor.x.toFloat().coerceIn(0f, st.viewportW.toFloat())
        // Pin the badge just below the page's bottom edge so it rises into the gap, never over the page.
        val cy = anchor.y.toFloat() + 12f * d + radius
        drawAddPageBadge(canvas, st, cx, cy, radius, progress, over / (InteractionController.OVERSCROLL_TRIGGER * 0.4))
    }

    private fun drawFlipAddPageIndicator(canvas: Canvas, st: CanvasState) {
        val pull = st.flipOffsetX
        val rows = st.rowRanges()
        val lastPage = rows.lastOrNull()?.last ?: return
        val rect = st.pageRects.getOrNull(lastPage) ?: return
        val d = resources.displayMetrics.density
        val threshold = PaginatedFlipPolicy.addPageThreshold(st.viewportW, st.devicePxPerDp)
        val progress = (pull / threshold).coerceIn(0.0, 1.0).toFloat()
        val radius = (16f * d) * (0.8f + 0.2f * progress)

        val anchor = st.contentToViewport(Pt(rect.right, rect.centerY))
        val cx = anchor.x.toFloat() + 12f * d + radius
        val cy = anchor.y.toFloat().coerceIn(radius + 8f * d, st.viewportH.toFloat() - radius - 24f * d)
        drawAddPageBadge(canvas, st, cx, cy, radius, progress, pull / (threshold * 0.4))
    }

    private fun drawAddPageBadge(
        canvas: Canvas,
        st: CanvasState,
        cx: Float,
        cy: Float,
        radius: Float,
        progress: Float,
        rawAlpha: Double,
    ) {
        val d = resources.displayMetrics.density
        val alpha = rawAlpha.coerceIn(0.0, 1.0).toFloat()
        val ready = progress >= 1f
        val accent = st.palette.accent.toArgb()
        val dim = st.palette.textDim.toArgb()

        // Faint full track behind the progress.
        overscrollStroke.color = dim
        overscrollStroke.alpha = (45 * alpha).toInt()
        overscrollStroke.strokeWidth = 2.5f * d
        canvas.drawCircle(cx, cy, radius, overscrollStroke)

        // Accent progress ring (closes to a full circle once armed) with a "+", never filled solid.
        overscrollStroke.color = accent
        overscrollStroke.alpha = (255 * alpha).toInt()
        overscrollStroke.strokeWidth = 2.8f * d
        overscrollArc.set(cx - radius, cy - radius, cx + radius, cy + radius)
        canvas.drawArc(overscrollArc, -90f, 360f * progress, false, overscrollStroke)
        drawPlus(canvas, cx, cy, radius * 0.46f, accent, (255 * alpha).toInt(), 2.4f * d)

        overscrollText.color = if (ready) accent else dim
        overscrollText.alpha = (235 * alpha).toInt()
        overscrollText.textSize = 11f * d
        canvas.drawText(if (ready) releaseLabel else pullLabel, cx, cy + radius + 16f * d, overscrollText)
    }

    private fun drawPlus(canvas: Canvas, cx: Float, cy: Float, half: Float, color: Int, a: Int, w: Float) {
        overscrollStroke.color = color
        overscrollStroke.alpha = a
        overscrollStroke.strokeWidth = w
        canvas.drawLine(cx - half, cy, cx + half, cy, overscrollStroke)
        canvas.drawLine(cx, cy - half, cx, cy + half, overscrollStroke)
    }

    fun requestRender() = postInvalidateOnAnimation()

    fun publishThen(action: () -> Unit) {
        var done = false
        val once = Runnable {
            if (done) return@Runnable
            done = true
            action()
        }
        // A detached view has no live observer to register with, and the timer covers it.
        if (android.os.Build.VERSION.SDK_INT >= 29 && isAttachedToWindow) {
            runCatching { viewTreeObserver.registerFrameCommitCallback(once) }
        }
        mainHandler.postDelayed(once, FRAME_COMMIT_TIMEOUT_MS)
        requestRender()
    }

    fun setUnbufferedStylus(on: Boolean) {
        if (android.os.Build.VERSION.SDK_INT < 30) return
        requestUnbufferedDispatch(
            if (on) android.view.InputDevice.SOURCE_STYLUS else android.view.InputDevice.SOURCE_CLASS_NONE,
        )
    }

    companion object {
        private const val SHARP_SETTLE_MS = 90L

        private const val SHIMMER_FRAME_MS = 33L

        private const val DEBUG_TICK_MS = 250L

        private const val SCROLLBAR_WIDTH_DP = 8f

        private const val SCROLLBAR_TOUCH_DP = 16f

        private const val SCROLLBAR_MIN_THUMB_DP = 28f

        private const val FRAME_COMMIT_TIMEOUT_MS = 120L
    }
}
