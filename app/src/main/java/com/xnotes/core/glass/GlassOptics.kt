package com.xnotes.core.glass

import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tan

/**
 * The chrome's glass, as the AGSL shader in `ui.glass` runs it per pixel; kept here so the JVM
 * tests can hold the shader to it. Apple has not published how Liquid Glass is drawn; this is the
 * model public reconstructions use. A rim rises over a bezel along a squircle to the glass's
 * thickness, a ray straight down refracts where it enters (Snell's law) and lands further in, and
 * the rim catches a light from the upper left.
 */
object GlassOptics {
    /** Refractive index of the glass; air is 1. */
    const val INDEX = 1.5

    /** The rim's height at [x] of the way in from the edge to the flat top, 0..1. */
    fun profile(x: Double): Double = (1.0 - (1.0 - x).pow(4)).pow(0.25)

    /** The rim's slope at [x], d [profile] / dx. */
    fun profileSlope(x: Double): Double {
        val u = max(1.0 - (1.0 - x).pow(4), 1e-6)
        return (1.0 - x).pow(3) / u.pow(0.75)
    }

    /** How steeply the surface meets a ray straight down, [s] px in from the edge. */
    private fun incidence(s: Double, bezel: Double, thickness: Double): Double {
        val x = (s / bezel).coerceIn(1e-4, 1.0)
        return atan(thickness / bezel * profileSlope(x))
    }

    /**
     * How far in a ray entering [s] px from the edge lands, in px: the glass is [thickness] high
     * where the rim ends, [bezel] px in. Nothing bends on the flat top or outside the glass.
     */
    fun shift(s: Double, bezel: Double, thickness: Double): Double {
        if (s <= 0.0 || s >= bezel) return 0.0
        val x = (s / bezel).coerceIn(1e-4, 1.0)
        val t1 = incidence(s, bezel, thickness)
        val t2 = asin(sin(t1) / INDEX)
        return thickness * profile(x) * tan(t1 - t2)
    }

    /** How brightly the rim [s] px in catches light, 0..1, before [facing] and strength. */
    fun glance(s: Double, bezel: Double, thickness: Double): Double {
        if (s <= 0.0 || s >= bezel) return 0.0
        return sin(incidence(s, bezel, thickness)).pow(5)
    }

    /**
     * How much of the light a rim facing [facing] takes: 1 facing the light head on, a weaker
     * kick on the far side where it leaves, 0 side on.
     */
    fun rimLight(facing: Double): Double = max(facing, 0.0).pow(1.5) + FAR_SIDE * max(-facing, 0.0).pow(1.5)

    /** The far side's share of the rim light. */
    const val FAR_SIDE = 0.45

    /** The direction toward the light, y down: from the upper left, mostly from above. */
    const val LIGHT_X = -0.5501
    const val LIGHT_Y = -0.8351

    /** WCAG relative luminance of an sRGB colour given as 0..255 channels. */
    fun luminance(r: Int, g: Int, b: Int): Double {
        fun lin(c: Int): Double {
            val v = c / 255.0
            return if (v <= 0.03928) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * lin(r) + 0.7152 * lin(g) + 0.0722 * lin(b)
    }

    /** WCAG contrast ratio of two luminances. */
    fun contrast(a: Double, b: Double): Double = (max(a, b) + 0.05) / (minOf(a, b) + 0.05)

    /** [under] (0..255 per channel) seen through glass of [tint] at [alpha]. */
    fun through(under: IntArray, tint: IntArray, alpha: Double): IntArray =
        IntArray(3) { i -> Math.round(under[i] * (1 - alpha) + tint[i] * alpha).toInt() }
}

/**
 * Everything the intensity slider moves, at [level] 0 (more clear) through 0.5 (default) to 1
 * (more tinted), for dark or light chrome.
 *
 * The tint is chosen per pixel by what lies under it: [tintMatching] where the backdrop is like the
 * glass (dark under dark glass), [tintContrasting] where it is unlike it (a white page under dark
 * glass), so the icons keep their contrast over paper while the desk stays clear.
 */
data class GlassTuning(
    /** Blur radius under bars, in dp. */
    val blurDp: Float,
    /** Blur radius under menus and panels, a little more than a bar's since they hold text, in dp. */
    val sheetBlurDp: Float,
    val saturation: Float,
    /** Rim light strength, 0..1. */
    val rim: Float,
    /** How much of the refraction is applied, 0..1. */
    val bend: Float,
    val tintMatching: Float,
    val tintContrasting: Float,
    val sheetTintMatching: Float,
    val sheetTintContrasting: Float,
) {
    companion object {
        fun at(level: Double, dark: Boolean): GlassTuning {
            val k = level.coerceIn(0.0, 1.0)
            fun f(clear: Double, mid: Double, tinted: Double) =
                (if (k < 0.5) clear + (mid - clear) * (k / 0.5) else mid + (tinted - mid) * ((k - 0.5) / 0.5)).toFloat()
            return GlassTuning(
                blurDp = f(3.0, 9.0, 20.0),
                sheetBlurDp = f(4.0, 12.0, 24.0),
                saturation = f(1.5, 1.8, 1.6),
                rim = if (dark) f(0.95, 0.85, 0.65) else f(0.9, 0.8, 0.6),
                bend = f(1.0, 1.0, 0.8),
                tintMatching = if (dark) f(0.16, 0.42, 0.70) else f(0.12, 0.50, 0.80),
                tintContrasting = f(0.35, 0.62, 0.82),
                // Menus are the bars' glass a shade frostier; their cards, not the sheet, carry the text.
                sheetTintMatching = if (dark) f(0.24, 0.50, 0.78) else f(0.20, 0.58, 0.88),
                sheetTintContrasting = f(0.41, 0.68, 0.88),
            )
        }
    }
}
