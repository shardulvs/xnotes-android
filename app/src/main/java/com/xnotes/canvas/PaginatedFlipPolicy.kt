package com.xnotes.canvas

import kotlin.math.abs
import kotlin.math.max

internal object PaginatedFlipPolicy {
    const val MIN_PULL_DP = 75.0
    const val VIEWPORT_FRACTION = 0.09
    private const val FAST_PULL_FRACTION = 0.55
    private const val FAST_FLICK_DP_PER_SECOND = 850.0
    private const val REVERSE_VETO_DP_PER_SECOND = 170.0
    const val RELEASE_MOTION_MAX_AGE_MS = 180L
    const val ADD_PAGE_VIEWPORT_FRACTION = 0.22

    fun addPageThreshold(viewportWidthPx: Int, density: Double): Double =
        max(threshold(viewportWidthPx, density), viewportWidthPx * ADD_PAGE_VIEWPORT_FRACTION)

    fun threshold(viewportWidthPx: Int, density: Double, zoom: Double = 1.0): Double {
        val zoomFactor = 1.0 + ((zoom - 1.25) / 1.25).coerceIn(0.0, 1.0) * 0.20
        return max(MIN_PULL_DP * density.coerceAtLeast(1.0), viewportWidthPx * VIEWPORT_FRACTION) * zoomFactor
    }

    fun shouldCommitOnRelease(
        pullPx: Double,
        viewportWidthPx: Int,
        density: Double,
        fingerVelocityX: Double,
        fingerVelocityY: Double,
        zoom: Double = 1.0,
    ): Boolean {
        val scale = density.coerceAtLeast(1.0)
        val clearlyReversing = fingerVelocityX * pullPx > 0.0 &&
            abs(fingerVelocityX) >= REVERSE_VETO_DP_PER_SECOND * scale
        val predominantlyVertical = abs(fingerVelocityY) >= 170.0 * scale &&
            abs(fingerVelocityY) > abs(fingerVelocityX) * 1.2
        if (clearlyReversing || predominantlyVertical) return false
        return shouldFlip(pullPx, viewportWidthPx, density, fingerVelocityX, fingerVelocityY, zoom)
    }

    fun shouldFlip(
        pullPx: Double,
        viewportWidthPx: Int,
        density: Double,
        fingerVelocityX: Double = 0.0,
        fingerVelocityY: Double = 0.0,
        zoom: Double = 1.0,
    ): Boolean {
        val normal = threshold(viewportWidthPx, density, zoom)
        if (abs(pullPx) >= normal) return true
        // Pull direction is the opposite of the finger velocity. Require horizontal
        // dominance and enough actual edge travel so a fast pan never flips unexpectedly.
        val outward = pullPx * fingerVelocityX < 0.0
        val horizontalFlick = abs(fingerVelocityX) >= FAST_FLICK_DP_PER_SECOND * density.coerceAtLeast(1.0) &&
            abs(fingerVelocityX) > abs(fingerVelocityY) * 1.5
        return outward && horizontalFlick && abs(pullPx) >= normal * FAST_PULL_FRACTION
    }

    fun retract(pull: Double, dx: Double, gain: Double): Pair<Double, Double> {
        val relaxed = pull + dx * gain
        return if (relaxed * pull <= 0.0) 0.0 to dx + pull / gain else relaxed to 0.0
    }
}
