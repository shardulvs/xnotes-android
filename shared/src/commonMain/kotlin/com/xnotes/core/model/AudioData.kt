package com.xnotes.core.model

import com.xnotes.core.pal.AssetFile as File

class AudioData(
    val file: File,
    val ext: String,
    val durationMs: Int,
    val peaks: ByteArray,
) {
    fun withPeaks(p: ByteArray) = AudioData(file, ext, durationMs, p)

    companion object {
        const val PEAK_BINS = 256

        fun peaksOf(levels: FloatArray, count: Int = levels.size, bins: Int = PEAK_BINS): ByteArray {
            if (count <= 0) return ByteArray(0)
            val out = ByteArray(bins)
            for (b in 0 until bins) {
                val from = (b.toLong() * count / bins).toInt()
                val to = maxOf(from + 1, ((b + 1).toLong() * count / bins).toInt()).coerceAtMost(count)
                var m = 0f
                for (i in from until to) if (levels[i] > m) m = levels[i]
                out[b] = (m.coerceIn(0f, 1f) * 255f + 0.5f).toInt().toByte()
            }
            return out
        }
    }
}
