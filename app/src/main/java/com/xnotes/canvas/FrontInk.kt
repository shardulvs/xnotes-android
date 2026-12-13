package com.xnotes.canvas

import android.graphics.Bitmap
import android.graphics.Rect as AndroidRect
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.Window
import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect
import com.xnotes.core.infinite.InkPass
import com.xnotes.core.infinite.ItemMesher
import com.xnotes.core.infinite.MeshPart
import com.xnotes.core.infinite.PixelRect
import com.xnotes.core.model.CanvasItem
import com.xnotes.core.model.Page
import com.xnotes.core.model.Stroke
import com.xnotes.gl.GlWetPad
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot

class FrontInk(
    private val state: CanvasState,
    private val view: CanvasView,
    val pad: GlWetPad,
) {

    private val handler = Handler(Looper.getMainLooper())

    private var owner: Stroke? = null

    private var meshed = 0
    private var arc = 0.0

    private var runPoints = WET_RUN_POINTS

    private var tailPart: MeshPart? = null

    private var handoverTail: MeshPart? = null

    private var decided = false

    var live = false
        private set

    private class Held(val item: CanvasItem, val page: Page?)

    @Volatile
    private var holds: List<Held> = emptyList()

    fun holding(item: CanvasItem): Boolean {
        val list = holds
        for (i in list.indices) if (list[i].item === item) return true
        return false
    }

    private var handoffGen = 0

    private var awaitingPublish = false

    val hud: String?
        get() {
            if (!pad.ready) return null
            val waiting = holds.size
            return if (waiting == 0) pad.hud else "${pad.hud} h$waiting"
        }

    fun wet(stroke: Stroke?, pageIndex: Int?) {
        if (stroke == null || pageIndex == null) return abandon()
        if (state.document.pages.getOrNull(pageIndex)?.layers?.entries?.size != 1) return abandon()
        val ribbon = stroke.wetRibbon
        // Ink whose runs cannot simply be laid over each other keeps the ordinary path, which
        // composites the whole stroke every frame and is what the wet cache is for.
        if (ribbon == null || !stroke.wetCacheable) return abandon()
        if (owner !== stroke) {
            abandon()
            owner = stroke
        }
        if (!decided) decide(stroke, pageIndex)
        if (!live) return

        val settled = ribbon.settledCount
        if (settled - meshed >= runPoints) {
            val from = (meshed - 1).coerceAtLeast(0)
            ItemMesher.meshRun(stroke, ribbon, from, settled - from, arc)?.let { pad.appendRun(listOf(it)) }
            for (k in from + 1 until settled) {
                arc += hypot(ribbon.cx(k) - ribbon.cx(k - 1), ribbon.cy(k) - ribbon.cy(k - 1))
            }
            meshed = settled
        }
        val tailFrom = (meshed - 1).coerceAtLeast(0)
        val tail = ItemMesher.meshRun(stroke, ribbon, tailFrom, ribbon.pointCount - tailFrom, arc)
        tailPart = tail
        pad.setTail(if (tail == null) emptyList() else listOf(tail))
    }

    fun surfaceLost() {
        abandon()
        settle()
    }

    fun finishHeldInk() {
        if (holds.isNotEmpty() && !live) finish()
    }

    fun layersChanged() {
        abandon()
        settle()
        val gen = handoffGen
        view.publishThen { if (gen == handoffGen) pad.release() }
    }

    fun abandon() {
        owner = null
        meshed = 0
        arc = 0.0
        decided = false
        runPoints = WET_RUN_POINTS
        tailPart = null
        // Called on the way into every stroke as well, where the pad is not live and a tail may be
        // waiting for this one to join it. Only a stroke actually being dropped goes further.
        if (!live) return
        live = false
        // Strokes that joined this one are still the pad's, and the pad is about to be wiped.
        settle()
        view.setUnbufferedStylus(false)
        pad.endStroke()
    }

    private fun decide(stroke: Stroke, pageIndex: Int) {
        decided = true
        // Turned off for this device, so there is no pad to consult and nothing to time against it.
        if (!pad.frontBuffering) return
        if (ItemMesher.passFor(stroke) != InkPass.OPAQUE) return
        // A rotated view is a rotation, and the ink shader has room for a scroll and a zoom.
        if (state.rotationDeg != 0) return
        val page = state.document.pages.getOrNull(pageIndex) ?: return
        pad.lightBlackInk = state.lightBlackInk(page)
        val rect = state.pageRects.getOrNull(pageIndex) ?: return
        val zoom = state.zoom
        if (zoom <= 0.0 || !zoom.isFinite()) return
        val origin = state.origin()
        val insets = state.insets(page)
        val scrollX = -(rect.left + insets.left + origin.x / zoom)
        val scrollY = -(rect.top + insets.top + origin.y / zoom)
        val clip = paperClip(rect)
        if (join(page, scrollX, scrollY, zoom, clip)) return
        // Nothing joined, so the pad has to be taken over, and anything it was showing has to be on
        // the canvas first. Settling is not that: the canvas has the ink, but the frame carrying it
        // may still be out, and a handover a moment ago is exactly when it is, since giving a long
        // stroke to the cache is tens of milliseconds. Only then may the pad be taken, and taking it
        // is itself a wait: see [takePad].
        val settled = settle()
        if (settled || awaitingPublish) {
            val gen = handoffGen
            return view.publishThen {
                if (gen == handoffGen) takePad(stroke, pageIndex, scrollX, scrollY, zoom, clip)
            }
        }
        takePad(stroke, pageIndex, scrollX, scrollY, zoom, clip)
    }

    private fun join(page: Page, scrollX: Double, scrollY: Double, zoom: Double, clip: PixelRect): Boolean {
        val held = holds
        if (held.isEmpty() || !roomToJoin()) return false
        // Undo or another pane can remove ink without an eraser event here. Only reuse
        // the batch while its committed strokes are still the same suffix of this page.
        var index = page.items.lastIndex
        for (i in held.indices.reversed()) {
            val h = held[i]
            if (h.page == null) continue // fading ink
            if (h.page !== page || page.items.getOrNull(index--) !== h.item) return false
        }
        if (!pad.extendStroke(scrollX, scrollY, zoom, clip)) return false
        // The capture the last stroke started is of a box this one is about to grow past.
        handoffGen++
        handoverTail?.let { pad.appendRun(listOf(it)) }
        handoverTail = null
        pad.setTail(emptyList())
        live = true
        runPoints = FRONT_RUN_POINTS
        view.setUnbufferedStylus(true)
        return true
    }

    private fun roomToJoin(): Boolean {
        val box = pad.strokeBox() ?: return true
        val seen = view.width.toLong() * view.height
        return seen <= 0L || box.width().toLong() * box.height() * 2 <= seen
    }

    private fun takePad(
        stroke: Stroke,
        pageIndex: Int,
        scrollX: Double,
        scrollY: Double,
        zoom: Double,
        clip: PixelRect,
    ) {
        // A short stroke can end while waiting for the previous batch's canvas frame.
        if (owner !== stroke) return pad.release()
        // Already down, which is every stroke that starts after any sort of pause: take it here so
        // the caller's own present is the first one, rather than re-entering it.
        if (!pad.showing) {
            start(scrollX, scrollY, zoom, clip)
            return
        }
        val gen = handoffGen
        pad.standDown {
            // A moved generation means another stroke has taken the pad and is answerable for it.
            if (gen != handoffGen) return@standDown
            if (owner === stroke && start(scrollX, scrollY, zoom, clip)) {
                // Straight into a present, so the pad has the stroke before the canvas drops it.
                wet(stroke, pageIndex)
                view.requestRender()
            } else {
                // Nobody is taking it, so let it clear itself and let the compositor rest.
                pad.release()
            }
        }
    }

    private fun start(scrollX: Double, scrollY: Double, zoom: Double, clip: PixelRect): Boolean {
        live = pad.beginStroke(scrollX, scrollY, zoom, SAMPLES, clip)
        if (!live) return false
        // A shorter run on the front buffer, because there the tail is what a present has to clear
        // and rebuild, and its extent is the size of everything that present does.
        runPoints = FRONT_RUN_POINTS
        view.setUnbufferedStylus(true)
        return true
    }

    private fun paperClip(rect: Rect): PixelRect {
        val topLeft = state.contentToViewport(Pt(rect.left, rect.top))
        val bottomRight = state.contentToViewport(Pt(rect.right, rect.bottom))
        return PixelRect(
            floor(topLeft.x).toInt(), floor(topLeft.y).toInt(),
            ceil(bottomRight.x).toInt(), ceil(bottomRight.y).toInt(),
        )
    }

    fun hold(item: CanvasItem, page: Page): Boolean = take(Held(item, page))

    fun holdFading(stroke: Stroke): Boolean = take(Held(stroke, null))

    private fun take(held: Held): Boolean {
        if (!live) return false
        abandonToHold()
        // A capture in flight was started for a run this stroke has since grown.
        handoffGen++
        holds = holds + held
        capture()
        return true
    }

    private fun abandonToHold() {
        owner = null
        meshed = 0
        arc = 0.0
        decided = false
        runPoints = WET_RUN_POINTS
        live = false
        // The tail was never settled into a run, so a stroke that joins this one has to do it.
        handoverTail = tailPart
        tailPart = null
        pad.freeze()
        view.setUnbufferedStylus(false)
    }

    private fun capture() {
        val box = pad.strokeBox() ?: return finish()
        val window = window() ?: return finish()
        val src = inWindow(window, box) ?: return finish()
        val shot = try {
            Bitmap.createBitmap(src.width(), src.height(), Bitmap.Config.ARGB_8888)
        } catch (e: OutOfMemoryError) {
            return finish()
        }
        val gen = handoffGen
        // However the capture goes, the stroke reaches the canvas: late is a blink, never is a lost
        // stroke. One Runnable, held, because a fresh method reference cannot be cancelled.
        val timeout = Runnable { if (gen == handoffGen) finish() }
        handler.postDelayed(timeout, CAPTURE_TIMEOUT_MS)
        try {
            PixelCopy.request(window, src, shot, { result ->
                handler.removeCallbacks(timeout)
                if (gen != handoffGen) return@request
                if (result != PixelCopy.SUCCESS) return@request finish()
                pad.coverWith(shot, box) { if (gen == handoffGen) finish() }
            }, handler)
        } catch (e: IllegalArgumentException) {
            handler.removeCallbacks(timeout)
            finish()
        }
    }

    private fun finish() {
        if (!settle()) return
        // The wait is a frame long, which is long enough for a new stroke to have taken the pad.
        // Its ink would then be the only copy on screen, and this would wipe it.
        val gen = handoffGen
        view.publishThen { if (gen == handoffGen) pad.release() }
    }

    private fun settle(): Boolean {
        handoffGen++
        val items = holds
        if (items.isEmpty()) return false
        holds = emptyList()
        handoverTail = null
        // One erased while it was held (a scribble over ink still on the pad) must not come back.
        for (h in items) h.page?.let { page -> if (page.items.any { it === h.item }) state.appendToCache(page, h.item) }
        // Every settle tracks its own publication, whichever path settled: what the caller does
        // next is not what says when these pixels reached the glass.
        awaitingPublish = true
        view.publishThen { awaitingPublish = false }
        return true
    }

    private fun window(): Window? {
        var context: android.content.Context? = view.context
        while (context is android.content.ContextWrapper) {
            if (context is android.app.Activity) return context.window
            context = context.baseContext
        }
        return null
    }

    private fun inWindow(window: Window, box: AndroidRect): AndroidRect? {
        val decor = window.peekDecorView() ?: return null
        val at = IntArray(2)
        view.getLocationInWindow(at)
        val src = AndroidRect(box.left + at[0], box.top + at[1], box.right + at[0], box.bottom + at[1])
        // Whole or not at all: a capture cut down to the window would be stretched back over the
        // box it was taken from, which is worse than not covering at all.
        if (src.isEmpty || src.left < 0 || src.top < 0) return null
        if (src.right > decor.width || src.bottom > decor.height) return null
        return src
    }

    private companion object {
        const val WET_RUN_POINTS = 96

        const val FRONT_RUN_POINTS = 8

        const val SAMPLES = 4

        const val CAPTURE_TIMEOUT_MS = 120L
    }
}
