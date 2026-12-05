package com.xnotes.core.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncActivityTest {

    @Test fun theLogKeepsTheNewestLinesFirstUpToItsSize() {
        val log = ActivityLog(max = 3)
        for (i in 1..5) log.add(LogEntry(i.toLong(), LogKind.UPLOADED, "n$i.xnote"))
        assertEquals(listOf("n5.xnote", "n4.xnote", "n3.xnote"), log.all().map { it.path })
        log.restore(listOf(LogEntry(9, LogKind.DOWNLOADED, "a"), LogEntry(8, LogKind.DOWNLOADED, "b"), LogEntry(7, LogKind.DOWNLOADED, "c"), LogEntry(6, LogKind.DOWNLOADED, "d")))
        assertEquals(listOf("a", "b", "c"), log.all().map { it.path })
        log.clear()
        assertTrue(log.all().isEmpty())
    }

    @Test fun aSummaryCountsWhatAPassDidAndNotWhatTheUserAsked() {
        var s = PassSummary(0, 0)
        assertTrue(s.quiet)
        for (k in listOf(LogKind.UPLOADED, LogKind.UPLOADED, LogKind.DOWNLOADED, LogKind.MOVED_THERE, LogKind.TRASHED_HERE, LogKind.ASKED, LogKind.ANSWERED, LogKind.PAUSED)) {
            s = s.counting(k)
        }
        assertEquals(PassSummary(0, 0, up = 2, down = 1, moved = 1, removed = 1, asked = 1), s)
        assertFalse(s.quiet)
    }

    @Test fun aFolderShowsTheMostPressingStateInsideIt() {
        val rolled = SyncMarks.rollUp(
            mapOf(
                "Physics/Week 3.xnote" to Mark.PROBLEM,
                "Physics/Labs/Lab 1.xnote" to Mark.WAITING,
                "Maths/Algebra.xnote" to Mark.SYNCED,
                "Chem/New.xnote" to Mark.BEHIND,
                "Top.xnote" to Mark.WAITING,
            ),
        )
        assertEquals(Mark.PROBLEM, rolled["physics"])
        assertEquals(Mark.WAITING, rolled["physics/labs"])
        assertEquals(Mark.WAITING, rolled["chem"])
        assertNull("nothing pressing in Maths", rolled["maths"])
        assertNull("the top folder is not a tile", rolled[""])
    }

    @Test fun theQueueIndexFindsANoteAndWhatWaitsUnderAFolder() {
        val index = QueueIndex(
            listOf(
                Queued("Physics/Labs/Lab 1.xnote", up = false, size = 10),
                Queued("Physics/Week 3.xnote", up = true, size = 20),
                Queued("Top.xnote", up = true, size = 30),
            ),
        )
        assertEquals(20L, index["physics/week 3.xnote"]?.size)
        assertNull(index["physics/week 4.xnote"])
        assertEquals("the first queued under a folder gives its mark", Mark.BEHIND, index.inside("physics"))
        assertEquals(Mark.BEHIND, index.inside("physics/labs"))
        assertNull(index.inside("maths"))
        assertEquals(2, index.count("physics"))
        assertEquals(1, index.count("physics/labs"))
        assertEquals(0, index.count(""))
    }

    @Test fun aFolderKeepsItsOwnMarkUnlessSomethingInsideNeedsTheEye() {
        assertEquals(Mark.SYNCED, SyncMarks.folder(Mark.SYNCED, null))
        assertEquals(Mark.WAITING, SyncMarks.folder(Mark.SYNCED, Mark.WAITING))
        assertEquals(Mark.PAUSED, SyncMarks.folder(Mark.PAUSED, null))
        assertEquals(Mark.SENDING, SyncMarks.folder(Mark.PAUSED, Mark.SENDING))
        assertEquals(Mark.PROBLEM, SyncMarks.worse(Mark.SENDING, Mark.PROBLEM))
        assertEquals(Mark.FETCHING, SyncMarks.worse(Mark.FETCHING, Mark.WAITING))
        assertEquals(Mark.WAITING, SyncMarks.worse(null, Mark.WAITING))
    }
}
