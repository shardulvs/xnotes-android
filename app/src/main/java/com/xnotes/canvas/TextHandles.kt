package com.xnotes.canvas

import android.os.Handler
import android.os.Looper
import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect
import com.xnotes.core.model.Rgba
import com.xnotes.core.pal.Renderer

class TextHandles(private val state: CanvasState) {
    enum class Handle { START, END }

    private val handler by lazy { Handler(Looper.getMainLooper()) }
    private var velocity = 0.0
    private var dragAt: Pt? = null
    private var onStep: (Pt) -> Unit = {}
    private val step = object : Runnable {
        override fun run() {
            val at = dragAt ?: return
            if (velocity == 0.0) return
            state.scrollBy(0.0, velocity)
            onStep(at)
            handler.postDelayed(this, AUTOSCROLL_TICK_MS)
        }
    }

    private val radius: Double get() = RADIUS_DP * state.devicePxPerDp / state.zoom

    fun center(tip: Pt, isStart: Boolean): Pt = Pt(if (isStart) tip.x - radius else tip.x + radius, tip.y + radius)

    fun draw(r: Renderer, center: Pt, isStart: Boolean, color: Rgba) {
        val radius = radius
        val tipX = if (isStart) center.x + radius else center.x - radius
        r.fillCircle(center, radius, color)
        r.fillRect(Rect(minOf(tipX, center.x), center.y - radius, radius, radius), color)
    }

    fun grab(viewport: Pt, start: Pt?, end: Pt?): Handle? {
        val hitRadius = HIT_DP * state.devicePxPerDp
        val dStart = start?.let { viewport.distanceTo(state.contentToViewport(it)) } ?: Double.MAX_VALUE
        val dEnd = end?.let { viewport.distanceTo(state.contentToViewport(it)) } ?: Double.MAX_VALUE
        return when {
            dStart <= dEnd && dStart <= hitRadius -> Handle.START
            dEnd <= hitRadius -> Handle.END
            else -> null
        }
    }

    fun autoscroll(viewport: Pt, onStep: (Pt) -> Unit) {
        dragAt = viewport
        this.onStep = onStep
        val zone = AUTOSCROLL_ZONE_DP * state.devicePxPerDp
        val maxV = AUTOSCROLL_MAX_DP * state.devicePxPerDp
        val top = state.insetTop
        val bottom = state.viewportH - state.insetBottom
        val vel = when {
            viewport.y < top + zone -> -maxV * ((top + zone - viewport.y) / zone).coerceAtMost(1.0)
            viewport.y > bottom - zone -> maxV * ((viewport.y - (bottom - zone)) / zone).coerceAtMost(1.0)
            else -> 0.0
        }
        val wasStill = velocity == 0.0
        velocity = vel
        if (vel == 0.0) {
            if (!wasStill) handler.removeCallbacks(step)
        } else if (wasStill) {
            handler.removeCallbacks(step)
            handler.post(step)
        }
    }

    fun stopAutoscroll() {
        val moving = velocity != 0.0
        velocity = 0.0
        dragAt = null
        if (moving) handler.removeCallbacks(step)
    }

    companion object {
        const val RADIUS_DP = 8.0
        const val HIT_DP = 26.0
        const val AUTOSCROLL_ZONE_DP = 56.0
        const val AUTOSCROLL_MAX_DP = 14.0
        const val AUTOSCROLL_TICK_MS = 16L
    }
}
