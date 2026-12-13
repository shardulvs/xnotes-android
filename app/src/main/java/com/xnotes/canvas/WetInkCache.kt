package com.xnotes.canvas

import com.xnotes.core.geometry.Rect
import com.xnotes.core.model.Rgba
import com.xnotes.core.model.Stroke
import com.xnotes.core.pal.RasterSurface
import com.xnotes.core.pal.Renderer
import com.xnotes.core.pal.SurfaceFactory
import com.xnotes.core.stroke.WetRibbon
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max

class WetInkCache(private val surfaceFactory: SurfaceFactory) {

    private var surface: RasterSurface? = null

    private var into: Renderer? = null

    private var cover = Rect(0.0, 0.0, 0.0, 0.0)

    private var res = 0.0

    private var owner: Stroke? = null
    private var inkMapper: (Rgba) -> Rgba = { it }
    private var displayColor: Rgba? = null

    private var baked = 0

    private var bakedArc = 0.0

    fun paint(r: Renderer, stroke: Stroke, res: Double, maxPixels: Long): Boolean {
        val ribbon = stroke.wetRibbon ?: return false
        if (!stroke.wetCacheable) return false
        val color = r.inkColor(stroke.renderColor)
        if (owner !== stroke || abs(this.res - res) > 1e-9 || displayColor != color) {
            displayColor = color
            inkMapper = r::inkColor
            owner = stroke
            this.res = res
            baked = 0
            bakedArc = 0.0
        }
        val settled = ribbon.settledCount
        if (settled < MIN_BAKE_POINTS) return false
        if (!ensureRoom(ribbon.bounds(), maxPixels)) return false
        bake(stroke, ribbon, settled)
        val s = surface ?: return false
        r.drawRaster(s, cover)
        // One point back, so the live run and the baked one share a disc and cannot leave a gap,
        // and it starts exactly where the baked run's dash pattern got to.
        val from = max(baked - 1, 0)
        stroke.paintRun(r, ribbon, from, ribbon.pointCount - from, bakedArc)
        return true
    }

    fun clear() {
        surface?.recycle()
        surface = null
        into = null
        owner = null
        baked = 0
        bakedArc = 0.0
        res = 0.0
        cover = Rect(0.0, 0.0, 0.0, 0.0)
    }

    private fun ensureRoom(needed: Rect, maxPixels: Long): Boolean {
        val old = surface
        val carry = old != null && baked > 0
        if (carry && contains(cover, needed)) return true

        val pad = (max(needed.w, needed.h) * PAD_FRACTION).coerceIn(MIN_PAD, MAX_PAD)
        // Growing must never drop ink already baked, so the new cover swallows the old one whole.
        val want = if (carry) needed.outset(pad).union(cover) else needed.outset(pad)
        // Anchored a whole number of surface pixels out from the old anchor, so carrying the
        // pixels over is a straight copy. Off the grid every growth would resample the ink, and a
        // long stroke would go visibly soft where the short ones behind it stayed crisp.
        val originX = if (carry) cover.left - ceil((cover.left - want.x) * res) / res else want.x
        val originY = if (carry) cover.top - ceil((cover.top - want.y) * res) / res else want.y
        val w = ceil((want.right - originX) * res).toInt().coerceAtLeast(1)
        val h = ceil((want.bottom - originY) * res).toInt().coerceAtLeast(1)
        if (w.toLong() * h.toLong() > maxPixels) return false

        // A fresh stroke inside a surface we already hold: rinse it and re-anchor, no allocation.
        if (old != null && !carry && old.width >= w && old.height >= h) {
            old.fill(TRANSPARENT)
            cover = Rect(originX, originY, old.width / res, old.height / res)
            return true
        }

        val fresh = surfaceFactory.create(w, h, 1.0)
        fresh.fill(TRANSPARENT)
        val painter = fresh.renderer()
        val grown = Rect(originX, originY, w / res, h / res)
        if (carry) {
            painter.withSave {
                painter.scale(res, res)
                painter.translate(-grown.left, -grown.top)
                painter.drawRaster(old!!, cover)
            }
        }
        old?.recycle()
        surface = fresh
        into = painter
        cover = grown
        return true
    }

    private fun bake(stroke: Stroke, ribbon: WetRibbon, settled: Int) {
        if (settled <= baked) return
        val target = into ?: return
        val r = object : Renderer by target {
            override fun inkColor(color: Rgba): Rgba = inkMapper(color)
        }
        // From one point back, so the segment bridging the last baked point to the next one is
        // drawn; its disc is simply laid down again, which opaque ink does not notice.
        val from = max(baked - 1, 0)
        r.withSave {
            r.scale(res, res)
            r.translate(-cover.left, -cover.top)
            stroke.paintRun(r, ribbon, from, settled - from, bakedArc)
        }
        for (k in from + 1 until settled) {
            bakedArc += hypot(ribbon.cx(k) - ribbon.cx(k - 1), ribbon.cy(k) - ribbon.cy(k - 1))
        }
        baked = settled
    }

    private fun contains(outer: Rect, inner: Rect): Boolean =
        inner.left >= outer.left && inner.top >= outer.top &&
            inner.left + inner.w <= outer.left + outer.w &&
            inner.top + inner.h <= outer.top + outer.h

    companion object {
        private val TRANSPARENT = Rgba(0, 0, 0, 0)

        const val MIN_BAKE_POINTS = 48

        private const val MIN_PAD = 48.0
        private const val MAX_PAD = 320.0
        private const val PAD_FRACTION = 0.35
    }
}
