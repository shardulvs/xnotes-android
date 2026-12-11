package com.xnotes.ui.theme

import com.xnotes.core.model.Rgba
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MaterialPaletteTest {

    private val seed = Rgba(0, 230, 118) // the default green accent

    private fun luminance(c: Rgba): Double =
        (0.299 * c.r + 0.587 * c.g + 0.114 * c.b) / 255.0

    @Test fun materialAppearanceMapping() {
        val dark = MaterialColors.seeded(seed, dark = true)
        val light = MaterialColors.seeded(seed, dark = false)
        assertTrue(Palette.material("dark", dark).isDark)
        assertTrue(Palette.material("oled", dark).isDark)
        assertFalse(Palette.material("light", light).isDark)
    }

    @Test fun seededLightIsWhiteChromeOverAGreyDesk() {
        val white = Rgba(255, 255, 255, 255)
        for (surfaceSeed in listOf(null, Rgba(122, 92, 255), Rgba(205, 169, 86))) {
            val p = Palette.materialLight(MaterialColors.seeded(seed, dark = false, surfaceSeed = surfaceSeed))
            for (c in listOf(p.paper, p.panel, p.menuBg, p.surface)) assertEquals(white, c)
            // Pages read as sheets on the desk; controls on a white sheet sit a shade below it.
            assertTrue(luminance(p.bg) < 0.95)
            assertTrue(luminance(p.surfaceHi) < luminance(p.menuBg))
            for (c in listOf(p.bg, p.surfaceHi, p.border, p.paperBorder, p.text, p.textDim)) {
                assertEquals(c.r, c.g)
                assertEquals(c.g, c.b)
            }
            assertTrue(luminance(p.text) < 0.3)
            // A white control's edge has to show on the desk, not only on a white sheet.
            assertTrue(luminance(p.bg) - luminance(p.border) > 0.1)
        }
    }

    @Test fun lightSelectionsAreSolidAccentWhileDarkKeepsItsContainers() {
        val light = Palette.materialLight(MaterialColors.seeded(seed, dark = false))
        assertEquals(light.accent, light.selectionBackground)
        assertEquals(light.onAccent, light.selectionForeground)
        val scheme = light.composeColorScheme()
        assertEquals(light.accent.toComposeColor(), scheme.primaryContainer)
        assertEquals(light.surfaceHi.toComposeColor(), scheme.secondaryContainer)
        val m = MaterialColors.seeded(seed, dark = true)
        for (dark in listOf(Palette.materialDark(m), Palette.materialOled(m))) {
            assertEquals(m.primaryContainer, dark.selectionBackground)
            assertEquals(m.onPrimaryContainer, dark.selectionForeground)
            assertEquals(m.secondaryContainer.toComposeColor(), dark.composeColorScheme().secondaryContainer)
        }
    }

    @Test fun seededDarkSurfacesStayDarkWithPastelPrimary() {
        val m = MaterialColors.seeded(seed, dark = true)
        val p = Palette.materialDark(m)
        assertEquals(m.surfaceContainerLow, p.paper)
        assertTrue(luminance(p.bg) < 0.1)
        assertTrue(luminance(p.paper) < 0.2)
        assertTrue(luminance(p.accent) > 0.5)
        assertTrue(luminance(p.text) > 0.7)
    }

    @Test fun materialOledBigSurfacesArePitchBlack() {
        val p = Palette.materialOled(MaterialColors.seeded(seed, dark = true))
        val black = Rgba(0, 0, 0, 255)
        assertEquals(black, p.bg)
        assertEquals(black, p.panel)
        assertEquals(black, p.paper)
        assertEquals(black, p.menuBg)
        assertTrue(p.isDark)
        assertTrue(luminance(p.surface) > 0.0)
    }

    @Test fun materialBordersSitCloserToTheChromeThanOutlineVariant() {
        val light = MaterialColors.seeded(seed, dark = false)
        val lp = Palette.materialLight(light)
        assertTrue(
            kotlin.math.abs(luminance(lp.border) - luminance(lp.menuBg)) <
                kotlin.math.abs(luminance(light.outlineVariant) - luminance(lp.menuBg)),
        )
        val dark = MaterialColors.seeded(seed, dark = true)
        val dp = Palette.materialDark(dark)
        assertTrue(
            kotlin.math.abs(luminance(dp.border) - luminance(dp.bg)) <
                kotlin.math.abs(luminance(dark.outlineVariant) - luminance(dp.bg)),
        )
    }

    @Test fun seededIsDeterministic() {
        assertEquals(MaterialColors.seeded(seed, true), MaterialColors.seeded(seed, true))
        assertEquals(MaterialColors.seeded(seed, false), MaterialColors.seeded(seed, false))
    }

    @Test fun auroraKeepsItsPaperLightEnoughForBlackInk() {
        val p = Palette.material("aurora", MaterialColors.seeded(seed, dark = true))
        assertTrue(p.aurora)
        assertTrue(p.isDark) // the chrome is dark...
        assertFalse(p.paperIsDark) // ...but the sheet is not, so inks and typed text stay light-paper
        // The barrel cycle's black and an existing note's black ink must read on the sheet.
        assertTrue(luminance(p.paper) - luminance(Rgba(0x1A, 0x17, 0x26)) > 0.7)
        assertTrue(luminance(p.bg) < 0.1)
        assertTrue(luminance(p.text) > 0.8)
        // Seeded from its own violet whatever the colour settings say: selections stay violet,
        // never the default green seed this test hands in.
        assertTrue(p.selectionBackground.b > p.selectionBackground.g)
        for (other in listOf(Palette.materialDark(MaterialColors.seeded(seed, dark = true)),
            Palette.materialLight(MaterialColors.seeded(seed, dark = false)))) {
            assertFalse(other.aurora)
            assertEquals(other.isDark, other.paperIsDark)
        }
    }

    @Test fun auroraLightIsAWhiteRoomWithTheSameAccent() {
        val p = Palette.material("aurora_light", MaterialColors.seeded(seed, dark = false))
        assertTrue(p.aurora)
        assertFalse(p.isDark)
        assertFalse(p.paperIsDark)
        assertFalse(Palette.appearanceIsDark("aurora_light"))
        assertTrue(Palette.appearanceIsDark("aurora"))
        // White paper and chrome, black ink at full contrast, text dark enough to read.
        assertTrue(luminance(p.paper) - luminance(Rgba(0x1A, 0x17, 0x26)) > 0.85)
        assertTrue(luminance(p.bg) > 0.9)
        assertTrue(luminance(p.text) < 0.2)
        // The desk is its own near-white, not the seeded scheme's surface, and selections
        // stay violet whatever the colour settings say.
        assertEquals(p.bg, p.desk)
        assertTrue(p.selectionBackground.b > p.selectionBackground.g)
        assertTrue(p.accent.b > p.accent.r)
    }
}
