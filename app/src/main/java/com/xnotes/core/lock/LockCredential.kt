package com.xnotes.core.lock

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** Credential kind accepted by locks: text/PIN password or 3x3 grid pattern. */
enum class LockKind(val id: String) {
    PASSWORD("password"),
    PATTERN("pattern");

    companion object {
        fun fromId(id: String): LockKind = entries.firstOrNull { it.id == id } ?: PASSWORD
    }
}

/**
 * Policy controlling whether protected items may override the common credential.
 * [COMMON_ONLY] is the default whenever lock protection is active.
 */
enum class LockPolicyMode(val id: String) {
    COMMON_ONLY("common_only"),
    PER_ITEM_CUSTOM("custom_allowed");

    companion object {
        fun fromId(id: String): LockPolicyMode = entries.firstOrNull { it.id == id } ?: COMMON_ONLY
    }
}

/** Salted PBKDF2-HMAC-SHA256 digest stored locally for verification; never stores plaintext secrets. */
data class CredentialDigest(
    val kind: LockKind,
    val saltHex: String,
    val hashHex: String,
    val iterations: Int = LockCrypto.DEFAULT_ITERATIONS,
)

/** Canonical encoding for 3x3 lock patterns (grid cells numbered row-major 0..8). */
object PatternCodec {
    const val GRID_SIZE = 3
    const val MIN_NODES = 4

    fun normalize(nodes: List<Int>): String? {
        if (nodes.size < MIN_NODES || nodes.size > GRID_SIZE * GRID_SIZE) return null
        val seen = BooleanArray(GRID_SIZE * GRID_SIZE)
        for (n in nodes) {
            if (n !in 0 until GRID_SIZE * GRID_SIZE || seen[n]) return null
            seen[n] = true
        }
        return nodes.joinToString("-")
    }

    fun parse(encoded: String): List<Int>? {
        if (encoded.isBlank()) return null
        val parts = encoded.split('-')
        val nums = ArrayList<Int>(parts.size)
        for (p in parts) {
            val v = p.toIntOrNull() ?: return null
            nums.add(v)
        }
        return if (normalize(nums) != null) nums else null
    }
}

/** Pure JVM PBKDF2-HMAC-SHA256 credential hashing and constant-time verification. */
object LockCrypto {
    const val MIN_PASSWORD_LEN = 4
    const val DEFAULT_ITERATIONS = 120_000
    private const val SALT_BYTES = 16
    private const val KEY_BITS = 256
    private val rng = SecureRandom()

    fun isValidSecret(kind: LockKind, rawSecret: String): Boolean = when (kind) {
        LockKind.PASSWORD -> rawSecret.isNotBlank() && rawSecret.length >= MIN_PASSWORD_LEN
        LockKind.PATTERN -> PatternCodec.parse(rawSecret) != null
    }

    fun hash(kind: LockKind, secret: String, iterations: Int = DEFAULT_ITERATIONS): CredentialDigest {
        val canonical = canonicalSecret(kind, secret)
            ?: throw IllegalArgumentException("Invalid secret for $kind")
        val salt = ByteArray(SALT_BYTES).also(rng::nextBytes)
        val derived = derive(canonical, salt, iterations)
        return CredentialDigest(kind, toHex(salt), toHex(derived), iterations)
    }

    fun verify(digest: CredentialDigest, secret: String): Boolean {
        val canonical = canonicalSecret(digest.kind, secret) ?: return false
        val salt = fromHex(digest.saltHex) ?: return false
        val expected = fromHex(digest.hashHex) ?: return false
        val actual = derive(canonical, salt, digest.iterations.coerceAtLeast(1))
        return MessageDigest.isEqual(actual, expected)
    }

    private fun canonicalSecret(kind: LockKind, secret: String): String? = when (kind) {
        LockKind.PASSWORD -> secret.takeIf { it.isNotBlank() && it.length >= MIN_PASSWORD_LEN }
        LockKind.PATTERN -> PatternCodec.parse(secret)?.let { PatternCodec.normalize(it) }
    }

    private fun derive(secret: String, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(secret.toCharArray(), salt, iterations, KEY_BITS)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    private fun toHex(bytes: ByteArray): String = buildString(bytes.size * 2) {
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            append(HEX[v ushr 4])
            append(HEX[v and 0x0F])
        }
    }

    private fun fromHex(hex: String): ByteArray? {
        if (hex.length % 2 != 0) return null
        val out = ByteArray(hex.length / 2)
        for (i in out.indices) {
            val hi = Character.digit(hex[i * 2], 16)
            val lo = Character.digit(hex[i * 2 + 1], 16)
            if (hi < 0 || lo < 0) return null
            out[i] = ((hi shl 4) or lo).toByte()
        }
        return out
    }

    private const val HEX = "0123456789abcdef"
}
