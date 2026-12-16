package com.xnotes.core.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The ignore file's rules, mostly the examples of gitignore(5). */
class SyncIgnoreTest {

    private fun ignore(vararg lines: String) = SyncIgnore(lines.joinToString("\n"))

    @Test fun aNameWithoutSlashMatchesAtAnyDepth() {
        val i = ignore("hello.*")
        assertTrue(i.ignored("hello.xnote", false))
        assertTrue(i.ignored("a/hello.pdf", false))
        assertFalse(i.ignored("ahello.xnote", false))
    }

    @Test fun aLeadingSlashAnchorsAtTheTop() {
        val i = ignore("/hello.*")
        assertTrue(i.ignored("hello.xnote", false))
        assertFalse(i.ignored("a/hello.xnote", false))
    }

    @Test fun aMiddleSlashAnchorsToo() {
        for (i in listOf(ignore("doc/frotz"), ignore("/doc/frotz"))) {
            assertTrue(i.ignored("doc/frotz", true))
            assertFalse(i.ignored("a/doc/frotz", true))
        }
    }

    @Test fun aTrailingSlashMatchesFoldersOnly() {
        val i = ignore("frotz/")
        assertTrue(i.ignored("frotz", true))
        assertTrue(i.ignored("a/frotz", true))
        assertFalse(i.ignored("frotz", false))
        assertTrue(i.ignored("frotz/inside.xnote", false))
    }

    @Test fun aStarStopsAtSlashes() {
        val i = ignore("foo/*")
        assertTrue(i.ignored("foo/test.xnote", false))
        assertTrue(i.ignored("foo/bar", true))
        assertFalse(i.ignored("foo", true))
        // Not matched itself, but foo/bar above it is.
        assertTrue(i.ignored("foo/bar/hello.xnote", false))
    }

    @Test fun doubleStars() {
        val lead = ignore("**/foo")
        assertTrue(lead.ignored("foo", false))
        assertTrue(lead.ignored("a/b/foo", false))
        val under = ignore("**/foo/bar")
        assertTrue(under.ignored("x/foo/bar", false))
        assertFalse(under.ignored("x/foo/y/bar", false))
        val trailing = ignore("abc/**")
        assertTrue(trailing.ignored("abc/x.xnote", false))
        assertTrue(trailing.ignored("abc/x/y.xnote", false))
        assertFalse(trailing.ignored("abc", true))
        val middle = ignore("a/**/b")
        assertTrue(middle.ignored("a/b", false))
        assertTrue(middle.ignored("a/x/b", false))
        assertTrue(middle.ignored("a/x/y/b", false))
        assertFalse(middle.ignored("a/xb", false))
    }

    @Test fun theLastMatchingLineWins() {
        val i = ignore("*.pdf", "!keep.pdf")
        assertTrue(i.ignored("a.pdf", false))
        assertFalse(i.ignored("keep.pdf", false))
        assertTrue(ignore("!keep.pdf", "*.pdf").ignored("keep.pdf", false))
    }

    @Test fun everythingButOneFolder() {
        val i = ignore("# exclude everything except directory foo/bar", "/*", "!/foo", "/foo/*", "!/foo/bar")
        assertTrue(i.ignored("top.xnote", false))
        assertTrue(i.ignored("foo/baz.xnote", false))
        assertFalse(i.ignored("foo/bar", true))
        assertFalse(i.ignored("foo/bar/deep/x.xnote", false))
    }

    @Test fun nothingUnderAnIgnoredFolderComesBack() {
        val i = ignore("secret/", "!secret/keep.xnote")
        assertTrue(i.ignored("secret/keep.xnote", false))
    }

    @Test fun commentsBlanksAndEscapes() {
        val i = ignore("", "# a comment", "\\#hash.xnote", "\\!bang.xnote", "   ")
        assertTrue(i.ignored("#hash.xnote", false))
        assertTrue(i.ignored("!bang.xnote", false))
        assertFalse(i.ignored("# a comment", false))
    }

    @Test fun trailingSpacesGoUnlessEscaped() {
        assertTrue(ignore("a.xnote   ").ignored("a.xnote", false))
        assertTrue(ignore("b\\ ").ignored("b ", false))
        assertFalse(ignore("b\\ ").ignored("b", false))
    }

    @Test fun windowsLineEndsAndAByteOrderMark() {
        val i = SyncIgnore("﻿a.xnote\r\nb.xnote\r\n")
        assertTrue(i.ignored("a.xnote", false))
        assertTrue(i.ignored("b.xnote", false))
    }

    @Test fun caseIsFolded() {
        assertTrue(ignore("*.PDF").ignored("Paper.pdf", false))
        assertTrue(ignore("/Maths/").ignored("maths/week 1.xnote", false))
    }

    @Test fun aLineThatCannotBeReadNeverMatches() {
        val i = ignore("[abc", "\\", "*.pdf")
        assertFalse(i.ignored("[abc", false))
        assertTrue(i.ignored("a.pdf", false))
    }

    @Test fun theIgnoreFileItselfAlwaysSyncs() {
        val i = ignore("*", ".xnote/")
        assertFalse(i.ignored(SyncPaths.IGNORE_PATH, false))
        assertTrue(i.ignored(".xnote/pins.json", false))
    }

    @Test fun dontSyncWritesALineForExactlyThatPath() {
        for (path in listOf("Maths/Week 1.xnote", "a [draft]*?.xnote", "back\\slash.xnote", "!bang.xnote", "#hash.pdf", "space .xnote ")) {
            val line = SyncIgnore.lineFor(path, folder = false)
            val i = SyncIgnore(line)
            assertTrue(line, i.ignored(path, false))
            assertFalse(line, i.ignored("x/$path", false))
            assertFalse(line, i.ignored("${path}x", false))
        }
        assertEquals("/Maths/Week 1.xnote", SyncIgnore.lineFor("Maths/Week 1.xnote", false))
        assertEquals("/a \\[draft]\\*\\?.xnote", SyncIgnore.lineFor("a [draft]*?.xnote", false))
        val folder = SyncIgnore.lineFor("Maths/Old", folder = true)
        assertEquals("/Maths/Old/", folder)
        assertTrue(SyncIgnore(folder).ignored("Maths/Old/a.xnote", false))
        assertFalse(SyncIgnore(folder).ignored("Maths/Older/a.xnote", false))
    }

    @Test fun addingAndRemovingKeepEveryOtherLine() {
        val hand = "# mine\n*.pdf\n"
        val added = SyncIgnore.adding(hand, "/a.xnote")
        assertEquals("# mine\n*.pdf\n/a.xnote\n", added)
        assertEquals(hand, SyncIgnore.removing(added, "/a.xnote"))
        assertEquals("x\n/a.xnote\n", SyncIgnore.adding("x", "/a.xnote"))
        assertEquals("/a.xnote\n", SyncIgnore.adding("", "/a.xnote"))
        assertEquals("b\r\n", SyncIgnore.removing("/a.xnote\r\nb\r\n", "/a.xnote"))
    }

    @Test fun everythingKeepsAllButTheIgnoreFileOut() {
        val i = SyncIgnore(SyncIgnore.EVERYTHING + "\n")
        assertTrue(i.ignored("a.xnote", false))
        assertTrue(i.ignored("Maths/m.xnote", false))
        assertTrue(i.ignored(".xnote/pins.json", false))
        assertFalse(i.ignored(SyncPaths.IGNORE_PATH, false))
        assertTrue(SyncIgnore.EVERYTHING in SyncIgnore.lines("x\r\n/*\r\n"))
        assertFalse(SyncIgnore.EVERYTHING in SyncIgnore.lines("/*.xnote\n"))
    }
}
