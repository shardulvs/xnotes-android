package com.xnotes.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The scan's judgement without a provider to judge: what is walked, what is taken, when a
 * cached hash may stand for a file, and which trees cannot be one library. The walk itself is
 * DocumentsContract and is for a device.
 */
class LocalTreeTest {

    @Test fun pathsAreNamesJoinedFromTheRoot() {
        assertEquals("数学", childPath("", "数学"))
        assertEquals("数学/線型代数.xnote", childPath("数学", "線型代数.xnote"))
    }

    @Test fun aNameThatIsNotOneSegmentStopsTheScan() {
        assertTrue(isUsableSegment("線型代数.xnote"))
        assertTrue(isUsableSegment(".xnote"))
        assertTrue(isUsableSegment("a\\b.xnote"))
        assertFalse(isUsableSegment(""))
        assertFalse(isUsableSegment("."))
        assertFalse(isUsableSegment(".."))
        assertFalse(isUsableSegment("2026/12.xnote"))
    }

    @Test fun documentsAndSidecarsAreTakenAndTheRestLeftAlone() {
        for (path in listOf(
            "a.xnote", "数学/b.xcanvas", "c.PDF", ".hidden-name.xnote",
            ".xnote/pins.json", "数学/.xnote/colors.json",
            ".xnote/trash/2026-12-10-123456/a.xnote", ".xnote/trash/2026-12-10-123456/trash.json",
            ".xnote/templates/ruled.xnote", ".xnote/.odd/kept.bin",
        )) assertEquals(path, ChildKind.INCLUDE, classifyChild(path, isDirectory = false))

        for (path in listOf("readme.txt", "数学/cover.png", "a.xnote.bak", "no-extension")) {
            assertEquals(path, ChildKind.IGNORE, classifyChild(path, isDirectory = false))
        }
    }

    @Test fun foldersAreWalkedExceptOtherPeoplesHiddenOnes() {
        for (path in listOf("数学", "数学/線型代数", ".xnote", "数学/.xnote", ".xnote/trash", ".xnote/.odd", "a.xnote")) {
            assertEquals(path, ChildKind.DESCEND, classifyChild(path, isDirectory = true))
        }
        // A sidecar buried in a hidden folder is that folder's business, contents and all.
        for (path in listOf(".git", "数学/.cache", ".git/.xnote", ".trash")) {
            assertEquals(path, ChildKind.IGNORE, classifyChild(path, isDirectory = true))
        }
    }

    @Test fun aCachedHashStandsOnlyForTheExactFileItWasReadFrom() {
        val cache = HashCacheEntry(size = 1234, modified = 1_700_000_000_000, hash = "a".repeat(32))
        assertEquals(cache.hash, reusableHash(cache, 1234, 1_700_000_000_000, fullRescan = false))
        // An edit can keep a size, and a coarse clock can keep a time; either moving is a re-read.
        assertNull(reusableHash(cache, 1234, 1_700_000_001_000, fullRescan = false))
        assertNull(reusableHash(cache, 1235, 1_700_000_000_000, fullRescan = false))
        assertNull(reusableHash(cache, 1234, 1_700_000_000_000, fullRescan = true))
        assertNull(reusableHash(null, 1234, 1_700_000_000_000, fullRescan = false))
    }

    @Test fun aFileTheProviderWillNotDescribeIsReadEveryTime() {
        val cache = HashCacheEntry(size = 0, modified = 1_700_000_000_000, hash = "a".repeat(32))
        // No size reported is not a size of nothing, and no time is nothing to match against.
        assertNull(reusableHash(cache, -1, 1_700_000_000_000, fullRescan = false))
        assertNull(reusableHash(cache.copy(modified = 0), 0, 0, fullRescan = false))
        assertEquals(cache.hash, reusableHash(cache, 0, 1_700_000_000_000, fullRescan = false))
    }

    @Test fun twoFilesCannotBeOnePathOrHoldEachOther() {
        assertNull(pathConflict(listOf("a.xnote", "数学/b.xnote", ".xnote/pins.json", "a.xnotes/c.xnote")))
        assertNull(pathConflict(emptyList()))
        assertNotNull(pathConflict(listOf("数学/a.xnote", "数学/a.xnote")))
        // A file and a folder of one name: Drive's mirror can hold one of them, and the scan
        // will not choose which note to lose.
        assertNotNull(pathConflict(listOf("a.xnote", "a.xnote/b.xnote")))
        assertNotNull(pathConflict(listOf("数学/a.xnote/b.xnote", "数学/a.xnote")))
    }
}
