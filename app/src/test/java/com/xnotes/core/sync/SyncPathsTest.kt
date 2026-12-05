package com.xnotes.core.sync

import com.xnotes.core.sync.SyncPaths.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncPathsTest {

    @Test fun documentsAndFoldersSync() {
        assertEquals(Kind.DOCUMENT, SyncPaths.kind("Maths/Week 1.xnote", false))
        assertEquals(Kind.DOCUMENT, SyncPaths.kind("Board.xcanvas", false))
        assertEquals(Kind.DOCUMENT, SyncPaths.kind("Papers/paper.pdf", false))
        assertEquals(Kind.FOLDER, SyncPaths.kind("Maths/Algebra", true))
    }

    @Test fun otherFilesAndHiddenOnesDoNot() {
        assertEquals(Kind.IGNORED, SyncPaths.kind("notes.txt", false))
        assertEquals(Kind.IGNORED, SyncPaths.kind(".hidden/a.xnote", false))
        assertEquals(Kind.IGNORED, SyncPaths.kind(".stfolder", true))
        assertEquals(Kind.IGNORED, SyncPaths.kind("", true))
    }

    @Test fun sidecarsAndTheirHelpersSync() {
        assertEquals(Kind.FOLDER, SyncPaths.kind(".xnote", true))
        assertEquals(Kind.FOLDER, SyncPaths.kind("Maths/.xnote", true))
        assertEquals(Kind.HELPER, SyncPaths.kind(".xnote/pins.json", false))
        assertEquals(Kind.HELPER, SyncPaths.kind(".xnote/color-names.json", false))
        assertEquals(Kind.HELPER, SyncPaths.kind("Maths/.xnote/colors.json", false))
        assertEquals(Kind.FOLDER, SyncPaths.kind(".xnote/templates", true))
        assertEquals(Kind.TEMPLATE, SyncPaths.kind(".xnote/templates/Dots.xtemplate", false))
    }

    @Test fun trashNeverSyncs() {
        assertEquals(Kind.IGNORED, SyncPaths.kind(".xnote/trash", true))
        assertEquals(Kind.IGNORED, SyncPaths.kind(".xnote/trash/123-abc", true))
        assertEquals(Kind.IGNORED, SyncPaths.kind(".xnote/trash/123-abc/Week 1.xnote", false))
        assertEquals(Kind.IGNORED, SyncPaths.kind(".xnote/trash/123-abc/trash.json", false))
        assertEquals(Kind.IGNORED, SyncPaths.kind("Maths/.xnote/templates/a.xtemplate", false))
    }

    @Test fun numberingSkipsTakenNamesAndKeepsTheExtension() {
        assertEquals("a.xnote", SyncPaths.numbered("a.xnote", setOf("b.xnote")))
        assertEquals("a_1.xnote", SyncPaths.numbered("a.xnote", setOf("a.xnote")))
        assertEquals("a_2.xnote", SyncPaths.numbered("A.xnote".lowercase(), setOf("a.xnote", "a_1.xnote")))
        assertEquals("untitled_5_1.xcanvas", SyncPaths.numbered("untitled_5.xcanvas", setOf("untitled_5.xcanvas")))
    }

    @Test fun anotherDevicesCopyIsNamedForIt() {
        assertEquals("Week 1 (Pixel 8).xnote", SyncPaths.fromDevice("Week 1.xnote", "Pixel 8", emptySet()))
        assertEquals("Week 1 (Pixel 8)_1.xnote", SyncPaths.fromDevice("Week 1.xnote", "Pixel 8", setOf("week 1 (pixel 8).xnote")))
        assertEquals("a (Tab S9 FE).pdf", SyncPaths.fromDevice("a.pdf", "Tab/S9 FE", emptySet()))
    }

    @Test fun pathsMoveWithTheirFolder() {
        assertEquals("B/x.xnote", SyncPaths.moved("A/x.xnote", "A", "B"))
        assertEquals("B", SyncPaths.moved("A", "A", "B"))
        assertNull(SyncPaths.moved("AB/x.xnote", "A", "B"))
        assertTrue(SyncPaths.within("a/b/c.xnote", "A/B"))
        assertFalse(SyncPaths.within("ab/c.xnote", "a"))
        assertEquals(listOf("a", "a/b"), SyncPaths.ancestors("a/b/c.xnote"))
        assertEquals(3, SyncPaths.depth("a/b/c.xnote"))
    }
}
