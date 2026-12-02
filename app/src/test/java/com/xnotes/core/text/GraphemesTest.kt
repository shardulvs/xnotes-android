package com.xnotes.core.text

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class GraphemesTest {
    @Test
    fun aThaiVowelStaysOnItsConsonant() {
        // ปี = ป + the zero-width mark ี
        assertArrayEquals(intArrayOf(1), Graphemes.inner("ปี"))
        assertEquals(2, Graphemes.step("ปี", 0, 1))
        assertEquals(0, Graphemes.step("ปี", 2, -1))
    }

    @Test
    fun aHindiMatraStaysOnItsLetter() {
        // के = क + े
        assertArrayEquals(intArrayOf(1), Graphemes.inner("के ख"))
        assertEquals(2, Graphemes.step("के ख", 0, 1))
    }

    @Test
    fun plainTextHasNoInnerOffsets() {
        assertArrayEquals(IntArray(0), Graphemes.inner("hello"))
        assertEquals(3, Graphemes.step("hello", 2, 1))
    }

    @Test
    fun aTapPastAZeroWidthMarkLandsAfterIt() {
        // ป is 10 wide, ี adds nothing: boundaries 1 and 2 tie, and 1 is inside the cluster.
        val line = PlacedLine(
            0, 0, 2, 0.0, 10.0, 12.0, doubleArrayOf(0.0, 10.0, 10.0),
            emptyList(), emptyList(), null, false, 0.0, 0.0, inner = intArrayOf(1),
        )
        assertEquals(2, line.offsetAt(11.0))
        assertEquals(0, line.offsetAt(2.0))
    }
}
