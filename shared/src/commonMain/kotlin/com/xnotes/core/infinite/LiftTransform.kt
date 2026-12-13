package com.xnotes.core.infinite

import com.xnotes.core.geometry.Affine
import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

data class LiftTransform(
    val dx: Double = 0.0,
    val dy: Double = 0.0,
    val pivot: Pt = Pt.ZERO,
    val a: Double = 1.0,
    val b: Double = 0.0,
    val c: Double = 0.0,
    val d: Double = 1.0,
) {
    val isLinearIdentity: Boolean get() = a == 1.0 && b == 0.0 && c == 0.0 && d == 1.0

    val isIdentity: Boolean get() = dx == 0.0 && dy == 0.0 && isLinearIdentity

    val determinant: Double get() = a * d - b * c

    val linearScale: Double get() = sqrt(abs(determinant))

    fun apply(p: Pt): Pt {
        if (isLinearIdentity) return Pt(p.x + dx, p.y + dy)
        val rx = p.x - pivot.x
        val ry = p.y - pivot.y
        return Pt(pivot.x + a * rx + c * ry + dx, pivot.y + b * rx + d * ry + dy)
    }

    fun bounds(r: Rect): Rect {
        if (isLinearIdentity) return r.translate(dx, dy)
        return Rect.bounding(
            listOf(
                apply(Pt(r.left, r.top)),
                apply(Pt(r.right, r.top)),
                apply(Pt(r.right, r.bottom)),
                apply(Pt(r.left, r.bottom)),
            ),
        )
    }

    fun since(built: LiftTransform): LiftTransform {
        val det = built.determinant
        if (abs(det) < 1e-12) return this
        // The residual's linear part is this one after the built one's inverse.
        val ia = built.d / det
        val ib = -built.b / det
        val ic = -built.c / det
        val id = built.a / det
        val ma = a * ia + c * ib
        val mb = b * ia + d * ib
        val mc = a * ic + c * id
        val md = b * ic + d * id
        // The shift the built picture already carries has to come back out through that same map.
        return LiftTransform(
            dx - (ma * built.dx + mc * built.dy),
            dy - (mb * built.dx + md * built.dy),
            pivot, ma, mb, mc, md,
        )
    }

    fun inverseLinear(): DoubleArray {
        val det = determinant
        if (abs(det) < 1e-12) return doubleArrayOf(1.0, 0.0, 0.0, 1.0)
        return doubleArrayOf(d / det, -b / det, -c / det, a / det)
    }

    companion object {
        val NONE = LiftTransform()

        fun shift(dx: Double, dy: Double): LiftTransform = LiftTransform(dx, dy)

        fun turn(pivot: Pt, angle: Double): LiftTransform {
            val cs = cos(angle)
            val sn = sin(angle)
            return LiftTransform(0.0, 0.0, pivot, cs, sn, -sn, cs)
        }

        fun of(t: Affine, pivot: Pt): LiftTransform {
            val moved = t.apply(pivot)
            return LiftTransform(
                moved.x - pivot.x, moved.y - pivot.y,
                pivot, t.a, t.b, t.c, t.d,
            )
        }
    }
}
