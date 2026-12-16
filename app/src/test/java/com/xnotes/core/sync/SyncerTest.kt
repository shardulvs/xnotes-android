package com.xnotes.core.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Test
import java.io.File
import java.io.OutputStream
import java.security.MessageDigest

/** Whole passes between two devices and one Drive, all in memory: what each ends up holding. */
class SyncerTest {

    private val work = kotlin.io.path.createTempDirectory("syncer").toFile()

    @After fun clean() {
        work.deleteRecursively()
    }

    private var clock = 1000L
    private fun tick() = ++clock

    private fun md5(bytes: ByteArray) = MessageDigest.getInstance("MD5").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun key(path: String) = SyncPaths.key(path)

    // --- Drive ---

    private inner class MemoryCloud : Cloud {
        inner class Rev(val id: String, val bytes: ByteArray, val modified: Long)
        inner class F(val id: String, var path: String, val created: Long, val revs: MutableList<Rev>, var device: String) {
            val head get() = revs.last()
            fun item() = RemoteItem(id, path, false, md5(head.bytes), head.id, head.bytes.size.toLong(), head.modified, created, device = device)
        }

        val files = LinkedHashMap<String, F>()
        val folders = LinkedHashMap<String, String>()
        private var next = 0

        /** Runs once, inside the next upload, before it lands: another device's push in between. */
        var beforeUpload: (() -> Unit)? = null

        fun at(path: String) = files.values.filter { key(it.path) == key(path) }
        fun text(path: String) = at(path).single().head.bytes.toString(Charsets.UTF_8)
        fun paths() = files.values.map { it.path }.sorted()

        private fun mkdirs(path: String) {
            for (a in SyncPaths.ancestors(path)) if (a.isNotEmpty()) folders.getOrPut(key(a)) { a }
        }

        override fun list(): List<RemoteItem> = files.values.map { it.item() } + folders.values.map { RemoteItem("dir:${key(it)}", it, true) }
        override fun changed() = true
        override fun get(id: String, path: String) = files[id]?.item()

        override fun upload(path: String, over: String?, source: File, cover: ByteArray?, device: String, progress: (Long) -> Unit, cancelled: () -> Boolean): RemoteItem {
            beforeUpload?.let {
                beforeUpload = null
                it()
            }
            val rev = Rev("r${++next}", source.readBytes(), tick())
            val f = if (over != null) {
                (files[over] ?: throw CloudException(CloudException.Kind.GONE, "gone")).also { it.revs += rev }
            } else {
                F("f${++next}", path, tick(), mutableListOf(rev), device).also { files[it.id] = it }
            }
            f.device = device
            mkdirs(path)
            return f.item()
        }

        override fun download(id: String, revision: String?, out: OutputStream, progress: (Long) -> Unit) {
            val f = files[id] ?: throw CloudException(CloudException.Kind.GONE, "gone")
            val r = if (revision == null) f.head else f.revs.firstOrNull { it.id == revision } ?: throw CloudException(CloudException.Kind.GONE, "no revision")
            out.write(r.bytes)
        }

        override fun move(id: String, from: String, to: String) {
            val f = files[id] ?: throw CloudException(CloudException.Kind.GONE, "gone")
            f.path = to
            mkdirs(to)
        }

        override fun delete(id: String) {
            files.remove(id)
        }

        override fun revisions(id: String) = files[id]?.revs?.map { Cloud.Revision(it.id, md5(it.bytes)) } ?: throw CloudException(CloudException.Kind.GONE, "gone")

        override fun deleteRevision(id: String, revision: String) {
            val f = files[id] ?: return
            if (f.head.id == revision) throw CloudException(CloudException.Kind.REFUSED, "the head revision cannot go")
            f.revs.removeAll { it.id == revision }
        }

        override fun removeFolder(path: String, id: String): Boolean {
            if (files.values.any { SyncPaths.within(it.path, path) } || folders.values.any { key(it) != key(path) && SyncPaths.within(it, path) }) return false
            folders.remove(key(path))
            return true
        }
    }

    private val cloud = MemoryCloud()

    // --- a device ---

    private class Entry(var path: String, var bytes: ByteArray, var modified: Long)

    private inner class MemoryFolder : Folder {
        val files = LinkedHashMap<String, Entry>()
        val dirs = LinkedHashMap<String, String>()
        val trash = ArrayList<Pair<String, String>>()
        var readsEmpty = false

        private fun mkdirs(path: String) {
            for (a in SyncPaths.ancestors(path)) if (a.isNotEmpty()) dirs.getOrPut(key(a)) { a }
        }

        fun put(path: String, text: String) {
            val e = files[key(path)]
            if (e != null) {
                e.bytes = text.toByteArray()
                e.modified = tick()
            } else {
                files[key(path)] = Entry(path, text.toByteArray(), tick())
                mkdirs(path)
            }
        }

        override fun scan(): Folder.Scan {
            if (readsEmpty) return Folder.Scan(emptyList(), empty = true)
            val items = dirs.values.map { LocalItem(it, true) } + files.values.map { LocalItem(it.path, false, it.bytes.size.toLong(), it.modified) }
            return Folder.Scan(items, empty = items.isEmpty())
        }

        override fun md5(path: String) = files[key(path)]?.let { md5(it.bytes) }
        override fun stamp(path: String) = files[key(path)]?.let { LocalItem(it.path, false, it.bytes.size.toLong(), it.modified) }

        override fun snapshot(path: String, to: File): Folder.Snap? {
            val e = files[key(path)] ?: return null
            to.writeBytes(e.bytes)
            return Folder.Snap(md5(e.bytes), e.bytes.size.toLong(), e.modified)
        }

        override fun readText(path: String) = files[key(path)]?.bytes?.toString(Charsets.UTF_8)

        override fun create(path: String, from: File): Boolean {
            if (key(path) in files) return false
            files[key(path)] = Entry(path, from.readBytes(), tick())
            mkdirs(path)
            return true
        }

        override fun overwrite(path: String, from: File): Boolean {
            val e = files[key(path)] ?: return false
            e.bytes = from.readBytes()
            e.modified = tick()
            return true
        }

        override fun move(from: String, to: String): Boolean {
            if (key(to) in files) return false
            val e = files.remove(key(from)) ?: return false
            e.path = to
            files[key(to)] = e
            mkdirs(to)
            return true
        }

        override fun delete(path: String) = files.remove(key(path)) != null

        override fun removeIfEmpty(path: String): Boolean {
            if (files.values.any { SyncPaths.within(it.path, path) }) return false
            dirs.keys.removeAll { SyncPaths.within(it, key(path)) }
            return true
        }

        override fun trash(path: String): Boolean {
            val gone = files.values.filter { SyncPaths.within(it.path, path) }
            if (gone.isEmpty() && key(path) !in dirs) return false
            for (e in gone) {
                trash += e.path to e.bytes.toString(Charsets.UTF_8)
                files.remove(key(e.path))
            }
            dirs.keys.removeAll { SyncPaths.within(it, key(path)) }
            return true
        }

        override fun keepInTrash(file: File, path: String): Boolean {
            trash += path to file.readText()
            return true
        }

        override fun cover(path: String, modified: Long): ByteArray? = null
    }

    private class MemoryRecords : RecordStore {
        val map = LinkedHashMap<String, SyncRecord>()
        override fun all() = map.values.toList()
        override fun get(path: String) = map[SyncPaths.key(path)]
        override fun put(r: SyncRecord) {
            map[SyncPaths.key(r.path)] = r
        }
        override fun remove(path: String) {
            map.remove(SyncPaths.key(path))
        }
        override fun removeWithin(path: String) {
            map.keys.removeAll { SyncPaths.within(it, SyncPaths.key(path)) }
        }
        override fun save() {}
    }

    /** The ignore file merges by lines, as `HelperFiles` merges it on the device. */
    private fun merge(name: String, base: String?, mine: String, theirs: String, mineNewer: Boolean): String? {
        if (name != SyncPaths.IGNORE_FILE) return null
        fun lines(text: String) = if (text.isEmpty()) emptyList() else text.removeSuffix("\n").split('\n')
        val merged = HelperMerge.lines(base?.let(::lines), lines(mine), lines(theirs))
        return if (merged.isEmpty()) "" else merged.joinToString("\n", postfix = "\n")
    }

    private inner class Device(val name: String, val fetchAll: Boolean = true) {
        val folder = MemoryFolder()
        val records = MemoryRecords()
        val held = HashSet<String>()
        val due = HashSet<String>()
        var onDownload: ((String) -> Unit)? = null
        var stopAfter = Int.MAX_VALUE

        /** The explorer deleted a note here since the last pass, as the engine records it. */
        var deleted = false
        private var sent = 0
        private val events = object : SyncEvents {
            override fun progress(path: String, up: Boolean, done: Long, total: Long) {
                if (!up && done == 0L) onDownload?.let {
                    onDownload = null
                    it(path)
                }
            }
            override fun finished(path: String, up: Boolean, bytes: Long) {
                if (bytes >= 0) sent++
            }
        }
        val syncer = Syncer(cloud, folder, records, File(work, name), name, events, ::merge)

        fun sync(direction: Direction = Direction.SYNC, joining: Boolean = false, trustEmpty: Boolean = false, read: Boolean = true): Outcome {
            if (read) syncer.refresh(true)
            sent = 0
            val trust = trustEmpty || deleted
            deleted = false
            return syncer.pass(direction, Holds({ it in held }, { it in due }), Options(fetchAll, joining, trust)) { sent >= stopAfter }
        }

        fun write(path: String, text: String) = folder.put(path, text)
        fun read(path: String) = folder.readText(path)
        fun rm(path: String) {
            folder.trash(path)
            deleted = true
        }
        fun mv(from: String, to: String) = assertTrue(folder.move(from, to))
        fun paths() = folder.files.values.map { it.path }.sorted()
        fun question(path: String) = records[path]?.question
    }

    private val a = Device("Tablet")
    private val b = Device("Phone")

    /** One note on both devices and Drive, level everywhere. */
    private fun synced(path: String = "a.xnote", text: String = "1") {
        a.write(path, text)
        a.sync()
        b.sync()
        assertEquals(text, b.read(path))
    }

    // --- push and pull ---

    @Test fun aNoteGoesAcross() {
        synced()
        assertTrue(a.sync().status.steps.isEmpty())
        assertTrue(b.sync().status.steps.isEmpty())
    }

    @Test fun anEditComesAcrossAndDrivesOldRevisionGoes() {
        synced()
        a.write("a.xnote", "2")
        a.sync()
        assertEquals(1, cloud.at("a.xnote").single().revs.size)
        b.sync()
        assertEquals("2", b.read("a.xnote"))
        assertTrue(b.sync().status.steps.isEmpty())
    }

    @Test fun aStampThatMovedWithNothingNewSendsNothing() {
        synced()
        val before = cloud.at("a.xnote").single().head.id
        a.write("a.xnote", "1")
        assertTrue(a.sync().status.steps.isEmpty())
        assertEquals(before, cloud.at("a.xnote").single().head.id)
        assertEquals(a.folder.stamp("a.xnote")!!.modified, a.records["a.xnote"]!!.modified)
    }

    @Test fun pushAndPullEachMoveOneWay() {
        b.write("theirs.xnote", "T")
        b.sync()
        a.write("mine.xnote", "M")
        val pushed = a.sync(Direction.PUSH)
        assertEquals(listOf("mine.xnote", "theirs.xnote"), cloud.paths())
        assertNull(a.read("theirs.xnote"))
        assertTrue(pushed.status.steps.any { it is Step.Download && it.path == "theirs.xnote" })
        a.sync(Direction.PULL)
        assertEquals("T", a.read("theirs.xnote"))
    }

    @Test fun fetchMovesNothing() {
        a.write("a.xnote", "1")
        val out = a.sync(Direction.FETCH)
        assertTrue(cloud.files.isEmpty())
        assertEquals(listOf(Step.Upload("a.xnote", null)), out.status.steps)
    }

    @Test fun aNoteOnlyDriveHoldsWaitsToBeOpened() {
        val c = Device("Laptop", fetchAll = false)
        a.write("a.xnote", "1")
        a.sync()
        val out = c.sync()
        assertNull(c.read("a.xnote"))
        assertEquals(listOf("a.xnote"), out.status.cloudOnly.map { it.path })
        assertTrue(c.syncer.fetch("a.xnote"))
        assertEquals("1", c.read("a.xnote"))
        assertTrue(c.sync().status.steps.isEmpty())
    }

    @Test fun deletingANoteOnlyDriveHoldsKeepsItInTrash() {
        val c = Device("Laptop", fetchAll = false)
        a.write("a.xnote", "1")
        a.sync()
        c.sync()
        assertTrue(c.syncer.deleteCloudOnly("a.xnote"))
        assertTrue(cloud.files.isEmpty())
        assertEquals(listOf("a.xnote" to "1"), c.folder.trash)
    }

    @Test fun aCopyIsANewNote() {
        synced()
        a.write("copy.xnote", "1")
        a.sync()
        b.sync()
        assertEquals(listOf("a.xnote", "copy.xnote"), cloud.paths())
        assertEquals(listOf("a.xnote", "copy.xnote"), b.paths())
    }

    // --- conflicts ---

    private fun conflict() {
        synced()
        a.write("a.xnote", "A")
        b.write("a.xnote", "B")
        a.sync()
        b.sync()
        assertEquals(Question.CONFLICT, b.question("a.xnote"))
        assertEquals("B", b.read("a.xnote"))
        assertEquals("A", cloud.text("a.xnote"))
    }

    @Test fun keepMinePutsTheirsInTrash() {
        conflict()
        assertTrue(b.syncer.answer("a.xnote", Answer.MINE))
        assertEquals("B", cloud.text("a.xnote"))
        assertEquals(1, cloud.at("a.xnote").single().revs.size)
        assertEquals(listOf("a.xnote" to "A"), b.folder.trash)
        a.sync()
        assertEquals("B", a.read("a.xnote"))
        assertTrue(b.sync().status.steps.isEmpty())
    }

    @Test fun keepTheirsPutsMineInTrash() {
        conflict()
        assertTrue(b.syncer.answer("a.xnote", Answer.THEIRS))
        assertEquals("A", b.read("a.xnote"))
        assertEquals(listOf("a.xnote" to "B"), b.folder.trash)
        assertTrue(b.sync().status.steps.isEmpty())
        assertTrue(a.sync().status.steps.isEmpty())
    }

    @Test fun keepBothNamesTheirsAfterTheirDevice() {
        conflict()
        assertTrue(b.syncer.answer("a.xnote", Answer.BOTH))
        assertEquals(listOf("a (Tablet).xnote", "a.xnote"), b.paths())
        assertEquals("A", b.read("a (Tablet).xnote"))
        a.sync()
        assertEquals("B", a.read("a.xnote"))
        assertEquals("A", a.read("a (Tablet).xnote"))
    }

    @Test fun aPushThatLosesARaceAsksAndKeepsTheirs() {
        synced()
        a.write("a.xnote", "A")
        b.write("a.xnote", "B")
        cloud.beforeUpload = { a.sync() }
        b.sync()
        assertEquals(Question.CONFLICT, b.question("a.xnote"))
        assertEquals(2, cloud.at("a.xnote").single().revs.size)
        assertTrue(b.syncer.answer("a.xnote", Answer.MINE))
        assertEquals("B", cloud.text("a.xnote"))
        assertEquals(1, cloud.at("a.xnote").single().revs.size)
        assertEquals(listOf("a.xnote" to "A"), b.folder.trash)
        a.sync()
        assertEquals("B", a.read("a.xnote"))
    }

    @Test fun theirsAfterALostRaceIsTheVersionUnderMine() {
        synced()
        a.write("a.xnote", "A")
        b.write("a.xnote", "B")
        cloud.beforeUpload = { a.sync() }
        b.sync()
        assertTrue(b.syncer.answer("a.xnote", Answer.THEIRS))
        assertEquals("A", cloud.text("a.xnote"))
        assertEquals(1, cloud.at("a.xnote").single().revs.size)
        assertEquals("A", b.read("a.xnote"))
        assertTrue(a.sync().status.steps.isEmpty())
    }

    @Test fun aDownloadNeverWritesOverAnEditMadeMeanwhile() {
        synced()
        a.write("a.xnote", "A")
        a.sync()
        b.onDownload = { b.write(it, "B") }
        b.sync()
        assertEquals("B", b.read("a.xnote"))
        b.sync()
        assertEquals(Question.CONFLICT, b.question("a.xnote"))
    }

    @Test fun addedOnBothThenNumberedOnDrive() {
        a.write("n.xnote", "A")
        b.write("n.xnote", "B")
        b.syncer.refresh(true)
        a.sync()
        b.sync(read = false)
        assertEquals(2, cloud.at("n.xnote").size)
        b.sync()
        a.sync()
        assertEquals(listOf("n.xnote", "n_1.xnote"), cloud.paths())
        for (d in listOf(a, b)) {
            assertEquals("A", d.read("n.xnote"))
            assertEquals("B", d.read("n_1.xnote"))
        }
    }

    @Test fun aSecondFileNumberedElsewhereReachesItsSenderAsAPull() {
        a.write("n.xnote", "A")
        b.write("n.xnote", "B")
        b.syncer.refresh(true)
        a.sync()
        b.sync(read = false)
        a.sync()
        b.sync()
        assertEquals(listOf("n.xnote", "n_1.xnote"), cloud.paths())
        assertEquals("A", b.read("n.xnote"))
        assertEquals("B", b.read("n_1.xnote"))
        assertTrue(b.folder.trash.isEmpty())
    }

    @Test fun joiningWithOtherBytesAsks() {
        a.write("a.xnote", "A")
        a.sync()
        b.write("a.xnote", "B")
        b.sync(joining = true)
        assertEquals(Question.CONFLICT, b.question("a.xnote"))
        assertTrue(b.syncer.answer("a.xnote", Answer.MINE))
        assertEquals("B", cloud.text("a.xnote"))
        assertEquals(listOf("a.xnote" to "A"), b.folder.trash)
    }

    // --- deletes ---

    @Test fun aDeleteGoesEverywhere() {
        synced()
        a.rm("a.xnote")
        a.sync()
        assertTrue(cloud.files.isEmpty())
        b.sync()
        assertNull(b.read("a.xnote"))
        assertEquals(listOf("a.xnote" to "1"), b.folder.trash)
        assertTrue(b.records.map.isEmpty())
    }

    @Test fun aDeleteMeetingAnEditAsksAndKeepGoesBackUp() {
        synced()
        a.rm("a.xnote")
        b.write("a.xnote", "B")
        a.sync()
        b.sync()
        assertEquals(Question.DELETED_THERE, b.question("a.xnote"))
        assertTrue(b.syncer.answer("a.xnote", Answer.KEEP))
        assertEquals("B", cloud.text("a.xnote"))
        a.sync()
        assertEquals("B", a.read("a.xnote"))
    }

    @Test fun anEditMeetingADeleteAsksAndDeleteGoesEverywhere() {
        synced()
        a.write("a.xnote", "A")
        b.rm("a.xnote")
        a.sync()
        b.sync()
        assertEquals(Question.EDITED_THERE, b.question("a.xnote"))
        assertTrue(b.syncer.answer("a.xnote", Answer.DELETE))
        assertTrue(cloud.files.isEmpty())
        a.sync()
        assertNull(a.read("a.xnote"))
        assertEquals(listOf("a.xnote" to "A"), a.folder.trash)
    }

    @Test fun anEmptyReadOfTheFolderStopsThePass() {
        synced()
        a.folder.readsEmpty = true
        assertThrows(UnreadableFolder::class.java) { a.sync() }
        assertEquals(listOf("a.xnote"), cloud.paths())
    }

    // --- renames ---

    @Test fun aRenameMovesEverywhere() {
        synced()
        val id = cloud.at("a.xnote").single().id
        a.mv("a.xnote", "Maths/b.xnote")
        a.sync()
        assertEquals(id, cloud.at("Maths/b.xnote").single().id)
        b.sync()
        assertEquals(listOf("Maths/b.xnote"), b.paths())
        assertTrue(b.folder.trash.isEmpty())
    }

    @Test fun aFolderRenameMovesItsNotesAndTheOldFolderGoes() {
        a.write("Old/x.xnote", "X")
        a.write("Old/y.xnote", "Y")
        a.sync()
        b.sync()
        a.mv("Old/x.xnote", "New/x.xnote")
        a.mv("Old/y.xnote", "New/y.xnote")
        a.folder.removeIfEmpty("Old")
        a.sync()
        assertEquals(listOf("New/x.xnote", "New/y.xnote"), cloud.paths())
        assertFalse("old" in cloud.folders)
        b.sync()
        assertEquals(listOf("New/x.xnote", "New/y.xnote"), b.paths())
        assertFalse("old" in b.folder.dirs)
        assertTrue(b.folder.trash.isEmpty())
    }

    @Test fun aRenameOfAnOpenNoteWaitsUntilItIsLeft() {
        synced()
        a.mv("a.xnote", "b.xnote")
        a.sync()
        b.held += "a.xnote"
        val out = b.sync()
        assertEquals(listOf("a.xnote"), b.paths())
        assertEquals(listOf(Wait("a.xnote", up = false)), out.status.waits)
        b.held.clear()
        b.sync()
        assertEquals(listOf("b.xnote"), b.paths())
    }

    // --- open notes ---

    @Test fun anOpenNoteGoesUpOnlyOnceDue() {
        synced()
        a.write("a.xnote", "2")
        a.held += "a.xnote"
        val out = a.sync()
        assertEquals("1", cloud.text("a.xnote"))
        assertEquals(listOf(Wait("a.xnote", up = true)), out.status.waits)
        a.due += "a.xnote"
        a.sync()
        assertEquals("2", cloud.text("a.xnote"))
    }

    @Test fun aStopBetweenNotesKeepsWhatWasDone() {
        for (n in 1..3) a.write("n$n.xnote", "$n")
        a.stopAfter = 1
        assertThrows(Stopped::class.java) { a.sync() }
        assertEquals(1, cloud.files.size)
        assertEquals(1, a.records.map.size)
        a.stopAfter = Int.MAX_VALUE
        a.sync()
        assertEquals(3, cloud.files.size)
    }

    // --- the ignore file ---

    @Test fun ignoringAFolderTakesItOffDriveAndEveryDeviceKeepsIt() {
        synced("Private/p.xnote", "P")
        a.write("a.xnote", "1")
        a.sync()
        b.sync()
        assertTrue(a.syncer.ignore("Private", isFolder = true, on = true))
        assertEquals("/Private/\n", a.read(SyncPaths.IGNORE_PATH))
        a.sync()
        assertEquals(listOf(SyncPaths.IGNORE_PATH, "a.xnote"), cloud.paths())
        b.sync()
        assertEquals("/Private/\n", b.read(SyncPaths.IGNORE_PATH))
        assertEquals("P", b.read("Private/p.xnote"))
        assertTrue(b.folder.trash.isEmpty())
        assertNull(b.records["Private/p.xnote"])
        b.write("Private/p.xnote", "P2")
        assertTrue(b.sync().status.steps.isEmpty())
    }

    @Test fun ignoreLinesFromTwoDevicesMerge() {
        a.syncer.ignore("X", isFolder = true, on = true)
        b.syncer.ignore("Y", isFolder = true, on = true)
        a.sync()
        b.sync()
        a.sync()
        for (d in listOf(a, b)) assertEquals("/Y/\n/X/\n", d.read(SyncPaths.IGNORE_PATH))
        assertEquals("/Y/\n/X/\n", cloud.text(SyncPaths.IGNORE_PATH))
    }

    @Test fun syncAgainUndoesDontSync() {
        a.write("a.xnote", "1")
        a.syncer.ignore("a.xnote", isFolder = false, on = true)
        a.sync()
        assertEquals(listOf(SyncPaths.IGNORE_PATH), cloud.paths())
        assertTrue(a.syncer.ignore("a.xnote", isFolder = false, on = false))
        assertEquals("", a.read(SyncPaths.IGNORE_PATH))
        a.sync()
        assertEquals(listOf(SyncPaths.IGNORE_PATH, "a.xnote"), cloud.paths())
    }

    @Test fun eachToggleIsItsOwnLineAndTheFolderAboveStillCovers() {
        a.write("Private/p.xnote", "P")
        assertTrue(a.syncer.ignore("Private", isFolder = true, on = true))
        assertTrue(a.syncer.ignore("Private/p.xnote", isFolder = false, on = true))
        assertTrue(a.syncer.ignore("Private", isFolder = true, on = false))
        assertEquals("/Private/p.xnote\n", a.read(SyncPaths.IGNORE_PATH))
        assertTrue(a.syncer.ignore("Private", isFolder = true, on = true))
        assertTrue(a.syncer.ignore("Private/p.xnote", isFolder = false, on = false))
        assertEquals("/Private/\n", a.read(SyncPaths.IGNORE_PATH))
        a.sync()
        assertEquals(listOf(SyncPaths.IGNORE_PATH), cloud.paths())
    }

    @Test fun aHandPatternStillCoversANoteWhoseToggleIsOff() {
        a.write(SyncPaths.IGNORE_PATH, "*.pdf\n")
        assertTrue(a.syncer.ignore("a.pdf", isFolder = false, on = true))
        assertEquals("*.pdf\n/a.pdf\n", a.read(SyncPaths.IGNORE_PATH))
        assertTrue(a.syncer.ignore("a.pdf", isFolder = false, on = false))
        assertEquals("*.pdf\n", a.read(SyncPaths.IGNORE_PATH))
        a.write("a.pdf", "P")
        a.sync()
        assertEquals(listOf(SyncPaths.IGNORE_PATH), cloud.paths())
    }

    @Test fun dontSyncAnythingEmptiesDriveAndEveryDeviceKeepsItsNotes() {
        synced("Maths/m.xnote", "M")
        a.write("a.xnote", "1")
        a.sync()
        b.sync()
        assertTrue(a.syncer.ignore("", isFolder = true, on = true))
        assertEquals("/*\n", a.read(SyncPaths.IGNORE_PATH))
        a.sync()
        assertEquals(listOf(SyncPaths.IGNORE_PATH), cloud.paths())
        b.sync()
        assertEquals("M", b.read("Maths/m.xnote"))
        assertEquals("1", b.read("a.xnote"))
        assertTrue(b.folder.trash.isEmpty())
        assertTrue(b.sync().status.steps.isEmpty())
        assertTrue(a.sync().status.steps.isEmpty())
    }

    @Test fun dontSyncAnythingFetchesWhatOnlyDriveHoldsFirst() {
        val c = Device("Laptop", fetchAll = false)
        a.write("a.xnote", "1")
        a.sync()
        c.sync()
        assertNull(c.read("a.xnote"))
        c.syncer.ignore("", isFolder = true, on = true)
        c.sync(Direction.PUSH)
        assertEquals(listOf(SyncPaths.IGNORE_PATH, "a.xnote"), cloud.paths())
        c.sync()
        assertEquals("1", c.read("a.xnote"))
        assertEquals(listOf(SyncPaths.IGNORE_PATH), cloud.paths())
    }

    @Test fun dontSyncAnythingKeepsBothWhenDriveHoldsOtherBytes() {
        b.write("a.xnote", "B")
        b.write("same.xnote", "S")
        b.sync()
        a.write("a.xnote", "A")
        a.write("same.xnote", "S")
        a.syncer.ignore("", isFolder = true, on = true)
        a.sync()
        assertEquals(listOf(SyncPaths.IGNORE_PATH), cloud.paths())
        assertEquals("B", a.read("a.xnote"))
        assertEquals("A", a.read("a_1.xnote"))
        assertEquals("S", a.read("same.xnote"))
    }

    @Test fun undoingDontSyncAnythingKeepsEveryOtherToggle() {
        a.write("Private/p.xnote", "P")
        a.write("a.xnote", "1")
        assertTrue(a.syncer.ignore("Private", isFolder = true, on = true))
        assertTrue(a.syncer.ignore("", isFolder = true, on = true))
        assertEquals("/Private/\n/*\n", a.read(SyncPaths.IGNORE_PATH))
        a.sync()
        assertEquals(listOf(SyncPaths.IGNORE_PATH), cloud.paths())
        assertTrue(a.syncer.ignore("", isFolder = true, on = false))
        assertEquals("/Private/\n", a.read(SyncPaths.IGNORE_PATH))
        a.sync()
        assertEquals(listOf(SyncPaths.IGNORE_PATH, "a.xnote"), cloud.paths())
    }
}
