package com.xnotes.platform.sync

import com.xnotes.platform.sync.TestServer.Resp
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest

/** The Drive client against a local stand-in for Drive's REST API: the requests it makes and how it reads the answers. */
class DriveApiTest {

    private var server: TestServer? = null

    private fun drive(handle: (TestServer.Req) -> Resp?): DriveApi {
        val s = TestServer(handle)
        server = s
        return DriveApi({ "token" }, api = "${s.base}/drive/v3", uploads = "${s.base}/upload/drive/v3", chunk = 256L * 1024)
    }

    @After fun stop() {
        server?.close()
    }

    private fun md5(b: ByteArray) = MessageDigest.getInstance("MD5").digest(b).joinToString("") { "%02x".format(it) }

    @Test fun aResumableUploadSendsEveryChunkAndPicksUpAfterADroppedConnection() {
        val content = ByteArray(700 * 1024) { (it * 31 % 251).toByte() }
        val file = File.createTempFile("upload", ".bin").apply { writeBytes(content); deleteOnExit() }
        val received = ByteArrayOutputStream()
        var dropped = false
        var started: JSONObject? = null
        var override: String? = null
        val total = content.size
        fun done() = Resp(200, """{"id":"f1","headRevisionId":"r2","md5Checksum":"${md5(received.toByteArray())}"}""")
        val api = drive { req ->
            when (req.path) {
                "/upload/drive/v3/files/f1" -> {
                    override = req.header("X-HTTP-Method-Override")
                    started = JSONObject(req.text)
                    assertEquals(total.toString(), req.header("X-Upload-Content-Length"))
                    assertTrue(req.query.contains("uploadType=resumable"))
                    Resp(200, headers = mapOf("Location" to "${server!!.base}/session"))
                }
                "/session" -> {
                    val range = req.header("Content-Range")!!
                    if (range.startsWith("bytes */")) {
                        if (received.size() == total) done()
                        else Resp(308, headers = if (received.size() > 0) mapOf("Range" to "bytes=0-${received.size() - 1}") else emptyMap())
                    } else {
                        val from = range.removePrefix("bytes ").substringBefore('-').toInt()
                        assertEquals("a chunk starts where Drive said it got to", received.size(), from)
                        // The second chunk is lost on the way once: the client asks where Drive got to and sends it again.
                        if (from > 0 && !dropped) {
                            dropped = true
                            null
                        } else {
                            received.write(req.body)
                            if (received.size() == total) done() else Resp(308, headers = mapOf("Range" to "bytes=0-${received.size() - 1}"))
                        }
                    }
                }
                else -> Resp(404)
            }
        }
        val progress = ArrayList<Float>()
        val sent = api.upload("f1", null, null, "application/octet-stream", mapOf("xnotesDevice" to "Tab"), null, file, { progress += it })
        assertArrayEquals(content, received.toByteArray())
        assertTrue(dropped)
        assertEquals("f1", sent.id)
        assertEquals("r2", sent.revision)
        assertEquals(md5(content), sent.md5)
        assertEquals("PATCH", override)
        assertTrue("a new version keeps its name", started?.has("name") == false)
        assertEquals("Tab", started?.getJSONObject("properties")?.getString("xnotesDevice"))
        assertTrue(progress.isNotEmpty() && progress.last() <= 1f)
    }

    @Test fun aNewFileIsMadeInItsFolderWithItsCover() {
        val file = File.createTempFile("upload", ".bin").apply { writeBytes(byteArrayOf(1, 2, 3)); deleteOnExit() }
        var meta: JSONObject? = null
        var method: String? = null
        var sent: ByteArray? = null
        val api = drive { req ->
            when (req.path) {
                "/upload/drive/v3/files" -> {
                    method = req.method + (req.header("X-HTTP-Method-Override") ?: "")
                    meta = JSONObject(req.text)
                    Resp(200, headers = mapOf("Location" to "${server!!.base}/session"))
                }
                "/session" -> {
                    sent = req.body
                    Resp(201, """{"id":"new","headRevisionId":"r1","md5Checksum":"x"}""")
                }
                else -> Resp(404)
            }
        }
        val made = api.upload(null, "Week 1.xnote", "parent", "application/octet-stream", emptyMap(), byteArrayOf(9, 9), file)
        assertEquals("new", made.id)
        assertEquals("POST", method)
        assertArrayEquals(byteArrayOf(1, 2, 3), sent)
        assertEquals("Week 1.xnote", meta?.getString("name"))
        assertEquals("parent", meta?.getJSONArray("parents")?.getString(0))
        assertEquals("image/png", meta?.getJSONObject("contentHints")?.getJSONObject("thumbnail")?.getString("mimeType"))
    }

    @Test fun listingFollowsEveryPage() {
        val api = drive { req ->
            assertEquals("Bearer token", req.header("Authorization"))
            if (req.query.contains("pageToken=p2")) {
                Resp(200, """{"files":[{"id":"b","name":"b.xnote","mimeType":"application/octet-stream","parents":["top"],"size":"5","modifiedTime":"2026-12-01T10:00:00Z","properties":{"xnotesPaused":"1"}}]}""")
            } else {
                Resp(200, """{"nextPageToken":"p2","files":[{"id":"a","name":"A","mimeType":"application/vnd.google-apps.folder","parents":["top"]}]}""")
            }
        }
        val all = api.listAll()
        assertEquals(listOf("a", "b"), all.map { it.id })
        assertTrue(all[0].folder)
        assertEquals(5L, all[1].size)
        assertEquals("1", all[1].properties["xnotesPaused"])
        assertEquals(java.time.Instant.parse("2026-12-01T10:00:00Z").toEpochMilli(), all[1].modified)
    }

    @Test fun changesAreCountedAcrossPages() {
        val api = drive { req ->
            if (req.query.contains("pageToken=n")) Resp(200, """{"newStartPageToken":"t9","changes":[{"fileId":"c"}]}""")
            else Resp(200, """{"nextPageToken":"n","changes":[{"fileId":"a"},{"fileId":"b"}]}""")
        }
        assertEquals(3 to "t9", api.changes("t1"))
    }

    @Test fun aFileGoneOrTrashedIsNull() {
        val api = drive { req ->
            when (req.path) {
                "/drive/v3/files/gone" -> Resp(404, """{"error":{"code":404,"message":"File not found","errors":[{"reason":"notFound"}]}}""")
                else -> Resp(200, """{"id":"binned","name":"x","trashed":true}""")
            }
        }
        assertNull(api.get("gone"))
        assertNull(api.get("binned"))
    }

    @Test fun aFullDriveIsToldApart() {
        val api = drive { Resp(403, """{"error":{"code":403,"message":"The user's Drive storage quota has been exceeded.","errors":[{"reason":"storageQuotaExceeded"}]}}""") }
        try {
            api.update("f", trashed = true)
            fail("no error")
        } catch (e: GoogleException) {
            assertTrue(e.full)
            assertEquals(403, e.code)
        }
    }

    @Test fun anExpiredTokenIsASignOut() {
        val api = drive { Resp(401, """{"error":{"code":401,"message":"Invalid Credentials","errors":[{"reason":"authError"}]}}""") }
        try {
            api.listAll()
            fail("no error")
        } catch (e: GoogleException) {
            assertTrue(e.signedOut)
        }
    }

    @Test fun anUpdateGoesAsAPatchWithItsMoves() {
        var seen = ""
        var body: JSONObject? = null
        val api = drive { req ->
            seen = req.method + " " + req.header("X-HTTP-Method-Override") + " " + req.query
            body = JSONObject(req.text)
            Resp(200, """{"id":"f","name":"New.xnote"}""")
        }
        api.update("f", name = "New.xnote", addParent = "to", removeParent = "from", properties = mapOf("xnotesPaused" to null))
        assertTrue(seen, seen.startsWith("POST PATCH"))
        assertTrue(seen, seen.contains("addParents=to") && seen.contains("removeParents=from"))
        assertEquals("New.xnote", body?.getString("name"))
        assertTrue(body?.getJSONObject("properties")?.isNull("xnotesPaused") == true)
    }

    @Test fun aRevisionsContentComesDown() {
        val api = drive { req ->
            assertEquals("/drive/v3/files/f/revisions/r1", req.path)
            assertTrue(req.query.contains("alt=media"))
            Resp(200, "old version")
        }
        val out = ByteArrayOutputStream()
        api.download("f", out, revision = "r1")
        assertEquals("old version", out.toString())
    }

    @Test fun revisionsComeOldestFirstAcrossPages() {
        val api = drive { req ->
            if (req.query.contains("pageToken=more")) Resp(200, """{"revisions":[{"id":"r3","md5Checksum":"c"}]}""")
            else Resp(200, """{"nextPageToken":"more","revisions":[{"id":"r1","md5Checksum":"a"},{"id":"r2","md5Checksum":"b"}]}""")
        }
        assertEquals(listOf("r1", "r2", "r3"), api.revisions("f").map { it.id })
    }
}
