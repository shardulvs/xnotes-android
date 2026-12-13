package com.xnotes.platform

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import com.xnotes.canvas.PdfPageFilter
import com.xnotes.core.model.PdfKey
import com.xnotes.core.model.TextMarkup
import com.xnotes.core.pdf.MarkupPainter
import com.xnotes.core.pdf.PdfPageGeometry
import com.xnotes.core.search.SearchText
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

data class PdfLink(val rect: RectF, val url: String?, val destPage: Int?)

class PdfSource private constructor(
    val file: File,
    private val pdf: PdfiumDocument,
) {
    val pageCount: Int get() = pdf.pageCount

    val openError: PdfOpenError? get() = pdf.error

    val text = PageTextCache { pdf.pageText(it, PdfPriority.INTERACTIVE) }

    fun searchText(index: Int): SearchText? {
        if (closed) return null
        text.peek(index)?.let { return SearchText.of(it) }
        return pdf.searchText(index, PdfPriority.SEARCH)
    }

    private val pageSizes = ConcurrentHashMap<Int, Pair<Float, Float>>()

    private val geometries = ConcurrentHashMap<Int, PdfPageGeometry>()

    fun pageGeometry(index: Int): PdfPageGeometry? {
        geometries[index]?.let { return it }
        if (closed) return null
        return pdf.pageGeometry(index, PdfPriority.THUMBNAIL)?.also { geometries[index] = it }
    }

    private val imageRects = ConcurrentHashMap<Int, FloatArray>()

    private class PageLinks(val index: Int, val links: List<PdfLink>)

    @Volatile private var current: PageLinks? = null

    @Volatile private var desiredLinkPage = -1

    private val linkPumpActive = AtomicBoolean(false)

    private var linksExecutor: ExecutorService? = null

    private val executorLock = Any()

    @Volatile private var closed = false

    fun pageSizePoints(index: Int): Pair<Float, Float>? {
        pageSizes[index]?.let { return it }
        if (closed) return null
        val s = pdf.pageSizes(PdfKey.index(index), 1, priority())?.takeIf { it.size == 2 } ?: return null
        val size = if (PdfKey.turn(index) % 2 == 1) s[1] to s[0] else s[0] to s[1]
        return size.also { pageSizes[index] = it }
    }

    fun allPageSizePoints(): FloatArray? {
        val n = pageCount
        val out = FloatArray(2 * n)
        for (from in 0 until n step SIZES_PER_READ) {
            if (closed) return null
            val part = pdf.pageSizes(from, SIZES_PER_READ, priority()) ?: return null
            part.copyInto(out, 2 * from)
        }
        return out
    }

    fun renderPage(
        index: Int,
        widthPx: Int,
        heightPx: Int,
        filter: PdfPageFilter = PdfPageFilter.NONE,
        markups: List<TextMarkup> = emptyList(),
    ): AndroidRasterSurface? {
        val w = widthPx.coerceIn(1, MAX_DIM)
        val h = heightPx.coerceIn(1, MAX_DIM)
        return render(index, w, h, 0, 0, w, h, filter, markups)
    }

    fun renderRegion(
        index: Int,
        pxPerPt: Double,
        regionLeftPx: Int,
        regionTopPx: Int,
        regionWpx: Int,
        regionHpx: Int,
        filter: PdfPageFilter = PdfPageFilter.NONE,
        markups: List<TextMarkup> = emptyList(),
    ): AndroidRasterSurface? {
        val (wPts, hPts) = pageSizePoints(index) ?: return null
        val fullW = (wPts * pxPerPt).roundToInt()
        val fullH = (hPts * pxPerPt).roundToInt()
        if (fullW <= 0 || fullH <= 0) return null
        return render(
            index, fullW, fullH, regionLeftPx, regionTopPx,
            regionWpx.coerceIn(1, MAX_DIM), regionHpx.coerceIn(1, MAX_DIM), filter, markups,
        )
    }

    private fun render(
        index: Int, fullW: Int, fullH: Int, left: Int, top: Int, w: Int, h: Int, filter: PdfPageFilter,
        markups: List<TextMarkup>,
    ): AndroidRasterSurface? {
        if (closed) return null
        // Read before the render, which then finds the page already loaded.
        val images = if (filter.stampImages) imageRectsFor(index) else null
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        if (!pdf.render(index, bmp, fullW, fullH, left, top, priority())) {
            bmp.recycle()
            return null
        }
        if (markups.isNotEmpty()) paintMarkups(bmp, markups, index, fullW, fullH, left, top)
        val m = filter.pageMatrix ?: return AndroidRasterSurface(bmp)

        val filtered = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(filtered).drawBitmap(bmp, 0f, 0f, matrixPaint(m))
        val size = pageSizePoints(index)
        if (images != null && images.isNotEmpty() && size != null && size.first > 0f && size.second > 0f) {
            stampOriginalImages(filtered, bmp, images, fullW / size.first, fullH / size.second, left, top)
        }
        bmp.recycle()
        return AndroidRasterSurface(filtered)
    }

    private fun paintMarkups(bmp: Bitmap, markups: List<TextMarkup>, index: Int, fullW: Int, fullH: Int, left: Int, top: Int) {
        val (wPts, hPts) = pageSizePoints(index) ?: return
        if (wPts <= 0f || hPts <= 0f) return
        val r = AndroidRenderer(Canvas(bmp))
        r.translate(-left.toDouble(), -top.toDouble())
        // PDFium's own scale for this render, so the marks sit on its glyphs to the pixel.
        r.scale(fullW / wPts.toDouble(), fullH / hPts.toDouble())
        for (m in markups) MarkupPainter.paint(r, m)
    }

    private fun matrixPaint(m: FloatArray): Paint = Paint().apply {
        colorFilter = ColorMatrixColorFilter(ColorMatrix(m))
    }

    private fun stampOriginalImages(
        filtered: Bitmap,
        original: Bitmap,
        rects: FloatArray,
        sx: Float,
        sy: Float,
        offsetXpx: Int,
        offsetYpx: Int,
    ) {
        val w = filtered.width
        val h = filtered.height
        val canvas = Canvas(filtered)
        for (i in 0 until rects.size / 4) {
            val left = ((rects[4 * i] * sx).roundToInt() - offsetXpx).coerceIn(0, w)
            val top = ((rects[4 * i + 1] * sy).roundToInt() - offsetYpx).coerceIn(0, h)
            val right = ((rects[4 * i + 2] * sx).roundToInt() - offsetXpx).coerceIn(0, w)
            val bottom = ((rects[4 * i + 3] * sy).roundToInt() - offsetYpx).coerceIn(0, h)
            if (right > left && bottom > top) {
                val rect = Rect(left, top, right, bottom) // src == dst: stamp 1:1 over the filtered pixels
                canvas.drawBitmap(original, rect, rect, null)
            }
        }
    }

    private fun imageRectsFor(index: Int): FloatArray {
        imageRects[index]?.let { return it }
        val rects = pdf.imageRects(index, priority()) ?: return FloatArray(0)
        return rects.also { imageRects[index] = it }
    }

    fun attachmentNames(): List<String> = if (closed) emptyList() else pdf.attachmentNames(PdfPriority.INTERACTIVE)

    fun outline(): List<PdfOutlineEntry> =
        if (closed) emptyList() else pdf.outline(MAX_OUTLINE, PdfPriority.THUMBNAIL).orEmpty()

    fun hasLinks(index: Int): Boolean = current?.index == index

    fun linkAt(index: Int, x: Float, y: Float): PdfLink? {
        val c = current ?: return null
        if (c.index != index) return null
        for (i in c.links.indices.reversed()) {
            if (c.links[i].rect.contains(x, y)) return c.links[i]
        }
        return null
    }

    fun warmLinks(index: Int) {
        if (closed || index < 0) return
        desiredLinkPage = index
        if (current?.index != index) pumpLinks()
    }

    private fun pumpLinks() {
        if (closed) return
        if (!linkPumpActive.compareAndSet(false, true)) return
        val executor = linksWorker()
        if (executor == null) { linkPumpActive.set(false); return }
        val submitted = runCatching {
            executor.execute {
                try {
                    while (!closed) {
                        val target = desiredLinkPage // latest wins; intermediate scroll targets are skipped
                        if (target < 0 || current?.index == target) break
                        setCurrentLinks(target)
                    }
                } finally {
                    linkPumpActive.set(false)
                    val d = desiredLinkPage // a request that arrived as we exited gets a fresh pump
                    if (!closed && d >= 0 && current?.index != d) pumpLinks()
                }
            }
        }.isSuccess
        if (!submitted) linkPumpActive.set(false)
    }

    fun requestLinks(index: Int, onReady: () -> Unit) {
        if (closed) return
        if (current?.index == index) { onReady(); return }
        val executor = linksWorker() ?: return
        runCatching {
            executor.execute {
                if (closed) return@execute
                runCatching { setCurrentLinks(index) }
                if (!closed) onReady()
            }
        }
    }

    private fun linksWorker(): ExecutorService? = synchronized(executorLock) {
        if (closed) return@synchronized null
        linksExecutor ?: Executors.newSingleThreadExecutor { r ->
            Thread(r, "xnotes-pdf-links").apply { isDaemon = true }
        }.also { linksExecutor = it }
    }

    private fun setCurrentLinks(index: Int): List<PdfLink> {
        current?.let { if (it.index == index) return it.links }
        val result = pdf.links(index, PdfPriority.INTERACTIVE).orEmpty()
        current = PageLinks(index, result)
        return result
    }

    fun close() {
        closed = true
        synchronized(executorLock) {
            runCatching { linksExecutor?.shutdownNow() }
        }
        text.close()
        pdf.close()
        // [file] is owned by the caller (Document / import staging); deleting it here is not our job.
    }

    fun closeAndAwait() {
        close()
        text.closeAndAwait()
        awaitClosedExecutor(synchronized(executorLock) {linksExecutor})
        pdf.closeAndAwait()
    }

    companion object {
        private const val MAX_DIM = 4096

        private const val MAX_OUTLINE = 2000

        private const val SIZES_PER_READ = 128

        private val callerPriority = ThreadLocal<PdfPriority>()

        private fun priority(): PdfPriority = callerPriority.get() ?: PdfPriority.VISIBLE_RENDER

        fun <T> withPriority(priority: PdfPriority, block: () -> T): T {
            val outer = callerPriority.get()
            callerPriority.set(priority)
            try {
                return block()
            } finally {
                if (outer == null) callerPriority.remove() else callerPriority.set(outer)
            }
        }

        fun open(file: File): PdfSource = PdfSource(file, PdfiumDocument.open(file))

        fun create(file: File): PdfSource? {
            val source = open(file)
            if (source.pageCount > 0) return source
            source.close()
            return null
        }
    }
}
