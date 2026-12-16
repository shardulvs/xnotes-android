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
        for (k in listOf(LogKind.UPLOADED, LogKind.UPLOADED, LogKind.DOWNLOADED, LogKind.MOVED_THERE, LogKind.TRASHED_HERE, LogKind.ASKED, LogKind.ANSWERED, LogKind.IGNORED)) {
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

    @Test fun whatIsLeftToUploadCountsEachNoteOnce() {
        val left = SyncTotals.uploadLeft(
            running = mapOf("a/one.xnote" to 400L),
            queue = listOf(Queued("A/One.xnote", true, 1_000), Queued("A/Two.xnote", true, 2_000), Queued("B/Down.xnote", false, 5_000)),
            waiting = listOf(
                Waiting("A/Two.xnote", 2_100, WaitReason.QUEUED),
                Waiting("C/Open.xnote", 300, WaitReason.OPEN),
                Waiting("C/Unknown.xnote", -1, WaitReason.NEXT_CHECK),
            ),
        )
        assertEquals("the running rest, the queued upload, the open note", 400L + 2_000L + 300L, left)
        assertEquals(0L, SyncTotals.uploadLeft(emptyMap(), listOf(Queued("B/Down.xnote", false, 5_000)), emptyList()))
    }

    @Test fun aFolderKeepsItsOwnMarkUnlessSomethingInsideNeedsTheEye() {
        assertEquals(Mark.SYNCED, SyncMarks.folder(Mark.SYNCED, null))
        assertEquals(Mark.WAITING, SyncMarks.folder(Mark.SYNCED, Mark.WAITING))
        assertEquals(Mark.IGNORED, SyncMarks.folder(Mark.IGNORED, null))
        assertEquals(Mark.SENDING, SyncMarks.folder(Mark.IGNORED, Mark.SENDING))
        assertEquals(Mark.PROBLEM, SyncMarks.worse(Mark.SENDING, Mark.PROBLEM))
        assertEquals(Mark.FETCHING, SyncMarks.worse(Mark.FETCHING, Mark.WAITING))
        assertEquals(Mark.WAITING, SyncMarks.worse(null, Mark.WAITING))
    }

    @Test fun theLogReadsAsOneBlockAPassAndOneAKindOfToggle() {
        fun e(at: Long, kind: LogKind, path: String = "a.xnote") = LogEntry(at * 1000L, kind, path)
        val log = listOf(
            e(1000, LogKind.IGNORED, ""),
            e(900, LogKind.DELETED_THERE), e(890, LogKind.DELETED_THERE), e(880, LogKind.UPLOADED, ".xnote/syncignore"),
            e(860, LogKind.IGNORED, ""),
            e(850, LogKind.SYNCED_AGAIN, "DEBUG"),
            e(840, LogKind.IGNORED, "guide"), e(835, LogKind.IGNORED, "daily"),
            e(100, LogKind.UPLOADED), e(90, LogKind.DOWNLOADED),
        )
        val blocks = LogBlock.of(log)
        assertEquals(listOf(1, 3, 1, 1, 2, 2), blocks.map { it.entries.size })
        assertEquals(listOf(true, false, true, true, true, false), blocks.map { it.byUser })
        assertEquals(2, blocks[1].count(LogKind.DELETED_THERE))
        assertEquals(880_000L, blocks[1].startedAt)
        assertTrue(LogBlock.of(emptyList()).isEmpty())
    }
}
