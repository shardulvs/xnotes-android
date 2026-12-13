package com.xnotes.core.pdf

import com.xnotes.core.util.appendCodePoint
import kotlin.math.roundToInt

class PageText(
    private val codepoints: IntArray,
    private val boxes: FloatArray,
    private val flags: ByteArray,
    private val angles: FloatArray?,
) {
    internal val links by lazy { PageLinks.find(this) }

    init {
        require(boxes.size == 4 * codepoints.size && flags.size == codepoints.size) { "misaligned page text" }
        require(angles == null || angles.size == codepoints.size) { "misaligned page text" }
    }

    val length: Int get() = codepoints.size

    fun codepoint(i: Int): Int = codepoints[i]

    fun left(i: Int): Float = boxes[4 * i]

    fun top(i: Int): Float = boxes[4 * i + 1]

    fun right(i: Int): Float = boxes[4 * i + 2]

    fun bottom(i: Int): Float = boxes[4 * i + 3]

    fun hasBox(i: Int): Boolean = right(i) > left(i) && bottom(i) > top(i)

    fun angle(i: Int): Float = angles?.get(i) ?: 0f

    fun quarter(i: Int): Int = (angle(i) / 90f).roundToInt().mod(4)

    fun lineHeight(i: Int): Float = if (quarter(i) % 2 == 1) right(i) - left(i) else bottom(i) - top(i)

    fun isGenerated(i: Int): Boolean = has(i, GENERATED)

    fun isHyphen(i: Int): Boolean = has(i, HYPHEN)

    fun isUnmapped(i: Int): Boolean = has(i, UNMAPPED)

    fun isLineBreak(i: Int): Boolean = codepoints[i] == CR || codepoints[i] == LF

    private fun has(i: Int, bit: Int): Boolean = flags[i].toInt() and bit != 0

    fun text(from: Int = 0, to: Int = length): String {
        val sb = StringBuilder(to - from)
        for (i in from until to) {
            when (val cp = codepoints[i]) {
                0 -> Unit
                CR -> if (i + 1 >= to || codepoints[i + 1] != LF) sb.append('\n')
                else -> sb.appendCodePoint(cp)
            }
            if (isHyphen(i) && i + 1 < to && !isLineBreak(i + 1)) sb.append('\n')
        }
        return sb.toString()
    }

    companion object {
        const val GENERATED = 1
        const val HYPHEN = 2
        const val UNMAPPED = 4

        private const val CR = '\r'.code
        private const val LF = '\n'.code
    }
}
