package com.xnotes.sync

import java.io.InputStream
import java.security.MessageDigest

/**
 * A file's content identity for sync: MD5, lowercase hex, because that is the one hash Drive
 * reports for every file (`md5Checksum`) without downloading it. It answers "are these the
 * same bytes as last sync", nothing more; nobody is authenticated by it.
 */
object ContentHash {

    /** Hash [input] to its end without closing it, a megabyte at a time like the save copy. */
    fun of(input: InputStream): String {
        val digest = MessageDigest.getInstance("MD5")
        val buffer = ByteArray(1024 * 1024)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            if (n > 0) digest.update(buffer, 0, n)
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun of(bytes: ByteArray): String = of(bytes.inputStream())
}
