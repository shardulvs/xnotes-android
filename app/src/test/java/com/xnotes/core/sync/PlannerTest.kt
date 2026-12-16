package com.xnotes.core.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The planner against the table in section 3 of `svs_doc/sync-plan.md`, row by row, then renames, folders and the ignore file. */
class PlannerTest {

    // B is the record, L the file here, R Drive's file. Content is named by its MD5.

    private fun rec(path: String, md5: String, id: String = "id:$path", rev: String = "r:$md5", size: Long = 10, modified: Long = 100, question: Question? = null) =
        SyncRecord(path, id, revision = rev, md5 = md5, size = size, modified = modified, question = question)

    private fun here(path: String, size: Long = 10, modified: Long = 100) = LocalItem(path, false, size, modified)

    private fun dir(path: String) = LocalItem(path, true)

    private fun there(path: String, md5: String, id: String = "id:$path", rev: String = "r:$md5", created: Long = 0, size: Long = 10) =
        RemoteItem(id, path, false, md5, rev, size, 0L, created)

    private fun remoteDir(path: String) = RemoteItem("dir:$path", path, true)

    /** Read MD5s, by path: what hashing a local file gives, and a count of the reads. */
    private class Disk(val md5s: Map<String, String>) {
        val reads = ArrayList<String>()
        fun md5(path: String): String? {
            reads += path
            return md5s[path]
        }
    }

    private fun plan(
        records: List<SyncRecord> = emptyList(),
        local: List<LocalItem> = emptyList(),
        remote: List<RemoteItem> = emptyList(),
        disk: Disk = Disk(emptyMap()),
        ignore: String = "",
        held: Set<String> = emptySet(),
        due: Set<String> = emptySet(),
        unread: String? = null,
        joining: Boolean = false,
        fetchAll: Boolean = false,
        only: Set<String>? = null,
    ): Plan = Planner.plan(
        PlanInputs(
            records, local, remote, SyncIgnore(ignore), disk::md5, { it in held }, { it in due },
            { p -> unread != null && SyncPaths.within(p, unread) }, joining, fetchAll, only,
        ),
    )

    private inline fun <reified T : Step> Plan.only(): T {
        assertEquals(steps.toString(), 1, steps.size)
        return steps.single() as T
    }

    // --- the table, row by row ---

    @Test fun addedThereComesDownOrWaitsToBeOpened() {
        val d = there("a.xnote", "A")
        assertEquals(Step.Download("a.xnote", d), plan(remote = listOf(d), fetchAll = true).only<Step.Download>())
        val p = plan(remote = listOf(d))
        assertTrue(p.steps.isEmpty())
        assertEquals(listOf(d), p.cloudOnly)
    }

    @Test fun addedHereGoesUp() {
        assertEquals(Step.Upload("a.xnote", null), plan(local = listOf(here("a.xnote"))).only<Step.Upload>())
    }

    @Test fun addedOnBothWithTheSameBytesIsOneNote() {
        val d = there("a.xnote", "A")
        val l = here("a.xnote")
        assertEquals(Step.Link("a.xnote", d, l), plan(local = listOf(l), remote = listOf(d), disk = Disk(mapOf("a.xnote" to "A"))).only<Step.Link>())
    }

    @Test fun addedOnBothWhileJoiningAsks() {
        val d = there("a.xnote", "B")
        val ask = plan(local = listOf(here("a.xnote")), remote = listOf(d), disk = Disk(mapOf("a.xnote" to "A")), joining = true).only<Step.Ask>()
        assertEquals(Question.CONFLICT, ask.question)
        assertEquals(null, ask.record)
    }

    @Test fun addedOnBothLaterNumbersTheLocalOne() {
        val d = there("Maths/a.xnote", "B")
        val p = plan(local = listOf(here("Maths/a.xnote"), here("Maths/a_1.xnote")), remote = listOf(d), disk = Disk(mapOf("Maths/a.xnote" to "A")))
        assertEquals(Step.Rename("Maths/a_2.xnote", "Maths/a.xnote"), p.steps[0])
        assertTrue(Step.Upload("Maths/a_2.xnote", null) in p.steps)
        assertEquals(listOf(d), p.cloudOnly)
    }

    @Test fun deletedOnBothIsForgotten() {
        assertEquals(Step.Forget("a.xnote"), plan(records = listOf(rec("a.xnote", "A"))).only<Step.Forget>())
    }

    @Test fun deletedThereGoesToTrashHere() {
        assertEquals(Step.TrashHere("a.xnote"), plan(records = listOf(rec("a.xnote", "A")), local = listOf(here("a.xnote"))).only<Step.TrashHere>())
    }

    @Test fun changedHereAndDeletedThereAsks() {
        val p = plan(records = listOf(rec("a.xnote", "A")), local = listOf(here("a.xnote", modified = 200)), disk = Disk(mapOf("a.xnote" to "A2")))
        assertEquals(Question.DELETED_THERE, p.only<Step.Ask>().question)
    }

    @Test fun deletedHereGoesFromDriveForGood() {
        val d = there("a.xnote", "A")
        assertEquals(Step.DeleteThere("a.xnote", d), plan(records = listOf(rec("a.xnote", "A")), remote = listOf(d)).only<Step.DeleteThere>())
    }

    @Test fun deletedHereAndChangedThereAsks() {
        val p = plan(records = listOf(rec("a.xnote", "A")), remote = listOf(there("a.xnote", "A2")))
        assertEquals(Question.EDITED_THERE, p.only<Step.Ask>().question)
    }

    @Test fun levelIsLeftAlone() {
        val disk = Disk(emptyMap())
        val p = plan(records = listOf(rec("a.xnote", "A")), local = listOf(here("a.xnote")), remote = listOf(there("a.xnote", "A")), disk = disk)
        assertTrue(p.steps.isEmpty())
        assertTrue(disk.reads.isEmpty())
    }

    @Test fun changedHereGoesUp() {
        val d = there("a.xnote", "A")
        val p = plan(records = listOf(rec("a.xnote", "A")), local = listOf(here("a.xnote", modified = 200)), remote = listOf(d), disk = Disk(mapOf("a.xnote" to "A2")))
        assertEquals(Step.Upload("a.xnote", d), p.only<Step.Upload>())
    }

    @Test fun changedThereComesDown() {
        val d = there("a.xnote", "A2")
        assertEquals(Step.Download("a.xnote", d), plan(records = listOf(rec("a.xnote", "A")), local = listOf(here("a.xnote")), remote = listOf(d)).only<Step.Download>())
    }

    @Test fun changedOnBothTheSameWayIsLinked() {
        val d = there("a.xnote", "A2")
        val l = here("a.xnote", modified = 200)
        val p = plan(records = listOf(rec("a.xnote", "A")), local = listOf(l), remote = listOf(d), disk = Disk(mapOf("a.xnote" to "A2")))
        assertEquals(Step.Link("a.xnote", d, l), p.only<Step.Link>())
    }

    @Test fun changedOnBothAsks() {
        val r = rec("a.xnote", "A")
        val d = there("a.xnote", "A3")
        val p = plan(records = listOf(r), local = listOf(here("a.xnote", modified = 200)), remote = listOf(d), disk = Disk(mapOf("a.xnote" to "A2")))
        assertEquals(Step.Ask("a.xnote", Question.CONFLICT, r, d), p.only<Step.Ask>())
    }

    // --- around the table ---

    @Test fun aStampThatMovedAloneIsSettled() {
        val r = rec("a.xnote", "A")
        val p = plan(records = listOf(r), local = listOf(here("a.xnote", modified = 200)), remote = listOf(there("a.xnote", "A")), disk = Disk(mapOf("a.xnote" to "A")))
        assertEquals(Step.Settle("a.xnote", r, 10, 200), p.only<Step.Settle>())
    }

    @Test fun theSameBytesUnderAnotherRevisionAreRelinked() {
        val d = there("a.xnote", "A", rev = "r9")
        val l = here("a.xnote")
        assertEquals(Step.Link("a.xnote", d, l), plan(records = listOf(rec("a.xnote", "A")), local = listOf(l), remote = listOf(d)).only<Step.Link>())
    }

    @Test fun anOpenNoteWaitsAndIsNeverRead() {
        val disk = Disk(mapOf("a.xnote" to "A2"))
        val r = rec("a.xnote", "A")
        val edited = here("a.xnote", modified = 200)
        val d = there("a.xnote", "A")
        val open = plan(records = listOf(r), local = listOf(edited), remote = listOf(d), disk = disk, held = setOf("a.xnote"))
        assertTrue(open.steps.isEmpty())
        assertEquals(listOf(Wait("a.xnote", up = true)), open.waits)
        assertEquals(Step.Upload("a.xnote", d), plan(records = listOf(r), local = listOf(edited), remote = listOf(d), disk = disk, held = setOf("a.xnote"), due = setOf("a.xnote")).only<Step.Upload>())
        val newer = plan(records = listOf(r), local = listOf(here("a.xnote")), remote = listOf(there("a.xnote", "A3")), disk = disk, held = setOf("a.xnote"))
        assertTrue(newer.steps.isEmpty())
        assertEquals(listOf(Wait("a.xnote", up = false)), newer.waits)
        val both = plan(records = listOf(r), local = listOf(edited), remote = listOf(there("a.xnote", "A3")), disk = disk, held = setOf("a.xnote"))
        assertEquals(Question.CONFLICT, both.only<Step.Ask>().question)
        assertTrue(disk.reads.isEmpty())
    }

    @Test fun nothingIsDeletedForAFolderThatCouldNotBeRead() {
        val p = plan(records = listOf(rec("Maths/a.xnote", "A")), remote = listOf(there("Maths/a.xnote", "A"), there("Maths/b.xnote", "B")), unread = "Maths")
        assertTrue(p.steps.isEmpty())
        assertTrue(p.cloudOnly.isEmpty())
    }

    @Test fun aQuestionHoldsItsNote() {
        val r = rec("a.xnote", "A", question = Question.CONFLICT)
        assertTrue(plan(records = listOf(r), local = listOf(here("a.xnote", modified = 300)), remote = listOf(there("a.xnote", "A5"))).steps.isEmpty())
        assertEquals(Step.Forget("a.xnote"), plan(records = listOf(r)).only<Step.Forget>())
    }

    @Test fun aReplacedRevisionStillToGoIsDropped() {
        val r = rec("a.xnote", "A").copy(drops = listOf("r:old"))
        val p = plan(records = listOf(r), local = listOf(here("a.xnote")), remote = listOf(there("a.xnote", "A")))
        assertEquals(Step.DropRevision("a.xnote", r), p.only<Step.DropRevision>())
    }

    // --- renames ---

    @Test fun aRenameHereMovesDrivesFile() {
        val d = there("a.xnote", "A")
        val disk = Disk(mapOf("b.xnote" to "A", "c.xnote" to "C"))
        val p = plan(records = listOf(rec("a.xnote", "A")), local = listOf(here("b.xnote"), here("c.xnote", size = 99)), remote = listOf(d), disk = disk)
        assertEquals(listOf(Step.MoveThere("b.xnote", "a.xnote", d), Step.Upload("c.xnote", null)), p.steps)
        // Only the file of the same size was read.
        assertEquals(listOf("b.xnote"), disk.reads)
    }

    @Test fun aRenameHereCarriesAnEditMadeThere() {
        val d = there("a.xnote", "A2")
        val p = plan(records = listOf(rec("a.xnote", "A")), local = listOf(here("b.xnote")), remote = listOf(d), disk = Disk(mapOf("b.xnote" to "A")))
        assertEquals(listOf(Step.MoveThere("b.xnote", "a.xnote", d), Step.Download("b.xnote", d.copy(path = "b.xnote"))), p.steps)
    }

    @Test fun aRenameThereMovesTheLocalFile() {
        val d = there("Maths/b.xnote", "A", id = "id:a.xnote")
        val p = plan(records = listOf(rec("a.xnote", "A")), local = listOf(here("a.xnote")), remote = listOf(d))
        assertEquals(listOf(Step.MoveHere("Maths/b.xnote", "a.xnote", d)), p.steps)
    }

    @Test fun aRenameThereCarriesAnEditMadeHere() {
        val d = there("b.xnote", "A")
        val p = plan(records = listOf(rec("a.xnote", "A")), local = listOf(here("a.xnote", modified = 200)), remote = listOf(d), disk = Disk(mapOf("a.xnote" to "A2")))
        assertEquals(listOf(Step.MoveHere("b.xnote", "a.xnote", d), Step.Upload("b.xnote", d)), p.steps)
    }

    @Test fun aSecondFileNumberedElsewhereComesBackAsAPull() {
        val first = there("a.xnote", "B", id = "id:first")
        val mine = there("a_1.xnote", "A", id = "id:mine")
        val p = plan(records = listOf(rec("a.xnote", "A", id = "id:mine")), local = listOf(here("a.xnote")), remote = listOf(first, mine), fetchAll = true)
        assertEquals(listOf(Step.Download("a.xnote", first), Step.Download("a_1.xnote", mine)), p.steps)
    }

    @Test fun aRenameThereWaitsForAnOpenNote() {
        val p = plan(records = listOf(rec("a.xnote", "A")), local = listOf(here("a.xnote")), remote = listOf(there("b.xnote", "A")), held = setOf("a.xnote"), fetchAll = true)
        assertTrue(p.steps.isEmpty())
        assertEquals(listOf(Wait("a.xnote", up = false)), p.waits)
    }

    @Test fun twoDifferentRenamesKeepBothNames() {
        val d = there("theirs.xnote", "A")
        val p = plan(records = listOf(rec("a.xnote", "A")), local = listOf(here("mine.xnote")), remote = listOf(d), disk = Disk(mapOf("mine.xnote" to "A")), fetchAll = true)
        assertEquals(setOf(Step.Forget("a.xnote"), Step.Upload("mine.xnote", null), Step.Download("theirs.xnote", d)), p.steps.toSet())
    }

    @Test fun theSameRenameOnBothIsLinked() {
        val d = there("b.xnote", "A")
        val l = here("b.xnote")
        val p = plan(records = listOf(rec("a.xnote", "A")), local = listOf(l), remote = listOf(d), disk = Disk(mapOf("b.xnote" to "A")))
        assertEquals(setOf(Step.Forget("a.xnote"), Step.Link("b.xnote", d, l)), p.steps.toSet())
    }

    @Test fun renamedAndEditedBeforeThePushIsADeleteAndANewNote() {
        val d = there("a.xnote", "A")
        val p = plan(records = listOf(rec("a.xnote", "A")), local = listOf(here("b.xnote")), remote = listOf(d), disk = Disk(mapOf("b.xnote" to "A2")))
        assertEquals(listOf(Step.Upload("b.xnote", null), Step.DeleteThere("a.xnote", d)), p.steps)
    }

    @Test fun aFolderRenamedHereMovesEachNoteAndRemovesTheOldFolder() {
        val a = there("Old/a.xnote", "A")
        val b = there("Old/b.xnote", "B")
        val old = remoteDir("Old")
        val p = plan(
            records = listOf(rec("Old/a.xnote", "A"), rec("Old/b.xnote", "B")),
            local = listOf(dir("New"), here("New/a.xnote"), here("New/b.xnote")),
            remote = listOf(old, a, b),
            disk = Disk(mapOf("New/a.xnote" to "A", "New/b.xnote" to "B")),
        )
        assertEquals(listOf(Step.MoveThere("New/a.xnote", "Old/a.xnote", a), Step.MoveThere("New/b.xnote", "Old/b.xnote", b), Step.RemoveFolderThere("Old", old)), p.steps)
    }

    // --- folders ---

    @Test fun aFolderDeletedThereGoesToTrashWhole() {
        val p = plan(
            records = listOf(rec("Maths/a.xnote", "A"), rec("Maths/Week/b.xnote", "B"), rec("Maths/.xnote/colors.json", "C")),
            local = listOf(dir("Maths"), dir("Maths/Week"), dir("Maths/.xnote"), here("Maths/a.xnote"), here("Maths/Week/b.xnote"), here("Maths/.xnote/colors.json")),
        )
        assertEquals(listOf(Step.TrashHere("Maths", folder = true)), p.steps)
    }

    @Test fun aFolderItsNotesMovedOutOfIsRemoved() {
        val d = there("b.xnote", "A", id = "id:Old/a.xnote")
        val p = plan(records = listOf(rec("Old/a.xnote", "A")), local = listOf(dir("Old"), here("Old/a.xnote")), remote = listOf(d))
        assertEquals(listOf(Step.MoveHere("b.xnote", "Old/a.xnote", d), Step.RemoveFolderHere("Old")), p.steps)
    }

    @Test fun aFolderKeepsWhatStillLivesInIt() {
        val p = plan(
            records = listOf(rec("Maths/a.xnote", "A")),
            local = listOf(dir("Maths"), here("Maths/a.xnote"), here("Maths/private.xnote")),
            ignore = "private.xnote",
        )
        assertEquals(listOf(Step.TrashHere("Maths/a.xnote")), p.steps)
    }

    @Test fun anEmptyFolderMadeHereStays() {
        assertTrue(plan(local = listOf(dir("New"))).steps.isEmpty())
        assertTrue(plan(remote = listOf(remoteDir("Empty"))).steps.isEmpty())
    }

    @Test fun aDriveFolderLeftEmptyByDeletesGoes() {
        val d = there("Maths/a.xnote", "A")
        val maths = remoteDir("Maths")
        val p = plan(records = listOf(rec("Maths/a.xnote", "A")), local = listOf(dir("Maths")), remote = listOf(maths, d))
        assertEquals(listOf(Step.DeleteThere("Maths/a.xnote", d), Step.RemoveFolderThere("Maths", maths)), p.steps)
    }

    // --- two Drive files at one path ---

    @Test fun aSecondDriveFileWithTheSameBytesGoes() {
        val first = there("a.xnote", "A", id = "1", created = 1)
        val second = there("a.xnote", "A", id = "2", created = 2)
        val p = plan(remote = listOf(second, first))
        assertEquals(listOf(Step.DeleteThere("a.xnote", second)), p.steps)
        assertEquals(listOf(first), p.cloudOnly)
    }

    @Test fun aSecondDriveFileWithOtherBytesIsNumbered() {
        val first = there("a.xnote", "A", id = "1", created = 1)
        val second = there("a.xnote", "B", id = "2", created = 2)
        val p = plan(remote = listOf(first, second))
        assertEquals(listOf(Step.RenameThere("a_1.xnote", "a.xnote", second, follow = false)), p.steps)
        assertEquals(setOf("a.xnote", "a_1.xnote"), p.cloudOnly.map { it.path }.toSet())
    }

    @Test fun theDeviceThatSentTheSecondFileNumbersItsOwnCopy() {
        val first = there("a.xnote", "A", id = "1", created = 1)
        val second = there("a.xnote", "B", id = "2", created = 2)
        val p = plan(records = listOf(rec("a.xnote", "B", id = "2")), local = listOf(here("a.xnote")), remote = listOf(first, second), fetchAll = true)
        assertEquals(listOf(Step.RenameThere("a_1.xnote", "a.xnote", second, follow = true), Step.Download("a.xnote", first)), p.steps)
    }

    @Test fun theDeviceThatSentASecondHelperMergesItIntoTheFirst() {
        val path = SyncPaths.IGNORE_PATH
        val first = there(path, "A", id = "1", created = 1)
        val second = there(path, "B", id = "2", created = 2)
        val mine = plan(records = listOf(rec(path, "B", id = "2")), local = listOf(here(path)), remote = listOf(first, second), disk = Disk(mapOf(path to "B")))
        assertEquals(listOf(Step.Merge(path, first, null, mineNewer = true), Step.DeleteThere(path, second)), mine.steps)
        val other = plan(records = listOf(rec(path, "A", id = "1")), local = listOf(here(path)), remote = listOf(first, second))
        assertTrue(other.steps.isEmpty())
    }

    // --- the ignore file ---

    @Test fun anIgnoredNoteNeverSyncs() {
        val p = plan(local = listOf(here("Private/a.xnote")), ignore = "/Private/", fetchAll = true)
        assertTrue(p.steps.isEmpty())
        assertEquals(listOf("Private/a.xnote"), p.ignored)
    }

    @Test fun anIgnoredNoteOnlyDriveHoldsComesHereBeforeItLeaves() {
        val b = there("Private/b.xnote", "B")
        val p = plan(remote = listOf(b), ignore = "/Private/", fetchAll = false)
        assertEquals(listOf(Step.Download(b.path, b), Step.DeleteThere(b.path, b)), p.steps)
        assertTrue(p.cloudOnly.isEmpty())
    }

    @Test fun ignoringASyncedNoteTakesItOffDriveAndKeepsItHere() {
        val d = there("a.xnote", "A")
        val p = plan(records = listOf(rec("a.xnote", "A")), local = listOf(here("a.xnote")), remote = listOf(d), ignore = "a.xnote")
        assertEquals(listOf(Step.DeleteThere("a.xnote", d)), p.steps)
        // Another device, which pulled the ignore file first, keeps its copy too.
        assertEquals(Step.Forget("a.xnote"), plan(records = listOf(rec("a.xnote", "A")), local = listOf(here("a.xnote")), ignore = "a.xnote").only<Step.Forget>())
    }

    @Test fun theIgnoreFileCanBePlannedAlone() {
        val ignoreFile = there(SyncPaths.IGNORE_PATH, "I")
        val p = plan(local = listOf(here("a.xnote")), remote = listOf(ignoreFile), only = setOf(SyncPaths.key(SyncPaths.IGNORE_PATH)))
        assertEquals(Step.Download(SyncPaths.IGNORE_PATH, ignoreFile), p.only<Step.Download>())
    }

    // --- helpers and templates ---

    @Test fun helpersChangedOnBothMerge() {
        val r = rec(".xnote/pins.json", "P").copy(base = "{}")
        val d = there(".xnote/pins.json", "P2")
        val p = plan(records = listOf(r), local = listOf(here(".xnote/pins.json", modified = 200)), remote = listOf(d), disk = Disk(mapOf(".xnote/pins.json" to "P3")))
        assertEquals(Step.Merge(".xnote/pins.json", d, "{}", mineNewer = true), p.only<Step.Merge>())
    }

    @Test fun aTemplateChangedOnBothTakesTheNewerCopy() {
        val r = rec(".xnote/templates/t.xtemplate", "T")
        val d = there(".xnote/templates/t.xtemplate", "T2")
        val p = plan(records = listOf(r), local = listOf(here(".xnote/templates/t.xtemplate", modified = -5)), remote = listOf(d), disk = Disk(mapOf(".xnote/templates/t.xtemplate" to "T3")))
        assertEquals(Step.Download(".xnote/templates/t.xtemplate", d), p.only<Step.Download>())
    }

    @Test fun aHelperDeletedThereIsDeletedHereWithoutTrash() {
        val p = plan(records = listOf(rec(".xnote/colors.json", "C")), local = listOf(here(".xnote/colors.json")))
        assertEquals(Step.DeleteHere(".xnote/colors.json"), p.only<Step.DeleteHere>())
    }

    @Test fun aHelperDeletedHereButChangedThereComesBack() {
        val d = there(".xnote/colors.json", "C2")
        assertEquals(Step.Download(".xnote/colors.json", d), plan(records = listOf(rec(".xnote/colors.json", "C")), remote = listOf(d)).only<Step.Download>())
    }

    // --- order ---

    @Test fun movesComeFirstAndDeletesLast() {
        val gone = there("gone.xnote", "G")
        val moved = there("a.xnote", "A")
        val p = plan(
            records = listOf(rec("gone.xnote", "G"), rec("a.xnote", "A")),
            local = listOf(here("b.xnote"), here("new.xnote", size = 5)),
            remote = listOf(gone, moved),
            disk = Disk(mapOf("b.xnote" to "A")),
        )
        assertEquals(listOf(Step.MoveThere("b.xnote", "a.xnote", moved), Step.Upload("new.xnote", null), Step.DeleteThere("gone.xnote", gone)), p.steps)
    }
}
