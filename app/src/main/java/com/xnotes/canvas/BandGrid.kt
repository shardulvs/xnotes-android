package com.xnotes.canvas

import com.xnotes.core.geometry.Rect
import com.xnotes.core.pal.Renderer
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

class BandGrid(val cover: Rect, val res: Double, val sideways: Boolean, val bandPx: Int, val gutter: Int) {
    val across: Int = ceil((if (sideways) cover.h else cover.w) * res).toInt().coerceAtLeast(1)

    val length: Int = ceil((if (sideways) cover.w else cover.h) * res).toInt().coerceAtLeast(1)

    val count: Int = (length + bandPx - 1) / bandPx

    fun from(k: Int): Int = k * bandPx

    fun to(k: Int): Int = min(length, (k + 1) * bandPx)

    private fun heldFrom(k: Int): Int = max(0, from(k) - gutter)

    private fun heldTo(k: Int): Int = min(length, to(k) + gutter)

    private fun span(a: Int, b: Int): Rect =
        if (sideways) Rect(cover.left + a / res, cover.top, (b - a) / res, across / res)
        else Rect(cover.left, cover.top + a / res, across / res, (b - a) / res)

    fun shown(k: Int): Rect = span(from(k), to(k))

    fun onPage(k: Int): Rect {
        val s = shown(k)
        return Rect.ltrb(s.left, s.top, min(s.right, cover.right), min(s.bottom, cover.bottom))
    }

    fun held(k: Int): Rect = span(heldFrom(k), heldTo(k))

    fun surfaceW(k: Int): Int = if (sideways) heldTo(k) - heldFrom(k) else across

    fun surfaceH(k: Int): Int = if (sideways) across else heldTo(k) - heldFrom(k)

    fun bytes(k: Int): Long = 4L * surfaceW(k) * surfaceH(k)

    fun source(k: Int): Rect {
        val skip = (from(k) - heldFrom(k)).toDouble()
        val rows = (to(k) - from(k)).toDouble()
        return if (sideways) Rect(skip, 0.0, rows, across.toDouble()) else Rect(0.0, skip, across.toDouble(), rows)
    }

    fun enter(r: Renderer, k: Int) {
        if (sideways) r.translate(-heldFrom(k).toDouble(), 0.0) else r.translate(0.0, -heldFrom(k).toDouble())
        r.scale(res, res)
        r.translate(-cover.left, -cover.top)
    }

    fun meeting(rect: Rect, held: Boolean = false): IntRange {
        val a = (if (sideways) rect.left - cover.left else rect.top - cover.top) * res
        val b = (if (sideways) rect.right - cover.left else rect.bottom - cover.top) * res
        val pad = if (held) gutter else 0
        val first = floor((a - pad) / bandPx).toInt().coerceAtLeast(0)
        val last = (ceil((b + pad) / bandPx).toInt() - 1).coerceAtMost(count - 1)
        return first..last
    }

    fun fits(cover: Rect, res: Double, sideways: Boolean): Boolean =
        this.cover == cover && this.sideways == sideways && abs(this.res - res) < 1e-6
}
