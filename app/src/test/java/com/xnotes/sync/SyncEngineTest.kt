package com.xnotes.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * A sync run against a notes folder made of a map and a Drive made of another one. The planner's
 * rules are held in its own tests; what is held here is the carrying out — that a conflict ends
 * with both versions on both sides and a quiet sync after it, that a file changed under a sync
 * is put aside rather than overwritten, that one failure is one file, and that the ledger only
 * ever advances behind work that landed.
 */
class SyncEngineTest {

    @get:Rule val folder = TemporaryFolder()

    private fun bytes(text: String) = text.toByteArray(Charsets.UTF_8)

    /** The notes folder, in memory. [beforeCopy] is how a test edits a note mid-sync. */
    private class FakeLocal : LocalFiles {
        val files = LinkedHashMap<String, ByteArray>()
        var beforeCopy: ((String) -> Unit)? = null

        override fun scan(cache: Map<String, HashCacheEntry>, fullRescan: Boolean, onProgress: (Int) -> Unit): LocalScan {
            val held = files.entries.filter { isSyncablePath(it.key) }.sortedBy { it.key }.map { (path, content) ->
                ScannedFile(
                    path = path,
                    documentUri = "fake://$path",
                    documentId = path,
                    parentDocumentId = parentPath(path),
                    size = content.size.toLong(),
                    modified = 1_700_000_000_000,
                    hash = ContentHash.of(content),
                    hashFromCache = false,
                    cache = HashCacheEntry(content.size.toLong(), 1_700_000_000_000, ContentHash.of(content)),
                )
            }
            held.forEachIndexed { index, _ -> onProgress(index + 1) }
            return LocalScan(held, mapOf("" to ""))
        }

        override fun documentKey(file: ScannedFile): String = "open|${file.path}"

        override fun copyOut(file: ScannedFile, dest: File) {
            beforeCopy?.invoke(file.path)
            dest.writeBytes(files.getValue(file.path))
        }

        override fun hashNow(file: ScannedFile): String =
            ContentHash.of(files[file.path] ?: throw LocalWriteException("${file.path} would not open again"))

        override fun install(path: String, source: File, existing: ScannedFile?) {
            files[path] = source.readBytes()
        }

        override fun delete(file: ScannedFile) {
            files.remove(file.path)
        }

        override fun move(file: ScannedFile, toPath: String) {
            files[toPath] = files.remove(file.path) ?: throw LocalWriteException("gone")
        }
    }

    /** Drive, in memory: ids, parents and a trash, because those are the parts sync argues with. */
    private class FakeRemote : DriveRemote {
        class Held(
            val id: String,
            var name: String,
            var parent: String?,
            val folder: Boolean,
            var content: ByteArray = ByteArray(0),
            var trashed: Boolean = false,
            val created: String = "2026-12-11T00:00:00.000Z",
        )

        val held = LinkedHashMap<String, Held>()
        var uploads = 0
        var nextId = 1
        var beforeFile: ((String) -> Unit)? = null
        var beforeDownload: ((String) -> Unit)? = null
        var refuseUpload: ((String) -> Exception?)? = null
        var corruptDownloads = false

        init {
            held["root-1"] = Held("root-1", DRIVE_ROOT_NAME, null, folder = true)
        }

        private fun id() = "id-${nextId++}"

        private fun asFile(held: Held) = DriveFile(
            id = held.id,
            name = held.name,
            mimeType = if (held.folder) DRIVE_FOLDER_MIME else "application/octet-stream",
            parents = listOfNotNull(held.parent),
            md5 = if (held.folder) null else ContentHash.of(held.content),
            size = if (held.folder) null else held.content.size.toLong(),
            trashed = held.trashed,
            createdTime = held.created,
            appProperties = if (held.id == "root-1") mapOf(DRIVE_ROOT_PROPERTY to "1") else emptyMap(),
        )

        /** A file at [path], folders made on the way, as another device's sync would have left it. */
        fun put(path: String, content: ByteArray): Held {
            var parent = "root-1"
            val segments = path.split('/')
            for (segment in segments.dropLast(1)) {
                parent = held.values.firstOrNull { it.folder && it.parent == parent && it.name == segment && !it.trashed }?.id
                    ?: createFolder(segment, parent).id
            }
            val existing = held.values.firstOrNull { !it.folder && it.parent == parent && it.name == segments.last() && !it.trashed }
            if (existing != null) {
                existing.content = content
                return existing
            }
            return Held(id(), segments.last(), parent, folder = false, content = content).also { held[it.id] = it }
        }

        /** What Drive holds, by path, trash left out — the other side of the local map. */
        fun paths(): Map<String, ByteArray> {
            val tree = buildRemoteTree(listAll(), "root-1")
            return tree.files.associate { it.path to held.getValue(it.driveId).content }
        }

        override fun listAll(): List<DriveFile> = held.values.filter { !it.trashed }.map { asFile(it) }

        override fun file(id: String): DriveFile? {
            beforeFile?.invoke(id)
            return held[id]?.let { asFile(it) }
        }

        override fun findRoots(): List<DriveFile> = listOf(asFile(held.getValue("root-1")))

        override fun createRoot(): DriveFile = asFile(held.getValue("root-1"))

        override fun createFolder(name: String, parentId: String): DriveFile =
            asFile(Held(id(), name, parentId, folder = true).also { held[it.id] = it })

        override fun trash(id: String) {
            held.getValue(id).trashed = true
        }

        override fun move(id: String, newName: String, addParent: String, removeParent: String?) {
            held.getValue(id).apply { name = newName; parent = addParent }
        }

        override fun download(id: String, dest: File, expectedSize: Long?) {
            beforeDownload?.invoke(id)
            val content = held.getValue(id).content
            dest.writeBytes(if (corruptDownloads) bytesOf("not the note at all, but a similar length") else content)
        }

        override fun uploadNew(source: File, name: String, parentId: String, mimeType: String): DriveFile {
            refuseUpload?.invoke(name)?.let { throw it }
            uploads++
            return asFile(Held(id(), name, parentId, folder = false, content = source.readBytes()).also { held[it.id] = it })
        }

        override fun uploadUpdate(id: String, source: File, mimeType: String): DriveFile {
            refuseUpload?.invoke(held.getValue(id).name)?.let { throw it }
            uploads++
            return asFile(held.getValue(id).apply { content = source.readBytes() })
        }

        private fun bytesOf(text: String) = text.toByteArray(Charsets.UTF_8)
    }

    private val local = FakeLocal()
    private val remote = FakeRemote()

    private fun engine() = SyncEngine(
        local = local,
        remote = remote,
        ledger = SyncLedger(File(folder.root, "sync"), SyncLedgerKey("yuki@example.com", "tree://notes", "root-1")),
        tempDir = File(folder.root, "tmp"),
        clock = { 1_700_000_000_000 },
    )

    private fun options(allowMassDeletion: Boolean = false, open: Set<String> = emptySet()) = SyncOptions(
        driveRootId = "root-1",
        allowMassDeletion = allowMassDeletion,
        protectedKeys = open.map { "open|$it" }.toSet(),
        dateLabel = "2026-12-11",
        deviceLabel = "Xiaomi Pad",
    )

    private fun synced(allowMassDeletion: Boolean = false, open: Set<String> = emptySet()): SyncReport =
        when (val held = engine().sync(options(allowMassDeletion, open))) {
            is SyncOutcome.Done -> held.report
            else -> throw AssertionError("the sync did not finish: $held")
        }

    private fun text(held: Map<String, ByteArray>, path: String): String? = held[path]?.toString(Charsets.UTF_8)

    @Test fun anEditSavedDuringADownloadIsNotCoveredByIt() {
        local.files["a.xnote"] = bytes("the version both sides agreed on")
        synced()
        // Drive moves on; the download takes its time, and in that window the note is
        // edited here. The covering is refused and the edit stands; the next sync will
        // settle the two versions as a conflict instead of one erasing the other.
        remote.put("a.xnote", bytes("the version from the other device, somewhat longer"))
        remote.beforeDownload = { local.files["a.xnote"] = bytes("edited here while the download travelled") }
        val report = synced()
        assertEquals("edited here while the download travelled", text(local.files, "a.xnote"))
        assertEquals(0, report.downloaded)
        assertEquals(listOf("a.xnote"), report.skipped)
    }

    @Test fun aFirstSyncCarriesTheLibraryWholeAndTheSecondIsQuiet() {
        local.files["数学/線型代数.xnote"] = bytes("ink, and a lecture recording inside the same file")
        local.files["数学/.xnote/colors.json"] = bytes("{}")
        local.files[".xnote/pins.json"] = bytes("[]")
        local.files["board.xcanvas"] = bytes("canvas")
        local.files["paper.pdf"] = bytes("%PDF with a term of ink")
        local.files["stray.txt"] = bytes("somebody else's business")

        val first = synced()
        assertEquals(5, first.uploaded)
        assertTrue(first.failures.isEmpty())
        assertEquals(
            setOf("数学/線型代数.xnote", "数学/.xnote/colors.json", ".xnote/pins.json", "board.xcanvas", "paper.pdf"),
            remote.paths().keys,
        )
        assertEquals("ink, and a lecture recording inside the same file", text(remote.paths(), "数学/線型代数.xnote"))

        val second = synced()
        assertEquals(0, second.changed)
        assertEquals(5, remote.uploads) // nothing travelled again to learn that nothing moved
    }

    @Test fun anotherDevicesNotesComeDownWithTheirFolders() {
        remote.put("電気回路論/第3回.xnote", bytes("from the other tablet"))
        remote.put(".xnote/templates/cornell.json", bytes("{}"))
        val held = synced()
        assertEquals(2, held.downloaded)
        assertEquals("from the other tablet", text(local.files, "電気回路論/第3回.xnote"))
        assertEquals(0, synced().changed)
    }

    @Test fun editsTravelBothWaysAndADeletionGoesToTheTrash() {
        local.files["a.xnote"] = bytes("one")
        local.files["b.xnote"] = bytes("two")
        local.files["c.xnote"] = bytes("three")
        synced()
        val trashedId = remote.held.values.single { it.name == "c.xnote" }.id

        local.files["a.xnote"] = bytes("one, edited here")
        remote.put("b.xnote", bytes("two, edited there"))
        local.files.remove("c.xnote")

        val held = synced()
        assertEquals(1, held.uploaded)
        assertEquals(1, held.downloaded)
        assertEquals(1, held.trashedRemote)
        assertEquals("one, edited here", text(remote.paths(), "a.xnote"))
        assertEquals("two, edited there", text(local.files, "b.xnote"))
        // In Drive's trash, restorable there for thirty days, and not erased.
        assertTrue(remote.held.getValue(trashedId).trashed)
        assertEquals("three", remote.held.getValue(trashedId).content.toString(Charsets.UTF_8))
        assertEquals(0, synced().changed)
    }

    @Test fun aNoteDeletedInDriveGoesHereAndAnEditBringsItBack() {
        local.files["a.xnote"] = bytes("one")
        local.files["b.xnote"] = bytes("two")
        synced()
        remote.held.values.filter { !it.folder }.forEach { it.trashed = true }
        local.files["b.xnote"] = bytes("two, and I was still writing in it")

        val held = synced()
        assertEquals(1, held.deletedLocal)
        assertFalse("a.xnote" in local.files)
        // The edit wins over the deletion, as a new Drive file: the old id is in the trash.
        assertEquals("two, and I was still writing in it", text(remote.paths(), "b.xnote"))
        assertEquals(0, synced().changed)
    }

    @Test fun bothVersionsOfAConflictSurviveOnBothSides() {
        local.files["数学/線型代数.xnote"] = bytes("as the lecture left it")
        synced()
        local.files["数学/線型代数.xnote"] = bytes("edited on the pad")
        remote.put("数学/線型代数.xnote", bytes("edited at the desk"))

        val held = synced()
        val copy = "数学/線型代数 (conflict 2026-12-11 Xiaomi Pad).xnote"
        assertEquals(listOf(copy), held.conflicts)
        assertEquals("edited on the pad", text(local.files, "数学/線型代数.xnote"))
        assertEquals("edited at the desk", text(local.files, copy))
        assertEquals("edited on the pad", text(remote.paths(), "数学/線型代数.xnote"))
        assertEquals("edited at the desk", text(remote.paths(), copy))
        // And the next sync is quiet, rather than conflicting with its own copy for ever.
        assertEquals(0, synced().changed)
    }

    @Test fun aSecondConflictDoesNotStandOnTheFirstCopy() {
        local.files["a.xnote"] = bytes("one")
        synced()
        local.files["a.xnote"] = bytes("here")
        remote.put("a.xnote", bytes("there"))
        synced()
        local.files["a.xnote"] = bytes("here again")
        remote.put("a.xnote", bytes("there again"))
        val held = synced()
        assertEquals(listOf("a (conflict 2026-12-11 Xiaomi Pad 2).xnote"), held.conflicts)
        assertEquals("there", text(local.files, "a (conflict 2026-12-11 Xiaomi Pad).xnote"))
        assertEquals("there again", text(local.files, "a (conflict 2026-12-11 Xiaomi Pad 2).xnote"))
    }

    @Test fun anOpenNoteIsHeldOffAndItsOwnEditStillTravels() {
        local.files["open.xnote"] = bytes("one")
        local.files["closed.xnote"] = bytes("two")
        synced()
        remote.put("open.xnote", bytes("edited on another device"))
        remote.put("closed.xnote", bytes("so was this"))

        // A tab open on it — on screen, set aside, or recording in either; the caller names
        // them all the same way, and this is where that lands.
        val held = synced(open = setOf("open.xnote"))
        assertEquals(listOf("open.xnote"), held.deferred)
        assertEquals("one", text(local.files, "open.xnote")) // nothing laid under the editor
        assertEquals("so was this", text(local.files, "closed.xnote"))

        assertEquals("edited on another device", text(local.files.apply { synced() }, "open.xnote"))

        local.files["open.xnote"] = bytes("written here, with the tab still open")
        val own = synced(open = setOf("open.xnote"))
        assertEquals(1, own.uploaded)
        assertTrue(own.deferred.isEmpty())
    }

    @Test fun aLibraryThatVanishedIsRefusedUntilTheUserSaysSo() {
        for (n in 1..12) local.files["note-$n.xnote"] = bytes("note $n")
        synced()
        local.files.clear() // a folder whose permission went looks exactly like this

        val refused = engine().sync(options())
        assertTrue(refused.toString(), refused is SyncOutcome.Refused)
        assertEquals(12, remote.paths().size) // nothing ran at all

        val held = synced(allowMassDeletion = true)
        assertEquals(12, held.trashedRemote)
        assertTrue(remote.paths().isEmpty())
        assertEquals(12, remote.held.values.count { it.trashed && !it.folder })
    }

    @Test fun aCleanRenameTravelsWithoutTheBytes() {
        local.files["paper.pdf"] = bytes("%PDF " + "x".repeat(50_000))
        synced()
        val uploads = remote.uploads
        local.files[".xnote/trash/1/paper.pdf"] = local.files.remove("paper.pdf")!!

        val held = synced()
        assertEquals(1, held.moved)
        assertEquals(uploads, remote.uploads) // trashing a large PDF note is not a re-upload
        assertEquals(setOf(".xnote/trash/1/paper.pdf"), remote.paths().keys)

        // And back the other way, recognised by the Drive id surviving it.
        val id = remote.held.values.single { it.name == "paper.pdf" }.id
        remote.move(id, "paper.pdf", "root-1", remote.held.getValue(id).parent)
        assertEquals(1, synced().moved)
        assertEquals(setOf("paper.pdf"), local.files.keys)
    }

    @Test fun oneFileFailingIsOneFile() {
        local.files["a.xnote"] = bytes("one")
        local.files["b.xnote"] = bytes("two")
        local.files["c.xnote"] = bytes("three")
        remote.refuseUpload = { name -> if (name == "b.xnote") DriveException("Drive said no") else null }

        val held = synced()
        assertEquals(2, held.uploaded)
        assertEquals(listOf("b.xnote"), held.failures.map { it.path })
        assertTrue(held.failures.single().reason.contains("Drive said no"))

        // The ledger advanced behind the two that landed and not the one that did not, so the
        // next sync sends b alone rather than the library again.
        remote.refuseUpload = null
        val again = synced()
        assertEquals(1, again.uploaded)
        assertEquals(3, remote.paths().size)
    }

    @Test fun aNoteSavedWhileTheSyncRanIsPutAsideNotSentTorn() {
        local.files["a.xnote"] = bytes("as scanned")
        local.files["b.xnote"] = bytes("untouched")
        // Autosave, a second after the scan read it — or the instant its ZIP tail was swapped.
        local.beforeCopy = { path -> if (path == "a.xnote") local.files[path] = bytes("as saved a moment later") }

        val held = synced()
        assertEquals(listOf("a.xnote"), held.skipped)
        assertEquals(1, held.uploaded)
        assertFalse("a.xnote" in remote.paths())

        local.beforeCopy = null
        assertEquals(1, synced().uploaded)
        assertEquals("as saved a moment later", text(remote.paths(), "a.xnote"))
    }

    @Test fun aDriveFileChangedSinceTheListingIsNotWrittenOver() {
        local.files["a.xnote"] = bytes("one")
        synced()
        val id = remote.held.values.single { it.name == "a.xnote" }.id
        local.files["a.xnote"] = bytes("edited here")
        // A third device, between the listing and the upload. Drive has no conditional update,
        // so asking again first is the whole of the defence.
        var done = false
        remote.beforeFile = { asked ->
            if (asked == id && !done) {
                done = true
                remote.held.getValue(id).content = bytes("edited somewhere else entirely")
            }
        }

        val held = synced()
        assertEquals(listOf("a.xnote"), held.skipped)
        assertEquals("edited somewhere else entirely", text(remote.paths(), "a.xnote"))

        // Decided properly next time, as the conflict it is.
        remote.beforeFile = null
        assertEquals(1, synced().conflicts.size)
    }

    @Test fun aDownloadThatArrivesAsOtherBytesStandsNowhere() {
        remote.put("a.xnote", bytes("the note"))
        remote.corruptDownloads = true
        val held = synced()
        assertEquals(0, held.downloaded)
        assertEquals(listOf("a.xnote"), held.failures.map { it.path })
        assertFalse("a.xnote" in local.files)
    }

    @Test fun aGoneGrantStopsTheSyncWithWhatLandedWrittenDown() {
        local.files["a.xnote"] = bytes("one")
        local.files["b.xnote"] = bytes("two")
        local.files["c.xnote"] = bytes("three")
        remote.refuseUpload = { name -> if (name == "b.xnote") DriveAuthException("gone") else null }

        val held = engine().sync(options())
        assertTrue(held.toString(), held is SyncOutcome.NeedsReauthorization)
        assertEquals(1, (held as SyncOutcome.NeedsReauthorization).report?.uploaded)

        remote.refuseUpload = null
        assertEquals(2, synced().uploaded) // a was remembered, so only the rest travel
    }

    @Test fun aDriveFolderThatIsGoneIsSaidAndNotQuietlyRemade() {
        local.files["a.xnote"] = bytes("one")
        synced()
        remote.held.getValue("root-1").trashed = true
        val held = engine().sync(options())
        assertTrue(held.toString(), held is SyncOutcome.Failed)
        assertTrue((held as SyncOutcome.Failed).reason.contains("trash"))
    }

    @Test fun aDamagedLedgerStopsEverything() {
        local.files["a.xnote"] = bytes("one")
        synced()
        val ledger = SyncLedger(File(folder.root, "sync"), SyncLedgerKey("yuki@example.com", "tree://notes", "root-1"))
        ledger.file.writeText("{ torn", Charsets.UTF_8)
        assertTrue(engine().sync(options()) is SyncOutcome.LedgerCorrupt)
        assertEquals("{ torn", ledger.file.readText(Charsets.UTF_8)) // left exactly as found
    }

    // --- Drive's shapes, which a folder does not permit ---

    private fun driveFolder(id: String, name: String, parent: String, created: String = "2026-12-11T00:00:00.000Z") =
        DriveFile(id, name, DRIVE_FOLDER_MIME, listOf(parent), createdTime = created)

    private fun driveNote(id: String, name: String, parent: String, content: String = "ink") = DriveFile(
        id, name, "application/octet-stream", listOf(parent),
        md5 = ContentHash.of(bytes(content)), size = bytes(content).size.toLong(),
        createdTime = "2026-12-11T00:00:00.000Z",
    )

    @Test fun twoFoldersOfOneNameAreOnePath() {
        // Two devices making Lectures in the same first sync. Refusing the library over it
        // would punish exactly the sync this feature is for.
        val tree = buildRemoteTree(
            listOf(
                driveFolder("newer", "Lectures", "root-1", "2026-12-11T02:00:00.000Z"),
                driveFolder("older", "Lectures", "root-1", "2026-12-11T01:00:00.000Z"),
                driveNote("a", "a.xnote", "older"),
                driveNote("b", "b.xnote", "newer"),
                driveNote("stray", "readme.txt", "older"),
                driveFolder("hidden", ".git", "root-1"),
                driveNote("buried", "c.xnote", "hidden"),
                driveNote("elsewhere", "d.xnote", "some-other-root"),
            ),
            "root-1",
        )
        assertEquals(listOf("Lectures/a.xnote", "Lectures/b.xnote"), tree.files.map { it.path })
        assertEquals("older", tree.folders["Lectures"]) // where new files go, the same on every device
        assertEquals("newer", tree.parents["Lectures/b.xnote"]) // and where this one actually is
    }

    @Test fun twoFilesOfOnePathAreSettledOnlyOnEvidence() {
        val identical = listOf(driveNote("a", "a.xnote", "root-1"), driveNote("b", "a.xnote", "root-1"))
        assertEquals(1, buildRemoteTree(identical, "root-1").files.size)
        assertEquals(1, buildRemoteTree(identical, "root-1").warnings.size)

        val different = listOf(
            driveNote("a", "a.xnote", "root-1", "ink"),
            driveNote("b", "a.xnote", "root-1", "other ink"),
        )
        // The id the ledger knows is evidence; nothing else here is.
        assertEquals("b", buildRemoteTree(different, "root-1", mapOf("a.xnote" to "b")).files.single().driveId)
        try {
            buildRemoteTree(different, "root-1")
            fail("picked one of two different notes and planned the other away")
        } catch (e: RemoteScanException) {
            assertTrue(e.message!!, e.message!!.contains("a.xnote"))
        }
    }

    @Test fun aListingThatCannotBeOneLibraryStopsTheSync() {
        val shapes = listOf(
            // Drive allows a slash in a name; a notes folder does not, and one file must not
            // read as a folder and a file.
            listOf(driveNote("a", "数学/線型代数.xnote", "root-1")),
            // No hash: sync cannot tell what it holds, and guessing is how a note is overwritten.
            listOf(DriveFile("a", "a.xnote", "application/octet-stream", listOf("root-1"), size = 3)),
            // A file and the folder holding another file, at one path.
            listOf(
                driveNote("a", "a.xnote", "root-1"),
                driveFolder("f", "a.xnote", "root-1"),
                driveNote("b", "b.xnote", "f"),
            ),
        )
        for (shape in shapes) {
            try {
                buildRemoteTree(shape, "root-1")
                fail("believed $shape")
            } catch (_: RemoteScanException) {
                // Said, with the file named, rather than skipped into a deletion.
            }
        }
    }

    @Test fun aFolderThatLeadsBackIntoItselfIsNotFollowedForEver() {
        val tree = buildRemoteTree(
            listOf(
                driveFolder("a", "Lectures", "root-1"),
                DriveFile("root-1", "Again", DRIVE_FOLDER_MIME, listOf("a")),
                driveNote("n", "a.xnote", "a"),
            ),
            "root-1",
        )
        assertEquals(listOf("Lectures/a.xnote"), tree.files.map { it.path })
        assertEquals(1, tree.warnings.size)
    }
}
