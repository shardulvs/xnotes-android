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
import com.xnotes.core.sync.Answer
import com.xnotes.core.sync.CloudException
import com.xnotes.core.sync.Direction
import com.xnotes.core.sync.Folder
import com.xnotes.core.sync.Holds
import com.xnotes.core.sync.LocalItem
import com.xnotes.core.sync.LogEntry
import com.xnotes.core.sync.LogKind
import com.xnotes.core.sync.Mark
import com.xnotes.core.sync.Options
import com.xnotes.core.sync.Outcome
import com.xnotes.core.sync.PassSummary
import com.xnotes.core.sync.QueueIndex
import com.xnotes.core.sync.Queued
import com.xnotes.core.sync.RemoteItem
import com.xnotes.core.sync.Step
import com.xnotes.core.sync.Stopped
import com.xnotes.core.sync.SyncEvents
import com.xnotes.core.sync.SyncIgnore
import com.xnotes.core.sync.SyncMarks
import com.xnotes.core.sync.SyncPaths
import com.xnotes.core.sync.SyncRecord
import com.xnotes.core.sync.SyncTotals
import com.xnotes.core.sync.Syncer
import com.xnotes.core.sync.UnreadableFolder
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
 * "xnotes" folder on Drive. Each pass is [Syncer]'s: one note at a time, Git's three-way rules
 * against the record of what both sides last agreed on, kept in [SyncStore].
 *
 * Passes run one at a time on their own thread. What the user asks for (a cloud-only note opened,
 * a question answered, Don't sync) runs on a second, so it never waits behind a long upload.
 *
 * Notes on screen or set aside in a tab are held, as their PDF exports are: what changed in them is
 * pushed once they are let go (Home, closing the tab, leaving the app after a moment), or after
 * [SEND_OPEN_AFTER_MS] of editing; Drive's newer copy of one waits for the same moment. With checks
 * set to manual nothing moves until the user asks.
 */
@SuppressLint("StaticFieldLeak")
object SyncEngine {

    private const val TAG = "xnotes.sync"
    private const val WORKER = "xnotes-sync"
    private const val QUOTA_EVERY_MS = 10L * 60 * 1000
    private const val SEND_OPEN_AFTER_MS = 15L * 60 * 1000
    private const val SETTLE_MS = 1_500L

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

    enum class Status { OFF, SIGNING_IN, IDLE, CHECKING, OFFLINE, NO_WIFI }

    /** What stops sync until the user acts: red on the Sync row and page. */
    enum class Trouble { SIGNED_OUT, FULL, NOT_GRANTED, OTHER_FOLDER, NO_FOLDER, NO_CLIENT, FAILED, UNREADABLE }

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
        val transfers: Map<String, Transfer> = emptyMap(),
        /** A note just left with a question waiting on it: asked now. */
        val ask: String? = null,
        /** The folder Syncthing also syncs, which will fight with this. */
        val syncthing: Boolean = false,
        /** Bumped when marks or cloud-only notes change, for the explorer to look again. */
        val tick: Int = 0,
        /** When the next timed check runs, on the wall clock; 0 with none coming. */
        val nextCheck: Long = 0L,
        val lastPass: PassSummary? = null,
        /** The Google account's storage in bytes; -1 unknown. */
        val driveUsed: Long = -1L,
        val driveLimit: Long = -1L,
        /** What xnotes' own files take on Drive, summed from its listing; -1 before it is read. */
        val notesSize: Long = -1L,
        /** The transfers this pass has still to make, in order, the running one first. */
        val queue: List<Queued> = emptyList(),
        /** How many transfers this pass set out to make. */
        val queueTotal: Int = 0,
        /** Notes to push, and why they wait. */
        val waiting: List<Waiting> = emptyList(),
        /** Notes to pull: newer on Drive, moved or deleted there. With Drive not read yet, none. */
        val behind: List<Waiting> = emptyList(),
        /** Notes level with Drive, notes on Drive only, and notes the ignore file keeps out. */
        val synced: List<String> = emptyList(),
        val driveOnly: List<String> = emptyList(),
        val ignored: List<String> = emptyList(),
        /** The ignore file's lines, for the Don't sync toggles: each note's and folder's own line. */
        val ignoreLines: Set<String> = emptySet(),
        /** What sync did, newest first. */
        val log: List<LogEntry> = emptyList(),
        /** Bytes still to go up: the rest of what moves now, what this pass sends next, and what waits here. */
        val upLeft: Long = 0L,
        /** Bytes gone up since nothing was last on its way up. */
        val upSent: Long = 0L,
    ) {
        /** Whether something needs the user: the red dot. */
        val needsYou: Boolean get() = trouble != null || questions.isNotEmpty()

        /** Whether the top folder's own line is in the ignore file. */
        val allIgnored: Boolean get() = SyncIgnore.EVERYTHING in ignoreLines

        /** Bytes gone up of all that is on its way, counting what moves now: with [upLeft], the whole upload bar. */
        val upDone: Long get() = upSent + transfers.values.sumOf { if (it.up) it.done else 0L }
    }

    private val flow = MutableStateFlow(State())
    val state: StateFlow<State> = flow

    private lateinit var app: Context
    private lateinit var store: SyncStore
    private var auth: GoogleAuth? = null
    @Volatile private var api = DriveApi(::token)
    private lateinit var cloud: DriveCloud

    /** A test's stand-in for Google is in use, reached over the cable rather than a network. */
    @Volatile private var standing = false
    @Volatile private var ready = false

    /** The app around sync; set by the editor once it is up. */
    @Volatile var host: SyncHost? = null

    /** Download new notes as they appear, rather than when they are opened: the per-device setting. */
    @Volatile var fetchAll = false
        private set

    /** Minutes between checks while xnotes is on screen; 0 moves nothing until the user asks. */
    @Volatile var interval = 3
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
    @Volatile private var pending: GoogleAuth.Pending? = null

    /** Deletes and moves away the explorer made, counted, so one made during a pass is not forgotten at its end. */
    private val deletes = AtomicInteger(0)

    // --- what is held ---

    /** Documents on screen or set aside in a tab, by key, with when they were taken up. */
    private val held = ConcurrentHashMap<String, Long>()

    /** Documents let go with a delay, by key: when they may be touched, on the elapsed-time clock. */
    private val notBefore = ConcurrentHashMap<String, Long>()

    /** When each document was last sent, by key. */
    private val lastSent = ConcurrentHashMap<String, Long>()

    /** Paths a request of the user's is working on, by key: passes leave them be. */
    private val busyPaths: MutableSet<String> = ConcurrentHashMap.newKeySet()

    // --- what was done ---

    private val log = ActivityLog()
    @Volatile private var logDirty = false

    /** What the pass running has done so far. */
    @Volatile private var summary: PassSummary? = null
    @Volatile private var quotaRead = 0L

    /** For each folder, the most pressing state inside it, by key. */
    @Volatile private var rolled: Map<String, Mark> = emptyMap()

    /** The queue as the explorer looks it up, built once for each queue. */
    @Volatile private var queueIndex = QueueIndex(emptyList())

    // --- what was last seen ---

    private class Remote(val items: List<RemoteItem>, cloudOnly: List<RemoteItem>) {
        val byPath: Map<String, RemoteItem> = HashMap<String, RemoteItem>().also { m ->
            for (d in items.sortedWith(compareBy({ it.created }, { it.id }))) m.putIfAbsent(SyncPaths.key(d.path), d)
        }

        /** The notes only Drive holds in each folder, by the folder's key: what the explorer lists dimmed. */
        val notesIn: Map<String, List<RemoteItem>> = cloudOnly
            .filter { SyncPaths.kind(it.path, false) == SyncPaths.Kind.DOCUMENT }
            .groupBy { SyncPaths.key(SyncPaths.parent(it.path)) }

        /** The folders above those notes in each folder, by the folder's key: listed dimmed too, so the notes can be reached. */
        val foldersIn: Map<String, List<RemoteItem>> = HashMap<String, LinkedHashMap<String, RemoteItem>>().also { m ->
            for (d in notesIn.values.flatten()) {
                for (f in SyncPaths.ancestors(d.path)) {
                    m.getOrPut(SyncPaths.key(SyncPaths.parent(f))) { LinkedHashMap() }
                        .getOrPut(SyncPaths.key(f)) { byPath[SyncPaths.key(f)]?.takeIf { it.folder } ?: RemoteItem("", f, true, modified = d.modified, created = d.created) }
                }
            }
        }.mapValues { it.value.values.toList() }
    }

    /** Drive as the last pass read it; null before it was read in this run. */
    @Volatile private var remote: Remote? = null
    @Volatile private var scanned: Map<String, LocalItem> = emptyMap()

    /** The folders the ignore file keeps out, by key, as the last look found them. */
    @Volatile private var ignoredFolders: Set<String> = emptySet()

    /** The folders holding a note that is synced, by key. */
    @Volatile private var syncedFolders: Set<String> = emptySet()

    @Volatile private var local: SafFolder? = null
    @Volatile private var syncer: Syncer? = null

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
            cloud = DriveCloud(api, store)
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

    /** The device's own settings: what downloads by itself, how often to check, and Wi-Fi only. */
    fun configure(fetchAll: Boolean, interval: Int, wifiOnly: Boolean) {
        this.fetchAll = fetchAll
        val changed = interval != this.interval || wifiOnly != this.wifiOnly
        this.interval = interval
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

    /** The local folder sync works in, for the host's root, with the pass runner over it. */
    @Synchronized
    private fun folder(): SafFolder? {
        if (!ready) return null
        val root = host?.root ?: return null
        local?.takeIf { it.tree.root == root }?.let { return it }
        val tree = runCatching { LocalTree(app, root) }.getOrNull() ?: return null
        val f = SafFolder(tree) { host }
        syncer = Syncer(cloud, f, store, workDir(), deviceName(), events, HelperFiles::merge)
        local = f
        return f
    }

    private fun tree(): LocalTree? = folder()?.tree

    private fun runner(): Syncer? = folder()?.let { syncer }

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
            cloud.forget()
            syncer?.forget()
            remote = null
            scanned = emptyMap()
            lastSent.clear()
            log.clear()
            logDirty = false
            rolled = emptyMap()
            ignoredFolders = emptySet()
            syncedFolders = emptySet()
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
        if (interval > 0) check() else submit(worker) { pass(full = false, Direction.FETCH, look = true) }
    }

    /**
     * xnotes left the screen: checks stop, and what was let go with it is pushed once its moment has
     * passed; with checks set to manual nothing is, and only a pass the user asked for is seen
     * through. Called from the activity's onStop, the last point Android lets the service start.
     */
    fun appLeft() {
        foreground = false
        periodic?.cancel(false)
        periodic = null
        if (!connected) return
        edit { it.copy(nextCheck = 0L) }
        if (interval <= 0) {
            later?.cancel(false)
            if (jobs.get() > 0) startService()
            return
        }
        val now = SystemClock.elapsedRealtime()
        // A look already due just after a note was let go becomes part of the push below.
        val due = later?.let { !it.isDone } == true
        later?.cancel(false)
        val waits = notBefore.values.any { it > now }
        val exporting = PdfExports.anyWaiting()
        if (!waits && !due && !exporting && jobs.get() == 0) return
        startService()
        submit(worker) {
            while (notBefore.values.any { it > SystemClock.elapsedRealtime() }) nap(250L)
            awaitExports()
            pass(full = false, Direction.PUSH)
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

    /** The document at [uri] is on screen or set aside in a tab: nothing is done to it until it is let go. [opened] asks a question waiting on it. */
    fun hold(uri: String, opened: Boolean = false) {
        val key = PdfExports.keyOf(uri)
        held.putIfAbsent(key, SystemClock.elapsedRealtime())
        notBefore.remove(key)
        if (!connected) return
        val path = tree()?.pathOf(uri) ?: return
        left.remove(path)
        if (opened && store[path]?.question != null) edit { it.copy(ask = path) }
    }

    /** The document at [uri] is let go: what changed in it may be sent once [afterMs] have passed. */
    fun release(uri: String, afterMs: Long = 0L) {
        val key = PdfExports.keyOf(uri)
        held.remove(key)
        if (afterMs > 0L) notBefore[key] = SystemClock.elapsedRealtime() + afterMs else notBefore.remove(key)
        if (!connected) return
        // A question waiting on a note, or found by the pass its leaving starts, is asked as it is left.
        if (afterMs == 0L) {
            val path = tree()?.pathOf(uri)
            if (path != null && store[path]?.question != null) edit { it.copy(ask = path) }
            else if (path != null) left[path] = SystemClock.elapsedRealtime()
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

    /** Notes let go from the screen, by path, with when: a question the next pass finds on one is asked at once. */
    private val left = java.util.concurrent.ConcurrentHashMap<String, Long>()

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
            if (plain && interval <= 0) pass(full = false, Direction.FETCH, look = true) else pass(full, Direction.SYNC)
        }
    }

    /** Fetch, Pull, Push or Sync, as the user picks it from the Sync button: Drive is read again first. */
    fun run(direction: Direction) {
        if (!connected) return
        submit(worker) { pass(full = false, direction) }
    }

    /** Sets the next timed check, or none: off screen, or with checks set to manual. */
    private fun schedule() {
        periodic?.cancel(false)
        periodic = null
        val every = interval
        if (!connected || !foreground || every <= 0) {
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

    private fun stopped(): Boolean = wifiOnly && metered()

    /** One pass in [direction]; [look] reads the folder alone, for the marks and what waits, and moves nothing. */
    private fun pass(full: Boolean, direction: Direction, look: Boolean = false) {
        try {
            passOnce(full, direction, look)
        } finally {
            summary = null
            schedule()
        }
    }

    private fun passOnce(full: Boolean, direction: Direction, lookOnly: Boolean) {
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
        val local = folder() ?: return
        val syncer = syncer ?: return
        val still = when {
            lookOnly -> Status.IDLE
            !online() -> Status.OFFLINE
            wifiOnly && metered() -> Status.NO_WIFI
            else -> null
        }
        if (still != null) {
            look(local, syncer, still)
            return
        }
        val started = SystemClock.elapsedRealtime()
        val deletesBefore = deletes.get()
        summary = PassSummary(System.currentTimeMillis(), 0L)
        edit { it.copy(status = Status.CHECKING) }
        try {
            // The app folder on Drive is not the one the records were made against: they say nothing about it.
            if (cloud.ensureAppFolder(full)) {
                store.clearRecords()
                syncer.forget()
            }
            syncer.refresh(full)
            readQuota(full)
            val out = syncer.pass(direction, holds(local.tree), options(), ::stopped)
            if (direction == Direction.SYNC) store.joined = true
            if (direction != Direction.FETCH && deletes.get() == deletesBefore) store.deletedHere = false
            if (out.acted) host.changed()
            store.lastChecked = System.currentTimeMillis()
            store.lastPass = summary?.copy(tookMs = SystemClock.elapsedRealtime() - started)
            store.save()
            saveLog()
            val found = seen(out, local, syncer)
            val syncthing = local.tree.hasTopFolder(".stfolder")
            val judged = left.filterValues { it <= started }.keys
            val asked = judged.firstOrNull { store[it]?.question != null }
            left.keys.removeAll(judged)
            edit {
                withRecords(
                    found(it).copy(
                        status = Status.IDLE, trouble = null, lastChecked = store.lastChecked, lastPass = store.lastPass, syncthing = syncthing, tick = it.tick + 1,
                        ask = it.ask ?: asked,
                    ),
                )
            }
        } catch (e: Stopped) {
            store.save()
            saveLog()
            look(local, syncer, Status.NO_WIFI)
        } catch (e: UnreadableFolder) {
            Log.w(TAG, "pass stopped: $e")
            store.save()
            edit { withRecords(it.copy(status = Status.IDLE, trouble = Trouble.UNREADABLE, tick = it.tick + 1)) }
        } catch (e: CloudException) {
            Log.w(TAG, "pass stopped: $e", e)
            store.save()
            saveLog()
            edit {
                withRecords(
                    when (e.kind) {
                        CloudException.Kind.SIGNED_OUT -> it.copy(status = Status.IDLE, trouble = Trouble.SIGNED_OUT)
                        CloudException.Kind.FULL -> it.copy(status = Status.IDLE, trouble = Trouble.FULL)
                        CloudException.Kind.BUSY -> it.copy(status = Status.OFFLINE)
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
        } finally {
            if (state.value.queue.isNotEmpty() || state.value.queueTotal != 0) edit { it.copy(queue = emptyList(), queueTotal = 0) }
        }
    }

    /** The folder read without moving anything, for the marks and what waits: while sync may not run, or with checks set to manual. */
    private fun look(local: SafFolder, syncer: Syncer, status: Status) {
        val out = try {
            syncer.look(holds(local.tree), options())
        } catch (e: UnreadableFolder) {
            edit { withRecords(it.copy(status = Status.IDLE, trouble = Trouble.UNREADABLE, tick = it.tick + 1)) }
            return
        } catch (e: Exception) {
            null
        }
        val found = out?.let { seen(it, local, syncer) }
        edit { withRecords((found?.invoke(it) ?: it).copy(status = status, tick = it.tick + 1)) }
    }

    /** Takes in what [out] found, and gives back how it changes the state: what waits, the lists and the size on Drive. */
    private fun seen(out: Outcome, local: SafFolder, syncer: Syncer): (State) -> State {
        scanned = out.scan.byKey
        val read = syncer.known != null
        val plan = out.status
        if (read) remote = Remote(out.remote, plan.cloudOnly)
        val ignoreText = local.readText(SyncPaths.IGNORE_PATH).orEmpty()
        val rules = SyncIgnore(ignoreText)
        val ignoreLines = SyncIgnore.lines(ignoreText)
        ignoredFolders = if (rules.empty) emptySet() else out.scan.items.filter { it.folder && rules.ignored(it.path, true) }.mapTo(HashSet()) { SyncPaths.key(it.path) }
        val waiting = ArrayList<Waiting>()
        val behind = ArrayList<Waiting>()
        val far = out.remote.associateBy { SyncPaths.key(it.path) }
        fun shown(path: String) = SyncPaths.kind(path, false) == SyncPaths.Kind.DOCUMENT
        fun size(path: String) = scanned[SyncPaths.key(path)]?.size ?: -1L
        fun farSize(path: String) = far[SyncPaths.key(path)]?.size ?: -1L
        for (s in plan.steps) {
            when (s) {
                is Step.Upload, is Step.MoveThere -> if (shown(s.path)) waiting += Waiting(s.path, if (s is Step.Upload) size(s.path) else 0L, reasonOf(local.tree, s.path))
                is Step.DeleteThere -> if (shown(s.path)) waiting += Waiting(s.path, 0L, reasonOf(local.tree, s.path), delete = true)
                is Step.Download, is Step.Merge -> if (shown(s.path)) behind += Waiting(s.path, farSize(s.path), reasonOf(local.tree, s.path))
                is Step.MoveHere, is Step.DeleteHere -> if (shown(s.path)) behind += Waiting(s.path, 0L, reasonOf(local.tree, s.path))
                is Step.TrashHere -> if (s.folder || shown(s.path)) behind += Waiting(s.path, 0L, reasonOf(local.tree, s.path), delete = true)
                else -> Unit
            }
        }
        for (w in plan.waits) {
            if (!shown(w.path)) continue
            if (w.up) waiting += Waiting(w.path, size(w.path), reasonOf(local.tree, w.path)) else behind += Waiting(w.path, farSize(w.path), reasonOf(local.tree, w.path))
        }
        val sorted = waiting.distinctBy { SyncPaths.key(it.path) }.sortedBy { it.path.lowercase() }
        val pulls = behind.distinctBy { SyncPaths.key(it.path) }.sortedBy { it.path.lowercase() }
        val driveOnly = plan.cloudOnly.filter { shown(it.path) }.map { it.path }.sortedBy { it.lowercase() }
        val ignored = plan.ignored.sortedBy { it.lowercase() }
        val size = if (read) out.remote.filter { !it.folder }.sumOf { it.size } else -1L
        return { s ->
            s.copy(
                waiting = sorted, behind = if (read) pulls else emptyList(), driveOnly = if (read) driveOnly else s.driveOnly, ignored = ignored,
                ignoreLines = ignoreLines, notesSize = if (read) size else s.notesSize,
            )
        }
    }

    /** Why the note at [path], changed here, did not go up. */
    private fun reasonOf(tree: LocalTree, path: String): WaitReason {
        if (SyncPaths.key(path) in busyPaths) return WaitReason.QUEUED
        val uri = tree.uriOf(path) ?: return WaitReason.NEXT_CHECK
        if (isHeld(uri) || host?.busy(uri) == true) return WaitReason.OPEN
        if (SavingFiles.isSaving(uri)) return WaitReason.SAVING
        if (DocumentKind.ofName(SyncPaths.name(path)) == DocumentKind.PDF && PdfExports.isWaiting(uri)) return WaitReason.EXPORTING
        return WaitReason.NEXT_CHECK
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

    private fun holds(tree: LocalTree) = Holds(
        held = { heldPath(tree, it) },
        uploadDue = { path ->
            val key = tree.uriOf(path)?.let(PdfExports::keyOf)
            val since = key?.let { k -> maxOf(held[k] ?: 0L, lastSent[k] ?: 0L) } ?: 0L
            SystemClock.elapsedRealtime() - since >= SEND_OPEN_AFTER_MS
        },
    )

    private fun options() = Options(fetchAll = fetchAll, joining = !store.joined, trustEmpty = store.deletedHere)

    /** Whether the item at [path] may not be touched now: open, saving, exporting, or in a request of the user's. */
    private fun heldPath(tree: LocalTree, path: String): Boolean {
        if (SyncPaths.key(path) in busyPaths) return true
        val uri = tree.uriOf(path) ?: return false
        if (isHeld(uri) || SavingFiles.isSaving(uri)) return true
        if (DocumentKind.ofName(SyncPaths.name(path)) == DocumentKind.PDF && PdfExports.isWaiting(uri)) return true
        return host?.busy(uri) == true
    }

    /** What a pass tells as it goes: the queue, each transfer's progress, and the log. */
    private val events = object : SyncEvents {
        override fun planned(steps: List<Step>, scan: Folder.Scan) {
            val queue = steps.mapNotNull { s ->
                when (s) {
                    is Step.Upload -> Queued(s.path, true, scan.byKey[SyncPaths.key(s.path)]?.size ?: -1L)
                    is Step.Download -> Queued(s.path, false, s.remote.size)
                    else -> null
                }
            }
            if (queue.isNotEmpty()) edit { it.copy(queue = queue, queueTotal = queue.size) }
        }

        override fun progress(path: String, up: Boolean, done: Long, total: Long) = transfer(path, up, done, total)

        override fun finished(path: String, up: Boolean, bytes: Long) {
            if (up && bytes >= 0L) local?.tree?.uriOf(path)?.let { lastSent[PdfExports.keyOf(it)] = SystemClock.elapsedRealtime() }
            transferDone(path, if (up) bytes else -1L)
        }

        override fun logged(kind: LogKind, path: String, detail: String, device: String) = SyncEngine.logged(kind, path, detail, device)
    }

    private fun workDir(): File = File(app.cacheDir, "sync").apply { mkdirs() }

    private fun deviceName(): String =
        runCatching { android.provider.Settings.Global.getString(app.contentResolver, android.provider.Settings.Global.DEVICE_NAME) }.getOrNull()
            ?.takeIf { it.isNotBlank() } ?: Build.MODEL

    // --- what the user asks for ---

    /** Downloads the cloud-only note at [path]; [done] gets its uri on the main thread, or null when it could not be fetched. */
    fun fetch(path: String, done: (String?) -> Unit) {
        if (!connected || remote?.byPath?.get(SyncPaths.key(path)) == null) return done(null)
        busyPaths += SyncPaths.key(path)
        submit(demand) {
            val uri = try {
                val local = folder()
                if (local == null || !online() || syncer?.fetch(path) != true) null else local.tree.uriOf(path)
            } catch (e: Exception) {
                Log.w(TAG, "fetch failed", e)
                null
            } finally {
                busyPaths -= SyncPaths.key(path)
            }
            saveLog()
            refreshed()
            main.post { done(uri) }
        }
    }

    /** Whether a device is online now, for a tap on a cloud-only note to say so instead of spinning. */
    fun isOnline(): Boolean = ready && online()

    /** Answers the question on [path]: the answer is the go-ahead, so it acts at once, in every mode. */
    fun answer(path: String, a: Answer, done: (Boolean) -> Unit = {}) {
        if (store[path]?.question == null) return done(false)
        busyPaths += SyncPaths.key(path)
        if (state.value.ask == path) edit { it.copy(ask = null) }
        submit(demand) {
            val ok = try {
                runner()?.answer(path, a) == true
            } catch (e: Exception) {
                Log.w(TAG, "answer failed", e)
                false
            } finally {
                busyPaths -= SyncPaths.key(path)
            }
            saveLog()
            refreshed()
            main.post { done(ok) }
        }
    }

    /** Fetches the other device's version of the note at [path] into a private file for Compare; [done] gets it, or null. */
    fun compare(path: String, done: (File?) -> Unit) {
        val r = store[path]
        if (!connected || r == null) return done(null)
        submit(demand) {
            val file = runCatching {
                val dir = File(app.cacheDir, "sync-compare").apply { deleteRecursively(); mkdirs() }
                val out = File(dir, SyncPaths.fromDevice(SyncPaths.name(path), r.theirDevice.ifEmpty { "Drive" }, emptySet()))
                if (runner()?.theirs(path, out) == true) out else null
            }.getOrNull()
            main.post { done(file) }
        }
    }

    /** Deletes a cloud-only note from Drive for good, on every device, keeping a copy in this device's Trash. */
    fun deleteCloudOnly(path: String, done: (Boolean) -> Unit = {}) {
        if (!connected || remote?.byPath?.get(SyncPaths.key(path)) == null) return done(false)
        submit(demand) {
            val ok = runCatching { runner()?.deleteCloudOnly(path) == true }.getOrDefault(false)
            saveLog()
            refreshed()
            main.post { done(ok) }
        }
    }

    /** Don't sync ([on]) or Sync again, for the note or folder at [path], or with none the top folder: the ignore file says so, and the next check acts on it. */
    fun ignore(path: String, folder: Boolean, on: Boolean, done: (Boolean) -> Unit = {}) {
        if (!connected) return done(false)
        submit(demand) {
            val ok = runCatching { runner()?.ignore(path, folder, on) == true }.getOrDefault(false)
            saveLog()
            val l = local
            val r = syncer
            if (ok && l != null && r != null) look(l, r, state.value.status)
            main.post { done(ok) }
            if (ok && interval > 0) check()
        }
    }

    /** Sync starts over in the folder the explorer browses now, matching what is there with Drive by content: at once, or with checks set to manual at the next Sync. */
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

    /** The state again from the records, after a request of the user's changed them. */
    private fun refreshed() {
        store.save()
        edit { withRecords(it.copy(tick = it.tick + 1)) }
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
        if (ignoredAt(path)) return Mark.IGNORED
        if (folder) {
            if (SyncPaths.kind(path, true) != SyncPaths.Kind.FOLDER) return Mark.NONE
            val own = if (key in syncedFolders) Mark.SYNCED else Mark.NONE
            var inside = rolled[key]
            for (t in s.transfers.values) if (SyncPaths.within(t.path, path)) inside = SyncMarks.worse(inside, if (t.up) Mark.SENDING else Mark.FETCHING)
            indexOf(s.queue).inside(key)?.let { inside = SyncMarks.worse(inside, it) }
            return SyncMarks.folder(own, inside)
        }
        s.transfers[key]?.let { return if (it.up) Mark.SENDING else Mark.FETCHING }
        if (SyncPaths.kind(path, false) != SyncPaths.Kind.DOCUMENT) return Mark.NONE
        val r = store[path]
        if (r?.question != null) return Mark.PROBLEM
        if (key in ignoredKeys.of(s.ignored)) return Mark.IGNORED
        indexOf(s.queue)[key]?.let { return if (it.up) Mark.WAITING else Mark.BEHIND }
        if (key in waitingKeys.of(s.waiting)) return Mark.WAITING
        val l = scanned[key]
        val changed = r == null || r.id.isEmpty() ||
            if (size >= 0L && modified > 0L) r.size != size || r.modified != modified else l != null && (l.size != r.size || l.modified != r.modified)
        if (changed) return Mark.WAITING
        if (key in behindKeys.of(s.behind)) return Mark.BEHIND
        return Mark.SYNCED
    }

    /** Whether the ignore file keeps the folder at [path], or one above it, out of sync, as the last look found. */
    fun ignoredAt(path: String): Boolean {
        val folders = ignoredFolders
        if (folders.isEmpty()) return false
        return SyncPaths.key(path) in folders || SyncPaths.ancestors(path).any { SyncPaths.key(it) in folders }
    }

    /** Whether the document or folder at [uri] has its own line in the ignore file: its Don't sync toggle. */
    fun ownIgnore(uri: String, folder: Boolean): Boolean {
        if (!connected) return false
        val path = tree()?.pathOf(uri)?.takeIf { it.isNotEmpty() } ?: return false
        return SyncIgnore.lineFor(path, folder) in state.value.ignoreLines
    }

    /** Whether the note at [path] is one the ignore file keeps out, itself or by a folder above it. */
    fun ignoredNote(path: String): Boolean = ignoredAt(path) || SyncPaths.key(path) in ignoredKeys.of(state.value.ignored)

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

    /** Whether [path] is synced, with a copy on Drive. */
    fun recorded(path: String): Boolean = ready && store[path]?.id?.isNotEmpty() == true

    /** How far the transfer of the note at [path] has got, from 0 to 1, or null with none running. */
    fun progressAt(path: String): Float? = state.value.transfers[SyncPaths.key(path)]?.fraction

    /** Where the document at [uri] lies in the synced folder; null outside it. */
    fun pathOf(uri: String): String? = tree()?.pathOf(uri)

    /** The document at [path] in the synced folder. IO. */
    fun uriOf(path: String): String? = tree()?.uriOf(path)

    /** Notes on Drive in [folder] that are not here, and the folders holding such notes deeper: the explorer shows them dimmed. [here] holds the folder's names, lowercased. */
    fun cloudOnly(folder: String, here: Set<String>): List<RemoteItem> {
        if (!connected || state.value.trouble == Trouble.OTHER_FOLDER) return emptyList()
        val rem = remote ?: return emptyList()
        val k = SyncPaths.key(folder)
        val folders = rem.foldersIn[k].orEmpty().filter { SyncPaths.name(it.path).lowercase() !in here }
        return folders + rem.notesIn[k].orEmpty().filter { d -> SyncPaths.name(d.path).lowercase() !in here && store[d.path] == null }
    }

    /** The cover Drive keeps for the cloud-only note at [path], as image bytes, or null. IO. */
    fun cover(path: String): ByteArray? {
        val rem = remote ?: return null
        val d = rem.byPath[SyncPaths.key(path)] ?: return null
        val dir = File(app.noBackupFilesDir, "sync/covers").apply { mkdirs() }
        val file = File(dir, "${d.id}-${d.revision.ifEmpty { d.modified.toString() }}.img")
        if (file.exists()) return runCatching { file.readBytes() }.getOrNull()
        val link = cloud.thumbnailLink(d.id) ?: return null
        val bytes = cloud.thumbnail(link) ?: return null
        dir.listFiles()?.filter { it.name.startsWith("${d.id}-") }?.forEach { it.delete() }
        runCatching { file.writeBytes(bytes) }
        return bytes
    }

    // --- told by the explorer ---

    /** The explorer moved or renamed what was at [oldUri] to [newUri]: sync finds the rename by content; into Trash or out of the folder, it is a delete. */
    fun localMoved(oldUri: String, newUri: String) {
        if (!connected) return
        val tree = tree() ?: return
        val from = tree.pathOf(oldUri) ?: return
        tree.forget(from)
        val to = tree.pathOf(newUri)
        if (to == null || SyncPaths.kind(to, true) == SyncPaths.Kind.OTHER && SyncPaths.kind(to, false) == SyncPaths.Kind.OTHER) deletedHere()
        if (foreground) checkSoon(SETTLE_MS)
    }

    /** The explorer deleted what was at [uri] for good. */
    fun localDeleted(uri: String) {
        if (!connected) return
        val tree = tree() ?: return
        val path = tree.pathOf(uri) ?: return
        tree.forget(path)
        deletedHere()
        if (foreground) checkSoon(SETTLE_MS)
    }

    /** The explorer took notes away: a top folder the next pass finds empty is believed. */
    private fun deletedHere() {
        deletes.incrementAndGet()
        if (store.deletedHere) return
        store.deletedHere = true
        submit(demand) { store.save() }
    }

    /** The explorer's folder changed: sync waits for the user unless it is the folder it was set up in. */
    fun rootChanged() {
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

    /** The keys of one of the state's lists, worked out once for each list. */
    private class Keys<T>(private val pathOf: (T) -> String) {
        @Volatile private var cached: Pair<List<T>, Set<String>> = emptyList<T>() to emptySet()

        fun of(list: List<T>): Set<String> {
            val c = cached
            if (c.first === list) return c.second
            return list.mapTo(HashSet()) { SyncPaths.key(pathOf(it)) }.also { cached = list to it }
        }
    }

    private val waitingKeys = Keys<Waiting> { it.path }
    private val behindKeys = Keys<Waiting> { it.path }
    private val ignoredKeys = Keys<String> { it }

    /** [s] with the questions and what is level that the records hold now, and each folder's most pressing state. */
    private fun withRecords(s: State): State {
        if (!ready) return s
        val all = store.all()
        val pressing = HashMap<String, Mark>()
        for (b in s.behind) pressing[b.path] = Mark.BEHIND
        for (w in s.waiting) pressing[w.path] = Mark.WAITING
        for (r in all) if (r.question != null) pressing[r.path] = Mark.PROBLEM
        rolled = SyncMarks.rollUp(pressing)
        val waiting = waitingKeys.of(s.waiting)
        val newer = behindKeys.of(s.behind)
        val ignored = ignoredKeys.of(s.ignored)
        val here = scanned
        val synced = all.filter { r ->
            val k = SyncPaths.key(r.path)
            r.question == null && r.id.isNotEmpty() && SyncPaths.kind(r.path, false) == SyncPaths.Kind.DOCUMENT &&
                k in here && k !in waiting && k !in newer && k !in ignored
        }.map { it.path }.sortedBy { it.lowercase() }
        val folders = HashSet<String>()
        for (p in synced) for (a in SyncPaths.ancestors(p)) folders += SyncPaths.key(a)
        syncedFolders = folders
        return s.copy(
            questions = all.filter { it.question != null }.sortedBy { it.path.lowercase() },
            synced = synced,
            lastChecked = store.lastChecked,
        )
    }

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
                behind = if (sent < 0L) it.behind.without(key) { b -> b.path } else it.behind,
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
