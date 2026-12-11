package com.xnotes.sync

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest

/**
 * The ledger: this device's private memory of the last successful sync, one JSON file per
 * library under `filesDir/sync/`. It is the third set [SyncPlanner] decides from, and the only
 * place the Drive file id of a note is remembered, because a note carries no identity of its
 * own and Drive happily holds two files of one name.
 *
 * It is written the way `JsonStore` writes settings — a whole new file beside the old, then a
 * rename — but it is read nothing like settings. `JsonStore` answers a missing or damaged file
 * with an empty object, which is right for preferences and wrong here: an empty ledger is not
 * a neutral answer, it is the claim that nothing was ever synced. Believed, it disarms the
 * planner's mass-deletion guard (the guard keys off how much the ledger holds), loses every
 * Drive file id, brings deleted notes back as new ones, and turns every note both sides hold
 * into a both-new conflict. So a ledger that is present but not wholly trustworthy — torn,
 * truncated, of a version this build does not know, belonging to another library, holding a
 * path twice or a hash that is not a hash — is [LedgerLoad.Corrupt], and the caller stops and
 * says so. Nothing here repairs, resets or overwrites it; starting over is a decision for the
 * user, taken with both sides in view, never a fallback in a reader.
 *
 * A failed write is likewise thrown rather than swallowed: an executor that believes the
 * ledger advanced when it did not will decide the next sync from a past that never happened.
 */

/**
 * Which library a ledger belongs to. Change any part and it is another library with another
 * file: another account's Drive, another notes folder, another Drive folder.
 *
 * [account] and [driveRootId] are null until Drive is connected. That is a library of its own
 * rather than a placeholder for the connected one, so a dry run before connecting can keep its
 * hash cache without a later real sync ever mistaking those entries for agreed history — the
 * connected key simply names a different file. [localRoot] is the SAF tree URI exactly as
 * granted; two spellings of one folder get two ledgers, which costs a re-hash and risks
 * nothing, where guessing they are the same could merge two libraries.
 */
data class SyncLedgerKey(
    val account: String?,
    val localRoot: String,
    val driveRootId: String?,
) {
    init {
        require(localRoot.isNotEmpty()) { "a ledger needs a notes folder" }
        require(account == null || account.isNotEmpty()) { "an account is present or it is not" }
        require(driveRootId == null || driveRootId.isNotEmpty()) { "a Drive folder is present or it is not" }
    }

    /**
     * The file this library's ledger lives in: a digest of the three parts, because a tree URI
     * is not a filename and an account address need not be one either. Each part is fed in
     * with its presence and its length, so no two keys can spell the same stream — an absent
     * account is not an empty one, and a boundary cannot be moved between neighbouring parts.
     * The parts themselves are also written inside the file and checked on the way back in, so
     * the name is an address, never the proof.
     */
    val fileName: String
        get() {
            val digest = MessageDigest.getInstance("SHA-256")
            for (part in listOf(account, localRoot, driveRootId)) {
                if (part == null) {
                    digest.update(0.toByte())
                } else {
                    val bytes = part.toByteArray(Charsets.UTF_8)
                    digest.update(1.toByte())
                    digest.update("${bytes.size}:".toByteArray(Charsets.UTF_8))
                    digest.update(bytes)
                }
            }
            return "ledger-" + digest.digest().joinToString("") { "%02x".format(it) } + ".json"
        }
}

/** What the last successful sync agreed for one file: which Drive file it is, and its bytes then. */
data class AgreedEntry(val driveId: String, val hash: String, val size: Long)

/**
 * The hash of a local file as it was last read, with the size and modified time it was read at.
 * Reused only while a scan reports both exactly again (see `reusableHash`); it saves re-reading
 * a library of large PDFs to learn that nothing moved, and it asserts nothing about Drive.
 */
data class HashCacheEntry(val size: Long, val modified: Long, val hash: String)

/**
 * One path the ledger knows. [agreed] is there only once a sync actually settled the file —
 * never invented to have somewhere to hang a cache, because an invented agreement is what
 * lets a later deletion travel. A file that has only ever been scanned carries [cache] alone,
 * and a file deleted here since the last sync keeps [agreed] alone, which is precisely how
 * the planner hears about the deletion.
 */
data class LedgerEntry(
    val path: String,
    val agreed: AgreedEntry? = null,
    val cache: HashCacheEntry? = null,
) {
    /** This path as the planner's third set wants it, or null if no sync ever settled it. */
    fun toBaseEntry(): BaseEntry? = agreed?.let { BaseEntry(path, it.driveId, it.hash, it.size) }
}

/** The planner's third set: only the paths a sync settled, caches left behind. */
fun List<LedgerEntry>.baseEntries(): List<BaseEntry> = mapNotNull { it.toBaseEntry() }

/** The hash cache a scan may draw on, by path. */
fun List<LedgerEntry>.hashCache(): Map<String, HashCacheEntry> =
    mapNotNull { entry -> entry.cache?.let { entry.path to it } }.toMap()

/** What reading a ledger found. Missing and empty are different answers, and so are empty and damaged. */
sealed interface LedgerLoad {
    /** No file: this library has never been synced or scanned on this device. */
    data object Missing : LedgerLoad

    data class Loaded(val entries: List<LedgerEntry>) : LedgerLoad

    /**
     * A file is there and cannot be believed whole. [reason] is for the user to be shown, not
     * just logged: sync stops here, and the file is left exactly as found.
     */
    data class Corrupt(val reason: String) : LedgerLoad
}

/**
 * One library's ledger file. [dir] is `filesDir/sync/` in the app and a plain directory in a
 * test, which is why nothing here knows about Android.
 */
class SyncLedger(private val dir: File, val key: SyncLedgerKey) {

    val file: File get() = File(dir, key.fileName)

    fun load(): LedgerLoad {
        val target = file
        if (!target.exists()) return LedgerLoad.Missing
        val text = try {
            target.readText(Charsets.UTF_8)
        } catch (e: Exception) {
            return LedgerLoad.Corrupt("the sync ledger could not be read (${e.message ?: e.javaClass.simpleName})")
        }
        return try {
            LedgerLoad.Loaded(decode(JSONObject(text)))
        } catch (e: Damaged) {
            LedgerLoad.Corrupt(e.message ?: "the sync ledger is damaged")
        } catch (e: JSONException) {
            LedgerLoad.Corrupt("the sync ledger is not readable JSON (${e.message})")
        } catch (e: IllegalArgumentException) {
            // The library named inside is not one that can exist, an empty account say.
            LedgerLoad.Corrupt("the sync ledger names no library that can exist (${e.message})")
        }
    }

    /**
     * Replace the ledger with [entries], whole: written beside the old file, flushed to the
     * device, then renamed over it, so a crash leaves the old ledger or the new one and never
     * half of either. Unlike `JsonStore` there is no delete-then-rename fallback — that window
     * is where a library's history goes missing — and a failure is thrown for the caller to
     * reckon with. Callers holding a [LedgerLoad.Corrupt] must not call this at all.
     */
    @Throws(IOException::class)
    fun save(entries: List<LedgerEntry>) {
        dir.mkdirs()
        val target = file
        val tmp = File(dir, "${target.name}.tmp")
        try {
            FileOutputStream(tmp).use { out ->
                out.write(encode(entries).toString().toByteArray(Charsets.UTF_8))
                out.flush()
                out.fd.sync()
            }
            if (!tmp.renameTo(target)) throw IOException("could not put the sync ledger in place")
        } catch (e: Exception) {
            tmp.delete()
            if (e is IOException) throw e
            throw IOException("could not write the sync ledger", e)
        }
    }

    private fun encode(entries: List<LedgerEntry>): JSONObject {
        val list = JSONArray()
        // Sorted so two saves of one library differ only where the library did.
        for (entry in entries.sortedBy { it.path }) {
            val obj = JSONObject().put("path", entry.path)
            entry.agreed?.let {
                obj.put("drive_id", it.driveId).put("hash", it.hash).put("size", it.size)
            }
            entry.cache?.let {
                obj.put("cache", JSONObject().put("size", it.size).put("modified", it.modified).put("hash", it.hash))
            }
            list.put(obj)
        }
        return JSONObject()
            .put("version", VERSION)
            .put("account", key.account ?: JSONObject.NULL)
            .put("local_root", key.localRoot)
            .put("drive_root_id", key.driveRootId ?: JSONObject.NULL)
            .put("entries", list)
    }

    private fun decode(root: JSONObject): List<LedgerEntry> {
        val version = root.optInt("version", -1)
        if (version != VERSION) throw Damaged("the sync ledger is version $version, and this build reads $VERSION")
        // The filename found this file; the parts inside say whether it is this library's.
        val held = SyncLedgerKey(
            account = root.optionalString("account"),
            localRoot = root.requiredString("local_root"),
            driveRootId = root.optionalString("drive_root_id"),
        )
        if (held != key) throw Damaged("the sync ledger on disk belongs to another library")
        val list = root.optJSONArray("entries") ?: throw Damaged("the sync ledger holds no entries list")
        val entries = ArrayList<LedgerEntry>(list.length())
        val seen = HashSet<String>()
        for (i in 0 until list.length()) {
            val obj = list.optJSONObject(i) ?: throw Damaged("sync ledger entry $i is not an object")
            val path = obj.requiredString("path")
            // A path sync would never touch, or one held twice, means the file was not written
            // by a sync that can be trusted to have meant the rest of it either. If the rules
            // for what syncs ever change, that is a version bump, not a quiet re-reading.
            if (!isSyncablePath(path)) throw Damaged("the sync ledger holds a path sync does not touch: $path")
            if (!seen.add(path)) throw Damaged("the sync ledger holds $path twice")
            val entry = LedgerEntry(path, agreed = decodeAgreed(obj, path), cache = decodeCache(obj, path))
            if (entry.agreed == null && entry.cache == null) throw Damaged("the sync ledger remembers nothing about $path")
            entries.add(entry)
        }
        return entries
    }

    /** An agreement is a Drive id, a hash and a size together, or it is not there at all. */
    private fun decodeAgreed(obj: JSONObject, path: String): AgreedEntry? {
        val present = listOf("drive_id", "hash", "size").filter { obj.has(it) && !obj.isNull(it) }
        if (present.isEmpty()) return null
        if (present.size != 3) throw Damaged("the sync ledger's agreement for $path is incomplete")
        val driveId = obj.requiredString("drive_id")
        if (driveId.isEmpty()) throw Damaged("the sync ledger holds no Drive file for $path")
        return AgreedEntry(driveId, obj.requiredHash("hash", path), obj.requiredCount("size", path))
    }

    private fun decodeCache(obj: JSONObject, path: String): HashCacheEntry? {
        if (!obj.has("cache") || obj.isNull("cache")) return null
        val cache = obj.optJSONObject("cache") ?: throw Damaged("the sync ledger's hash cache for $path is not an object")
        val modified = cache.requiredCount("modified", path)
        // A cache with no modified time could only ever be matched on size alone, and an edit
        // that keeps a note's size is an ordinary edit. Scans never write one; one found here
        // was not written by a scan.
        if (modified <= 0L) throw Damaged("the sync ledger's hash cache for $path has no modified time")
        return HashCacheEntry(cache.requiredCount("size", path), modified, cache.requiredHash("hash", path))
    }

    /** A ledger that parsed as JSON and still cannot be believed. */
    private class Damaged(message: String) : Exception(message)

    private fun JSONObject.requiredString(name: String): String {
        if (!has(name) || isNull(name)) throw Damaged("the sync ledger is missing \"$name\"")
        return optString(name, "").also {
            if (opt(name) !is String) throw Damaged("the sync ledger's \"$name\" is not text")
        }
    }

    /** Text, or null where the file says null. An absent part is damage, not an absent account. */
    private fun JSONObject.optionalString(name: String): String? {
        if (!has(name)) throw Damaged("the sync ledger is missing \"$name\"")
        return if (isNull(name)) null else requiredString(name)
    }

    private fun JSONObject.requiredCount(name: String, path: String): Long {
        val value = opt(name)
        // org.json hands back an Int, a Long or a Double by how the number was spelled; a size
        // with a fraction in it, or one spelled as text, is not a size this build wrote.
        val count = when (value) {
            is Int -> value.toLong()
            is Long -> value
            else -> throw Damaged("the sync ledger's \"$name\" for $path is not a whole number")
        }
        if (count < 0L) throw Damaged("the sync ledger's \"$name\" for $path is negative")
        return count
    }

    private fun JSONObject.requiredHash(name: String, path: String): String {
        val hash = requiredString(name)
        if (hash.length != 32 || hash.any { it !in '0'..'9' && it !in 'a'..'f' }) {
            throw Damaged("the sync ledger's hash for $path is not an MD5")
        }
        return hash
    }

    companion object {
        const val VERSION = 1
    }
}
