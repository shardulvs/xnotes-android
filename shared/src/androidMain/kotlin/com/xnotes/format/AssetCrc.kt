package com.xnotes.format

import java.io.File
import java.io.FileInputStream
import java.util.zip.CRC32

internal object AssetCrc {

    private const val MAX_ENTRIES = 64

    private val cache = object : LinkedHashMap<String, Long>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>?): Boolean =
            size > MAX_ENTRIES
    }

    fun of(file: File): Long {
        val key = "${file.path}|${file.length()}|${file.lastModified()}"
        synchronized(cache) { cache[key] }?.let { return it }
        val crc = compute(file)
        synchronized(cache) { cache[key] = crc }
        return crc
    }

    private fun compute(file: File): Long {
        val crc = CRC32()
        val buf = ByteArray(64 * 1024)
        FileInputStream(file).use { input ->
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                crc.update(buf, 0, n)
            }
        }
        return crc.value
    }
}
