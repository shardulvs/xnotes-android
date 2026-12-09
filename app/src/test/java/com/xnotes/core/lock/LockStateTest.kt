package com.xnotes.core.lock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LockStateTest {

    private val common = LockCrypto.hash(LockKind.PASSWORD, "common-123", iterations = 1_000)
    private val custom = LockCrypto.hash(LockKind.PATTERN, "0-1-4-7", iterations = 1_000)

    private val folderKey = "auth|root/Private"
    private val siblingFolderKey = "auth|root/Private 2"
    private val noteInFolderKey = "auth|root/Private/diary.xnote"
    private val noteInSiblingKey = "auth|root/Private 2/public.xnote"

    @Test
    fun commonOnlyModeIgnoresCustomOverridesWithoutDeletingThem() {
        val config = LockConfig(
            mode = LockPolicyMode.COMMON_ONLY,
            common = common,
            entries = mapOf(noteInFolderKey to LockEntry(noteInFolderKey, custom = custom)),
        )
        val session = LockSession()
        val required = LockResolver.resolveRequired(config, session, noteInFolderKey)
        assertNotNull(required)
        assertTrue(required!!.usesCommon)
        assertEquals(common, required.effectiveDigest)

        val customConfig = config.copy(mode = LockPolicyMode.PER_ITEM_CUSTOM)
        val customRequired = LockResolver.resolveRequired(customConfig, session, noteInFolderKey)
        assertNotNull(customRequired)
        assertFalse(customRequired!!.usesCommon)
        assertEquals(custom, customRequired.effectiveDigest)
    }

    @Test
    fun folderLockProtectsDescendantsAndOpaqueProviderAncestors() {
        val opaqueFolder = "opaque.provider|folder-42"
        val opaqueChild = "opaque.provider|doc-999"
        val config = LockConfig(
            mode = LockPolicyMode.COMMON_ONLY,
            common = common,
            entries = mapOf(
                folderKey to LockEntry(folderKey),
                opaqueFolder to LockEntry(opaqueFolder),
            ),
        )
        val session = LockSession()

        assertTrue(LockResolver.isProtected(config, folderKey))
        assertTrue(LockResolver.isProtected(config, noteInFolderKey))
        assertFalse(LockResolver.isProtected(config, siblingFolderKey))
        assertFalse(LockResolver.isProtected(config, noteInSiblingKey))

        val viaNote = LockResolver.resolveRequired(config, session, noteInFolderKey)
        assertEquals(folderKey, viaNote?.protectedKey)
        assertEquals(LockMatchSource.ANCESTOR_FOLDER, viaNote?.source)

        assertTrue(LockResolver.isProtected(config, opaqueChild, listOf(opaqueFolder)))
        val viaOpaque = LockResolver.resolveRequired(config, session, opaqueChild, listOf(opaqueFolder))
        assertEquals(opaqueFolder, viaOpaque?.protectedKey)
        assertEquals(LockMatchSource.ANCESTOR_FOLDER, viaOpaque?.source)

        session.markUnlocked(folderKey)
        assertNull(LockResolver.resolveRequired(config, session, noteInFolderKey))
    }

    @Test
    fun lockedChildWithCustomCredentialStillPromptsAfterFolderUnlocked() {
        val config = LockConfig(
            mode = LockPolicyMode.PER_ITEM_CUSTOM,
            common = common,
            entries = mapOf(
                folderKey to LockEntry(folderKey, custom = null),
                noteInFolderKey to LockEntry(noteInFolderKey, custom = custom),
            ),
        )
        val session = LockSession()

        val first = LockResolver.resolveRequired(config, session, noteInFolderKey)
        assertEquals(folderKey, first?.protectedKey)
        session.markUnlocked(folderKey)

        val second = LockResolver.resolveRequired(config, session, noteInFolderKey)
        assertEquals(noteInFolderKey, second?.protectedKey)
        assertEquals(LockMatchSource.DIRECT, second?.source)
        assertEquals(custom, second?.effectiveDigest)

        session.markUnlocked(noteInFolderKey)
        assertNull(LockResolver.resolveRequired(config, session, noteInFolderKey))
    }

    @Test
    fun rekeyPreservesStrictestCustomLockAndRevokesSessionGrants() {
        val oldDir = "auth|root/Old"
        val newDir = "auth|root/New"
        val oldChild = "auth|root/Old/sub/c.xcanvas"
        val newChild = "auth|root/New/sub/c.xcanvas"

        val entries = mapOf(
            oldChild to LockEntry(oldChild, custom = null),
            newChild to LockEntry(newChild, custom = custom),
            "auth|root/Old 2/keep.xnote" to LockEntry("auth|root/Old 2/keep.xnote"),
        )
        val moved = LockRegistry.rekey(entries, oldDir, newDir)
        assertFalse(oldChild in moved)
        assertEquals(custom, moved[newChild]?.custom)
        assertTrue("auth|root/Old 2/keep.xnote" in moved)

        val session = LockSession()
        session.markUnlocked(oldChild)
        session.markUnlocked(newChild)
        session.rekeyTree(oldDir, newDir)
        assertFalse(session.isKeyUnlocked(oldChild))
        assertFalse(session.isKeyUnlocked(newChild))

        session.markUnlocked("auth|root/Trash/item")
        session.removeMatching { it == "auth|root/Trash/item" }
        assertFalse(session.isKeyUnlocked("auth|root/Trash/item"))
    }

    @Test
    fun sessionRelocksAfterMonotonicTimeoutAndRejectsStaleEpochGrants() {
        var mono = 1_000L
        val session = LockSession(elapsedMs = { mono })
        val epochBefore = session.epoch
        session.markUnlocked(folderKey, expectedEpoch = epochBefore)
        session.onBackground(relockTimeoutSec = 0)
        assertFalse(session.isKeyUnlocked(folderKey))
        // Stale verification finishing after background relock cannot recreate a grant.
        assertFalse(session.markUnlocked(folderKey, expectedEpoch = epochBefore))

        val freshEpoch = session.epoch
        assertTrue(session.markUnlocked(folderKey, expectedEpoch = freshEpoch))
        mono = 4_000L
        session.onBackground(relockTimeoutSec = 60)
        mono = 30_000L
        session.onForeground(relockTimeoutSec = 60)
        assertTrue(session.isKeyUnlocked(folderKey))

        session.onBackground(relockTimeoutSec = 60)
        mono = 95_000L
        session.onForeground(relockTimeoutSec = 60)
        assertFalse(session.isKeyUnlocked(folderKey))

        session.markUnlocked(folderKey)
        session.lockAll()
        assertFalse(session.isKeyUnlocked(folderKey))
    }

    @Test
    fun throttleLocksOutAfterFiveFailedAttemptsUsingMonotonicAndPersistedWallDeadlines() {
        var mono = 5_000L
        val throttle = LockThrottle(elapsedMs = { mono })
        repeat(4) { i ->
            assertEquals(0L, throttle.recordFailure(nowWallMs = 1_000L + i * 100L))
            assertEquals(0L, throttle.remainingCooldownMs(nowWallMs = 1_000L + i * 100L))
        }
        val wait = throttle.recordFailure(nowWallMs = 2_000L)
        assertEquals(LockThrottle.LOCKOUT_MS, wait)
        mono = 10_000L
        assertTrue(throttle.remainingCooldownMs(nowWallMs = 10_000L) > 0L)

        // Simulating process restart restoring persisted deadline.
        val restored = LockThrottle(initialFailures = 0, initialBlockedUntilWallMs = 32_000L, elapsedMs = { 0L })
        assertEquals(22_000L, restored.remainingCooldownMs(nowWallMs = 10_000L))
        assertEquals(0L, restored.remainingCooldownMs(nowWallMs = 33_000L))

        // Same-boot monotonic cooldown ignores forward/backward wall clock jumps.
        var bootMono = 10_000L
        val sameBootThrottle = LockThrottle(elapsedMs = { bootMono })
        repeat(5) { i -> sameBootThrottle.recordFailure(nowWallMs = 5_000L + i) }
        val snap = sameBootThrottle.snapshot()
        assertEquals(10_000L, snap.lockoutElapsedAnchorMs)
        assertEquals(40_000L, snap.lockoutUntilElapsedMs)

        val restoredSameBoot = LockThrottle(elapsedMs = { bootMono + 5_000L })
        restoredSameBoot.restore(snap.failures, snap.lockoutUntilWallMs, snap.lockoutUntilElapsedMs, snap.lockoutElapsedAnchorMs)
        assertEquals(25_000L, restoredSameBoot.remainingCooldownMs(nowWallMs = 999_999L))
        assertEquals(25_000L, restoredSameBoot.remainingCooldownMs(nowWallMs = 1L))

        // Different boot (elapsed clock reset below anchor) falls back cleanly to clamped wall deadline.
        val restoredReboot = LockThrottle(elapsedMs = { 1_000L })
        restoredReboot.restore(snap.failures, snap.lockoutUntilWallMs, snap.lockoutUntilElapsedMs, snap.lockoutElapsedAnchorMs)
        assertEquals(25_000L, restoredReboot.remainingCooldownMs(nowWallMs = 10_004L))
        assertEquals(LockThrottle.LOCKOUT_MS, restoredReboot.remainingCooldownMs(nowWallMs = 0L))

        mono = 40_000L
        throttle.recordFailure(nowWallMs = 34_000L)
        throttle.recordSuccess()
        assertEquals(0L, throttle.remainingCooldownMs(nowWallMs = 34_100L))
    }

    @Test
    fun ignoreSessionPromptsEvenWhenUnlockedAndResolvesLiveDigest() {
        val config = LockConfig(
            mode = LockPolicyMode.PER_ITEM_CUSTOM,
            common = common,
            entries = mapOf(noteInFolderKey to LockEntry(noteInFolderKey, custom = custom)),
        )
        val session = LockSession()
        session.markUnlocked(noteInFolderKey)
        assertNull(LockResolver.resolveRequired(config, session, noteInFolderKey))
        val fresh = LockResolver.resolveRequired(config, session, noteInFolderKey, ignoreSession = true)
        assertNotNull(fresh)
        assertEquals(custom, fresh?.effectiveDigest)
        assertEquals(custom, LockResolver.resolveKeyDigest(config, noteInFolderKey))
    }
}
