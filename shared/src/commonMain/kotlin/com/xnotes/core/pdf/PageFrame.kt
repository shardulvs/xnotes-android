package com.xnotes.core.pdf

import com.xnotes.core.geometry.Affine
import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect

class PageFrame(val turn: Affine, val ox: Double, val oy: Double, val s: Double) {

    val turned: Boolean get() = turn != Affine.IDENTITY

    fun toUser(x: Double, y: Double): Pt = pointToUser(x * s, y * s)

    fun pointToUser(x: Double, y: Double): Pt = turn.apply(Pt(ox + x, oy - y))

    fun fromUser(p: Pt): Pt {
        // The turn is a quarter turn and a shift, so its inverse is its transpose undoing the shift.
        val dx = p.x - turn.e
        val dy = p.y - turn.f
        val ux = turn.a * dx + turn.b * dy
        val uy = turn.c * dx + turn.d * dy
        return Pt((ux - ox) / s, (oy - uy) / s)
    }

    fun toUser(r: Rect): Rect = Rect.bounding(
        listOf(toUser(r.left, r.top), toUser(r.right, r.top), toUser(r.left, r.bottom), toUser(r.right, r.bottom)),
    )

    companion object {
        fun of(left: Double, bottom: Double, right: Double, top: Double, rotation: Int, s: Double): PageFrame =
            when (((rotation % 360) + 360) % 360) {
                90 -> PageFrame(Affine(0.0, 1.0, -1.0, 0.0, right, bottom), 0.0, right - left, s)
                180 -> PageFrame(Affine(-1.0, 0.0, 0.0, -1.0, right, top), 0.0, top - bottom, s)
                270 -> PageFrame(Affine(0.0, -1.0, 1.0, 0.0, left, top), 0.0, right - left, s)
                else -> PageFrame(Affine.IDENTITY, left, top, s)
            }
    }
}
