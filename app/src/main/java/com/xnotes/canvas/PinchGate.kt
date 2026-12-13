package com.xnotes.canvas

import com.xnotes.core.geometry.Pt
import kotlin.math.abs

class PinchGate {
    var engaged = false
        private set
    private var startGap = 0.0
    private var startMid = Pt.ZERO

    fun start(a: Pt, b: Pt) {
        engaged = false
        startGap = a.distanceTo(b)
        startMid = (a + b) * 0.5
    }

    fun passes(a: Pt, b: Pt): Boolean {
        if (!engaged) {
            engaged = abs(a.distanceTo(b) - startGap) > SLOP || ((a + b) * 0.5).distanceTo(startMid) > SLOP
        }
        return engaged
    }

    companion object {
        const val SLOP = 12.0
    }
}
