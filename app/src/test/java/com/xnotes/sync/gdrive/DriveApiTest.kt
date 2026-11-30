package com.xnotes.sync.gdrive

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DriveApiTest {
    @Test
    fun parsesFoldersAndFiles() {
        val files = JSONArray(
            """[
            {"id":"f1","name":"Notes","mimeType":"application/vnd.google-apps.folder","modifiedTime":"2026-11-03T10:00:00Z"},
            {"id":"n1","name":"My note.xnote","mimeType":"application/octet-stream","size":"1234","modifiedTime":"2026-11-03T10:00:05.123Z","md5Checksum":"abc"}
            ]""",
        )
        val e = DriveApi.parseFiles(files)
        assertEquals(DriveApi.Entry("f1", "Notes", true, 0, 1793700000000, null), e[0])
        assertEquals(DriveApi.Entry("n1", "My note.xnote", false, 1234, 1793700005123, "abc"), e[1])
    }

    @Test
    fun hashIsLowercaseMd5Hex() {
        val f = File.createTempFile("drive", null).apply { writeText("hello"); deleteOnExit() }
        assertEquals("5d41402abc4b2a76b9719d911017c592", DriveStorage(DriveApi { "" }).hash(f))
    }

    @Test
    fun retriesRateLimitsAndServerErrorsOnly() {
        assertTrue(DriveApi.isRetryable(429, ""))
        assertTrue(DriveApi.isRetryable(503, ""))
        assertTrue(DriveApi.isRetryable(403, """{"reason":"userRateLimitExceeded"}"""))
        assertFalse(DriveApi.isRetryable(403, """{"reason":"insufficientPermissions"}"""))
        assertFalse(DriveApi.isRetryable(404, ""))
    }
}
