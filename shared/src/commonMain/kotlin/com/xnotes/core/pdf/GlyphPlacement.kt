package com.xnotes.core.pdf

import com.xnotes.core.util.nearestLong

object GlyphPlacement {

    fun adjustments(widths: DoubleArray, targets: DoubleArray, sizePx: Double, decimals: Int = 1): DoubleArray {
        require(widths.size == targets.size)
        val out = DoubleArray(widths.size)
        if (sizePx <= 0.0) return out
        val unit = sizePx / 1000.0
        var scale = 1.0
        repeat(decimals) { scale *= 10.0 }
        var pen = 0.0
        for (i in widths.indices) {
            val adj = nearestLong((pen - targets[i]) / unit * scale) / scale
            out[i] = adj
            pen -= adj * unit
            pen += widths[i] * unit
        }
        return out
    }
}
