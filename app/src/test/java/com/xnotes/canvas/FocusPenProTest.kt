package com.xnotes.canvas

import android.view.KeyEvent
import com.xnotes.core.model.Rgba
import com.xnotes.core.tools.InkPalette
import com.xnotes.core.tools.Tool
import com.xnotes.core.tools.ToolConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Focus Pen Pro barrel keys as measured on Pencil Engine 0.3.2 (upstream #378). */
class FocusPenProTest {

    @Test
    fun theThreeBarrelCodesAreTheirGestures() {
        assertEquals(195, FocusPenPro.DOUBLE_PRESS_KEYCODE)
        assertEquals(196, FocusPenPro.SLIDE_UP_KEYCODE)
        assertEquals(197, FocusPenPro.SLIDE_DOWN_KEYCODE)
        assertEquals(FocusPenPro.Gesture.DOUBLE_PRESS, FocusPenPro.gestureFor(195))
        assertEquals(FocusPenPro.Gesture.SLIDE_UP, FocusPenPro.gestureFor(196))
        assertEquals(FocusPenPro.Gesture.SLIDE_DOWN, FocusPenPro.gestureFor(197))
    }

    @Test
    fun thePinchAndOrdinaryKeysAreNotBarrelGestures() {
        // 194 stays with the side-button latch and click; nothing else is taken either.
        assertNull(FocusPenPro.gestureFor(InteractionController.FOCUS_PEN_PRO_PINCH_KEYCODE))
        for (code in listOf(KeyEvent.KEYCODE_A, KeyEvent.KEYCODE_PAGE_UP, 333, 718, KeyEvent.KEYCODE_BUTTON_A)) {
            assertNull("$code", FocusPenPro.gestureFor(code))
            assertFalse("$code", FocusPenPro.shouldClaim(code, "Xiaomi Focus Pen Pro Mouse", engineSessionActive = true))
        }
    }

    @Test
    fun aGenericButtonCodeIsClaimedOnlyForThePen() {
        // 195-197 are gamepad buttons 8-10: no session and no pen name, no claim.
        assertFalse(FocusPenPro.shouldClaim(195, "Xbox Wireless Controller", engineSessionActive = false))
        assertFalse(FocusPenPro.shouldClaim(196, null, engineSessionActive = false))
        // The barrel as the #378 tablet named it, and a session whose tablet names it otherwise.
        assertTrue(FocusPenPro.shouldClaim(195, "Xiaomi Focus Pen Pro Mouse", engineSessionActive = false))
        assertTrue(FocusPenPro.shouldClaim(197, "something else entirely", engineSessionActive = true))
        assertTrue(FocusPenPro.shouldClaim(196, null, engineSessionActive = true))
        // A gamepad's buttons 8-10 are its own, even while a session is live.
        assertFalse(FocusPenPro.shouldClaim(195, "Xbox Wireless Controller", engineSessionActive = true, deviceSources = android.view.InputDevice.SOURCE_GAMEPAD))
        assertFalse(FocusPenPro.shouldClaim(196, null, engineSessionActive = true, deviceSources = android.view.InputDevice.SOURCE_JOYSTICK))
        // A keyboard carries SOURCE_CLASS_BUTTON too; it is not a gamepad, and the
        // session fallback must still claim the pen's keys arriving over it.
        assertTrue(FocusPenPro.shouldClaim(195, "some keyboard", engineSessionActive = true, deviceSources = android.view.InputDevice.SOURCE_KEYBOARD))
    }

    @Test
    fun aSlideStepsTheArmedToolsWidthOnItsSliderGrid() {
        assertEquals(4.0, FocusPenPro.steppedWidth(Tool.PEN, 3.0, 1), 0.0)
        assertEquals(2.0, FocusPenPro.steppedWidth(Tool.PEN, 3.0, -1), 0.0)
        // The ends of each tool's own range hold, however often the barrel is slid.
        assertEquals(20.0, FocusPenPro.steppedWidth(Tool.PEN, 20.0, 1), 0.0)
        assertEquals(1.0, FocusPenPro.steppedWidth(Tool.PEN, 1.0, -1), 0.0)
        assertEquals(120.0, FocusPenPro.steppedWidth(Tool.HIGHLIGHTER, 120.0, 1), 0.0)
        assertEquals(25.0, FocusPenPro.steppedWidth(Tool.ERASER, 24.0, 1), 0.0)
    }

    @Test
    fun aToolWithNoWidthHandsTheSlideToThePen() {
        assertEquals(Tool.PEN, FocusPenPro.widthTool(Tool.PEN))
        assertEquals(Tool.HIGHLIGHTER, FocusPenPro.widthTool(Tool.HIGHLIGHTER))
        assertEquals(Tool.ERASER, FocusPenPro.widthTool(Tool.ERASER))
        assertEquals(Tool.TAPE, FocusPenPro.widthTool(Tool.TAPE))
        for (tool in listOf(Tool.PAN, Tool.SELECT, Tool.LASSO, Tool.TEXT, Tool.SHAPE)) {
            assertEquals("$tool", Tool.PEN, FocusPenPro.widthTool(tool))
        }
    }

    @Test
    fun aSlideCyclesBlackRedBlueGreenAndWraps() {
        val cycle = FocusPenPro.INK_CYCLE
        // The light palette's own paper swatches for the four hues, black first.
        assertEquals(listOf(InkPalette.light[1], InkPalette.light[6], InkPalette.light[7], InkPalette.light[5]), cycle)
        // Forward from each colour, wrapping from green back to black.
        assertEquals(1, FocusPenPro.cycledInkIndex(cycle[0], 1))
        assertEquals(2, FocusPenPro.cycledInkIndex(cycle[1], 1))
        assertEquals(3, FocusPenPro.cycledInkIndex(cycle[2], 1))
        assertEquals(0, FocusPenPro.cycledInkIndex(cycle[3], 1))
        // And back the other way, wrapping from black to green.
        assertEquals(3, FocusPenPro.cycledInkIndex(cycle[0], -1))
        assertEquals(0, FocusPenPro.cycledInkIndex(cycle[1], -1))
        assertEquals(1, FocusPenPro.cycledInkIndex(cycle[2], -1))
        assertEquals(2, FocusPenPro.cycledInkIndex(cycle[3], -1))
    }

    @Test
    fun anInkOutsideTheCycleStartsAtBlackEitherWay() {
        // A toolbar pick or a custom colour has no place in the order to step from,
        // so the first slide lands on black and the next one steps from there.
        for (outside in listOf(InkPalette.DEFAULT, Rgba(255, 193, 7, 255), InkPalette.dark[6])) {
            assertEquals("$outside", 0, FocusPenPro.cycledInkIndex(outside, 1))
            assertEquals("$outside", 0, FocusPenPro.cycledInkIndex(outside, -1))
        }
        assertEquals(1, FocusPenPro.cycledInkIndex(FocusPenPro.INK_CYCLE[0], 1))
    }

    @Test
    fun aPinnedToolDrawsInItsOverrideUntilASlideUnpinsIt() {
        // The field bug: the pen was pinned to black in its popup, so the HUD cycled
        // the global ink while every stroke drew in the override. A slide steps from
        // the colour actually drawn and takes the pin off, leaving the rest of the
        // style alone, so the colour the HUD names is the colour that lands.
        val black = FocusPenPro.INK_CYCLE[0]
        val pinned = ToolConfig(baseWidth = 4.0, colorOverride = black)
        assertEquals(black, FocusPenPro.drawnInk(pinned, FocusPenPro.INK_CYCLE[2]))
        val landed = FocusPenPro.INK_CYCLE[FocusPenPro.cycledInkIndex(FocusPenPro.drawnInk(pinned, FocusPenPro.INK_CYCLE[2]), 1)]
        assertEquals(FocusPenPro.INK_CYCLE[1], landed)
        val unpinned = FocusPenPro.unpinned(pinned)
        assertNull(unpinned.colorOverride)
        assertEquals(4.0, unpinned.baseWidth, 0.0)
        assertEquals(landed, FocusPenPro.drawnInk(unpinned, landed))
        // An unpinned tool already follows the ink and is handed back untouched.
        assertEquals(unpinned, FocusPenPro.unpinned(unpinned))
    }

    @Test
    fun anInkSlideRecoloursTheArmedStrokeToolOrThePen() {
        assertEquals(Tool.PEN, FocusPenPro.inkTool(Tool.PEN))
        assertEquals(Tool.HIGHLIGHTER, FocusPenPro.inkTool(Tool.HIGHLIGHTER))
        assertEquals(Tool.TAPE, FocusPenPro.inkTool(Tool.TAPE))
        for (tool in listOf(Tool.ERASER, Tool.PAN, Tool.SELECT, Tool.LASSO, Tool.TEXT, Tool.SHAPE)) {
            assertEquals("$tool", Tool.PEN, FocusPenPro.inkTool(tool))
        }
    }

    @Test
    fun aDoublePressGoesBetweenThePenAndTheEraserAlone() {
        assertEquals(Tool.ERASER, FocusPenPro.penEraserNext(Tool.PEN))
        assertEquals(Tool.PEN, FocusPenPro.penEraserNext(Tool.ERASER))
        // From anything else the first press is the eraser and the second the pen:
        // never back to the highlighter or lasso it interrupted.
        for (tool in Tool.entries) {
            val once = FocusPenPro.penEraserNext(tool)
            assertTrue("$tool -> $once", once == Tool.PEN || once == Tool.ERASER)
            if (tool != Tool.ERASER) {
                assertEquals("$tool", Tool.ERASER, once)
                assertEquals("$tool", Tool.PEN, FocusPenPro.penEraserNext(once))
            }
        }
    }
}
