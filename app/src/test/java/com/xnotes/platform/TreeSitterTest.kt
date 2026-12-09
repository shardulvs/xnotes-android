package com.xnotes.platform

import org.junit.Assert.assertEquals
import org.junit.Test

class TreeSitterTest {

    @Test
    fun byteToCharIndexHandlesAsciiAndMultibyte() {
        val text = "a€b" // 'a' (1), '€' (3), 'b' (1) => 5 UTF-8 bytes
        val utf8 = text.toByteArray(Charsets.UTF_8)
        val map = TreeSitterHighlighter.byteToCharIndex(text, utf8.size)
        assertEquals(0, map[0])
        assertEquals(1, map[1])
        assertEquals(2, map[4])
        assertEquals(3, map[5])
    }

    @Test
    fun byteToCharIndexHandlesSurrogatePairs() {
        val text = "x😀y" // 'x' (1), '😀' (4 bytes, 2 chars), 'y' (1) => 6 UTF-8 bytes
        val utf8 = text.toByteArray(Charsets.UTF_8)
        val map = TreeSitterHighlighter.byteToCharIndex(text, utf8.size)
        assertEquals(0, map[0])
        assertEquals(1, map[1])
        assertEquals(3, map[5])
        assertEquals(4, map[6])
    }

    @Test
    fun byteToCharIndexHandlesUnpairedSurrogatesWithoutDrift() {
        val text = "\uD83Dabc" // unpaired surrogate becomes 1-byte '?' in UTF-8 => 4 bytes total
        val utf8 = text.toByteArray(Charsets.UTF_8)
        val map = TreeSitterHighlighter.byteToCharIndex(text, utf8.size)
        assertEquals(0, map[0])
        assertEquals(1, map[1])
        assertEquals(2, map[2])
        assertEquals(3, map[3])
        assertEquals(4, map[4])
    }
}
