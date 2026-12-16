package com.xnotes.core.tabs

import kotlin.math.abs

/** Whether a plain drag on a tab picks it up, judged by its first move past the touch slop. */
object TabPickup {
    /** A drag heading more down than sideways is a pull on the status bar; only a long press lifts a tab that way. */
    fun plainDragPicksUp(dx: Float, dy: Float): Boolean = dy <= abs(dx)
}
