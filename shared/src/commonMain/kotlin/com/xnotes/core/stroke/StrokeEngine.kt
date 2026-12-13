package com.xnotes.core.stroke

import com.xnotes.core.util.degrees
import com.xnotes.core.util.radians
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

object StrokeEngine {
    const val ALPHA = 0.5

    const val MIN_TANGENT_LEN = 1e-6

    const val MIN_STEP = 1e-9

    const val MIN_DIRECTION = 0.1

    const val PRESSURE_CURVE_K = 8.0

    const val REFERENCE_SPACING = 1.5

    val SMOOTH_LEN = REFERENCE_SPACING * (1.0 - ALPHA) / ALPHA

    const val HEAD_LEN = 8.0

    const val OPEN_LEN = 8.0

    const val CLOSE_LEN = 8.0

    fun headLen(smoothScale: Double): Double = HEAD_LEN * max(smoothScale, 0.0)

    const val NIB_RATE_WIDTH = 6.0

    fun openLen(smoothScale: Double, baseWidth: Double): Double =
        max(OPEN_LEN * max(smoothScale, 0.0), OPEN_LEN / NIB_RATE_WIDTH * baseWidth)

    fun closeLen(smoothScale: Double, baseWidth: Double): Double =
        max(CLOSE_LEN * max(smoothScale, 0.0), CLOSE_LEN / NIB_RATE_WIDTH * baseWidth)

    const val REVERSAL_FROM_DEG = 120.0

    const val REVERSAL_FULL_DEG = 160.0

    const val REVERSAL_WAIT = 0.5

    const val REVERSAL_MIN_WAIT = 3.0

    private val REVERSAL_FROM_COS = kotlin.math.cos(radians(REVERSAL_FROM_DEG))

    fun reversalWait(smoothScale: Double, baseWidth: Double): Double =
        max(REVERSAL_MIN_WAIT * max(smoothScale, 0.0), REVERSAL_WAIT * baseWidth)

    const val DOT_DIR_Y = 1.5

    const val SPEED_HI = 0.6

    const val SPEED_WINDOW_MS = 25.0

    const val SPEED_FLOOR = 0.1

    const val DEFAULT_SPEED_SMOOTHING = 0.25

    const val SPEED_BLUR_REACH = 3.0

    const val TAPER_MIN_LEN = 8.0

    const val CAP_HOLD_SAMPLES = 4

    const val TAPER_TAIL = 0.01
    val TAPER_CURVE_K = 2.0 * ln((1.0 - TAPER_TAIL) / TAPER_TAIL)

    private fun holdEndPressure(p: DoubleArray) {
        val n = p.size
        val w = min(CAP_HOLD_SAMPLES, (n - 1) / 2)
        if (w < 1) return
        val headFloor = p[w]
        for (i in 0 until w) if (p[i] < headFloor) p[i] = headFloor
        val tailFloor = p[n - 1 - w]
        for (i in n - w until n) if (p[i] < tailFloor) p[i] = tailFloor
    }

    fun ema(values: DoubleArray, alpha: Double = ALPHA): DoubleArray {
        if (values.isEmpty()) return values
        val out = DoubleArray(values.size)
        out[0] = values[0]
        for (i in 1 until values.size) {
            out[i] = alpha * values[i] + (1 - alpha) * out[i - 1]
        }
        return out
    }

    fun ema(values: List<Double>, alpha: Double = ALPHA): List<Double> =
        ema(values.toDoubleArray(), alpha).asList()

    fun emaByArc(values: DoubleArray, steps: DoubleArray, lambda: Double): DoubleArray {
        if (values.isEmpty()) return values
        if (lambda <= 0.0) return values.copyOf() // no smoothing length: pass the samples through
        val out = DoubleArray(values.size)
        out[0] = values[0]
        for (i in 1 until values.size) {
            out[i] = emaStep(out[i - 1], values[i - 1], values[i], steps[i], lambda)
        }
        return out
    }

    internal fun emaStep(
        prevOut: Double,
        prevIn: Double,
        curIn: Double,
        d: Double,
        lambda: Double,
    ): Double {
        if (lambda <= 0.0) return curIn
        if (d <= MIN_STEP) return prevOut // the pen did not move: no arc to integrate over
        val decay = exp(-d / lambda)
        val slope = (curIn - prevIn) * lambda * (1.0 - decay) / d
        return decay * prevOut + curIn - decay * prevIn - slope
    }

    fun meanWidth(path: List<Sample>, baseWidth: Double, pressureEnabled: Boolean, m: Double): Double {
        if (!pressureEnabled || path.isEmpty()) return baseWidth
        fun w(s: Sample) = 2.0 * halfWidth(baseWidth, true, m, 0.0, s.pressure, 0.0)
        var sum = 0.0
        var length = 0.0
        for (i in 1 until path.size) {
            val d = hypot(path[i].x - path[i - 1].x, path[i].y - path[i - 1].y)
            sum += (w(path[i - 1]) + w(path[i])) / 2.0 * d
            length += d
        }
        return if (length > 0.0) sum / length else w(path.last())
    }

    fun halfWidth(
        baseWidth: Double,
        pressureEnabled: Boolean,
        m: Double,
        ds: Double,
        pressure: Double,
        ty: Double,
    ): Double {
        val pEff = if (pressureEnabled) logisticEase(pressure, PRESSURE_CURVE_K) else 1.0
        val wBase = baseWidth * (m + (1 - m) * pEff)
        val direction = max(1 + ds * ty, MIN_DIRECTION)
        return wBase * direction / 2.0
    }

    fun logisticEase(x: Double, k: Double): Double {
        if (k <= 0.0) return x
        val lo = 1.0 / (1.0 + exp(k * 0.5))
        val hi = 1.0 / (1.0 + exp(-k * 0.5))
        val raw = 1.0 / (1.0 + exp(-k * (x - 0.5)))
        return (raw - lo) / (hi - lo)
    }

    internal fun smoothstep(lo: Double, hi: Double, x: Double): Double {
        if (hi <= lo) return if (x >= hi) 1.0 else 0.0
        val t = ((x - lo) / (hi - lo)).coerceIn(0.0, 1.0)
        return t * t * (3 - 2 * t)
    }

    fun speedWidths(
        rawX: DoubleArray,
        rawY: DoubleArray,
        rawT: DoubleArray?,
        baseWidth: Double,
        speedStrength: Double,
        speedTop: Double,
        speedSmoothing: Double,
        speedScale: Double,
        smooth: Boolean,
        smoothScale: Double,
    ): DoubleArray {
        val n = rawX.size
        val steps = DoubleArray(n)
        for (i in 1 until n) steps[i] = hypot(rawX[i] - rawX[i - 1], rawY[i] - rawY[i - 1])
        val smoothLen = SMOOTH_LEN * max(smoothScale, 0.0)
        val sx = if (smooth) emaByArc(rawX, steps, smoothLen) else rawX
        val sy = if (smooth) emaByArc(rawY, steps, smoothLen) else rawY
        val path = DoubleArray(n)
        for (i in 1 until n) path[i] = path[i - 1] + hypot(sx[i] - sx[i - 1], sy[i] - sy[i - 1])
        return speedFactorsOver(rawT, steps, path, n, speedStrength, speedTop, speedSmoothing * baseWidth, speedScale)
    }

    internal fun speedFactorsOver(
        times: DoubleArray?,
        steps: DoubleArray,
        path: DoubleArray,
        n: Int,
        strength: Double,
        top: Double,
        sigma: Double,
        speedScale: Double,
    ): DoubleArray {
        val out = DoubleArray(n) { 1.0 }
        if (strength <= 0.0 || n < 2) return out
        val floor = floorSpeed(top, speedScale)
        val tau = DoubleArray(n)
        val cum = DoubleArray(n)
        for (i in 1 until n) {
            tau[i] = tau[i - 1] + movingStep(if (times == null) 0.0 else times[i] - times[i - 1], steps[i], floor)
            cum[i] = cum[i - 1] + steps[i]
        }
        val f = DoubleArray(n)
        val window = IntArray(2)
        for (i in 0 until n) f[i] = speedFactor(windowSpeed(tau, cum, n, i, window), strength, top, speedScale)
        val blur = IntArray(1)
        for (i in 0 until n) out[i] = blurAt(f, path, n, i, sigma, blur)
        return out
    }

    internal fun floorSpeed(top: Double, speedScale: Double): Double =
        if (speedScale > 0.0) SPEED_FLOOR * top / speedScale else 0.0

    internal fun movingStep(dt: Double, step: Double, floor: Double): Double {
        val t = max(dt, 0.0)
        return if (floor > 0.0) min(t, step / floor) else t
    }

    internal fun windowSpeed(tau: DoubleArray, cum: DoubleArray, n: Int, i: Int, cursor: IntArray): Double {
        val total = tau[n - 1]
        if (total <= 0.0) return 0.0
        var a = tau[i] - SPEED_WINDOW_MS
        var b = tau[i] + SPEED_WINDOW_MS
        if (a < 0.0) { b -= a; a = 0.0 }
        if (b > total) { a = max(a - (b - total), 0.0); b = total }
        if (b <= a) return 0.0
        return (arcAt(tau, cum, n, b, cursor, 1) - arcAt(tau, cum, n, a, cursor, 0)) / (b - a)
    }

    private fun arcAt(tau: DoubleArray, cum: DoubleArray, n: Int, x: Double, cursor: IntArray, end: Int): Double {
        var k = cursor[end]
        while (k < n - 1 && tau[k] < x) k++
        cursor[end] = k
        if (k == 0 || tau[k] < x) return cum[k]
        val t0 = tau[k - 1]
        val span = tau[k] - t0
        return if (span > 0.0) cum[k - 1] + (cum[k] - cum[k - 1]) * (x - t0) / span else cum[k]
    }

    internal fun speedFactor(v: Double, strength: Double, top: Double, speedScale: Double): Double =
        1.0 - strength * smoothstep(0.0, top, v * speedScale)

    internal fun blurAt(f: DoubleArray, path: DoubleArray, n: Int, i: Int, sigma: Double, cursor: IntArray): Double {
        if (sigma <= 0.0) return f[i]
        val reach = SPEED_BLUR_REACH * sigma
        val at = path[i]
        var lo = cursor[0]
        while (lo < i && path[lo] < at - reach) lo++
        cursor[0] = lo
        val inv = 1.0 / reach
        var num = 0.0
        var den = 0.0
        var j = lo
        while (j < n) {
            val d = path[j] - at
            if (d > reach) break
            val own = (if (j > 0) path[j] - path[j - 1] else 0.0) + (if (j < n - 1) path[j + 1] - path[j] else 0.0)
            val u = d * inv
            val q = 1.0 - u * u
            val w = q * q * q * own
            num += w * f[j]
            den += w
            j++
        }
        return if (den > 0.0) num / den else f[i]
    }

    fun taperFactors(
        cum: DoubleArray,
        taperMinFactor: Double,
        smoothScale: Double = 1.0,
    ): DoubleArray {
        val n = cum.size
        val out = DoubleArray(n) { 1.0 }
        if (n < 2) return out
        val total = cum[n - 1]
        if (total < TAPER_MIN_LEN * max(smoothScale, 0.0)) return out
        for (i in 0 until n) {
            // Fractional arc position: 1 at the head, easing to 0 at the tip. The whole stroke is
            // the taper; the tip bottoms out at taperMinFactor of full instead of a sharp point.
            val edge = (total - cum[i]) / total
            out[i] = taperMinFactor + (1.0 - taperMinFactor) * logisticEase(edge, TAPER_CURVE_K)
        }
        return out
    }

    private fun headDirection(
        sx: DoubleArray,
        sy: DoubleArray,
        cum: DoubleArray,
        headLen: Double,
        finished: Boolean,
    ): Pair<Double, Int> {
        val k = cum.indexOfFirst { it >= headLen }
        if (k < 0) return (if (finished) DOT_DIR_Y else -1.0) to cum.lastIndex
        val dx = sx[k] - sx[0]
        val dy = sy[k] - sy[0]
        val len = hypot(dx, dy)
        // A stroke that came back to where it started has no net direction to read, so take the safe
        // value rather than a heading made of rounding.
        return (if (len < MIN_TANGENT_LEN) -1.0 else dy / len) to k
    }

    private fun capTail(dir: DoubleArray, cum: DoubleArray, window: Double) {
        val n = dir.size
        val start = cum[n - 1] - window
        var i = 1
        while (i < n - 1 && cum[i] < start) i++
        var ceiling = dir[i - 1]
        val span = cum[i] - cum[i - 1]
        if (start > cum[i - 1] && span > MIN_STEP) {
            ceiling += (dir[i] - dir[i - 1]) * (start - cum[i - 1]) / span
        }
        for (j in i until n) {
            if (dir[j] > ceiling) dir[j] = ceiling else ceiling = dir[j]
        }
    }

    private fun nibDirection(
        rx: DoubleArray,
        ry: DoubleArray,
        rcum: DoubleArray,
        ty: DoubleArray,
        steps: DoubleArray,
        openLen: Double,
        closeLen: Double,
        wait: Double,
        seed: Double,
        holdUntil: Int,
    ): DoubleArray {
        val n = ty.size
        val out = DoubleArray(n)
        val scratch = DoubleArray(REVERSAL_SCRATCH)
        var d = seed
        for (i in 0 until n) {
            if (i <= holdUntil) {
                out[i] = seed
                continue
            }
            d = nibStep(d, ty[i], if (i == 0) 0.0 else steps[i], openLen, closeLen)
            d = backfill(d, rx, ry, rcum, n, i, wait, scratch)
            out[i] = d
        }
        return out
    }

    internal const val REVERSAL_SCRATCH = 6

    internal fun backfill(
        d: Double,
        rx: DoubleArray,
        ry: DoubleArray,
        rcum: DoubleArray,
        n: Int,
        i: Int,
        wait: Double,
        scratch: DoubleArray,
    ): Double {
        if (!reversalAt(rx, ry, rcum, n, i, wait, scratch)) return d
        val target = scratch[5]
        return if (target > d) d + scratch[4] * (target - d) else d
    }

    private fun reversalAt(
        rx: DoubleArray,
        ry: DoubleArray,
        rcum: DoubleArray,
        n: Int,
        i: Int,
        wait: Double,
        scratch: DoubleArray,
    ): Boolean {
        if (i < 1 || i + 1 >= n || wait <= 0.0 || rcum[n - 1] <= rcum[i + 1] + wait) return false
        val c = turnCos(rx, ry, rcum, n, i, wait, scratch)
        if (c > REVERSAL_FROM_COS) return false
        val inX = rx[i] - scratch[0]
        val inY = ry[i] - scratch[1]
        val outX = scratch[2] - rx[i]
        val outY = scratch[3] - ry[i]
        if (c > turnCos(rx, ry, rcum, n, i - 1, wait, scratch) || c >= turnCos(rx, ry, rcum, n, i + 1, wait, scratch)) return false
        var k = i + 1
        while (k < n && rcum[k] <= rcum[i] + wait) {
            if ((rx[k] - rx[k - 1]) * inX + (ry[k] - ry[k - 1]) * inY > 0.0) return false
            k++
        }
        scratch[4] = smoothstep(REVERSAL_FROM_DEG, REVERSAL_FULL_DEG, degrees(kotlin.math.acos(c.coerceIn(-1.0, 1.0))))
        scratch[5] = (outY / hypot(outX, outY)).coerceIn(-1.0, 1.0)
        return scratch[4] > 0.0
    }

    private fun turnCos(rx: DoubleArray, ry: DoubleArray, rcum: DoubleArray, n: Int, j: Int, wait: Double, scratch: DoubleArray): Double {
        if (j <= 0 || j >= n - 1 || rcum[j] - wait < 0.0 || rcum[j] + wait > rcum[n - 1]) return 1.0
        pointAt(rx, ry, rcum, n, rcum[j] - wait, scratch, 0)
        pointAt(rx, ry, rcum, n, rcum[j] + wait, scratch, 2)
        val ix = rx[j] - scratch[0]
        val iy = ry[j] - scratch[1]
        val ox = scratch[2] - rx[j]
        val oy = scratch[3] - ry[j]
        val li = hypot(ix, iy)
        val lo = hypot(ox, oy)
        if (li < MIN_TANGENT_LEN || lo < MIN_TANGENT_LEN) return 1.0
        return (ix * ox + iy * oy) / (li * lo)
    }

    private fun pointAt(x: DoubleArray, y: DoubleArray, cum: DoubleArray, n: Int, s: Double, out: DoubleArray, at: Int) {
        var lo = 0
        var hi = n - 1
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (cum[mid] < s) lo = mid + 1 else hi = mid
        }
        if (lo == 0) {
            out[at] = x[0]
            out[at + 1] = y[0]
            return
        }
        val span = cum[lo] - cum[lo - 1]
        val f = if (span > 0.0) (s - cum[lo - 1]) / span else 1.0
        out[at] = x[lo - 1] + (x[lo] - x[lo - 1]) * f
        out[at + 1] = y[lo - 1] + (y[lo] - y[lo - 1]) * f
    }

    internal fun nibStep(
        d: Double,
        target: Double,
        step: Double,
        openLen: Double,
        closeLen: Double,
    ): Double {
        val rate = if (target > d) openLen else closeLen
        val limit = if (rate > 0.0) step * 2.0 / rate else Double.MAX_VALUE
        return d + (target - d).coerceIn(-limit, limit)
    }

    internal fun headDirectionAt(
        sx: DoubleArray,
        sy: DoubleArray,
        k: Int,
    ): Double {
        val dx = sx[k] - sx[0]
        val dy = sy[k] - sy[0]
        val len = hypot(dx, dy)
        // A stroke that came back to where it started has no net direction to read, so take the safe
        // value rather than a heading made of rounding.
        return if (len < MIN_TANGENT_LEN) -1.0 else dy / len
    }

    internal fun heldPressureAt(p: DoubleArray, n: Int, i: Int): Double {
        val w = min(CAP_HOLD_SAMPLES, (n - 1) / 2)
        if (w < 1) return p[i]
        if (i < w) return max(p[i], p[w])
        if (i >= n - w) return max(p[i], p[n - 1 - w])
        return p[i]
    }

    fun build(
        samples: List<Sample>,
        baseWidth: Double,
        pressureEnabled: Boolean,
        m: Double,
        ds: Double,
        speedStrength: Double = 0.0,
        taperEnabled: Boolean = false,
        taperMinFactor: Double = 0.0,
        speedScale: Double = 1.0,
        smooth: Boolean = true,
        holdEnds: Boolean = false,
        finished: Boolean = true,
        smoothScale: Double = 1.0,
        speedTop: Double = SPEED_HI,
        speedSmoothing: Double = DEFAULT_SPEED_SMOOTHING,
    ): StrokeGeometry {
        val n = samples.size
        if (n == 0) return StrokeGeometry.EMPTY
        val rawX = DoubleArray(n)
        val rawY = DoubleArray(n)
        val rawP = DoubleArray(n)
        var timed = false
        var widths = true
        for (i in 0 until n) {
            val s = samples[i]
            rawX[i] = s.x
            rawY[i] = s.y
            rawP[i] = s.pressure
            if (s.t != 0.0) timed = true
            if (s.widthFactor <= 0.0) widths = false
        }
        val rawT = if (timed) DoubleArray(n) { samples[it].t } else null
        val rawF = if (widths) DoubleArray(n) { samples[it].widthFactor } else null
        return build(
            rawX, rawY, rawP, rawT, baseWidth, pressureEnabled, m, ds, speedStrength,
            taperEnabled, taperMinFactor, speedScale, smooth, holdEnds, finished, smoothScale,
            speedTop, speedSmoothing, rawF,
        )
    }

    fun build(
        rawX: DoubleArray,
        rawY: DoubleArray,
        rawP: DoubleArray,
        rawT: DoubleArray?,
        baseWidth: Double,
        pressureEnabled: Boolean,
        m: Double,
        ds: Double,
        speedStrength: Double = 0.0,
        taperEnabled: Boolean = false,
        taperMinFactor: Double = 0.0,
        speedScale: Double = 1.0,
        smooth: Boolean = true,
        holdEnds: Boolean = false,
        finished: Boolean = true,
        smoothScale: Double = 1.0,
        speedTop: Double = SPEED_HI,
        speedSmoothing: Double = DEFAULT_SPEED_SMOOTHING,
        rawF: DoubleArray? = null,
    ): StrokeGeometry {
        val n = rawX.size
        if (n == 0) return StrokeGeometry.EMPTY

        // Travel between consecutive samples: what the low-pass measures itself against, so the
        // smoothing is set by the path and not by how many samples describe it.
        val steps = DoubleArray(n)
        for (i in 1 until n) steps[i] = hypot(rawX[i] - rawX[i - 1], rawY[i] - rawY[i - 1])
        val smoothLen = SMOOTH_LEN * max(smoothScale, 0.0)

        // 2. Smooth each channel independently. Straight-line strokes skip the position low-pass
        //    so the ribbon spans the raw samples exactly (EMA would pull a 2-point line's far end
        //    toward the midpoint, leaving it short of the pointer).
        val sx = if (smooth) emaByArc(rawX, steps, smoothLen) else rawX
        val sy = if (smooth) emaByArc(rawY, steps, smoothLen) else rawY
        // The pens that hold their ends (pen, highlighter) land and lift light, so the swept end
        // disc would shrink to a thin tip; hold the body width out to each end so it meets the line
        // at full width. The other ribbon pens take their ends at the raw pressure.
        val sp = emaByArc(rawP, steps, smoothLen)
        if (holdEnds && pressureEnabled) holdEndPressure(sp)

        fun hw(i: Int, ty: Double) = halfWidth(baseWidth, pressureEnabled, m, ds, sp[i], ty)

        // 3. Single sample -> a filled dot: one swept disc at the pure-pressure half-width. A
        //    finished calligraphy tap takes the dot width (past the broad face) so it stays visible.
        if (n == 1) {
            val h = hw(0, if (finished && ds > 0.0) DOT_DIR_Y else 0.0)
            return StrokeGeometry(
                floatArrayOf(sx[0].toFloat(), sy[0].toFloat()),
                floatArrayOf(h.toFloat()),
            )
        }

        // 4. Per-point unit tangent via finite differences.
        var lastTx = 1.0
        var lastTy = 0.0
        val tx = DoubleArray(n)
        val ty = DoubleArray(n)
        for (i in 0 until n) {
            val dx: Double
            val dy: Double
            when (i) {
                0 -> { dx = sx[1] - sx[0]; dy = sy[1] - sy[0] }
                n - 1 -> { dx = sx[i] - sx[i - 1]; dy = sy[i] - sy[i - 1] }
                else -> { dx = sx[i + 1] - sx[i - 1]; dy = sy[i + 1] - sy[i - 1] }
            }
            val len = hypot(dx, dy)
            if (len < MIN_TANGENT_LEN) {
                tx[i] = lastTx
                ty[i] = lastTy
            } else {
                tx[i] = dx / len
                ty[i] = dy / len
                lastTx = tx[i]
                lastTy = ty[i]
            }
        }

        // Travel along the smoothed centreline and its running total: the path the ink follows, and
        // what every arc-length rule below is measured in. Only the nib, the taper and the speed blur read it.
        val speedOn = speedStrength > 0.0 && (rawF != null || rawT != null)
        val needArc = ds > 0.0 || taperEnabled || (speedOn && rawF == null)
        val dirSteps = DoubleArray(if (needArc) n else 0)
        val cum = DoubleArray(dirSteps.size)
        if (needArc) {
            for (i in 1 until n) {
                dirSteps[i] = hypot(sx[i] - sx[i - 1], sy[i] - sy[i - 1])
                cum[i] = cum[i - 1] + dirSteps[i]
            }
        }

        // Optional width multipliers: speed thins fast travel, taper points the ends. Neither pen is
        // the common one, so the arrays are built only for the strokes that use them.
        val sf = when {
            !speedOn -> null
            rawF != null -> rawF
            else -> speedFactorsOver(rawT, steps, cum, n, speedStrength, speedTop, speedSmoothing * baseWidth, speedScale)
        }
        val tf = if (taperEnabled) taperFactors(cum, taperMinFactor, smoothScale) else null

        // Calligraphy: the tangent-y that sets nib width, in three pieces. The head is decided once
        // over the first HEAD_LEN of travel and pinned flat across it (a pen-down jitter loses to the
        // run that follows it, and a finished stroke too short to fill the window is a dot). The body
        // is a slew limiter capping how fast the width may change per px travelled, OPEN_LEN to widen
        // and CLOSE_LEN to thin, so a stray sample only buys its own fraction of the range. The tail
        // is the head's mirror at pen-up: over the last HEAD_LEN the nib may thin but not widen,
        // since a lift-off skid ends before it can hold. Only a reversal looks ahead: a thin run turning
        // back into a thick one waits for the new stroke to hold, then starts it thick at the turn.
        // Nothing reads time. Orientation still follows the true tangent; only the width
        // magnitude is held back. A no-op when ds = 0.
        val dirY = if (ds > 0.0) {
            val window = headLen(smoothScale)
            val (head, holdUntil) = headDirection(sx, sy, cum, window, finished)
            val rcum = DoubleArray(n)
            for (i in 1 until n) rcum[i] = rcum[i - 1] + steps[i]
            val d = nibDirection(
                rawX, rawY, rcum, ty, dirSteps, openLen(smoothScale, baseWidth), closeLen(smoothScale, baseWidth),
                reversalWait(smoothScale, baseWidth), head, holdUntil,
            )
            if (finished) capTail(d, cum, window)
            d
        } else null

        // 5–8. Half-widths, normals, and the two ribbon edges, packed straight into the output.
        // No separate end caps: the swept brush disc at each sample (the head and tail included)
        // already rounds every end and join, so [holdEnds] only shapes the end half-widths.
        val centerline = FloatArray(2 * n)
        val halfWidths = FloatArray(n)
        val leftRail = FloatArray(2 * n)
        val rightRail = FloatArray(2 * n)
        for (i in 0 until n) {
            // Clamped to [-1, DOT_DIR_Y], not to [-1, 1]: a dot is 1.5 on purpose, past the broad
            // face, so a cap at 1.0 would quietly shrink every tap.
            val dir = if (dirY != null) dirY[i].coerceIn(-1.0, DOT_DIR_Y) else ty[i]
            var h = hw(i, dir)
            if (sf != null) h *= sf[i]
            if (tf != null) h *= tf[i]
            writePoint(centerline, halfWidths, leftRail, rightRail, i, sx[i], sy[i], tx[i], ty[i], h)
        }
        return StrokeGeometry(centerline, halfWidths, leftRail, rightRail)
    }

    internal fun writePoint(
        centerline: FloatArray,
        halfWidths: FloatArray,
        leftRail: FloatArray,
        rightRail: FloatArray,
        i: Int,
        x: Double,
        y: Double,
        tx: Double,
        ty: Double,
        h: Double,
    ) {
        halfWidths[i] = h.toFloat()
        centerline[2 * i] = x.toFloat()
        centerline[2 * i + 1] = y.toFloat()
        val nx = -ty // tangent rotated 90°, already unit length
        val ny = tx
        leftRail[2 * i] = (x - nx * h).toFloat()
        leftRail[2 * i + 1] = (y - ny * h).toFloat()
        rightRail[2 * i] = (x + nx * h).toFloat()
        rightRail[2 * i + 1] = (y + ny * h).toFloat()
    }
}
