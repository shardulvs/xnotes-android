package com.xnotes.core.tools

import com.xnotes.core.geometry.Pt
import kotlin.math.exp

/** How much bigger a dynamic eraser grows with its speed: its base size when slow, up to [MAX_GROWTH] times when scrubbing. */
class EraserSpeed {
    private var last: Pt? = null
    private var lastNanos = 0L
    private var dpPerSec = 0.0

    var factor = 1.0
        private set

    fun reset() {
        last = null
        dpPerSec = 0.0
        factor = 1.0
    }

    /** Feed the pointer at [p] (dp) at [nanos]; updates [factor]. */
    fun move(p: Pt, nanos: Long) {
        val prev = last
        if (prev == null) {
            last = p
            lastNanos = nanos
            return
        }
        val dt = (nanos - lastNanos) / 1e9
        // Samples of one frame arrive together; measure across frames only.
        if (dt < MIN_DT_SEC) return
        dpPerSec += (prev.distanceTo(p) / dt - dpPerSec) * (1.0 - exp(-dt / SMOOTH_SEC))
        last = p
        lastNanos = nanos
        val t = ((dpPerSec - DEADZONE_DP_S) / (FULL_DP_S - DEADZONE_DP_S)).coerceIn(0.0, 1.0)
        factor = 1.0 + (MAX_GROWTH - 1.0) * t * (2.0 - t)
    }

    companion object {
        const val MAX_GROWTH = 4.0
        const val DEADZONE_DP_S = 400.0
        const val FULL_DP_S = 3000.0
        const val SMOOTH_SEC = 0.1
        const val MIN_DT_SEC = 0.004
    }
}
