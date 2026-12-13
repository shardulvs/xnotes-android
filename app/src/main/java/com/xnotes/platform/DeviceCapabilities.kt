package com.xnotes.platform

import android.content.Context
import android.hardware.input.InputManager
import android.view.InputDevice
import android.view.MotionEvent

object DeviceCapabilities {

    fun hasStylus(context: Context): Boolean = try {
        val im = context.getSystemService(Context.INPUT_SERVICE) as? InputManager
        im != null && im.inputDeviceIds.any { id ->
            im.getInputDevice(id)?.let { isStylusDevice(it) } == true
        }
    } catch (_: Exception) {
        false
    }

    private fun isStylusDevice(dev: InputDevice): Boolean {
        // A paired external pen is a distinct, trustworthy signal on its own.
        if (dev.supportsSource(InputDevice.SOURCE_BLUETOOTH_STYLUS)) return true
        if (!dev.supportsSource(InputDevice.SOURCE_STYLUS)) return false
        // A standalone stylus device (not the touchscreen itself) is a real digitizer.
        if (!dev.supportsSource(InputDevice.SOURCE_TOUCHSCREEN)) return true
        // Otherwise it's the touchscreen advertising stylus in a combined bitmask;
        // trust it only when a pen-only axis (hover distance / tilt — absent on plain
        // capacitive panels) backs it up. A digitizer registers those ranges under a
        // *combined* source (e.g. TOUCHSCREEN | STYLUS), so test the bit rather than
        // querying getMotionRange(axis, SOURCE_STYLUS), which matches the source exactly.
        return dev.motionRanges.any { r ->
            (r.axis == MotionEvent.AXIS_DISTANCE || r.axis == MotionEvent.AXIS_TILT) &&
                (r.source and InputDevice.SOURCE_STYLUS) == InputDevice.SOURCE_STYLUS
        }
    }
}
