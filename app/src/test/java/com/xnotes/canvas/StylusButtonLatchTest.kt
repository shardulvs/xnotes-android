package com.xnotes.canvas

import android.view.KeyEvent
import android.view.MotionEvent
import com.xnotes.canvas.StylusButtonLatch.Companion.BUTTON_1
import com.xnotes.canvas.StylusButtonLatch.Companion.BUTTON_2
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StylusButtonLatchTest {

    private val latch = StylusButtonLatch()

    @After
    fun releaseKey() = StylusButtonLatch.releaseKey()

    @Test
    fun aHeldKeySurvivesHoverWithNoButton() {
        assertTrue(latch.onKey(KeyEvent.KEYCODE_F21, down = true))
        assertFalse(latch.onStylusMotion(0))
        assertEquals(BUTTON_1, latch.buttonWith(0))
        latch.onKey(KeyEvent.KEYCODE_F21, down = false)
        assertEquals(0, latch.buttonWith(0))
    }

    @Test
    fun focusPenProPinchKeyIsAHeldStylusButton() {
        assertTrue(latch.onKey(InteractionController.FOCUS_PEN_PRO_PINCH_KEYCODE, down = true))
        assertTrue(latch.held)
        assertTrue(latch.onKey(InteractionController.FOCUS_PEN_PRO_PINCH_KEYCODE, down = false))
        assertFalse(latch.held)
    }

    @Test
    fun aButtonInButtonStateLatchesAndLetsGo() {
        assertEquals(BUTTON_1, latch.buttonWith(MotionEvent.BUTTON_STYLUS_PRIMARY))
        assertFalse(latch.onStylusMotion(MotionEvent.BUTTON_STYLUS_PRIMARY))
        assertEquals(BUTTON_1, latch.buttonWith(0))
        assertTrue(latch.onStylusMotion(0))
        assertEquals(0, latch.buttonWith(0))
    }

    @Test
    fun aSecondButtonInButtonStateIsTheSecondButton() {
        assertEquals(BUTTON_2, latch.buttonWith(MotionEvent.BUTTON_STYLUS_SECONDARY))
        assertFalse(latch.onStylusMotion(MotionEvent.BUTTON_STYLUS_SECONDARY))
        assertEquals(BUTTON_2, latch.buttonWith(0))
        latch.onStylusMotion(MotionEvent.BUTTON_STYLUS_PRIMARY)
        assertEquals(BUTTON_1, latch.buttonWith(0))
        assertTrue(latch.onStylusMotion(0))
    }

    @Test
    fun theFirstButtonWinsWhenBothAreDown() {
        assertEquals(BUTTON_1, latch.buttonWith(MotionEvent.BUTTON_STYLUS_PRIMARY or MotionEvent.BUTTON_STYLUS_SECONDARY))
        latch.onKey(KeyEvent.KEYCODE_STYLUS_BUTTON_SECONDARY, down = true)
        assertEquals(BUTTON_1, latch.buttonWith(MotionEvent.BUTTON_STYLUS_PRIMARY))
    }

    @Test
    fun legacyBitsKeepTheirButtons() {
        assertEquals(BUTTON_1, latch.buttonWith(MotionEvent.BUTTON_SECONDARY))
        assertEquals(BUTTON_2, latch.buttonWith(MotionEvent.BUTTON_TERTIARY))
        assertEquals(0, latch.buttonWith(MotionEvent.BUTTON_PRIMARY))
    }

    @Test
    fun eachKeyHoldsItsOwnButton() {
        latch.onKey(KeyEvent.KEYCODE_STYLUS_BUTTON_PRIMARY, down = true)
        assertTrue(latch.onKey(KeyEvent.KEYCODE_STYLUS_BUTTON_SECONDARY, down = true))
        assertEquals(BUTTON_1 or BUTTON_2, latch.pressed)
        latch.onKey(KeyEvent.KEYCODE_STYLUS_BUTTON_PRIMARY, down = false)
        assertEquals(BUTTON_2, latch.buttonWith(0))
        latch.onKey(KeyEvent.KEYCODE_STYLUS_BUTTON_SECONDARY, down = false)
        assertFalse(latch.held)
    }

    @Test
    fun aPenOnBothRoutesIsUpOnlyOnceBothSaySo() {
        latch.onKey(KeyEvent.KEYCODE_STYLUS_BUTTON_PRIMARY, down = true)
        latch.onStylusMotion(MotionEvent.BUTTON_STYLUS_PRIMARY)
        latch.onKey(KeyEvent.KEYCODE_STYLUS_BUTTON_PRIMARY, down = false)
        assertTrue(latch.held)
        assertTrue(latch.onStylusMotion(0))
        assertFalse(latch.held)
    }

    @Test
    fun aKeyUpInTheOtherPaneLetsGoHereToo() {
        val otherPane = StylusButtonLatch()
        latch.onKey(KeyEvent.KEYCODE_F21, down = true)
        otherPane.onKey(KeyEvent.KEYCODE_F21, down = false)
        assertFalse(latch.held)
    }

    @Test
    fun losingFocusLetsGoOfTheKey() {
        latch.onKey(KeyEvent.KEYCODE_F21, down = true)
        StylusButtonLatch.releaseKey()
        assertFalse(latch.held)
    }

    @Test
    fun resetForgetsHoverButNotAHeldKey() {
        latch.onStylusMotion(MotionEvent.BUTTON_STYLUS_PRIMARY)
        latch.reset()
        assertFalse(latch.held)
        latch.onKey(KeyEvent.KEYCODE_F21, down = true)
        latch.reset()
        assertTrue(latch.held)
    }

    @Test
    fun tapKeysAndOrdinaryKeysAreNotTheButton() {
        val codes = listOf(333, 600, 604, 718, KeyEvent.KEYCODE_PAGE_UP, KeyEvent.KEYCODE_PAGE_DOWN, KeyEvent.KEYCODE_A)
        for (code in codes) assertFalse("$code", latch.onKey(code, down = true))
        assertFalse(latch.held)
    }
}
