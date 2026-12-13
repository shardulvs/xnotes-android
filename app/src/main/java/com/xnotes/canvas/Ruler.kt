package com.xnotes.canvas

import com.xnotes.core.geometry.Geometry
import com.xnotes.core.geometry.Pt
import com.xnotes.core.model.PageSize
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

enum class RulerButton { LOCK_POS, LOCK_ANGLE }

class Ruler {
    var visible = false
    var center = Pt(0.0, 0.0)   // a point on the centre line; the graduation origin
    var angleRad = 0.0          // 0 = horizontal, +x along the length
    var thicknessPx = 0.0
    var lockPosition = false
    var lockAngle = false
    var initialized = false     // false until first placed in a viewport

    fun direction(): Pt = Pt(cos(angleRad), sin(angleRad))

    fun normal(): Pt = direction().perp()

    fun signedAcross(v: Pt): Double = Geometry.dot(v - center, normal())

    fun along(v: Pt): Double = Geometry.dot(v - center, direction())

    fun bodyContains(v: Pt): Boolean = abs(signedAcross(v)) <= thicknessPx / 2.0

    fun projectToEdge(v: Pt, topSide: Boolean): Pt {
        val target = if (topSide) thicknessPx / 2.0 else -thicknessPx / 2.0
        return v - normal() * (signedAcross(v) - target)
    }

    fun bodyQuad(sMin: Double, sMax: Double): List<Pt> {
        val d = direction()
        val n = normal() * (thicknessPx / 2.0)
        val a = center + d * sMin
        val b = center + d * sMax
        return listOf(a + n, b + n, b - n, a - n)
    }

    fun buttonRadiusPx(): Double = thicknessPx * 0.17

    fun buttonCenters(): List<Pair<RulerButton, Pt>> {
        val step = buttonRadiusPx() * 2.6
        val order = listOf(RulerButton.LOCK_POS, RulerButton.LOCK_ANGLE)
        val mid = (order.size - 1) / 2.0
        val d = direction()
        return order.mapIndexed { i, b -> b to (center + d * ((i - mid) * step)) }
    }

    fun hitButton(v: Pt, tolerancePx: Double): RulerButton? =
        buttonCenters().firstOrNull { it.second.distanceTo(v) <= tolerancePx }?.first

    fun handleRadiusPx(): Double = thicknessPx * 0.20

    fun handleCenters(distPx: Double): List<Pt> {
        val d = direction() * distPx
        return listOf(center + d, center - d)
    }

    fun hitHandle(v: Pt, distPx: Double, tolerancePx: Double): Int? {
        val hs = handleCenters(distPx)
        for (i in hs.indices) if (hs[i].distanceTo(v) <= tolerancePx) return i
        return null
    }

    fun clampCenter(l: Double, t: Double, r: Double, b: Double) {
        val m = thicknessPx / 2.0
        fun fit(v: Double, lo: Double, hi: Double) = if (lo > hi) (lo + hi) / 2.0 else v.coerceIn(lo, hi)
        center = Pt(fit(center.x, l + m, r - m), fit(center.y, t + m, b - m))
    }

    fun placeDefault(viewportW: Double, viewportH: Double, density: Double) {
        center = Pt(viewportW / 2.0, viewportH * 0.45)
        thicknessPx = 112.0 * density
        angleRad = 0.0
        initialized = true
    }

    companion object {
        const val AXIS_SNAP_DEG = 4.0

        fun snapToAxes(raw: Double): Double {
            val quarter = Math.PI / 2.0
            val nearest = Math.round(raw / quarter) * quarter
            return if (abs(raw - nearest) <= Math.toRadians(AXIS_SNAP_DEG)) nearest else raw
        }
    }
}

class AxisSnap {
    private var lastRaw = Double.NaN
    private var lastMs = 0L
    private var velocity = 0.0
    private var held = false

    fun begin() {
        lastRaw = Double.NaN
        velocity = 0.0
        held = false
    }

    fun angle(raw: Double, timeMs: Long): Double {
        if (!lastRaw.isNaN()) {
            val dt = (timeMs - lastMs).coerceAtLeast(1L) / 1000.0
            val turned = Math.IEEEremainder(raw - lastRaw, 2.0 * Math.PI)
            velocity += (1.0 - exp(-dt / SMOOTH_S)) * (turned / dt - velocity)
        }
        lastRaw = raw
        lastMs = timeMs
        val snapped = Ruler.snapToAxes(raw)
        held = snapped != raw && (held || abs(velocity) >= Math.toRadians(QUICK_DEG_PER_S))
        return if (held) snapped else raw
    }

    private companion object {
        const val QUICK_DEG_PER_S = 30.0

        const val SMOOTH_S = 0.08
    }
}

object RulerMath {
    fun contentPxPerCm(dpi: Int): Double = PageSize.mmToPx(10.0, dpi)

    fun contentPxToCm(px: Double, dpi: Int): Double = PageSize.pxToMm(px, dpi) / 10.0

    fun viewportLenToCm(viewportPx: Double, zoom: Double, dpi: Int): Double =
        contentPxToCm(viewportPx / zoom, dpi)
}
