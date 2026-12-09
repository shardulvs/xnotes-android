package com.xnotes.platform

import com.xnotes.core.lock.CredentialDigest
import com.xnotes.core.lock.LockConfig
import com.xnotes.core.lock.LockCrypto
import com.xnotes.core.lock.LockEntry
import com.xnotes.core.lock.LockKind
import com.xnotes.core.lock.LockPolicyMode
import com.xnotes.core.lock.LockRegistry
import org.json.JSONArray
import org.json.JSONObject

/**
 * Persists lock credentials, lock policy, and protected document/folder keys in an isolated
 * `noBackupFilesDir` JSON store. Fails closed if an existing store is corrupt and commits
 * changes only after atomic persistence succeeds.
 */
class LockStore(private val store: JsonStore) {

    @Volatile
    var isCorrupt: Boolean = false
        private set

    private var current: LockConfig = loadInitial()

    private fun loadInitial(): LockConfig = when (val res = store.readResult()) {
        JsonStore.ReadResult.Missing -> LockConfig()
        is JsonStore.ReadResult.Ok -> runCatching { readConfig(res.json) }.getOrElse {
            isCorrupt = true
            LockConfig()
        }
        JsonStore.ReadResult.Corrupt -> {
            isCorrupt = true
            LockConfig()
        }
    }

    @Synchronized
    fun snapshot(): LockConfig = current

    @Synchronized
    fun configureInitial(
        common: CredentialDigest,
        master: CredentialDigest?,
        biometricEnabled: Boolean,
    ): Boolean = commit(
        current.copy(
            mode = LockPolicyMode.COMMON_ONLY,
            common = common,
            master = master,
            biometricEnabled = biometricEnabled,
        ),
    )

    @Synchronized
    fun setCommon(digest: CredentialDigest): Boolean = commit(current.copy(common = digest))

    @Synchronized
    fun setMaster(digest: CredentialDigest?): Boolean = commit(current.copy(master = digest))

    @Synchronized
    fun setMode(mode: LockPolicyMode): Boolean = commit(current.copy(mode = mode))

    @Synchronized
    fun setBiometricEnabled(enabled: Boolean): Boolean = commit(current.copy(biometricEnabled = enabled))

    @Synchronized
    fun setRelockTimeoutSec(seconds: Int): Boolean = commit(current.copy(relockTimeoutSec = seconds))

    @Synchronized
    fun setHideInRecents(enabled: Boolean): Boolean = commit(current.copy(hideInRecents = enabled))

    @Synchronized
    fun recordThrottle(
        failedAttempts: Int,
        lockoutUntilWallMs: Long,
        lockoutUntilElapsedMs: Long = 0L,
        lockoutElapsedAnchorMs: Long = 0L,
    ): Boolean {
        val next = current.copy(
            failedAttempts = failedAttempts,
            lockoutUntilWallMs = lockoutUntilWallMs,
            lockoutUntilElapsedMs = lockoutUntilElapsedMs,
            lockoutElapsedAnchorMs = lockoutElapsedAnchorMs,
        )
        return commit(next)
    }

    @Synchronized
    fun protectKey(key: String, custom: CredentialDigest? = null): Boolean {
        val next = LinkedHashMap(current.entries)
        next[key] = LockEntry(key, custom)
        return commit(current.copy(entries = next))
    }

    @Synchronized
    fun unprotectKey(key: String): Boolean {
        if (!current.entries.containsKey(key)) return true
        val next = LinkedHashMap(current.entries)
        next.remove(key)
        return commit(current.copy(entries = next))
    }

    @Synchronized
    fun rekeyTree(from: String, to: String): Boolean {
        val next = LockRegistry.rekey(current.entries, from, to)
        return if (next !== current.entries) commit(current.copy(entries = next)) else true
    }

    @Synchronized
    fun removeMatching(predicate: (String) -> Boolean): Boolean {
        val next = LockRegistry.removeMatching(current.entries, predicate)
        return if (next !== current.entries) commit(current.copy(entries = next)) else true
    }

    @Synchronized
    fun clearAll(): Boolean = commit(LockConfig())

    private fun commit(next: LockConfig): Boolean {
        if (isCorrupt) return false
        if (!store.writeChecked(writeConfig(next))) return false
        current = next
        return true
    }

    companion object {
        private fun writeConfig(c: LockConfig): JSONObject {
            val out = JSONObject()
                .put("mode", c.mode.id)
                .put("biometric", c.biometricEnabled)
                .put("relock_sec", c.relockTimeoutSec)
                .put("hide_recents", c.hideInRecents)
                .put("failed_attempts", c.failedAttempts)
                .put("lockout_until", c.lockoutUntilWallMs)
                .put("lockout_until_elapsed", c.lockoutUntilElapsedMs)
                .put("lockout_elapsed_anchor", c.lockoutElapsedAnchorMs)
            c.common?.let { out.put("common", writeDigest(it)) }
            c.master?.let { out.put("master", writeDigest(it)) }
            val arr = JSONArray()
            for (entry in c.entries.values) {
                val obj = JSONObject().put("key", entry.key)
                entry.custom?.let { obj.put("custom", writeDigest(it)) }
                arr.put(obj)
            }
            out.put("entries", arr)
            return out
        }

        private fun readConfig(o: JSONObject): LockConfig {
            val mode = if (o.has("mode") && !o.isNull("mode")) {
                val raw = o.opt("mode") as? String ?: throw IllegalArgumentException("Invalid mode")
                LockPolicyMode.entries.firstOrNull { it.id == raw } ?: throw IllegalArgumentException("Unknown mode")
            } else {
                LockPolicyMode.COMMON_ONLY
            }
            val common = if (o.has("common") && !o.isNull("common")) {
                val cObj = o.opt("common") as? JSONObject ?: throw IllegalArgumentException("Invalid common")
                readDigestStrict(cObj)
            } else {
                null
            }
            val master = if (o.has("master") && !o.isNull("master")) {
                val mObj = o.opt("master") as? JSONObject ?: throw IllegalArgumentException("Invalid master")
                readDigestStrict(mObj)
            } else {
                null
            }
            val entries = LinkedHashMap<String, LockEntry>()
            if (o.has("entries") && !o.isNull("entries")) {
                val arr = o.opt("entries") as? JSONArray ?: throw IllegalArgumentException("Invalid entries")
                for (i in 0 until arr.length()) {
                    val e = arr.opt(i) as? JSONObject ?: throw IllegalArgumentException("Invalid entry")
                    val key = e.opt("key") as? String ?: throw IllegalArgumentException("Missing entry key")
                    if (key.isBlank()) throw IllegalArgumentException("Blank entry key")
                    val custom = if (e.has("custom") && !e.isNull("custom")) {
                        val customObj = e.opt("custom") as? JSONObject ?: throw IllegalArgumentException("Invalid custom")
                        readDigestStrict(customObj)
                    } else {
                        null
                    }
                    entries[key] = LockEntry(key, custom)
                }
            }
            if (entries.isNotEmpty() && common == null) {
                throw IllegalArgumentException("Protected entries without common credential")
            }
            return LockConfig(
                mode = mode,
                biometricEnabled = o.optBoolean("biometric", false),
                relockTimeoutSec = o.optInt("relock_sec", 0),
                hideInRecents = o.optBoolean("hide_recents", true),
                common = common,
                master = master,
                entries = entries,
                failedAttempts = o.optInt("failed_attempts", 0).coerceAtLeast(0),
                lockoutUntilWallMs = o.optLong("lockout_until", 0L).coerceAtLeast(0L),
                lockoutUntilElapsedMs = o.optLong("lockout_until_elapsed", 0L).coerceAtLeast(0L),
                lockoutElapsedAnchorMs = o.optLong("lockout_elapsed_anchor", 0L).coerceAtLeast(0L),
            )
        }

        private fun writeDigest(d: CredentialDigest): JSONObject = JSONObject()
            .put("kind", d.kind.id)
            .put("salt", d.saltHex)
            .put("hash", d.hashHex)
            .put("iters", d.iterations)

        private fun readDigestStrict(o: JSONObject): CredentialDigest {
            val rawKind = o.opt("kind") as? String ?: throw IllegalArgumentException("Missing kind")
            val kind = LockKind.entries.firstOrNull { it.id == rawKind }
                ?: throw IllegalArgumentException("Unknown kind")
            val salt = o.opt("salt") as? String ?: throw IllegalArgumentException("Missing salt")
            val hash = o.opt("hash") as? String ?: throw IllegalArgumentException("Missing hash")
            if (!isValidHex(salt) || !isValidHex(hash)) {
                throw IllegalArgumentException("Invalid hex digest")
            }
            val iters = o.opt("iters") as? Number ?: throw IllegalArgumentException("Missing iters")
            if (iters.toInt() < 1) throw IllegalArgumentException("Invalid iterations")
            return CredentialDigest(
                kind = kind,
                saltHex = salt,
                hashHex = hash,
                iterations = iters.toInt(),
            )
        }

        private fun isValidHex(hex: String): Boolean {
            if (hex.isEmpty() || hex.length % 2 != 0) return false
            return hex.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
        }
    }
}
