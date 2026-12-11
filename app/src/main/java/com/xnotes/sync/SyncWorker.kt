package com.xnotes.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.xnotes.platform.PdfExports
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Automatic sync's clock and queue: the worker WorkManager wakes, and the few things the rest
 * of the app is allowed to say to it — a note was saved, the app came to the front, a setting
 * changed. Nothing here decides whether a sync may run ([AutoSyncPolicy]) or runs one
 * ([SyncRunner]); this is only when the question gets asked.
 *
 * The order of importance is the opposite of the usual one, on purpose. HyperOS sits on
 * background work in ways WorkManager cannot argue with, so a periodic worker is the trigger
 * least likely to happen when it says it will, and the two that happen while the app is alive
 * carry the feature: a save queues one unique piece of work a minute and a half out, replaced
 * as editing goes on so it is the quiet that syncs and not the writing, and coming to the
 * front syncs there and then, throttled, in this process rather than by asking the system for
 * a worker it may defer. The period is the net under a tablet left in a bag.
 *
 * Scheduled work waits for a network and for the battery not to be low. A foregrounding sync
 * checks the network itself and does not ask about the battery: somebody has just picked the
 * device up, the notes they wrote elsewhere are what they picked it up for, and a sync that
 * quietly declined over a battery they can see would only look broken.
 *
 * One honest limit: WorkManager gives a worker about ten minutes. A library syncs a file at a
 * time with the ledger put down as it goes, so a worker stopped at the limit leaves the rest
 * for the next trigger and loses nothing — except that a single file too large to travel in
 * ten minutes on the network at hand will never finish in a worker, and needs the app open,
 * where a foregrounding or hand-asked sync has no such clock on it.
 */

/** One automatic sync, woken by the system. Which trigger queued it travels in its input. */
class SyncWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {

    override suspend fun doWork(): Result {
        val trigger = SyncTrigger.entries.firstOrNull { it.name == inputData.getString(TRIGGER) }
            ?: SyncTrigger.PERIODIC
        val result = SyncRunner.automatic(applicationContext, trigger)
        // Only a plain failure is worth asking again, and only so many times: see
        // [AutoSyncPolicy.shouldRetry]. Everything else has been written down where the
        // settings will show it, and the next save, foregrounding or period asks afresh.
        return if (AutoSyncPolicy.shouldRetry(result.kind, runAttemptCount)) Result.retry() else Result.success()
    }

    companion object {
        const val TRIGGER = "trigger"
    }
}

object SyncScheduler {

    private const val AFTER_SAVE_WORK = "drive-sync-after-save"
    private const val PERIODIC_WORK = "drive-sync-periodic"

    /**
     * Bookkeeping off whichever thread saved a note. Queueing work reads the connection and
     * writes to WorkManager's store, and a save finishes on the main thread with a pen possibly
     * already moving again; a PDF export's commit calls in holding that file's lock. Neither
     * waits for this.
     */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var lastSaveAt = 0L

    @Volatile
    private var lastEnqueuedAt = 0L

    /** A save landed while a sync was running, so it could not queue its own and is owed one. */
    @Volatile
    private var saveWhileRunning = false

    @Volatile
    private var watchingPdfExports = false

    /**
     * A note, canvas or PDF was written. Called where a write is known to
     * have landed — the autosave and flush of each kind, an explicit save, a tab set aside
     * being written out, a PDF's pages drawn again after it closed — and nowhere else: a rename
     * or a trip to the trash in the explorer queues nothing of its own, and travels with the
     * next save, foregrounding or period, which is the price of the editor's contact with sync
     * staying a handful of lines.
     *
     * Cheap where sync is not wanted: with no connection, automatic sync off, a library never
     * synced by hand or a grant waiting for a person, this reads one small file off the main
     * thread and queues nothing.
     */
    fun noteSaved(context: Context) {
        val app = context.applicationContext
        val now = System.currentTimeMillis()
        lastSaveAt = now
        if (SyncRunner.isRunning) {
            // Replacing the unique work now could cancel the very worker that is travelling.
            // The save is remembered instead, and [syncFinished] queues what it is owed.
            saveWhileRunning = true
            return
        }
        if (!AutoSyncPolicy.enqueueAfterSaveDue(lastEnqueuedAt, now)) return
        lastEnqueuedAt = now
        scope.launch {
            val connection = eligible(app) ?: return@launch
            enqueueAfterSave(app, connection, AutoSyncPolicy.AFTER_SAVE_DELAY_MS, ExistingWorkPolicy.REPLACE)
        }
    }

    /**
     * The app came to the front, or finished restoring its tabs on the way there. The periodic
     * net is put back if it is missing — a connection made, a first sync done, an update, the
     * system having cleared the queue — and a throttled sync runs in this process, but only
     * where a live editor stands to say what is open. On a cold start the activity comes to the
     * front before its tabs are restored, and syncing then would ask a process with an editor
     * half built what is open and be told nothing; the call after the restore is the one that
     * counts, and the throttle makes the pair one sync at most.
     */
    fun appForegrounded(context: Context) {
        val app = context.applicationContext
        watchPdfExports(app)
        scope.launch {
            reconcile(app, ExistingPeriodicWorkPolicy.KEEP)
            if (SyncRunner.liveOpenKeys != null) SyncRunner.automatic(app, SyncTrigger.FOREGROUND)
        }
    }

    /**
     * A sync setting changed, an account was connected or disconnected, a folder was chosen.
     * The periodic work is updated rather than kept, so a Wi-Fi-only setting thrown now is the
     * constraint the next period waits under and not the one after; a queued after-save run is
     * left standing, since it is at most ninety seconds out and the runner checks the network
     * again before travelling. Turning automatic sync off, or disconnecting, cancels both —
     * a worker travelling at that moment included, which is what off means, and the ledger is
     * put down as files land so stopping between them loses nothing.
     */
    fun settingsChanged(context: Context) {
        val app = context.applicationContext
        scope.launch { reconcile(app, ExistingPeriodicWorkPolicy.UPDATE, cancelWhenIneligible = true) }
    }

    /**
     * A sync ended, however it ended. The periodic net is checked — a first sync by hand is
     * what makes a library eligible for one — and a save that landed while this sync was
     * travelling gets the run it could not queue, appended rather than replacing, since the
     * worker that just finished may still be the unique work of that name in the system's eyes
     * and replacing it would cancel the ending of the sync that is reporting itself.
     */
    fun syncFinished(context: Context) {
        val app = context.applicationContext
        val owed = saveWhileRunning
        saveWhileRunning = false
        scope.launch {
            reconcile(app, ExistingPeriodicWorkPolicy.KEEP)
            if (!owed) return@launch
            val connection = eligible(app) ?: return@launch
            lastEnqueuedAt = System.currentTimeMillis()
            enqueueAfterSave(
                app,
                connection,
                AutoSyncPolicy.afterSaveDelayLeft(lastSaveAt, System.currentTimeMillis()),
                ExistingWorkPolicy.APPEND_OR_REPLACE,
            )
        }
    }

    /**
     * A PDF note changes once more after it is closed, when its pages are drawn again, and that
     * write is nobody's autosave. The export already tells whoever listens that a whole new
     * file stands there, so sync listens rather than the export learning about Drive. The file's
     * lock is held while this is called, which is one more reason [noteSaved] does its work
     * elsewhere.
     */
    private fun watchPdfExports(app: Context) {
        if (watchingPdfExports) return
        watchingPdfExports = true
        PdfExports.listen { _, _, _, _ -> noteSaved(app) }
    }

    /**
     * The connection, where automatic sync is wanted for it at all. The rest of the question —
     * which folder the explorer points at, the network, the guard's cooldown — is asked again
     * when the work runs, because ninety seconds or six hours is time enough for all of it to
     * change; this only keeps work from being queued for a library that will certainly refuse
     * it.
     */
    private fun eligible(app: Context): DriveConnection? =
        DriveConnectionStore(File(app.filesDir, "sync")).load()
            ?.takeIf { it.autoSync && it.lastSync != null && !it.needsReauthorization }

    private fun reconcile(
        app: Context,
        policy: ExistingPeriodicWorkPolicy,
        cancelWhenIneligible: Boolean = false,
    ) {
        val work = WorkManager.getInstance(app)
        val connection = eligible(app)
        if (connection == null) {
            // Cancelled only where a person just said so — automatic sync turned off, an
            // account disconnected. The other callers may be a worker reporting its own
            // ending, a grant found to need a person above all, and cancelling the unique work
            // of that name would cancel the worker still standing in it. Work left queued for
            // a library that may not sync costs one small file read when it wakes, answers
            // itself no, and is already standing when the grant is granted again.
            if (cancelWhenIneligible) {
                work.cancelUniqueWork(PERIODIC_WORK)
                work.cancelUniqueWork(AFTER_SAVE_WORK)
            }
            return
        }
        work.enqueueUniquePeriodicWork(
            PERIODIC_WORK,
            policy,
            PeriodicWorkRequestBuilder<SyncWorker>(
                AutoSyncPolicy.PERIODIC_HOURS, TimeUnit.HOURS,
                AutoSyncPolicy.PERIODIC_FLEX_HOURS, TimeUnit.HOURS,
            )
                .setConstraints(constraints(connection))
                .setInputData(workDataOf(SyncWorker.TRIGGER to SyncTrigger.PERIODIC.name))
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, AutoSyncPolicy.RETRY_BACKOFF_MINUTES, TimeUnit.MINUTES)
                .build(),
        )
    }

    private fun enqueueAfterSave(app: Context, connection: DriveConnection, delayMs: Long, policy: ExistingWorkPolicy) {
        WorkManager.getInstance(app).enqueueUniqueWork(
            AFTER_SAVE_WORK,
            policy,
            OneTimeWorkRequestBuilder<SyncWorker>()
                .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
                .setConstraints(constraints(connection))
                .setInputData(workDataOf(SyncWorker.TRIGGER to SyncTrigger.AFTER_SAVE.name))
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, AutoSyncPolicy.RETRY_BACKOFF_MINUTES, TimeUnit.MINUTES)
                .build(),
        )
    }

    private fun constraints(connection: DriveConnection): Constraints =
        Constraints.Builder()
            .setRequiredNetworkType(
                when (AutoSyncPolicy.networkRequirement(connection.wifiOnly)) {
                    SyncNetworkRequirement.CONNECTED -> NetworkType.CONNECTED
                    SyncNetworkRequirement.UNMETERED -> NetworkType.UNMETERED
                },
            )
            .setRequiresBatteryNotLow(true)
            .build()
}
