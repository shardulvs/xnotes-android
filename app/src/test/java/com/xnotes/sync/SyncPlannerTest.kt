package com.xnotes.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncPlannerTest {

    private fun base(path: String = "a.xnote", id: String = "id-a", hash: String = "h1", size: Long = 10) =
        BaseEntry(path, id, hash, size)

    private fun local(path: String = "a.xnote", hash: String = "h1", size: Long = 10) =
        LocalEntry(path, hash, size)

    private fun remote(path: String = "a.xnote", id: String = "id-a", hash: String = "h1", size: Long = 10) =
        RemoteEntry(path, id, hash, size)

    private fun only(plan: SyncPlan): SyncAction {
        assertNull(plan.aborted)
        assertEquals(plan.actions.toString(), 1, plan.actions.size)
        return plan.actions.single()
    }

    @Test fun anUntouchedLibraryIsQuiet() {
        val plan = SyncPlanner.plan(listOf(base()), listOf(local()), listOf(remote()))
        assertTrue(plan.isQuiet)
    }

    @Test fun newFilesTravelBothWays() {
        assertTrue(only(SyncPlanner.plan(emptyList(), listOf(local()), emptyList())) is SyncAction.UploadNew)
        assertTrue(only(SyncPlanner.plan(emptyList(), emptyList(), listOf(remote()))) is SyncAction.DownloadNew)
    }

    @Test fun oneSidedEditsTravel() {
        val up = only(SyncPlanner.plan(listOf(base()), listOf(local(hash = "h2")), listOf(remote())))
        assertEquals(SyncAction.UploadUpdate(local(hash = "h2"), "id-a"), up)
        val down = only(SyncPlanner.plan(listOf(base()), listOf(local()), listOf(remote(hash = "h2"))))
        assertTrue(down is SyncAction.DownloadUpdate)
    }

    @Test fun bothEditedIsAConflictNeverAnOverwrite() {
        val action = only(SyncPlanner.plan(listOf(base()), listOf(local(hash = "h2")), listOf(remote(hash = "h3"))))
        assertEquals(ConflictReason.BOTH_EDITED, (action as SyncAction.Conflict).reason)
    }

    @Test fun bothNewAtOnePathConflictsUnlessTheBytesAgree() {
        val clash = only(SyncPlanner.plan(emptyList(), listOf(local(hash = "h2")), listOf(remote(hash = "h3"))))
        assertEquals(ConflictReason.BOTH_NEW, (clash as SyncAction.Conflict).reason)
        val agree = only(SyncPlanner.plan(emptyList(), listOf(local()), listOf(remote())))
        assertTrue(agree is SyncAction.Adopt)
    }

    @Test fun theSameEditOnBothSidesIsAdoptedNotConflicted() {
        val action = only(SyncPlanner.plan(listOf(base()), listOf(local(hash = "h2")), listOf(remote(hash = "h2"))))
        assertTrue(action is SyncAction.Adopt)
    }

    @Test fun aDeletionTravelsOnlyOverAnUntouchedCopy() {
        assertTrue(only(SyncPlanner.plan(listOf(base()), emptyList(), listOf(remote()))) is SyncAction.TrashRemote)
        assertTrue(only(SyncPlanner.plan(listOf(base()), listOf(local()), emptyList())) is SyncAction.DeleteLocal)
    }

    @Test fun anEditBeatsADeletionOnEitherSide() {
        // Deleted here, edited there: it comes back.
        assertTrue(only(SyncPlanner.plan(listOf(base()), emptyList(), listOf(remote(hash = "h2")))) is SyncAction.DownloadUpdate)
        // Trashed on Drive, edited here: it goes back up, as a new Drive file.
        assertTrue(only(SyncPlanner.plan(listOf(base()), listOf(local(hash = "h2")), emptyList())) is SyncAction.UploadNew)
    }

    @Test fun goneFromBothSidesIsForgotten() {
        assertTrue(only(SyncPlanner.plan(listOf(base()), emptyList(), emptyList())) is SyncAction.Forget)
    }

    @Test fun aReplacedDriveFileCountsAsChanged() {
        // Same name and bytes, new id: somebody replaced it in Drive's own UI.
        val action = only(SyncPlanner.plan(listOf(base()), listOf(local()), listOf(remote(id = "id-new"))))
        assertTrue(action is SyncAction.Adopt) // bytes agree, so the ledger just learns the new id
        val edited = only(SyncPlanner.plan(listOf(base()), listOf(local(hash = "h2")), listOf(remote(id = "id-new"))))
        assertTrue(edited is SyncAction.Conflict)
    }

    @Test fun trashingANoteIsARenameNotAReupload() {
        val trashed = ".xnote/trash/1-abc/a.xnote"
        val action = only(SyncPlanner.plan(listOf(base()), listOf(local(path = trashed)), listOf(remote())))
        assertEquals(SyncAction.MoveRemote("a.xnote", trashed, "id-a", "h1", 10), action)
    }

    @Test fun aDriveRenameIsRecognisedByItsId() {
        val action = only(SyncPlanner.plan(listOf(base()), listOf(local()), listOf(remote(path = "renamed.xnote"))))
        assertEquals(SyncAction.MoveLocal("a.xnote", "renamed.xnote", "id-a", "h1", 10), action)
    }

    @Test fun identicalBlankNotesAreNotEvidenceOfARename() {
        val bases = listOf(base("a.xnote", "id-a"), base("b.xnote", "id-b"))
        val plan = SyncPlanner.plan(
            bases,
            listOf(local(path = "c.xnote")),
            listOf(remote("a.xnote", "id-a"), remote("b.xnote", "id-b")),
        )
        assertTrue(plan.actions.none { it is SyncAction.MoveRemote })
        assertEquals(2, plan.actions.count { it is SyncAction.TrashRemote })
        assertEquals(1, plan.actions.count { it is SyncAction.UploadNew })
    }

    @Test fun aRenameWithAnEditDuplicatesRatherThanLoses() {
        // Renamed on Drive, edited here: no clean move, so both copies survive.
        val plan = SyncPlanner.plan(listOf(base()), listOf(local(hash = "h2")), listOf(remote(path = "renamed.xnote")))
        assertTrue(plan.actions.any { it is SyncAction.UploadNew })
        assertTrue(plan.actions.any { it is SyncAction.DownloadNew })
        assertTrue(plan.actions.none { it is SyncAction.DeleteLocal || it is SyncAction.TrashRemote })
    }

    @Test fun anOpenNoteIsNotDownloadedOverDeletedOrMoved() {
        val download = SyncPlanner.plan(listOf(base()), listOf(local()), listOf(remote(hash = "h2")), protectedPaths = setOf("a.xnote"))
        assertEquals(listOf("a.xnote"), download.deferred)
        assertTrue(download.actions.isEmpty())

        val move = SyncPlanner.plan(listOf(base()), listOf(local()), listOf(remote(path = "renamed.xnote")), protectedPaths = setOf("a.xnote"))
        assertEquals(listOf("a.xnote"), move.deferred)
        assertTrue(move.actions.isEmpty())

        // Uploading the open note's own edit is the ordinary case and still runs.
        val upload = SyncPlanner.plan(listOf(base()), listOf(local(hash = "h2")), listOf(remote()), protectedPaths = setOf("a.xnote"))
        assertTrue(only(upload) is SyncAction.UploadUpdate)
    }

    @Test fun aMassDeletionIsRefusedUntilTheUserSaysSo() {
        val bases = (1..20).map { base("n$it.xnote", "id-$it", "h$it") }
        val remotes = (1..20).map { remote("n$it.xnote", "id-$it", "h$it") }
        assertNotNull(SyncPlanner.plan(bases, emptyList(), remotes).aborted) // folder permission lost?
        assertNotNull(SyncPlanner.plan(bases, (1..5).map { local("n$it.xnote", "h$it") }, remotes).aborted)
        val allowed = SyncPlanner.plan(bases, emptyList(), remotes, allowMassDeletion = true)
        assertEquals(20, allowed.actions.count { it is SyncAction.TrashRemote })
        // A few deletions in a large library are ordinary.
        val ordinary = SyncPlanner.plan(bases, (1..18).map { local("n$it.xnote", "h$it") }, remotes)
        assertNull(ordinary.aborted)
        assertEquals(2, ordinary.actions.size)
    }

    @Test fun openNotesDoNotTalkTheMassDeletionGuardOutOfFiring() {
        // 12 synced files; Drive deletes 11, three of which are open here. The eight
        // deletions that would run today are below the guard's count on their own — the
        // plan's decisions are what the guard counts, deferred ones included.
        val bases = (1..12).map { base("n$it.xnote", "id-$it", "h$it") }
        val locals = (1..12).map { local("n$it.xnote", "h$it") }
        val remotes = listOf(remote("n1.xnote", "id-1", "h1"))
        val open = setOf("n10.xnote", "n11.xnote", "n12.xnote")
        val plan = SyncPlanner.plan(bases, locals, remotes, protectedPaths = open)
        assertNotNull(plan.aborted)
    }

    @Test fun aChainedRenameIsNotAPlanThatDeletesTheMiddle() {
        // On Drive: b renamed to c, and a renamed to b. The file now at b is not the
        // file that left b, so no clean move may settle b away.
        val bases = listOf(base("a.xnote", "id-a", "ha"), base("b.xnote", "id-b", "hb"))
        val locals = listOf(local("a.xnote", "ha"), local("b.xnote", "hb"))
        val remotes = listOf(remote("b.xnote", "id-a", "ha"), remote("c.xnote", "id-b", "hb"))
        val plan = SyncPlanner.plan(bases, locals, remotes)
        assertNull(plan.aborted)
        // No clean move settles b away; the chain is settled by the main loop instead:
        // b is downloaded over (it holds a's bytes now), c arrives new, and a's local
        // file goes only because its bytes stand at b on both sides — nothing is lost
        // and nothing waits for a later sync to come back.
        assertTrue(plan.actions.none { it is SyncAction.MoveLocal && it.fromPath == "b.xnote" })
        assertTrue(plan.actions.any { it is SyncAction.DownloadUpdate && it.path == "b.xnote" })
        assertTrue(plan.actions.any { it is SyncAction.DownloadNew && it.path == "c.xnote" })
    }

    @Test fun conflictCopiesSitBesideTheNoteAndKeepItsExtension() {
        assertEquals(
            "講義/線型代数 (conflict 2026-12-10 Xiaomi Pad).xnote",
            conflictPath("講義/線型代数.xnote", "2026-12-10", "Xiaomi Pad", emptySet()),
        )
        val taken = setOf("a (conflict 2026-12-10 Pad).pdf")
        assertEquals("a (conflict 2026-12-10 Pad 2).pdf", conflictPath("a.pdf", "2026-12-10", "Pad", taken))
        assertEquals("a (conflict).xcanvas", conflictPath("a.xcanvas", "", "", emptySet()))
        // A file named only by its extension: the copy must still end in it, or the copy
        // is not a syncable path and the ledger entry for it poisons the next load.
        val dotfile = conflictPath(".xnote", "2026-12-11", "Pad", emptySet())
        assertTrue(isSyncablePath(dotfile))
        assertTrue(dotfile.endsWith(".xnote"))
    }

    @Test fun syncCarriesDocumentsAndSidecarsAndNothingElse() {
        assertTrue(isSyncablePath("講義/線型代数.xnote"))
        assertTrue(isSyncablePath("board.xcanvas"))
        assertTrue(isSyncablePath("slides.PDF"))
        assertTrue(isSyncablePath(".xnote/pins.json"))
        assertTrue(isSyncablePath(".xnote/trash/1-abc/trash.json"))
        assertTrue(isSyncablePath("講義/.xnote/colors.json"))
        assertFalse(isSyncablePath("readme.txt"))
        assertFalse(isSyncablePath(".git/config"))
        assertTrue(isSyncablePath(".hidden.xnote")) // the explorer lists it, so sync carries it
        assertFalse(isSyncablePath("../outside.xnote"))
        assertFalse(isSyncablePath("/absolute.xnote"))
        assertFalse(isSyncablePath("folder/"))
    }

    @Test fun theHashIsDrivesMd5Checksum() {
        assertEquals("d41d8cd98f00b204e9800998ecf8427e", ContentHash.of(ByteArray(0)))
        assertEquals("5d41402abc4b2a76b9719d911017c592", ContentHash.of("hello".toByteArray()))
    }
}
