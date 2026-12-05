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

    @Test fun whatIsLeftToUploadCountsEachNoteOnceAndLeavesPausedOnesOut() {
        val left = SyncTotals.uploadLeft(
            running = mapOf("a/one.xnote" to 400L),
            queue = listOf(Queued("A/One.xnote", true, 1_000), Queued("A/Two.xnote", true, 2_000), Queued("B/Down.xnote", false, 5_000)),
            waiting = listOf(
                Waiting("A/Two.xnote", 2_100, WaitReason.QUEUED),
                Waiting("C/Open.xnote", 300, WaitReason.OPEN),
                Waiting("C/Frozen.xnote", 9_000, WaitReason.PAUSED),
                Waiting("C/Unknown.xnote", -1, WaitReason.NEXT_CHECK),
            ),
        )
        assertEquals("the running rest, the queued upload, the open note", 400L + 2_000L + 300L, left)
        assertEquals(0L, SyncTotals.uploadLeft(emptyMap(), listOf(Queued("B/Down.xnote", false, 5_000)), emptyList()))
    }

    @Test fun whatIsLeftToFetchIsWhatDriveChangedAndThisDeviceDidNot() {
        fun rec(path: String, id: String, rev: String = "r1", md5: String = "m1") = SyncRecord(path, id, revision = rev, md5 = md5, size = 10, modified = 100)
        fun here(path: String, size: Long = 10, modified: Long = 100) = SyncPaths.key(path) to LocalItem(path, false, size, modified)
        val records = listOf(
            rec("Math/Newer.xnote", "a"),
            rec("Math/Same.xnote", "b"),
            rec("Math/Both.xnote", "c"),
            rec("Math/Frozen.xnote", "d"),
            rec("Math/Asked.xnote", "e").copy(question = Question.CONFLICT),
            rec("Math/Gone.xnote", "f"),
            rec("Math/Renamed.xnote", "g"),
            rec("Old", "h").copy(folder = true),
        )
        val remote = listOf(
            RemoteItem("a", "Math/Newer.xnote", false, md5 = "m2", revision = "r2"),
            RemoteItem("b", "Math/Same.xnote", false, md5 = "m1", revision = "r2"),
            RemoteItem("c", "Math/Both.xnote", false, md5 = "m2", revision = "r2"),
            RemoteItem("d", "Math/Frozen.xnote", false, md5 = "m2", revision = "r2"),
            RemoteItem("e", "Math/Asked.xnote", false, md5 = "m2", revision = "r2"),
            RemoteItem("f", "Math/Gone.xnote", false, md5 = "m2", revision = "r2"),
            RemoteItem("g", "Math/Moved.xnote", false, md5 = "m2", revision = "r2"),
            RemoteItem("n", "Math/New.xnote", false, md5 = "m9", revision = "r1"),
            RemoteItem("o", "Old/Inside.xnote", false, md5 = "m9", revision = "r1"),
            RemoteItem("t", "Math/Settings.json", false, md5 = "m9", revision = "r1"),
        )
        val local = mapOf(
            here("Math/Newer.xnote"), here("Math/Same.xnote"), here("Math/Both.xnote", modified = 200), here("Math/Frozen.xnote"),
            here("Math/Asked.xnote"), here("Math/Renamed.xnote"),
        )
        val skip = { path: String -> path == "Math/Frozen.xnote" }
        assertEquals(
            "Drive's newer content only, wherever Drive moved it",
            listOf("Math/Newer.xnote", "Math/Renamed.xnote"),
            SyncTotals.toFetch(records, remote, local, fetchAll = false, skip),
        )
        assertEquals(
            "with new notes downloaded, the one only Drive holds too, but nothing inside a folder deleted here",
            listOf("Math/New.xnote", "Math/Newer.xnote", "Math/Renamed.xnote"),
            SyncTotals.toFetch(records, remote, local, fetchAll = true, skip),
        )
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
