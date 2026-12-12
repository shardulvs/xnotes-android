package com.xnotes.ui

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BarGlideTest {
    private fun BarTurn.stand(vararg pieces: Pair<String, Float>) = pieces.forEach { (key, x) ->
        enter(key) {}
        place(key, Offset(x, 0f))
    }

    @Test fun theFirstBarJustStands() {
        assertEquals(1f, BarGlide().next(false).progress.value)
    }

    /** Switching back and forth, a button the last bar lacked fades in every time, not only the first. */
    @Test fun onlyTheLastBarIsRemembered() {
        val glide = BarGlide()
        glide.next(false).stand("pen" to 10f, "space" to 50f)
        val canvas = glide.next(false).apply { stand("pen" to 20f, "layers" to 5f) }
        assertEquals(setOf("pen", "space"), canvas.before.keys)
        val note = glide.next(false)
        assertEquals(setOf("pen", "layers"), note.before.keys)
        assertEquals(0f, note.progress.value)
    }

    /** Cut short, a glide is taken up from where the button is seen. */
    @Test fun aSwitchMidwayStartsFromWhereTheButtonIs() {
        val glide = BarGlide()
        glide.next(false).stand("pen" to 10f)
        glide.next(false).stand("pen" to 90f)
        assertEquals(Offset(10f, 0f), glide.next(false).before.getValue("pen").at)
    }

    @Test fun aPieceTakenOffABarThatStayedIsForgottenButAWholeBarLeavingIsNot() {
        val glide = BarGlide()
        val bar = glide.next(false).apply { stand("pen" to 10f, "map" to 50f) }
        bar.leave("map")
        assertEquals(setOf("pen"), bar.standing().keys)
        bar.leave("pen")
        assertEquals(setOf("pen", "map"), bar.standing().keys)
    }

    @Test fun aBarTurnedTheOtherWayStartsAfresh() {
        val glide = BarGlide()
        glide.next(false).stand("pen" to 10f)
        assertTrue(glide.next(true).before.isEmpty())
    }

    @Test fun oldButtonsFadeOutAndNewOnesFadeInGradually() {
        assertEquals(listOf(1f, 0f), listOf(barFadeOut(0f), barFadeOut(1f)))
        assertEquals(listOf(0f, 1f), listOf(barFadeIn(0f), barFadeIn(1f)))
        assertTrue(barFadeOut(0.3f) in 0.1f..0.9f && barFadeIn(0.5f) in 0.1f..0.9f)
    }
}
