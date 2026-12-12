package com.xnotes.sync

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * When a sync may start on its own, and what stands written down between one and the next.
 * The worker, the lock and Play services are the device's to prove; every answer that could
 * send a library somewhere nobody asked, or quieten sync for good, is decided here first.
 */
class AutoSyncTest {

    @get:Rule val folder = TemporaryFolder()

    private val root = "content://com.android.externalstorage.documents/tree/primary%3ANotes"
    private val now = 1_800_000_000_000L
    private val minute = 60_000L
    private val hour = 60 * minute

    /** A library as it stands after a first sync by hand: the only kind automatic sync may touch. */
    private fun connected(
        lastSync: LastSync? = LastSync(now - hour, uploaded = 1, downloaded = 0, conflicts = 0, deferred = 0, failures = 0),
        autoSync: Boolean = true,
        wifiOnly: Boolean = false,
        needsReauthorization: Boolean = false,
        guardRefusedAt: Long = 0L,
        lastAttemptAt: Long = 0L,
    ) = DriveConnection(
        account = "yuki@example.com",
        driveRootId = "drive-root",
        driveRootName = "XNotes",
        localRoot = root,
        lastSync = lastSync,
        autoSync = autoSync,
        wifiOnly = wifiOnly,
        needsReauthorization = needsReauthorization,
        guardRefusal = if (guardRefusedAt > 0L) "most of the library" else null,
        guardRefusedAt = guardRefusedAt,
        lastAttemptAt = lastAttemptAt,
    )

    private fun skip(
        connection: DriveConnection? = connected(),
        currentRoot: String? = root,
        trigger: SyncTrigger = SyncTrigger.AFTER_SAVE,
        network: SyncNetworkState = SyncNetworkState.UNMETERED,
        at: Long = now,
    ): AutoSkip? = AutoSyncPolicy.skipReason(connection, currentRoot, trigger, network, at)

    @Test fun aDirtyLaunchSessionProtectsItsNote() {
        val dirty = JSONObject().put("path", "content://docs/document/Notes%2Fa.xnote").put("dirty", true)
        assertEquals("content://docs/document/Notes%2Fa.xnote", AutoSyncPolicy.dirtyLaunchSessionUri(dirty))
        val clean = JSONObject().put("path", "content://docs/document/Notes%2Fa.xnote").put("dirty", false)
        assertNull(AutoSyncPolicy.dirtyLaunchSessionUri(clean))
        assertNull(AutoSyncPolicy.dirtyLaunchSessionUri(null))
        assertNull(AutoSyncPolicy.dirtyLaunchSessionUri(JSONObject()))
    }

    @Test fun aSettledLibrarySyncsOnEveryTrigger() {
        for (trigger in SyncTrigger.entries) assertNull(trigger.name, skip(trigger = trigger))
        // A counted connection is a network like any other until Wi-Fi only is asked for.
        assertNull(skip(network = SyncNetworkState.METERED))
    }

    @Test fun nothingStartsWithoutAConnectionOrWithItTurnedOff() {
        assertEquals(AutoSkip.NOT_CONNECTED, skip(connection = null))
        assertEquals(AutoSkip.TURNED_OFF, skip(connected(autoSync = false)))
        for (trigger in SyncTrigger.entries) {
            assertEquals(AutoSkip.TURNED_OFF, skip(connected(autoSync = false), trigger = trigger))
        }
    }

    @Test fun theFirstSyncOfALibraryIsAlwaysByHand() {
        // Connecting an account is not having seen what syncing this folder does, and choosing
        // another folder clears the last sync, so that library's first is by hand too.
        for (trigger in SyncTrigger.entries) {
            assertEquals(AutoSkip.FIRST_SYNC_BY_HAND, skip(connected(lastSync = null), trigger = trigger))
        }
    }

    @Test fun anotherFolderIsNotPouredIntoThisLibrary() {
        assertEquals(AutoSkip.OTHER_FOLDER, skip(currentRoot = "$root-other"))
        assertEquals(AutoSkip.OTHER_FOLDER, skip(currentRoot = null))
    }

    @Test fun aGrantThatNeedsAPersonStopsAutomaticSyncWhole() {
        // Not a retry with backoff and not once a period: no worker can show a consent screen,
        // and the settings are where it is raised.
        for (trigger in SyncTrigger.entries) {
            assertEquals(
                AutoSkip.NEEDS_REAUTHORIZATION,
                skip(connected(needsReauthorization = true), trigger = trigger),
            )
        }
    }

    @Test fun theGuardRefusalQuietsAnHourAndNoMore() {
        val refused = connected(guardRefusedAt = now - 59 * minute)
        for (trigger in SyncTrigger.entries) {
            assertEquals(AutoSkip.GUARD_COOLDOWN, skip(refused, trigger = trigger))
        }
        // An hour on, the folder may have been put right, and an automatic sync may find out —
        // refusing and saying so again where it has not. It still never overrules the guard:
        // there is no way to ask the runner's automatic path to.
        assertNull(skip(connected(guardRefusedAt = now - hour)))
        assertNull(skip(connected(guardRefusedAt = now - 30 * 24 * hour)))
    }

    @Test fun comingToTheFrontSyncsAtMostEveryQuarterHour() {
        val lately = connected(lastAttemptAt = now - 14 * minute)
        assertEquals(AutoSkip.TOO_SOON, skip(lately, trigger = SyncTrigger.FOREGROUND))
        assertNull(skip(connected(lastAttemptAt = now - 15 * minute), trigger = SyncTrigger.FOREGROUND))
        assertNull(skip(trigger = SyncTrigger.FOREGROUND)) // never attempted is not lately
        // The throttle is the foregrounding's alone: a save is news however lately a sync ran,
        // and the period keeps its own clock.
        assertNull(skip(lately, trigger = SyncTrigger.AFTER_SAVE))
        assertNull(skip(lately, trigger = SyncTrigger.PERIODIC))
    }

    @Test fun aClockPutBackDoesNotQuietenSyncUntilTheFuture() {
        // Stamps from ahead of now — the clock travelled, or was set right — count as no stamp,
        // in the throttle, the cooldown and the queueing alike.
        val future = connected(lastAttemptAt = now + 24 * hour, guardRefusedAt = now + 24 * hour)
        assertNull(skip(future, trigger = SyncTrigger.FOREGROUND))
        assertTrue(AutoSyncPolicy.enqueueAfterSaveDue(now + hour, now))
        assertEquals(AutoSyncPolicy.AFTER_SAVE_DELAY_MS, AutoSyncPolicy.afterSaveDelayLeft(now + hour, now))
    }

    @Test fun noNetworkIsQuietAndWifiOnlyWaitsForAnUncountedOne() {
        assertEquals(AutoSkip.NO_NETWORK, skip(network = SyncNetworkState.NONE))
        assertEquals(AutoSkip.NO_NETWORK, skip(connected(wifiOnly = true), network = SyncNetworkState.NONE))
        assertEquals(AutoSkip.METERED, skip(connected(wifiOnly = true), network = SyncNetworkState.METERED))
        assertNull(skip(connected(wifiOnly = true), network = SyncNetworkState.UNMETERED))
        // And the work is queued under the same answer, so the system does the waiting.
        assertEquals(SyncNetworkRequirement.UNMETERED, AutoSyncPolicy.networkRequirement(wifiOnly = true))
        assertEquals(SyncNetworkRequirement.CONNECTED, AutoSyncPolicy.networkRequirement(wifiOnly = false))
    }

    @Test fun safetyIsAnsweredBeforeConvenience() {
        // A library never synced, on no network, lately attempted: the reason that stands is
        // the one a person has to settle, not whichever happened to be checked first.
        assertEquals(
            AutoSkip.FIRST_SYNC_BY_HAND,
            skip(connected(lastSync = null, lastAttemptAt = now), trigger = SyncTrigger.FOREGROUND, network = SyncNetworkState.NONE),
        )
        assertEquals(
            AutoSkip.NEEDS_REAUTHORIZATION,
            skip(connected(needsReauthorization = true), network = SyncNetworkState.NONE),
        )
    }

    @Test fun savesThroughALectureQueueOneRunAQuarterMinuteAtMost() {
        assertTrue(AutoSyncPolicy.enqueueAfterSaveDue(0L, now))
        assertFalse(AutoSyncPolicy.enqueueAfterSaveDue(now, now + 1_200L)) // the next autosave
        assertFalse(AutoSyncPolicy.enqueueAfterSaveDue(now, now + 14_999L))
        assertTrue(AutoSyncPolicy.enqueueAfterSaveDue(now, now + 15_000L))
        // So the run lands between 75 and 90 seconds after the writing stops, however the
        // saves fell: the last replacement is never more than the coalescing behind the last save.
        assertTrue(AutoSyncPolicy.AFTER_SAVE_DELAY_MS - AutoSyncPolicy.AFTER_SAVE_COALESCE_MS >= 75_000L)
    }

    @Test fun aSaveOwedARunWaitsOutWhatIsLeftOfItsQuiet() {
        assertEquals(90_000L, AutoSyncPolicy.afterSaveDelayLeft(now, now))
        assertEquals(30_000L, AutoSyncPolicy.afterSaveDelayLeft(now - minute, now))
        assertEquals(0L, AutoSyncPolicy.afterSaveDelayLeft(now - hour, now)) // long settled: at once
        assertEquals(90_000L, AutoSyncPolicy.afterSaveDelayLeft(0L, now))
    }

    @Test fun onlyAPlainFailureIsRetriedAndOnlySoLong() {
        assertTrue(AutoSyncPolicy.shouldRetry(AutoRunKind.FAILED, attempt = 0))
        assertTrue(AutoSyncPolicy.shouldRetry(AutoRunKind.FAILED, attempt = 1))
        assertFalse(AutoSyncPolicy.shouldRetry(AutoRunKind.FAILED, attempt = 2))
        assertFalse(AutoSyncPolicy.shouldRetry(AutoRunKind.FAILED, attempt = 9))
        // A grant that needs a person, a guard that refused and a ledger that cannot be
        // believed answer exactly the same in ten minutes; a finished sync has said its piece.
        for (kind in AutoRunKind.entries.filter { it != AutoRunKind.FAILED }) {
            assertFalse(kind.name, AutoSyncPolicy.shouldRetry(kind, attempt = 0))
        }
    }

    @Test fun thePeriodIsHoursAndWithinWorkManagersRules() {
        assertTrue(AutoSyncPolicy.PERIODIC_HOURS * 60 >= 15) // WorkManager's floor, well cleared
        assertTrue(AutoSyncPolicy.PERIODIC_FLEX_HOURS in 1..AutoSyncPolicy.PERIODIC_HOURS)
        assertTrue(AutoSyncPolicy.RETRY_BACKOFF_MINUTES >= 1)
    }

    @Test fun onlyTabSessionsHoldFilesOffInAProcessWithNoEditor() {
        val tabs = JSONObject(
            """
            {"tabs":[
              {"id":1,"uri":"content://x/tree/primary%3ANotes/document/primary%3ANotes%2Flecture.xnote","name":"lecture.xnote","session":false},
              {"id":2,"uri":"content://x/tree/primary%3ANotes/document/primary%3ANotes%2Funsaved.xnote","name":"unsaved.xnote","session":true},
              {"id":3,"uri":"","name":"Untitled","session":true},
              {"id":4,"name":"broken"}
            ]}
            """.trimIndent(),
        )
        // The tab merely left open holds nothing its file does not, and holding it off would
        // quieten background sync for exactly the note a lecture leaves open. The session's
        // edits wake instead of the file, so that file alone waits. A session with no file yet
        // has nothing to hold.
        assertEquals(
            setOf("content://x/tree/primary%3ANotes/document/primary%3ANotes%2Funsaved.xnote"),
            AutoSyncPolicy.sessionProtectedUris(tabs),
        )
    }

    @Test fun noTabsFileHoldsNothingOff() {
        // A fresh install, a cleared store, a file of some other shape: background sync is
        // never blocked for good by bookkeeping that is not there.
        assertEquals(emptySet<String>(), AutoSyncPolicy.sessionProtectedUris(null))
        assertEquals(emptySet<String>(), AutoSyncPolicy.sessionProtectedUris(JSONObject()))
        assertEquals(emptySet<String>(), AutoSyncPolicy.sessionProtectedUris(JSONObject("""{"tabs":"gone"}""")))
        assertEquals(emptySet<String>(), AutoSyncPolicy.sessionProtectedUris(JSONObject("""{"tabs":[]}""")))
    }

    @Test fun theSettingsAndWhatAutomaticSyncLeftStandingComeBackAsWritten() {
        val store = DriveConnectionStore(File(folder.root, "sync"))
        val held = connected(wifiOnly = true, needsReauthorization = true, lastAttemptAt = now - minute).copy(
            guardRefusal = "12 of 14 files would be deleted",
            guardRefusedAt = now - 2 * minute,
            lastAutoError = "Drive could not be read whole",
            lastAutoErrorAt = now - 3 * minute,
        )
        store.save(held)
        assertEquals(held, store.load())
        // And cleared is cleared, not an empty string standing where a refusal was.
        val settled = held.copy(
            needsReauthorization = false, guardRefusal = null, guardRefusedAt = 0L,
            lastAutoError = null, lastAutoErrorAt = 0L,
        )
        store.save(settled)
        assertEquals(settled, store.load())
    }

    @Test fun aConnectionFromBeforeAutomaticSyncGetsTheDefaults() {
        // Exactly what slice 3 wrote, for the tablet already connected and synced by hand:
        // automatic on, any network, nothing standing against it, and a last sync that makes
        // the library eligible at once.
        val dir = File(folder.root, "sync").apply { mkdirs() }
        File(dir, "connection.json").writeText(
            JSONObject()
                .put("version", 1)
                .put("account", "yuki@example.com")
                .put("drive_root_id", "drive-root")
                .put("drive_root_name", "XNotes")
                .put("local_root", root)
                .put("multiple_roots", false)
                .put(
                    "last_sync",
                    JSONObject().put("at", now - hour).put("uploaded", 1).put("downloaded", 0)
                        .put("conflicts", 0).put("deferred", 0).put("failures", 0),
                )
                .toString(),
            Charsets.UTF_8,
        )
        val held = DriveConnectionStore(dir).load()!!
        assertTrue(held.autoSync)
        assertFalse(held.wifiOnly)
        assertFalse(held.needsReauthorization)
        assertNull(held.guardRefusal)
        assertNull(held.lastAutoError)
        assertEquals(0L, held.lastAttemptAt)
        assertNull(skip(held, trigger = SyncTrigger.FOREGROUND))
    }

    @Test fun aFreshConnectionDefaultsOnButSyncsNothingOnItsOwn() {
        val held = DriveConnection("yuki@example.com", "drive-root", "XNotes", root)
        assertTrue(held.autoSync)
        assertFalse(held.wifiOnly)
        assertEquals(AutoSkip.FIRST_SYNC_BY_HAND, skip(held))
    }

    @Test fun noTokenStandsInTheConnectionFile() {
        val dir = File(folder.root, "sync")
        DriveConnectionStore(dir).save(connected())
        val written = JSONObject(File(dir, "connection.json").readText(Charsets.UTF_8))
        assertFalse(written.keys().asSequence().any { it.contains("token", ignoreCase = true) })
    }
}
