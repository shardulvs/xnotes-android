package com.xnotes.core.infinite

object Lod {

    val TOLERANCES = doubleArrayOf(0.0, 0.6, 2.5, 10.0)

    val LEVELS: Int get() = TOLERANCES.size

    const val SCREEN_ERROR_PX = 0.5

    fun levelFor(zoom: Double): Int {
        if (!zoom.isFinite() || zoom <= 0.0) return 0
        var level = 0
        for (i in 1 until TOLERANCES.size) {
            if (TOLERANCES[i] * zoom <= SCREEN_ERROR_PX) level = i else break
        }
        return level
    }

    fun toleranceFor(level: Int): Double = TOLERANCES[level.coerceIn(0, TOLERANCES.lastIndex)]

    fun maxZoomFor(level: Int): Double {
        val tol = toleranceFor(level)
        return if (tol <= 0.0) Double.POSITIVE_INFINITY else SCREEN_ERROR_PX / tol
    }

    fun clampedScreenWidth(contentWidth: Double, zoom: Double): Double =
        maxOf(contentWidth * zoom, MIN_SCREEN_WIDTH_PX)

    fun subPixelAlpha(contentWidth: Double, zoom: Double): Double {
        val trueWidth = contentWidth * zoom
        if (!trueWidth.isFinite() || trueWidth >= MIN_SCREEN_WIDTH_PX) return 1.0
        if (trueWidth <= 0.0) return 0.0
        return trueWidth / MIN_SCREEN_WIDTH_PX
    }

    const val MIN_SCREEN_WIDTH_PX = 1.0
}
