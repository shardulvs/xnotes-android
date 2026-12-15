package com.xnotes.core.sync

import org.junit.Assert.assertEquals
import org.junit.Test

class HelperMergeTest {

    @Test fun eachSideKeepsWhatOnlyItChanged() {
        val base = mapOf("a" to "red", "b" to "blue", "c" to "green")
        val mine = mapOf("a" to "pink", "b" to "blue", "c" to "green")
        val theirs = mapOf("a" to "red", "b" to "blue", "d" to "teal")
        assertEquals(mapOf("a" to "pink", "b" to "blue", "d" to "teal"), HelperMerge.maps(base, mine, theirs, mineNewer = false))
    }

    @Test fun anEntryBothChangedKeepsTheNewerSide() {
        val base = mapOf("a" to "red")
        assertEquals(mapOf("a" to "pink"), HelperMerge.maps(base, mapOf("a" to "pink"), mapOf("a" to "teal"), mineNewer = true))
        assertEquals(mapOf("a" to "teal"), HelperMerge.maps(base, mapOf("a" to "pink"), mapOf("a" to "teal"), mineNewer = false))
    }

    @Test fun withNoBaseBothSidesAreKept() {
        assertEquals(
            mapOf("a" to "red", "b" to "blue"),
            HelperMerge.maps(null, mapOf("a" to "red"), mapOf("b" to "blue"), mineNewer = false),
        )
    }

    @Test fun pinsRemovedOnEitherSideGoAndAddedOnesStay() {
        val base = listOf("x", "y", "z")
        val mine = listOf("x", "z", "m")
        val theirs = listOf("x", "y", "t")
        assertEquals(listOf("x", "m", "t"), HelperMerge.lists(base, mine, theirs))
        assertEquals(listOf("x", "y", "t"), HelperMerge.lists(null, listOf("x", "y"), listOf("y", "t")))
    }

    @Test fun ignoreLinesKeepWhatEitherAddedOnce() {
        val base = listOf("# mine", "", "*.pdf")
        val mine = listOf("# mine", "", "*.pdf", "/a.xnote")
        val theirs = listOf("# mine", "", "/b.xnote")
        assertEquals(listOf("# mine", "", "/a.xnote", "/b.xnote"), HelperMerge.lines(base, mine, theirs))
        assertEquals(listOf("/a.xnote", "/b.xnote"), HelperMerge.lines(null, listOf("/a.xnote"), listOf("/a.xnote", "/b.xnote")))
        assertEquals(listOf("", "", "x"), HelperMerge.lines(listOf("", ""), listOf("", "", "x"), listOf("", "")))
    }
}
