package com.xnotes.core.util

import com.xnotes.kio.KFileHandle
import com.xnotes.kio.Sha256

enum class StagedCopy {
    DONE,

    REDO,

    LEAVE,
    ;

    companion object {
        private const val HEAD = 64 * 1024
        private const val END = 4096

        fun of(target: KFileHandle, staged: KFileHandle, oldSize: Long, oldEnd: String): StagedCopy =
            of(target.reader(), staged.reader(), oldSize, oldEnd)

        internal fun of(target: StagedReader, staged: StagedReader, oldSize: Long, oldEnd: String): StagedCopy {
            val t = target.size()
            val s = staged.size()
            if (t == s && sameAt(target, staged, 0L, HEAD) && sameAt(target, staged, maxOf(0L, s - END), END)) return DONE
            if (t == oldSize && endHash(target) == oldEnd) return REDO
            // Every byte it has is the copy's: the copy stopped there.
            if (t < s && sameAt(target, staged, 0L, HEAD) && sameAt(target, staged, maxOf(0L, t - END), END)) return REDO
            return LEAVE
        }

        fun endHash(ch: KFileHandle): String = endHash(ch.reader())

        internal fun endHash(ch: StagedReader): String {
            val size = ch.size()
            val bytes = bytesAt(ch, maxOf(0L, size - END), minOf(size, END.toLong()).toInt())
            return Sha256.hex(bytes)
        }

        private fun sameAt(a: StagedReader, b: StagedReader, at: Long, len: Int): Boolean {
            val n = minOf(len.toLong(), a.size() - at).toInt()
            if (n <= 0) return true
            if (at + n > b.size()) return false
            return bytesAt(a, at, n).contentEquals(bytesAt(b, at, n))
        }

        private fun bytesAt(ch: StagedReader, at: Long, len: Int): ByteArray {
            val bytes = ByteArray(len)
            var offset = 0
            while (offset < len) {
                val count = ch.read(at + offset, bytes, offset, len - offset)
                if (count < 0) break
                offset += count
            }
            return bytes
        }
    }
}

internal interface StagedReader {
    fun size(): Long
    fun read(at: Long, bytes: ByteArray, offset: Int, length: Int): Int
}

private fun KFileHandle.reader(): StagedReader = object : StagedReader {
    override fun size() = this@reader.size()
    override fun read(at: Long, bytes: ByteArray, offset: Int, length: Int) = this@reader.read(at, bytes, offset, length)
}
