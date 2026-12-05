package com.xnotes.platform.sync

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

/**
 * A small HTTP/1.1 server on the loopback address for the sync client's tests: the JDK's own is not
 * on the Android test classpath. [handle] answers each request, or returns null to drop the
 * connection as a network would.
 */
class TestServer(private val handle: (Req) -> Resp?) : AutoCloseable {

    class Req(val method: String, val path: String, val query: String, private val headers: Map<String, String>, val body: ByteArray) {
        fun header(name: String): String? = headers[name.lowercase()]
        val text: String get() = body.toString(Charsets.UTF_8)
    }

    class Resp(val code: Int, val body: String = "", val headers: Map<String, String> = emptyMap())

    private val socket = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
    val base = "http://127.0.0.1:${socket.localPort}"

    init {
        thread(isDaemon = true) {
            while (!socket.isClosed) {
                val s = runCatching { socket.accept() }.getOrNull() ?: break
                thread(isDaemon = true) { s.use { serve(it) } }
            }
        }
    }

    private fun serve(s: Socket) {
        val input = BufferedInputStream(s.getInputStream())
        val out = s.getOutputStream()
        while (true) {
            val line = readLine(input) ?: return
            if (line.isEmpty()) continue
            val parts = line.split(' ')
            val target = parts.getOrElse(1) { "/" }
            val headers = HashMap<String, String>()
            while (true) {
                val h = readLine(input) ?: return
                if (h.isEmpty()) break
                headers[h.substringBefore(':').trim().lowercase()] = h.substringAfter(':').trim()
            }
            val length = headers["content-length"]?.toIntOrNull() ?: 0
            val body = ByteArray(length)
            var at = 0
            while (at < length) {
                val n = input.read(body, at, length - at)
                if (n < 0) return
                at += n
            }
            val req = Req(parts[0], target.substringBefore('?'), target.substringAfter('?', ""), headers, body)
            val resp = runCatching { handle(req) }.getOrElse { Resp(500, it.toString()) } ?: return
            val bytes = resp.body.toByteArray()
            val head = StringBuilder("HTTP/1.1 ${resp.code} X\r\n")
            for ((k, v) in resp.headers) head.append("$k: $v\r\n")
            head.append("Content-Length: ${bytes.size}\r\n\r\n")
            out.write(head.toString().toByteArray())
            out.write(bytes)
            out.flush()
        }
    }

    private fun readLine(input: InputStream): String? {
        val b = ByteArrayOutputStream()
        while (true) {
            val c = input.read()
            if (c < 0) return if (b.size() == 0) null else b.toString()
            if (c == '\n'.code) return b.toString().trimEnd('\r')
            b.write(c)
        }
    }

    override fun close() = socket.close()
}
