package com.xnotes.core.geometry

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

data class Obb(
    val center: Pt,
    val halfW: Double,
    val halfH: Double,
    val angle: Double,
) {
    fun localToWorld(p: Pt): Pt {
        val cs = cos(angle)
        val sn = sin(angle)
        return Pt(center.x + p.x * cs - p.y * sn, center.y + p.x * sn + p.y * cs)
    }

    fun worldToLocal(p: Pt): Pt {
        val cs = cos(angle)
        val sn = sin(angle)
        val dx = p.x - center.x
        val dy = p.y - center.y
        return Pt(dx * cs + dy * sn, -dx * sn + dy * cs)
    }

    fun corners(): List<Pt> = listOf(
        localToWorld(Pt(-halfW, -halfH)),
        localToWorld(Pt(halfW, -halfH)),
        localToWorld(Pt(halfW, halfH)),
        localToWorld(Pt(-halfW, halfH)),
    )

    fun contains(p: Pt): Boolean {
        val l = worldToLocal(p)
        return abs(l.x) <= halfW && abs(l.y) <= halfH
    }

    fun translate(dx: Double, dy: Double): Obb = copy(center = Pt(center.x + dx, center.y + dy))

    fun grow(d: Double): Obb = if (d == 0.0) this else copy(halfW = halfW + d, halfH = halfH + d)

    companion object {
        fun fromAabb(r: Rect): Obb = Obb(r.center, r.w / 2.0, r.h / 2.0, 0.0)
    }
}
