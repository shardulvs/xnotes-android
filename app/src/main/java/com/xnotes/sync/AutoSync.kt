package com.xnotes.sync

import org.json.JSONObject

/**
 * When a sync may start on its own, decided without Android, Drive or a clock of its own, so
 * the awkward answers can be held by tests: a folder that was never synced by hand, a grant
 * Google wants granted again, the mass-deletion guard having just refused, a phone's metered
 * connection under a Wi-Fi-only setting. [SyncRunner] gathers the facts and obeys; there is no
 * second copy of these rules in the worker or the settings screen to drift from this one.
 *
 * The shape of it comes from the device this fork is actually used on. HyperOS is known to sit
 * on background work, so the triggers that matter are the ones that happen while the app is
 * alive — a save settling, the app coming back to the front — and the periodic worker is only
 * the net under those, catching another device's evening by morning. That is also why the
 * period is hours rather than WorkManager's fifteen-minute floor: every run scans the notes
 * folder and lists Drive whole, and a library that changes in lectures, not continuously,
 * gains nothing from being asked after four times an hour at the cost of the battery the
 * lecture is being written on.
 */

/** What asked for a sync nobody tapped. By hand is not one of these; it has rules of its own. */
enum class SyncTrigger {
    /** Editing stopped a little while ago. The main way this device's notes travel. */
    AFTER_SAVE,

    /** The app came to the front. The main way another device's notes arrive. */
    FOREGROUND,

    /** WorkManager's slow net, for a device left alone. */
    PERIODIC,
}

/** The network as it stands, in the only terms the Wi-Fi-only setting cares about. */
enum class SyncNetworkState { NONE, METERED, UNMETERED }

/** The network a piece of scheduled work may wait for; [SyncWorker]'s file says it in WorkManager's words. */
enum class SyncNetworkRequirement { CONNECTED, UNMETERED }

/** Why a sync did not start on its own. None of these is a failure, and none is shown as one. */
enum class AutoSkip {
    NOT_CONNECTED,
    TURNED_OFF,

    /** The explorer points at another folder than the one connected; that library is not poured anywhere. */
    OTHER_FOLDER,

    /** Nobody has synced this library yet, so nobody has seen what the first sync would do. */
    FIRST_SYNC_BY_HAND,

    /** Google wants the grant granted again, which only a person in front of the app can do. */
    NEEDS_REAUTHORIZATION,

    /** The mass-deletion guard refused lately; asking again every save would only refuse again. */
    GUARD_COOLDOWN,

    /** A sync was attempted lately, and coming to the front again is not news. */
    TOO_SOON,

    NO_NETWORK,

    /** Wi-Fi only was asked for, and this connection is counted. */
    METERED,

    NO_PLAY_SERVICES,

    /** A sync is already running, by hand or otherwise, and one library is never synced twice at once. */
    ALREADY_RUNNING,
}

/** How an automatic sync ended, in the terms a retry decision needs. */
enum class AutoRunKind { DONE, SKIPPED, NEEDS_REAUTHORIZATION, REFUSED, LEDGER_CORRUPT, FAILED }

object AutoSyncPolicy {

    /**
     * How long editing must have stopped before its notes travel. A note autosaves 1.2 seconds
     * after every pause in the pen, and Drive takes whole files only, so following the autosave
     * would send a large PDF note or a recording up again and again through one lecture. Ninety
     * seconds of quiet is a break in the writing rather than a breath in it, and still soon
     * enough that closing the tablet at the end of a lecture usually finds the sync already
     * queued with the system rather than only remembered here.
     */
    const val AFTER_SAVE_DELAY_MS = 90_000L

    /**
     * Saves closer together than this do not each replace the queued work. Replacing is a write
     * to WorkManager's own store, and a lecture autosaves every few seconds; one replacement a
     * quarter minute still lands the run between 75 and 90 seconds after the last save, which
     * is the same quiet for a fraction of the bookkeeping.
     */
    const val AFTER_SAVE_COALESCE_MS = 15_000L

    /**
     * Coming to the front syncs at most this often, counted from when the last sync of any kind
     * was attempted. Switching between xnotes and a browser through a lecture is not a reason
     * to scan the library each time; a quarter hour is short enough that picking the tablet up
     * after writing on another device still brings the notes with it.
     */
    const val FOREGROUND_THROTTLE_MS = 15L * 60 * 1000

    /** The periodic net: every six hours, in the last hour of each, whenever the system likes. */
    const val PERIODIC_HOURS = 6L
    const val PERIODIC_FLEX_HOURS = 1L

    /**
     * How long the mass-deletion guard's refusal quiets automatic sync. The refusal stands in
     * the settings with its numbers until a person settles it; meanwhile the folder may simply
     * be put right — a permission granted again, a Drive folder restored — so an hour later an
     * automatic sync is allowed to find that out, and to refuse and say so again if not.
     */
    const val GUARD_COOLDOWN_MS = 60L * 60 * 1000

    /** A failed worker's first wait, doubled by WorkManager each time it is asked again. */
    const val RETRY_BACKOFF_MINUTES = 10L

    /** Attempts one piece of work gets, the first included, before the next trigger takes over. */
    const val MAX_ATTEMPTS = 3

    /**
     * Why [trigger] may not sync now, or null where it may. [currentRoot] is the folder the
     * explorer points at, which a worker in a fresh process has to read from the settings file
     * rather than be told; [now] is the wall clock, and a stamp from the future — the clock was
     * put back, or travelled — counts as no stamp at all rather than quieting sync until the
     * future arrives.
     *
     * Two of these are the safety of the whole feature, and neither is a throttle. A library
     * that has never been synced is never synced automatically: the first sync sends a folder
     * up and brings another device's down, and that is a thing to watch happen once, with the
     * counts in front of you, not to discover. And a grant that needs granting again stops
     * automatic sync altogether until a person grants it, because no worker can show Google's
     * consent screen and asking Play services every six hours for a token it has already said
     * needs a person is only noise in a log nobody reads.
     */
    fun skipReason(
        connection: DriveConnection?,
        currentRoot: String?,
        trigger: SyncTrigger,
        network: SyncNetworkState,
        now: Long,
    ): AutoSkip? {
        val held = connection ?: return AutoSkip.NOT_CONNECTED
        if (!held.autoSync) return AutoSkip.TURNED_OFF
        if (currentRoot != held.localRoot) return AutoSkip.OTHER_FOLDER
        if (held.lastSync == null) return AutoSkip.FIRST_SYNC_BY_HAND
        if (held.needsReauthorization) return AutoSkip.NEEDS_REAUTHORIZATION
        if (within(held.guardRefusedAt, now, GUARD_COOLDOWN_MS)) return AutoSkip.GUARD_COOLDOWN
        if (trigger == SyncTrigger.FOREGROUND && within(held.lastAttemptAt, now, FOREGROUND_THROTTLE_MS)) {
            return AutoSkip.TOO_SOON
        }
        if (network == SyncNetworkState.NONE) return AutoSkip.NO_NETWORK
        if (held.wifiOnly && network == SyncNetworkState.METERED) return AutoSkip.METERED
        return null
    }

    /** Whether [stamp] is set and less than [span] behind [now]; unset and future stamps are not. */
    private fun within(stamp: Long, now: Long, span: Long): Boolean =
        stamp > 0L && now >= stamp && now - stamp < span

    /** Whether a save now should replace the queued after-save work, or leave the last replacement standing. */
    fun enqueueAfterSaveDue(lastEnqueuedAt: Long, now: Long): Boolean =
        !within(lastEnqueuedAt, now, AFTER_SAVE_COALESCE_MS)

    /**
     * How much of the after-save quiet is left, for a save that landed while a sync was already
     * running and so could not queue its own: the run that follows waits out what is left of the
     * ninety seconds rather than starting the count again or going at once.
     */
    fun afterSaveDelayLeft(lastSaveAt: Long, now: Long): Long =
        if (lastSaveAt <= 0L || now < lastSaveAt) AFTER_SAVE_DELAY_MS
        else (AFTER_SAVE_DELAY_MS - (now - lastSaveAt)).coerceIn(0L, AFTER_SAVE_DELAY_MS)

    /**
     * The network scheduled work waits for. Wi-Fi only is WorkManager's unmetered, which is the
     * honest version of the setting: a counted hotspot is metered however it arrives, and an
     * uncounted one is not charged for being a phone.
     */
    fun networkRequirement(wifiOnly: Boolean): SyncNetworkRequirement =
        if (wifiOnly) SyncNetworkRequirement.UNMETERED else SyncNetworkRequirement.CONNECTED

    /**
     * Whether a worker that ended as [kind] on attempt [attempt] (counted from nought, as
     * WorkManager counts) should be run again with backoff. Only a plain failure is retried —
     * a network that went, Drive answering 5xx past the client's own retries, Play services
     * not waking up. A grant that needs a person, a guard that refused and a ledger that
     * cannot be believed will answer exactly the same in ten minutes, and a sync that finished
     * with single files failed has already said the next sync will try those again; none of
     * them is made better by being asked sooner, and the next save, foregrounding or period
     * is soon enough for all of them.
     */
    fun shouldRetry(kind: AutoRunKind, attempt: Int): Boolean =
        kind == AutoRunKind.FAILED && attempt + 1 < MAX_ATTEMPTS

    /**
     * The files a tab session on disk holds edits for that the file itself does not, out of the
     * tabs file the editor writes on pause (`tabs.json`: a `tabs` list of id, uri, name and
     * whether a session stands). This is the whole of what can be open in a process no editor
     * ever started in, which is the process a periodic worker usually wakes in: no document is
     * in memory, no recording is going on, and a tab that was merely open last time holds
     * nothing its file does not — holding downloads off every tab ever left open would quieten
     * background sync for exactly the notes it is for. A session is different. It exists only
     * where edits had no autosave to carry them, it wakes instead of the file at the next
     * launch, and a download laid under it would be met by those edits coming back over it.
     * So those files, and only those, are held off until the app is opened and the live tabs
     * can be asked instead; nothing here can go stale in a way that blocks a file for good,
     * because the session either still holds edits or the editor has dropped it and rewritten
     * this file without it.
     */
    /**
     * The note a dirty launch session holds edits for, from its sidecar (`session.json` /
     * `canvas-session.json`: a `path` and a `dirty` flag), or null where the session is
     * clean or absent. The primary pane's counterpart to [sessionProtectedUris].
     */
    fun dirtyLaunchSessionUri(sidecar: JSONObject?): String? {
        if (sidecar == null || !sidecar.optBoolean("dirty", false)) return null
        return sidecar.optString("path").ifEmpty { null }
    }

    fun sessionProtectedUris(tabsFile: JSONObject?): Set<String> {
        val tabs = tabsFile?.optJSONArray("tabs") ?: return emptySet()
        val held = HashSet<String>()
        for (i in 0 until tabs.length()) {
            val tab = tabs.optJSONObject(i) ?: continue
            if (!tab.optBoolean("session", false)) continue
            tab.optString("uri").ifEmpty { null }?.let { held.add(it) }
        }
        return held
    }
}
