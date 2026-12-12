package com.xnotes.sync

import android.content.Context
import android.net.ConnectivityManager
import android.os.Build
import com.xnotes.R
import com.xnotes.platform.JsonStore
import com.xnotes.platform.PdfExports
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The one door every sync goes through, by hand or on its own, because the thing that must
 * never happen is two of them at once: two scans of one folder, two plans against one ledger,
 * and whichever wrote the ledger second forgetting what the first had landed. A process-wide
 * lock is the whole of that promise, and it is enough because this app is one process —
 * WorkManager runs its workers in it, the editor lives in it, and nothing here is declared
 * into another. Unique work names keep the queue tidy; they are not what keeps the library
 * safe, since a sync asked for by hand is not work in any queue.
 *
 * A sync by hand waits for the lock, because somebody asked and is watching. An automatic one
 * that finds the lock taken simply does not happen: the sync already running is scanning the
 * same library, a save that landed during it queues its own run for afterwards
 * ([SyncScheduler.syncFinished]), and queueing automatic syncs up behind each other would only
 * scan a folder that had just been scanned.
 *
 * Everything a finished sync has to say for itself is written down here, whichever kind it
 * was — the counts, a grant that needs granting again, the guard's refusal, an automatic
 * failure — onto the connection as it stands on disk at that moment rather than as it stood
 * when the sync started. A setting changed while a library was travelling is not put back by
 * the sync finishing, and an account disconnected meanwhile is not resurrected by it either:
 * where the connection on disk is no longer this one, nothing is written at all.
 *
 * The token is the caller's where a person may have to be asked for it and this file's where
 * nobody can be. Either way it lives in memory for one sync and is written nowhere.
 */

/** How an automatic sync ended: the kind a retry is decided by, and what stood behind it. */
data class AutoRunResult(
    val kind: AutoRunKind,
    val skip: AutoSkip? = null,
    val outcome: SyncOutcome? = null,
)

object SyncRunner {

    private val mutex = Mutex()
    private val runningNow = MutableStateFlow(false)

    /** Whether a sync is running, for a settings screen that should say so and not offer another. */
    val running: StateFlow<Boolean> = runningNow

    val isRunning: Boolean get() = mutex.isLocked

    /**
     * The live editor's open documents, asked on the main thread at the moment a sync starts —
     * every tab, the panes named again, a recording's tab among them, exactly as the settings
     * screen asks for a sync by hand. The activity puts this here once its tabs are restored
     * and takes it away when it is destroyed, so its absence is itself the honest answer to
     * what is open: in a process no editor started in, nothing is in memory and no recording
     * is going on, and only a tab session on disk can still hold edits a file does not
     * ([AutoSyncPolicy.sessionProtectedUris]). A registry written down on every tab change
     * would say less and go stale doing it — a process killed with tabs open would leave those
     * notes held off from downloads until somebody opened the app and closed them, which for
     * the notes a lecture leaves open is most of the point of background sync gone.
     */
    @Volatile
    var liveOpenKeys: (() -> Set<String>)? = null

    /**
     * A sync somebody asked for, with a token the settings screen already got — through
     * Google's consent screen where that was needed, which is why the token arrives rather
     * than being asked for here. [allowMassDeletion] can only ever be true on this path, and
     * only after the guard's refusal was shown with its numbers and answered twice.
     */
    suspend fun manual(
        context: Context,
        connection: DriveConnection,
        token: String,
        allowMassDeletion: Boolean,
        fullRescan: Boolean,
        protectedKeys: Set<String>,
        onProgress: (SyncProgress) -> Unit = {},
    ): SyncOutcome {
        val app = context.applicationContext
        var ran = false
        try {
            return locked {
                ran = true
                runLocked(app, connection, token, allowMassDeletion, fullRescan, protectedKeys, automatic = false, onProgress)
            }
        } finally {
            // Only the run that held the lock settles what queued behind it — and it
            // settles even when its caller was cancelled on the way out.
            if (ran) SyncScheduler.syncFinished(app)
        }
    }

    /**
     * A sync nobody asked for, if [AutoSyncPolicy] allows one now. The mass-deletion guard is
     * never overruled here and there is no parameter by which it could be; a grant Google wants
     * granted again is recorded quietly and left for the settings to raise, since no worker can
     * show a consent screen; and a failure is written down beside the last success rather than
     * logged where only a developer would meet it.
     */
    suspend fun automatic(context: Context, trigger: SyncTrigger): AutoRunResult {
        val app = context.applicationContext
        var ran = false
        try {
            val result = tryLocked {
                ran = true
                automaticLocked(app, trigger)
            } ?: return AutoRunResult(AutoRunKind.SKIPPED, skip = AutoSkip.ALREADY_RUNNING)
            return result
        } finally {
            if (ran) SyncScheduler.syncFinished(app)
        }
    }

    /**
     * [block] with no sync travelling, for the one other thing that writes the ledger: a
     * preview putting its hash cache down. It waits as a sync by hand waits, somebody being
     * in front of it, and an automatic sync that comes due meanwhile finds the lock taken and
     * leaves the library to the next trigger.
     */
    suspend fun <T> exclusively(block: suspend () -> T): T = locked(block)

    private suspend fun automaticLocked(app: Context, trigger: SyncTrigger): AutoRunResult {
        val store = storeOf(app)
        val connection = store.load()
        val skip = AutoSyncPolicy.skipReason(
            connection = connection,
            currentRoot = currentRoot(app),
            trigger = trigger,
            network = networkState(app),
            now = System.currentTimeMillis(),
        )
        if (skip != null || connection == null) {
            return AutoRunResult(AutoRunKind.SKIPPED, skip = skip ?: AutoSkip.NOT_CONNECTED)
        }
        val auth = DriveAuth(app)
        if (!auth.isAvailable()) return AutoRunResult(AutoRunKind.SKIPPED, skip = AutoSkip.NO_PLAY_SERVICES)
        return try {
            // Blocking, and off the main thread: Play services may have to wake up, and a
            // foregrounding sync is started from an activity that has a screen to draw.
            val token = when (val held = withContext(Dispatchers.IO) { auth.authorize(connection.account) }) {
                is DriveAuthorization.Token -> held.token
                is DriveAuthorization.NeedsConsent -> {
                    update(store, connection) { it.copy(needsReauthorization = true) }
                    return AutoRunResult(AutoRunKind.NEEDS_REAUTHORIZATION)
                }
                // Play services not answering is a failure like a network going, not a grant
                // that needs a person, so it is recorded and the worker may try again.
                is DriveAuthorization.Failed -> {
                    recordAutoError(store, connection, held.reason)
                    return AutoRunResult(AutoRunKind.FAILED)
                }
            }
            val outcome = runLocked(
                app, connection, token,
                allowMassDeletion = false,
                fullRescan = false,
                protectedKeys = protectedKeys(app),
                automatic = true,
                onProgress = {},
            )
            AutoRunResult(
                kind = when (outcome) {
                    is SyncOutcome.Done -> AutoRunKind.DONE
                    is SyncOutcome.Refused -> AutoRunKind.REFUSED
                    is SyncOutcome.LedgerCorrupt -> AutoRunKind.LEDGER_CORRUPT
                    is SyncOutcome.NeedsReauthorization -> AutoRunKind.NEEDS_REAUTHORIZATION
                    is SyncOutcome.Failed -> AutoRunKind.FAILED
                },
                outcome = outcome,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // The engine answers for its own failures in words; this is what stands around it —
            // a folder that would not open, tabs that would not be read — and it is recorded
            // the same way rather than taking the worker down with it.
            recordAutoError(store, connection, e.message ?: e.javaClass.simpleName)
            AutoRunResult(AutoRunKind.FAILED)
        }
    }

    /** One sync, the lock already held: the attempt put down, the engine run, the ending recorded. */
    private suspend fun runLocked(
        app: Context,
        connection: DriveConnection,
        token: String,
        allowMassDeletion: Boolean,
        fullRescan: Boolean,
        protectedKeys: Set<String>,
        automatic: Boolean,
        onProgress: (SyncProgress) -> Unit,
    ): SyncOutcome {
        val store = storeOf(app)
        val syncDir = syncDirOf(app)
        update(store, connection) { it.copy(lastAttemptAt = System.currentTimeMillis()) }
        val auth = DriveAuth(app)
        // The engine's work and the recording of it are not the caller's to cancel: the
        // settings screen going away mid-sync does not unhappen the sync, and a last-sync
        // stamp or a reauthorization flag lost to a cancelled coroutine would leave the
        // connection saying a first sync never happened, or automatic sync running against
        // a grant Google wants granted again. Cancellation still stops a sync that has
        // not started; one under way finishes and is written down.
        val outcome = withContext(NonCancellable + Dispatchers.IO) {
            val result = SyncEngine(
                local = SafLocalFiles(app.contentResolver, connection.localRoot),
                remote = DriveClient(token, reauthorize = { stale -> auth.reauthorize(connection.account, stale) }),
                ledger = SyncLedger(syncDir, SyncLedgerKey(connection.account, connection.localRoot, connection.driveRootId)),
                tempDir = File(app.cacheDir, "sync"),
            ).sync(
                SyncOptions(
                    driveRootId = connection.driveRootId,
                    fullRescan = fullRescan,
                    allowMassDeletion = allowMassDeletion,
                    protectedKeys = protectedKeys,
                    dateLabel = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()),
                    deviceLabel = Build.MODEL ?: "this device",
                    onProgress = onProgress,
                ),
            )
            // Written down in here, with the sync: a recording left outside this stretch
            // is one cancelled caller away from a finished sync nobody has a record of.
            val now = System.currentTimeMillis()
            update(store, connection) { held ->
                when (result) {
                is SyncOutcome.Done -> held.copy(
                    lastSync = LastSync(result.report),
                    needsReauthorization = false,
                    guardRefusal = null,
                    guardRefusedAt = 0L,
                    lastAutoError = null,
                    lastAutoErrorAt = 0L,
                )
                is SyncOutcome.Refused -> held.copy(guardRefusal = result.reason, guardRefusedAt = now)
                is SyncOutcome.NeedsReauthorization -> held.copy(needsReauthorization = true)
                // By hand, these are shown on the screen somebody is looking at and need no
                // second life in the settings; on its own, the settings are where they wait.
                is SyncOutcome.LedgerCorrupt ->
                    if (automatic) held.withAutoError(app.getString(R.string.pref_drive_sync_corrupt, result.reason), now) else held
                is SyncOutcome.Failed ->
                    if (automatic) held.withAutoError(result.reason, now) else held
                }
            }
            result
        }
        return outcome
    }

    private fun DriveConnection.withAutoError(reason: String, now: Long): DriveConnection =
        copy(lastAutoError = reason, lastAutoErrorAt = now)

    private fun recordAutoError(store: DriveConnectionStore, connection: DriveConnection, reason: String) {
        val now = System.currentTimeMillis()
        update(store, connection) { it.withAutoError(reason, now) }
    }

    /**
     * [change] applied to the connection as it stands on disk, where that is still [connection]'s
     * library. Read again rather than remembered, so a toggle thrown while a sync was running
     * survives the sync finishing; and where the account was disconnected or pointed at another
     * folder meanwhile, nothing is written, because a sync that was already travelling should
     * not be what connects it again.
     */
    private fun update(store: DriveConnectionStore, connection: DriveConnection, change: (DriveConnection) -> DriveConnection) {
        store.update { held ->
            if (held.account != connection.account || held.driveRootId != connection.driveRootId ||
                held.localRoot != connection.localRoot
            ) {
                held
            } else {
                change(held)
            }
        }
    }

    /**
     * What is open, by the identity the editor knows documents under. The live editor where one
     * stands, asked on the main thread because the tabs are its; a failure there is let through
     * as a failed sync rather than answered with nothing open, which would be a lie with
     * downloads behind it. With no editor in the process, the tab sessions on disk are the whole
     * of it. What neither can cover is the app being opened while a background sync is already
     * travelling: the engine hashes a local file again before laying anything over it, and the
     * editor's own changed-underneath fork stands behind a note opened in that window, so the
     * worst of it is a fork beside the note rather than an edit lost.
     */
    private suspend fun protectedKeys(app: Context): Set<String> {
        val live = liveOpenKeys
        if (live != null) return withContext(Dispatchers.Main) { live() }
        val held = HashSet<String>()
        val tabs = JsonStore(File(app.filesDir, "tabs.json")).read()
        AutoSyncPolicy.sessionProtectedUris(tabs).mapTo(held) { PdfExports.keyOf(it) }
        // The primary pane keeps no tab session: its unsaved edits wait in the launch
        // session under filesDir/session, and a background sync that cannot see them
        // would lay a download under edits that wake at the next launch and come back
        // over it. A dirty launch session protects its note exactly as a tab's does.
        val sessionDir = File(app.filesDir, "session")
        for (sidecar in listOf("session.json", "canvas-session.json")) {
            val uri = AutoSyncPolicy.dirtyLaunchSessionUri(JsonStore(File(sessionDir, sidecar)).read()) ?: continue
            held.add(PdfExports.keyOf(uri))
        }
        return held
    }

    /**
     * The folder the explorer points at, out of the settings file: a worker in a fresh process
     * has no editor to ask, and syncing the connected folder after the explorer was pointed
     * elsewhere would pour a library nobody is looking at into Drive on the strength of an old
     * connection. One field is read rather than the settings whole, which are the editor's to
     * make sense of.
     */
    private fun currentRoot(app: Context): String? =
        JsonStore.settings(app).read().optString("browse_root").ifEmpty { null }

    private fun networkState(app: Context): SyncNetworkState {
        val manager = app.getSystemService(ConnectivityManager::class.java) ?: return SyncNetworkState.NONE
        if (manager.activeNetwork == null) return SyncNetworkState.NONE
        return if (manager.isActiveNetworkMetered) SyncNetworkState.METERED else SyncNetworkState.UNMETERED
    }

    private fun storeOf(app: Context): DriveConnectionStore = DriveConnectionStore(syncDirOf(app))

    /**
     * Where the connection and the ledgers live: the no-backup files, not the backed-up
     * ones. This state is this device's — a restored copy on a new device would carry a
     * last-sync stamp it never earned, and automatic sync would take that stamp as leave
     * to run a first sync nobody asked for, against a folder that may start empty there.
     * State written before this move is carried across once, on this device, by copy.
     */
    fun syncDirOf(app: Context): File {
        val dir = File(app.noBackupFilesDir, "sync")
        val old = File(app.filesDir, "sync")
        if (dir.exists() || !old.isDirectory) return dir
        synchronized(migrationLock) {
            if (dir.exists() || !old.isDirectory) return dir
            // Carried across once, staged beside its home and renamed into place only
            // when the copy is whole — and the old copy retired only after that, or a
            // copy that failed halfway would leave the wreck in charge and the one
            // intact set of ledgers deleted. Until a clean carry lands, the old folder
            // keeps serving: backed up a while longer, which beats losing it.
            val staging = File(app.noBackupFilesDir, "sync-migrating")
            val carried = runCatching {
                staging.deleteRecursively()
                old.copyRecursively(staging, overwrite = false) && staging.renameTo(dir)
            }.getOrDefault(false)
            if (!carried) {
                runCatching { staging.deleteRecursively() }
                return old
            }
            runCatching { old.deleteRecursively() }
        }
        return dir
    }

    private val migrationLock = Any()

    private suspend fun <T> locked(block: suspend () -> T): T {
        mutex.lock()
        runningNow.value = true
        try {
            return block()
        } finally {
            runningNow.value = false
            mutex.unlock()
        }
    }

    private suspend fun <T> tryLocked(block: suspend () -> T): T? {
        if (!mutex.tryLock()) return null
        runningNow.value = true
        try {
            return block()
        } finally {
            runningNow.value = false
            mutex.unlock()
        }
    }
}
