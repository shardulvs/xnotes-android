package com.xnotes.core.stroke

import kotlin.concurrent.Volatile
import com.xnotes.core.geometry.Rect
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

class WetRibbon(
    private val baseWidth: Double,
    private val pressureEnabled: Boolean,
    private val m: Double,
    private val ds: Double,
    private val speedStrength: Double,
    private val speedScale: Double,
    private val smooth: Boolean,
    private val holdEnds: Boolean,
    private val smoothScale: Double,
    private val speedTop: Double = StrokeEngine.SPEED_HI,
    speedSmoothing: Double = StrokeEngine.DEFAULT_SPEED_SMOOTHING,
) : RibbonPoints {
    override var pointCount = 0
        private set

    var settledCount = 0
        private set

    private var sx = EMPTY_D
    private var sy = EMPTY_D
    private var sp = EMPTY_D
    private var tx = EMPTY_D
    private var ty = EMPTY_D

    private var times = EMPTY_D
    private var rawCum = EMPTY_D
    private var tau = EMPTY_D

    private var rawX = EMPTY_D
    private var rawY = EMPTY_D

    private var pathArc = EMPTY_D
    private var fSpeed = EMPTY_D

    private var fFinal = 0

    private var nib = EMPTY_D

    private var centerline = EMPTY_F
    private var halfWidths = EMPTY_F
    private var leftRail = EMPTY_F
    private var rightRail = EMPTY_F

    private var lastRawX = 0.0
    private var lastRawY = 0.0
    private var lastRawP = 0.0

    private var arc = 0.0

    private val smoothLen = StrokeEngine.SMOOTH_LEN * max(smoothScale, 0.0)
    private val headLen = StrokeEngine.headLen(smoothScale)
    private val openLen = StrokeEngine.openLen(smoothScale, baseWidth)
    private val closeLen = StrokeEngine.closeLen(smoothScale, baseWidth)
    private val reversalWait = StrokeEngine.reversalWait(smoothScale, baseWidth)
    private val turnScratch = DoubleArray(StrokeEngine.REVERSAL_SCRATCH)

    private var tanDone = 0
    private var carryTx = 1.0
    private var carryTy = 0.0

    private var headK = -1
    private var headDir = -1.0
    private var nibValue = 0.0
    private var nibDone = 0

    private val speedCursor = IntArray(2)
    private val speedScratch = IntArray(2)
    private val blurCursor = IntArray(1)
    private val blurScratch = IntArray(1)

    private val floor = StrokeEngine.floorSpeed(speedTop, speedScale)
    private val sigma = speedSmoothing * baseWidth

    private var minX = Double.POSITIVE_INFINITY
    private var minY = Double.POSITIVE_INFINITY
    private var maxX = Double.NEGATIVE_INFINITY
    private var maxY = Double.NEGATIVE_INFINITY

    @Volatile
    private var snapshot: StrokeGeometry? = null

    private val timed = speedStrength > 0.0

    override fun cx(i: Int): Double = centerline[2 * i].toDouble()
    override fun cy(i: Int): Double = centerline[2 * i + 1].toDouble()
    override fun hw(i: Int): Double = halfWidths[i].toDouble()

    fun centerlineArray(): FloatArray = centerline

    fun halfWidthArray(): FloatArray = halfWidths

    override fun leftX(i: Int): Double = leftRail[2 * i].toDouble()
    override fun leftY(i: Int): Double = leftRail[2 * i + 1].toDouble()
    override fun rightX(i: Int): Double = rightRail[2 * i].toDouble()
    override fun rightY(i: Int): Double = rightRail[2 * i + 1].toDouble()

    override val hasRails get() = pointCount >= 2

    fun geometry(): StrokeGeometry {
        snapshot?.let { return it }
        val n = pointCount
        if (n == 0) return StrokeGeometry.EMPTY.also { snapshot = it }
        val c = centerline.copyOf(2 * n)
        val h = halfWidths.copyOf(n)
        // A single sample is a dot: one swept disc, no rails, exactly as the batch build returns it.
        val g = if (n == 1) {
            StrokeGeometry(c, h)
        } else {
            StrokeGeometry(c, h, leftRail.copyOf(2 * n), rightRail.copyOf(2 * n))
        }
        return g.also { snapshot = it }
    }

    fun bounds(): Rect {
        if (pointCount == 0) return Rect(0.0, 0.0, 0.0, 0.0)
        var lo0 = minX
        var lo1 = minY
        var hi0 = maxX
        var hi1 = maxY
        for (i in settledCount until pointCount) {
            val x = cx(i)
            val y = cy(i)
            val r = hw(i)
            if (x - r < lo0) lo0 = x - r
            if (x + r > hi0) hi0 = x + r
            if (y - r < lo1) lo1 = y - r
            if (y + r > hi1) hi1 = y + r
        }
        return Rect(lo0, lo1, hi0 - lo0, hi1 - lo1)
    }

    fun append(x: Double, y: Double, pressure: Double, t: Double) {
        dropTip()
        grow(x, y, pressure, t)
    }

    private var tipped = false

    private val kept = Kept()

    private class Kept {
        var count = 0
        var settled = 0
        var lastX = 0.0
        var lastY = 0.0
        var lastP = 0.0
        var arc = 0.0
        var tanDone = 0
        var carryTx = 0.0
        var carryTy = 0.0
        var headK = 0
        var headDir = 0.0
        var nibValue = 0.0
        var nibDone = 0
        var fFinal = 0
        var speed0 = 0
        var speed1 = 0
        var blur = 0
        var minX = 0.0
        var minY = 0.0
        var maxX = 0.0
        var maxY = 0.0
    }

    fun setTip(x: Double, y: Double, pressure: Double, t: Double) {
        if (pointCount == 0) return
        dropTip()
        keep()
        grow(x, y, pressure, t)
        tipped = true
        settledCount = kept.settled
        minX = kept.minX
        minY = kept.minY
        maxX = kept.maxX
        maxY = kept.maxY
    }

    fun clearTip() {
        if (!tipped) return
        dropTip()
        extendTangents()
        extendNib()
        rebuildTail()
    }

    private fun dropTip() {
        if (!tipped) return
        tipped = false
        val k = kept
        pointCount = k.count
        settledCount = k.settled
        lastRawX = k.lastX
        lastRawY = k.lastY
        lastRawP = k.lastP
        arc = k.arc
        tanDone = k.tanDone
        carryTx = k.carryTx
        carryTy = k.carryTy
        headK = k.headK
        headDir = k.headDir
        nibValue = k.nibValue
        nibDone = k.nibDone
        fFinal = k.fFinal
        speedCursor[0] = k.speed0
        speedCursor[1] = k.speed1
        blurCursor[0] = k.blur
        minX = k.minX
        minY = k.minY
        maxX = k.maxX
        maxY = k.maxY
        snapshot = null
    }

    private fun keep() {
        val k = kept
        k.count = pointCount
        k.settled = settledCount
        k.lastX = lastRawX
        k.lastY = lastRawY
        k.lastP = lastRawP
        k.arc = arc
        k.tanDone = tanDone
        k.carryTx = carryTx
        k.carryTy = carryTy
        k.headK = headK
        k.headDir = headDir
        k.nibValue = nibValue
        k.nibDone = nibDone
        k.fFinal = fFinal
        k.speed0 = speedCursor[0]
        k.speed1 = speedCursor[1]
        k.blur = blurCursor[0]
        k.minX = minX
        k.minY = minY
        k.maxX = maxX
        k.maxY = maxY
    }

    private fun grow(x: Double, y: Double, pressure: Double, t: Double) {
        val i = pointCount
        ensure(i + 1)
        val step = if (i == 0) 0.0 else hypot(x - lastRawX, y - lastRawY)
        if (i == 0) {
            sx[0] = x
            sy[0] = y
            sp[0] = pressure
            if (timed) {
                times[0] = t
                tau[0] = 0.0
            }
            if (timed || ds > 0.0) {
                rawCum[0] = 0.0
                pathArc[0] = 0.0
            }
            if (ds > 0.0) {
                rawX[0] = x
                rawY[0] = y
            }
        } else {
            sx[i] = if (smooth) StrokeEngine.emaStep(sx[i - 1], lastRawX, x, step, smoothLen) else x
            sy[i] = if (smooth) StrokeEngine.emaStep(sy[i - 1], lastRawY, y, step, smoothLen) else y
            sp[i] = StrokeEngine.emaStep(sp[i - 1], lastRawP, pressure, step, smoothLen)
            arc += hypot(sx[i] - sx[i - 1], sy[i] - sy[i - 1])
            if (timed) {
                times[i] = t
                tau[i] = tau[i - 1] + StrokeEngine.movingStep(t - times[i - 1], step, floor)
            }
            if (timed || ds > 0.0) {
                rawCum[i] = rawCum[i - 1] + step
                pathArc[i] = arc
            }
            if (ds > 0.0) {
                rawX[i] = x
                rawY[i] = y
            }
        }
        lastRawX = x
        lastRawY = y
        lastRawP = pressure
        pointCount = i + 1
        snapshot = null

        extendTangents()
        freezeHeadIfFilled()
        extendNib()
        rebuildTail()
    }

    private fun extendTangents() {
        val n = pointCount
        if (n < 2) return
        var lx = carryTx
        var ly = carryTy
        for (i in tanDone until n) {
            val dx: Double
            val dy: Double
            when (i) {
                0 -> { dx = sx[1] - sx[0]; dy = sy[1] - sy[0] }
                n - 1 -> { dx = sx[i] - sx[i - 1]; dy = sy[i] - sy[i - 1] }
                else -> { dx = sx[i + 1] - sx[i - 1]; dy = sy[i + 1] - sy[i - 1] }
            }
            val len = hypot(dx, dy)
            if (len < StrokeEngine.MIN_TANGENT_LEN) {
                tx[i] = lx
                ty[i] = ly
            } else {
                tx[i] = dx / len
                ty[i] = dy / len
                lx = tx[i]
                ly = ty[i]
            }
            if (i == n - 2) {
                carryTx = lx
                carryTy = ly
            }
        }
        tanDone = n - 1
    }

    private fun freezeHeadIfFilled() {
        if (ds <= 0.0 || headK >= 0) return
        if (arc < headLen) return
        val k = pointCount - 1
        headK = k
        headDir = StrokeEngine.headDirectionAt(sx, sy, k)
        for (i in 0..k) nib[i] = headDir
        nibValue = headDir
        nibDone = k + 1
    }

    private fun extendNib() {
        if (ds <= 0.0 || headK < 0) return
        val n = pointCount
        // A point's nib is final once no reversal at or before it can still be confirmed or ruled out.
        var f = nibDone
        while (f + 1 < n && rawCum[n - 1] > rawCum[f + 1] + reversalWait) f++
        var d = nibValue
        for (i in nibDone until n) {
            if (i == f) nibValue = d
            d = StrokeEngine.nibStep(d, ty[i], stepAlong(i), openLen, closeLen)
            d = StrokeEngine.backfill(d, rawX, rawY, rawCum, n, i, reversalWait, turnScratch)
            nib[i] = d
        }
        nibDone = f
    }

    private fun stepAlong(i: Int): Double =
        if (i == 0) 0.0 else hypot(sx[i] - sx[i - 1], sy[i] - sy[i - 1])

    private fun rebuildTail() {
        val n = pointCount
        val from = settledCount
        if (timed) refreshSpeed(n)
        val target = settleTarget()

        val held = holdEnds && pressureEnabled
        blurScratch[0] = blurCursor[0]
        for (i in from until n) {
            if (i == target) blurCursor[0] = blurScratch[0]
            // A lone sample is a dot: no tangent, no nib, and the pure-pressure half-width.
            val dir = when {
                n == 1 -> 0.0
                ds <= 0.0 -> ty[i]
                headK < 0 -> -1.0
                else -> nib[i].coerceIn(-1.0, StrokeEngine.DOT_DIR_Y)
            }
            val pressure = if (held) StrokeEngine.heldPressureAt(sp, n, i) else sp[i]
            var h = StrokeEngine.halfWidth(baseWidth, pressureEnabled, m, ds, pressure, dir)
            if (timed) h *= StrokeEngine.blurAt(fSpeed, pathArc, n, i, sigma, blurScratch)
            if (n == 1) {
                halfWidths[0] = h.toFloat()
                centerline[0] = sx[0].toFloat()
                centerline[1] = sy[0].toFloat()
            } else {
                StrokeEngine.writePoint(
                    centerline, halfWidths, leftRail, rightRail, i, sx[i], sy[i], tx[i], ty[i], h,
                )
            }
        }
        for (i in from until target) {
            val x = cx(i)
            val y = cy(i)
            val r = hw(i)
            if (x - r < minX) minX = x - r
            if (x + r > maxX) maxX = x + r
            if (y - r < minY) minY = y - r
            if (y + r > maxY) maxY = y + r
        }
        settledCount = target
    }

    private fun refreshSpeed(n: Int) {
        val tauN = tau[n - 1]
        var jf = fFinal
        if (tauN > 2.0 * StrokeEngine.SPEED_WINDOW_MS) {
            while (jf < n - 1 && tau[jf] < tauN - StrokeEngine.SPEED_WINDOW_MS) jf++
        }
        speedScratch[0] = speedCursor[0]
        speedScratch[1] = speedCursor[1]
        for (j in fFinal until n) {
            if (j == jf) {
                speedCursor[0] = speedScratch[0]
                speedCursor[1] = speedScratch[1]
            }
            val v = StrokeEngine.windowSpeed(tau, rawCum, n, j, speedScratch)
            fSpeed[j] = StrokeEngine.speedFactor(v, speedStrength, speedTop, speedScale)
        }
        fFinal = jf
    }

    private fun settleTarget(): Int {
        val n = pointCount
        if (n < 2) return 0
        // The newest point's tangent is one-sided, and the next sample will rewrite it.
        var s = n - 1
        if (holdEnds && pressureEnabled) {
            // The hold's window is min(CAP_HOLD_SAMPLES, (n-1)/2) wide at each end, so until it
            // reaches full width the head it covers is still moving too.
            if (n < 2 * StrokeEngine.CAP_HOLD_SAMPLES + 1) return 0
            s = min(s, n - StrokeEngine.CAP_HOLD_SAMPLES)
        }
        // Calligraphy pins every point to the head until the head exists, then rewrites them once.
        if (ds > 0.0 && headK < 0) return 0
        if (ds > 0.0) s = min(s, nibDone)
        if (timed) {
            // The head's window is clamped to the stroke's first span, so nothing is final until that span is past.
            if (tau[n - 1] <= 2.0 * StrokeEngine.SPEED_WINDOW_MS) return 0
            // A point is final once its blur reaches no speed factor that can still change.
            var k = settledCount
            if (sigma > 0.0) {
                val edge = pathArc[fFinal]
                val reach = StrokeEngine.SPEED_BLUR_REACH * sigma
                while (k < n && pathArc[k] + reach < edge) k++
            } else {
                k = max(k, fFinal)
            }
            s = min(s, k)
        }
        return max(s, 0)
    }

    private fun ensure(capacity: Int) {
        if (sx.size >= capacity) return
        var c = if (sx.isEmpty()) INITIAL_CAPACITY else sx.size
        while (c < capacity) c *= 2
        sx = sx.copyOf(c)
        sy = sy.copyOf(c)
        sp = sp.copyOf(c)
        tx = tx.copyOf(c)
        ty = ty.copyOf(c)
        if (timed) {
            times = times.copyOf(c)
            tau = tau.copyOf(c)
            fSpeed = fSpeed.copyOf(c)
        }
        if (timed || ds > 0.0) {
            rawCum = rawCum.copyOf(c)
            pathArc = pathArc.copyOf(c)
        }
        if (ds > 0.0) {
            rawX = rawX.copyOf(c)
            rawY = rawY.copyOf(c)
        }
        if (ds > 0.0) nib = nib.copyOf(c)
        centerline = centerline.copyOf(2 * c)
        halfWidths = halfWidths.copyOf(c)
        leftRail = leftRail.copyOf(2 * c)
        rightRail = rightRail.copyOf(2 * c)
    }

    companion object {
        private val EMPTY_D = DoubleArray(0)
        private val EMPTY_F = FloatArray(0)

        private const val INITIAL_CAPACITY = 64

        fun supports(taperEnabled: Boolean, straight: Boolean): Boolean = !taperEnabled && !straight
    }
}
