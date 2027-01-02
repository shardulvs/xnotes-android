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

/** The side button as each kind of pen reports it, from the stylus-diagnostics reports. */
class StylusButtonLatchTest {

    private val latch = StylusButtonLatch()

    @After
    fun releaseKey() = StylusButtonLatch.releaseKey()

    @Test
    fun aHeldKeySurvivesHoverWithNoButton() {
        // OnePlus Pad Go 2 Stylo: F21 down, then hover events with an empty buttonState.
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
        // S-Pen: the button rides in buttonState, on the touch itself and while hovering.
        assertEquals(BUTTON_1, latch.buttonWith(MotionEvent.BUTTON_STYLUS_PRIMARY))
        assertFalse(latch.onStylusMotion(MotionEvent.BUTTON_STYLUS_PRIMARY))
        assertEquals(BUTTON_1, latch.buttonWith(0))
        assertTrue(latch.onStylusMotion(0))
        assertEquals(0, latch.buttonWith(0))
    }

    @Test
    fun aHoverReleaseClearsAButtonLatchedOnTouch() {
        // Samsung S-Pen: pressing the button while the tip is down latches it off generic motion;
        // lifting the pen with the button still down and releasing it in the air then arrives as a
        // hover move with an empty buttonState, with no ACTION_BUTTON_RELEASE to clear the latch.
        assertFalse(latch.onStylusMotion(MotionEvent.BUTTON_STYLUS_PRIMARY))
        assertFalse(latch.onHoverMotion(MotionEvent.BUTTON_STYLUS_PRIMARY))
        assertTrue(latch.onHoverMotion(0))
        assertEquals(0, latch.buttonWith(0))
    }

    @Test
    fun aHoverWithNoButtonKeepsAPressOnlyPenHeld() {
        // A pen that reports the button only as ACTION_BUTTON_PRESS/RELEASE sends hover moves with
        // an empty buttonState while it is down; those must not clear the latched press.
        assertFalse(latch.onStylusMotion(MotionEvent.BUTTON_STYLUS_PRIMARY))
        assertFalse(latch.onHoverMotion(0))
        assertEquals(BUTTON_1, latch.buttonWith(0))
        assertTrue(latch.onStylusMotion(0))
    }

    @Test
    fun aSecondButtonInButtonStateIsTheSecondButton() {
        // Positivo Vision Pen: its upper button rides on the stylus secondary line, hovering and touching.
        assertEquals(BUTTON_2, latch.buttonWith(MotionEvent.BUTTON_STYLUS_SECONDARY))
        assertFalse(latch.onStylusMotion(MotionEvent.BUTTON_STYLUS_SECONDARY))
        assertEquals(BUTTON_2, latch.buttonWith(0))
        // Swapping buttons mid-hover hands over to the first.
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
        // Android before 6.0 put the stylus buttons on the mouse's secondary and tertiary lines.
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
        // Honor 333, Lenovo 600-604, Huawei 718 and Redmi's page keys fire tap actions instead.
        val codes = listOf(333, 600, 604, 718, KeyEvent.KEYCODE_PAGE_UP, KeyEvent.KEYCODE_PAGE_DOWN, KeyEvent.KEYCODE_A)
        for (code in codes) assertFalse("$code", latch.onKey(code, down = true))
        assertFalse(latch.held)
    }
}
