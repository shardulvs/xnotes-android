package com.xnotes.ui

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import com.xnotes.R
import com.xnotes.core.lock.CredentialDigest
import com.xnotes.core.lock.LockConfig
import com.xnotes.core.lock.LockCrypto
import com.xnotes.core.lock.LockEntry
import com.xnotes.core.lock.LockKind
import com.xnotes.core.lock.LockMatchSource
import com.xnotes.core.lock.LockPolicyMode
import com.xnotes.core.lock.LockResolver
import com.xnotes.core.lock.LockSession
import com.xnotes.core.lock.LockThrottle
import com.xnotes.core.lock.ResolvedLock
import com.xnotes.platform.ActivityBiometricPrompt
import com.xnotes.platform.JsonStore
import com.xnotes.platform.LockStore
import com.xnotes.platform.PdfExports
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/** Process-shared lock runtime so split panes, tabs, and backstage share one source of truth. */
internal object LockRuntime {
    @Volatile
    private var store: LockStore? = null

    @Volatile
    private var throttleRestored = false

    val session = LockSession(elapsedMs = SystemClock::elapsedRealtime)
    val throttle = LockThrottle(elapsedMs = SystemClock::elapsedRealtime)
    val verifyMutex = Mutex()
    private val ancestorsCache = ConcurrentHashMap<String, List<String>>()
    var version by mutableIntStateOf(0)

    fun store(context: Context): LockStore {
        val current = store ?: synchronized(this) {
            store ?: LockStore(JsonStore.locks(context.applicationContext)).also { store = it }
        }
        if (!throttleRestored) {
            synchronized(this) {
                if (!throttleRestored) {
                    val cfg = current.snapshot()
                    throttle.restore(
                        failures = cfg.failedAttempts,
                        lockoutUntilWallMs = cfg.lockoutUntilWallMs,
                        lockoutUntilElapsedMs = cfg.lockoutUntilElapsedMs,
                        lockoutElapsedAnchorMs = cfg.lockoutElapsedAnchorMs,
                    )
                    throttleRestored = true
                }
            }
        }
        return current
    }

    fun hasKnownAncestors(key: String): Boolean = ancestorsCache.containsKey(key)

    fun cacheAncestors(childKey: String, ancestors: List<String>) {
        ancestorsCache[childKey] = ancestors
        for (i in ancestors.indices) {
            val ancestorKey = ancestors[i]
            val upper = if (i + 1 < ancestors.size) ancestors.subList(i + 1, ancestors.size) else emptyList()
            ancestorsCache.putIfAbsent(ancestorKey, upper)
        }
    }

    fun cacheChildOf(parentKey: String, childKey: String) {
        val parentAncestors = ancestorsCache[parentKey] ?: return
        ancestorsCache[childKey] = listOf(parentKey) + parentAncestors
    }

    fun ancestorsOf(key: String): List<String> = ancestorsCache[key] ?: emptyList()

    fun isPossiblyAncestorProtected(key: String, cfg: LockConfig): Boolean {
        if (!cfg.isConfigured || cfg.entries.isEmpty()) return false
        if (ancestorsCache.containsKey(key)) return false
        val auth = key.substringBefore('|', "")
        return auth.isNotEmpty() && cfg.entries.keys.any { it.startsWith("$auth|") }
    }

    fun resolveFailsafeForUnresolved(key: String, cfg: LockConfig): ResolvedLock? {
        if (!isPossiblyAncestorProtected(key, cfg)) return null
        val auth = key.substringBefore('|', "")
        val hasCustomOnAuth = cfg.mode == LockPolicyMode.PER_ITEM_CUSTOM &&
            cfg.entries.entries.any { (k, v) -> k.startsWith("$auth|") && v.custom != null }
        val fallbackDigest = if (hasCustomOnAuth) (cfg.master ?: cfg.common) else cfg.common
        return fallbackDigest?.let { digest ->
            ResolvedLock(
                protectedKey = key,
                matchedEntry = cfg.entries[key] ?: LockEntry(key, null),
                effectiveDigest = digest,
                usesCommon = !hasCustomOnAuth || cfg.master == null,
                source = LockMatchSource.ANCESTOR_FOLDER,
            )
        }
    }

    fun clearAncestors() {
        ancestorsCache.clear()
    }

    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    fun bump() {
        val mainLooper = runCatching { Looper.getMainLooper() }.getOrNull()
        if (mainLooper == null || Looper.myLooper() == mainLooper) {
            version++
        } else {
            mainHandler.post { version++ }
        }
    }
}

sealed interface UnlockOutcome {
    data object Success : UnlockOutcome
    data class WrongSecret(val cooldownMs: Long) : UnlockOutcome
    data class Throttled(val remainingMs: Long) : UnlockOutcome
    data object Cancelled : UnlockOutcome
    data class Failed(val message: String) : UnlockOutcome
}

data class MasterVerifyResult(
    val outcome: UnlockOutcome,
    val capturedEpoch: Long = 0L,
    val allowResetToCommon: Boolean = false,
)

/** Snapshot of effective lock protection on a URI before moving or copying it. */
data class EffectiveProtection(
    val protected: Boolean,
    val custom: CredentialDigest?,
)

/** Coordinates lock configuration, folder-inherited lock resolution, and session gating for an [Editor]. */
class LockController(context: Context) {

    private val appContext = context.applicationContext
    private val store: LockStore = LockRuntime.store(appContext)

    @Volatile
    var safAncestorResolver: (suspend (String) -> List<String>?)? = null

    val biometricAvailable: Boolean = ActivityBiometricPrompt.isAvailable(appContext)

    val version: Int get() = LockRuntime.version

    val isCorrupt: Boolean get() = store.isCorrupt

    val config: LockConfig
        get() {
            LockRuntime.version
            return store.snapshot()
        }

    val isConfigured: Boolean get() = !isCorrupt && config.isConfigured
    val hasMasterPassword: Boolean get() = !isCorrupt && config.master != null
    val mode: LockPolicyMode get() = config.mode
    val biometricEnabled: Boolean get() = config.biometricEnabled && biometricAvailable
    val relockTimeoutSec: Int get() = config.relockTimeoutSec
    val hideInRecents: Boolean get() = config.hideInRecents

    fun keyOf(uri: String): String = PdfExports.keyOf(uri)

    fun cacheFolderChildren(parentUri: String, childUris: Iterable<String>) {
        val parentKey = keyOf(parentUri)
        if (!LockRuntime.hasKnownAncestors(parentKey)) return
        for (childUri in childUris) {
            LockRuntime.cacheChildOf(parentKey, keyOf(childUri))
        }
    }

    suspend fun resolveAncestors(uri: String): List<String> {
        val key = keyOf(uri)
        val resolver = safAncestorResolver
        if (resolver != null && uri.startsWith("content://")) {
            val parents = withContext(Dispatchers.IO) { runCatching { resolver(uri) }.getOrNull() }
            if (parents != null) {
                LockRuntime.cacheAncestors(key, parents.map(::keyOf))
            }
        }
        return LockRuntime.ancestorsOf(key)
    }

    fun isProtected(uri: String): Boolean {
        if (isCorrupt) return true
        val cfg = config
        val key = keyOf(uri)
        if (LockRuntime.isPossiblyAncestorProtected(key, cfg)) return true
        return LockResolver.isProtected(cfg, key, LockRuntime.ancestorsOf(key))
    }

    fun isDirectProtected(uri: String): Boolean =
        isConfigured && config.entries.containsKey(keyOf(uri))

    fun hasCustomCredential(uri: String): Boolean =
        config.entries[keyOf(uri)]?.custom != null

    fun requiredFor(uri: String, ignoreSession: Boolean = false): ResolvedLock? {
        if (isCorrupt) return null
        val cfg = config
        val key = keyOf(uri)
        LockResolver.resolveRequired(cfg, LockRuntime.session, key, LockRuntime.ancestorsOf(key), ignoreSession)
            ?.let { return it }
        return if (ignoreSession || !LockRuntime.session.isKeyUnlocked(key)) {
            LockRuntime.resolveFailsafeForUnresolved(key, cfg)
        } else {
            null
        }
    }

    suspend fun requiredForResolved(uri: String, ignoreSession: Boolean = false): ResolvedLock? {
        if (isCorrupt) return null
        val ancestors = resolveAncestors(uri)
        val cfg = config
        val key = keyOf(uri)
        LockResolver.resolveRequired(cfg, LockRuntime.session, key, ancestors, ignoreSession)
            ?.let { return it }
        return if (ignoreSession || !LockRuntime.session.isKeyUnlocked(key)) {
            LockRuntime.resolveFailsafeForUnresolved(key, cfg)
        } else {
            null
        }
    }

    fun anyRequiredFor(uris: Iterable<String>, ignoreSession: Boolean = false): Pair<String, ResolvedLock>? {
        if (isCorrupt) return null
        for (uri in uris) {
            val req = requiredFor(uri, ignoreSession)
            if (req != null) return uri to req
        }
        return null
    }

    suspend fun anyRequiredForResolved(uris: Iterable<String>, ignoreSession: Boolean = false): Pair<String, ResolvedLock>? {
        if (isCorrupt) return null
        for (uri in uris) {
            val req = requiredForResolved(uri, ignoreSession)
            if (req != null) return uri to req
        }
        return null
    }

    fun isLockedNow(uri: String): Boolean {
        if (isCorrupt) return true
        return requiredFor(uri) != null
    }

    fun hasAnyUnlocked(): Boolean = LockRuntime.session.hasAnyUnlocked()

    fun currentEpoch(): Long = LockRuntime.session.epoch

    fun currentSnapshot(): LockConfig = store.snapshot()

    fun effectiveProtection(uri: String): EffectiveProtection {
        val cfg = config
        if (!cfg.isConfigured) return EffectiveProtection(false, null)
        val key = keyOf(uri)
        val direct = cfg.entries[key]
        if (direct != null) return EffectiveProtection(true, direct.custom)
        if (cfg.mode == LockPolicyMode.PER_ITEM_CUSTOM) {
            for (anc in LockRuntime.ancestorsOf(key)) {
                val entry = cfg.entries[anc] ?: continue
                if (entry.custom != null) return EffectiveProtection(true, entry.custom)
            }
        }
        val inherited = LockResolver.isProtected(cfg, key, LockRuntime.ancestorsOf(key)) ||
            LockRuntime.isPossiblyAncestorProtected(key, cfg)
        return EffectiveProtection(inherited, null)
    }

    fun applyProtectionIfNeeded(destUri: String, protection: EffectiveProtection): Boolean {
        if (!protection.protected) return true
        if (isCorrupt) return false
        val cfg = store.snapshot()
        if (!cfg.isConfigured) return false
        val destKey = keyOf(destUri)
        val alreadyProtected = LockResolver.isProtected(cfg, destKey, LockRuntime.ancestorsOf(destKey))
        if (!alreadyProtected || protection.custom != null) {
            val existingCustom = cfg.entries[destKey]?.custom
            val customToWrite = existingCustom ?: protection.custom
            if (!store.protectKey(destKey, customToWrite)) return false
            LockRuntime.session.markLocked(destKey)
            LockRuntime.bump()
        }
        return true
    }

    suspend fun setupInitial(
        commonKind: LockKind,
        commonSecret: String,
        masterPassword: String?,
        enableBiometric: Boolean,
    ): Boolean = LockRuntime.verifyMutex.withLock {
        if (isCorrupt) return false
        val commonDigest = withContext(Dispatchers.Default) { LockCrypto.hash(commonKind, commonSecret) }
        val masterDigest = masterPassword?.takeIf { LockCrypto.isValidSecret(LockKind.PASSWORD, it) }
            ?.let { withContext(Dispatchers.Default) { LockCrypto.hash(LockKind.PASSWORD, it) } }
        val ok = store.configureInitial(commonDigest, masterDigest, enableBiometric && biometricAvailable)
        if (ok) withContext(Dispatchers.Main) { LockRuntime.bump() }
        ok
    }

    fun remainingCooldownSec(): Int {
        val ms = LockRuntime.throttle.remainingCooldownMs(System.currentTimeMillis())
        return if (ms > 0L) ((ms + 999L) / 1000L).toInt().coerceAtLeast(1) else 0
    }

    suspend fun attemptVerifyCommon(secret: String): UnlockOutcome =
        attemptVerifyDigest({ store.snapshot().common }, secret)

    suspend fun attemptVerifyMaster(secret: String): UnlockOutcome =
        attemptVerifyDigest({ store.snapshot().master }, secret)

    private suspend fun attemptVerifyDigest(digestProvider: () -> CredentialDigest?, secret: String): UnlockOutcome =
        LockRuntime.verifyMutex.withLock {
            if (isCorrupt) return UnlockOutcome.Failed(appContext.getString(R.string.lock_store_corrupt_err))
            val capturedEpoch = LockRuntime.session.epoch
            val capturedConfig = store.snapshot()
            val now = System.currentTimeMillis()
            val remaining = LockRuntime.throttle.remainingCooldownMs(now)
            if (remaining > 0L) return UnlockOutcome.Throttled(remaining)
            val digest = digestProvider()
            val ok = digest != null && withContext(Dispatchers.Default) { LockCrypto.verify(digest, secret) }
            if (ok) {
                if (LockRuntime.session.epoch != capturedEpoch || store.snapshot() != capturedConfig) {
                    return UnlockOutcome.Cancelled
                }
                LockRuntime.throttle.recordSuccess()
                persistThrottleIfNeeded()
                UnlockOutcome.Success
            } else {
                val cooldown = LockRuntime.throttle.recordFailure(now)
                persistThrottleIfNeeded()
                UnlockOutcome.WrongSecret(cooldown)
            }
        }

    suspend fun resetKeyToCommonAndUnlock(
        protectedKey: String,
        capturedEpoch: Long,
        expectedConfig: LockConfig,
    ): Boolean = LockRuntime.verifyMutex.withLock {
        if (isCorrupt || LockRuntime.session.epoch != capturedEpoch || store.snapshot() != expectedConfig) {
            return false
        }
        val saved = withContext(Dispatchers.Default) { store.protectKey(protectedKey, null) }
        if (!saved) return false
        if (!LockRuntime.session.markUnlocked(protectedKey, capturedEpoch)) return false
        withContext(Dispatchers.Main) { LockRuntime.bump() }
        true
    }

    suspend fun grantAfterVerify(
        protectedKey: String,
        capturedEpoch: Long,
        expectedConfig: LockConfig,
    ): Boolean = LockRuntime.verifyMutex.withLock {
        if (isCorrupt || LockRuntime.session.epoch != capturedEpoch || store.snapshot() != expectedConfig) {
            return false
        }
        if (!LockRuntime.session.markUnlocked(protectedKey, capturedEpoch)) return false
        withContext(Dispatchers.Main) { LockRuntime.bump() }
        true
    }

    suspend fun changeCommon(newKind: LockKind, newSecret: String): Boolean = LockRuntime.verifyMutex.withLock {
        if (isCorrupt) return false
        val digest = withContext(Dispatchers.Default) { LockCrypto.hash(newKind, newSecret) }
        val saved = store.setCommon(digest)
        if (!saved) return false
        LockRuntime.session.lockAll()
        withContext(Dispatchers.Main) { LockRuntime.bump() }
        true
    }

    suspend fun setMasterPassword(masterPassword: String?): Boolean = LockRuntime.verifyMutex.withLock {
        if (isCorrupt) return false
        val digest = masterPassword?.takeIf { LockCrypto.isValidSecret(LockKind.PASSWORD, it) }
            ?.let { withContext(Dispatchers.Default) { LockCrypto.hash(LockKind.PASSWORD, it) } }
        val saved = store.setMaster(digest)
        if (saved) withContext(Dispatchers.Main) { LockRuntime.bump() }
        saved
    }

    suspend fun protect(uri: String, customKind: LockKind? = null, customSecret: String? = null): Boolean =
        LockRuntime.verifyMutex.withLock {
            if (isCorrupt) return false
            val digest: CredentialDigest? = if (customKind != null && customSecret != null) {
                withContext(Dispatchers.Default) { LockCrypto.hash(customKind, customSecret) }
            } else {
                null
            }
            val key = keyOf(uri)
            val saved = store.protectKey(key, digest)
            if (!saved) return false
            LockRuntime.session.markLocked(key)
            withContext(Dispatchers.Main) { LockRuntime.bump() }
            true
        }

    fun unprotect(uri: String): Boolean {
        if (isCorrupt) return false
        val key = keyOf(uri)
        if (!store.unprotectKey(key)) return false
        LockRuntime.session.markLocked(key)
        LockRuntime.bump()
        return true
    }

    fun setMode(mode: LockPolicyMode): Boolean {
        if (isCorrupt) return false
        if (!store.setMode(mode)) return false
        LockRuntime.session.lockAll()
        LockRuntime.bump()
        return true
    }

    fun setBiometricEnabled(enabled: Boolean): Boolean {
        if (isCorrupt) return false
        if (!store.setBiometricEnabled(enabled && biometricAvailable)) return false
        LockRuntime.bump()
        return true
    }

    fun setRelockTimeoutSec(sec: Int): Boolean {
        if (isCorrupt) return false
        if (!store.setRelockTimeoutSec(sec)) return false
        LockRuntime.bump()
        return true
    }

    fun setHideInRecents(enabled: Boolean): Boolean {
        if (isCorrupt) return false
        if (!store.setHideInRecents(enabled)) return false
        LockRuntime.bump()
        return true
    }

    suspend fun attemptUnlock(resolved: ResolvedLock, secret: String): UnlockOutcome =
        LockRuntime.verifyMutex.withLock {
            if (isCorrupt) return UnlockOutcome.Failed(appContext.getString(R.string.lock_store_corrupt_err))
            val capturedEpoch = LockRuntime.session.epoch
            val capturedConfig = store.snapshot()
            val liveDigest = LockResolver.resolveKeyDigest(capturedConfig, resolved.protectedKey)
                ?: LockRuntime.resolveFailsafeForUnresolved(resolved.protectedKey, capturedConfig)?.effectiveDigest
                ?: return UnlockOutcome.Cancelled
            if (liveDigest != resolved.effectiveDigest) return UnlockOutcome.Cancelled
            val now = System.currentTimeMillis()
            val remaining = LockRuntime.throttle.remainingCooldownMs(now)
            if (remaining > 0L) return UnlockOutcome.Throttled(remaining)
            val ok = withContext(Dispatchers.Default) { LockCrypto.verify(liveDigest, secret) }
            if (ok) {
                if (LockRuntime.session.epoch != capturedEpoch || store.snapshot() != capturedConfig) {
                    return UnlockOutcome.Cancelled
                }
                LockRuntime.throttle.recordSuccess()
                persistThrottleIfNeeded()
                if (!LockRuntime.session.markUnlocked(resolved.protectedKey, capturedEpoch)) {
                    return UnlockOutcome.Cancelled
                }
                withContext(Dispatchers.Main) { LockRuntime.bump() }
                UnlockOutcome.Success
            } else {
                val cooldown = LockRuntime.throttle.recordFailure(now)
                persistThrottleIfNeeded()
                UnlockOutcome.WrongSecret(cooldown)
            }
        }

    suspend fun verifyMasterForUnlock(resolved: ResolvedLock, masterSecret: String): MasterVerifyResult =
        LockRuntime.verifyMutex.withLock {
            if (isCorrupt) {
                return MasterVerifyResult(UnlockOutcome.Failed(appContext.getString(R.string.lock_store_corrupt_err)))
            }
            val capturedEpoch = LockRuntime.session.epoch
            val capturedConfig = store.snapshot()
            val now = System.currentTimeMillis()
            val remaining = LockRuntime.throttle.remainingCooldownMs(now)
            if (remaining > 0L) return MasterVerifyResult(UnlockOutcome.Throttled(remaining))
            val master = capturedConfig.master ?: return MasterVerifyResult(UnlockOutcome.WrongSecret(0L))
            val ok = withContext(Dispatchers.Default) { LockCrypto.verify(master, masterSecret) }
            if (ok) {
                if (LockRuntime.session.epoch != capturedEpoch || store.snapshot() != capturedConfig) {
                    return MasterVerifyResult(UnlockOutcome.Cancelled)
                }
                LockRuntime.throttle.recordSuccess()
                persistThrottleIfNeeded()
                val hasCustomChoice = !resolved.usesCommon && capturedConfig.entries.containsKey(resolved.protectedKey)
                if (!hasCustomChoice) {
                    if (!LockRuntime.session.markUnlocked(resolved.protectedKey, capturedEpoch)) {
                        return MasterVerifyResult(UnlockOutcome.Cancelled)
                    }
                    withContext(Dispatchers.Main) { LockRuntime.bump() }
                }
                MasterVerifyResult(UnlockOutcome.Success, capturedEpoch, allowResetToCommon = hasCustomChoice)
            } else {
                val cooldown = LockRuntime.throttle.recordFailure(now)
                persistThrottleIfNeeded()
                MasterVerifyResult(UnlockOutcome.WrongSecret(cooldown))
            }
        }

    suspend fun unlockViaBiometric(
        resolved: ResolvedLock,
        capturedEpoch: Long,
        capturedConfig: LockConfig,
    ): Boolean = LockRuntime.verifyMutex.withLock {
        if (isCorrupt || LockRuntime.session.epoch != capturedEpoch || store.snapshot() != capturedConfig) {
            return false
        }
        val liveDigest = LockResolver.resolveKeyDigest(capturedConfig, resolved.protectedKey)
            ?: LockRuntime.resolveFailsafeForUnresolved(resolved.protectedKey, capturedConfig)?.effectiveDigest
            ?: return false
        if (liveDigest != resolved.effectiveDigest) return false
        LockRuntime.throttle.recordSuccess()
        persistThrottleIfNeeded()
        if (!LockRuntime.session.markUnlocked(resolved.protectedKey, capturedEpoch)) return false
        withContext(Dispatchers.Main) { LockRuntime.bump() }
        true
    }

    fun lockAllNow() {
        LockRuntime.session.lockAll()
        LockRuntime.bump()
    }

    fun disableAllLocks(): Boolean {
        LockRuntime.session.lockAll()
        LockRuntime.throttle.recordSuccess()
        if (!store.clearAll()) return false
        LockRuntime.clearAncestors()
        LockRuntime.bump()
        return true
    }

    fun onAppBackground() {
        val prevEpoch = LockRuntime.session.epoch
        val prevUnlocked = LockRuntime.session.hasAnyUnlocked()
        LockRuntime.session.onBackground(store.snapshot().relockTimeoutSec)
        if (prevEpoch != LockRuntime.session.epoch || prevUnlocked != LockRuntime.session.hasAnyUnlocked()) {
            LockRuntime.bump()
        }
    }

    fun onAppForeground() {
        val prevEpoch = LockRuntime.session.epoch
        val prevUnlocked = LockRuntime.session.hasAnyUnlocked()
        LockRuntime.session.onForeground(store.snapshot().relockTimeoutSec)
        if (prevEpoch != LockRuntime.session.epoch || prevUnlocked != LockRuntime.session.hasAnyUnlocked()) {
            LockRuntime.bump()
        }
    }

    fun rekeyTree(fromUri: String, toUri: String): Boolean {
        val fromKey = keyOf(fromUri)
        val toKey = keyOf(toUri)
        val saved = if (fromKey != toKey) store.rekeyTree(fromKey, toKey) else true
        LockRuntime.session.rekeyTree(fromKey, toKey)
        LockRuntime.clearAncestors()
        LockRuntime.bump()
        return saved
    }

    fun removeMatching(predicate: (String) -> Boolean): Boolean {
        val saved = store.removeMatching(predicate)
        LockRuntime.session.removeMatching(predicate)
        LockRuntime.clearAncestors()
        LockRuntime.bump()
        return saved
    }

    fun notifyChanged() {
        LockRuntime.bump()
    }

    private fun persistThrottleIfNeeded() {
        val snap = LockRuntime.throttle.snapshot()
        val cfg = store.snapshot()
        if (cfg.failedAttempts != snap.failures ||
            cfg.lockoutUntilWallMs != snap.lockoutUntilWallMs ||
            cfg.lockoutUntilElapsedMs != snap.lockoutUntilElapsedMs ||
            cfg.lockoutElapsedAnchorMs != snap.lockoutElapsedAnchorMs
        ) {
            store.recordThrottle(
                snap.failures,
                snap.lockoutUntilWallMs,
                snap.lockoutUntilElapsedMs,
                snap.lockoutElapsedAnchorMs,
            )
        }
    }
}
