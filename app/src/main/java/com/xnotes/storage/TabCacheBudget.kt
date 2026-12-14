package com.xnotes.storage

internal object TabCacheBudget {
    const val STEP_MB = 4
    private const val MAX_MB = 128
    // Parsed strokes and text can occupy many times their expanded ZIP size.
    private const val EXPANSION = 12

    fun normalize(mb: Int): Int = if (mb <= 0) 0 else mb.coerceIn(STEP_MB, MAX_MB) / STEP_MB * STEP_MB

    fun maxMb(heap: Long = Runtime.getRuntime().maxMemory()): Int =
        normalize((heap / EXPANSION shr 20).coerceIn(1L, MAX_MB.toLong()).toInt())

    fun automaticMb(heap: Long = Runtime.getRuntime().maxMemory()): Int =
        minOf(16, maxMb(heap / 2))

    fun limitBytes(setting: Int, heap: Long, available: Long): Long {
        val mb = if (setting <= 0) automaticMb(heap) else minOf(normalize(setting), maxMb(heap))
        return minOf(mb.toLong() shl 20, available.coerceAtLeast(0) / EXPANSION)
    }
}
