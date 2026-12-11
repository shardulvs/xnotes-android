package com.xnotes.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.xnotes.core.model.Rgba
import com.xnotes.settings.MaterialStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

class MaterialSchemeTest {
    private val seeds = listOf(0x800000, 0xf2b8b5, 0xff5733, 0x00e676, 0x0000ff, 0xffff00, 0x000000, 0xffffff, 0x808080)
    private fun rgb(value: Int) = Rgba.fromArgb(value or (0xff shl 24))

    private fun rgba(c: Color) = Rgba.fromArgb(c.toArgb())

    private fun luminance(c: Rgba): Double {
        fun linear(v: Int): Double = (v / 255.0).let { if (it <= 0.04045) it / 12.92 else ((it + 0.055) / 1.055).pow(2.4) }
        return 0.2126 * linear(c.r) + 0.7152 * linear(c.g) + 0.0722 * linear(c.b)
    }

    private fun contrast(a: Rgba, b: Rgba): Double {
        val x = luminance(a)
        val y = luminance(b)
        return (max(x, y) + 0.05) / (min(x, y) + 0.05)
    }

    @Test fun fidelityMoodExamplesKeepTheirContainers() {
        val expected = listOf(0x800000 to 0xffb4a8, 0xf2b8b5 to 0xffdad7, 0xff5733 to 0xffb4a4)
        for ((seed, darkPrimary) in expected) {
            val m = MaterialColors.seeded(rgb(seed), true, MaterialStyle.FIDELITY)
            assertEquals(rgb(darkPrimary), m.primary)
            assertEquals(rgb(seed), m.primaryContainer)
        }
    }

    @Test fun lightIgnoresTheStyle() {
        for (seed in seeds) for (surface in listOf(null, 0x7a5cff)) {
            val soft = MaterialColors.seeded(rgb(seed), false, MaterialStyle.TONAL_SPOT, surface?.let(::rgb))
            for (style in MaterialStyle.entries) {
                assertEquals("$seed $style", soft, MaterialColors.seeded(rgb(seed), false, style, surface?.let(::rgb)))
            }
        }
    }

    @Test fun lightAccentKeepsThePickedColour() {
        // Already dark enough for white text: the pick itself, whatever the style.
        val maroon = rgb(0x800000)
        for (style in MaterialStyle.entries) {
            val primary = MaterialColors.seeded(maroon, false, style).primary
            val close = listOf(primary.r - maroon.r, primary.g - maroon.g, primary.b - maroon.b).all { kotlin.math.abs(it) <= 2 }
            assertTrue("$style $primary", close)
        }
        // Too light for white text: the same hue and strength, darkened to tone 48, not Material's mauve.
        val pink = MaterialColors.seeded(rgb(0xff6b9a), false)
        val hct = com.xnotes.vendor.materialcolor.hct.Hct.fromInt(pink.primary.toArgb())
        assertEquals(48.0, hct.tone, 0.5)
        assertTrue("chroma ${hct.chroma}", hct.chroma > 55)
        assertTrue(contrast(pink.onPrimary, pink.primary) >= 4.5)
    }

    @Test fun lightSurfacesStayNeutralWhateverTheSurfaceColour() {
        fun neutral(c: Rgba) = c.r == c.g && c.g == c.b
        for (style in MaterialStyle.entries) for (surface in listOf(0x7a5cff, 0xff0000, 0xf5f0e4, 0x2fa6b3)) {
            val m = MaterialColors.seeded(rgb(0xff6b9a), false, style, rgb(surface))
            val roles = listOf(
                m.background, m.surface, m.surfaceDim, m.surfaceContainerLowest, m.surfaceContainer,
                m.surfaceContainerHighest, m.onSurface, m.onSurfaceVariant, m.outline, m.outlineVariant,
            )
            assertTrue("$style ${surface.toString(16)} $roles", roles.all(::neutral))
        }
    }

    @Test fun foregroundPairsRemainReadableAfterPaletteMapping() {
        for (seed in seeds) for (style in MaterialStyle.entries) for (surfaceSeed in listOf(null, 0x0000ff, 0xffaa00, 0xffffff, 0x000000)) {
            for (appearance in listOf("light", "dark", "oled")) {
                val m = MaterialColors.seeded(rgb(seed), appearance != "light", style, surfaceSeed?.let(::rgb))
                val p = Palette.material(appearance, m)
                val context = "$seed $surfaceSeed $style $appearance"
                for ((fg, bg) in listOf(p.onAccent to p.accent, p.selectionForeground to p.selectionBackground)) {
                    assertTrue("$context foreground ${contrast(fg, bg)}", contrast(fg, bg) >= 4.45)
                }
                for (bg in listOf(p.bg, p.panel, p.menuBg, p.surface, p.surfaceHi)) {
                    assertTrue("$context text ${contrast(p.text, bg)}", contrast(p.text, bg) >= 4.45)
                    assertTrue("$context secondary text ${contrast(p.textDim, bg)}", contrast(p.textDim, bg) >= 4.45)
                    assertTrue("$context accent icon ${contrast(p.accent, bg)}", contrast(p.accent, bg) >= 2.95)
                }
            }
        }
    }

    @Test fun composeReceivesGeneratedPairsInsteadOfDefaultPurple() {
        val m = MaterialColors.seeded(rgb(0x800000), true, MaterialStyle.FIDELITY)
        val p = Palette.material("oled", m)
        val scheme = p.composeColorScheme()
        assertEquals(m.onPrimary.toComposeColor(), scheme.onPrimary)
        assertEquals(m.primaryContainer.toComposeColor(), scheme.primaryContainer)
        assertEquals(m.onPrimaryContainer.toComposeColor(), scheme.onPrimaryContainer)
        assertEquals(m.secondary.toComposeColor(), scheme.secondary)
        assertEquals(m.onSecondary.toComposeColor(), scheme.onSecondary)
        assertEquals(m.tertiaryContainer.toComposeColor(), scheme.tertiaryContainer)
        assertEquals(m.onTertiaryContainer.toComposeColor(), scheme.onTertiaryContainer)
        assertEquals(m.error.toComposeColor(), scheme.error)
        assertEquals(m.onError.toComposeColor(), scheme.onError)
        assertEquals(m.primaryFixed.toComposeColor(), scheme.primaryFixed)
        assertEquals(m.outline.toComposeColor(), scheme.outline)
        assertEquals(p.menuBg.toComposeColor(), scheme.surface)
        assertEquals(rgb(0).toComposeColor(), scheme.background)
    }

    // An off switch is an outline-coloured thumb and ring on a surfaceContainerHighest track, so
    // those two roles have to stay apart or the control reads as a blank bar. palette.border is the
    // muted hairline and lands within 1.03 of the track; the scheme's own outline clears 3.4.
    @Test fun offSwitchThumbStaysVisibleAgainstItsTrack() {
        for (seed in seeds) for (style in MaterialStyle.entries) for (appearance in listOf("light", "dark", "oled")) {
            val m = MaterialColors.seeded(rgb(seed), appearance != "light", style)
            val scheme = Palette.material(appearance, m).composeColorScheme()
            val ratio = contrast(rgba(scheme.outline), rgba(scheme.surfaceContainerHighest))
            assertTrue("$seed $style $appearance thumb $ratio", ratio >= 3.0)
        }
    }

    @Test fun grayscaleIgnoresSeedAndDoesNotRegainHsvTint() {
        val a = MaterialColors.seeded(rgb(0xff0000), true, MaterialStyle.MONOCHROME)
        val b = MaterialColors.seeded(rgb(0x0000ff), true, MaterialStyle.MONOCHROME)
        assertEquals(a, b)
        val p = Palette.material("dark", a)
        for (color in listOf(p.accent, p.selectionBackground, p.selectionForeground, p.paper)) {
            assertEquals(color.r, color.g)
            assertEquals(color.g, color.b)
        }
    }

    @Test fun fidelityDistinguishesSameHueSeeds() {
        val darkRed = MaterialColors.seeded(rgb(0x800000), true, MaterialStyle.FIDELITY)
        val paleRed = MaterialColors.seeded(rgb(0xffaaaa), true, MaterialStyle.FIDELITY)
        assertNotEquals(darkRed.primaryContainer, paleRed.primaryContainer)
    }

    @Test fun cleanKeepsSurfacesNeutralAcrossSeedsAndAppearances() {
        for (seed in seeds) for (appearance in listOf("light", "dark", "oled")) {
            val m = MaterialColors.seeded(rgb(seed), appearance != "light", MaterialStyle.RAINBOW)
            val p = Palette.material(appearance, m)
            for (color in listOf(p.bg, p.panel, p.paper, p.menuBg, p.surface, p.surfaceHi)) {
                assertEquals(color.r, color.g)
                assertEquals(color.g, color.b)
            }
        }
    }

    @Test fun contrastLevelWidensTextOnSurface() {
        for (style in MaterialStyle.entries) for (dark in listOf(false, true)) for (seed in seeds) {
            val ratio = listOf(-1.0, 0.0, 1.0).map {
                val m = MaterialColors.seeded(rgb(seed), dark, style, contrast = it)
                contrast(m.onSurfaceVariant, m.surface)
            }
            assertTrue("$style dark=$dark seed=${seed.toString(16)} $ratio", ratio[0] <= ratio[1] && ratio[1] < ratio[2])
        }
    }

    @Test fun greySurfaceSeedKeepsSurfacesUntinted() {
        fun neutral(c: Rgba) = c.r == c.g && c.g == c.b
        for (style in MaterialStyle.entries) for (dark in listOf(false, true)) for (grey in listOf(0x000000, 0x303030, 0x808080, 0xffffff)) {
            val m = MaterialColors.seeded(rgb(0x2196f3), dark, style, rgb(grey))
            val roles = listOf(m.background, m.surface, m.surfaceContainer, m.surfaceContainerHighest, m.onSurface, m.surfaceVariant, m.outline)
            assertTrue("$style dark=$dark grey=${grey.toString(16)} $roles", roles.all(::neutral))
        }
    }

    @Test fun greyAccentSeedKeepsAccentsUntinted() {
        fun neutral(c: Rgba) = c.r == c.g && c.g == c.b
        for (style in MaterialStyle.entries) for (dark in listOf(false, true)) for (grey in listOf(0x000000, 0x404040, 0x7f7f80, 0x808080, 0xc0c0c0, 0xffffff)) {
            val m = MaterialColors.seeded(rgb(grey), dark, style)
            val roles = listOf(m.primary, m.onPrimary, m.primaryContainer, m.onPrimaryContainer, m.secondary, m.secondaryContainer, m.tertiary)
            assertTrue("$style dark=$dark grey=${grey.toString(16)} $roles", roles.all(::neutral))
        }
    }

    @Test fun seedAlphaCannotMakeChromeTransparent() {
        assertEquals(MaterialColors.seeded(rgb(0xff5733), false), MaterialColors.seeded(rgb(0xff5733).copy(a = 0), false))
    }

    @Test fun matchingDualToneSeedsReproduceSingleToneForEveryStyle() {
        for (style in MaterialStyle.entries) for (dark in listOf(false, true)) for (seed in seeds) {
            val colour = rgb(seed)
            assertEquals(MaterialColors.seeded(colour, dark, style), MaterialColors.seeded(colour, dark, style, colour))
        }
    }

    @Test fun dualToneKeepsAccentAndSurfaceFamiliesIndependent() {
        fun accents(m: MaterialColors) = listOf(
            m.primary, m.onPrimary, m.primaryContainer, m.onPrimaryContainer,
            m.secondary, m.onSecondary, m.secondaryContainer, m.onSecondaryContainer,
            m.tertiary, m.onTertiary, m.tertiaryContainer, m.onTertiaryContainer, m.error,
        )
        fun surfaces(m: MaterialColors) = listOf(
            m.background, m.surface, m.surfaceDim, m.surfaceBright, m.onSurface, m.onSurfaceVariant,
            m.surfaceContainerLowest, m.surfaceContainerLow, m.surfaceContainer, m.surfaceContainerHigh,
            m.surfaceContainerHighest, m.outline, m.outlineVariant,
        )
        for (style in MaterialStyle.entries) for (dark in listOf(false, true)) {
            val red = MaterialColors.seeded(rgb(0x800000), dark, style)
            val blue = MaterialColors.seeded(rgb(0x0000ff), dark, style)
            val dual = MaterialColors.seeded(rgb(0x800000), dark, style, rgb(0x0000ff))
            val reverse = MaterialColors.seeded(rgb(0x0000ff), dark, style, rgb(0x800000))
            assertEquals(accents(red), accents(dual))
            assertEquals(surfaces(blue), surfaces(dual))
            assertEquals(accents(blue), accents(reverse))
            assertEquals(surfaces(red), surfaces(reverse))
            // Light surfaces are neutral whatever the surface colour.
            if (dark && style != MaterialStyle.MONOCHROME && style != MaterialStyle.RAINBOW) {
                assertNotEquals(surfaces(red), surfaces(dual))
            } else {
                assertEquals(red, dual)
            }
            assertEquals(dual, MaterialColors.seeded(rgb(0x800000).copy(a = 0), dark, style, rgb(0x0000ff).copy(a = 0)))
        }
    }
}
