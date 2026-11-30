package com.xnotes.sync.dropbox

import org.junit.Assert.assertEquals
import org.junit.Test
import java.security.MessageDigest

class DropboxApiTest {
    private fun sha(vararg parts: ByteArray) = MessageDigest.getInstance("SHA-256").apply { parts.forEach { update(it) } }.digest()

    @Test
    fun contentHashHashesEach4MiBBlock() {
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", DropboxApi.contentHash(ByteArray(0).inputStream()))
        val data = ByteArray(4 * 1024 * 1024 + 3) { it.toByte() }
        val expected = sha(sha(data.copyOfRange(0, 4 * 1024 * 1024)), sha(data.copyOfRange(4 * 1024 * 1024, data.size)))
        assertEquals(expected.joinToString("") { "%02x".format(it) }, DropboxApi.contentHash(data.inputStream()))
    }

    @Test
    fun escapesNonAsciiForHeader() {
        val backslash = '\\'
        assertEquals("{\"path\":\"/Pozn${backslash}u00e1mky/${backslash}ud83d${backslash}ude00\"}", DropboxApi.asciiEscape("{\"path\":\"/Poznámky/😀\"}"))
    }
}
