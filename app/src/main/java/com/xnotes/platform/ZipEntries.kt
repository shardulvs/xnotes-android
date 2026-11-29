package com.xnotes.platform

import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.Locale
import java.util.zip.ZipFile

/** The entry at [path], or null when absent; throws past [max] bytes so a zip bomb cannot fill memory. */
internal fun ZipFile.readEntry(path: String, max: Int = 64 * 1024 * 1024): ByteArray? {
    val entry = getEntry(path) ?: return null
    getInputStream(entry).use { input ->
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n < 0) return out.toByteArray()
            if (out.size() + n > max) throw IllegalArgumentException("zip entry too large: $path")
            out.write(buf, 0, n)
        }
    }
}

internal fun ZipFile.asZipRead() = ReaderHtml.ZipRead { readEntry(it) }

/** UTF-8, falling back to the local legacy code page for files that are not (Excel's CSV export). */
internal fun decodeText(bytes: ByteArray, language: String = Locale.getDefault().language): String = try {
    Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).decode(java.nio.ByteBuffer.wrap(bytes)).toString()
} catch (_: CharacterCodingException) {
    val legacy = if (language in setOf("cs", "sk", "pl", "hu", "sl", "hr")) "windows-1250" else "windows-1252"
    String(bytes, Charset.forName(legacy))
}
