package com.xnotes.platform

import android.app.ActivityManager
import android.content.Context

object DeviceMemory {
    @Volatile private var total = -1L

    fun total(context: Context): Long {
        if (total >= 0) return total
        val info = ActivityManager.MemoryInfo()
        val am = context.applicationContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        am?.getMemoryInfo(info)
        return info.totalMem.coerceAtLeast(0).also { total = it }
    }
}
