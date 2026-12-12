package com.xnotes.canvas

import android.view.KeyEvent
import com.xnotes.core.model.Rgba
import com.xnotes.core.tools.InkPalette
import com.xnotes.core.tools.Tool
import com.xnotes.core.tools.ToolConfig
import com.xnotes.core.tools.ToolConversions

/**
 * The Xiaomi Focus Pen Pro's barrel gestures beyond the pinch.
 *
 * The pinch already rides the ordinary side-button routes
 * ([InteractionController.FOCUS_PEN_PRO_PINCH_KEYCODE], 194, through
 * [StylusButtonLatch] and [ButtonClick]). Double-press and the two slides are
 * different: HyperOS only delivers them to a package that has asked the
 * on-device Pencil Engine to enable barrel gestures (see
 * `com.xnotes.platform.XiaomiPencilEngine`), and then each arrives at the
 * focused window as one momentary key press — a down with no repeats and an
 * up a few milliseconds later, measured on engine 0.3.2 in upstream #378.
 *
 * The codes are Android's generic gamepad buttons 8-10, so a gamepad can send
 * them too. A gesture is therefore only claimed when it plausibly came from
 * the pen: either the input device names itself as the Focus Pen (the barrel
 * showed up as "Xiaomi Focus Pen Pro Mouse" in the #378 report), or this app
 * currently holds an enabled Pencil Engine session, which is the state in
 * which HyperOS delivers the keys at all. The device name alone is not
 * required, because it is only verified on one tablet and may differ on
 * another HyperOS build.
 */
object FocusPenPro {

    enum class Gesture { DOUBLE_PRESS, SLIDE_UP, SLIDE_DOWN }

    const val DOUBLE_PRESS_KEYCODE = KeyEvent.KEYCODE_BUTTON_8 // 195
    const val SLIDE_UP_KEYCODE = KeyEvent.KEYCODE_BUTTON_9 // 196
    const val SLIDE_DOWN_KEYCODE = KeyEvent.KEYCODE_BUTTON_10 // 197

    /** The barrel gesture [keyCode] carries, or null for every other key (the pinch included). */
    fun gestureFor(keyCode: Int): Gesture? = when (keyCode) {
        DOUBLE_PRESS_KEYCODE -> Gesture.DOUBLE_PRESS
        SLIDE_UP_KEYCODE -> Gesture.SLIDE_UP
        SLIDE_DOWN_KEYCODE -> Gesture.SLIDE_DOWN
        else -> null
    }

    /** Whether an input device name is the Focus Pen's barrel, as far as one report can say. */
    fun isPenDevice(deviceName: String?): Boolean =
        deviceName != null && deviceName.contains("Focus Pen", ignoreCase = true)

    /**
     * Whether [keyCode] should be taken as a barrel gesture rather than left to
     * fall through as an ordinary (possibly gamepad) key. A device that reports
     * itself as a gamepad or joystick is never the pen, session or no session:
     * its buttons 8-10 are its own, and claiming them would swallow them into
     * eraser toggles and ink cycles. (The pen's barrel reports as a mouse-like
     * device, never with gamepad sources.)
     */
    fun shouldClaim(keyCode: Int, deviceName: String?, engineSessionActive: Boolean, deviceSources: Int = 0): Boolean {
        if (gestureFor(keyCode) == null) return false
        // Full-source comparisons: SOURCE_GAMEPAD carries SOURCE_CLASS_BUTTON, which
        // keyboards and d-pads carry too, so a bare `and` would call every keyboard a
        // gamepad and silence the pen on devices that name it something else.
        val gamepad = (deviceSources and android.view.InputDevice.SOURCE_GAMEPAD) == android.view.InputDevice.SOURCE_GAMEPAD ||
            (deviceSources and android.view.InputDevice.SOURCE_JOYSTICK) == android.view.InputDevice.SOURCE_JOYSTICK
        if (gamepad && !isPenDevice(deviceName)) return false
        return engineSessionActive || isPenDevice(deviceName)
    }

    /**
     * The tool a width step tunes: the armed one when it has a width worth
     * stepping, otherwise the pen, so a slide while panning still sets up the
     * next stroke instead of doing nothing.
     */
    fun widthTool(armed: Tool): Tool =
        if (armed.isStroke || armed == Tool.ERASER || armed == Tool.TAPE) armed else Tool.PEN

    /**
     * [current] moved one slider step in [direction] (+1 thicker, -1 thinner),
     * on the same grid and inside the same range as the tool's width slider, so
     * the width a slide lands on is one the popup can show.
     */
    fun steppedWidth(tool: Tool, current: Double, direction: Int): Double =
        ToolConversions.snapWidth(tool, current + direction.coerceIn(-1, 1) * ToolConversions.WIDTH_STEP)

    /**
     * The lecture-note inks a slide cycles through by default: black, red, blue,
     * green, in that order. They are the light palette's own swatches for those
     * hues (the set tuned to read on paper), taken by value rather than by slot,
     * so the cycle stays these four even when the toolbar swatches are recoloured
     * or the chrome is dark. Ink colour is global across stroke tools, so one
     * cycle serves the pen, the highlighter and the rest alike.
     */
    val INK_CYCLE: List<Rgba> = listOf(InkPalette.light[1], InkPalette.light[6], InkPalette.light[7], InkPalette.light[5])

    /**
     * Where in [INK_CYCLE] a slide in [direction] (+1 forward, -1 back) lands
     * from [current], wrapping at both ends. An ink outside the cycle (a toolbar
     * pick, a custom colour) has no place in the order to step from, so the first
     * slide either way lands on black, the head of the cycle, and the next slide
     * steps from there.
     */
    fun cycledInkIndex(current: Rgba, direction: Int): Int {
        val at = INK_CYCLE.indexOf(current)
        if (at < 0) return 0
        return Math.floorMod(at + direction.coerceIn(-1, 1), INK_CYCLE.size)
    }

    /** The tool an ink slide recolours: the armed stroke tool (or tape, the other tool that
     *  draws in an ink of its own), otherwise the pen, so a slide while erasing or panning
     *  still sets up the next stroke. */
    fun inkTool(armed: Tool): Tool =
        if (armed.isStroke || armed == Tool.TAPE) armed else Tool.PEN

    /** The colour [config] actually draws in over the global [ink]: its override when the
     *  tool is pinned to one, the ink otherwise. A slide steps from this, not from a global
     *  ink the pinned tool was never using. */
    fun drawnInk(config: ToolConfig, ink: Rgba): Rgba = config.colorOverride ?: ink

    /**
     * [config] following the global ink again. A tool can be pinned to a colour of its own
     * in its popup, and a toolbar pick deliberately leaves that pin alone — but a barrel
     * slide is the pen in the hand saying "this colour, now", with a HUD naming it, so the
     * armed tool's pin comes off rather than the HUD and the stroke disagreeing. Tools that
     * are not armed keep their pins; sliding while one is armed is what unpins it.
     */
    fun unpinned(config: ToolConfig): ToolConfig =
        if (config.colorOverride == null) config else config.copy(colorOverride = null)

    /**
     * Where a double-press lands from [armed]: the pen and the eraser, and nothing else.
     * The ordinary eraser toggle returns to whatever tool it replaced, which after a
     * highlighter or a lasso is a tool the hand was not expecting; the barrel is pressed
     * without looking, so it has exactly two states. Anything but the eraser goes to the
     * eraser first (the press means "take this off"), and the next press is the pen.
     */
    fun penEraserNext(armed: Tool): Tool = if (armed == Tool.ERASER) Tool.PEN else Tool.ERASER
}
