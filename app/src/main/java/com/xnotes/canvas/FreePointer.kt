package com.xnotes.canvas

import com.xnotes.core.tools.Tool

object FreePointer {
    fun isFree(armed: Tool, effective: Tool, isFinger: Boolean): Boolean =
        effective == Tool.PAN && (isFinger || armed == Tool.PAN)
}
