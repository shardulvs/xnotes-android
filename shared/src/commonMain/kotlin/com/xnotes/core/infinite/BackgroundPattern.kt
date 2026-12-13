package com.xnotes.core.infinite

object BackgroundPattern {

    const val MIN_PERIOD_PX = 24.0

    const val LINE_WIDTH_PX = 1.0

    const val DOT_RADIUS_PX = 1.4

    private const val MAX_STEPS = 64

    data class Resolved(
        val periodPx: Double,
        val phaseXPx: Double,
        val phaseYPx: Double,
        val subPeriodPx: Double,
        val subPhaseXPx: Double,
        val subPhaseYPx: Double,
        val subdivisionAlpha: Double,
    )

    fun targetPeriodPx(spacing: Double): Double =
        if (spacing.isFinite() && spacing > 0.0) spacing.coerceAtLeast(MIN_PERIOD_PX) else MIN_PERIOD_PX

    fun levelMultiplier(spacing: Double, zoom: Double): Double {
        if (!spacing.isFinite() || spacing <= 0.0 || !zoom.isFinite() || zoom <= 0.0) return 1.0
        val base = spacing * zoom
        if (!base.isFinite() || base <= 0.0) return 1.0
        val target = targetPeriodPx(spacing)
        var k = 1.0
        var steps = 0
        while (base * k < target && steps < MAX_STEPS) {
            k *= 2.0
            steps++
        }
        while (base * (k / 2.0) >= target && steps < MAX_STEPS) {
            k /= 2.0
            steps++
        }
        return k
    }

    fun phase(scroll: Double, period: Double): Double {
        if (!period.isFinite() || period <= 0.0 || !scroll.isFinite()) return 0.0
        val m = scroll % period
        return if (m < 0.0) m + period else m
    }

    fun subdivisionAlpha(periodPx: Double, targetPx: Double): Double {
        if (!periodPx.isFinite() || !targetPx.isFinite() || targetPx <= 0.0) return 0.0
        return ((periodPx - targetPx) / targetPx).coerceIn(0.0, 1.0)
    }

    fun resolve(background: CanvasBackground, viewport: CanvasViewport): Resolved =
        resolve(background, viewport.zoom, viewport.scrollX, viewport.scrollY)

    fun resolve(background: CanvasBackground, zoom: Double, scrollX: Double, scrollY: Double): Resolved {
        val spacing = background.clampedSpacing
        val contentPeriod = spacing * levelMultiplier(spacing, zoom)
        val subContentPeriod = contentPeriod / 2.0
        val periodPx = contentPeriod * zoom
        return Resolved(
            periodPx = periodPx,
            phaseXPx = phase(scrollX, contentPeriod) * zoom,
            phaseYPx = phase(scrollY, contentPeriod) * zoom,
            subPeriodPx = periodPx / 2.0,
            subPhaseXPx = phase(scrollX, subContentPeriod) * zoom,
            subPhaseYPx = phase(scrollY, subContentPeriod) * zoom,
            subdivisionAlpha = subdivisionAlpha(periodPx, targetPeriodPx(spacing)),
        )
    }

    fun distanceToLine(x: Double, periodPx: Double, phasePx: Double): Double {
        if (!(periodPx > 0.0)) return Double.MAX_VALUE
        var q = (x + phasePx) % periodPx
        if (q < 0.0) q += periodPx
        return minOf(q, periodPx - q)
    }
}
