package com.xnotes.core.lock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LockCredentialTest {

    @Test
    fun passwordHashesSaltVerifyAndRejectWrongSecret() {
        val digest = LockCrypto.hash(LockKind.PASSWORD, "s3cr3t-note", iterations = 10_000)
        assertEquals(LockKind.PASSWORD, digest.kind)
        assertEquals(32, digest.saltHex.length)
        assertEquals(64, digest.hashHex.length)
        assertTrue(LockCrypto.verify(digest, "s3cr3t-note"))
        assertFalse(LockCrypto.verify(digest, "wrong-secret"))

        val second = LockCrypto.hash(LockKind.PASSWORD, "s3cr3t-note", iterations = 10_000)
        assertNotEquals(digest.saltHex, second.saltHex)
        assertNotEquals(digest.hashHex, second.hashHex)
    }

    @Test
    fun patternCodecValidatesNodesLengthAndUniqueness() {
        assertNull(PatternCodec.normalize(listOf(0, 1, 2)))
        assertNull(PatternCodec.normalize(listOf(0, 1, 2, 1)))
        assertNull(PatternCodec.normalize(listOf(0, 1, 2, 9)))
        assertNull(PatternCodec.normalize(listOf(-1, 1, 2, 3)))

        val encoded = PatternCodec.normalize(listOf(0, 4, 8, 5, 2))
        assertEquals("0-4-8-5-2", encoded)

        val digest = LockCrypto.hash(LockKind.PATTERN, encoded!!, iterations = 10_000)
        assertTrue(LockCrypto.verify(digest, "0-4-8-5-2"))
        assertFalse(LockCrypto.verify(digest, "0-4-8-2-5"))
    }

    @Test
    fun secretValidationEnforcesMinimumsPerKind() {
        assertFalse(LockCrypto.isValidSecret(LockKind.PASSWORD, ""))
        assertFalse(LockCrypto.isValidSecret(LockKind.PASSWORD, "123"))
        assertFalse(LockCrypto.isValidSecret(LockKind.PASSWORD, "    "))
        assertTrue(LockCrypto.isValidSecret(LockKind.PASSWORD, "1234"))

        assertFalse(LockCrypto.isValidSecret(LockKind.PATTERN, "0-1-2"))
        assertFalse(LockCrypto.isValidSecret(LockKind.PATTERN, "0-1-2-2"))
        assertTrue(LockCrypto.isValidSecret(LockKind.PATTERN, "0-1-2-5"))
    }
}
