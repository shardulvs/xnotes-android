package com.xnotes.canvas

import com.xnotes.core.model.Rgba
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChromeInkTest {

    private val white = Rgba(255, 255, 255)
    private val black = Rgba(18, 18, 18)
    private val pastel = Rgba(240, 170, 210)
    private val deep = Rgba(110, 20, 80)

    @Test fun paperThatMatchesTheThemeKeepsTheAccent() {
        assertEquals(pastel, ChromeInk.over(black, pastel, darkTheme = true))
        assertEquals(deep, ChromeInk.over(white, deep, darkTheme = false))
    }

    @Test fun lightPaperInADarkThemeDeepensIt() {
        val c = ChromeInk.over(white, pastel, darkTheme = true)
        assertTrue(ChromeInk.luminance(c) <= ChromeInk.LIGHT_PAPER_MAX + 0.01)
        assertTrue("keeps its hue", c.r > c.b && c.b > c.g)
    }

    @Test fun darkPaperInALightThemeLiftsIt() {
        val c = ChromeInk.over(black, deep, darkTheme = false)
        assertTrue(ChromeInk.luminance(c) >= ChromeInk.DARK_PAPER_MIN - 0.01)
        assertTrue(c.r > c.g)
    }
}
