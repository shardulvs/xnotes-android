package com.xnotes.core.lock

import com.xnotes.core.util.DocKeys
import java.util.concurrent.ConcurrentHashMap

/** One protected document, canvas, or folder entry; null [custom] inherits the common credential. */
data class LockEntry(
    val key: String,
    val custom: CredentialDigest? = null,
)

enum class LockMatchSource { DIRECT, ANCESTOR_FOLDER }

/** Concrete credential challenge required before opening or mutating a protected target. */
data class ResolvedLock(
    val protectedKey: String,
    val matchedEntry: LockEntry,
    val effectiveDigest: CredentialDigest,
    val usesCommon: Boolean,
    val source: LockMatchSource,
)

/** Full lock configuration snapshot, owned by `LockStore` outside `SettingsBackup`. */
data class LockConfig(
    val mode: LockPolicyMode = LockPolicyMode.COMMON_ONLY,
    val biometricEnabled: Boolean = false,
    val relockTimeoutSec: Int = 0, // 0 = immediately on background, >0 = idle seconds, <0 = manual
    val hideInRecents: Boolean = true,
    val common: CredentialDigest? = null,
    val master: CredentialDigest? = null,
    val entries: Map<String, LockEntry> = emptyMap(),
    val failedAttempts: Int = 0,
    val lockoutUntilWallMs: Long = 0L,
    val lockoutUntilElapsedMs: Long = 0L,
    val lockoutElapsedAnchorMs: Long = 0L,
) {
    val isConfigured: Boolean get() = common != null
}

/** Pure helpers for updating persisted lock entries when files or folders move or delete. */
object LockRegistry {

    fun rekey(entries: Map<String, LockEntry>, from: String, to: String): Map<String, LockEntry> {
        var changed = false
        val out = LinkedHashMap<String, LockEntry>(entries.size)
        for ((k, entry) in entries) {
            if (DocKeys.moved(k, from, to) == null) out[k] = entry
        }
        for ((k, entry) in entries) {
            val next = DocKeys.moved(k, from, to) ?: continue
            changed = true
            val existing = out[next]
            // Preserve custom credentials if a destination key collides rather than dropping protection.
            out[next] = LockEntry(next, entry.custom ?: existing?.custom)
        }
        return if (changed) out else entries
    }

    fun removeMatching(entries: Map<String, LockEntry>, predicate: (String) -> Boolean): Map<String, LockEntry> {
        val out = entries.filterKeys { !predicate(it) }
        return if (out.size == entries.size) entries else out
    }
}

/** Resolves direct and folder-inherited protection layers against active session unlocks. */
object LockResolver {

    fun isProtected(
        config: LockConfig,
        targetKey: String,
        ancestorKeys: List<String> = emptyList(),
    ): Boolean {
        if (!config.isConfigured && config.mode == LockPolicyMode.COMMON_ONLY) return false
        return governingEntries(config, targetKey, ancestorKeys).any { effectiveDigest(config, it) != null }
    }

    fun resolveDirect(config: LockConfig, targetKey: String): ResolvedLock? {
        val entry = config.entries[targetKey] ?: return null
        val digest = effectiveDigest(config, entry) ?: return null
        val custom = config.mode == LockPolicyMode.PER_ITEM_CUSTOM && entry.custom != null
        return ResolvedLock(entry.key, entry, digest, usesCommon = !custom, source = LockMatchSource.DIRECT)
    }

    /**
     * Returns the outermost un-unlocked protection layer governing [targetKey] (locked ancestor folder
     * first, then direct item lock if any), or null if access is allowed right now.
     */
    fun resolveRequired(
        config: LockConfig,
        session: LockSession,
        targetKey: String,
        ancestorKeys: List<String> = emptyList(),
        ignoreSession: Boolean = false,
    ): ResolvedLock? {
        for (entry in governingEntries(config, targetKey, ancestorKeys)) {
            val digest = effectiveDigest(config, entry) ?: continue
            if (ignoreSession || !session.isKeyUnlocked(entry.key)) {
                val custom = config.mode == LockPolicyMode.PER_ITEM_CUSTOM && entry.custom != null
                val source = if (entry.key == targetKey) LockMatchSource.DIRECT else LockMatchSource.ANCESTOR_FOLDER
                return ResolvedLock(entry.key, entry, digest, usesCommon = !custom, source = source)
            }
        }
        return null
    }

    fun resolveKeyDigest(config: LockConfig, key: String): CredentialDigest? =
        config.entries[key]?.let { effectiveDigest(config, it) }

    private fun effectiveDigest(config: LockConfig, entry: LockEntry): CredentialDigest? =
        if (config.mode == LockPolicyMode.PER_ITEM_CUSTOM && entry.custom != null) entry.custom else config.common

    private fun governingEntries(
        config: LockConfig,
        targetKey: String,
        ancestorKeys: List<String>,
    ): List<LockEntry> {
        if (config.entries.isEmpty()) return emptyList()
        val seen = LinkedHashSet<String>()
        val out = ArrayList<LockEntry>()
        for (anc in ancestorKeys) {
            if (anc != targetKey && seen.add(anc)) {
                config.entries[anc]?.let(out::add)
            }
        }
        config.entries.values
            .filter { it.key != targetKey && DocKeys.within(targetKey, it.key) && seen.add(it.key) }
            .sortedBy { it.key.length }
            .forEach(out::add)
        config.entries[targetKey]?.let(out::add)
        return out
    }
}

/**
 * In-memory unlocked-key cache using monotonic elapsed time for background timeout and a session
 * generation counter ([epoch]) to discard in-flight unlocks after relock or backgrounding.
 */
class LockSession(private val elapsedMs: () -> Long = { System.nanoTime() / 1_000_000L }) {
    private val unlockedKeys = ConcurrentHashMap.newKeySet<String>()

    @Volatile
    var epoch: Long = 0L
        private set

    @Volatile
    private var backgroundAtMs: Long = 0L

    fun isKeyUnlocked(key: String): Boolean = unlockedKeys.contains(key)

    fun hasAnyUnlocked(): Boolean = unlockedKeys.isNotEmpty()

    fun markUnlocked(key: String, expectedEpoch: Long? = null): Boolean {
        synchronized(this) {
            if (expectedEpoch != null && expectedEpoch != epoch) return false
            unlockedKeys.add(key)
            return true
        }
    }

    fun markLocked(key: String) {
        synchronized(this) {
            unlockedKeys.remove(key)
            epoch++
        }
    }

    fun lockAll() {
        synchronized(this) {
            unlockedKeys.clear()
            backgroundAtMs = 0L
            epoch++
        }
    }

    fun removeMatching(predicate: (String) -> Boolean) {
        synchronized(this) {
            if (unlockedKeys.removeIf(predicate)) epoch++
        }
    }

    fun onBackground(relockTimeoutSec: Int) {
        synchronized(this) {
            if (relockTimeoutSec == 0) {
                unlockedKeys.clear()
                backgroundAtMs = 0L
                epoch++
            } else if (relockTimeoutSec > 0 && backgroundAtMs == 0L) {
                backgroundAtMs = elapsedMs()
            }
        }
    }

    fun onForeground(relockTimeoutSec: Int) {
        synchronized(this) {
            val bg = backgroundAtMs
            backgroundAtMs = 0L
            if (relockTimeoutSec == 0) {
                if (unlockedKeys.isNotEmpty()) {
                    unlockedKeys.clear()
                    epoch++
                }
                return
            }
            if (relockTimeoutSec > 0 && bg > 0L && (elapsedMs() - bg) >= relockTimeoutSec * 1000L) {
                unlockedKeys.clear()
                epoch++
            }
        }
    }

    /** Revoke grants on both source and destination keys across a move/rename. */
    fun rekeyTree(from: String, to: String) {
        synchronized(this) {
            unlockedKeys.removeIf { DocKeys.moved(it, from, to) != null || DocKeys.within(it, to) }
            epoch++
        }
    }
}

/** Brute-force cooldown tracker backed by monotonic deadlines and persisted wall-clock fallback. */
class LockThrottle(
    initialFailures: Int = 0,
    initialBlockedUntilWallMs: Long = 0L,
    private val elapsedMs: () -> Long = { System.nanoTime() / 1_000_000L },
) {
    private var failures = initialFailures.coerceIn(0, MAX_FAILURES - 1)
    private var blockedUntilMonoMs = 0L
    private var blockedUntilElapsedAnchorMs = 0L
    private var blockedUntilWallMs = initialBlockedUntilWallMs

    data class Snapshot(
        val failures: Int,
        val lockoutUntilWallMs: Long,
        val lockoutUntilElapsedMs: Long = 0L,
        val lockoutElapsedAnchorMs: Long = 0L,
    )

    @Synchronized
    fun restore(
        failures: Int,
        lockoutUntilWallMs: Long,
        lockoutUntilElapsedMs: Long = 0L,
        lockoutElapsedAnchorMs: Long = 0L,
    ) {
        this.failures = failures.coerceIn(0, MAX_FAILURES - 1)
        this.blockedUntilWallMs = lockoutUntilWallMs
        val nowMono = elapsedMs()
        if (lockoutUntilElapsedMs > nowMono &&
            nowMono >= lockoutElapsedAnchorMs &&
            (lockoutUntilElapsedMs - nowMono) <= LOCKOUT_MS
        ) {
            this.blockedUntilMonoMs = lockoutUntilElapsedMs
            this.blockedUntilElapsedAnchorMs = lockoutElapsedAnchorMs
        } else {
            this.blockedUntilMonoMs = 0L
            this.blockedUntilElapsedAnchorMs = 0L
        }
    }

    @Synchronized
    fun snapshot(): Snapshot = Snapshot(
        failures = failures,
        lockoutUntilWallMs = blockedUntilWallMs,
        lockoutUntilElapsedMs = blockedUntilMonoMs,
        lockoutElapsedAnchorMs = blockedUntilElapsedAnchorMs,
    )

    @Synchronized
    fun remainingCooldownMs(nowWallMs: Long): Long {
        if (blockedUntilMonoMs > 0L) {
            return (blockedUntilMonoMs - elapsedMs()).coerceIn(0L, LOCKOUT_MS)
        }
        return if (blockedUntilWallMs > nowWallMs) {
            (blockedUntilWallMs - nowWallMs).coerceAtMost(LOCKOUT_MS)
        } else 0L
    }

    @Synchronized
    fun recordFailure(nowWallMs: Long): Long {
        val rem = remainingCooldownMs(nowWallMs)
        if (rem > 0L) return rem
        failures++
        if (failures >= MAX_FAILURES) {
            failures = 0
            val nowMono = elapsedMs()
            blockedUntilElapsedAnchorMs = nowMono
            blockedUntilMonoMs = nowMono + LOCKOUT_MS
            blockedUntilWallMs = nowWallMs + LOCKOUT_MS
            return LOCKOUT_MS
        }
        return 0L
    }

    @Synchronized
    fun recordSuccess() {
        failures = 0
        blockedUntilMonoMs = 0L
        blockedUntilElapsedAnchorMs = 0L
        blockedUntilWallMs = 0L
    }

    companion object {
        const val MAX_FAILURES = 5
        const val LOCKOUT_MS = 30_000L
    }
}
