package com.xnotes.sync

import com.xnotes.sync.SyncEngine.Action
import org.junit.Assert.assertEquals
import org.junit.Test

class SyncDecisionTest {
    private class Rem(override val id: String, override val lastModified: Long) : CloudStorage.RemoteFile {
        override val name = "a.xnote"
        override val size = 1L
        override val hash: String? = null
    }

    private val base = SyncState.Entry("r1", 100, 10, 1, pages = listOf("p"), doc = "d")
    private fun loc(modified: Long = 10) = LocalNoteStore.LocalEntry("a.xnote", "uri", 1, modified)
    private fun rem(id: String = "r1", modified: Long = 100): CloudStorage.RemoteFile = Rem(id, modified)

    private fun decide(
        loc: LocalNoteStore.LocalEntry?, rem: CloudStorage.RemoteFile?, st: SyncState.Entry? = base,
        suppress: Boolean = false, up: Boolean = true, down: Boolean = true,
    ) = SyncEngine.decide(loc, rem, st, isNote = true, suppressDeletes = suppress, up = up, down = down)

    @Test fun unchangedOnBothSidesDoesNothing() = assertEquals(Action.NONE, decide(loc(), rem()))

    @Test fun oneSidedChangesGoTheOtherWay() {
        assertEquals(Action.UPLOAD, decide(loc(11), rem()))
        assertEquals(Action.DOWNLOAD, decide(loc(), rem(modified = 101)))
        assertEquals(Action.DOWNLOAD, decide(loc(), rem(id = "r2")))
        assertEquals(Action.COMPARE, decide(loc(11), rem(modified = 101)))
    }

    @Test fun directionGatesTurnChangesIntoSkips() {
        assertEquals(Action.SKIP, decide(loc(11), rem(), up = false))
        assertEquals(Action.SKIP, decide(loc(), rem(modified = 101), down = false))
    }

    @Test fun newFilesAreCopiedOrCompared() {
        assertEquals(Action.UPLOAD, decide(loc(), null, st = null))
        assertEquals(Action.DOWNLOAD, decide(null, rem(), st = null))
        assertEquals(Action.COMPARE, decide(loc(), rem(), st = null))
    }

    @Test fun deletesSpreadOnlyWhenTheOtherSideIsUnchanged() {
        assertEquals(Action.DELETE_LOCAL, decide(loc(), null))
        assertEquals(Action.TRASH_REMOTE, decide(null, rem()))
        assertEquals(Action.UPLOAD_KEPT_EDIT, decide(loc(11), null))
        assertEquals(Action.DOWNLOAD_KEPT_EDIT, decide(null, rem(modified = 101)))
    }

    @Test fun suppressedOrGatedDeletesAreSkipped() {
        assertEquals(Action.SKIP, decide(loc(), null, suppress = true))
        assertEquals(Action.SKIP, decide(null, rem(), suppress = true))
        assertEquals(Action.SKIP, decide(loc(), null, down = false))
        assertEquals(Action.SKIP, decide(null, rem(), up = false))
    }

    @Test fun goneOnBothSidesDropsTheBaseline() = assertEquals(Action.FORGET, decide(null, null))

    @Test fun oldBaselinesGetFingerprints() =
        assertEquals(Action.BACKFILL, decide(loc(), rem(), st = base.copy(pages = null, doc = null)))

    @Test fun aCaseOnlyRenameMatchesTheLocalSpelling() {
        val remote = mapOf("Uni/a.xnote" to 1, "b.xnote" to 2)
        assertEquals(setOf("uni/a.xnote", "b.xnote"), SyncEngine.matchCase(remote, setOf("uni/a.xnote", "b.xnote")).keys)
    }

    @Test fun twoCloudSpellingsAreBothKept() {
        val remote = mapOf("Uni/a.xnote" to 1, "uni/a.xnote" to 2)
        assertEquals(remote, SyncEngine.matchCase(remote, setOf("uni/a.xnote")))
    }
}
