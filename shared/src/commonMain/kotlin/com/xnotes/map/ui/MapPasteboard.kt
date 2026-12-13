package com.xnotes.map.ui

import kotlin.concurrent.Volatile
import com.xnotes.map.MapFragment

object MapPasteboard {
    @Volatile var fragment: MapFragment? = null
}
