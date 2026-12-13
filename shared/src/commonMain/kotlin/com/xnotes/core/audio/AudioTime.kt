package com.xnotes.core.audio

object AudioTime {

    fun format(ms: Int, long: Boolean = ms >= 3_600_000): String {
        val s = (ms.coerceAtLeast(0) / 1000)
        val sec = s % 60
        val min = s / 60 % 60
        val hours = s / 3600
        fun two(value: Int) = value.toString().padStart(2, '0')
        return if (long || hours > 0) "$hours:${two(min)}:${two(sec)}" else "${two(s / 60)}:${two(sec)}"
    }
}
