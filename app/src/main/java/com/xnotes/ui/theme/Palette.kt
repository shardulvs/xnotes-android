package com.xnotes.ui.theme

import com.xnotes.core.model.AudioLook
import com.xnotes.core.model.Rgba
import com.xnotes.settings.Preferences
import kotlin.math.abs

/** The design tokens for one appearance (spec 11 §1), built from a Material 3 scheme. */
data class Palette(
    val bg: Rgba,
    val panel: Rgba,
    val paper: Rgba,
    val paperBorder: Rgba,
    val accent: Rgba,
    val border: Rgba,
    val text: Rgba,
    val textDim: Rgba,
    val surface: Rgba,
    val surfaceHi: Rgba,
    val menuBg: Rgba,
    val isDark: Boolean,
    val materialColors: MaterialColors,
    /** An Aurora appearance, dark or light: gradient desk and glassy chrome over it (see Aurora.kt). */
    val aurora: Boolean = false,
    /** Whether Aurora's glows drift. The preference rides on the palette so every surface
     *  that draws the desk already knows; battery saver and a live stroke still it regardless. */
    val auroraAnimated: Boolean = true,
) {
    /** Whether the paper itself is dark, which need not follow the chrome: Aurora's chrome is
     *  dark but its paper stays light, so ink, swatches and typed text key off this, not [isDark]. */
    val paperIsDark: Boolean get() = (0.299 * paper.r + 0.587 * paper.g + 0.114 * paper.b) / 255.0 <= 0.5

    fun accentAlpha(alpha: Int): Rgba = accent.withAlpha(alpha)

    val onAccent: Rgba get() = materialColors.onPrimary
    /** A chosen thing: dark sets it on its tonal container, light fills it with the accent itself. */
    val selectionBackground: Rgba get() = if (isDark) materialColors.primaryContainer else accent
    val selectionForeground: Rgba get() = if (isDark) materialColors.onPrimaryContainer else onAccent

    /** What lies behind the pages and the home screen: Material's near-white surface in light, the darkest fill in dark. */
    val desk: Rgba get() = if (isDark || aurora) bg else materialColors.surface

    /** The inside of a folder chip: white in light, so it stands off the desk; none in dark, where the desk shows through. */
    val chipFill: Rgba get() = if (isDark) Rgba(0, 0, 0, 0) else surface

    /** Material's disabled content: onSurface at 38%. */
    val disabled: Rgba get() = materialColors.onSurface.withAlpha(97)

    /** The destructive tint, for delete actions sat among ordinary ones. */
    val danger: Rgba get() = materialColors.error

    companion object {
        /** Stands in wherever no theme is provided yet (and in tests). */
        val DEFAULT: Palette by lazy { materialDark(MaterialColors.seeded(Preferences.DEFAULT_MATERIAL_ACCENT, dark = true)) }

        /** Whether an appearance's chrome is dark. "system" counts as dark here — it can turn
         *  dark at any moment; the Editor resolves it before asking where it matters. */
        fun appearanceIsDark(appearance: String): Boolean =
            appearance != "light" && appearance != "aurora_light"

        /** Build the full chrome from a Material 3 scheme's tonal surfaces. */
        fun material(appearance: String, m: MaterialColors): Palette = when (appearance) {
            "light" -> materialLight(m)
            "oled" -> materialOled(m)
            "aurora" -> aurora()
            "aurora_light" -> auroraLight()
            else -> materialDark(m)
        }

        /** Clean white: bars, menus and paper are white over a near-white desk, edged by hairlines, not grey fills. */
        fun materialLight(m: MaterialColors): Palette = Palette(
            bg = m.surfaceContainer,
            panel = m.surfaceContainerLowest,
            paper = m.surfaceContainerLowest,
            paperBorder = ColorMath.mix(m.outlineVariant, m.surfaceContainerLowest, 0.2),
            accent = m.primary,
            // Near outlineVariant, so a white chip or field still shows its edge on the grey desk.
            border = ColorMath.mix(m.outlineVariant, m.surfaceContainerHighest, 0.3),
            text = m.onSurface,
            textDim = ColorMath.mix(m.onSurfaceVariant, m.outline, 0.5),
            surface = m.surfaceContainerLowest,
            surfaceHi = m.surfaceContainerHigh,
            menuBg = m.surfaceContainerLowest,
            isDark = false,
            materialColors = m,
        )

        fun materialDark(m: MaterialColors): Palette = Palette(
            bg = m.surfaceContainerLowest,
            panel = m.surface,
            paper = m.surfaceContainerLow,
            paperBorder = m.outlineVariant,
            accent = m.primary,
            // Raw outlineVariant reads too hard against the chrome; sink it a third of the way in.
            border = ColorMath.mix(m.outlineVariant, m.surfaceContainerLowest, 0.35),
            text = m.onSurface,
            textDim = m.onSurfaceVariant,
            surface = m.surfaceContainerHigh,
            surfaceHi = m.surfaceContainerHighest,
            menuBg = m.surfaceContainerLow,
            isDark = true,
            materialColors = m,
        )

        /** Material OLED: the big surfaces drop to pure black, small lifts step down one slot. */
        fun materialOled(m: MaterialColors): Palette {
            val black = hex(0x000000)
            return materialDark(m).copy(
                bg = black,
                panel = black,
                paper = black,
                menuBg = black,
                surface = m.surfaceContainerLow,
                surfaceHi = m.surfaceContainer,
            )
        }

        /**
         * Aurora Dark: a deep-navy desk lit by blue, violet and rose (the gradients live in
         * Aurora.kt; these are the solid tokens under them), translucent-navy chrome, and a
         * violet accent. The Material scheme is seeded from that violet whatever the colour
         * settings say, so containers and selections stay in the same world.
         *
         * The paper is the one place the mock does not survive contact with a notebook: a
         * #171A2C sheet would swallow the black ink every existing note is written in, and
         * the barrel cycle's black (#1A1726) with it. So the sheet stays a light lavender
         * white with a violet edge — the aurora is the room, the paper is still paper — and
         * [paperIsDark] keeps swatches and typed text on their light-paper sets.
         */
        fun aurora(): Palette = Palette(
            bg = hex(0x0B0E1A),
            panel = hex(0x121426),
            paper = hex(0xF5F3FF),
            paperBorder = hex(0x9B72CB),
            accent = hex(0xC0A6FF),
            border = hex(0x3A3F63),
            text = hex(0xE8EAF6),
            textDim = hex(0xAAB0D0),
            surface = hex(0x1B1E36),
            surfaceHi = hex(0x262A4A),
            menuBg = hex(0x14172B),
            isDark = true,
            materialColors = MaterialColors.seeded(hex(0x9B72CB), dark = true),
            aurora = true,
        )

        /**
         * Aurora Light: the same room by day. A near-white desk washed with pastel blue,
         * violet and pink (Aurora.kt), translucent white chrome rimmed with the same accent
         * sweep, and a violet deep enough to read as text and selection on white. The paper
         * is plain white with a violet edge, so black ink keeps the contrast it has in the
         * ordinary light theme; the luxury is in the room, not on the sheet.
         *
         * A separate appearance rather than Aurora following the system: the existing
         * appearances are each one fixed room (only "system" follows the device), and a
         * following Aurora would need its own resolution, night-mode and thumbnail-theme
         * handling to say which room it currently is. Two chips say it outright.
         */
        fun auroraLight(): Palette = Palette(
            bg = hex(0xF7F8FC),
            panel = hex(0xFFFFFF),
            paper = hex(0xFFFFFF),
            paperBorder = hex(0xB9A8E8),
            accent = hex(0x6A4BC4),
            border = hex(0xD8D2EE),
            text = hex(0x20243A),
            textDim = hex(0x5C6280),
            surface = hex(0xFFFFFF),
            surfaceHi = hex(0xECE8FA),
            menuBg = hex(0xFFFFFF),
            isDark = false,
            materialColors = MaterialColors.seeded(hex(0x9B72CB), dark = false),
            aurora = true,
        )

        private fun hex(rgb: Int): Rgba =
            Rgba((rgb shr 16) and 0xFF, (rgb shr 8) and 0xFF, rgb and 0xFF, 255)
    }
}

/** The audio pill's colours: this theme's accent over its paper. */
fun Palette.audioLook(): AudioLook {
    // The pill sits on the paper, so its colours must be a scheme that belongs on that
    // paper: a dark-chrome palette with light paper (Aurora Dark) seeding its Material
    // colours dark would lay pale container text on a pale blended body. Such a palette
    // takes the light scheme of the same seed for the pill, and only for the pill.
    val colors = if (isDark && !paperIsDark) MaterialColors.seeded(Rgba(0x9B, 0x72, 0xCB, 0xFF), dark = false) else materialColors
    return with(colors) {
        AudioLook.of(primary, onPrimary, primaryContainer, onPrimaryContainer, paper)
    }
}

/** Small pure colour math for accent derivations (spec 11 §1). */
object ColorMath {

    /**
     * Cap an accent's perceived luminance for the light theme. Colours brighter
     * than [maxLuminance] are scaled down in place (hue and saturation kept),
     * so a bright yellow deepens to gold; colours already dark enough pass through.
     */
    fun darkenForLight(c: Rgba, maxLuminance: Double = 0.35): Rgba {
        val lum = (0.299 * c.r + 0.587 * c.g + 0.114 * c.b) / 255.0
        if (lum <= maxLuminance) return c
        val k = maxLuminance / lum
        fun ch(v: Int) = (v * k).toInt().coerceIn(0, 255)
        return Rgba(ch(c.r), ch(c.g), ch(c.b), c.a)
    }


    /** Darken toward black by [amount] (0..1). */
    fun darken(c: Rgba, amount: Double): Rgba {
        val a = amount.coerceIn(0.0, 1.0)
        fun mix(v: Int) = (v * (1 - a)).toInt().coerceIn(0, 255)
        return Rgba(mix(c.r), mix(c.g), mix(c.b), c.a)
    }

    /** Linear mix of [a] toward [b] by [t] (0..1). */
    fun mix(a: Rgba, b: Rgba, t: Double): Rgba {
        val k = t.coerceIn(0.0, 1.0)
        fun ch(x: Int, y: Int) = (x + (y - x) * k).toInt().coerceIn(0, 255)
        return Rgba(ch(a.r, b.r), ch(a.g, b.g), ch(a.b, b.b), ch(a.a, b.a))
    }

    fun rgbToHsv(c: Rgba): DoubleArray {
        val r = c.r / 255.0
        val g = c.g / 255.0
        val b = c.b / 255.0
        val max = maxOf(r, g, b)
        val min = minOf(r, g, b)
        val delta = max - min
        var h = when {
            delta < 1e-9 -> 0.0
            max == r -> 60.0 * (((g - b) / delta) % 6.0)
            max == g -> 60.0 * (((b - r) / delta) + 2.0)
            else -> 60.0 * (((r - g) / delta) + 4.0)
        }
        if (h < 0) h += 360.0
        val s = if (max < 1e-9) 0.0 else delta / max
        return doubleArrayOf(h, s, max)
    }

    fun hsvToRgb(h: Double, s: Double, v: Double, alpha: Int = 255): Rgba {
        val c = v * s
        val x = c * (1 - abs((h / 60.0) % 2 - 1))
        val m = v - c
        val (r1, g1, b1) = when {
            h < 60 -> Triple(c, x, 0.0)
            h < 120 -> Triple(x, c, 0.0)
            h < 180 -> Triple(0.0, c, x)
            h < 240 -> Triple(0.0, x, c)
            h < 300 -> Triple(x, 0.0, c)
            else -> Triple(c, 0.0, x)
        }
        fun ch(v0: Double) = ((v0 + m) * 255).toInt().coerceIn(0, 255)
        return Rgba(ch(r1), ch(g1), ch(b1), alpha)
    }
}
