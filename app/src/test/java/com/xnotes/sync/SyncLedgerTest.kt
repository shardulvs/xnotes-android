package com.xnotes.sync

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SyncLedgerTest {

    @get:Rule val folder = TemporaryFolder()

    private val root = "content://com.android.externalstorage.documents/tree/primary%3ANotes"
    private val hashA = "a".repeat(32)
    private val hashB = "0123456789abcdef".repeat(2)

    private fun ledger(key: SyncLedgerKey = SyncLedgerKey("yuki@example.com", root, "drive-root")) =
        SyncLedger(File(folder.root, "sync"), key)

    private fun loaded(ledger: SyncLedger): List<LedgerEntry> =
        (ledger.load() as LedgerLoad.Loaded).entries

    private fun corrupt(ledger: SyncLedger): String =
        (ledger.load() as LedgerLoad.Corrupt).reason

    /** The ledger on disk, for damaging one field at a time and putting it back. */
    private fun damage(ledger: SyncLedger, edit: (JSONObject) -> Unit) {
        val obj = JSONObject(ledger.file.readText(Charsets.UTF_8))
        edit(obj)
        ledger.file.writeText(obj.toString(), Charsets.UTF_8)
    }

    private val entries = listOf(
        LedgerEntry("数学/線型代数.xnote", AgreedEntry("id-1", hashA, 1234), HashCacheEntry(1234, 1_700_000_000_000, hashA)),
        LedgerEntry(".xnote/pins.json", AgreedEntry("id-2", hashB, 56)),
        // Scanned, never synced: a cache and no agreement, which must survive as exactly that.
        LedgerEntry("new.pdf", cache = HashCacheEntry(9_000_000, 1_700_000_100_000, hashB)),
    )

    @Test fun aLedgerThatWasNeverWrittenIsMissingNotEmpty() {
        assertEquals(LedgerLoad.Missing, ledger().load())
        val written = ledger()
        written.save(emptyList())
        assertEquals(emptyList<LedgerEntry>(), loaded(written))
    }

    @Test fun entriesComeBackAsTheyWentIn() {
        val ledger = ledger()
        ledger.save(entries)
        assertEquals(entries.sortedBy { it.path }, loaded(ledger))
        // The planner is handed only what a sync settled, and a scan only the caches.
        assertEquals(listOf("id-1", "id-2"), loaded(ledger).baseEntries().map { it.driveId }.sorted())
        assertEquals(setOf("数学/線型代数.xnote", "new.pdf"), loaded(ledger).hashCache().keys)
    }

    @Test fun anUnconnectedLibraryKeepsItsOwnLedger() {
        val unconnected = ledger(SyncLedgerKey(null, root, null))
        unconnected.save(listOf(LedgerEntry("a.xnote", cache = HashCacheEntry(10, 1000, hashA))))
        assertEquals(1, loaded(unconnected).size)
        // Connecting names another file, so a first real sync cannot mistake a dry run's
        // caches for history it agreed.
        assertEquals(LedgerLoad.Missing, ledger().load())
    }

    @Test fun everyPartOfTheKeyNamesAnotherLibrary() {
        val base = SyncLedgerKey("yuki@example.com", root, "drive-root")
        val others = listOf(
            base.copy(account = "someone@example.com"),
            base.copy(account = null),
            base.copy(localRoot = "$root-other"),
            base.copy(driveRootId = "another-root"),
            base.copy(driveRootId = null),
            // The boundary between neighbouring parts cannot be moved to spell one stream.
            SyncLedgerKey("yuki@example.com$root", "x", "drive-root"),
            SyncLedgerKey("yuki@example.com", "${root}x", "drive-root"),
        )
        val names = (others + base).map { it.fileName }
        assertEquals(names.size, names.toSet().size)
        assertEquals(base.fileName, SyncLedgerKey("yuki@example.com", root, "drive-root").fileName)
    }

    @Test fun aLedgerCopiedOverAnotherLibrarysIsRefused() {
        val mine = ledger()
        mine.save(entries)
        val other = ledger(SyncLedgerKey("someone@example.com", root, "drive-root"))
        other.file.parentFile?.mkdirs()
        mine.file.copyTo(other.file)
        assertTrue(corrupt(other).contains("another library"))
    }

    @Test fun aTornOrEmptyFileIsCorruptNeverAnEmptyLedger() {
        val ledger = ledger()
        ledger.save(entries)
        val whole = ledger.file.readText(Charsets.UTF_8)
        ledger.file.writeText(whole.take(whole.length / 2), Charsets.UTF_8)
        assertTrue(ledger.load() is LedgerLoad.Corrupt)
        ledger.file.writeText("", Charsets.UTF_8)
        assertTrue(ledger.load() is LedgerLoad.Corrupt)
        ledger.file.writeText("{}", Charsets.UTF_8)
        assertTrue(ledger.load() is LedgerLoad.Corrupt)
    }

    @Test fun aVersionThisBuildDoesNotKnowIsRefused() {
        val ledger = ledger()
        ledger.save(entries)
        damage(ledger) { it.put("version", SyncLedger.VERSION + 1) }
        assertTrue(corrupt(ledger).contains("version"))
    }

    @Test fun halfAnAgreementIsCorrupt() {
        val ledger = ledger()
        ledger.save(entries)
        damage(ledger) { it.getJSONArray("entries").getJSONObject(0).remove("drive_id") }
        assertTrue(ledger.load() is LedgerLoad.Corrupt)
    }

    @Test fun aHashThatIsNotAHashIsCorrupt() {
        for (bad in listOf("h1", "A".repeat(32), "g".repeat(32), "a".repeat(31))) {
            val ledger = ledger()
            ledger.save(entries)
            damage(ledger) { it.getJSONArray("entries").getJSONObject(0).put("hash", bad) }
            assertTrue(bad, ledger.load() is LedgerLoad.Corrupt)
        }
    }

    @Test fun aPathHeldTwiceOrNeverSyncedIsCorrupt() {
        val ledger = ledger()
        ledger.save(entries)
        damage(ledger) { obj ->
            val list = obj.getJSONArray("entries")
            list.put(JSONObject(list.getJSONObject(0).toString()))
        }
        assertTrue(corrupt(ledger).contains("twice"))

        ledger.save(entries)
        damage(ledger) { it.getJSONArray("entries").getJSONObject(0).put("path", "notes/readme.txt") }
        assertTrue(ledger.load() is LedgerLoad.Corrupt)
    }

    @Test fun sizesMustBeWholeAndCachesMustHaveATime() {
        val ledger = ledger()
        ledger.save(entries)
        damage(ledger) { it.getJSONArray("entries").getJSONObject(0).put("size", "1234") }
        assertTrue(ledger.load() is LedgerLoad.Corrupt)

        ledger.save(entries)
        damage(ledger) { obj ->
            val list = obj.getJSONArray("entries")
            val cached = (0 until list.length()).map { list.getJSONObject(it) }.first { it.has("cache") }
            cached.getJSONObject("cache").put("modified", 0)
        }
        assertTrue(corrupt(ledger).contains("modified time"))
    }

    @Test fun anEntryRememberingNothingIsCorrupt() {
        val ledger = ledger()
        ledger.save(listOf(LedgerEntry("a.xnote", cache = HashCacheEntry(10, 1000, hashA))))
        damage(ledger) { it.getJSONArray("entries").getJSONObject(0).remove("cache") }
        assertTrue(ledger.load() is LedgerLoad.Corrupt)
    }

    @Test fun savingReplacesWholeAndLeavesNoTemporary() {
        val ledger = ledger()
        ledger.save(entries)
        ledger.save(entries.take(1))
        assertEquals(entries.take(1), loaded(ledger))
        assertEquals(listOf(ledger.file.name), ledger.file.parentFile!!.list()!!.toList())
        assertNotEquals(0L, ledger.file.length())
    }
}
