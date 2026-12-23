package com.xnotes.ui.theme

import com.xnotes.core.model.Rgba
import com.xnotes.settings.Preferences
import com.xnotes.ui.SWATCHES
import com.xnotes.vendor.materialcolor.contrast.Contrast
import com.xnotes.vendor.materialcolor.hct.Hct
import com.xnotes.vendor.materialcolor.utils.ColorUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CodeColorsTest {
    private val swatches = SWATCHES.flatten()
    private val accent = Preferences.DEFAULT_MATERIAL_ACCENT
    private val light = Palette.materialLight(MaterialColors.seeded(accent, dark = false))
    private val dark = Palette.materialDark(MaterialColors.seeded(accent, dark = true))
    private val oled = Palette.materialOled(MaterialColors.seeded(accent, dark = true))
    private val themes = listOf(light, dark, oled)

    private fun rgb(value: Int) = Rgba.fromArgb(value or (0xff shl 24))

    private fun tone(c: Rgba) = ColorUtils.lstarFromArgb(c.toArgb())

    private fun assertContrast(what: String, least: Double, a: Rgba, b: Rgba) {
        val ratio = Contrast.ratioOfTones(tone(a), tone(b))
        assertTrue("$what: ${Rgba.toHex(a)} on ${Rgba.toHex(b)} is $ratio", ratio >= least)
    }

    @Test fun everySwatchIsDrawnAsPicked() {
        for (theme in themes) for (pick in swatches) assertEquals(pick, theme.code(pick).fill)
    }

    @Test fun everyEdgeShowsWhereverItIsDrawn() {
        for (theme in themes) for (pick in swatches) {
            val code = theme.code(pick)
            // A folder's chip, the page behind the files, and the sidebar.
            for (under in listOf(code.wash, theme.desk, theme.menuBg)) assertContrast("edge of ${Rgba.toHex(pick)}", 3.0, code.edge, under)
        }
    }

    @Test fun namesReadOnEveryWash() {
        for (theme in themes) for (pick in swatches) {
            for (ink in listOf(theme.text, theme.textDim)) assertContrast("text over ${Rgba.toHex(pick)}", 4.5, ink, theme.code(pick).wash)
        }
    }

    @Test fun aPickThatAlreadyShowsIsItsOwnEdge() {
        val navy = rgb(0x002270)
        val violet = rgb(0x8e7aff)
        assertEquals(navy, light.code(navy).edge)
        assertEquals(violet, dark.code(violet).edge)
    }

    @Test fun yellowsDeepenToGoldRatherThanOlive() {
        fun hue(c: Rgba) = Hct.fromInt(c.toArgb()).hue
        for (row in SWATCHES.take(6)) {
            val yellow = row[2]
            assertTrue(Rgba.toHex(yellow), hue(yellow) > 90.0)
            for (deep in listOf(light.code(yellow).edge, light.code(yellow).outline, dark.code(yellow).wash, dark.code(yellow).outline)) {
                assertTrue("${Rgba.toHex(yellow)} turns ${Rgba.toHex(deep)}", hue(deep) < 90.0)
            }
        }
    }

    @Test fun aGreyStaysGrey() {
        for (pick in SWATCHES.last()) for (theme in themes) {
            val code = theme.code(pick)
            for (c in listOf(code.edge, code.wash, code.outline)) {
                assertTrue("${Rgba.toHex(pick)} turns ${Rgba.toHex(c)}", c.r == c.g && c.g == c.b)
            }
        }
    }

    @Test fun coloursAsDrawnOnTheApprovedBoards() {
        // Pick, then the edge, wash and outline in light and in dark.
        val boards = listOf(
            listOf(0xff7ab7, 0xda5c98, 0xffecf1, 0xf3a5c4, 0xff7ab7, 0x391d29, 0x944c6c), // pink
            listOf(0xfff047, 0xb47f00, 0xf7f1d2, 0xe3b463, 0xfff047, 0x332305, 0x845c00), // yellow
            listOf(0x8e7aff, 0x8975fa, 0xf4eeff, 0xbdb4f4, 0x8e7aff, 0x26233b, 0x645a9d), // violet
            listOf(0x47d4ff, 0x0095b8, 0xe2f4fc, 0x7dc5e1, 0x47d4ff, 0x072934, 0x006c86), // aqua
            listOf(0x47ff7f, 0x009e45, 0xe6f5e2, 0x91c995, 0x47ff7f, 0x142b18, 0x336f3f), // green
            listOf(0x002270, 0x002270, 0xeff0ff, 0xaab9f6, 0x6980d0, 0x1e253c, 0x4f609f), // navy
            listOf(0x000000, 0x000000, 0xf1f1f1, 0xbbbbbb, 0x848484, 0x262626, 0x636363), // black
        )
        for (b in boards) {
            val pick = rgb(b[0])
            assertTrue(pick in swatches)
            assertEquals(CodeColors(pick, rgb(b[1]), rgb(b[2]), rgb(b[3])), light.code(pick))
            assertEquals(CodeColors(pick, rgb(b[4]), rgb(b[5]), rgb(b[6])), dark.code(pick))
        }
    }
}
