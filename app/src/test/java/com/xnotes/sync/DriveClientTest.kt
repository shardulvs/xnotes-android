package com.xnotes.sync

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

/**
 * The Drive protocol against a transport that never opens a socket: every answer below is
 * written by hand, and nobody's Drive is anywhere near it. What is held here is what a real
 * sync would otherwise discover in front of a library — the ranges a resumable upload resumes
 * from, which refusals are worth waiting out, and that a token is refreshed once and not
 * argued with.
 */
class DriveClientTest {

    @get:Rule val folder = TemporaryFolder()

    /** A transport that answers from a script and remembers what it was asked. */
    private class Scripted(vararg answers: (DriveHttpRequest) -> DriveHttpResponse) : DriveTransport {
        private val held = ArrayDeque(answers.toList())
        val requests = ArrayList<DriveHttpRequest>()

        override fun execute(request: DriveHttpRequest): DriveHttpResponse {
            requests.add(request)
            val next = held.removeFirstOrNull() ?: throw AssertionError("unscripted request: ${request.method} ${request.url}")
            return next(request)
        }
    }

    private fun answer(status: Int, body: String = "", headers: Map<String, String> = emptyMap()) =
        DriveHttpResponse(status, headers, body.toByteArray(Charsets.UTF_8).inputStream())

    private fun fileJson(id: String = "id-1", name: String = "a.xnote", md5: String = "a".repeat(32), size: Long = 10) =
        """{"id":"$id","name":"$name","mimeType":"application/octet-stream","parents":["root-1"],""" +
            """"md5Checksum":"$md5","size":"$size","trashed":false,"createdTime":"2026-12-11T00:00:00.000Z"}"""

    private val slept = ArrayList<Long>()

    private fun client(transport: DriveTransport, reauthorize: (String) -> String? = { null }) =
        DriveClient("token-1", reauthorize, transport, sleeper = { slept.add(it) }, jitterMs = { 0L })

    private fun bodyOf(request: DriveHttpRequest): String =
        (request.body as DriveBody.Bytes).bytes.toString(Charsets.UTF_8)

    @Test fun aListingWithNoFilesArrayIsNotAnEmptyDrive() {
        // A blank or mangled answer must never read as "Drive holds nothing": below the
        // mass-deletion guard's count, that reading would plan a library away.
        for (held in listOf(JSONObject(), JSONObject().put("incompleteSearch", true).put("files", org.json.JSONArray()))) {
            try {
                parseDriveFileList(held)
                fail("believed $held")
            } catch (_: DriveException) {
            }
        }
        val (files, next) = parseDriveFileList(JSONObject().put("files", org.json.JSONArray()))
        assertTrue(files.isEmpty())
        assertNull(next)
    }

    @Test fun aFileIsReadAsDriveSpellsIt() {
        val held = parseDriveFile(
            JSONObject(
                """{"id":"x","name":"線型代数.xnote","mimeType":"application/octet-stream","parents":["p"],""" +
                    """"md5Checksum":"${"A".repeat(32)}","size":"12345678901","appProperties":{"xnotes_root":"1"}}""",
            ),
        )
        assertEquals("a".repeat(32), held.md5) // the ledger's hashes are lowercase, whoever spelled them
        assertEquals(12_345_678_901L, held.size) // a string in the JSON, and larger than an Int
        assertEquals(listOf("p"), held.parents)
        assertEquals("1", held.appProperties["xnotes_root"])
        assertFalse(held.isFolder)

        val folderHeld = parseDriveFile(JSONObject("""{"id":"f","name":"Lectures","mimeType":"$DRIVE_FOLDER_MIME"}"""))
        assertTrue(folderHeld.isFolder)
        assertNull(folderHeld.md5)
        assertNull(folderHeld.size)
    }

    @Test fun aFileWithNoIdentityIsNotSkippedInSilence() {
        for (held in listOf(
            """{"name":"a.xnote","mimeType":"application/octet-stream"}""",
            """{"id":"x","mimeType":"application/octet-stream"}""",
            """{"id":"x","name":"a.xnote"}""",
            """{"id":"x","name":"a.xnote","mimeType":"application/octet-stream","size":"large"}""",
        )) {
            try {
                parseDriveFile(JSONObject(held))
                fail("believed $held")
            } catch (_: DriveException) {
                // Skipping it would tell the planner a file was deleted.
            }
        }
    }

    @Test fun queriesAreEncodedAndTheRootIsAskedForByProperty() {
        assertEquals("a\\'b\\\\c", escapeDriveQueryValue("a'b\\c"))
        assertTrue(driveRootQuery().contains("appProperties has { key='xnotes_root' and value='1' }"))
        assertTrue(driveRootQuery().contains("trashed = false"))
        val url = driveListUrl("trashed = false", "page/2+")
        assertTrue(url, url.contains("q=trashed+%3D+false"))
        assertTrue(url, url.contains("pageToken=page%2F2%2B"))
        assertTrue(url, url.contains("md5Checksum"))
        assertEquals("a%20b", drivePathSegment("a b"))
    }

    @Test fun aListFollowsItsPagesAndCarriesTheToken() {
        val transport = Scripted(
            { answer(200, """{"nextPageToken":"two","files":[${fileJson("id-1")}]}""") },
            { answer(200, """{"files":[${fileJson("id-2", "b.xnote")}]}""") },
        )
        val held = client(transport).listAll()
        assertEquals(listOf("id-1", "id-2"), held.map { it.id })
        assertEquals("Bearer token-1", transport.requests.first().headers["Authorization"])
        assertTrue(transport.requests[1].url.contains("pageToken=two"))
    }

    @Test fun rootsComeBackOldestFirstHoweverDriveListedThem() {
        fun root(id: String, created: String) =
            """{"id":"$id","name":"XNotes","mimeType":"$DRIVE_FOLDER_MIME","createdTime":"$created"}"""
        val transport = Scripted({
            answer(200, """{"files":[${root("newer", "2026-12-11T01:00:00.000Z")},${root("older", "2026-12-10T01:00:00.000Z")}]}""")
        })
        // Two devices must pick one folder, so the order cannot be Drive's mood.
        assertEquals(listOf("older", "newer"), client(transport).findRoots().map { it.id })
    }

    @Test fun aRefusedTokenIsReplacedOnceAndNotArguedWith() {
        val stale = ArrayList<String>()
        val transport = Scripted(
            { answer(401, """{"error":{"message":"Invalid Credentials"}}""") },
            { answer(200, fileJson()) },
        )
        val held = client(transport) { stale.add(it); "token-2" }.file("id-1")
        assertEquals("id-1", held?.id)
        assertEquals(listOf("token-1"), stale) // cleared by the caller, who is told which one
        assertEquals("Bearer token-2", transport.requests[1].headers["Authorization"])

        // A second refusal is a grant that is gone, and it stops the sync rather than failing
        // every file in the library one at a time.
        var asked = 0
        val refusing = Scripted({ answer(401) }, { answer(401) }, { answer(200, fileJson()) })
        try {
            client(refusing) { asked++; "token-2" }.file("id-1")
            fail("a gone grant was believed")
        } catch (_: DriveAuthException) {
            assertEquals(1, asked)
            assertEquals(2, refusing.requests.size)
        }
    }

    @Test fun consentThatWouldNeedTheUserStopsTheSync() {
        val transport = Scripted({ answer(401) })
        try {
            client(transport) { null }.listAll()
            fail("synced without a grant")
        } catch (_: DriveAuthException) {
            // The settings screen asks in the open; nothing here works around it.
        }
    }

    @Test fun waitingIsForRateLimitsAndNotForRefusals() {
        assertTrue(isRetryableDriveStatus(429, emptySet()))
        assertTrue(isRetryableDriveStatus(503, emptySet()))
        assertTrue(isRetryableDriveStatus(403, setOf("userRateLimitExceeded")))
        assertFalse(isRetryableDriveStatus(403, setOf("insufficientFilePermissions")))
        assertFalse(isRetryableDriveStatus(403, emptySet()))
        assertFalse(isRetryableDriveStatus(404, emptySet()))
        assertEquals(1000L, driveRetryDelayMs(1))
        assertEquals(2000L, driveRetryDelayMs(2))
        assertEquals(32_000L, driveRetryDelayMs(9))
        assertEquals(7000L, driveRetryDelayMs(1, retryAfterSeconds = 7))
        assertEquals(60_000L, driveRetryDelayMs(1, retryAfterSeconds = 86_400))

        val transport = Scripted(
            { answer(429, """{"error":{"errors":[{"reason":"rateLimitExceeded"}]}}""", mapOf("Retry-After" to "3")) },
            { answer(403, """{"error":{"errors":[{"reason":"userRateLimitExceeded"}]}}""") },
            { answer(200, fileJson()) },
        )
        assertEquals("id-1", client(transport).file("id-1")?.id)
        assertEquals(listOf(3000L, 2000L), slept)

        val refused = Scripted({ answer(403, """{"error":{"message":"No.","errors":[{"reason":"insufficientFilePermissions"}]}}""") })
        try {
            client(refused).file("id-1")
            fail("a refusal was retried into a success")
        } catch (e: DriveException) {
            assertEquals(1, refused.requests.size)
            assertTrue(e.message!!, e.message!!.contains("No.")) // Drive's own words, for the user
        }
    }

    @Test fun aCreationWhoseAnswerWasLostIsNotMadeTwice() {
        val transport = Scripted({ answer(500, """{"error":{"message":"Backend Error"}}""") })
        try {
            client(transport).createFolder("Lectures", "root-1")
            fail("a folder was created twice on a hope")
        } catch (_: DriveException) {
            assertEquals(1, transport.requests.size)
        }
        // A rate limit created nothing, and is waited out.
        val limited = Scripted(
            { answer(429) },
            { answer(200, """{"id":"f","name":"Lectures","mimeType":"$DRIVE_FOLDER_MIME"}""") },
        )
        assertEquals("f", client(limited).createFolder("Lectures", "root-1").id)
        val made = JSONObject(bodyOf(limited.requests[1]))
        assertEquals("Lectures", made.getString("name"))
        assertEquals(DRIVE_FOLDER_MIME, made.getString("mimeType"))
        assertEquals("root-1", made.getJSONArray("parents").getString(0))
    }

    @Test fun aDeletionIsATripToTheTrash() {
        val transport = Scripted({ answer(200, fileJson()) })
        client(transport).trash("id-1")
        val request = transport.requests.single()
        assertEquals("PATCH", request.method)
        assertTrue(JSONObject(bodyOf(request)).getBoolean("trashed"))
    }

    @Test fun aMoveNamesBothParentsOnlyWhereItMoves() {
        val transport = Scripted({ answer(200, fileJson()) }, { answer(200, fileJson()) })
        val held = client(transport)
        held.move("id-1", "b.xnote", addParent = "there", removeParent = "here")
        assertTrue(transport.requests[0].url, transport.requests[0].url.contains("addParents=there"))
        assertTrue(transport.requests[0].url, transport.requests[0].url.contains("removeParents=here"))
        assertEquals("b.xnote", JSONObject(bodyOf(transport.requests[0])).getString("name"))
        held.move("id-1", "c.xnote", addParent = "here", removeParent = "here")
        assertFalse(transport.requests[1].url.contains("addParents"))
    }

    @Test fun rangesAreReadAndWrittenAsDriveCountsThem() {
        assertEquals(262_144L, parseUploadRange("bytes=0-262143"))
        assertNull(parseUploadRange(null))
        assertNull(parseUploadRange("bytes=100-200"))
        assertEquals("bytes 0-99/250", uploadContentRange(0, 100, 250))
        assertEquals("bytes 200-249/250", uploadContentRange(200, 50, 250))
        assertEquals("bytes */0", uploadContentRange(0, 0, 0))
        assertEquals(0L, DRIVE_CHUNK_BYTES % (256L * 1024)) // Drive's rule for every chunk but the last
        assertEquals(50L, uploadChunkLength(200, 250))
        assertEquals("application/pdf", mimeTypeForPath("a.PDF"))
        assertEquals("application/json", mimeTypeForPath(".xnote/pins.json"))
        assertEquals("application/octet-stream", mimeTypeForPath("a.xnote"))
    }

    @Test fun anUploadResumesFromWhatDriveSaysItHolds() {
        val source = File(folder.root, "lecture.xnote").apply { writeBytes(ByteArray(100) { it.toByte() }) }
        val transport = Scripted(
            { answer(200, "", mapOf("Location" to "https://upload.example/session")) },
            // Forty bytes landed of the hundred sent: Drive's count, not ours, is the offset.
            { answer(308, "", mapOf("Range" to "bytes=0-39")) },
            { answer(200, fileJson(size = 100)) },
        )
        val held = client(transport).uploadNew(source, "lecture.xnote", "root-1", "application/octet-stream")
        assertEquals("id-1", held.id)
        val start = transport.requests[0]
        assertEquals("POST", start.method)
        assertTrue(start.url.contains("uploadType=resumable"))
        assertEquals("100", start.headers["X-Upload-Content-Length"])
        assertEquals("lecture.xnote", JSONObject(bodyOf(start)).getString("name"))
        assertEquals("bytes 0-99/100", transport.requests[1].headers["Content-Range"])
        assertEquals("bytes 40-99/100", transport.requests[2].headers["Content-Range"])
        val slice = transport.requests[2].body as DriveBody.Slice
        assertEquals(40L, slice.offset)
        assertEquals(60L, slice.length)
    }

    @Test fun anInterruptedUploadAsksBeforeItSendsAnythingAgain() {
        val source = File(folder.root, "a.xnote").apply { writeBytes(ByteArray(100)) }
        val transport = Scripted(
            { answer(200, "", mapOf("Location" to "https://upload.example/session")) },
            { throw IOException("connection reset") },
            // The question, and its answer: most of it had landed after all.
            { answer(308, "", mapOf("Range" to "bytes=0-79")) },
            { answer(200, fileJson(size = 100)) },
        )
        assertEquals("id-1", client(transport).uploadUpdate("id-1", source, "application/octet-stream").id)
        assertEquals("PATCH", transport.requests[0].method)
        assertEquals("{}", bodyOf(transport.requests[0])) // new bytes; the name and place are not this call's
        assertEquals("bytes */100", transport.requests[2].headers["Content-Range"])
        assertEquals("bytes 80-99/100", transport.requests[3].headers["Content-Range"])
        assertEquals(listOf(1000L), slept)
    }

    @Test fun aForgottenSessionEndsTheFileRatherThanStartingOverInSecret() {
        val source = File(folder.root, "a.xnote").apply { writeBytes(ByteArray(10)) }
        val transport = Scripted(
            { answer(200, "", mapOf("Location" to "https://upload.example/session")) },
            { answer(404) },
        )
        try {
            client(transport).uploadNew(source, "a.xnote", "root-1", "application/octet-stream")
            fail("a dead session was believed")
        } catch (e: DriveException) {
            assertTrue(e.message!!, e.message!!.contains("next sync"))
        }
    }

    @Test fun anEmptyFileStillTravelsResumably() {
        val source = File(folder.root, "empty.json").apply { writeBytes(ByteArray(0)) }
        val transport = Scripted(
            { answer(200, "", mapOf("Location" to "https://upload.example/session")) },
            { answer(200, fileJson(name = "empty.json", size = 0)) },
        )
        assertEquals(0L, client(transport).uploadNew(source, "empty.json", "root-1", "application/json").size)
        assertEquals("bytes */0", transport.requests[1].headers["Content-Range"])
    }

    @Test fun aDownloadResumesAndAWholeAnswerIsBelievedInstead() {
        val dest = File(folder.root, "a.part").apply { writeBytes("0123".toByteArray()) }
        val transport = Scripted({ answer(206, "456789") })
        client(transport).download("id-1", dest, expectedSize = 10)
        assertEquals("bytes=4-", transport.requests.single().headers["Range"])
        assertEquals("0123456789", dest.readText())

        // A server that ignores the range: appending a whole file to half of itself is the one
        // outcome worse than sending it twice.
        val again = Scripted({ answer(200, "abcdefghij") })
        client(again).download("id-1", dest.apply { writeBytes("0123".toByteArray()) }, expectedSize = 10)
        assertEquals("abcdefghij", dest.readText())
    }

    @Test fun aFileThatIsNotThereIsNullAndNotAnEmptyLibrary() {
        assertNull(client(Scripted({ answer(404) })).file("gone"))
        try {
            client(Scripted({ answer(404) })).download("gone", File(folder.root, "x.part"), 10)
            fail("downloaded a file that is not there")
        } catch (e: DriveException) {
            assertEquals(404, e.status)
        }
    }
}
