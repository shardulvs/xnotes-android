package com.xnotes.core.pdf

object ToUnicode {

    private const val BLOCK = 100

    fun cmap(entries: List<Pair<Int, String>>): String {
        val usable = entries.filter { it.first in 0..255 }.map { it.first to clean(it.second) }
        val sb = StringBuilder(128 + usable.size * 16)
        sb.append("/CIDInit /ProcSet findresource begin\n")
        sb.append("12 dict begin\n")
        sb.append("begincmap\n")
        sb.append("/CIDSystemInfo << /Registry (Adobe) /Ordering (UCS) /Supplement 0 >> def\n")
        sb.append("/CMapName /Adobe-Identity-UCS def\n")
        sb.append("/CMapType 2 def\n")
        sb.append("1 begincodespacerange\n<00> <FF>\nendcodespacerange\n")
        for (block in usable.chunked(BLOCK)) {
            sb.append(block.size).append(" beginbfchar\n")
            for ((code, text) in block) {
                sb.append('<').append(hex2(code)).append("> <")
                for (c in text) sb.append(hex4(c.code))
                sb.append(">\n")
            }
            sb.append("endbfchar\n")
        }
        sb.append("endcmap\n")
        sb.append("CMapName currentdict /CMap defineresource pop\n")
        sb.append("end\nend\n")
        return sb.toString()
    }

    private fun clean(text: String): String {
        val kept = text.filter { it != '\u0000' && it != '﻿' && it != '￾' }
        return kept.ifEmpty { "​" }
    }

    private const val DIGITS = "0123456789ABCDEF"

    private fun hex2(v: Int): String = "${DIGITS[(v shr 4) and 15]}${DIGITS[v and 15]}"

    private fun hex4(v: Int): String =
        "${DIGITS[(v shr 12) and 15]}${DIGITS[(v shr 8) and 15]}${DIGITS[(v shr 4) and 15]}${DIGITS[v and 15]}"
}
