package com.xnotes.platform

import com.xnotes.core.lock.LockCrypto
import com.xnotes.core.lock.LockKind
import com.xnotes.core.lock.LockPolicyMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class LockStoreTest {

    @Test
    fun persistsCredentialsPoliciesCustomEntriesThrottleAndRekeysOnMove() {
        val file = File.createTempFile("lock-store", ".json")
        file.delete()
        try {
            val common = LockCrypto.hash(LockKind.PASSWORD, "common-pass", iterations = 1_000)
            val master = LockCrypto.hash(LockKind.PASSWORD, "master-recovery", iterations = 1_000)
            val custom = LockCrypto.hash(LockKind.PATTERN, "0-3-6-7-8", iterations = 1_000)

            val writer = LockStore(JsonStore(file))
            assertFalse(writer.isCorrupt)
            assertTrue(writer.configureInitial(common, master, biometricEnabled = true))
            assertTrue(writer.setMode(LockPolicyMode.PER_ITEM_CUSTOM))
            assertTrue(writer.setRelockTimeoutSec(60))
            assertTrue(writer.protectKey("auth|root/Work"))
            assertTrue(writer.protectKey("auth|root/Work/secret.xcanvas", custom))
            assertTrue(writer.recordThrottle(3, 999_999L))

            val reloaded = LockStore(JsonStore(file))
            assertFalse(reloaded.isCorrupt)
            val snap = reloaded.snapshot()
            assertEquals(LockPolicyMode.PER_ITEM_CUSTOM, snap.mode)
            assertTrue(snap.biometricEnabled)
            assertEquals(60, snap.relockTimeoutSec)
            assertEquals(3, snap.failedAttempts)
            assertEquals(999_999L, snap.lockoutUntilWallMs)
            assertNotNull(snap.common)
            assertNotNull(snap.master)
            assertTrue(LockCrypto.verify(snap.common!!, "common-pass"))
            assertTrue(LockCrypto.verify(snap.master!!, "master-recovery"))
            assertNull(snap.entries["auth|root/Work"]?.custom)
            assertTrue(LockCrypto.verify(snap.entries["auth|root/Work/secret.xcanvas"]?.custom!!, "0-3-6-7-8"))

            assertTrue(reloaded.rekeyTree("auth|root/Work", "auth|root/Archive"))
            val moved = reloaded.snapshot().entries
            assertFalse(moved.containsKey("auth|root/Work"))
            assertTrue(moved.containsKey("auth|root/Archive"))
            assertTrue(moved.containsKey("auth|root/Archive/secret.xcanvas"))

            assertTrue(reloaded.clearAll())
            val cleared = LockStore(JsonStore(file)).snapshot()
            assertFalse(cleared.isConfigured)
            assertTrue(cleared.entries.isEmpty())
            assertEquals(LockPolicyMode.COMMON_ONLY, cleared.mode)
        } finally {
            file.delete()
            File(file.parentFile, "${file.name}.tmp").delete()
            File(file.parentFile, "${file.name}.bak").delete()
        }
    }

    @Test
    fun corruptLockFileFailsClosedWithoutOverwriting() {
        val file = File.createTempFile("lock-corrupt", ".json")
        try {
            file.writeText("{not valid json")
            val corruptStore = LockStore(JsonStore(file))
            assertTrue(corruptStore.isCorrupt)
            assertFalse(corruptStore.clearAll())
            assertFalse(corruptStore.setMode(LockPolicyMode.COMMON_ONLY))
            assertEquals("{not valid json", file.readText())
        } finally {
            file.delete()
            File(file.parentFile, "${file.name}.tmp").delete()
            File(file.parentFile, "${file.name}.bak").delete()
        }
    }

    @Test
    fun malformedLockSchemaFailsClosedInsteadOfOpeningUnlocked() {
        val invalidSchemas = listOf(
            """{"mode":"bogus","common":{"kind":"password","salt":"aa","hash":"bb","iters":1000}}""",
            """{"mode":"common_only","common":{"kind":"password","salt":"not-hex","hash":"bb","iters":1000}}""",
            """{"mode":"common_only","common":{"kind":"unknown","salt":"aa","hash":"bb","iters":1000}}""",
            """{"mode":"common_only","entries":[{"key":"auth|root/Secret"}]}""",
            """{"mode":"per_item_custom","common":{"kind":"password","salt":"aa","hash":"bb","iters":1000},"entries":[{"key":"auth|root/A","custom":{"kind":"pattern","salt":"","hash":"bb","iters":1000}}]}""",
        )
        for (payload in invalidSchemas) {
            val file = File.createTempFile("lock-bad-schema", ".json")
            try {
                file.writeText(payload)
                val store = LockStore(JsonStore(file))
                assertTrue("Expected corrupt flag for schema: $payload", store.isCorrupt)
                assertFalse(store.snapshot().isConfigured)
                assertFalse(store.setMode(LockPolicyMode.COMMON_ONLY))
            } finally {
                file.delete()
            }
        }
    }
}
