package com.xnotes.core.geometry

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

data class Affine(
    val a: Double,
    val b: Double,
    val c: Double,
    val d: Double,
    val e: Double,
    val f: Double,
) {
    fun apply(p: Pt): Pt = Pt(a * p.x + c * p.y + e, b * p.x + d * p.y + f)

    fun compose(inner: Affine): Affine = Affine(
        a * inner.a + c * inner.b,
        b * inner.a + d * inner.b,
        a * inner.c + c * inner.d,
        b * inner.c + d * inner.d,
        a * inner.e + c * inner.f + e,
        b * inner.e + d * inner.f + f,
    )

    fun translatedFrame(offset: Pt): Affine = Affine(
        a, b, c, d,
        a * offset.x + c * offset.y + e - offset.x,
        b * offset.x + d * offset.y + f - offset.y,
    )

    val scaleX: Double get() = hypot(a, b)
    val scaleY: Double get() = hypot(c, d)

    val determinant: Double get() = a * d - b * c

    val linearScale: Double get() = sqrt(abs(determinant))

    val isAxisAligned: Boolean get() = b == 0.0 && c == 0.0

    val rotationAngle: Double get() = atan2(b - c, a + d)

    val isUniformScale: Boolean get() = isAxisAligned && a == d

    companion object {
        val IDENTITY = Affine(1.0, 0.0, 0.0, 1.0, 0.0, 0.0)

        fun translateBy(dx: Double, dy: Double): Affine = Affine(1.0, 0.0, 0.0, 1.0, dx, dy)

        fun scaleAbout(pivot: Pt, sx: Double, sy: Double): Affine =
            Affine(sx, 0.0, 0.0, sy, pivot.x * (1.0 - sx), pivot.y * (1.0 - sy))

        fun rotateAbout(center: Pt, radians: Double): Affine {
            val cs = cos(radians)
            val sn = sin(radians)
            return Affine(
                cs, sn, -sn, cs,
                center.x - cs * center.x + sn * center.y,
                center.y - sn * center.x - cs * center.y,
            )
        }

        fun scaleAlongAxes(anchor: Pt, axisAngle: Double, sx: Double, sy: Double): Affine {
            val cs = cos(axisAngle)
            val sn = sin(axisAngle)
            val cc = cs * cs
            val ss = sn * sn
            val csn = cs * sn
            val m00 = sx * cc + sy * ss
            val m11 = sx * ss + sy * cc
            val m01 = (sx - sy) * csn // symmetric: the (0,1) and (1,0) terms are equal
            return Affine(
                m00, m01, m01, m11,
                anchor.x - (m00 * anchor.x + m01 * anchor.y),
                anchor.y - (m01 * anchor.x + m11 * anchor.y),
            )
        }
    }
}
