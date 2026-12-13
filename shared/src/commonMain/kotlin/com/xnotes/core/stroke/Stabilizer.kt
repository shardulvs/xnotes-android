package com.xnotes.core.stroke

import kotlin.math.PI
import kotlin.math.hypot

class Stabilizer(val trail: Double, val crossover: Double, speedScale: Double) {

    private val beta = speedScale / (2.0 * PI * trail)

    private val minCutoff = crossover / (2.0 * PI * trail)

    var x = 0.0
        private set
    var y = 0.0
        private set

    private var vx = 0.0
    private var vy = 0.0

    private var nibX = 0.0
    private var nibY = 0.0

    private var time = 0.0

    private var cutoff = minCutoff

    var moved = false
        private set

    fun start(x: Double, y: Double, t: Double) {
        this.x = x
        this.y = y
        vx = 0.0
        vy = 0.0
        nibX = x
        nibY = y
        time = t
        cutoff = minCutoff
        moved = false
    }

    fun step(px: Double, py: Double, t: Double) {
        var dt = (t - time) / 1000.0
        if (!(dt > MIN_DT)) dt = FALLBACK_DT
        time = t
        val ad = alpha(dt, SPEED_CUTOFF)
        vx += ad * ((px - nibX) / dt - vx)
        vy += ad * ((py - nibY) / dt - vy)
        nibX = px
        nibY = py
        cutoff = minCutoff + beta * hypot(vx, vy)
        val a = alpha(dt, cutoff)
        x += a * (px - x)
        y += a * (py - y)
        moved = true
    }

    val lagMs: Double get() = 1000.0 / (2.0 * PI * cutoff)

    val tipTime: Double get() = time + lagMs

    companion object {
        const val DEFAULT_TRAIL = 12.0

        const val DEFAULT_CROSSOVER = 2.0 * PI * 9.0

        const val SPEED_CUTOFF = 8.0

        private const val MIN_DT = 1e-4
        private const val FALLBACK_DT = 1e-3

        fun forStroke(on: Boolean, trail: Double, crossover: Double, speedScale: Double): Stabilizer? =
            if (on && trail > 0.0 && crossover > 0.0 && speedScale > 0.0) Stabilizer(trail, crossover, speedScale) else null

        private fun alpha(dt: Double, fc: Double): Double {
            val r = 2.0 * PI * fc * dt
            return r / (r + 1.0)
        }
    }
}
