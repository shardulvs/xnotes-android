package com.xnotes.core.sync

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/**
 * Proof Key for Code Exchange (RFC 7636): sign-in sends the [challenge] of a random [verifier] and
 * the token request the verifier itself, so a code caught on its way back is no use to anyone else.
 */
object Pkce {

    /** A fresh verifier: 64 characters of the unreserved set, from 48 random bytes. */
    fun verifier(random: SecureRandom = SecureRandom()): String {
        val bytes = ByteArray(48)
        random.nextBytes(bytes)
        return base64Url(bytes)
    }

    /** The S256 challenge for [verifier]. */
    fun challenge(verifier: String): String =
        base64Url(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)))

    /** A random value tying a sign-in's answer to the request that asked for it. */
    fun state(random: SecureRandom = SecureRandom()): String {
        val bytes = ByteArray(24)
        random.nextBytes(bytes)
        return base64Url(bytes)
    }

    private fun base64Url(bytes: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
}
