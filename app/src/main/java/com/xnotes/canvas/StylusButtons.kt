package com.xnotes.canvas

import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ViewConfiguration

/**
 * Which stylus side button is currently down: a pen may have two, and each arms its own tool.
 *
 * Pens do not agree on how to report this, and getting it right took several releases of
 * device-specific work, so both canvases latch it through this rather than each working it out.
 * Three delivery routes are covered:
 *
 *  - the touch stream's `buttonState`, which most pens use;
 *  - the hovering generic-motion stream, for pens that report the button only while hovering and
 *    never in a touch event;
 *  - a `KeyEvent`, which Bluetooth and USI pens use, including two vendor codes with no standard
 *    mapping ([InteractionController.VENDOR_HELD_BUTTON_KEYCODE] and the Xiaomi Focus Pen Pro's
 *    pinch, [InteractionController.FOCUS_PEN_PRO_PINCH_KEYCODE]).
 *
 * The last two are latched apart and either one holds the button: a pen that sends the key can
 * hover with an empty `buttonState` while it is down (the OnePlus Pad Go 2 Stylo does), and that
 * must not let go of the key.
 *
 * Buttons are [BUTTON_1] and [BUTTON_2] bits. The second is the stylus secondary line, which
 * two-button pens such as the Positivo Vision Pen report; every other route is the first.
 *
 * A fourth quirk is handled higher up and needs nothing here: some Samsung builds tag a
 * button-held stroke with proprietary action codes instead of DOWN/MOVE/UP, and `EditorActivity`
 * rewrites those before dispatch, so any view in the tree gets a normal touch stream.
 */
class StylusButtonLatch {

    private var motionHeld = 0

    /**
     * True once a pen has put a button in a hover event's `buttonState`. Such a pen reports the
     * release there too, as an empty `buttonState`, while pens that send the button only as
     * ACTION_BUTTON_PRESS/RELEASE (or as a key) never set this and must keep their latch across
     * hover moves with an empty `buttonState`.
     */
    private var hoverReportsButtons = false

    /** The buttons held, from whichever stream reported them, as [BUTTON_1] and [BUTTON_2] bits. */
    val pressed: Int
        get() = keyHeld or motionHeld

    /** True while a side button is held, from whichever stream reported it. */
    val held: Boolean
        get() = pressed != 0

    /**
     * Latch the button off the generic-motion stream. Returns true when a stylus event leaves the
     * button up, so a caller can end a hovering gesture.
     */
    fun onGenericMotion(e: MotionEvent): Boolean {
        if (e.getToolType(0) != MotionEvent.TOOL_TYPE_STYLUS) return false
        return when (e.actionMasked) {
            MotionEvent.ACTION_HOVER_ENTER,
            MotionEvent.ACTION_HOVER_MOVE,
            MotionEvent.ACTION_HOVER_EXIT -> onHoverMotion(e.buttonState)
            else -> onStylusMotion(e.buttonState)
        }
    }

    internal fun onStylusMotion(buttonState: Int): Boolean {
        motionHeld = buttonsIn(buttonState)
        return !held
    }

    /**
     * Latch the button off a hover event. Unlike a touch, a hover may carry no button even while
     * one is down, so only a pen that has already shown a button in a hover `buttonState` is
     * trusted to report its release as an empty one.
     */
    internal fun onHoverMotion(buttonState: Int): Boolean {
        val buttons = buttonsIn(buttonState)
        if (buttons != 0) hoverReportsButtons = true
        if (buttons != 0 || hoverReportsButtons) motionHeld = buttons
        return !held
    }

    /**
     * Latch the button off a key event. Returns true when [keyCode] was a stylus side button, so
     * the host consumes it instead of letting it fall through as a normal key.
     */
    fun onKey(keyCode: Int, down: Boolean): Boolean {
        val button = keyButton(keyCode)
        if (button == 0) return false
        keyHeld = if (down) keyHeld or button else keyHeld and button.inv()
        return true
    }

    /** Forget what the hover stream said; a held key belongs to the pen and its key-up clears it. */
    fun reset() {
        motionHeld = 0
    }

    /** The button [e] has down if it is a stylus event, [BUTTON_1], [BUTTON_2] or 0, on either route. */
    fun buttonFor(e: MotionEvent): Int =
        if (e.getToolType(0) == MotionEvent.TOOL_TYPE_STYLUS) buttonWith(e.buttonState) else 0

    /** The first button wins when both are down. */
    internal fun buttonWith(buttonState: Int): Int {
        val down = buttonsIn(buttonState) or pressed
        return if (down and BUTTON_1 != 0) BUTTON_1 else down
    }

    companion object {
        const val BUTTON_1 = 1
        const val BUTTON_2 = 2

        /** First-button bits; BUTTON_SECONDARY is where Android before 6.0 put the stylus primary. */
        private const val BUTTON_1_MASK = MotionEvent.BUTTON_STYLUS_PRIMARY or MotionEvent.BUTTON_SECONDARY

        /** Second-button bits; BUTTON_TERTIARY is where Android before 6.0 put the stylus secondary. */
        private const val BUTTON_2_MASK = MotionEvent.BUTTON_STYLUS_SECONDARY or MotionEvent.BUTTON_TERTIARY

        /** One pen, so one key state for every latch: its key-up can reach another pane than its key-down. */
        private var keyHeld = 0

        /** The same pen's button clicks, kept once for the same reason; see [ButtonClick]. */
        val clicks = ButtonClick { ViewConfiguration.getLongPressTimeout().toLong() }

        /** Let go of a held key whose key-up may never arrive, as when the window loses focus. */
        fun releaseKey() {
            keyHeld = 0
            clicks.cancel()
        }

        internal fun buttonsIn(buttonState: Int): Int =
            (if (buttonState and BUTTON_1_MASK != 0) BUTTON_1 else 0) or
                (if (buttonState and BUTTON_2_MASK != 0) BUTTON_2 else 0)

        /** The button a key holds down, or 0 when [keyCode] is not a held stylus button. */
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

/**
 * Tells a click of a side button from a hold, for a button whose hardware reports both when it
 * goes down and when it comes up (the OnePlus Pad Go 2 Stylo's F21 and the Xiaomi Focus Pen Pro's
 * pinch do).
 *
 * Such a button can be held and clicked, so the user gets both: held while the pen touches the
 * screen, it is the first side button's hold tool through [StylusButtonLatch]; clicked, it runs
 * that button's tap action. A pen whose button reports only clicks (Honor, Lenovo,
 * Redmi) or only a hold keeps the one it has, and another pen with both joins by adding its key
 * to the editor's click list.
 *
 * A click is let go within the long-press timeout with the pen tip off the screen throughout, so
 * the hold never acted on it. A hold that works without touching (hovering) waits out that window
 * through [mayStillClick], so a click never erases under a hovering pen.
 */
class ButtonClick(private val timeoutMs: () -> Long) {

    private var pressedAt = NONE
    private var touched = false
    private var touching = false

    /** The button went down at [at] (uptime ms). */
    fun onPress(at: Long) {
        pressedAt = at
        touched = touching
    }

    /** The button came up at [at]; true when the press was a click. */
    fun onRelease(at: Long): Boolean {
        val click = mayStillClick(at)
        pressedAt = NONE
        return click
    }

    /** Drop the press in progress, so its release cannot click. */
    fun cancel() {
        pressedAt = NONE
    }

    /** Whether the press in progress may still turn out a click at [at], so a hold must not act on it yet. */
    fun mayStillClick(at: Long): Boolean = pressedAt != NONE && !touched && at - pressedAt < timeoutMs()

    /** Follow the pen tip on and off the screen, from every touch the window gets. */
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
