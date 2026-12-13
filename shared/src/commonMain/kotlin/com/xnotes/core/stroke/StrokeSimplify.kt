package com.xnotes.core.stroke

import kotlin.math.abs
import kotlin.math.hypot

object StrokeSimplify {

    var enabled = true

    const val LEGACY_EPS = 0.1

    const val MAX_GAP = 3.0

    const val CORNER_KEEP_ARC = 2.0

    const val CORNER_COS = 0.866

    const val END_KEEP = StrokeEngine.CAP_HOLD_SAMPLES + 1

    const val MIN_ARC = 10.0

    private const val MIN_SAMPLES = 2 * END_KEEP + 3

    fun simplify(
        samples: List<Sample>,
        halfWidths: FloatArray,
        eps: Double,
        scale: Double = 1.0,
        directionStrength: Double = 0.0,
    ): List<Sample> {
        val n = samples.size
        if (n < MIN_SAMPLES || halfWidths.size != n || eps <= 0.0) return samples
        val k = if (scale > 0.0) scale else 1.0

        val cum = DoubleArray(n)
        for (i in 1 until n) {
            cum[i] = cum[i - 1] + hypot(samples[i].x - samples[i - 1].x, samples[i].y - samples[i - 1].y)
        }
        if (cum[n - 1] <= MIN_ARC * k) return samples

        val keep = BooleanArray(n)
        for (i in 0 until END_KEEP) {
            keep[i] = true
            keep[n - 1 - i] = true
        }

        rdp(samples, halfWidths, keep, END_KEEP - 1, n - END_KEEP, eps)
        keepCornerNeighborhoods(samples, keep, cum, k)
        if (directionStrength > 0.0) keepHead(keep, cum, k)
        capGaps(keep, cum, k)

        var kept = 0
        for (i in 0 until n) if (keep[i]) kept++
        if (kept == n) return samples
        val out = ArrayList<Sample>(kept)
        for (i in 0 until n) if (keep[i]) out.add(samples[i])
        return out
    }

    private fun rdp(samples: List<Sample>, hw: FloatArray, keep: BooleanArray, first: Int, last: Int, eps: Double) {
        if (last - first < 2) return
        val stack = ArrayDeque<Int>()
        stack.addLast(first)
        stack.addLast(last)
        while (stack.isNotEmpty()) {
            val b = stack.removeLast()
            val a = stack.removeLast()
            if (b - a < 2) continue
            val ax = samples[a].x
            val ay = samples[a].y
            val dx = samples[b].x - ax
            val dy = samples[b].y - ay
            val ha = hw[a].toDouble()
            val hb = hw[b].toDouble()
            val lenSq = dx * dx + dy * dy
            var worst = -1
            var worstDev = eps
            for (i in a + 1 until b) {
                val px = samples[i].x - ax
                val py = samples[i].y - ay
                val t = if (lenSq < 1e-12) 0.0 else ((px * dx + py * dy) / lenSq).coerceIn(0.0, 1.0)
                var dev = hypot(px - t * dx, py - t * dy)
                val wDev = abs(hw[i] - (ha + (hb - ha) * t))
                if (wDev > dev) dev = wDev
                if (dev > worstDev) {
                    worstDev = dev
                    worst = i
                }
            }
            if (worst >= 0) {
                keep[worst] = true
                stack.addLast(a)
                stack.addLast(worst)
                stack.addLast(worst)
                stack.addLast(b)
            }
        }
    }

    private fun keepCornerNeighborhoods(
        samples: List<Sample>,
        keep: BooleanArray,
        cum: DoubleArray,
        scale: Double,
    ) {
        val n = samples.size
        val cornerArc = CORNER_KEEP_ARC * scale
        val kept = ArrayList<Int>()
        for (i in 0 until n) if (keep[i]) kept.add(i)
        for (k in 1 until kept.size - 1) {
            val p = kept[k - 1]
            val c = kept[k]
            val q = kept[k + 1]
            val ux = samples[c].x - samples[p].x
            val uy = samples[c].y - samples[p].y
            val vx = samples[q].x - samples[c].x
            val vy = samples[q].y - samples[c].y
            val ul = hypot(ux, uy)
            val vl = hypot(vx, vy)
            if (ul < 1e-9 || vl < 1e-9) continue
            if ((ux * vx + uy * vy) / (ul * vl) >= CORNER_COS) continue
            var i = c
            while (i > 0 && cum[c] - cum[i - 1] <= cornerArc) i--
            var j = c
            while (j < n - 1 && cum[j + 1] - cum[c] <= cornerArc) j++
            for (t in i..j) keep[t] = true
        }
    }

    private fun keepHead(keep: BooleanArray, cum: DoubleArray, scale: Double) {
        val headArc = StrokeEngine.headLen(scale) + (StrokeEngine.SMOOTH_LEN + MAX_GAP) * scale
        for (i in keep.indices) if (cum[i] <= headArc) keep[i] = true else break
    }

    private fun capGaps(keep: BooleanArray, cum: DoubleArray, scale: Double) {
        val maxGap = MAX_GAP * scale
        var last = 0
        for (i in 1 until keep.size) {
            if (cum[i] - cum[last] > maxGap && i - 1 > last) {
                keep[i - 1] = true
                last = i - 1
            }
            if (keep[i]) last = i
        }
    }
}
