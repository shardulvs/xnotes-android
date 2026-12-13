package com.xnotes.canvas

object CacheBudget {
    const val SCREENS = 12

    const val FLOOR: Long = 64L shl 20

    const val MIN_MB = 64
    const val STEP_MB = 32
    const val MAX_MB = 1024

    fun ceiling(ram: Long): Long = if (ram > 0) ram / 16 else Long.MAX_VALUE

    fun maxMb(ram: Long): Int {
        if (ram <= 0) return MAX_MB
        val quarter = (ram / 4 shr 20).toInt().coerceIn(MIN_MB, MAX_MB)
        return MIN_MB + (quarter - MIN_MB) / STEP_MB * STEP_MB
    }

    fun automatic(widthPx: Int, heightPx: Int, ceiling: Long = Long.MAX_VALUE): Long =
        (SCREENS * 4L * widthPx * heightPx).coerceAtMost(ceiling).coerceAtLeast(FLOOR)
}
