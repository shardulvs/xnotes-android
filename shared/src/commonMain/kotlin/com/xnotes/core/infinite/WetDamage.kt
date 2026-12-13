package com.xnotes.core.infinite

import com.xnotes.core.geometry.Rect
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

class PixelRect(
    var left: Int = 0,
    var top: Int = 0,
    var right: Int = 0,
    var bottom: Int = 0,
) {
    val isEmpty: Boolean get() = right <= left || bottom <= top
    val width: Int get() = max(right - left, 0)
    val height: Int get() = max(bottom - top, 0)

    fun clear() = set(0, 0, 0, 0)

    fun set(l: Int, t: Int, r: Int, b: Int) {
        left = l
        top = t
        right = r
        bottom = b
    }

    fun set(o: PixelRect) = set(o.left, o.top, o.right, o.bottom)

    fun union(o: PixelRect) {
        if (o.isEmpty) return
        if (isEmpty) {
            set(o)
            return
        }
        left = min(left, o.left)
        top = min(top, o.top)
        right = max(right, o.right)
        bottom = max(bottom, o.bottom)
    }

    fun clampTo(w: Int, h: Int) = clampTo(0, 0, w, h)

    fun clampTo(l: Int, t: Int, r: Int, b: Int) {
        left = left.coerceIn(l, r)
        right = right.coerceIn(l, r)
        top = top.coerceIn(t, b)
        bottom = bottom.coerceIn(t, b)
    }

    fun intersects(o: PixelRect): Boolean =
        !isEmpty && !o.isEmpty && left < o.right && o.left < right && top < o.bottom && o.top < bottom

    fun sameAs(o: PixelRect): Boolean =
        left == o.left && top == o.top && right == o.right && bottom == o.bottom

    override fun toString(): String = "($left,$top..$right,$bottom)"
}

object WetDamage {

    const val OUTSET = 1.0

    fun map(
        bounds: Rect,
        scrollX: Double,
        scrollY: Double,
        zoom: Double,
        outset: Double,
        into: PixelRect,
    ): Boolean {
        if (!bounds.x.isFinite() || !bounds.y.isFinite()) return false
        if (!bounds.w.isFinite() || !bounds.h.isFinite()) return false
        val l = (bounds.left - scrollX) * zoom - outset
        val t = (bounds.top - scrollY) * zoom - outset
        val r = (bounds.right - scrollX) * zoom + outset
        val b = (bounds.bottom - scrollY) * zoom + outset
        if (!l.isFinite() || !t.isFinite() || !r.isFinite() || !b.isFinite()) return false
        into.set(
            floor(l).coerceIn(LIMIT_LO, LIMIT_HI).toInt(),
            floor(t).coerceIn(LIMIT_LO, LIMIT_HI).toInt(),
            ceil(r).coerceIn(LIMIT_LO, LIMIT_HI).toInt(),
            ceil(b).coerceIn(LIMIT_LO, LIMIT_HI).toInt(),
        )
        return !into.isEmpty
    }

    private const val LIMIT_LO = -1_000_000.0
    private const val LIMIT_HI = 1_000_000.0
}
