package com.xnotes.ui

import org.junit.Assert.*
import org.junit.Test

class SplitPairSelectionTest {
    private val map=BrowseEntry("graph.xmap","content://library/graph",false)
    private val note=BrowseEntry("note.xnote","content://library/note",false)

    @Test fun oneMapAndOneNoteAreRefusedInBothOrders() {
        assertNull(splitPairSelection(listOf(map,note)))
        assertNull(splitPairSelection(listOf(note,map)))
    }

    @Test fun twoNotesKeepTheirExistingSelectionOrder() {
        val other=note.copy(name="second.xnote",documentUri="content://library/second")
        assertEquals(listOf(other.documentUri,note.documentUri),splitPairSelection(listOf(other,note)))
    }

    @Test fun directoriesDuplicateUrisAndUnrecognisedFilesHaveNoTwoFileAction() {
        assertNull(splitPairSelection(listOf(note,map.copy(isDir=true))))
        assertNull(splitPairSelection(listOf(note,note.copy(name="alias.xnote"))))
        assertNull(splitPairSelection(listOf(note,map.copy(name="raw.json"))))
    }

    @Test fun twoMapsAndSavedSplitAreNotSupportedPairs() {
        assertNull(splitPairSelection(listOf(map,map.copy(documentUri="content://library/other"))))
        assertNull(splitPairSelection(listOf(map,note.copy(name="sketch.xcanvas",documentUri="content://library/sketch"))))
        assertNull(splitPairSelection(listOf(note,map.copy(name="saved.xsplit"))))
    }

    @Test fun aCanvasPairsWithANoteOrAnotherCanvas() {
        val sketch=note.copy(name="sketch.xcanvas",documentUri="content://library/sketch")
        val other=sketch.copy(name="other.xcanvas",documentUri="content://library/other")
        assertEquals(listOf(note.documentUri,sketch.documentUri),splitPairSelection(listOf(note,sketch)))
        assertEquals(listOf(sketch.documentUri,other.documentUri),splitPairSelection(listOf(sketch,other)))
    }

    @Test fun aPaneHomeCanAllowWholeWorkspaceNativePairsWithoutExposingMapPairs() {
        val other=note.copy(name="second.xnote",documentUri="content://library/second")
        assertEquals(listOf(note.documentUri,other.documentUri),
            splitPairSelection(listOf(note,other),allowNativePairs=true))
        assertNull(splitPairSelection(listOf(note,map),allowNativePairs=true))
        assertNull(splitPairSelection(listOf(note,other),allowNativePairs=false))
        assertNull(splitPairSelection(listOf(map,note),allowNativePairs=false))
    }
}
