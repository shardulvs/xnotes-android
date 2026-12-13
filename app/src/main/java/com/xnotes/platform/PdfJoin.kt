package com.xnotes.platform

import android.content.Context
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.multipdf.PDFMergerUtility
import com.tom_roush.pdfbox.pdmodel.PDDocument
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InterruptedIOException
import java.io.OutputStream
import kotlin.math.abs

object PdfJoin {

    private const val SCRATCH_MAIN_MEM_BYTES = 32L * 1024 * 1024

    private const val WRITE_BUFFER = 1 shl 16

    private const val SIZE_SLACK = 0.01f

    fun append(
        context: Context,
        base: File,
        extra: File,
        out: File,
        baseSizes: FloatArray,
        extraSizes: FloatArray,
        isCancelled: () -> Boolean,
    ): Boolean {
        PDFBoxResourceLoader.init(context.applicationContext)
        val mem = MemoryUsageSetting.setupMixed(SCRATCH_MAIN_MEM_BYTES).setTempDir(context.cacheDir)
        val written = runCatching {
            PDDocument.load(base, mem).use { dst ->
                PDDocument.load(extra, mem).use { src ->
                    PDFMergerUtility().apply { isIgnoreAcroFormErrors = true }.appendDocument(dst, src)
                    dst.isAllSecurityToBeRemoved = true
                    FileOutputStream(out).use { dst.save(Cancellable(BufferedOutputStream(it, WRITE_BUFFER), isCancelled)) }
                }
            }
            // The in-place save tells a new source from the old by its size alone.
            if (out.length() == base.length()) out.appendBytes(byteArrayOf('\n'.code.toByte()))
        }.isSuccess
        return written && !isCancelled() && readsAs(out, baseSizes + extraSizes)
    }

    fun subset(context: Context, source: File, indices: List<Int>, out: File): Boolean {
        PDFBoxResourceLoader.init(context.applicationContext)
        val mem = MemoryUsageSetting.setupMixed(SCRATCH_MAIN_MEM_BYTES).setTempDir(context.cacheDir)
        val written = runCatching {
            PDDocument.load(source, mem).use { src ->
                PDDocument(mem).use { dst ->
                    val at = HashMap<Int, Int>()
                    for (i in indices) {
                        if (i !in 0 until src.numberOfPages) error("no page $i")
                        val page = dst.importPage(src.getPage(i))
                        // An imported page shares its source's /Annots array; give it its own.
                        (page.cosObject.getDictionaryObject(COSName.ANNOTS) as? COSArray)?.let { annots ->
                            page.cosObject.setItem(COSName.ANNOTS, COSArray().also { it.addAll(annots) })
                        }
                        at[i] = dst.numberOfPages - 1
                    }
                    PdfBookmarks.write(dst, PdfBookmarks.remapped(src) { i -> at[i]?.let { dst.getPage(it) } }, emptyList())
                    FileOutputStream(out).use { dst.save(BufferedOutputStream(it, WRITE_BUFFER)) }
                }
            }
        }.isSuccess
        if (!written) return false
        val read = PdfSource.open(out)
        try {
            return read.pageCount == indices.size
        } finally {
            read.close()
        }
    }

    private fun readsAs(file: File, sizes: FloatArray): Boolean {
        val source = PdfSource.open(file)
        try {
            val got = source.allPageSizePoints() ?: return false
            return got.size == sizes.size && got.indices.all { abs(got[it] - sizes[it]) <= SIZE_SLACK }
        } finally {
            source.close()
        }
    }

    private class Cancellable(private val out: OutputStream, private val isCancelled: () -> Boolean) : OutputStream() {
        override fun write(b: Int) { stopIfCancelled(); out.write(b) }
        override fun write(b: ByteArray, off: Int, len: Int) { stopIfCancelled(); out.write(b, off, len) }
        override fun flush() { out.flush() }
        override fun close() { out.close() }
        private fun stopIfCancelled() { if (isCancelled()) throw InterruptedIOException() }
    }
}
