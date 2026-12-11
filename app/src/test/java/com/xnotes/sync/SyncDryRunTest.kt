package com.xnotes.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncDryRunTest {

    private fun file(
        path: String,
        hash: String = "h-$path",
        size: Long = 100,
        modified: Long = 1_700_000_000_000,
        fromCache: Boolean = false,
        cache: HashCacheEntry? = HashCacheEntry(size, modified, hash),
    ) = ScannedFile(path, "content://tree/$path", "doc-$path", "doc-parent", size, modified, hash, fromCache, cache)

    private fun agreed(path: String, hash: String = "h-$path", size: Long = 100) =
        LedgerEntry(path, AgreedEntry("id-$path", hash, size), HashCacheEntry(size, 1_700_000_000_000, hash))

    @Test fun aFirstSyncWouldSendEverythingAndSaysWhatItIs() {
        val scan = LocalScan(
            files = listOf(
                file("a.xnote", size = 100),
                file("数学/b.xcanvas", size = 200, fromCache = true),
                file("c.pdf", size = 5_000),
                file(".xnote/pins.json", size = 10),
                // A note in the trash is a sidecar file, not a fourth note.
                file(".xnote/trash/2026-12-10-123456/old.xnote", size = 90),
            ),
            ignored = 3,
        )
        val report = dryRunReport(scan, emptyList())
        assertTrue(report.firstSync)
        assertNull(report.plan.aborted)
        assertEquals(5, report.newUploads.size)
        assertEquals(5_400L, report.uploadBytes)
        assertEquals(1, report.notes)
        assertEquals(1, report.canvases)
        assertEquals(1, report.pdfs)
        assertEquals(2, report.sidecarFiles)
        assertEquals(4, report.hashed)
        assertEquals(1, report.fromCache)
        assertEquals(0, report.unchanged)
    }

    @Test fun cachesAloneAreNotHistorySoADryRunStaysAFirstSync() {
        val entries = listOf(LedgerEntry("a.xnote", cache = HashCacheEntry(100, 1_700_000_000_000, "h-a.xnote")))
        val report = dryRunReport(LocalScan(listOf(file("a.xnote", fromCache = true))), entries)
        assertTrue(report.firstSync)
        assertEquals(1, report.newUploads.size)
    }

    @Test fun anUntouchedLibraryHasNothingToSend() {
        val entries = listOf(agreed("a.xnote"), agreed("数学/b.xnote"))
        val report = dryRunReport(LocalScan(listOf(file("a.xnote"), file("数学/b.xnote"))), entries)
        assertTrue(report.plan.isQuiet)
        assertEquals(2, report.unchanged)
        assertEquals(0L, report.uploadBytes)
    }

    @Test fun thisDevicesHalfNewChangedDeletedAndMoved() {
        val entries = listOf(
            agreed("kept.xnote"),
            agreed("edited.xnote"),
            agreed("deleted.xnote"),
            agreed("数学/old-name.xnote", hash = "h-moved", size = 400),
        )
        val scan = LocalScan(
            listOf(
                file("kept.xnote"),
                file("edited.xnote", hash = "h-edited-again", size = 120),
                file("brand-new.xnote", size = 80),
                file("物理/new-name.xnote", hash = "h-moved", size = 400),
            ),
        )
        val report = dryRunReport(scan, entries)
        assertNull(report.plan.aborted)
        assertEquals(listOf("brand-new.xnote"), report.newUploads.map { it.path })
        assertEquals(listOf("edited.xnote"), report.updatedUploads.map { it.path })
        assertEquals("id-edited.xnote", report.updatedUploads.single().driveId)
        assertEquals(listOf("deleted.xnote"), report.deletions.map { it.path })
        // A rename travels as a rename even in a preview, so its bytes are not in the upload.
        assertEquals(1, report.moves.size)
        assertEquals("数学/old-name.xnote", report.moves.single().fromPath)
        assertEquals(200L, report.uploadBytes)
        assertEquals(1, report.unchanged)
    }

    @Test fun driveIsTakenAsTheLedgerLeftItNotAsEmpty() {
        // Read as an empty Drive, a healthy library would be a mass deletion and every note a
        // deletion there. Read as the ledger left it, it is quiet.
        val entries = (1..20).map { agreed("note-$it.xnote") }
        val report = dryRunReport(LocalScan(entries.map { file(it.path) }), entries)
        assertNull(report.plan.aborted)
        assertTrue(report.plan.isQuiet)
        assertEquals(20, report.unchanged)
    }

    @Test fun theMassDeletionGuardRefusesAPreviewToo() {
        val entries = (1..20).map { agreed("note-$it.xnote") }
        // The folder answered, and it is empty: still not believed without the user.
        val empty = dryRunReport(LocalScan(emptyList()), entries)
        assertNotNull(empty.plan.aborted)
        assertTrue(empty.plan.actions.isEmpty())
        assertEquals(0, empty.deletions.size)

        val gutted = dryRunReport(LocalScan(entries.take(5).map { file(it.path) }), entries)
        assertNotNull(gutted.plan.aborted)

        // A few deletions in a large library are just deletions.
        val ordinary = dryRunReport(LocalScan(entries.take(17).map { file(it.path) }), entries)
        assertNull(ordinary.plan.aborted)
        assertEquals(3, ordinary.deletions.size)
    }

    @Test fun aScanLeavesAgreementsAloneAndReplacesTheCacheWhole() {
        val entries = listOf(
            agreed("kept.xnote"),
            agreed("deleted.xnote"),
            LedgerEntry("was-cached.xnote", cache = HashCacheEntry(100, 1_700_000_000_000, "h-old")),
        )
        val scan = LocalScan(
            listOf(
                file("kept.xnote", hash = "h-kept-again", size = 130),
                file("new.xnote"),
                // No modified time to match against, so nothing to remember it by.
                file("undated.xnote", modified = 0, cache = null),
            ),
        )
        val after = entriesAfterScan(entries, scan).associateBy { it.path }
        // The agreement is the last sync's, not this scan's opinion of the file.
        assertEquals(entries[0].agreed, after.getValue("kept.xnote").agreed)
        assertEquals("h-kept-again", after.getValue("kept.xnote").cache?.hash)
        // A deleted file keeps its agreement — that is how its deletion is heard — and loses
        // the cache a different file taking the path could be matched against.
        assertEquals(entries[1].agreed, after.getValue("deleted.xnote").agreed)
        assertNull(after.getValue("deleted.xnote").cache)
        assertNull(after.getValue("new.xnote").agreed)
        assertEquals(setOf("kept.xnote", "deleted.xnote", "new.xnote"), after.keys)
    }
}
