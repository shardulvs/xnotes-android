package com.xnotes.platform.sync

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.xnotes.R
import com.xnotes.core.sync.ActivityLog
import com.xnotes.core.sync.LegacyBlock
import com.xnotes.core.sync.LogEntry
import com.xnotes.core.sync.LogKind
import com.xnotes.core.sync.Mark
import com.xnotes.core.sync.PassSummary
import com.xnotes.core.sync.LegacyPlan
import com.xnotes.core.sync.Question
import com.xnotes.core.sync.QueueIndex
import com.xnotes.core.sync.Queued
import com.xnotes.core.sync.LegacyReconciler
import com.xnotes.core.sync.RemoteItem
import com.xnotes.core.sync.LegacyStep
import com.xnotes.core.sync.LegacyInputs
import com.xnotes.core.sync.SyncMarks
import com.xnotes.core.sync.SyncPaths
import com.xnotes.core.sync.SyncRecord
import com.xnotes.core.sync.SyncTotals
import com.xnotes.core.sync.WaitReason
import com.xnotes.core.sync.Waiting
import com.xnotes.core.util.DocumentKind
import com.xnotes.platform.PdfExports
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Google Drive sync, for the whole process. The folder the explorer browses is mirrored under an
 * "xnotes" folder on Drive; what each side last agreed on is kept in [SyncStore], and every pass
 * plans from the records, the folder and Drive ([LegacyReconciler]) and carries the plan out.
 *
 * Passes run one at a time on their own thread. What the user asks for (a cloud-only note opened,
 * a question answered, a pause) runs on a second, so it never waits behind a long upload.
 *
 * Notes on screen or set aside in a tab are held, as their PDF exports are: what changed in them is
 * sent once they are let go (Home, closing the tab, leaving the app after a moment), or after
 * [SEND_OPEN_AFTER_MS] of editing; Drive's newer copy of one waits for the same moment. With checks
 * set to manual nothing is sent or fetched until the user asks.
 */
@SuppressLint("StaticFieldLeak")
object SyncEngine {

    private const val TAG = "xnotes.sync"
    private const val WORKER = "xnotes-sync"
    private const val QUOTA_EVERY_MS = 10L * 60 * 1000
    private const val SEND_OPEN_AFTER_MS = 15L * 60 * 1000
    private const val SETTLE_MS = 1_500L
    private const val SAVE_EVERY_MS = 2_000L

    /** How often a transfer's progress is told: each step redraws the queue, the rings and the badges. */
    private const val STEP_MS = 100L

    /** How often the notification follows it: Android drops updates that come faster than five a second. */
    private const val NOTIFY_MS = 400L

    /** How long the send after leaving waits for xnotes PDFs to finish exporting, and for one to start. */
    private const val EXPORT_WAIT_MS = 5L * 60 * 1000
    private const val EXPORT_IDLE_MS = 15_000L

    /** How long a sign-in's answer waits for xnotes to be back on screen before it is traded anyway. */
    private const val SIGN_IN_RETURN_MS = 5L * 60 * 1000
    private const val CHANNEL = "sync"
    private const val NOTIFICATION_ID = 43
    private const val APP_FOLDER = "xnotes"

    enum class Status { OFF, SIGNING_IN, IDLE, CHECKING, OFFLINE, PAUSED, NO_WIFI }

    /** What stops sync until the user acts: red on the Sync row and page. */
    enum class Trouble { SIGNED_OUT, FULL, NOT_GRANTED, OTHER_FOLDER, NO_FOLDER, NO_CLIENT, FAILED }

    /** What the user answers a question with. */
    enum class Answer { MINE, THEIRS, BOTH, KEEP, DELETE }

    /** A transfer running: [done] of [total] bytes, since [since] and last told at [at], both on the elapsed-time clock. */
    class Transfer(val path: String, val up: Boolean, val done: Long, val total: Long, val since: Long, val at: Long = since) {
        val fraction: Float get() = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else 0f
    }

    /** What the Sync page, the sidebar and the explorer show; replaced whole on every change. */
    data class State(
        val connected: Boolean = false,
        val email: String = "",
        val status: Status = Status.OFF,
        val trouble: Trouble? = null,
        val lastChecked: Long = 0L,
        val questions: List<SyncRecord> = emptyList(),
        val paused: List<String> = emptyList(),
        val localOnly: List<String> = emptyList(),
        val transfers: Map<String, Transfer> = emptyMap(),
        val block: LegacyBlock? = null,
        val blocked: Int = 0,
        /** A note just left with a question waiting on it: asked now. */
        val ask: String? = null,
        /** The folder Syncthing also syncs, which will fight with this. */
        val syncthing: Boolean = false,
        /** Bumped when marks or cloud-only notes change, for the explorer to look again. */
        val tick: Int = 0,
        /** When the next timed check runs, on the wall clock; 0 with none coming. */
        val nextCheck: Long = 0L,
        val lastPass: PassSummary? = null,
        /** Drive's storage in bytes; -1 unknown. */
        val driveUsed: Long = -1L,
        val driveLimit: Long = -1L,
        /** The transfers this pass has still to make, in order, the running one first. */
        val queue: List<Queued> = emptyList(),
        /** How many transfers this pass set out to make. */
        val queueTotal: Int = 0,
        /** Notes changed here that have not gone up, and why. */
        val waiting: List<Waiting> = emptyList(),
        /** Notes newer on Drive, as its last listing has them, that have not come down: none before Drive is read. */
        val behind: List<String> = emptyList(),
        /** Notes in step with Drive, and notes on Drive only. */
        val synced: List<String> = emptyList(),
        val driveOnly: List<String> = emptyList(),
        /** What sync did, newest first. */
        val log: List<LogEntry> = emptyList(),
        /** Bytes still to go up: the rest of what moves now, what this pass sends next, and what waits here. */
        val upLeft: Long = 0L,
        /** Bytes gone up since nothing was last on its way up. */
        val upSent: Long = 0L,
    ) {
        /** Whether something needs the user: the red dot. */
        val needsYou: Boolean get() = trouble != null || questions.isNotEmpty() || block != null

        /** Bytes gone up of all that is on its way, counting what moves now: with [upLeft], the whole upload bar. */
        val upDone: Long get() = upSent + transfers.values.sumOf { if (it.up) it.done else 0L }
    }

    private val flow = MutableStateFlow(State())
    val state: StateFlow<State> = flow

    private lateinit var app: Context
    private lateinit var store: SyncStore
    private var auth: GoogleAuth? = null
    @Volatile private var api = DriveApi(::token)

    /** A test's stand-in for Google is in use, reached over the cable rather than a network. */
    @Volatile private var standing = false
    @Volatile private var ready = false

    /** The app around sync; set by the editor once it is up. */
    @Volatile var host: SyncHost? = null

    /** Download new notes as they appear, rather than when they are opened: the per-device setting. */
    @Volatile var fetchAll = false
        private set

    /** Minutes between checks while xnotes is on screen; 0 checks only when asked, while what changes here still goes up. */
    @Volatile var interval = 3
        private set

    /** Nothing is checked or sent until this is turned off. */
    @Volatile var pausedAll = false
        private set

    /** Nothing goes over a metered network. */
    @Volatile var wifiOnly = false
        private set

    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, WORKER).apply { isDaemon = true; priority = Thread.MIN_PRIORITY + 1 } }
    private val demand = Executors.newSingleThreadExecutor { r -> Thread(r, "xnotes-sync-now").apply { isDaemon = true } }
    private val timer = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "xnotes-sync-timer").apply { isDaemon = true } }
    private val main = Handler(Looper.getMainLooper())

    private val jobs = AtomicInteger(0)
    private val queued = AtomicBoolean(false)
    @Volatile private var periodic: ScheduledFuture<*>? = null
    @Volatile private var later: ScheduledFuture<*>? = null
    @Volatile private var foreground = true
    @Volatile private var allowDeletes = false
    @Volatile private var pending: GoogleAuth.Pending? = null

    // --- what is held ---

    /** Documents on screen or set aside in a tab, by key, with when they were taken up. */
    private val held = ConcurrentHashMap<String, Long>()

    /** Documents let go with a delay, by key: when they may be touched, on the elapsed-time clock. */
    private val notBefore = ConcurrentHashMap<String, Long>()

    /** When each document was last sent, by key. */
    private val lastSent = ConcurrentHashMap<String, Long>()

    /** Paths a request of the user's is working on, by key: passes leave them be. */
    private val busyPaths: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** Paths a pass changed here since its scan, by key: their scan is out of date until the next. */
    private val touched: MutableSet<String> = ConcurrentHashMap.newKeySet()

    // --- what was done ---

    private val log = ActivityLog()
    @Volatile private var logDirty = false

    /** What the pass running has done so far. */
    @Volatile private var summary: PassSummary? = null
    @Volatile private var quotaRead = 0L

    /** For each folder, the most pressing state inside it; and the folders kept on this device only. Both by key. */
    @Volatile private var rolled: Map<String, Mark> = emptyMap()
    @Volatile private var localOnlyFolders: Set<String> = emptySet()

    /** The queue as the explorer looks it up, built once for each queue. */
    @Volatile private var queueIndex = QueueIndex(emptyList())
    @Volatile private var behindIndex: Pair<List<String>, Set<String>> = emptyList<String>() to emptySet()

    // --- what was last seen ---

    private class Remote(val items: List<RemoteItem>, val drive: Map<String, DriveApi.Item>) {
        val byPath: Map<String, RemoteItem> = HashMap<String, RemoteItem>().also { m ->
            for (d in items.sortedWith(compareBy({ it.created }, { it.id }))) m.putIfAbsent(SyncPaths.key(d.path), d)
        }
        val byId: Map<String, RemoteItem> = items.associateBy { it.id }

        /** The notes in each folder, by the folder's key: what the explorer lists as only on Drive. */
        val notesIn: Map<String, List<RemoteItem>> = byPath.values
            .filter { !it.folder && SyncPaths.kind(it.path, false) == SyncPaths.Kind.DOCUMENT }
            .groupBy { SyncPaths.key(SyncPaths.parent(it.path)) }
    }

    @Volatile private var remote: Remote? = null
    @Volatile private var scanned: Map<String, com.xnotes.core.sync.LocalItem> = emptyMap()
    @Volatile private var trees: LocalTree? = null

    @Volatile private var service: SyncService? = null
    @Volatile private var starting = false
    @Volatile private var notifiedAt = 0L
    private val notifyLater = AtomicBoolean(false)

    @Volatile private var access: GoogleAuth.Tokens? = null
    private val tokenLock = Any()

    fun init(context: Context) {
        if (ready) return
        synchronized(this) {
            if (ready) return
            app = context.applicationContext
            store = SyncStore(File(app.noBackupFilesDir, "sync"))
            store.load()
            val stand = standIn()
            standing = stand != null
            if (stand != null) {
                auth = GoogleAuth(stand.optString("clientId", "test"), "", stand.getString("auth"), stand.getString("token"), stand.optString("revoke", stand.getString("token")))
                api = DriveApi(::token, stand.getString("api"), stand.getString("upload"))
            } else if (DriveConfig.configured) {
                auth = GoogleAuth(DriveConfig.CLIENT_ID, DriveConfig.CLIENT_SECRET)
            }
            ready = true
        }
        // An xnotes PDF is skipped while its pages are being drawn: it goes once the export is in.
        PdfExports.listen { uri, _, _, _ -> exported(uri) }
        log.restore(store.loadLog())
        val a = store.account
        flow.value = State(
            connected = a != null, email = a?.email.orEmpty(), status = if (a != null) Status.IDLE else Status.OFF,
            lastChecked = store.lastChecked, lastPass = store.lastPass, driveUsed = store.driveUsed, driveLimit = store.driveLimit, log = log.all(),
        ).let(::withRecords)
    }

    /** The device's own settings: what downloads by itself, how often to check, whether to stop, and Wi-Fi only. */
    fun configure(fetchAll: Boolean, interval: Int, paused: Boolean, wifiOnly: Boolean) {
        this.fetchAll = fetchAll
        val changed = interval != this.interval || paused != pausedAll || wifiOnly != this.wifiOnly
        this.interval = interval
        pausedAll = paused
        this.wifiOnly = wifiOnly
        if (!changed || !ready || !connected) return
        schedule()
        if (foreground) check()
    }

    val connected: Boolean get() = ready && store.account != null

    /** Whether this build can sign in at all: it carries a Drive client, or a test points it at a stand-in. */
    val configured: Boolean get() = ready && auth != null

    /**
     * A stand-in for Google that a debuggable build may be pointed at for testing, through a file
     * only `run-as` can write: the endpoints of a local fake of Drive and of its sign-in.
     */
    private fun standIn(): org.json.JSONObject? {
        if (app.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE == 0) return null
        val f = File(app.filesDir, "sync-endpoints.json")
        if (!f.exists()) return null
        return runCatching { org.json.JSONObject(f.readText()) }.getOrNull()
    }

    /** The local folder sync works in, for the host's root. */
    private fun tree(): LocalTree? {
        val root = host?.root ?: return null
        trees?.takeIf { it.root == root }?.let { return it }
        return runCatching { LocalTree(app, root) }.getOrNull()?.also { trees = it }
    }

    // --- signing in and out ---

    /** Starts sign-in: [open] shows Google's page in the browser. Sync starts once the browser comes back. */
    fun connect(open: (String) -> Unit) {
        if (!ready) return
        val auth = auth ?: run { edit { it.copy(trouble = Trouble.NO_CLIENT) }; return }
        pending?.cancel()
        submit(demand) {
            val p = runCatching { auth.begin() }.getOrElse {
                edit { it.copy(trouble = Trouble.FAILED) }
                return@submit
            }
            pending = p
            edit { it.copy(status = Status.SIGNING_IN, trouble = null) }
            main.post { open(p.url) }
            try {
                val code = auth.awaitCode(p, ::signInPage) { bringBack() }
                // Google's answer comes while the browser is in front, and Android cuts an app in the background
                // off the network: the code is traded once xnotes is back on screen, and again if that fell short.
                waitForeground(SIGN_IN_RETURN_MS)
                val tokens = retrying { auth.exchange(p, code) }
                val refresh = tokens.refresh ?: throw IOException("no refresh token")
                access = tokens
                val about = runCatching { api.about() }.getOrNull()
                store.setAccount(SyncStore.Account(refresh, about?.email.orEmpty(), about?.name.orEmpty()))
                if (about != null) {
                    store.driveUsed = about.usage
                    store.driveLimit = about.limit
                    quotaRead = SystemClock.elapsedRealtime()
                }
                edit { it.copy(connected = true, email = about?.email.orEmpty(), status = Status.IDLE, trouble = null, driveUsed = store.driveUsed, driveLimit = store.driveLimit) }
                schedule()
                check(full = true)
            } catch (e: GoogleAuth.Refused) {
                edit { it.copy(status = if (connected) Status.IDLE else Status.OFF, trouble = if (e.notGranted) Trouble.NOT_GRANTED else it.trouble) }
            } catch (e: Exception) {
                Log.w(TAG, "sign-in failed: $e", e)
                edit { it.copy(status = if (connected) Status.IDLE else Status.OFF, trouble = Trouble.FAILED) }
            } finally {
                pending = null
            }
        }
    }

    /** Waits until xnotes is on screen, for at most [ms]. */
    private fun waitForeground(ms: Long) {
        val until = SystemClock.elapsedRealtime() + ms
        while (!foreground && SystemClock.elapsedRealtime() < until) nap(200L)
    }

    /** [call], tried again a few times while the network is not there yet; an answer from Google is not retried. */
    private fun <T> retrying(call: () -> T): T {
        var tries = 0
        while (true) {
            try {
                return call()
            } catch (e: IOException) {
                if (e is GoogleException || e is GoogleAuth.Refused || ++tries >= 5) throw e
                Log.w(TAG, "not through yet ($e), trying again")
                nap(1_000L * tries)
            }
        }
    }

    /** Gives up on a sign-in still waiting for the browser. */
    fun cancelSignIn() {
        pending?.cancel()
    }

    /** Signs out of Drive. Notes already here stay as they are; Drive is left alone. */
    fun disconnect() {
        if (!ready) return
        pending?.cancel()
        submit(demand) {
            store.account?.refresh?.let { r -> auth?.revoke(r) }
            access = null
            store.clearAll()
            File(app.noBackupFilesDir, "sync/covers").deleteRecursively()
            File(app.cacheDir, "sync-compare").deleteRecursively()
            remote = null
            scanned = emptyMap()
            lastSent.clear()
            log.clear()
            logDirty = false
            rolled = emptyMap()
            localOnlyFolders = emptySet()
            quotaRead = 0L
            periodic?.cancel(false)
            periodic = null
            flow.value = State()
            host?.changed()
        }
    }

    private fun token(): String {
        access?.takeIf { it.expiresAt > System.currentTimeMillis() }?.let { return it.access }
        synchronized(tokenLock) {
            access?.takeIf { it.expiresAt > System.currentTimeMillis() }?.let { return it.access }
            val refresh = store.account?.refresh ?: throw GoogleException(401, "invalid_grant", "signed out")
            val fresh = (auth ?: throw GoogleException(401, "invalid_grant", "no client")).refresh(refresh)
            access = fresh
            return fresh.access
        }
    }

    /** Brings xnotes back over the browser once Google has answered. */
    private fun bringBack() {
        main.post {
            runCatching {
                app.startActivity(
                    Intent().setComponent(ComponentName(app, "com.xnotes.EditorActivity"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                )
            }
        }
    }

    private fun signInPage(ok: Boolean): String {
        val title = app.getString(if (ok) R.string.sync_signin_done_title else R.string.sync_signin_failed_title)
        val body = app.getString(if (ok) R.string.sync_signin_done_body else R.string.sync_signin_failed_body)
        val back = app.getString(R.string.sync_signin_back)
        val link = "intent://signed-in#Intent;scheme=xnotes-sync;package=${app.packageName};end"
        fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        return "<!doctype html><html><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">" +
            "<title>xnotes</title><style>body{font-family:sans-serif;margin:0;min-height:100vh;display:flex;align-items:center;" +
            "justify-content:center;text-align:center;background:#16181d;color:#e8e8ea}a{display:inline-block;margin-top:24px;" +
            "padding:12px 24px;border-radius:24px;background:#e8e8ea;color:#16181d;text-decoration:none;font-weight:600}</style></head>" +
            "<body><div><h2>${esc(title)}</h2><p>${esc(body)}</p><a href=\"$link\">${esc(back)}</a></div></body></html>"
    }

    // --- the app's comings and goings ---

    /** xnotes is on screen: a check now and timed ones after it, or with checks set to manual a look at the folder alone. */
    fun appReturned() {
        foreground = true
        if (!connected) return
        schedule()
        if (interval > 0 || pausedAll) check() else submit(worker) { pass(full = false, lookOnly = true) }
    }

    /**
     * xnotes left the screen: checks stop, and what was let go with it is sent once its moment has
     * passed; with checks set to manual nothing is, and only a pass the user asked for is seen
     * through. Called from the activity's onStop, the last point Android lets the service start.
     */
    fun appLeft() {
        foreground = false
        periodic?.cancel(false)
        periodic = null
        if (!connected) return
        edit { it.copy(nextCheck = 0L) }
        if (pausedAll) return
        if (interval <= 0) {
            later?.cancel(false)
            if (jobs.get() > 0) startService()
            return
        }
        val now = SystemClock.elapsedRealtime()
        // A look already due just after a note was let go becomes part of the send below.
        val due = later?.let { !it.isDone } == true
        later?.cancel(false)
        val waits = notBefore.values.any { it > now }
        val exporting = PdfExports.anyWaiting()
        if (!waits && !due && !exporting && jobs.get() == 0) return
        startService()
        submit(worker) {
            while (notBefore.values.any { it > SystemClock.elapsedRealtime() }) nap(250L)
            awaitExports()
            pass(full = false, sendOnly = true)
        }
    }

    /** Waits while xnotes PDFs are exporting, so their new pages go up with this send; gives up if none starts. */
    private fun awaitExports() {
        val until = SystemClock.elapsedRealtime() + EXPORT_WAIT_MS
        var idleSince = SystemClock.elapsedRealtime()
        while (PdfExports.anyWaiting() && SystemClock.elapsedRealtime() < until) {
            if (PdfExports.progress.value.isNotEmpty()) idleSince = SystemClock.elapsedRealtime()
            else if (SystemClock.elapsedRealtime() - idleSince > EXPORT_IDLE_MS) return
            nap(500L)
        }
    }

    /** An export put new pages in the PDF at [uri]: one in the synced folder is looked at again. */
    private fun exported(uri: String) {
        if (!connected || !foreground) return
        if (tree()?.pathOf(uri) == null) return
        checkSoon(SETTLE_MS)
    }

    // --- holding what is on screen ---

    /** The document at [uri] is on screen or set aside in a tab: nothing is done to it until it is let go. */
    fun hold(uri: String) {
        val key = PdfExports.keyOf(uri)
        held.putIfAbsent(key, SystemClock.elapsedRealtime())
        notBefore.remove(key)
    }

    /** The document at [uri] is let go: what changed in it may be sent once [afterMs] have passed. */
    fun release(uri: String, afterMs: Long = 0L) {
        val key = PdfExports.keyOf(uri)
        held.remove(key)
        if (afterMs > 0L) notBefore[key] = SystemClock.elapsedRealtime() + afterMs else notBefore.remove(key)
        if (!connected) return
        // A question waiting on a note is asked as it is left, never while it is on screen.
        if (afterMs == 0L) {
            val path = tree()?.pathOf(uri)
            if (path != null && store[path]?.question != null) edit { it.copy(ask = path) }
        }
        if (foreground) checkSoon(afterMs + SETTLE_MS)
    }

    /** The document at [uri], let go with a delay, is held again unless that delay has run out. True when it is. */
    fun holdAgain(uri: String): Boolean {
        val key = PdfExports.keyOf(uri)
        val at = notBefore[key] ?: return false
        if (at <= SystemClock.elapsedRealtime()) return false
        hold(uri)
        return true
    }

    /** A save of [uri] finished: one let go is looked at again. */
    fun saved(uri: String) {
        if (!connected || !foreground) return
        val key = PdfExports.keyOf(uri)
        if (!held.containsKey(key)) checkSoon(SETTLE_MS)
    }

    private fun isHeld(uri: String): Boolean {
        val key = PdfExports.keyOf(uri)
        if (held.containsKey(key)) return true
        val at = notBefore[key] ?: return false
        return at > SystemClock.elapsedRealtime()
    }

    // --- checks ---

    /**
     * Looks for changes on both sides now; [full] reads all of Drive again. With checks set to manual,
     * nothing moves until the user asks ([asked] or [full]): other checks only look at the folder.
     */
    fun check(full: Boolean = false, asked: Boolean = false) {
        if (!connected) return
        val plain = !full && !asked
        if (plain && !queued.compareAndSet(false, true)) return
        submit(worker) {
            if (plain) queued.set(false)
            if (plain && interval <= 0) pass(full = false, lookOnly = true) else pass(full)
        }
    }

    /** Sets the next timed check, or none: off screen, paused, or with checks set to manual. */
    private fun schedule() {
        periodic?.cancel(false)
        periodic = null
        val every = interval
        if (!connected || !foreground || pausedAll || every <= 0) {
            if (state.value.nextCheck != 0L) edit { it.copy(nextCheck = 0L) }
            return
        }
        val ms = every * 60_000L
        periodic = timer.schedule({ if (foreground) check() }, ms, TimeUnit.MILLISECONDS)
        edit { it.copy(nextCheck = System.currentTimeMillis() + ms) }
    }

    private fun checkSoon(delayMs: Long) {
        later?.cancel(false)
        later = timer.schedule({ check() }, delayMs, TimeUnit.MILLISECONDS)
    }

    private fun online(): Boolean {
        if (standing) return true
        val cm = app.getSystemService(ConnectivityManager::class.java) ?: return true
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    /** Whether the network is one Wi-Fi only keeps off: metered, as mobile data is. */
    private fun metered(): Boolean {
        if (standing) return false
        val cm = app.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    /** Thrown between steps when Pause all or Wi-Fi only stops a pass. */
    private class Stopped : IOException("sync stopped")

    private fun stopped(): Boolean = pausedAll || wifiOnly && metered()

    /**
     * One pass: Drive and the folder read, a plan made and carried out. [sendOnly] keeps to what goes
     * up, as after the app is left; [lookOnly] reads the folder alone, for the marks.
     */
    private fun pass(full: Boolean, sendOnly: Boolean = false, lookOnly: Boolean = false) {
        try {
            passOnce(full, sendOnly, lookOnly)
        } finally {
            summary = null
            schedule()
        }
    }

    private fun passOnce(full: Boolean, sendOnly: Boolean, lookOnly: Boolean) {
        val host = host ?: return
        if (store.account == null) return
        val root = host.root
        if (root == null) {
            edit { it.copy(trouble = Trouble.NO_FOLDER, status = Status.IDLE) }
            return
        }
        if (store.root == null) {
            store.root = root
            store.clearRecords()
            store.save()
        }
        if (store.root != root) {
            edit { it.copy(trouble = Trouble.OTHER_FOLDER, status = Status.IDLE) }
            return
        }
        val tree = tree() ?: return
        val still = when {
            pausedAll -> Status.PAUSED
            lookOnly -> Status.IDLE
            !online() -> Status.OFFLINE
            wifiOnly && metered() -> Status.NO_WIFI
            else -> null
        }
        if (still != null) {
            look(tree, still)
            return
        }
        val started = SystemClock.elapsedRealtime()
        summary = PassSummary(System.currentTimeMillis(), 0L)
        touched.clear()
        edit { it.copy(status = Status.CHECKING) }
        try {
            ensureAppFolder(full)
            if (full || remote == null || store.pageToken == null || changedOnDrive()) listRemote()
            readQuota(full)
            reviveTombstones(tree)
            var rounds = 0
            var scan: LocalTree.Scan
            var plan: LegacyPlan
            while (true) {
                scan = tree.scan()
                scanned = scan.byKey
                touched.clear()
                plan = LegacyReconciler.plan(inputs(tree, scan), moves = rounds < 3)
                if (!plan.movesOnly) break
                // A send carries out the moves made here; Drive's wait for a check that brings changes down.
                val moving = if (sendOnly) plan.steps.filter(::sends) else plan.steps
                if (moving.isEmpty()) {
                    plan = LegacyReconciler.plan(inputs(tree, scan), moves = false)
                    break
                }
                run(moving, tree, scan)
                rounds++
                listRemote()
            }
            allowDeletes = false
            val steps = if (sendOnly) plan.steps.filter(::sends) else plan.steps
            run(steps, tree, scan)
            if (steps.isNotEmpty() || rounds > 0) host.changed()
            if (!sendOnly) store.settled = true
            store.lastChecked = System.currentTimeMillis()
            store.lastPass = summary?.copy(tookMs = SystemClock.elapsedRealtime() - started)
            store.save()
            saveLog()
            val waiting = waitingHere(tree, scan)
            val syncthing = tree.hasTopFolder(".stfolder")
            edit {
                withRecords(
                    it.copy(
                        status = Status.IDLE, trouble = null, lastChecked = store.lastChecked, lastPass = store.lastPass, waiting = waiting,
                        block = plan.block, blocked = plan.blocked, syncthing = syncthing, tick = it.tick + 1,
                    ),
                )
            }
        } catch (e: Stopped) {
            store.save()
            saveLog()
            look(tree, if (pausedAll) Status.PAUSED else Status.NO_WIFI)
        } catch (e: GoogleException) {
            Log.w(TAG, "pass stopped: $e", e)
            store.save()
            saveLog()
            edit {
                withRecords(
                    when {
                        e.signedOut -> it.copy(status = Status.IDLE, trouble = Trouble.SIGNED_OUT)
                        e.full -> it.copy(status = Status.IDLE, trouble = Trouble.FULL)
                        e.passing -> it.copy(status = Status.OFFLINE)
                        else -> it.copy(status = Status.IDLE, trouble = Trouble.FAILED)
                    },
                ).copy(tick = it.tick + 1)
            }
        } catch (e: IOException) {
            Log.w(TAG, "pass cut short: $e", e)
            store.save()
            saveLog()
            edit { withRecords(it.copy(status = Status.OFFLINE, tick = it.tick + 1)) }
        } catch (e: Exception) {
            Log.e(TAG, "pass failed: $e", e)
            store.save()
            saveLog()
            edit { withRecords(it.copy(status = Status.IDLE, trouble = Trouble.FAILED, tick = it.tick + 1)) }
        }
    }

    /** The folder read without Drive, for the marks and what waits: while sync may not run, or at a manual launch. */
    private fun look(tree: LocalTree, status: Status) {
        val scan = runCatching { tree.scan() }.getOrNull()
        val waiting = if (scan == null) {
            state.value.waiting
        } else {
            scanned = scan.byKey
            touched.clear()
            waitingHere(tree, scan)
        }
        edit { withRecords(it.copy(status = status, waiting = waiting, tick = it.tick + 1)) }
    }

    /** Notes changed here and not sent, and why, from [scan] and the records as they stand. */
    private fun waitingHere(tree: LocalTree, scan: LocalTree.Scan): List<Waiting> {
        val localOnly = store.all().filter { it.localOnly }.map { it.path }
        val out = ArrayList<Waiting>()
        for (l in scan.items) {
            if (l.folder || SyncPaths.kind(l.path, false) != SyncPaths.Kind.DOCUMENT) continue
            if (SyncPaths.key(l.path) in touched) continue
            val r = store[l.path]
            if (r != null && (r.localOnly || r.question != null)) continue
            if (localOnly.any { SyncPaths.within(l.path, it) }) continue
            val changed = r == null || r.deleted || r.id.isEmpty() || r.size != l.size || r.modified != l.modified
            if (changed) out += Waiting(l.path, l.size, reasonOf(tree, l.path))
        }
        return out.sortedBy { it.path.lowercase() }
    }

    /** Why the note at [path], changed here, did not go up. */
    private fun reasonOf(tree: LocalTree, path: String): WaitReason {
        if (SyncPaths.key(path) in busyPaths) return WaitReason.QUEUED
        if (pausedAt(path)) return WaitReason.PAUSED
        val uri = tree.uriOf(path) ?: return WaitReason.NEXT_CHECK
        if (isHeld(uri) || host?.busy(uri) == true) return WaitReason.OPEN
        if (SavingFiles.isSaving(uri)) return WaitReason.SAVING
        if (DocumentKind.ofName(SyncPaths.name(path)) == DocumentKind.PDF && PdfExports.isWaiting(uri)) return WaitReason.EXPORTING
        return WaitReason.NEXT_CHECK
    }

    /** Whether the note or folder at [path] is paused on Drive, itself or by a folder above it. */
    private fun pausedAt(path: String): Boolean {
        val rem = remote ?: return false
        return rem.byPath[SyncPaths.key(path)]?.paused == true || SyncPaths.ancestors(path).any { rem.byPath[SyncPaths.key(it)]?.paused == true }
    }

    private fun localOnlyAbove(path: String): Boolean {
        val folders = localOnlyFolders
        return folders.isNotEmpty() && SyncPaths.ancestors(path).any { SyncPaths.key(it) in folders }
    }

    /** Drive's storage, read now and then. */
    private fun readQuota(full: Boolean) {
        val now = SystemClock.elapsedRealtime()
        if (!full && quotaRead != 0L && now - quotaRead < QUOTA_EVERY_MS) return
        val about = runCatching { api.about() }.getOrNull() ?: return
        quotaRead = now
        store.driveUsed = about.usage
        store.driveLimit = about.limit
        edit { it.copy(driveUsed = about.usage, driveLimit = about.limit) }
    }

    /** Steps that only send: what a pass after the app is left may take. */
    private fun sends(s: LegacyStep): Boolean = s is LegacyStep.Upload || s is LegacyStep.MakeFolderThere || s is LegacyStep.MoveThere || s is LegacyStep.TrashThere ||
        s is LegacyStep.Settle || s is LegacyStep.Link || s is LegacyStep.Forget || s is LegacyStep.Ask

    private fun inputs(tree: LocalTree, scan: LocalTree.Scan): LegacyInputs = LegacyInputs(
        records = store.all(),
        local = scan.items,
        remote = remote?.items.orEmpty(),
        localMd5 = { tree.md5(it) },
        held = { heldPath(tree, it) },
        uploadDue = { path ->
            val key = tree.uriOf(path)?.let(PdfExports::keyOf)
            val since = key?.let { k -> maxOf(held[k] ?: 0L, lastSent[k] ?: 0L) } ?: 0L
            SystemClock.elapsedRealtime() - since >= SEND_OPEN_AFTER_MS
        },
        unread = { path -> scan.unread.any { SyncPaths.within(path, it) } },
        settled = store.settled,
        fetchAll = fetchAll,
        allowMassDelete = allowDeletes,
    )

    /** Whether the item at [path] may not be touched now: open, saving, exporting, or in a request of the user's. */
    private fun heldPath(tree: LocalTree, path: String): Boolean {
        if (SyncPaths.key(path) in busyPaths) return true
        val uri = tree.uriOf(path) ?: return false
        if (isHeld(uri) || SavingFiles.isSaving(uri)) return true
        if (DocumentKind.ofName(SyncPaths.name(path)) == DocumentKind.PDF && PdfExports.isWaiting(uri)) return true
        return host?.busy(uri) == true
    }

    /** A tombstone whose file is back (restored from Trash before Drive heard of the delete) is lifted. */
    private fun reviveTombstones(tree: LocalTree) {
        for (r in store.all()) {
            if (r.deleted && tree.stamp(r.path) != null) store.put(r.copy(deleted = false))
        }
    }

    // --- Drive ---

    private fun ensureAppFolder(check: Boolean) {
        val known = store.appFolder
        if (known != null && (!check || api.get(known) != null)) return
        val found = api.findFolder(APP_FOLDER) ?: api.createFolder(APP_FOLDER, "root", mapOf(DriveApi.PROP_ROOT to "1"))
        if (known != null && known != found.id) {
            // The folder was put in Drive's trash: what was recorded against it is not on Drive now.
            remote = null
        }
        store.appFolder = found.id
        store.pageToken = null
        store.save()
    }

    private fun changedOnDrive(): Boolean {
        val token = store.pageToken ?: return true
        val (count, next) = api.changes(token)
        store.pageToken = next
        return count > 0
    }

    /** Reads every item under the app folder, with its path worked out from its parents. */
    private fun listRemote() {
        val token = api.startPageToken()
        val all = api.listAll()
        val top = store.appFolder ?: return
        val byId = all.associateBy { it.id }
        val items = ArrayList<RemoteItem>()
        for (item in all) {
            if (item.id == top || item.trashed) continue
            val path = pathOf(item, byId, top) ?: continue
            items += RemoteItem(
                id = item.id, path = path, folder = item.folder, md5 = item.md5, revision = item.revision, size = item.size,
                modified = item.modified, created = item.created, paused = item.properties[DriveApi.PROP_PAUSED] == "1",
                device = item.properties[DriveApi.PROP_DEVICE].orEmpty(),
            )
        }
        remote = Remote(items, byId)
        store.pageToken = token
    }

    private fun pathOf(item: DriveApi.Item, byId: Map<String, DriveApi.Item>, top: String): String? {
        val names = ArrayList<String>()
        var at = item
        repeat(64) {
            if (at.name.isEmpty() || '/' in at.name) return null
            names += at.name
            val parent = at.parents.firstOrNull() ?: return null
            if (parent == top) return names.asReversed().joinToString("/")
            at = byId[parent]?.takeIf { !it.trashed } ?: return null
        }
        return null
    }

    /** The Drive folder at [path], made with any missing above it. */
    private fun folderId(path: String): String {
        if (path.isEmpty()) return store.appFolder ?: throw IOException("no app folder")
        val key = SyncPaths.key(path)
        remote?.byPath?.get(key)?.takeIf { it.folder }?.let { return it.id }
        made[key]?.let { return it }
        val parent = folderId(SyncPaths.parent(path))
        val folder = api.createFolder(SyncPaths.name(path), parent)
        made[key] = folder.id
        store.put(SyncRecord(path, folder.id, folder = true))
        return folder.id
    }

    /** Folders made on Drive since the last listing, by key. */
    private val made = ConcurrentHashMap<String, String>()

    // --- carrying a plan out ---

    private fun run(steps: List<LegacyStep>, tree: LocalTree, scan: LocalTree.Scan) {
        val queue = steps.mapNotNull { s ->
            when (s) {
                is LegacyStep.Upload -> Queued(s.path, true, scan.byKey[SyncPaths.key(s.path)]?.size ?: -1L)
                is LegacyStep.Download -> Queued(s.path, false, s.remote.size)
                else -> null
            }
        }
        if (queue.isNotEmpty()) edit { it.copy(queue = queue, queueTotal = queue.size) }
        var saved = SystemClock.elapsedRealtime()
        try {
            for (s in steps) {
                if (stopped()) throw Stopped()
                try {
                    step(s, tree, scan)
                } catch (e: GoogleException) {
                    if (e.signedOut || e.full || e.passing) throw e
                    Log.w(TAG, "step ${s::class.simpleName} ${s.path} failed", e)
                } catch (e: IOException) {
                    // An upload stopped halfway by Pause all or Wi-Fi only is that stop, not a lost network.
                    if (stopped()) throw Stopped()
                    throw e
                }
                if (s is LegacyStep.Upload || s is LegacyStep.Download) {
                    val k = SyncPaths.key(s.path)
                    edit { st -> st.copy(queue = st.queue.without(k) { it.path }) }
                }
                // What went through is kept as it goes, so a pass cut short never sends it twice.
                if (SystemClock.elapsedRealtime() - saved > SAVE_EVERY_MS) {
                    store.save()
                    saved = SystemClock.elapsedRealtime()
                }
            }
        } finally {
            made.clear()
            if (queue.isNotEmpty()) edit { it.copy(queue = emptyList(), queueTotal = 0) }
        }
    }

    private fun step(s: LegacyStep, tree: LocalTree, scan: LocalTree.Scan) {
        when (s) {
            is LegacyStep.Settle -> store.put(s.record.copy(size = s.size, modified = s.modified, deleted = false))
            is LegacyStep.Link -> {
                val l = scan.byKey[SyncPaths.key(s.path)]
                store.put(
                    SyncRecord(
                        s.path, s.remote.id, folder = s.remote.folder, revision = s.remote.revision, md5 = s.remote.md5,
                        size = l?.size ?: -1L, modified = l?.modified ?: -1L, base = if (helper(s.path)) tree.readText(s.path) else null,
                    ),
                )
            }
            is LegacyStep.Forget -> store.remove(s.path)
            is LegacyStep.MakeFolderHere -> if (tree.ensureFolder(s.path) != null) store.put(SyncRecord(s.path, s.remote.id, folder = true))
            is LegacyStep.MakeFolderThere -> {
                remote?.byPath?.get(SyncPaths.key(s.path))?.takeIf { it.folder }?.let { store.put(SyncRecord(s.path, it.id, folder = true)) }
                    ?: folderId(s.path)
            }
            is LegacyStep.Rename -> {
                val old = tree.uriOf(s.path) ?: return
                val new = tree.move(s.path, s.to) ?: return
                touched += SyncPaths.key(s.path)
                touched += SyncPaths.key(s.to)
                host?.moved(old, new, SyncPaths.name(s.to))
                logged(LogKind.MOVED_HERE, s.to, s.path)
            }
            is LegacyStep.RenameThere -> {
                api.update(s.remote.id, name = SyncPaths.name(s.to))
                logged(LogKind.MOVED_THERE, s.to, s.path)
            }
            is LegacyStep.MoveHere -> moveHere(s, tree)
            is LegacyStep.MoveThere -> moveThere(s)
            is LegacyStep.Upload -> upload(s.path, s.record, s.over, tree)
            is LegacyStep.Download -> download(s.path, s.remote, tree, scan)
            is LegacyStep.Merge -> merge(s, tree, scan)
            is LegacyStep.Ask -> ask(s.path, s.question, s.record, s.remote)
            is LegacyStep.TrashHere -> trashHere(s.path, tree)
            is LegacyStep.DeleteHere -> if (tree.delete(s.path)) {
                store.remove(s.path)
                touched += SyncPaths.key(s.path)
                logged(LogKind.DELETED_HERE, s.path)
            }
            is LegacyStep.TrashThere -> {
                try {
                    api.update(s.record.id, trashed = true)
                } catch (e: GoogleException) {
                    if (!e.notFound) throw e
                }
                store.removeWithin(s.path)
                logged(LogKind.TRASHED_THERE, s.path)
            }
        }
    }

    private fun moveHere(s: LegacyStep.MoveHere, tree: LocalTree) {
        val old = tree.uriOf(s.path) ?: return
        val remotePath = remote?.byId?.get(s.record.id)?.path ?: s.to
        // The records go first, so the move's own report of itself finds nothing to follow.
        store.moveWithin(s.path, s.to, remoteToo = true)
        store[s.to]?.let { store.put(it.copy(remotePath = remotePath)) }
        val new = tree.move(s.path, s.to)
        if (new == null) {
            store.moveWithin(s.to, s.path, remoteToo = true)
            return
        }
        touched += SyncPaths.key(s.path)
        touched += SyncPaths.key(s.to)
        host?.moved(old, new, SyncPaths.name(s.to).takeIf { it != SyncPaths.name(s.path) })
        logged(LogKind.MOVED_HERE, s.to, s.path)
    }

    private fun moveThere(s: LegacyStep.MoveThere) {
        val r = s.record
        val oldParent = folderId(SyncPaths.parent(r.remotePath))
        val newParent = folderId(SyncPaths.parent(r.path))
        api.update(
            r.id,
            name = SyncPaths.name(r.path),
            addParent = newParent.takeIf { it != oldParent },
            removeParent = oldParent.takeIf { it != newParent },
        )
        store.moveRemoteWithin(r.remotePath, r.path)
        logged(LogKind.MOVED_THERE, r.path, r.remotePath)
    }

    private fun upload(path: String, record: SyncRecord?, over: RemoteItem?, tree: LocalTree, force: Boolean = false): SyncRecord? {
        val uri = tree.uriOf(path) ?: return null
        val name = SyncPaths.name(path)
        if (DocumentKind.ofName(name) == DocumentKind.PDF && PdfExports.isWaiting(uri)) return null
        val temp = File.createTempFile("upload", ".bin", workDir())
        var went = -1L
        try {
            val snap = tree.snapshot(path, temp) ?: return null
            var id = record?.takeIf { !it.folder && it.id.isNotEmpty() }?.id ?: over?.id
            var before: DriveApi.Item? = null
            if (id != null) {
                before = api.get(id)
                if (before == null) {
                    id = null
                } else if (!force) {
                    if (before.properties[DriveApi.PROP_PAUSED] == "1") return null
                    // Another device sent its version since the last look: that is a question, not an overwrite.
                    if (record != null && record.revision.isNotEmpty() && before.revision != record.revision && before.md5 != record.md5 && before.md5 != snap.md5) {
                        ask(path, Question.CONFLICT, record, remoteOf(before, path))
                        return null
                    }
                }
            }
            val parent = if (id == null) folderId(SyncPaths.parent(path)) else null
            val kind = DocumentKind.ofName(name)
            val cover = if (kind == DocumentKind.NOTE || kind == DocumentKind.CANVAS) runCatching { host?.cover(uri, name, snap.modified) }.getOrNull() else null
            val total = temp.length()
            transfer(path, up = true, 0L, total)
            // A new version leaves the file's name and folder to the move that follows a local one.
            val sent = api.upload(
                id, name.takeIf { id == null }, parent, mimeOf(name), mapOf(DriveApi.PROP_DEVICE to deviceName()), cover, temp,
                { transfer(path, true, (it * total).toLong(), total) }, ::stopped,
            )
            // Drive keeps every version: one that landed between the look above and this upload is the other device's, and is asked about.
            var question: Question? = null
            var theirs = ""
            if (before != null && !force) {
                val revisions = runCatching { api.revisions(sent.id) }.getOrNull().orEmpty()
                val at = revisions.indexOfFirst { it.id == sent.revision }
                val replaced = if (at > 0) revisions[at - 1] else null
                if (replaced != null && replaced.id != before.revision && replaced.md5 != snap.md5) {
                    question = Question.CONFLICT
                    theirs = replaced.id
                }
            }
            val r = SyncRecord(
                path, sent.id, remotePath = if (id != null) record?.remotePath ?: path else path,
                revision = sent.revision, md5 = sent.md5.ifEmpty { snap.md5 }, size = snap.size, modified = snap.modified,
                base = if (helper(path)) temp.readText() else null, question = question, theirRevision = theirs,
            )
            store.put(r)
            went = total
            lastSent[PdfExports.keyOf(uri)] = SystemClock.elapsedRealtime()
            logged(LogKind.UPLOADED, path, snap.size.toString())
            if (question != null) logged(LogKind.ASKED, path, question.name)
            return r
        } finally {
            temp.delete()
            transferDone(path, went)
        }
    }

    private fun download(path: String, d: RemoteItem, tree: LocalTree, scan: LocalTree.Scan?, revision: String? = null): Pair<String, String>? {
        val temp = File.createTempFile("down", ".bin", workDir())
        try {
            transfer(path, up = false, 0L, d.size)
            FileOutputStream(temp).use { out -> api.download(d.id, out, revision) { n -> transfer(path, false, n, d.size) } }
            if (revision == null && d.md5.isNotEmpty() && LocalTree.md5(temp) != d.md5) return null
            val exists = (scan?.byKey?.get(SyncPaths.key(path)) ?: tree.stamp(path)?.let { com.xnotes.core.sync.LocalItem(path, false) }) != null
            val landed: Pair<String, String>
            if (exists) {
                val uri = tree.uriOf(path) ?: return null
                if (heldPath(tree, path)) return null
                val ok = if (DocumentKind.ofName(SyncPaths.name(path)) == DocumentKind.PDF) PdfExports.locked(uri) { tree.overwrite(path, temp) } else tree.overwrite(path, temp)
                if (!ok) return null
                host?.replaced(uri)
                landed = uri to path
            } else {
                landed = tree.create(path, temp) ?: return null
            }
            val stamp = tree.stamp(landed.second)
            store.put(
                SyncRecord(
                    landed.second, d.id, remotePath = d.path, revision = d.revision, md5 = d.md5, size = stamp?.size ?: -1L,
                    modified = stamp?.modified ?: -1L, base = if (helper(path)) temp.readText() else null,
                ),
            )
            touched += SyncPaths.key(landed.second)
            host?.changed()
            if (SyncPaths.kind(path, false) == SyncPaths.Kind.TEMPLATE) host?.templatesChanged()
            logged(LogKind.DOWNLOADED, landed.second, device = d.device)
            return landed
        } finally {
            temp.delete()
            transferDone(path)
        }
    }

    private fun merge(s: LegacyStep.Merge, tree: LocalTree, scan: LocalTree.Scan) {
        val name = SyncPaths.name(s.path)
        val mine = tree.readText(s.path) ?: return
        val out = java.io.ByteArrayOutputStream()
        api.download(s.remote.id, out)
        val theirs = out.toString(Charsets.UTF_8.name())
        val mineNewer = (scan.byKey[SyncPaths.key(s.path)]?.modified ?: 0L) >= s.remote.modified
        val merged = HelperFiles.merge(name, s.record?.base, mine, theirs, mineNewer) ?: return
        val temp = File.createTempFile("merge", ".json", workDir())
        try {
            temp.writeText(merged)
            if (merged != mine && !tree.overwrite(s.path, temp)) return
            var revision = s.remote.revision
            var id = s.remote.id
            if (merged != theirs) {
                val sent = api.upload(id, null, null, "application/json", mapOf(DriveApi.PROP_DEVICE to deviceName()), null, temp)
                revision = sent.revision
                id = sent.id
            }
            val stamp = tree.stamp(s.path)
            store.put(SyncRecord(s.path, id, revision = revision, md5 = LocalTree.md5(temp), size = stamp?.size ?: -1L, modified = stamp?.modified ?: -1L, base = merged))
            touched += SyncPaths.key(s.path)
            host?.changed()
            if (merged != mine || merged != theirs) logged(LogKind.MERGED, s.path)
        } finally {
            temp.delete()
        }
    }

    private fun ask(path: String, q: Question, record: SyncRecord?, d: RemoteItem?) {
        val r = record ?: SyncRecord(path, d?.id.orEmpty())
        store.put(r.copy(question = q, theirRevision = d?.revision.orEmpty(), theirDevice = d?.device.orEmpty()))
        logged(LogKind.ASKED, path, q.name, d?.device.orEmpty())
    }

    private fun trashHere(path: String, tree: LocalTree) {
        if (helper(path)) {
            if (tree.delete(path)) {
                store.remove(path)
                logged(LogKind.DELETED_HERE, path)
            }
            return
        }
        val uri = tree.uriOf(path) ?: return
        // The records go first, so the explorer's report of the move to Trash finds nothing to delete from Drive.
        val kept = store.all().filter { SyncPaths.within(it.path, path) }
        store.removeWithin(path)
        if (host?.trash(uri) != true) {
            for (r in kept) store.put(r)
        } else {
            touched += SyncPaths.key(path)
            logged(LogKind.TRASHED_HERE, path)
        }
        tree.forget(path)
    }

    private fun remoteOf(item: DriveApi.Item, path: String) = RemoteItem(
        item.id, path, item.folder, item.md5, item.revision, item.size, item.modified, item.created,
        item.properties[DriveApi.PROP_PAUSED] == "1", item.properties[DriveApi.PROP_DEVICE].orEmpty(),
    )

    private fun helper(path: String): Boolean =
        SyncPaths.kind(path, false).let { it == SyncPaths.Kind.HELPER || it == SyncPaths.Kind.TEMPLATE }

    private fun mimeOf(name: String): String = when {
        DocumentKind.ofName(name) == DocumentKind.PDF -> "application/pdf"
        name.endsWith(".json") -> "application/json"
        else -> "application/octet-stream"
    }

    private fun workDir(): File = File(app.cacheDir, "sync").apply { mkdirs() }

    private fun deviceName(): String =
        runCatching { android.provider.Settings.Global.getString(app.contentResolver, android.provider.Settings.Global.DEVICE_NAME) }.getOrNull()
            ?.takeIf { it.isNotBlank() } ?: Build.MODEL

    // --- what the user asks for ---

    /** Downloads the cloud-only note at [path]; [done] gets its uri on the main thread, or null when it could not be fetched. */
    fun fetch(path: String, done: (String?) -> Unit) {
        val d = remote?.byPath?.get(SyncPaths.key(path))
        if (!connected || d == null) return done(null)
        busyPaths += SyncPaths.key(path)
        submit(demand) {
            val uri = try {
                val tree = tree()
                if (tree == null || !online()) null else download(path, d, tree, null)?.first
            } catch (e: Exception) {
                Log.w(TAG, "fetch failed", e)
                null
            } finally {
                busyPaths -= SyncPaths.key(path)
            }
            store.save()
            saveLog()
            edit { withRecords(it.copy(tick = it.tick + 1)) }
            main.post { done(uri) }
        }
    }

    /** Whether a device is online now, for a tap on a cloud-only note to say so instead of spinning. */
    fun isOnline(): Boolean = ready && online()

    /** Answers the question on [path]. */
    fun answer(path: String, a: Answer, done: (Boolean) -> Unit = {}) {
        val r = store[path] ?: return done(false)
        val q = r.question ?: return done(false)
        busyPaths += SyncPaths.key(path)
        if (state.value.ask == path) edit { it.copy(ask = null) }
        submit(demand) {
            val ok = try {
                val tree = tree() ?: throw IOException("no folder")
                when (q) {
                    Question.CONFLICT -> settleConflict(r, a, tree)
                    Question.DELETED_THERE -> {
                        if (a == Answer.DELETE) {
                            tree.uriOf(r.path)?.let { uri -> store.remove(r.path); host?.trash(uri) }
                        }
                        store.remove(r.path)
                        true
                    }
                    Question.EDITED_THERE -> {
                        store.remove(r.path)
                        if (a == Answer.DELETE) {
                            runCatching { api.update(r.id, trashed = true) }
                        } else {
                            api.get(r.id)?.let { item -> download(r.path, remoteOf(item, r.path), tree, null) }
                        }
                        true
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "answer failed", e)
                false
            } finally {
                busyPaths -= SyncPaths.key(path)
            }
            if (ok) logged(LogKind.ANSWERED, path, a.name)
            store.save()
            saveLog()
            edit { withRecords(it.copy(tick = it.tick + 1)) }
            main.post { done(ok) }
            if (ok) check()
        }
    }

    /** Mine, Theirs or Both for a note changed on two devices; the version not kept goes to Trash here. */
    private fun settleConflict(r: SyncRecord, a: Answer, tree: LocalTree): Boolean {
        val head = api.get(r.id)
        val name = SyncPaths.name(r.path)
        // Theirs is Drive's copy, unless this device's own upload landed on top of it, when it is the revision it replaced.
        val theirRevision = r.theirRevision.takeIf { it.isNotEmpty() && head != null && it != head.revision }
        val headIsTheirs = head != null && theirRevision == null
        val theirs = File.createTempFile("theirs", ".bin", workDir())
        try {
            if (head != null) FileOutputStream(theirs).use { api.download(r.id, it, theirRevision) }
            val folder = SyncPaths.parent(r.path).split('/').filter { it.isNotEmpty() }
            when (a) {
                Answer.MINE -> {
                    if (head != null && !host!!.keepInTrash(theirs, name, folder)) return false
                    val cleared = r.copy(question = null, theirRevision = "", theirDevice = "")
                    if (headIsTheirs || head == null) {
                        upload(r.path, cleared.takeIf { head != null }, null, tree, force = true) ?: return false
                    } else {
                        store.put(cleared.copy(revision = head!!.revision, md5 = head.md5))
                    }
                }
                Answer.THEIRS -> {
                    if (head == null) return false
                    val uri = tree.uriOf(r.path)
                    store.remove(r.path)
                    if (uri != null && host?.trash(uri) != true) {
                        store.put(r)
                        return false
                    }
                    tree.forget(r.path)
                    val landed = tree.create(r.path, theirs) ?: return false
                    val stamp = tree.stamp(landed.second)
                    // Drive's head is this device's own upload: theirs goes back up as the current version, and
                    // until it has, the record's stamp says the file changed, so a later pass sends it.
                    val resend = theirRevision != null && LocalTree.md5(theirs) != head.md5
                    store.put(
                        SyncRecord(
                            landed.second, r.id, remotePath = r.remotePath, revision = head.revision, md5 = head.md5,
                            size = if (resend) -1L else stamp?.size ?: -1L, modified = if (resend) -1L else stamp?.modified ?: -1L,
                        ),
                    )
                    if (resend) upload(landed.second, store[landed.second], null, tree, force = true)
                    host?.changed()
                }
                Answer.BOTH -> {
                    if (head != null) {
                        val parent = SyncPaths.parent(r.path)
                        val taken = tree.scan().items.filter { SyncPaths.parent(it.path).equals(parent, ignoreCase = true) }.mapTo(HashSet()) { SyncPaths.name(it.path).lowercase() }
                        val device = r.theirDevice.ifEmpty { head.properties[DriveApi.PROP_DEVICE].orEmpty() }
                        tree.create(SyncPaths.join(parent, SyncPaths.fromDevice(name, device, taken)), theirs) ?: return false
                    }
                    val cleared = r.copy(question = null, theirRevision = "", theirDevice = "")
                    if (headIsTheirs || head == null) {
                        upload(r.path, cleared.takeIf { head != null }, null, tree, force = true) ?: return false
                    } else {
                        store.put(cleared.copy(revision = head!!.revision, md5 = head.md5))
                    }
                    host?.changed()
                }
                else -> return false
            }
            return true
        } finally {
            theirs.delete()
        }
    }

    /** Fetches the other device's version of the note at [path] into a private file for Compare; [done] gets it, or null. */
    fun compare(path: String, done: (File?) -> Unit) {
        val r = store[path]
        if (!connected || r == null) return done(null)
        submit(demand) {
            val file = runCatching {
                val head = api.get(r.id) ?: return@runCatching null
                val revision = r.theirRevision.takeIf { it.isNotEmpty() && it != head.revision }
                val dir = File(app.cacheDir, "sync-compare").apply { deleteRecursively(); mkdirs() }
                val device = r.theirDevice.ifEmpty { head.properties[DriveApi.PROP_DEVICE].orEmpty() }
                val out = File(dir, SyncPaths.fromDevice(SyncPaths.name(path), device, emptySet()))
                FileOutputStream(out).use { api.download(r.id, it, revision) }
                out
            }.getOrNull()
            main.post { done(file) }
        }
    }

    /** Pauses or resumes the note or folder at [path] on every device. */
    fun setPaused(path: String, paused: Boolean, done: (Boolean) -> Unit = {}) {
        val byPath = remote?.byPath.orEmpty()
        // Resuming lifts the pause where it was put: on the note, or on the folder above it.
        val target = if (paused) path else (listOf(path) + SyncPaths.ancestors(path).asReversed()).firstOrNull { byPath[SyncPaths.key(it)]?.paused == true } ?: path
        val id = byPath[SyncPaths.key(target)]?.id ?: store[target]?.id?.takeIf { it.isNotEmpty() }
        if (!connected || id == null) return done(false)
        submit(demand) {
            val ok = runCatching { api.update(id, properties = mapOf(DriveApi.PROP_PAUSED to if (paused) "1" else null)) }.isSuccess
            if (ok) {
                runCatching { listRemote() }
                logged(if (paused) LogKind.PAUSED else LogKind.RESUMED, target)
                saveLog()
            }
            edit { withRecords(it.copy(tick = it.tick + 1)) }
            main.post { done(ok) }
            if (ok && !paused) check()
        }
    }

    /** Takes the note or folder at [path] off Drive, keeping it here as local only. Other devices move theirs to Trash. */
    fun removeFromDrive(path: String, done: (Boolean) -> Unit = {}) {
        val r = store[path]
        if (!connected || r == null || r.id.isEmpty()) return done(false)
        busyPaths += SyncPaths.key(path)
        submit(demand) {
            val ok = try {
                api.update(r.id, trashed = true)
                for (x in store.all()) if (SyncPaths.within(x.path, path)) store.put(x.copy(localOnly = true, question = null))
                store.save()
                runCatching { listRemote() }
                true
            } catch (e: GoogleException) {
                e.notFound
            } catch (e: Exception) {
                false
            } finally {
                busyPaths -= SyncPaths.key(path)
            }
            if (ok) {
                logged(LogKind.KEPT_HERE, path)
                saveLog()
            }
            edit { withRecords(it.copy(tick = it.tick + 1)) }
            main.post { done(ok) }
        }
    }

    /** A cloud-only note goes to Drive's trash, from every device. */
    fun deleteFromDrive(path: String, done: (Boolean) -> Unit = {}) {
        val d = remote?.byPath?.get(SyncPaths.key(path))
        if (!connected || d == null) return done(false)
        submit(demand) {
            val ok = runCatching { api.update(d.id, trashed = true) }.isSuccess
            if (ok) {
                runCatching { listRemote() }
                logged(LogKind.DELETED_THERE, path)
                saveLog()
            }
            edit { withRecords(it.copy(tick = it.tick + 1)) }
            main.post { done(ok) }
        }
    }

    /** Puts a local-only note or folder back on Drive. */
    fun syncAgain(path: String) {
        if (!connected) return
        for (x in store.all()) if (SyncPaths.within(x.path, path) && x.localOnly) store.remove(x.path)
        logged(LogKind.SYNCED_AGAIN, path)
        submit(demand) {
            store.save()
            edit { withRecords(it.copy(tick = it.tick + 1)) }
            check()
        }
    }

    /** The many deletes a pass stopped at go ahead. */
    fun allowBlockedDeletes() {
        allowDeletes = true
        edit { it.copy(block = null) }
        check(full = true)
    }

    /** The many notes a pass would have deleted come back instead: downloaded again, or sent again. */
    fun restoreBlocked() {
        val block = state.value.block ?: return
        val here = scanned
        val there = remote?.byId.orEmpty()
        for (r in store.all()) {
            if (r.folder || r.localOnly || r.deleted || r.question != null) continue
            val gone = when (block) {
                LegacyBlock.GONE_HERE -> SyncPaths.key(r.path) !in here
                LegacyBlock.GONE_THERE -> r.id !in there
            }
            if (gone) store.remove(r.path)
        }
        submit(demand) { store.save() }
        edit { it.copy(block = null) }
        check(full = true)
    }

    /** Sync starts over in the folder the explorer browses now, matching what is there with Drive by content: at once, or with checks set to manual at the next Sync now. */
    fun followRoot() {
        val root = host?.root ?: return
        store.root = root
        store.clearRecords()
        submit(demand) { store.save() }
        edit { it.copy(trouble = null) }
        if (interval > 0) check(full = true) else check()
    }

    /** The question on [path] was put off: its mark stays. */
    fun later() {
        edit { it.copy(ask = null) }
    }

    // --- what the explorer shows ---

    /**
     * What the tile of the document or folder at [uri] carries. [size] and [modified] are the
     * explorer's own, fresher than the last pass's: a note edited since shows as waiting at once.
     */
    fun markOf(uri: String, folder: Boolean = false, size: Long = -1L, modified: Long = -1L): Mark {
        if (!connected) return Mark.NONE
        val path = tree()?.pathOf(uri) ?: return Mark.NONE
        return markAt(path, folder, size, modified)
    }

    fun markAt(path: String, folder: Boolean = false, size: Long = -1L, modified: Long = -1L): Mark {
        if (path.isEmpty() || !connected) return Mark.NONE
        val key = SyncPaths.key(path)
        val s = state.value
        if (folder) {
            if (SyncPaths.kind(path, true) != SyncPaths.Kind.FOLDER) return Mark.NONE
            val r = store[path]
            if (r?.localOnly == true || localOnlyAbove(path)) return Mark.LOCAL_ONLY
            val own = when {
                pausedAt(path) -> Mark.PAUSED
                r != null && r.id.isNotEmpty() -> Mark.SYNCED
                else -> Mark.NONE
            }
            var inside = rolled[key]
            for (t in s.transfers.values) if (SyncPaths.within(t.path, path)) inside = SyncMarks.worse(inside, if (t.up) Mark.SENDING else Mark.FETCHING)
            indexOf(s.queue).inside(key)?.let { inside = SyncMarks.worse(inside, it) }
            val shown = SyncMarks.folder(own, inside)
            // With everything paused, what waits inside waits on that.
            return if (pausedAll && (shown == Mark.WAITING || shown == Mark.BEHIND)) Mark.PAUSED else shown
        }
        s.transfers[key]?.let { return if (it.up) Mark.SENDING else Mark.FETCHING }
        if (SyncPaths.kind(path, false) != SyncPaths.Kind.DOCUMENT) return Mark.NONE
        val r = store[path]
        if (r?.question != null) return Mark.PROBLEM
        if (r?.localOnly == true || localOnlyAbove(path)) return Mark.LOCAL_ONLY
        if (pausedAt(path)) return Mark.PAUSED
        indexOf(s.queue)[key]?.let { return if (it.up) Mark.WAITING else Mark.BEHIND }
        val l = scanned[key]
        val changed = r == null || r.deleted || r.id.isEmpty() ||
            if (size >= 0L && modified > 0L) r.size != size || r.modified != modified else l != null && (l.size != r.size || l.modified != r.modified)
        if (changed) return if (pausedAll) Mark.PAUSED else Mark.WAITING
        if (key in behindOf(s.behind)) return if (pausedAll) Mark.PAUSED else Mark.BEHIND
        return Mark.SYNCED
    }

    /** The share of the transfer under the folder at [path] done so far and how many wait there, for its ring; null with none. */
    fun movingIn(path: String): Pair<Float, Int>? {
        val s = state.value
        val active = s.transfers.values.firstOrNull { SyncPaths.within(it.path, path) }
        val waiting = indexOf(s.queue).count(SyncPaths.key(path))
        if (active == null && waiting == 0) return null
        return (active?.fraction ?: 0f) to maxOf(waiting, if (active != null) 1 else 0)
    }

    /** Whether a note at [path] waits on Drive, not yet downloaded here: what points at it still stands. */
    fun onDrive(path: String): Boolean = connected && remote?.byPath?.get(SyncPaths.key(path))?.folder == false

    /** Whether [path] is synced with a copy on Drive, so it can be paused or kept here only. */
    fun recorded(path: String): Boolean = ready && store[path]?.let { !it.localOnly && !it.deleted && it.id.isNotEmpty() } == true

    /** How far the transfer of the note at [path] has got, from 0 to 1, or null with none running. */
    fun progressAt(path: String): Float? = state.value.transfers[SyncPaths.key(path)]?.fraction

    /** Where the document at [uri] lies in the synced folder; null outside it. */
    fun pathOf(uri: String): String? = tree()?.pathOf(uri)

    /** The document at [path] in the synced folder. IO. */
    fun uriOf(path: String): String? = tree()?.uriOf(path)

    /** Notes on Drive in [folder] that are not here: the explorer shows them dimmed. [here] holds the folder's names, lowercased. */
    fun cloudOnly(folder: String, here: Set<String>): List<RemoteItem> {
        if (!connected || state.value.trouble == Trouble.OTHER_FOLDER) return emptyList()
        val rem = remote ?: return emptyList()
        return rem.notesIn[SyncPaths.key(folder)].orEmpty().filter { d -> SyncPaths.name(d.path).lowercase() !in here && store[d.path] == null }
    }

    /** The cover Drive keeps for the cloud-only note at [path], as image bytes, or null. IO. */
    fun cover(path: String): ByteArray? {
        val rem = remote ?: return null
        val d = rem.byPath[SyncPaths.key(path)] ?: return null
        val dir = File(app.noBackupFilesDir, "sync/covers").apply { mkdirs() }
        val file = File(dir, "${d.id}-${d.revision.ifEmpty { d.modified.toString() }}.img")
        if (file.exists()) return runCatching { file.readBytes() }.getOrNull()
        val link = rem.drive[d.id]?.thumbnail ?: return null
        val bytes = api.thumbnail(link) ?: return null
        dir.listFiles()?.filter { it.name.startsWith("${d.id}-") }?.forEach { it.delete() }
        runCatching { file.writeBytes(bytes) }
        return bytes
    }

    // --- told by the explorer ---

    /** The explorer moved or renamed what was at [oldUri] to [newUri]; into Trash, it is deleted here. */
    fun localMoved(oldUri: String, newUri: String) {
        if (!connected) return
        val tree = tree() ?: return
        val from = tree.pathOf(oldUri) ?: return
        if (store.all().none { SyncPaths.within(it.path, from) }) return
        val to = tree.pathOf(newUri)
        tree.forget(from)
        if (to == null || SyncPaths.kind(to, true) == SyncPaths.Kind.OTHER && SyncPaths.kind(to, false) == SyncPaths.Kind.OTHER) {
            for (r in store.all()) if (SyncPaths.within(r.path, from) && !r.localOnly) store.put(r.copy(deleted = true))
            for (r in store.all()) if (SyncPaths.within(r.path, from) && r.localOnly) store.remove(r.path)
        } else {
            store.moveWithin(from, to, remoteToo = false)
        }
        store.save()
        edit { withRecords(it.copy(tick = it.tick + 1)) }
        if (foreground) checkSoon(SETTLE_MS)
    }

    /** The explorer deleted what was at [uri] for good. */
    fun localDeleted(uri: String) {
        if (!connected) return
        val tree = tree() ?: return
        val path = tree.pathOf(uri) ?: return
        tree.forget(path)
        var any = false
        for (r in store.all()) {
            if (!SyncPaths.within(r.path, path)) continue
            any = true
            if (r.localOnly) store.remove(r.path) else store.put(r.copy(deleted = true))
        }
        if (!any) return
        store.save()
        if (foreground) checkSoon(SETTLE_MS)
    }

    /** The explorer's folder changed: sync waits for the user unless it is the folder it was set up in. */
    fun rootChanged() {
        trees = null
        if (!connected) return
        val root = host?.root
        if (store.root != null && root != store.root) edit { it.copy(trouble = Trouble.OTHER_FOLDER) }
        else if (state.value.trouble == Trouble.OTHER_FOLDER || state.value.trouble == Trouble.NO_FOLDER) edit { it.copy(trouble = null) }
        check()
    }

    // --- state ---

    private fun edit(change: (State) -> State) {
        // The queue's index is built before the state goes out: the main thread, woken by it, would get there first.
        flow.update { tallied(change(it)).also { s -> indexOf(s.queue) } }
        if (service != null) renotify()
    }

    /** [s] with what is left to upload; the count of what went up starts over once nothing is on its way. */
    private fun tallied(s: State): State {
        val running = HashMap<String, Long>()
        for ((k, t) in s.transfers) if (t.up) running[k] = t.total - t.done
        val left = SyncTotals.uploadLeft(running, s.queue, s.waiting)
        val sent = if (running.isEmpty() && s.queue.none { it.up }) 0L else s.upSent
        return if (left == s.upLeft && sent == s.upSent) s else s.copy(upLeft = left, upSent = sent)
    }

    private fun indexOf(queue: List<Queued>): QueueIndex = queueIndex.takeIf { it.queue === queue } ?: QueueIndex(queue).also { queueIndex = it }

    /** The keys of [behind], built once for each list. */
    private fun behindOf(behind: List<String>): Set<String> =
        behindIndex.takeIf { it.first === behind }?.second ?: behind.mapTo(HashSet()) { SyncPaths.key(it) }.also { behindIndex = behind to it }

    /** [this] without the entry at [key], the same list when it holds none. */
    private fun <T> List<T>.without(key: String, path: (T) -> String): List<T> =
        if (none { SyncPaths.key(path(it)) == key }) this else filterNot { SyncPaths.key(path(it)) == key }

    /** Brings the notification up to date, at most every [NOTIFY_MS], the last change always shown. */
    private fun renotify() {
        val wait = notifiedAt + NOTIFY_MS - SystemClock.elapsedRealtime()
        if (wait > 0L) {
            if (notifyLater.compareAndSet(false, true)) timer.schedule({ notifyLater.set(false); renotify() }, wait, TimeUnit.MILLISECONDS)
            return
        }
        // With no work left the service is on its way out, and a late update would bring the notification back.
        val s = service?.takeIf { jobs.get() > 0 } ?: return
        notifiedAt = SystemClock.elapsedRealtime()
        runCatching { app.getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID, notification(s)) }
    }

    /** [s] with the questions, pauses, counts and local-only notes the records hold now. */
    private fun withRecords(s: State): State {
        if (!ready) return s
        val all = store.all()
        val rem = remote
        localOnlyFolders = all.filter { it.localOnly && it.folder }.mapTo(HashSet()) { SyncPaths.key(it.path) }
        val behind = if (rem == null) emptyList() else SyncTotals.toFetch(all, rem.items, scanned, fetchAll) { pausedAt(it) || localOnlyAbove(it) }
        val pressing = HashMap<String, Mark>()
        for (b in behind) pressing[b] = Mark.BEHIND
        for (w in s.waiting) pressing[w.path] = Mark.WAITING
        for (r in all) if (r.question != null) pressing[r.path] = Mark.PROBLEM
        rolled = SyncMarks.rollUp(pressing)
        val waiting = s.waiting.mapTo(HashSet()) { SyncPaths.key(it.path) }
        val newer = behindOf(behind)
        return s.copy(
            behind = behind,
            questions = all.filter { it.question != null }.sortedBy { it.path.lowercase() },
            localOnly = all.filter { it.localOnly && all.none { o -> o !== it && o.localOnly && SyncPaths.within(it.path, o.path) && o.path != it.path } }.map { it.path },
            paused = rem?.items?.filter { it.paused }?.map { it.path }.orEmpty().sortedBy { it.lowercase() },
            synced = all.filter { r ->
                !r.folder && !r.localOnly && !r.deleted && r.id.isNotEmpty() && r.question == null && SyncPaths.kind(r.path, false) == SyncPaths.Kind.DOCUMENT &&
                    SyncPaths.key(r.path) !in waiting && SyncPaths.key(r.path) !in newer && !pausedAt(r.path) && !localOnlyAbove(r.path)
            }.map { it.path }.sortedBy { it.lowercase() },
            driveOnly = rem?.byPath?.values?.filter { d -> !d.folder && SyncPaths.kind(d.path, false) == SyncPaths.Kind.DOCUMENT && store[d.path] == null }
                ?.map { it.path }.orEmpty().sortedBy { it.lowercase() },
            lastChecked = store.lastChecked,
        )
    }

    /** Adds a line to the log; one a pass makes counts toward the pass's summary. */
    private fun logged(kind: LogKind, path: String, detail: String = "", device: String = "") {
        log.add(LogEntry(System.currentTimeMillis(), kind, path, detail, device))
        logDirty = true
        if (Thread.currentThread().name == WORKER) summary = summary?.counting(kind)
        edit { it.copy(log = log.all()) }
    }

    private fun saveLog() {
        if (!logDirty) return
        logDirty = false
        store.saveLog(log.all())
    }

    /** Empties the log. */
    fun clearLog() {
        log.clear()
        logDirty = true
        edit { it.copy(log = emptyList()) }
        submit(demand) { saveLog() }
    }

    private fun transfer(path: String, up: Boolean, done: Long, total: Long) {
        val key = SyncPaths.key(path)
        val old = state.value.transfers[key]
        val now = SystemClock.elapsedRealtime()
        if (old != null && (total <= 0L || done < total) && now - old.at < STEP_MS) return
        edit { it.copy(transfers = it.transfers + (key to Transfer(path, up, done, total, old?.since ?: now, now))) }
    }

    /** A transfer ended. One that sent [sent] bytes leaves what waits too, and counts toward the upload bar. */
    private fun transferDone(path: String, sent: Long = -1L) {
        val key = SyncPaths.key(path)
        edit {
            it.copy(
                transfers = it.transfers - key,
                queue = it.queue.without(key) { q -> q.path },
                waiting = if (sent >= 0L) it.waiting.without(key) { w -> w.path } else it.waiting,
                behind = if (sent < 0L) it.behind.without(key) { b -> b } else it.behind,
                upSent = if (sent >= 0L) it.upSent + sent else it.upSent,
                tick = it.tick + 1,
            )
        }
    }

    // --- work and the service ---

    private fun submit(on: java.util.concurrent.ExecutorService, task: () -> Unit) {
        jobs.incrementAndGet()
        on.execute {
            try {
                task()
            } catch (e: Exception) {
                Log.e(TAG, "sync job failed", e)
            } finally {
                if (jobs.decrementAndGet() == 0) service?.finish()
            }
        }
    }

    private fun nap(ms: Long) {
        runCatching { Thread.sleep(ms) }
    }

    private fun startService() {
        if (service != null || starting) return
        starting = true
        runCatching { ContextCompat.startForegroundService(app, Intent(app, SyncService::class.java)) }.onFailure { starting = false }
    }

    internal fun attached(s: SyncService) {
        service = s
        starting = false
        if (jobs.get() == 0) s.finish()
    }

    internal fun detached(s: SyncService) {
        if (service === s) service = null
        starting = false
    }

    internal fun notification(context: Context): Notification {
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm != null && nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, context.getString(R.string.sync_channel), NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) },
            )
        }
        val open = context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?.let { PendingIntent.getActivity(context, 0, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT) }
        val t = state.value.transfers.values.firstOrNull()
        val b = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification_sync)
            .setContentTitle(context.getString(R.string.sync_notification))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setContentIntent(open)
        if (t != null) {
            val s = state.value
            val name = DocumentKind.stripSuffix(SyncPaths.name(t.path))
            b.setContentText(context.getString(if (t.up) R.string.sync_notify_up else R.string.sync_notify_down, name, (t.fraction * 100).toInt()))
            if (s.queueTotal > 1) b.setSubText(context.getString(R.string.sync_notify_count, (s.queueTotal - s.queue.size + 1).coerceIn(1, s.queueTotal), s.queueTotal))
            b.setProgress(1000, (t.fraction * 1000).toInt(), false)
        } else {
            b.setProgress(0, 0, true)
        }
        return b.build()
    }
}
