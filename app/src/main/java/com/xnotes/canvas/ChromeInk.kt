package com.xnotes.canvas

import com.xnotes.core.model.Rgba

/**
 * The colour selection chrome takes over the paper under it. On paper that matches the theme it is
 * the accent; on light paper in a dark theme it deepens as the light theme deepens its accent, and
 * on dark paper in a light theme it lifts, so one line reads on any page without a second one.
 */
object ChromeInk {

    /** Brightest the chrome may be on light paper: the light theme's own cap on its accent. */
    const val LIGHT_PAPER_MAX = 0.35

    /** Dimmest the chrome may be on dark paper. */
    const val DARK_PAPER_MIN = 0.6

    fun luminance(c: Rgba): Double = (0.299 * c.r + 0.587 * c.g + 0.114 * c.b) / 255.0

    fun over(paper: Rgba, accent: Rgba, darkTheme: Boolean): Rgba {
        val lightPaper = luminance(paper) > 0.5
        return when {
            lightPaper != darkTheme -> accent
            lightPaper -> deepen(accent)
            else -> lift(accent)
        }
    }

    private fun deepen(c: Rgba): Rgba {
        val l = luminance(c)
        if (l <= LIGHT_PAPER_MAX) return c
        val k = LIGHT_PAPER_MAX / l
        return Rgba((c.r * k).toInt(), (c.g * k).toInt(), (c.b * k).toInt(), c.a)
    }

    private fun lift(c: Rgba): Rgba {
        val l = luminance(c)
        if (l >= DARK_PAPER_MIN) return c
        // Scaled up first, to keep the hue; what the top of the range stops, a mix toward white makes up.
        val k = if (l > 0.0) DARK_PAPER_MIN / l else 1.0
        val s = Rgba((c.r * k).toInt().coerceAtMost(255), (c.g * k).toInt().coerceAtMost(255), (c.b * k).toInt().coerceAtMost(255), c.a)
        val ls = luminance(s)
        if (ls >= DARK_PAPER_MIN) return s
        val t = (DARK_PAPER_MIN - ls) / (1.0 - ls)
        fun up(v: Int) = (v + (255 - v) * t + 0.5).toInt().coerceAtMost(255)
        return Rgba(up(s.r), up(s.g), up(s.b), c.a)
    }
}
