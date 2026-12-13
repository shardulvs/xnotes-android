package com.xnotes.format

import com.xnotes.kio.PositionedFile
import okio.Inflater
import okio.InflaterSource
import okio.Source
import okio.use

object ZipTail {

    private const val EOCD_SIG = 0x06054b50
    private const val CD_SIG = 0x02014b50
    private const val EOCD_LEN = 22
    private const val CD_FIXED = 46
    private const val LOCAL_SIG = 0x04034b50
    private const val LOCAL_HEADER = 30

    private const val MAX_U32 = 0xFFFFFFFFL

    class Entry(
        val name: String,
        val method: Int,
        val localOffset: Long,
        val size: Long,
        val record: ByteArray,
    )

    class Directory(val entries: List<Entry>, val offset: Long) {

        fun sameAs(other: Directory): Boolean =
            offset == other.offset && entries.size == other.entries.size &&
                entries.indices.all { entries[it].record.contentEquals(other.entries[it].record) }
    }

    fun read(ch: PositionedFile, allowComment: Boolean = false): Directory? {
        val size = ch.size()
        if (size < EOCD_LEN) return null
        // The end record sits last, after a comment of up to 64K that this never writes.
        val span = minOf(size, (EOCD_LEN + 0xFFFF).toLong()).toInt()
        val tail = ch.bytesAt(size - span, span) ?: return null
        var at = -1
        for (i in span - EOCD_LEN downTo 0) {
            if (tail.getInt(i) == EOCD_SIG && i + EOCD_LEN + (tail.getShort(i + 20).toInt() and 0xffff) == span) {
                at = i
                break
            }
        }
        if (at < 0) return null
        val count = tail.getShort(at + 10)
        val cdSize = tail.getInt(at + 12).toLong() and MAX_U32
        val cdOffset = tail.getInt(at + 16).toLong() and MAX_U32
        val commentLen = tail.getShort(at + 20)
        if (count == 0xFFFF || cdSize == MAX_U32 || cdOffset == MAX_U32) return null // zip64
        if ((!allowComment && commentLen != 0) || cdOffset + cdSize != size - commentLen - EOCD_LEN || cdSize > Int.MAX_VALUE) return null
        val cd = ch.bytesAt(cdOffset, cdSize.toInt()) ?: return null
        val entries = ArrayList<Entry>(count)
        var p = 0
        repeat(count) {
            if (p + CD_FIXED > cdSize || cd.getInt(p) != CD_SIG) return null
            val nameLen = cd.getShort(p + 28)
            val extraLen = cd.getShort(p + 30)
            val cmtLen = cd.getShort(p + 32)
            val len = CD_FIXED + nameLen + extraLen + cmtLen
            if (p + len > cdSize) return null
            val record = cd.copyOfRange(p, p + len)
            entries.add(
                Entry(
                    name = record.decodeToString(CD_FIXED, CD_FIXED + nameLen),
                    method = cd.getShort(p + 10),
                    localOffset = cd.getInt(p + 42).toLong() and MAX_U32,
                    size = cd.getInt(p + 24).toLong() and MAX_U32,
                    record = record,
                ),
            )
            p += len
        }
        return Directory(entries, cdOffset)
    }

    fun <T> readEntry(ch: PositionedFile, name: String, reader: (Source) -> T): T? {
        val entry = read(ch)?.entries?.firstOrNull { it.name == name } ?: return null
        return readEntry(ch, entry, reader)
    }

    fun <T> readEntry(ch: PositionedFile, entry: Entry, reader: (Source) -> T): T? {
        val head = ch.bytesAt(entry.localOffset, LOCAL_HEADER) ?: return null
        if (head.getInt(0) != LOCAL_SIG) return null
        val start = entry.localOffset + LOCAL_HEADER + head.getShort(26) + head.getShort(28)
        val length = entry.record.u32(20)
        require(start + length <= ch.size() && entry.method in setOf(0, 8))
        val raw = FileRegion(ch, start, length).sourceAt(0)
        return (if (entry.method == 8) InflaterSource(raw, Inflater(true)) else raw).use(reader)
    }

    fun splice(
        dest: PositionedFile,
        tailStart: Long,
        keep: List<Entry>,
        tail: PositionedFile,
        tailDir: Directory,
    ): Long {
        val dataLen = tailDir.offset // the tail zip's entries end where its directory begins
        var cdLen = 0L
        for (e in keep) cdLen += e.record.size
        for (e in tailDir.entries) cdLen += e.record.size
        val cdAt = tailStart + dataLen
        if (cdAt + cdLen + EOCD_LEN > MAX_U32) return -1
        if (keep.size + tailDir.entries.size > 0xFFFF) return -1

        var pos = tailStart
        if (tail.copyPrefixTo(dest, pos, dataLen) != dataLen) return -1
        pos += dataLen
        for (e in keep) pos += writeAt(dest, pos, e.record)
        for (e in tailDir.entries) {
            // The only thing in a directory record that moved: where its local header now starts.
            val moved = e.record.copyOf()
            putU32(moved, 42, e.localOffset + tailStart)
            pos += writeAt(dest, pos, moved)
        }
        val end = ByteArray(EOCD_LEN)
        putU32(end, 0, EOCD_SIG.toLong())
        putU16(end, 8, keep.size + tailDir.entries.size) // entries on this disk
        putU16(end, 10, keep.size + tailDir.entries.size) // entries in total
        putU32(end, 12, cdLen)
        putU32(end, 16, cdAt)
        pos += writeAt(dest, pos, end)
        dest.truncate(pos)
        return pos
    }

    private fun ByteArray.getShort(at: Int): Int = (this[at].toInt() and 255) or ((this[at + 1].toInt() and 255) shl 8)
    private fun ByteArray.getInt(at: Int): Int = getShort(at) or (getShort(at + 2) shl 16)
    private fun writeAt(ch: PositionedFile, at: Long, bytes: ByteArray): Long {
        ch.write(at, bytes, 0, bytes.size)
        return bytes.size.toLong()
    }

    private fun putU16(b: ByteArray, at: Int, v: Int) {
        b[at] = (v and 0xFF).toByte()
        b[at + 1] = ((v ushr 8) and 0xFF).toByte()
    }

    private fun putU32(b: ByteArray, at: Int, v: Long) {
        b[at] = (v and 0xFF).toByte()
        b[at + 1] = ((v ushr 8) and 0xFF).toByte()
        b[at + 2] = ((v ushr 16) and 0xFF).toByte()
        b[at + 3] = ((v ushr 24) and 0xFF).toByte()
    }
}
