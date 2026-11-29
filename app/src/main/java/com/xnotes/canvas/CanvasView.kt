package com.xnotes.canvas

import android.content.Context
import android.graphics.Bitmap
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
import com.xnotes.core.model.ImageItem
import com.xnotes.core.model.Page
import com.xnotes.core.model.Stroke
import com.xnotes.core.model.TapeItem
import com.xnotes.core.pal.BlendMode
import com.xnotes.platform.AndroidRenderer
import com.xnotes.platform.MathRendering
import kotlin.math.ceil
import kotlin.math.floor

/**
 * The on-screen canvas. Draws the document in immediate mode each frame
 * (spec 05 §6): window background, then visible pages (paper + hairline border +
 * cached background layer + cached ink). Selection overlay, the live stroke and
 * the eraser cursor are layered on top by later interaction code.
 */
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
                // Only a page the turn shows makes its pictures stale; null is the row in view.
                st.onCacheReady = { page ->
                    if (page == null || turnRows.any { r -> r.any { st.document.pages.getOrNull(it) === page } }) turnStale = true
                    requestRender()
                }
            }
            invalidate()
        }

    private val mainHandler = Handler(Looper.getMainLooper())

    // The page curl: both rows of a turn held as bitmaps of the viewport, drawn again when a cache lands.
    private val pageCurl = PageCurl()
    private var turnOld: Bitmap? = null
    private var turnNew: Bitmap? = null
    private var turnKey: Any? = null
    private var turnStale = false
    private var turnRows = emptyList<IntRange>()

    /** Single background thread that builds page caches; lives while the view is attached. */
    private var cacheExecutor: ExecutorService? = null

    /** Hook for overlay drawing (selection/live-stroke/eraser), set by the interaction layer. */
    var drawOverlay: ((renderer: AndroidRenderer, canvas: Canvas) -> Unit)? = null

    /** Pointer handler installed by the interaction layer. */
    var input: ((MotionEvent) -> Boolean)? = null

    /** Clean two-finger tap (finger-only, brief, near-stationary), for the configurable gesture. */
    var onTwoFingerTap: (() -> Unit)? = null

    /** Clean three-finger tap (finger-only, brief, near-stationary), for the configurable gesture. */
    var onThreeFingerTap: (() -> Unit)? = null

    /** Invoked after the viewport is (re)laid out and the initial fit applied. */
    var afterLayout: (() -> Unit)? = null

    /** True while a stroke is being drawn, so the GIF loop does not redraw under the pen. */
    var inking: (() -> Boolean)? = null

    /** Hover handler (stylus/mouse hover) for the eraser cursor. */
    var hover: ((MotionEvent) -> Boolean)? = null

    /** Stylus side-button presses (generic-motion stream), for pens that don't put it in the touch buttonState. */
    var genericMotion: ((MotionEvent) -> Unit)? = null

    /** The inline flow text input surface (IME mirror), installed by the Editor. */
    var flowInput: FlowInput? = null

    /** Hardware keys arriving while this view holds focus (flow text sessions), fed to the Editor. */
    var onKey: ((android.view.KeyEvent) -> Boolean)? = null

    override fun onCheckIsTextEditor(): Boolean = flowInput?.sessionActive == true

    override fun onCreateInputConnection(outAttrs: android.view.inputmethod.EditorInfo): android.view.inputmethod.InputConnection? {
        val input = flowInput
        if (input == null || !input.sessionActive) return null
        return input.createInputConnection(outAttrs)
    }

    override fun onKeyDown(keyCode: Int, event: android.view.KeyEvent): Boolean =
        onKey?.invoke(event) == true || super.onKeyDown(keyCode, event)

    /** Transparent debug HUD (frame rate / cache / heap), toggled by a four-finger tap. */
    val debugOverlay = DebugOverlay()

    /** Whether the canvas scrollbar is shown (the View menu's per-note toggle). */
    var scrollbarEnabled = false

    /** Invoked after a scrollbar drag moved the view, so the host can refresh (page indicator). */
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

    /**
     * Low-rate repaint while the HUD is visible. The canvas only repaints on interaction,
     * so without this the frame-rate line would freeze at its last value when idle instead
     * of falling to 0. Runs only while [DebugOverlay.enabled]; costs nothing otherwise.
     */
    private val debugTick = object : Runnable {
        override fun run() {
            if (!debugOverlay.enabled) return
            requestRender() // vsync-aligned repaint, like scroll/cache-ready; a plain invalidate() does
                            // not reliably repaint this Compose-hosted view while idle, which froze the HUD
            mainHandler.postDelayed(this, DEBUG_TICK_MS)
        }
    }

    /** (Re)start the HUD's idle repaint loop when it's showing; safe to call repeatedly. */
    private fun startDebugTick() {
        mainHandler.removeCallbacks(debugTick)
        if (debugOverlay.enabled) mainHandler.postDelayed(debugTick, DEBUG_TICK_MS)
    }

    // --- four-finger-tap recognition (toggles the debug HUD) ---
    private var gestureDownMs = 0L
    private var gestureMaxPointers = 0
    private var fourFingerActive = false
    private var fourCx = 0f
    private var fourCy = 0f
    private var fourMoved = false

    // --- two/three-finger-tap recognition (configurable gesture actions) ---
    private val fingerTaps = MultiFingerTap()

    init {
        isFocusableInTouchMode = true
        setWillNotDraw(false)
    }

    @Suppress("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (trackScrollbar(event)) return true
        if (trackFourFingerTap(event)) return true
        if (trackMultiFingerTap(event)) return true
        return input?.invoke(event) ?: super.onTouchEvent(event)
    }

    // --- canvas scrollbar (View menu toggle; drawn in [onDraw], dragged like the sidebar's) ---
    // Continuous mode: a vertical bar at the right edge mapping the scroll. Paginated mode: a
    // horizontal scrubber along the bottom whose thumb is the current row; dragging snaps per row.

    /** True when the scrollbar has anything to scroll for the current view. */
    private fun scrollbarActive(st: CanvasState): Boolean = scrollbarEnabled &&
        if (st.verticalScroll) st.maxScrollY() > st.minScrollY() else st.rowRanges().size > 1

    /** Thumb length (viewport px): the viewport's share of the content, floored for grabbability. */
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

    /** The thumb's 0..1 position for the current view. */
    private fun scrollbarFraction(st: CanvasState): Double =
        if (st.verticalScroll) {
            ((st.scrollY - st.minScrollY()) / (st.maxScrollY() - st.minScrollY())).coerceIn(0.0, 1.0)
        } else {
            val last = (st.rowRanges().size - 1).coerceAtLeast(1)
            st.currentRow.toDouble() / last
        }

    /**
     * Capture and drive a drag that starts on the scrollbar's band (right edge, or the bottom
     * edge in paginated mode). Deltas accumulate into a locally tracked fraction (seeded from
     * the current position) and map back onto the scroll — or snap per row in paginated mode —
     * exactly like the side panel's scrollbar; once a drag is live every event is consumed
     * until the finger lifts so no ink is drawn under the bar.
     */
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

    /** Draw the scrollbar thumb (square, dim; accent while dragged). */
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

    /**
     * Watch the touch stream for a clean four-finger tap. Once a 4th finger lands we
     * cancel whatever gesture the interaction layer began (e.g. a pinch) and swallow the
     * rest of the gesture; on a quick, near-stationary release with exactly four fingers
     * we toggle [debugOverlay]. Returns true when the event was consumed here (so the
     * caller must not forward it to the interaction layer).
     */
    private fun trackFourFingerTap(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                gestureDownMs = e.eventTime
                gestureMaxPointers = 1
                fourFingerActive = false
                fourMoved = false
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                gestureMaxPointers = maxOf(gestureMaxPointers, e.pointerCount)
                if (!fourFingerActive && e.pointerCount >= 4) {
                    fourFingerActive = true
                    val (cx, cy) = centroid(e)
                    fourCx = cx; fourCy = cy
                    cancelInteraction(e) // abort the pinch the controller already started
                }
                if (fourFingerActive) return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (fourFingerActive) {
                    val (cx, cy) = centroid(e)
                    if (kotlin.math.hypot((cx - fourCx).toDouble(), (cy - fourCy).toDouble()) > TAP_SLOP) {
                        fourMoved = true
                    }
                    return true
                }
            }
            MotionEvent.ACTION_POINTER_UP -> {
                if (fourFingerActive) return true // wait for the last finger to lift
            }
            MotionEvent.ACTION_UP -> {
                if (fourFingerActive) {
                    fourFingerActive = false
                    val quick = e.eventTime - gestureDownMs <= TAP_TIMEOUT_MS
                    if (quick && !fourMoved && gestureMaxPointers == 4) {
                        debugOverlay.toggle()
                        startDebugTick()
                        requestRender()
                    }
                    return true
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                if (fourFingerActive) {
                    fourFingerActive = false
                    return true
                }
            }
        }
        return false
    }

    private fun centroid(e: MotionEvent): Pair<Float, Float> {
        var sx = 0f; var sy = 0f
        for (i in 0 until e.pointerCount) { sx += e.getX(i); sy += e.getY(i) }
        return sx / e.pointerCount to sy / e.pointerCount
    }

    /** Forward a synthetic CANCEL so the interaction layer abandons its in-flight gesture. */
    private fun cancelInteraction(e: MotionEvent) {
        val cancel = MotionEvent.obtain(e)
        cancel.action = MotionEvent.ACTION_CANCEL
        input?.invoke(cancel)
        cancel.recycle()
    }

    /** Fire the configured two/three-finger tap, cancelling the pinch it began; true when consumed. */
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

    override fun onDetachedFromWindow() {
        cacheExecutor?.shutdown()
        mainHandler.removeCallbacks(debugTick)
        mainHandler.removeCallbacks(sharpDebounce)
        super.onDetachedFromWindow()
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
        canvas.drawColor(st.palette.bg.toArgb())
        // Room made and its page's caches rebuilt to hold it: the page draws as any other again.
        st.roomView?.let { v -> if (!v.live && st.roomSettled(v.page)) st.roomView = null }
        val room = st.roomView
        if (drawTurn(canvas, st)) {
            drawScrollbar(canvas, st)
            st.prefetchAndPrune()
            return
        }

        val r = AndroidRenderer(canvas).apply { mathPace = MathRendering.Pace.LIVE }
        val origin = st.origin()
        r.save()
        r.translate(origin.x, origin.y)
        r.scale(st.zoom, st.zoom)

        val visible = st.visibleContentRect()
        // Paginated mode shows only the current row; neighbours never draw. Iterate the range
        // directly instead of scanning every page on every animation frame in a large document.
        val drawable = st.drawablePageRange()

        for (i in drawable) {
            val pr = st.pageRects.getOrNull(i) ?: continue
            if (!pr.intersects(visible)) continue
            val page = st.document.pages[i]
            if (room != null && room.page === page) {
                drawRoomPage(r, st, page, pr, room, visible)
                continue
            }

            drawPage(r, st, page, pr, visible)
        }
        r.restore()

        // Draw the adjacent spread throughout the gesture and settlement animation,
        // with clipping to the actual viewport and no stale sharp overlay.
        val neighbour = st.linkedNeighbourRow()?.let { slideNeighbour(st, it, origin) }
        neighbour?.let { (neighbourRow, neighbourOrigin, nz) ->
            // The neighbour is positioned relative to the current page and viewport;
            // clipping here avoids painting the offscreen part of the strip.
            canvas.save()
            canvas.clipRect(0f, 0f, st.viewportW.toFloat(), st.viewportH.toFloat())
            r.save()
                r.translate(neighbourOrigin.x, neighbourOrigin.y)
                r.scale(nz, nz)
                val neighbourOriginX = neighbourOrigin.x
                val neighbourOriginY = neighbourOrigin.y
                val neighbourVisible = Rect.fromPoints(
                    Pt(-neighbourOriginX / nz, -neighbourOriginY / nz),
                    Pt((st.viewportW - neighbourOriginX) / nz, (st.viewportH - neighbourOriginY) / nz),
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
        if (room == null && st.isPastResolutionCap() && !st.pageFlipAnimating && st.flipOffsetX == 0.0) {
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
        drawHighlighters(r, st, drawable, origin, visible, room)

        // Animated GIFs play over the page, their first frame held in its caches.
        var playing = false
        r.withSave {
            r.translate(origin.x, origin.y)
            r.scale(st.zoom, st.zoom)
            for (i in drawable) {
                val pr = st.pageRects.getOrNull(i) ?: continue
                if (!pr.intersects(visible)) continue
                val page = st.document.pages[i]
                if (room != null && room.page === page) continue
                val visLocal = st.displayRectToPage(page, visible.translate(-pr.left, -pr.top))
                r.withSave {
                    r.clipRect(pr)
                    r.translate(pr.left, pr.top)
                    st.applyPageTransform(r, page)
                    for (item in page.items) {
                        if (item !is ImageItem || st.isLiftedItem(item) || !item.bounds().intersects(visLocal)) continue
                        val movie = AnimatedGifs.movieOf(item.image) ?: continue
                        AnimatedGifs.drawFrame(canvas, item, movie)
                        playing = true
                    }
                }
            }
        }
        if (playing && inking?.invoke() != true) postInvalidateDelayed(AnimatedGifs.FRAME_MS)

        // Outlines go on last, over each page's soft edge and the sharp viewport alike.
        if (st.pageBorders) {
            borderPaint.color = st.palette.paperBorder.toArgb()
            for (i in drawable) {
                val pr = st.pageRects.getOrNull(i) ?: continue
                if (pr.intersects(visible)) drawPageBorder(canvas, pr, st.zoom, origin)
            }
            neighbour?.let { (row, neighbourOrigin, nz) ->
                for (i in st.rowRanges()[row]) {
                    st.pageRects.getOrNull(i)?.let { drawPageBorder(canvas, it, nz, neighbourOrigin) }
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

    /** Where the sliding neighbour [row] draws, and at what zoom: at its landing zoom, so the slide ends where it lands. */
    private fun slideNeighbour(st: CanvasState, row: Int, origin: Pt): Triple<Int, Pt, Double> {
        val z = st.flipLandingZoom(row)
        if (z == st.zoom) return Triple(row, origin + st.linkedNeighbourOffset(row), st.zoom)
        val landing = st.flipLandingScroll(row)
        val left = st.linkedPageTravel(row) - kotlin.math.abs(st.flipOffsetX)
        val dir = if (row > st.currentRow) 1.0 else -1.0
        return Triple(row, Pt(-landing.x + dir * left, -landing.y), z)
    }

    /** Draw a paginated turn as a page curl when one is under way; false leaves the frame to the usual drawing. */
    private fun drawTurn(canvas: Canvas, st: CanvasState): Boolean {
        val target = if (st.pageCurl && !st.verticalScroll) st.linkedNeighbourRow() else null
        if (target == null) {
            if (turnKey != null) {
                turnOld = null
                turnNew = null
                turnKey = null
                pageCurl.release()
            }
            return false
        }
        val rows = st.rowRanges()
        val current = rows[st.currentRow.coerceIn(0, rows.lastIndex)]
        val o = st.origin()
        val rest = Pt(o.x + st.flipOffsetX, o.y)
        val landing = st.flipLandingScroll(target).let { Pt(-it.x, -it.y) }
        val landingZoom = st.flipLandingZoom(target)
        val key = listOf(current, target, rest, landing, st.zoom, landingZoom, st.viewportW, st.viewportH)
        if (key != turnKey || turnStale || turnOld == null || turnNew == null) {
            turnStale = false
            turnOld = snapshotRow(st, current, rest, st.zoom, turnOld)
            turnNew = snapshotRow(st, rows[target], landing, landingZoom, turnNew)
            turnKey = key
            turnRows = listOf(current, rows[target])
        }
        val oldPages = screenRects(st, current, rest, st.zoom)
        val sheet = oldPages.fold(null as RectF?) { acc, r -> acc?.apply { union(r) } ?: RectF(r) } ?: return false
        val grabY = st.flipGrabY
        val grab = if (grabY.isNaN()) 0.62f else ((grabY - sheet.top) / sheet.height()).toFloat()
        val lift = if (grabY.isNaN() || st.flipFingerY.isNaN()) 0f else ((st.flipFingerY - grabY) / sheet.height()).toFloat()
        val progress = (kotlin.math.abs(st.flipOffsetX) / st.linkedPageTravel(target).coerceAtLeast(1.0)).toFloat()
        pageCurl.draw(
            canvas,
            PageCurl.View(turnOld!!, oldPages),
            PageCurl.View(turnNew!!, screenRects(st, rows[target], landing, landingZoom)),
            forward = target > st.currentRow,
            progress = progress,
            grab = grab,
            lift = lift,
            paper = st.paperColor(st.document.pages[current.first]).toArgb(),
        )
        return true
    }

    /** Where [row]'s pages show on screen with the content at [origin], cut to the viewport. */
    private fun screenRects(st: CanvasState, row: IntRange, origin: Pt, z: Double): List<RectF> = row.mapNotNull { i ->
        val pr = st.pageRects.getOrNull(i) ?: return@mapNotNull null
        val r = RectF(
            (pr.left * z + origin.x).toFloat(), (pr.top * z + origin.y).toFloat(),
            (pr.right * z + origin.x).toFloat(), (pr.bottom * z + origin.y).toFloat(),
        )
        r.takeIf { it.intersect(0f, 0f, st.viewportW.toFloat(), st.viewportH.toFloat()) }
    }

    /** [row] drawn as the screen would show it with the content at [origin], into [reuse] when it fits. */
    private fun snapshotRow(st: CanvasState, row: IntRange, origin: Pt, z: Double, reuse: Bitmap?): Bitmap {
        val w = st.viewportW.coerceAtLeast(1)
        val h = st.viewportH.coerceAtLeast(1)
        val bmp = reuse?.takeIf { it.width == w && it.height == h } ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        // Erased, not drawn over: that moves its generation on, so PageCurl's crops of the old picture are dropped.
        bmp.eraseColor(st.palette.bg.toArgb())
        val c = Canvas(bmp)
        val r = AndroidRenderer(c).apply { mathPace = MathRendering.Pace.LIVE }
        val visible = Rect.fromPoints(
            Pt(-origin.x / z, -origin.y / z),
            Pt((w - origin.x) / z, (h - origin.y) / z),
        )
        r.save()
        r.translate(origin.x, origin.y)
        r.scale(z, z)
        for (i in row) {
            val pr = st.pageRects.getOrNull(i) ?: continue
            if (pr.intersects(visible)) drawPage(r, st, st.document.pages[i], pr, visible)
        }
        r.restore()
        drawHighlighters(r, st, row, origin, visible, null, z)
        if (st.pageBorders) {
            borderPaint.color = st.palette.paperBorder.toArgb()
            for (i in row) st.pageRects.getOrNull(i)?.let { drawPageBorder(c, it, z, origin) }
        }
        return bmp
    }

    /** The highlighters of [pages], composited over the finished pages so their blend darkens what is under them. */
    private fun drawHighlighters(r: AndroidRenderer, st: CanvasState, pages: IntRange, origin: Pt, visible: Rect, room: RoomView?, z: Double = st.zoom) {
        r.withSave {
            r.translate(origin.x, origin.y)
            r.scale(z, z)
            for (i in pages) {
                val pr = st.pageRects.getOrNull(i) ?: continue
                if (!pr.intersects(visible)) continue
                val page = st.document.pages[i]
                // Page-space visible rect, so off-band highlighters on a tall page skip the composite.
                val visLocal = st.displayRectToPage(page, visible.translate(-pr.left, -pr.top))
                if (room != null && room.live && room.page === page) {
                    drawRoomHighlighters(r, st, page, pr, room)
                    continue
                }
                r.withSave {
                    r.clipRect(pr)
                    r.translate(pr.left, pr.top)
                    st.applyPageTransform(r, page)
                    for ((k, item) in page.items.withIndex()) {
                        if (item is Stroke && item.isHighlighterInk() && !st.isLiftedItem(item) &&
                            item.bounds().intersects(visLocal)
                        ) {
                            // Blit the pre-rendered opaque ribbon at the ink's alpha and blend,
                            // instead of re-tessellating the ribbon every frame.
                            val hc = st.highlighterCacheFor(item, page)
                            val faint = if (st.fade?.fades(item) == true) com.xnotes.core.audio.InkFade.ALPHA else 1.0
                            // Composited over the finished page, so tape laid over it has to be cut out by hand.
                            val covers = coveringTapes(st, page.items, k, item.bounds())
                            r.withSave {
                                if (covers != null) r.clipOutPolygons(covers)
                                r.drawRasterBlended(hc.surface, hc.cover, item.renderColor.a / 255.0 * faint, item.blendMode)
                            }
                        }
                    }
                }
            }
        }
    }

    /**
     * One page as its caches hold it: paper, the background bands, what goes live under the ink, then
     * the ink bands. Bands missing where the page shows in [visible] (content space) are asked for.
     */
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
            st.drawInk(r, page, seen)
        }
    }

    /**
     * The page room is being drawn through ([CanvasState.roomView]): its old layers cut at the room,
     * the near part where it was and the far part moved on, with paper ruled where room opens. What
     * the cut cannot split is drawn live where it stays. A layer rebuilt since is drawn as it is.
     */
    private fun drawRoomPage(r: AndroidRenderer, st: CanvasState, page: Page, pr: Rect, v: RoomView, visible: Rect) {
        st.fillPaper(r, page, pr)
        val seen = st.displayRectToPage(page, visible.translate(-pr.left, -pr.top))
        // Asked for so a settled room's changed footprint schedules the rebuilds that end it.
        st.askFor(page, seen)
        val bg = st.roomBackground(page, v, seen)
        val ink = st.roomInk(page, v, seen)
        r.withSave {
            r.clipRect(pr)
            r.translate(pr.left, pr.top)
            st.applyPageTransform(r, page)
            when {
                bg == null -> st.drawBackground(r, page, seen)
                // A plain page's ruling is laid for the page, not carried by what is on it.
                page.pdfPage == null -> st.drawBands(r, bg)
                else -> drawCut(r, v) { st.drawBands(r, bg) }
            }
            if (bg != null || !st.hasBackgroundBuilt(page)) st.paintRoomPaper?.invoke(v, r)
        }
        r.withSave {
            r.clipRect(pr)
            r.translate(pr.left, pr.top)
            paintUnderInk(r, st, page, seen)
        }
        r.withSave {
            r.clipRect(pr)
            r.translate(pr.left, pr.top)
            st.applyPageTransform(r, page)
            // What stays put is out of the old ink layer, so it is drawn here until a layer that holds it lands.
            val old = ink != null || !st.hasInkBuilt(page)
            if (old) for (item in v.fills) st.paintItem(item, r)
            if (ink != null) drawCut(r, v) { st.drawBands(r, ink) } else st.drawInk(r, page, seen)
            if (old) for (item in v.over) st.paintItem(item, r)
        }
    }

    /** A page layer built before [v]'s room, drawn cut at it: what lay before the room in place, what lay past it moved on. */
    private fun drawCut(r: AndroidRenderer, v: RoomView, draw: () -> Unit) {
        val far = 1e9
        r.withSave {
            r.clipRect(if (v.sideways) Rect.ltrb(-far, -far, v.split, far) else Rect.ltrb(-far, -far, far, v.split))
            draw()
        }
        r.withSave {
            if (v.sideways) r.translate(v.shift, 0.0) else r.translate(0.0, v.shift)
            r.clipRect(if (v.sideways) Rect.ltrb(v.resume, -far, far, far) else Rect.ltrb(-far, v.resume, far, far))
            draw()
        }
    }

    /** The room page's highlights while the pen drags: each cut at the room like the layers under it. */
    private fun drawRoomHighlighters(r: AndroidRenderer, st: CanvasState, page: Page, pr: Rect, v: RoomView) {
        val far = 1e9
        r.withSave {
            r.clipRect(pr)
            r.translate(pr.left, pr.top)
            st.applyPageTransform(r, page)
            for (item in page.items) {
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

    /**
     * The bodies of the covered tapes laid after item [index] of [items] over [bounds], or null for
     * none. A lifted tape is drawn over everything with the selection, so it needs no cut.
     */
    private fun coveringTapes(st: CanvasState, items: List<com.xnotes.core.model.CanvasItem>, index: Int, bounds: Rect): List<List<Pt>>? {
        var out: ArrayList<List<Pt>>? = null
        for (k in index + 1 until items.size) {
            val t = items[k] as? TapeItem ?: continue
            if (t.peeled || st.isLiftedItem(t) || !t.bounds().intersects(bounds)) continue
            (out ?: ArrayList<List<Pt>>().also { out = it }).addAll(t.shape.body)
        }
        return out
    }

    /**
     * What goes live between a page's background and its ink cache: the fills under its typed text
     * that the cache leaves out, a lifted flow, and the formulas. [r] stands at the page's display origin.
     */
    private fun paintUnderInk(r: AndroidRenderer, st: CanvasState, page: Page, region: Rect) {
        r.withSave {
            st.applyPageTransform(r, page)
            st.paintUnderText(page, r, region)
        }
        st.paintLiftedUnderText?.invoke(page, r)
        r.withSave {
            st.applyPageTransform(r, page)
            if (st.flowLifted) st.paintFlow?.invoke(page, r, region)
            st.paintMath?.invoke(page, r, region)
        }
    }

    /** Fires once the view has been still for [SHARP_SETTLE_MS], rendering the sharp viewport. */
    private val sharpDebounce = Runnable { state?.requestSharpViewport() }

    /** Outline [pr] in the device pixel row or column each edge falls in, so zooming never smears or splits it. */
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

    /**
     * Draw the elastic add-page badge in the gap the pull opens below the last page: an accent
     * progress ring with a "+" that closes to a full circle once the pull is far enough to release.
     * Everything fades in with the stretch so a small accidental tug shows almost nothing.
     */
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

    /**
     * The same badge for the paginated strip, in the gap the edge-pull opens past the last page.
     * Only the last row shows it — an earlier row's pull flips to the next page instead.
     */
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

    /** The shared add-page badge: progress ring, "+", and the pull/release caption under it. */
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

    /** A centred "+" glyph (two rounded strokes) for the overscroll badge. */
    private fun drawPlus(canvas: Canvas, cx: Float, cy: Float, half: Float, color: Int, a: Int, w: Float) {
        overscrollStroke.color = color
        overscrollStroke.alpha = a
        overscrollStroke.strokeWidth = w
        canvas.drawLine(cx - half, cy, cx + half, cy, overscrollStroke)
        canvas.drawLine(cx, cy - half, cx, cy + half, overscrollStroke)
    }

    /** Request a vsync-aligned repaint (rides the display refresh while drawing). */
    fun requestRender() = postInvalidateOnAnimation()

    /**
     * Repaint, and run [action] once that frame has been handed to the compositor.
     *
     * The front buffer's handover needs it: the pad may only come down after the canvas has
     * actually put the committed stroke on screen, and a plain [requestRender] says nothing about
     * when that happened. A timer backs the callback up rather than replacing it, because a
     * handover that never finishes leaves the pad holding the last stroke forever.
     */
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

    /**
     * Take the pen's samples as the driver produces them rather than batched to the frame the view
     * tree is about to draw.
     *
     * Only while the front buffer has the stroke. There the canvas is not drawing the ink at all,
     * so a batch is pure delay; on the ordinary path it is doing a job, since one frame's samples
     * collapse into one repaint and a stroke re-filled per sample gets slower as it grows.
     */
    fun setUnbufferedStylus(on: Boolean) {
        if (android.os.Build.VERSION.SDK_INT < 30) return
        requestUnbufferedDispatch(
            if (on) android.view.InputDevice.SOURCE_STYLUS else android.view.InputDevice.SOURCE_CLASS_NONE,
        )
    }

    companion object {
        /** Max gesture duration (ms) still counted as a tap. */
        private const val TAP_TIMEOUT_MS = 500L

        /** Max centroid drift (viewport px) the four fingers may wander and still tap. */
        private const val TAP_SLOP = 40.0

        /** How long the view must be still before the sharp viewport is rendered (ms). */
        private const val SHARP_SETTLE_MS = 90L

        /** Repaint interval (ms) while a formula's stand-in shimmers. */
        private const val SHIMMER_FRAME_MS = 33L

        /** Idle repaint interval (ms) while the debug HUD is visible, so its FPS falls to 0. */
        private const val DEBUG_TICK_MS = 250L

        /** Drawn scrollbar thumb width (dp), matching the side panel's. */
        private const val SCROLLBAR_WIDTH_DP = 8f

        /** Touch band width (dp) that grabs the scrollbar — wider than the drawn bar for fingers. */
        private const val SCROLLBAR_TOUCH_DP = 16f

        /** Minimum thumb length (dp), matching the side panel's. */
        private const val SCROLLBAR_MIN_THUMB_DP = 28f

        /** How long [publishThen] waits for a frame before running the action anyway (ms). */
        private const val FRAME_COMMIT_TIMEOUT_MS = 120L
    }
}
