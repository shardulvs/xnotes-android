package com.xnotes.canvas

import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ViewConfiguration

class StylusButtonLatch {

    private var motionHeld = 0

    val pressed: Int
        get() = keyHeld or motionHeld

    val held: Boolean
        get() = pressed != 0

    fun onGenericMotion(e: MotionEvent): Boolean =
        e.getToolType(0) == MotionEvent.TOOL_TYPE_STYLUS && onStylusMotion(e.buttonState)

    internal fun onStylusMotion(buttonState: Int): Boolean {
        motionHeld = buttonsIn(buttonState)
        return !held
    }

    fun onKey(keyCode: Int, down: Boolean): Boolean {
        val button = keyButton(keyCode)
        if (button == 0) return false
        keyHeld = if (down) keyHeld or button else keyHeld and button.inv()
        return true
    }

    fun reset() {
        motionHeld = 0
    }

    fun buttonFor(e: MotionEvent): Int =
        if (e.getToolType(0) == MotionEvent.TOOL_TYPE_STYLUS) buttonWith(e.buttonState) else 0

    fun heldFor(e: MotionEvent): Boolean = buttonFor(e) != 0

    internal fun buttonWith(buttonState: Int): Int {
        val down = buttonsIn(buttonState) or pressed
        return if (down and BUTTON_1 != 0) BUTTON_1 else down
    }

    companion object {
        const val BUTTON_1 = 1
        const val BUTTON_2 = 2

        private const val BUTTON_1_MASK = MotionEvent.BUTTON_STYLUS_PRIMARY or MotionEvent.BUTTON_SECONDARY

        private const val BUTTON_2_MASK = MotionEvent.BUTTON_STYLUS_SECONDARY or MotionEvent.BUTTON_TERTIARY

        private var keyHeld = 0

        val clicks = ButtonClick { ViewConfiguration.getLongPressTimeout().toLong() }

        fun releaseKey() {
            keyHeld = 0
            clicks.cancel()
        }

        internal fun buttonsIn(buttonState: Int): Int =
            (if (buttonState and BUTTON_1_MASK != 0) BUTTON_1 else 0) or
                (if (buttonState and BUTTON_2_MASK != 0) BUTTON_2 else 0)

        fun isStylusButtonKey(keyCode: Int): Boolean = keyButton(keyCode) != 0

        internal fun keyButton(keyCode: Int): Int = when (keyCode) {
            KeyEvent.KEYCODE_STYLUS_BUTTON_SECONDARY -> BUTTON_2
            KeyEvent.KEYCODE_STYLUS_BUTTON_PRIMARY,
            KeyEvent.KEYCODE_STYLUS_BUTTON_TERTIARY,
            KeyEvent.KEYCODE_STYLUS_BUTTON_TAIL,
            InteractionController.VENDOR_HELD_BUTTON_KEYCODE,
            InteractionController.FOCUS_PEN_PRO_PINCH_KEYCODE -> BUTTON_1
            else -> 0
        }
    }
}

class ButtonClick(private val timeoutMs: () -> Long) {

    private var pressedAt = NONE
    private var touched = false
    private var touching = false

    fun onPress(at: Long) {
        pressedAt = at
        touched = touching
    }

    fun onRelease(at: Long): Boolean {
        val click = mayStillClick(at)
        pressedAt = NONE
        return click
    }

    fun cancel() {
        pressedAt = NONE
    }

    fun mayStillClick(at: Long): Boolean = pressedAt != NONE && !touched && at - pressedAt < timeoutMs()

    fun onTouch(e: MotionEvent) = onTouch(e.actionMasked, e.getToolType(e.actionIndex))

    internal fun onTouch(action: Int, toolType: Int) {
        when (action) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> if (toolType == MotionEvent.TOOL_TYPE_STYLUS) {
                touching = true
                touched = true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> if (toolType == MotionEvent.TOOL_TYPE_STYLUS) touching = false
            MotionEvent.ACTION_CANCEL -> touching = false
        }
    }

    private companion object {
        const val NONE = -1L
    }
}
