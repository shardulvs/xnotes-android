package com.xnotes.core.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReconcilerTest {

    /** A note both sides agree on: local stamp 100/1000, Drive revision r1, content "m1". */
    private fun rec(path: String, id: String = "id-$path", md5: String = "m1", rev: String = "r1") =
        SyncRecord(path, id, revision = rev, md5 = md5, size = 100, modified = 1000)

    private fun folderRec(path: String, id: String = "id-$path") = SyncRecord(path, id, folder = true)

    private fun here(path: String, size: Long = 100, modified: Long = 1000) = LocalItem(path, false, size, modified)

    private fun dirHere(path: String) = LocalItem(path, true)

    private fun there(path: String, id: String = "id-$path", md5: String = "m1", rev: String = "r1", created: Long = 1, paused: Boolean = false) =
        RemoteItem(id, path, false, md5, rev, created = created, paused = paused, device = "Pixel 8")

    private fun dirThere(path: String, id: String = "id-$path", paused: Boolean = false) = RemoteItem(id, path, true, paused = paused)

    private fun plan(
        records: List<SyncRecord> = emptyList(),
        local: List<LocalItem> = emptyList(),
        remote: List<RemoteItem> = emptyList(),
        md5: Map<String, String> = emptyMap(),
        held: Set<String> = emptySet(),
        due: Set<String> = emptySet(),
        settled: Boolean = true,
        fetchAll: Boolean = false,
        allow: Boolean = false,
    ): Plan = Reconciler.plan(
        SyncInputs(
            records, local, remote,
            localMd5 = { md5[it] ?: "m1" },
            held = { it in held },
            uploadDue = { it in due },
            settled = settled,
            fetchAll = fetchAll,
            allowMassDelete = allow,
        ),
    )

    private inline fun <reified T : Step> Plan.only(): T {
        assertEquals("steps: $steps", 1, steps.size)
        return steps[0] as T
    }

    // --- one side new ---

    @Test fun aNewNoteHereIsSent() {
        val s = plan(local = listOf(here("a.xnote"))).only<Step.Upload>()
        assertNull(s.record)
    }

    @Test fun aNewNoteOnDriveWaitsToBeOpened() {
        assertTrue(plan(remote = listOf(there("a.xnote"))).steps.isEmpty())
        plan(remote = listOf(there("a.xnote")), fetchAll = true).only<Step.Download>()
    }

    @Test fun foldersAreMadeBeforeWhatGoesInThem() {
        val p = plan(local = listOf(here("A/b.xnote"), dirHere("A")))
        assertEquals(2, p.steps.size)
        assertTrue(p.steps[0] is Step.MakeFolderThere)
        assertTrue(p.steps[1] is Step.Upload)
        plan(remote = listOf(dirThere("B"))).only<Step.MakeFolderHere>()
    }

    @Test fun aSidecarHoldingOnlyTrashStaysHere() {
        assertTrue(plan(local = listOf(dirHere(".xnote"))).steps.isEmpty())
        val p = plan(local = listOf(dirHere(".xnote"), here(".xnote/pins.json")))
        assertTrue(p.steps[0] is Step.MakeFolderThere)
        assertTrue(p.steps[1] is Step.Upload)
    }

    @Test fun helperFilesComeDownEvenWhenNotesWait() {
        plan(remote = listOf(there(".xnote/pins.json"))).only<Step.Download>()
    }

    // --- both sides known ---

    @Test fun nothingMovedIsNothingToDo() {
        assertTrue(plan(listOf(rec("a.xnote")), listOf(here("a.xnote")), listOf(there("a.xnote"))).steps.isEmpty())
    }

    @Test fun anEditHereIsSent() {
        val s = plan(listOf(rec("a.xnote")), listOf(here("a.xnote", modified = 2000)), listOf(there("a.xnote")), md5 = mapOf("a.xnote" to "m2"))
            .only<Step.Upload>()
        assertEquals("id-a.xnote", s.record?.id)
    }

    @Test fun anEditOnDriveIsFetched() {
        plan(listOf(rec("a.xnote")), listOf(here("a.xnote")), listOf(there("a.xnote", md5 = "m3", rev = "r2"))).only<Step.Download>()
    }

    @Test fun editsOnBothSidesAreAQuestion() {
        val s = plan(
            listOf(rec("a.xnote")), listOf(here("a.xnote", modified = 2000)), listOf(there("a.xnote", md5 = "m3", rev = "r2")),
            md5 = mapOf("a.xnote" to "m2"),
        ).only<Step.Ask>()
        assertEquals(Question.CONFLICT, s.question)
    }

    @Test fun theSameEditOnBothSidesIsOnlyRecorded() {
        plan(
            listOf(rec("a.xnote")), listOf(here("a.xnote", modified = 2000)), listOf(there("a.xnote", md5 = "m2", rev = "r2")),
            md5 = mapOf("a.xnote" to "m2"),
        ).only<Step.Link>()
    }

    @Test fun aStampThatMovedAloneIsSettled() {
        val s = plan(listOf(rec("a.xnote")), listOf(here("a.xnote", modified = 5000)), listOf(there("a.xnote"))).only<Step.Settle>()
        assertEquals(5000L, s.modified)
    }

    // --- open notes ---

    @Test fun anOpenNotesEditsWaitUntilItIsLeftOrItsTimeIsUp() {
        val records = listOf(rec("a.xnote"))
        val local = listOf(here("a.xnote", modified = 2000))
        val remote = listOf(there("a.xnote"))
        val md5 = mapOf("a.xnote" to "m2")
        assertTrue(plan(records, local, remote, md5, held = setOf("a.xnote")).steps.isEmpty())
        plan(records, local, remote, md5, held = setOf("a.xnote"), due = setOf("a.xnote")).only<Step.Upload>()
    }

    @Test fun anOpenNoteTakesDrivesVersionOnlyOnceLeft() {
        val remote = listOf(there("a.xnote", md5 = "m3", rev = "r2"))
        assertTrue(plan(listOf(rec("a.xnote")), listOf(here("a.xnote")), remote, held = setOf("a.xnote")).steps.isEmpty())
    }

    @Test fun anOpenNoteEditedOnBothSidesIsAskedAboutWhenLeft() {
        val s = plan(
            listOf(rec("a.xnote")), listOf(here("a.xnote", modified = 2000)), listOf(there("a.xnote", md5 = "m3", rev = "r2")),
            md5 = mapOf("a.xnote" to "m2"), held = setOf("a.xnote"),
        ).only<Step.Ask>()
        assertEquals(Question.CONFLICT, s.question)
    }

    // --- deletes ---

    @Test fun goneFromDriveGoesToTrashHere() {
        plan(listOf(rec("a.xnote")), listOf(here("a.xnote"))).only<Step.TrashHere>()
    }

    @Test fun goneFromDriveWithEditsHereIsAQuestion() {
        val s = plan(listOf(rec("a.xnote")), listOf(here("a.xnote", modified = 2000)), md5 = mapOf("a.xnote" to "m2")).only<Step.Ask>()
        assertEquals(Question.DELETED_THERE, s.question)
    }

    @Test fun deletedHereGoesToDrivesTrash() {
        plan(listOf(rec("a.xnote").copy(deleted = true)), remote = listOf(there("a.xnote"))).only<Step.TrashThere>()
    }

    @Test fun deletedHereButEditedThereIsAQuestion() {
        val s = plan(listOf(rec("a.xnote").copy(deleted = true)), remote = listOf(there("a.xnote", md5 = "m3", rev = "r2"))).only<Step.Ask>()
        assertEquals(Question.EDITED_THERE, s.question)
    }

    @Test fun whatAnUnreadFolderHidesIsNotGone() {
        val p = Reconciler.plan(SyncInputs(listOf(rec("A/a.xnote")), emptyList(), listOf(there("A/a.xnote")), unread = { it.startsWith("A/") }))
        assertTrue(p.steps.isEmpty())
    }

    @Test fun goneOnBothSidesIsForgotten() {
        plan(listOf(rec("a.xnote"))).only<Step.Forget>()
    }

    @Test fun aFolderGoneFromDriveGoesToTrashWhole() {
        val records = listOf(folderRec("A"), rec("A/x.xnote"), rec("A/y.xnote"))
        val local = listOf(dirHere("A"), here("A/x.xnote"), here("A/y.xnote"))
        val s = plan(records, local).only<Step.TrashHere>()
        assertEquals("A", s.path)
    }

    @Test fun aFolderGoneFromDriveComesBackForANewNoteInIt() {
        val records = listOf(folderRec("A"), rec("A/x.xnote"))
        val local = listOf(dirHere("A"), here("A/x.xnote"), here("A/new.xnote"))
        val p = plan(records, local)
        assertTrue(p.steps.any { it is Step.MakeFolderThere && it.path == "A" })
        assertTrue(p.steps.any { it is Step.Upload && it.path == "A/new.xnote" })
        assertTrue(p.steps.any { it is Step.TrashHere && it.path == "A/x.xnote" })
    }

    @Test fun aFolderDeletedHereGoesToDrivesTrashWhole() {
        val records = listOf(folderRec("A").copy(deleted = true), rec("A/x.xnote").copy(deleted = true))
        val remote = listOf(dirThere("A"), there("A/x.xnote"))
        val s = plan(records, remote = remote).only<Step.TrashThere>()
        assertEquals("A", s.path)
    }

    @Test fun aFolderWithANoteOpenInItWaits() {
        val records = listOf(folderRec("A"), rec("A/x.xnote"))
        val local = listOf(dirHere("A"), here("A/x.xnote"))
        assertTrue(plan(records, local, held = setOf("A/x.xnote")).steps.isEmpty())
    }

    @Test fun tooManyMissingNotesStopToAsk() {
        val records = (1..20).map { rec("n$it.xnote") }
        val local = (1..8).map { here("n$it.xnote") }
        val remote = (1..20).map { there("n$it.xnote") }
        val p = plan(records, local, remote)
        assertEquals(Block.GONE_HERE, p.block)
        assertEquals(12, p.blocked)
        assertTrue(p.steps.none { it is Step.TrashThere })
        assertEquals(12, plan(records, local, remote, allow = true).steps.count { it is Step.TrashThere })
    }

    @Test fun tooManyNotesGoneFromDriveStopToAsk() {
        val records = (1..20).map { rec("n$it.xnote") }
        val local = (1..20).map { here("n$it.xnote") }
        val remote = (1..5).map { there("n$it.xnote") }
        val p = plan(records, local, remote)
        assertEquals(Block.GONE_THERE, p.block)
        assertTrue(p.steps.none { it is Step.TrashHere })
    }

    // --- pause, local only, questions ---

    @Test fun aPausedNoteIsLeftAlone() {
        val remote = listOf(there("a.xnote", md5 = "m3", rev = "r2", paused = true))
        assertTrue(plan(listOf(rec("a.xnote")), listOf(here("a.xnote")), remote).steps.isEmpty())
    }

    @Test fun aNewNoteInAPausedFolderStaysHere() {
        val p = plan(listOf(folderRec("A")), listOf(dirHere("A"), here("A/new.xnote")), listOf(dirThere("A", paused = true)))
        assertTrue(p.steps.isEmpty())
    }

    @Test fun aLocalOnlyNoteIsNotSent() {
        assertTrue(plan(listOf(rec("a.xnote").copy(localOnly = true)), listOf(here("a.xnote", modified = 9)), md5 = mapOf("a.xnote" to "m9")).steps.isEmpty())
    }

    @Test fun aFolderKeptHereOnlyKeepsItsColoursAndNewNotesHere() {
        val records = listOf(folderRec("A").copy(localOnly = true), rec("A/.xnote/colors.json").copy(localOnly = true), folderRec("A/.xnote").copy(localOnly = true))
        val local = listOf(dirHere("A"), dirHere("A/.xnote"), here("A/.xnote/colors.json", modified = 7), here("A/new.xnote"))
        assertTrue(plan(records, local, md5 = mapOf("A/.xnote/colors.json" to "m7")).steps.isEmpty())
    }

    @Test fun aQuestionHoldsItsNote() {
        val r = rec("a.xnote").copy(question = Question.CONFLICT)
        assertTrue(plan(listOf(r), listOf(here("a.xnote", modified = 2000)), listOf(there("a.xnote", md5 = "m3", rev = "r2")), md5 = mapOf("a.xnote" to "m2")).steps.isEmpty())
    }

    // --- joining, clashes and moves ---

    @Test fun joiningMatchesTheSameNotesAndAsksAboutDifferentOnes() {
        val p = plan(
            local = listOf(here("same.xnote"), here("diff.xnote")),
            remote = listOf(there("same.xnote", md5 = "s"), there("diff.xnote", md5 = "d1")),
            md5 = mapOf("same.xnote" to "s", "diff.xnote" to "d2"),
            settled = false,
        )
        assertTrue(p.steps.any { it is Step.Link && it.path == "same.xnote" })
        assertTrue(p.steps.any { it is Step.Ask && it.path == "diff.xnote" && it.question == Question.CONFLICT })
    }

    @Test fun twoNewNotesAtOnePathNumberTheLocalOne() {
        val s = plan(local = listOf(here("untitled_5.xnote")), remote = listOf(there("untitled_5.xnote", md5 = "x")), md5 = mapOf("untitled_5.xnote" to "y"))
            .only<Step.Rename>()
        assertEquals("untitled_5_1.xnote", s.to)
    }

    @Test fun aMoveOnDriveIsFollowedHere() {
        val s = plan(listOf(rec("a.xnote", id = "x")), listOf(here("a.xnote")), listOf(there("B/a.xnote", id = "x"))).only<Step.MoveHere>()
        assertEquals("B/a.xnote", s.to)
    }

    @Test fun aMoveHereIsFollowedOnDrive() {
        val r = rec("B/a.xnote", id = "x").copy(remotePath = "a.xnote")
        plan(listOf(r), listOf(here("B/a.xnote")), listOf(there("a.xnote", id = "x"))).only<Step.MoveThere>()
    }

    @Test fun aFolderMoveCarriesWhatIsInIt() {
        val records = listOf(folderRec("A", id = "f"), rec("A/x.xnote", id = "x"))
        val remote = listOf(dirThere("B", id = "f"), there("B/x.xnote", id = "x"))
        val s = plan(records, listOf(dirHere("A"), here("A/x.xnote")), remote).only<Step.MoveHere>()
        assertEquals("B", s.to)
    }

    @Test fun theLaterOfTwoDriveFilesAtOnePathIsNumbered() {
        val p = plan(remote = listOf(there("a.xnote", id = "late", created = 9), there("a.xnote", id = "early", created = 1)))
        val s = p.only<Step.RenameThere>()
        assertEquals("late", s.remote.id)
        assertEquals("a_1.xnote", s.to)
    }

    // --- helper files ---

    @Test fun helperFilesEditedOnBothSidesMerge() {
        val r = rec(".xnote/pins.json")
        plan(listOf(r), listOf(here(".xnote/pins.json", modified = 2000)), listOf(there(".xnote/pins.json", md5 = "m3", rev = "r2")), md5 = mapOf(".xnote/pins.json" to "m2"))
            .only<Step.Merge>()
    }

    @Test fun aTemplateEditedOnBothSidesKeepsTheNewer() {
        val r = rec(".xnote/templates/t.xtemplate")
        val remote = listOf(there(".xnote/templates/t.xtemplate", md5 = "m3", rev = "r2").copy(modified = 1500))
        plan(listOf(r), listOf(here(".xnote/templates/t.xtemplate", modified = 2000)), remote, md5 = mapOf(".xnote/templates/t.xtemplate" to "m2"))
            .only<Step.Upload>()
    }
}
