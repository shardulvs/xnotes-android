package com.xnotes.core.geometry

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

enum class Flip(val x: Boolean, val y: Boolean, val id: String) {
    NONE(false, false, ""),
    X(true, false, "x"),
    Y(false, true, "y"),
    XY(true, true, "xy");

    fun toggled(other: Flip): Flip = of(x != other.x, y != other.y)

    fun and(other: Flip): Flip = of(x && other.x, y && other.y)

    fun map(p: Pt, box: Rect): Pt = Pt(if (x) box.left + box.right - p.x else p.x, if (y) box.top + box.bottom - p.y else p.y)

    fun map(r: Rect, box: Rect): Rect = if (this == NONE) r else Rect.fromPoints(map(r.topLeft, box), map(Pt(r.right, r.bottom), box))

    fun direction(v: Pt): Pt = Pt(if (x) -v.x else v.x, if (y) -v.y else v.y)

    companion object {
        fun of(x: Boolean, y: Boolean): Flip = when {
            x && y -> XY
            x -> X
            y -> Y
            else -> NONE
        }

        fun fromId(id: String?): Flip = entries.firstOrNull { it != NONE && it.id == id } ?: NONE

        fun across(t: Affine, turn: Double): Pair<Double, Flip> {
            val cs = cos(turn)
            val sn = sin(turn)
            val ux = Pt(t.a * cs + t.c * sn, t.b * cs + t.d * sn)
            val uy = Pt(-t.a * sn + t.c * cs, -t.b * sn + t.d * cs)
            val byHeight = folded(atan2(uy.y, uy.x) - PI / 2.0)
            return if (abs(byHeight) <= PI / 2.0 + 1e-9) byHeight to X else folded(atan2(ux.y, ux.x)) to Y
        }

        private fun folded(a: Double): Double {
            var r = a % (2.0 * PI)
            if (r <= -PI) r += 2.0 * PI
            if (r > PI) r -= 2.0 * PI
            return r
        }
    }
}
