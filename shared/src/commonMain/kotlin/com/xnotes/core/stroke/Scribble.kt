package com.xnotes.core.stroke

import com.xnotes.core.geometry.Pt
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

object Scribble {
    private const val STEP_DP = 1.0

    private const val RETREAT_FRAC = 0.3

    private const val RETREAT_MIN_DP = 4.0

    private const val AHEAD_COS = 0.9

    private const val MIN_PASSES = 5

    private const val MIN_PASS_DP = 8.0

    private const val SHARP_DEG = 75.0

    private const val OPENING_AT = 0.3

    private const val SHARP_SHARE = 0.75

    private const val TURN_FRAC = 0.2

    private const val CROSSING_SHARE = 0.5

    const val TOUCH_DP = 2.0

    class Passes(val points: List<Pt>, val step: Double, val turns: IntArray) {
        val count: Int get() = turns.size - 1
    }

    fun passes(path: List<Pt>, dpPerUnit: Double): Passes? {
        if (path.size < 2 || dpPerUnit <= 0.0) return null
        val step = STEP_DP / dpPerUnit
        val q = resample(path, step)
        if (q.size < MIN_PASSES * 2) return null
        val turns = turnsOf(q, dpPerUnit)
        val count = turns.size - 1
        if (count < MIN_PASSES) return null
        val lengths = (0 until count).map { turns[it + 1] - turns[it] }.sorted()
        if (lengths[count / 2] * STEP_DP < MIN_PASS_DP) return null
        var sharp = 0
        for (k in 1 until turns.size - 1) if (opening(q, turns[k - 1], turns[k], turns[k + 1]) <= SHARP_DEG) sharp++
        if (sharp < ceil((count - 1) * SHARP_SHARE)) return null
        return Passes(q, step, turns)
    }

    fun <T> taken(passes: Passes, radius: Double, candidates: List<T>, touches: (T, Double, Double, Double) -> Boolean): List<T> {
        if (candidates.isEmpty()) return emptyList()
        val q = passes.points
        val turns = passes.turns
        val middleOf = IntArray(q.size) { -1 }
        for (k in 0 until passes.count) {
            val a = turns[k]
            val b = turns[k + 1]
            val cut = ((b - a) * TURN_FRAC).roundToInt()
            for (i in a + cut..b - cut) middleOf[i] = k
        }
        val stride = max(1, floor(radius / 2.0 / passes.step).toInt())
        val crossed = BooleanArray(passes.count)
        val out = ArrayList<T>()
        for (c in candidates) {
            var hit = false
            var i = 0
            while (true) {
                val p = q[i]
                if (touches(c, p.x, p.y, radius)) {
                    hit = true
                    if (middleOf[i] >= 0) crossed[middleOf[i]] = true
                }
                if (i == q.lastIndex) break
                i = min(i + stride, q.lastIndex)
            }
            if (hit) out.add(c)
        }
        return if (crossed.count { it } >= ceil(passes.count * CROSSING_SHARE)) out else emptyList()
    }

    private fun resample(path: List<Pt>, step: Double): List<Pt> {
        val out = ArrayList<Pt>()
        out.add(path[0])
        var px = path[0].x
        var py = path[0].y
        var carry = 0.0
        for (i in 1 until path.size) {
            val nx = path[i].x
            val ny = path[i].y
            var seg = hypot(nx - px, ny - py)
            while (carry + seg >= step) {
                val t = (step - carry) / seg
                px += (nx - px) * t
                py += (ny - py) * t
                out.add(Pt(px, py))
                seg = hypot(nx - px, ny - py)
                carry = 0.0
            }
            carry += seg
            px = nx
            py = ny
        }
        if (carry > 0.0) out.add(path.last())
        return out
    }

    private fun turnsOf(q: List<Pt>, dpPerUnit: Double): IntArray {
        val turns = ArrayList<Int>()
        turns.add(0)
        var anchor = 0
        var far = 0
        var farD = 0.0
        for (i in 1 until q.size) {
            val o = q[anchor]
            val f = q[far]
            val d = q[i].distanceTo(o) * dpPerUnit
            val along = if (far == anchor) d else ((q[i].x - o.x) * (f.x - o.x) + (q[i].y - o.y) * (f.y - o.y)) / f.distanceTo(o) * dpPerUnit
            // Only a pen still heading the pass's way carries its far end on; one coming back down
            // the next pass of a travelling zigzag can end up further away without going further.
            if (d >= farD && (farD < RETREAT_MIN_DP || along >= AHEAD_COS * d)) {
                far = i
                farD = d
                continue
            }
            if (farD - along < max(RETREAT_MIN_DP, RETREAT_FRAC * farD)) continue
            turns.add(far)
            anchor = far
            farD = 0.0
            for (j in anchor + 1..i) {
                val dj = q[j].distanceTo(q[anchor]) * dpPerUnit
                if (dj >= farD) {
                    far = j
                    farD = dj
                }
            }
        }
        if (turns.last() != q.lastIndex) turns.add(q.lastIndex)
        return turns.toIntArray()
    }

    private fun opening(q: List<Pt>, from: Int, at: Int, to: Int): Double {
        val off = max(1, (min(at - from, to - at) * OPENING_AT).roundToInt())
        val o = q[at]
        val a = q[at - off]
        val b = q[at + off]
        val ax = a.x - o.x
        val ay = a.y - o.y
        val bx = b.x - o.x
        val by = b.y - o.y
        val n = hypot(ax, ay) * hypot(bx, by)
        if (n <= 0.0) return 0.0
        return acos(((ax * bx + ay * by) / n).coerceIn(-1.0, 1.0)) * 180.0 / PI
    }
}
