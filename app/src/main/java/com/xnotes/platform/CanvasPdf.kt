package com.xnotes.platform

import com.xnotes.core.geometry.Rect
import com.xnotes.core.model.forExport
import android.content.Context
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.xnotes.core.infinite.BackgroundPattern
import com.xnotes.core.infinite.CanvasPdfLayout
import com.xnotes.core.infinite.InfiniteDocument
import com.xnotes.core.infinite.isFinite
import com.xnotes.core.model.CanvasItem
import com.xnotes.core.model.ConnectorItem
import com.xnotes.core.model.PagePattern
import com.xnotes.core.model.Rgba
import com.xnotes.core.model.ShapeItem
import com.xnotes.core.model.paintPagePattern
import com.xnotes.core.pal.Mark
import com.xnotes.core.pal.Renderer
import java.io.BufferedOutputStream
import java.io.OutputStream

object CanvasPdfExporter {

    private const val SCRATCH_MAIN_MEM_BYTES = 32L * 1024 * 1024

    fun export(
        context: Context,
        doc: InfiniteDocument,
        out: OutputStream,
        paperColor: Rgba,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
        isCancelled: () -> Boolean = { false },
        title: String = doc.title,
    ) {
        PDFBoxResourceLoader.init(context.applicationContext)
        // A non-finite item is outside the page by construction (contentBounds skips it too), and
        // drawn anyway it would put a NaN coordinate into the content stream and corrupt the file.
        // Recordings are left out, and the page fits what is left.
        val items = doc.items.filter { it.paintBounds().isFinite() }.forExport()
        val bounds = if (items.size == doc.itemCount) doc.contentBounds() else items.fold(null as Rect?) { acc, it -> acc?.union(it.paintBounds()) ?: it.paintBounds() }
        val layout = CanvasPdfLayout.of(bounds, doc.dpi)
        onProgress(0, items.size)
        val mem = MemoryUsageSetting.setupMixed(SCRATCH_MAIN_MEM_BYTES).setTempDir(context.cacheDir)
        val outDoc = PDDocument(mem)
        val ctx = PdfExportContext(outDoc)
        ctx.tags = PdfTags(outDoc, PdfExporter.tagSetup(context, title))
        try {
            val wPts = layout.widthPoints.toFloat()
            val hPts = layout.heightPoints.toFloat()
            val page = PDPage(PDRectangle(wPts, hPts))
            outDoc.addPage(page)
            PDPageContentStream(outDoc, page).use { cs ->
                cs.appendRawCommands("/Artifact BMC\n")
                cs.setNonStrokingColor(paperColor.r / 255f, paperColor.g / 255f, paperColor.b / 255f)
                cs.addRect(0f, 0f, wPts, hPts)
                cs.fill()
                cs.appendRawCommands("EMC\n")
                if (!paintContent(cs, ctx, page, doc, items, layout, hPts, onProgress, isCancelled)) return
            }
            ctx.finish()
            // PdfBox writes a file token by token; buffered, that is a few large writes, not many tiny ones.
            val sink = BufferedOutputStream(out, 1 shl 16)
            outDoc.save(sink)
            sink.flush()
        } finally {
            outDoc.runCatching { close() }
        }
    }

    private fun paintContent(
        cs: PDPageContentStream,
        ctx: PdfExportContext,
        pdfPage: PDPage,
        doc: InfiniteDocument,
        items: List<CanvasItem>,
        layout: CanvasPdfLayout.Layout,
        hPts: Float,
        onProgress: (Int, Int) -> Unit,
        isCancelled: () -> Boolean,
    ): Boolean {
        val cover = layout.cover
        val s = layout.scale
        // Map the cover's top-left corner onto the page's, in the (translate + axis scale) form
        // PdfBoxRenderer takes: user = (ox + x·s, oy − y·s).
        val r = PdfBoxRenderer(cs, ctx, pdfPage, -cover.left * s, hPts + cover.top * s, s)
        r.beginMark(Mark.Decoration)
        paintRuling(doc, r, layout)
        r.endMark()
        items.forEachIndexed { index, item ->
            if (isCancelled()) return false
            r.beginMark(PdfTags.markOf(item))
            if (PdfItemRaster.needsRaster(item)) {
                PdfItemRaster.item(item, cover)?.let { raster ->
                    r.drawItemBitmap(raster.bmp, raster.rect)
                    raster.bmp.recycle()
                }
                if (item is ShapeItem) item.paintLabel(r)
                if (item is ConnectorItem) item.paintLabel(r)
            } else {
                item.paint(r)
            }
            r.endMark()
            // Let the ribbon go the moment the single pass is past it, so a dense canvas's whole
            // worth of geometry is never resident at once — least of all during the write below.
            PdfItemRaster.releaseInkGeometry(item)
            onProgress(index + 1, items.size)
        }
        r.endPage()
        return !isCancelled()
    }

    private fun paintRuling(doc: InfiniteDocument, r: Renderer, layout: CanvasPdfLayout.Layout) {
        val bg = doc.background
        if (bg.pattern == PagePattern.NONE) return
        val spacing = bg.clampedSpacing
        val period = spacing * BackgroundPattern.levelMultiplier(spacing, layout.zoomEquivalent(doc.dpi))
        paintPagePattern(r, bg.pattern, bg.patternColor, period, layout.cover, layout.cover)
    }
}
