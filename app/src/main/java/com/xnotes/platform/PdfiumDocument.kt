package com.xnotes.platform

import android.graphics.Bitmap
import android.graphics.RectF
import com.xnotes.core.model.PdfKey
import com.xnotes.core.pdf.PageText
import com.xnotes.core.pdf.PdfPageGeometry
import com.xnotes.core.search.SearchText
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

enum class PdfOpenError { FILE, FORMAT, PASSWORD, SECURITY, UNKNOWN }

class PdfiumDocument private constructor(
    val file: File,
    private val pdfium: PdfiumThread,
) : AutoCloseable {
    private class Opened(val pageCount: Int, val error: PdfOpenError?)

    private val lifetime = CancelToken()
    private val closed = AtomicBoolean(false)

    private var handle = 0L

    private val opening = pdfium.submit(PdfPriority.INTERACTIVE, lifetime) { openNative() }

    init {
        live.add(this)
    }

    val pageCount: Int get() = opened().pageCount

    val error: PdfOpenError? get() = opened().error

    private fun opened(): Opened = opening.await() ?: NOT_OPENED

    private fun openNative(): Opened {
        if (!PdfiumNative.loaded) return NOT_OPENED
        val t0 = System.nanoTime()
        val out = IntArray(2)
        val h = PdfiumNative.nativeOpen(file.path, out)
        if (h == 0L) return Opened(0, errorOf(out[0]))
        handle = h
        openCount.incrementAndGet()
        lastOpenMs = (System.nanoTime() - t0) / 1_000_000
        return Opened(out[1], null)
    }

    fun pageSizes(
        from: Int = 0, count: Int = Int.MAX_VALUE, priority: PdfPriority = PdfPriority.INTERACTIVE,
    ): FloatArray? = withHandle(priority) { PdfiumNative.nativePageSizes(it, from, count) }

    fun imageRects(key: Int, priority: PdfPriority): FloatArray? =
        withHandle(priority) { PdfiumNative.nativeImageRects(it, PdfKey.index(key), PdfKey.turn(key)) }

    fun links(key: Int, priority: PdfPriority): List<PdfLink>? = withHandle(priority) { handle ->
        val parts = PdfiumNative.nativeLinks(handle, PdfKey.index(key), PdfKey.turn(key)) ?: return@withHandle null
        val boxes = parts[0] as FloatArray
        val dests = parts[1] as IntArray
        val uris = parts[2] as Array<*>
        List(dests.size) { i ->
            val rect = RectF(boxes[4 * i], boxes[4 * i + 1], boxes[4 * i + 2], boxes[4 * i + 3])
            val uri = (uris[i] as ByteArray?)?.toString(Charsets.UTF_8)
            PdfLink(rect, uri, dests[i].takeIf { it >= 0 && uri == null })
        }
    }

    fun pageText(key: Int, priority: PdfPriority): PageText? = withHandle(priority) { handle ->
        val t0 = System.nanoTime()
        val parts = PdfiumNative.nativePageText(handle, PdfKey.index(key), PdfKey.turn(key)) ?: return@withHandle null
        lastTextMs = (System.nanoTime() - t0) / 1_000_000
        PageText(parts[0] as IntArray, parts[1] as FloatArray, parts[2] as ByteArray, parts[3] as FloatArray?)
    }

    fun pageGeometry(key: Int, priority: PdfPriority): PdfPageGeometry? {
        val m = withHandle(priority) { PdfiumNative.nativePageGeometry(it, PdfKey.index(key), PdfKey.turn(key)) } ?: return null
        return PdfPageGeometry(m[0], m[1], m[2], m[3], m[4], m[5])
    }

    fun searchText(key: Int, priority: PdfPriority): SearchText? {
        val parts = withHandle(priority) { PdfiumNative.nativePageChars(it, PdfKey.index(key)) } ?: return null
        return SearchText.ofPdf(parts[0] as IntArray, parts[1] as ByteArray)
    }

    fun attachmentNames(priority: PdfPriority): List<String> =
        withHandle(priority) { PdfiumNative.nativeAttachmentNames(it) }?.toList().orEmpty()

    @Synchronized
    fun outline(maxEntries: Int, priority: PdfPriority): List<PdfOutlineEntry>? {
        val out = ArrayList<PdfOutlineEntry>()
        var restart = true
        while (true) {
            val parts = withHandle(priority) { PdfiumNative.nativeOutline(it, maxEntries, SLICE_MS, restart) }
                ?: return null
            restart = false
            val titles = parts[0] as Array<*>
            if (titles.isEmpty()) return out
            val pages = parts[1] as IntArray
            val levels = parts[2] as IntArray
            for (i in titles.indices) {
                val title = (titles[i] as String).trim()
                if (title.isNotEmpty()) out += PdfOutlineEntry(title, pages[i], levels[i])
            }
        }
    }

    fun render(
        key: Int, bitmap: Bitmap, fullW: Int, fullH: Int, left: Int, top: Int,
        priority: PdfPriority, token: CancelToken? = null,
    ): Boolean = withHandle(priority, token) {
        PdfiumNative.nativeRender(it, PdfKey.index(key), PdfKey.turn(key), bitmap, fullW, fullH, left, top, lifetime, token)
    } ?: false

    private fun <T> withHandle(priority: PdfPriority, token: CancelToken? = null, body: (Long) -> T): T? {
        val tokens = if (token == null) arrayOf(lifetime) else arrayOf(lifetime, token)
        return pdfium.call(priority, *tokens) { if (handle == 0L) null else body(handle) }
    }

    fun trim() {
        pdfium.submit(PdfPriority.INTERACTIVE, lifetime) { if (handle != 0L) PdfiumNative.nativeTrim(handle) }
    }

    private var closing:PdfiumTask<Unit>?=null

    @Synchronized
    private fun beginClose():PdfiumTask<Unit> {
        closing?.let {return it}
        closed.set(true)
        live.remove(this)
        lifetime.cancel()
        // Behind what is on screen: freeing a big book takes tens of ms.
        return pdfium.submit(PdfPriority.THUMBNAIL) {
            if (handle != 0L) {
                PdfiumNative.nativeClose(handle)
                handle = 0L
                openCount.decrementAndGet()
            }
            Unit
        }.also {closing=it}
    }

    override fun close() {beginClose()}

    fun closeAndAwait() {beginClose().awaitUninterruptibly()}

    companion object {
        private const val SLICE_MS = 8

        private val NOT_OPENED = Opened(0, PdfOpenError.UNKNOWN)
        private val openCount = AtomicInteger()

        private val live: MutableSet<PdfiumDocument> = ConcurrentHashMap.newKeySet()
        @Volatile private var lastOpenMs = -1L
        @Volatile private var lastTextMs = -1L

        fun open(file: File): PdfiumDocument = PdfiumDocument(file, PdfiumThread.shared)

        fun trimAll() {
            for (doc in live) doc.trim()
        }

        val hud: String
            get() = "%.10s  docs %d  pages %d  open %s  text %s".format(
                PdfiumNative.revision, openCount.get(),
                if (PdfiumNative.loaded) PdfiumNative.nativeLoadedPages() else 0,
                if (lastOpenMs < 0) "-" else "$lastOpenMs ms",
                if (lastTextMs < 0) "-" else "$lastTextMs ms",
            )

        private fun errorOf(code: Int): PdfOpenError = when (code) {
            2 -> PdfOpenError.FILE
            3 -> PdfOpenError.FORMAT
            4 -> PdfOpenError.PASSWORD
            5 -> PdfOpenError.SECURITY
            else -> PdfOpenError.UNKNOWN
        }
    }
}
