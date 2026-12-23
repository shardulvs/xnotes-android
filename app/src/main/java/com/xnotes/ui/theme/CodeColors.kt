package com.xnotes.ui.theme

import com.xnotes.core.model.Rgba
import com.xnotes.vendor.materialcolor.hct.Hct
import java.util.concurrent.ConcurrentHashMap

/**
 * A colour code as the light or the dark themes draw it. The pick itself is never altered: it fills
 * folders and dots as it was chosen, and the rest is what holds it on white or on black.
 */
data class CodeColors(
    /** The pick, as it was chosen. */
    val fill: Rgba,
    /** The pick brought far enough from the page to show as a line: a folder's outline, a dot's ring, a tile's edge. */
    val edge: Rgba,
    /** The faint surface of a folder's chip, which its name is read on. */
    val wash: Rgba,
    /** The line around a [wash]. */
    val outline: Rgba,
) {
    companion object {
        /** The hues that turn olive as they darken, and the one they lean to instead: gold. */
        private val YELLOWS = 90.0..111.0
        private const val GOLD = 80.0

        private val known = ConcurrentHashMap<Pair<Rgba, Boolean>, CodeColors>()

        /** [pick]'s colours in the [dark] themes or the light one, worked out once for each. */
        fun of(pick: Rgba, dark: Boolean): CodeColors = known.getOrPut(pick to dark) { derive(pick, dark) }

        private fun derive(pick: Rgba, dark: Boolean): CodeColors {
            val hct = Hct.fromInt(pick.copy(a = 255).toArgb())
            val chroma = MaterialColors.seedChroma(pick)
            val deepHue = if (hct.hue in YELLOWS && chroma > 8.0) GOLD else hct.hue
            fun shade(hue: Double, tone: Double, maxChroma: Double = chroma) =
                Rgba.fromArgb(Hct.from(hue, minOf(chroma, maxChroma), tone).toInt())
            return if (dark) CodeColors(
                fill = pick,
                edge = if (hct.tone >= 55.0) pick else shade(hct.hue, 55.0),
                wash = shade(deepHue, 15.0, 20.0),
                outline = shade(deepHue, 42.0, 40.0),
            ) else CodeColors(
                fill = pick,
                edge = if (hct.tone <= 57.0) pick else shade(deepHue, 57.0),
                wash = shade(hct.hue, 95.0, 13.0),
                outline = shade(deepHue, 76.0, 36.0),
            )
        }
    }
}

/** [pick] as this theme draws a colour code. */
fun Palette.code(pick: Rgba): CodeColors = CodeColors.of(pick, isDark)
