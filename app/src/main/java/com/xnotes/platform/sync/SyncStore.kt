package com.xnotes.platform.sync

import com.xnotes.core.sync.LogEntry
import com.xnotes.core.sync.LogKind
import com.xnotes.core.sync.PassSummary
import com.xnotes.core.sync.Question
import com.xnotes.core.sync.SyncPaths
import com.xnotes.core.sync.SyncRecord
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * What sync keeps on this device: the account, and what it last agreed with Drive about each path.
 * It lives in storage Android's backup leaves out. A copy restored on another device would pass off
 * notes that device never had as synced, and the first pass there would delete them from Drive.
 */
class SyncStore(private val dir: File) {

    class Account(val refresh: String, val email: String, val name: String)

    @Volatile var account: Account? = null
        private set

    /** The explorer folder the records belong to, as its tree uri. */
    @Volatile var root: String? = null

    /** The "xnotes" folder on Drive everything syncs under. */
    @Volatile var appFolder: String? = null

    /** Where Drive's change list was last read up to. */
    @Volatile var pageToken: String? = null

    /** Whether this device has finished its first pass with Drive. */
    @Volatile var settled = false

    @Volatile var lastChecked = 0L

    /** What the last check did. */
    @Volatile var lastPass: PassSummary? = null

    /** Drive's storage, in bytes, as last read; -1 unknown. */
    @Volatile var driveUsed = -1L
    @Volatile var driveLimit = -1L

    private val records = LinkedHashMap<String, SyncRecord>()

    /** Held while a file is written, so saves land in the order they were taken. Taken before the store's own lock. */
    private val writing = Any()

    fun load() = synchronized(this) {
        records.clear()
        account = runCatching {
            val o = JSONObject(File(dir, ACCOUNT).readText())
            Account(o.getString("refresh"), o.optString("email"), o.optString("name"))
        }.getOrNull()
        val o = runCatching { JSONObject(File(dir, STATE).readText()) }.getOrNull() ?: return@synchronized
        root = o.optString("root").ifEmpty { null }
        appFolder = o.optString("appFolder").ifEmpty { null }
        pageToken = o.optString("pageToken").ifEmpty { null }
        settled = o.optBoolean("settled", false)
        lastChecked = o.optLong("lastChecked", 0L)
        lastPass = o.optJSONObject("lastPass")?.let { p ->
            PassSummary(p.optLong("at"), p.optLong("took"), p.optInt("up"), p.optInt("down"), p.optInt("moved"), p.optInt("removed"), p.optInt("asked"))
        }
        driveUsed = o.optLong("driveUsed", -1L)
        driveLimit = o.optLong("driveLimit", -1L)
        val a = o.optJSONArray("records") ?: JSONArray()
        for (i in 0 until a.length()) {
            val r = a.optJSONObject(i)?.let(::recordOf) ?: continue
            records[SyncPaths.key(r.path)] = r
        }
    }

    fun setAccount(a: Account?) = synchronized(this) {
        account = a
        val f = File(dir, ACCOUNT)
        if (a == null) {
            f.delete()
        } else {
            write(f, JSONObject().put("refresh", a.refresh).put("email", a.email).put("name", a.name))
        }
    }

    // --- records ---

    fun all(): List<SyncRecord> = synchronized(this) { records.values.toList() }

    operator fun get(path: String): SyncRecord? = synchronized(this) { records[SyncPaths.key(path)] }

    fun put(r: SyncRecord) = synchronized(this) { records[SyncPaths.key(r.path)] = r }

    fun remove(path: String) = synchronized(this) { records.remove(SyncPaths.key(path)) }

    /** Drops [path] and everything recorded under it. */
    fun removeWithin(path: String) = synchronized(this) {
        records.keys.removeAll { k -> SyncPaths.within(k, path) }
    }

    /** Every record at or under [from] now lives at the same place under [to] here. */
    fun moveWithin(from: String, to: String, remoteToo: Boolean) = synchronized(this) {
        val moved = records.values.mapNotNull { r ->
            val p = SyncPaths.moved(r.path, from, to) ?: return@mapNotNull null
            r to r.copy(path = p, remotePath = if (remoteToo) (SyncPaths.moved(r.remotePath, from, to) ?: r.remotePath) else r.remotePath)
        }
        for ((old, _) in moved) records.remove(SyncPaths.key(old.path))
        for ((_, new) in moved) records[SyncPaths.key(new.path)] = new
    }

    /** Drive's copies of everything recorded at or under [from] on Drive are now under [to] there. */
    fun moveRemoteWithin(from: String, to: String) = synchronized(this) {
        for ((k, r) in records.entries.toList()) {
            val p = SyncPaths.moved(r.remotePath, from, to) ?: continue
            records[k] = r.copy(remotePath = p)
        }
    }

    /** Forgets every record, for a folder sync starts over in. */
    fun clearRecords() = synchronized(this) {
        records.clear()
        pageToken = null
        settled = false
    }

    /** Forgets everything but leaves the files alone, as Disconnect does. */
    fun clearAll() = synchronized(writing) {
        synchronized(this) {
            records.clear()
            root = null
            appFolder = null
            pageToken = null
            settled = false
            lastChecked = 0L
            lastPass = null
            driveUsed = -1L
            driveLimit = -1L
            setAccount(null)
            File(dir, STATE).delete()
            File(dir, LOG).delete()
        }
    }

    fun save() = synchronized(writing) {
        // Copied under the lock and written outside it, so a tile reading a record never waits on the disk.
        val (rows, head) = synchronized(this) {
            records.values.toList() to JSONObject()
                .put("version", 1)
                .put("root", root ?: "")
                .put("appFolder", appFolder ?: "")
                .put("pageToken", pageToken ?: "")
                .put("settled", settled)
                .put("lastChecked", lastChecked)
                .put("driveUsed", driveUsed)
                .put("driveLimit", driveLimit)
                .apply {
                    lastPass?.let { p ->
                        put(
                            "lastPass",
                            JSONObject().put("at", p.at).put("took", p.tookMs).put("up", p.up).put("down", p.down)
                                .put("moved", p.moved).put("removed", p.removed).put("asked", p.asked),
                        )
                    }
                }
        }
        val a = JSONArray()
        for (r in rows) a.put(jsonOf(r))
        write(File(dir, STATE), head.put("records", a))
    }

    /** The log as last saved, newest first. */
    fun loadLog(): List<LogEntry> {
        val a = runCatching { JSONArray(File(dir, LOG).readText()) }.getOrNull() ?: return emptyList()
        val out = ArrayList<LogEntry>(a.length())
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i) ?: continue
            val kind = runCatching { LogKind.valueOf(o.optString("kind")) }.getOrNull() ?: continue
            out += LogEntry(o.optLong("at"), kind, o.optString("path"), o.optString("detail"), o.optString("device"))
        }
        return out
    }

    fun saveLog(lines: List<LogEntry>) = synchronized(writing) {
        val a = JSONArray()
        for (e in lines) {
            a.put(
                JSONObject().put("at", e.at).put("kind", e.kind.name).put("path", e.path).apply {
                    if (e.detail.isNotEmpty()) put("detail", e.detail)
                    if (e.device.isNotEmpty()) put("device", e.device)
                },
            )
        }
        runCatching {
            dir.mkdirs()
            val tmp = File(dir, "$LOG.tmp")
            tmp.writeText(a.toString(), Charsets.UTF_8)
            if (!tmp.renameTo(File(dir, LOG))) {
                File(dir, LOG).delete()
                tmp.renameTo(File(dir, LOG))
            }
        }
    }

    private fun write(f: File, o: JSONObject) {
        runCatching {
            dir.mkdirs()
            val tmp = File(dir, "${f.name}.tmp")
            tmp.writeText(o.toString(), Charsets.UTF_8)
            if (!tmp.renameTo(f)) {
                f.delete()
                tmp.renameTo(f)
            }
        }
    }

    private fun jsonOf(r: SyncRecord): JSONObject = JSONObject()
        .put("path", r.path)
        .put("id", r.id)
        .apply {
            if (r.remotePath != r.path) put("remotePath", r.remotePath)
            if (r.folder) put("folder", true)
            if (r.revision.isNotEmpty()) put("rev", r.revision)
            if (r.md5.isNotEmpty()) put("md5", r.md5)
            if (r.size >= 0) put("size", r.size)
            if (r.modified >= 0) put("modified", r.modified)
            if (r.localOnly) put("localOnly", true)
            if (r.deleted) put("deleted", true)
            r.question?.let { put("question", it.name) }
            if (r.theirRevision.isNotEmpty()) put("theirRev", r.theirRevision)
            if (r.theirDevice.isNotEmpty()) put("theirDevice", r.theirDevice)
            r.base?.let { put("base", it) }
        }

    private fun recordOf(o: JSONObject): SyncRecord? {
        val path = o.optString("path").ifEmpty { return null }
        return SyncRecord(
            path = path,
            id = o.optString("id"),
            remotePath = o.optString("remotePath").ifEmpty { path },
            folder = o.optBoolean("folder", false),
            revision = o.optString("rev"),
            md5 = o.optString("md5"),
            size = o.optLong("size", -1L),
            modified = o.optLong("modified", -1L),
            localOnly = o.optBoolean("localOnly", false),
            deleted = o.optBoolean("deleted", false),
            question = o.optString("question").ifEmpty { null }?.let { q -> runCatching { Question.valueOf(q) }.getOrNull() },
            theirRevision = o.optString("theirRev"),
            theirDevice = o.optString("theirDevice"),
            base = if (o.has("base")) o.optString("base") else null,
        )
    }

    private companion object {
        const val ACCOUNT = "account.json"
        const val STATE = "state.json"
        const val LOG = "log.json"
    }
}
