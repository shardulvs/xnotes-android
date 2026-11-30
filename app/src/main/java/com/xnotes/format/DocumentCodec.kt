package com.xnotes.format

import com.xnotes.core.geometry.Flip
import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect
import com.xnotes.core.model.AudioData
import com.xnotes.core.model.AudioItem
import com.xnotes.core.model.Bookmark
import com.xnotes.core.model.MathOrigin
import com.xnotes.core.model.CanvasItem
import com.xnotes.core.model.ConnectorEnd
import com.xnotes.core.model.ConnectorItem
import com.xnotes.core.model.CutEdge
import com.xnotes.core.model.Document
import com.xnotes.core.model.FunctionSpec
import com.xnotes.core.model.ImageCrop
import com.xnotes.core.model.ImageData
import com.xnotes.core.model.ImageItem
import com.xnotes.core.model.Orientation
import com.xnotes.core.model.Page
import com.xnotes.core.model.PagePattern
import com.xnotes.core.model.PageTemplates
import com.xnotes.core.model.PageSize
import com.xnotes.core.model.PageSizeChoice
import com.xnotes.core.model.PageMargins
import com.xnotes.core.text.FlowMargins
import com.xnotes.core.model.PageStyle
import com.xnotes.core.model.PageTurn
import com.xnotes.core.model.Rgba
import com.xnotes.core.model.Room
import com.xnotes.core.model.Routing
import com.xnotes.core.model.ShapeItem
import com.xnotes.core.model.ShapeLabel
import com.xnotes.core.model.TableItem
import com.xnotes.core.model.Stroke
import com.xnotes.core.model.SyncMark
import com.xnotes.core.model.TapeItem
import com.xnotes.core.model.TapeMode
import com.xnotes.core.model.TapePattern
import com.xnotes.core.model.TapeShape
import com.xnotes.core.model.TextItem
import com.xnotes.core.model.TextStyle
import com.xnotes.core.model.keepBorrowedTemplateSettings
import com.xnotes.core.pal.FontFace
import com.xnotes.core.pal.ImageCodec
import com.xnotes.core.pal.TextMeasurer
import com.xnotes.core.pdf.PdfPageGeometry
import com.xnotes.core.stroke.Sample
import com.xnotes.core.stroke.StrokeEngine
import com.xnotes.core.stroke.StrokeSimplify
import com.xnotes.core.shapes.Axis
import com.xnotes.core.shapes.Elbow
import com.xnotes.core.shapes.FreePath
import com.xnotes.core.shapes.Head
import com.xnotes.core.shapes.ShapeKind
import com.xnotes.core.tools.InkPalette
import com.xnotes.core.tools.Tool
import com.xnotes.core.tools.ToolConfig
import com.xnotes.core.tools.ToolDefaults
import com.xnotes.core.util.Svg
import com.xnotes.core.vector.PathFlattener
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import com.xnotes.core.model.BoxStyle
import com.xnotes.core.text.CharStyle
import com.xnotes.core.text.TextFlow

/** Thrown when a file is not a valid `.xnote` bundle. */
class XNoteFormatException(message: String) : Exception(message)

/**
 * Reads and writes the native `.xnote` bundle (spec 08): a ZIP with a deflated
 * `manifest.json` plus stored binary assets (`assets/image-NNN.png`,
 * `assets/source.pdf`). Strokes are kept as editable vector samples; nothing is
 * flattened. Loading is forgiving — unknown item kinds are skipped and missing
 * fields take model defaults.
 */
class DocumentCodec(
    private val imageCodec: ImageCodec,
    private val textMeasurer: TextMeasurer,
    /** How page [Int] of a document's PDF maps to its points as displayed, when the PDF is at hand, for the markups' PDF coordinates. */
    private val pdfGeometry: (Document, Int) -> PdfPageGeometry? = { _, _ -> null },
) {

    /** Thrown out of [write] when [isCancelled] turns true mid-copy, so the caller can discard the partial file. */
    class WriteCancelled : Exception()

    /** Where a [write] spent its time, for the debug overlay: the deflated manifest (and the flow
     *  entry with it) against the stored assets streamed in behind it. Milliseconds. */
    class WriteTiming {
        var manifestMs = 0L
        var assetsMs = 0L

        /** Of [manifestMs], the part spent inside the deflater; the rest generated the JSON.
         *  [manifestBytes] is the uncompressed size that went in. */
        var deflateMs = 0L
        var manifestBytes = 0L
    }

    /** Where a [read] spent its time, the mirror of [WriteTiming]. Milliseconds. */
    class ReadTiming {
        /** Inside the inflater and the stream under it, reading the manifest entry. */
        var inflateMs = 0L

        /** Turning that text into the model: everything in the manifest parse that is not [inflateMs]. */
        var parseMs = 0L

        /** Streaming the images and the embedded PDF out to their own files. */
        var assetsMs = 0L

        /** Re-simplifying ink from a writer older than sample reduction, which builds every
         *  stroke's ribbon to do it. Zero for anything this build wrote. */
        var compactMs = 0L
    }

    /** Times what a read spends inside the inflater, so parsing can be told apart from it. */
    private class InflateProbe(private val source: InputStream) : InputStream() {
        var nanos = 0L

        override fun read(): Int {
            val t = System.nanoTime()
            val v = source.read()
            nanos += System.nanoTime() - t
            return v
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val t = System.nanoTime()
            val n = source.read(b, off, len)
            nanos += System.nanoTime() - t
            return n
        }

        override fun close() = Unit
    }

    /** Times what the manifest spends being compressed, so the two halves of [WriteTiming.manifestMs]
     *  can be told apart. Never closes what it wraps: the zip entry outlives it. */
    private class DeflateProbe(private val out: OutputStream) : OutputStream() {
        var nanos = 0L
        var bytes = 0L

        override fun write(b: Int) {
            val t = System.nanoTime()
            out.write(b)
            nanos += System.nanoTime() - t
            bytes++
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            val t = System.nanoTime()
            out.write(b, off, len)
            nanos += System.nanoTime() - t
            bytes += len
        }

        override fun flush() = out.flush()

        override fun close() = Unit
    }

    fun write(
        doc: Document,
        out: OutputStream,
        timing: WriteTiming? = null,
        isCancelled: () -> Boolean = { false },
    ) {
        val started = System.nanoTime()
        // Named up front by the same walk the manifest makes, so the entries can go in before it.
        val assets = imageAssets(doc)
        // Walked once for the whole save: a recording's file can be swapped for its .m4a meanwhile.
        val audio = audioAssets(doc)
        ZipOutputStream(out).use { zos ->
            // ALWAYS LEVEL 1. Do not put this back to the default 6, ever, however tempting the
            // file size looks. A manifest is nearly all sample digits and they compress about as
            // well either way: measured on a 17 page handwriting note, level 6 spent 1649 ms
            // deflating against level 1's 315 ms, for a file ~18% bigger. Saving is time the user
            // waits through; disk is cheap. Never trade their seconds for a few megabytes.
            zos.setLevel(java.util.zip.Deflater.BEST_SPEED)
            // Assets first and the manifest LAST, which is what lets a later save replace the
            // manifest in place: nothing sits behind it, so it can grow or shrink without moving a
            // byte of the (possibly enormous) PDF ahead of it. See [ZipTail]. Entry order means
            // nothing to a reader, which matches entries by name, so old builds read this fine.
            // Each image, packaged template and the source PDF streams straight from its file, never
            // as a byte[], so a note full of large assets doesn't materialize them in the heap on
            // every save. [isCancelled] lets a long copy abort (e.g. import cancel).
            for ((name, file) in storedEntries(doc, assets, audio)) zos.putStored(name, file, isCancelled)
            val assetsDone = System.nanoTime()
            writeTail(zos, doc, assets, timing, audio)
            timing?.assetsMs = (assetsDone - started) / 1_000_000L
            timing?.manifestMs = (System.nanoTime() - assetsDone) / 1_000_000L
        }
    }

    /**
     * The entries that follow the assets: the flow, when there is one, and the manifest. Split out
     * because [ZipTail] rewrites exactly this part of an existing bundle in place, and the two must
     * produce the same thing.
     */
    internal fun writeTail(
        zos: ZipOutputStream,
        doc: Document,
        assets: List<Pair<String, File>>,
        timing: WriteTiming? = null,
        audio: List<Pair<String, File>> = audioAssets(doc),
    ) {
        // The flow lives in its own ODF entry, written only when non-empty (or carrying
        // custom defaults) so untouched notes stay byte-identical to old readers.
        if (!doc.flow.isEmpty || !com.xnotes.core.text.FlowDefaults.of(doc.flow).isEmpty) {
            zos.putDeflated(FlowXml.ENTRY_NAME, FlowXml.write(doc.flow))
        }
        // The templates the styles name ride along, so the note draws the same without them installed.
        for ((key, text) in usedTemplates(doc)) {
            zos.putDeflated("$TEMPLATE_DIR$key$TEMPLATE_EXT", text.toByteArray(Charsets.UTF_8))
        }
        // Text markups, in their own XFDF entry written only when there are any, like the flow.
        if (doc.pages.any { it.markups.isNotEmpty() }) {
            zos.putDeflated(MarkupsXfdf.ENTRY_NAME, MarkupsXfdf.write(doc.pages) { geometryOf(doc, doc.pages[it]) })
        }
        // The manifest streams straight into the deflater: a dense note's JSON is never
        // materialized as an org.json DOM, a String, or a byte[] (three copies per save).
        zos.putNextEntry(ZipEntry("manifest.json").apply { method = ZipEntry.DEFLATED })
        val probe = DeflateProbe(zos)
        val w = java.io.BufferedWriter(java.io.OutputStreamWriter(probe, Charsets.UTF_8), 32 * 1024)
        writeManifest(JsonWrite(w), doc, assets, audio)
        w.flush()
        zos.closeEntry()
        timing?.deflateMs = probe.nanos / 1_000_000L
        timing?.manifestBytes = probe.bytes
    }

    /** [page]'s map into PDF user space: its source page's, else its own points with y up. */
    private fun geometryOf(doc: Document, page: Page): PdfPageGeometry =
        page.pdfKey?.let { pdfGeometry(doc, it) } ?: PdfPageGeometry.flipped(page.height * 72.0 / doc.dpi)

    /** The embedded templates [doc]'s styles name, in key order; built-in rulings need none. */
    internal fun usedTemplates(doc: Document): List<Pair<String, String>> =
        usedTemplateKeys(doc).mapNotNull { k -> doc.templates[k]?.let { k to it } }

    private fun usedTemplateKeys(doc: Document): Set<String> {
        val keys = sortedSetOf<String>()
        doc.style.template?.let { keys.add(it) }
        for (page in doc.pages) page.style.template?.let { keys.add(it) }
        return keys
    }

    /**
     * Every STORED entry ahead of the tail, in the order it is written: [images], the recordings,
     * the packaged templates the styles name, then the source PDF. An in-place save checks a bundle
     * against this.
     */
    internal fun storedEntries(
        doc: Document,
        images: List<Pair<String, File>>,
        audio: List<Pair<String, File>> = audioAssets(doc),
    ): List<Pair<String, File>> {
        val out = ArrayList(images)
        out.addAll(audio)
        for (key in usedTemplateKeys(doc)) doc.templatePackages[key]?.let { out.add("$TEMPLATE_ASSET$key$TEMPLATE_EXT" to it) }
        doc.pdfFile?.let { out.add("assets/source.pdf" to it) }
        return out
    }

    /**
     * The image entries a document needs, named in the order the manifest mentions them. The
     * manifest walks the same pages and items and takes the names from this list positionally, so
     * there is one naming walk rather than two that could drift apart.
     */
    internal fun imageAssets(doc: Document): List<Pair<String, File>> {
        val out = ArrayList<Pair<String, File>>()
        for (page in doc.pages) {
            for (item in page.items) {
                if (item !is ImageItem) continue
                // Readers match assets by manifest name (any extension); .svg keeps the bundle
                // honest and older readers skip the item they can't decode.
                val ext = if (Svg.isSvgFile(item.image.file)) "svg" else "png"
                out.add("assets/image-%03d.%s".format(out.size, ext) to item.image.file)
            }
        }
        return out
    }

    /**
     * The recordings' entries, walked and named like [imageAssets]': the manifest takes them
     * positionally from this list. Each keeps its own format's extension, which a reader reads back.
     */
    internal fun audioAssets(doc: Document): List<Pair<String, File>> {
        val out = ArrayList<Pair<String, File>>()
        for (page in doc.pages) {
            for (item in page.items) {
                if (item !is AudioItem) continue
                out.add("$AUDIO_ASSET%03d.%s".format(out.size, audioExt(item.audio.ext)) to item.audio.file)
            }
        }
        return out
    }

    // --- model -> streaming json ---

    private fun writeManifest(j: JsonWrite, doc: Document, assets: List<Pair<String, File>>, audio: List<Pair<String, File>>) {
        j.beginObject()
        j.name("format").value(FORMAT)
        j.name("version").value(VERSION)
        j.name("writer").value(WRITER)
        doc.created?.let { j.name("created").value(java.time.Instant.ofEpochMilli(it).toString()) }
        j.name("dpi").value(doc.dpi)
        j.name("has_pdf").value(doc.pdfFile != null)
        j.name("bookmarks").beginArray()
        for (b in doc.bookmarks) {
            j.beginObject()
            j.name("page").value(b.page)
            j.name("label").value(b.label)
            j.endObject()
        }
        j.endArray()
        j.name("pages").beginArray()
        val nextAsset = intArrayOf(0)
        val nextAudio = intArrayOf(0)
        for (page in doc.pages) writePage(j, page, assets, nextAsset, audio, nextAudio)
        j.endArray()
        writeStyle(j, doc.style)
        writeMargins(j, doc.margins)
        doc.newPageSize?.let { writeNewPageSize(j, it) }
        j.endObject()
    }

    private fun writePage(
        j: JsonWrite,
        page: Page,
        assets: List<Pair<String, File>>,
        nextAsset: IntArray,
        audio: List<Pair<String, File>>,
        nextAudio: IntArray,
    ) {
        j.beginObject()
        j.name("width").value(page.width)
        j.name("height").value(page.height)
        j.name("pdf_page")
        page.pdfPage?.let { j.value(it) } ?: j.nullValue()
        if (page.pdfPage != null && page.pdfTurn != 0) j.name("pdf_turn").value(page.pdfTurn)
        if (page.cover) j.name("cover").value(true)
        j.name("items").beginArray()
        // Ids only for what a connector on this page glues to; a page without connectors writes none.
        val ids = GlueIds.of(page.items)
        for (item in page.items) {
            when (item) {
                is Stroke -> writeStroke(j, item)
                is ImageItem -> {
                    // The name was decided by [imageAssets]' walk of these same items; taking it
                    // from there keeps the entry and the manifest agreeing by construction.
                    val name = assets.getOrNull(nextAsset[0]++)?.first ?: continue
                    writeImage(j, item, name, ids[item])
                }
                is AudioItem -> {
                    val name = audio.getOrNull(nextAudio[0]++)?.first ?: continue
                    writeAudio(j, item, name)
                }
                is TextItem -> writeText(j, item, ids[item])
                is ShapeItem -> writeShape(j, item, ids[item])
                is ConnectorItem -> writeConnector(j, item, ids)
                is TableItem -> writeTable(j, item)
                is TapeItem -> writeTape(j, item)
                else -> {} // unrecognized kind: not written
            }
        }
        j.endArray()
        writeStyle(j, page.style)
        writeMargins(j, page.margins)
        page.textMargins?.let { writeTextMargins(j, it) }
        writeRooms(j, page.rooms)
        j.endObject()
    }

    /** The room Insert space opened on a page, written only when there is some. */
    private fun writeRooms(j: JsonWrite, rooms: List<Room>) {
        if (rooms.isEmpty()) return
        j.name("rooms").beginArray()
        for (r in rooms) {
            j.beginObject()
            j.name("at").value(r.at)
            j.name("size").value(r.size)
            if (r.sideways) j.name("sideways").value(true)
            r.color?.let {
                j.name("color")
                writeRgba(j, it)
            }
            j.endObject()
        }
        j.endArray()
    }

    /** The edges room cut an item along, each its point and outward normal, written only when it was cut. */
    private fun writeCuts(j: JsonWrite, cuts: List<CutEdge>) {
        if (cuts.isEmpty()) return
        j.name("cuts").beginArray()
        for (c in cuts) j.beginArray().value(c.x).value(c.y).value(c.nx).value(c.ny).endArray()
        j.endArray()
    }

    private fun writeStroke(j: JsonWrite, s: Stroke) {
        // Per-sample time and kept width are only meaningful to the speed pen, so they're written as
        // optional 4th and 5th elements only then; every other stroke serializes unchanged.
        val withTime = s.config.speedStrength > 0.0
        j.beginObject()
        j.name("kind").value(Stroke.KIND)
        j.name("tool").value(s.tool.id)
        j.name("config").beginObject()
        j.name("base_width").value(s.config.baseWidth)
        j.name("pressure_enabled").value(s.config.pressureEnabled)
        j.name("pressure_min_factor").value(s.config.pressureMinFactor)
        j.name("direction_strength").value(s.config.directionStrength)
        j.name("rgba")
        writeRgba(j, s.config.rgba)
        // New style fields are written only when set, so a plain pen/calligraphy
        // stroke's config is byte-for-byte what older versions wrote.
        if (s.config.speedStrength != 0.0) j.name("speed_strength").value(s.config.speedStrength)
        if (s.config.speedSmoothing != StrokeEngine.DEFAULT_SPEED_SMOOTHING) j.name("speed_smoothing").value(s.config.speedSmoothing)
        if (s.config.speedTop != StrokeEngine.SPEED_HI) j.name("speed_top").value(s.config.speedTop)
        if (s.config.taperEnabled) {
            j.name("taper_enabled").value(true)
            j.name("taper_min_factor").value(s.config.taperMinFactor)
        }
        if (s.config.neon) {
            j.name("neon").value(true)
            j.name("neon_strength").value(s.config.neonStrength)
        }
        // Dash runs matter only to the dashed pen, so a plain stroke's config is unchanged.
        if (s.tool == Tool.DASHED) {
            j.name("dash_length").value(s.config.dashLength)
            j.name("dash_gap").value(s.config.dashGap)
        }
        // Strength matters only to the highlighter; baked per-stroke so a note reopens unchanged.
        if (s.tool == Tool.HIGHLIGHTER) {
            j.name("highlighter_alpha").value(s.config.highlighterAlpha)
            if (s.config.highlighterInverse) j.name("highlighter_inverse").value(true)
        }
        if (s.config.opacityEnabled) j.name("opacity").value(s.config.opacity)
        j.endObject()
        // Samples are ~97% of a dense manifest's bytes, so they go out through [JsonWrite.samplePoint], which rounds them: 0.01
        // content px (2dp) and 0.001 pressure (3dp) are far below anything visible, and a
        // 500 Hz note shrinks ~2.3x. Rounding is idempotent, so re-saves stay byte-stable.
        j.name("samples").beginArray()
        for (sm in s.samples) j.samplePoint(sm.x, sm.y, sm.pressure, if (withTime) sm.t else null, sm.widthFactor.takeIf { withTime && it > 0.0 })
        j.endArray()
        // The speed pen's gesture-speed scale (zoom ÷ density at pen-down) reconstructs its
        // width on reload; written alongside the per-sample times, only for that tool.
        if (withTime) j.name("speed_scale").value(s.speedScale)
        // The zoom the stroke was drawn at, as the scale on the ink low-pass lengths, so it
        // re-smooths on load exactly as it did under the pen. Written only when it is not the
        // 100%-zoom default, which is most ink.
        if (s.smoothScale != 1.0) j.name("smooth_scale").value(s.smoothScale)
        // Straight-line strokes must reload un-smoothed, else the EMA pulls their far end inward.
        if (s.straight) j.name("straight").value(true)
        writeCuts(j, s.cuts)
        s.sync?.let { writeSync(j, it) }
        if (s.locked) j.name("locked").value(true)
        s.link?.let { j.name("link").value(it) }
        s.group?.let { j.name("group").value(it) }
        j.endObject()
    }

    private fun writeImage(j: JsonWrite, item: ImageItem, assetName: String, id: Int?) {
        j.beginObject()
        j.name("kind").value(ImageItem.KIND)
        // Only on an item a connector glues to.
        id?.let { j.name("id").value(it) }
        j.name("asset").value(assetName)
        j.name("rect").beginArray().value(item.rect.x).value(item.rect.y).value(item.rect.w).value(item.rect.h).endArray()
        j.name("src_w").value(item.image.width)
        j.name("src_h").value(item.image.height)
        // Additive fields: written only when turned, so older readers stay compatible.
        if (item.orientation != 0) j.name("orientation").value(item.orientation)
        if (item.angle != 0.0) j.name("angle").value(item.angle)
        if (item.flip != Flip.NONE) j.name("flip").value(item.flip.id)
        item.part?.let { j.name("part").beginArray().value(it.x).value(it.y).value(it.w).value(it.h).endArray() }
        item.sync?.let { writeSync(j, it) }
        if (item.locked) j.name("locked").value(true)
        if (item.paper) j.name("paper").value(true)
        item.link?.let { j.name("link").value(it) }
        item.group?.let { j.name("group").value(it) }
        j.endObject()
    }

    private fun writeAudio(j: JsonWrite, a: AudioItem, assetName: String) {
        j.beginObject()
        j.name("kind").value(AudioItem.KIND)
        j.name("asset").value(assetName)
        j.name("rect").beginArray().value(a.rect.x).value(a.rect.y).value(a.rect.w).value(a.rect.h).endArray()
        j.name("rid").value(a.rid)
        j.name("name").value(a.name)
        j.name("duration_ms").value(a.audio.durationMs)
        if (a.audio.peaks.isNotEmpty()) j.name("peaks").value(java.util.Base64.getEncoder().encodeToString(a.audio.peaks))
        if (a.locked) j.name("locked").value(true)
        a.group?.let { j.name("group").value(it) }
        j.endObject()
    }

    /** Only on an item added during a recording, so every other item writes exactly as before. */
    private fun writeSync(j: JsonWrite, m: SyncMark) {
        j.name("rec").value(m.rid)
        j.name("rec_ms").value(m.ms)
    }

    /**
     * The first fields are a plain box as every version reads it: where its text starts, what it
     * wraps at, its words and one style. What only a rich box has follows, each field only when set.
     */
    private fun writeText(j: JsonWrite, t: TextItem, id: Int?) {
        // Published whole, so a keystroke landing mid-write cannot tear it.
        val c = t.content
        val flow = c.frozen
        val box = t.box
        j.beginObject()
        j.name("kind").value(TextItem.KIND)
        id?.let { j.name("id").value(it) }
        j.name("pos").beginArray().value(t.pos.x).value(t.pos.y).endArray()
        j.name("width").value(if (t.autoWidth) c.w else t.width)
        j.name("text").value(c.plain)
        j.name("rgba")
        writeRgba(j, c.frame.defaultColor)
        j.name("point_size").value(flow.defaultSizePt)
        if (flow.defaultFace != TextItem.DEFAULT_FACE) j.name("font_face").value(flow.defaultFace.id)
        if (flow.defaultColor == null) j.name("auto_color").value(true)
        if (t.autoWidth) j.name("auto_width").value(true)
        if (isRich(flow)) j.name("flow").value(String(FlowXml.write(flow), Charsets.UTF_8))
        box.fill?.let {
            j.name("box_fill")
            writeRgba(j, it)
        }
        box.border?.let {
            j.name("box_border")
            writeRgba(j, it)
        }
        if (box.borderWidth != 0.0) j.name("box_border_width").value(box.borderWidth)
        if (box.corner != 0.0) j.name("box_corner").value(box.corner)
        if (t.math) j.name("math").value(true)
        t.ocr?.let {
            j.name("math_ocr_model").value(it.model)
            j.name("math_ocr_raw").value(it.raw)
        }
        t.sync?.let { writeSync(j, it) }
        if (t.locked) j.name("locked").value(true)
        t.link?.let { j.name("link").value(it) }
        t.group?.let { j.name("group").value(it) }
        j.endObject()
    }

    /** Whether [flow] holds anything its plain text and the box's one style do not say. */
    private fun isRich(flow: TextFlow): Boolean =
        flow.paragraphs.any { p -> !p.isDefaultStyle() || p.runs.any { it.style != CharStyle.DEFAULT } }

    private fun writeShape(j: JsonWrite, s: ShapeItem, id: Int?, more: () -> Unit = {}) {
        // A shape older readers cannot draw goes down as the polygon they can, its real geometry after.
        val standIn = s.legacyOutline()
        val drawn = standIn?.let { Rect.bounding(it) }
        // Drawn text and a dropped colour's area have no shape an older reader could stand in, so each goes under a kind they skip.
        val ownKind = when (s.shape) {
            ShapeKind.GLYPHS -> ShapeItem.GLYPHS_KIND
            ShapeKind.FILL -> ShapeItem.FILL_KIND
            else -> null
        }
        val own = ownKind != null
        j.beginObject()
        j.name("kind").value(ownKind ?: ShapeItem.KIND)
        id?.let { j.name("id").value(it) }
        j.name("shape").value(s.legacyId())
        j.name("start").beginArray().value(drawn?.left ?: s.start.x).value(drawn?.top ?: s.start.y).endArray()
        j.name("end").beginArray().value(drawn?.right ?: s.end.x).value(drawn?.bottom ?: s.end.y).endArray()
        j.name("stroke_rgba")
        writeRgba(j, s.strokeRgba)
        j.name("stroke_width").value(s.strokeWidth)
        j.name("fill_rgba")
        s.fillRgba?.let { writeRgba(j, it) } ?: j.nullValue()
        // Polygon/polyline carry their vertices (absolute content px); other kinds omit them.
        (standIn ?: s.vertices()?.takeUnless { own })?.let { verts ->
            j.name("points").beginArray()
            for (p in verts) j.beginArray().value(p.x).value(p.y).endArray()
            j.endArray()
        }
        if (standIn != null || own) {
            // A mirrored shape names its kind under a key readers before flips skip, so they keep the stand-in.
            if (!s.isFree || s.shape == ShapeKind.FUNCTION || s.shape == ShapeKind.SPLINE) j.name(if (s.flip == Flip.NONE) "geom" else "flip_geom").value(s.shape.id)
            if (s.flip != Flip.NONE) j.name("flip").value(s.flip.id)
            val f = s.box
            j.name("rect").beginArray().value(f.x).value(f.y).value(f.w).value(f.h).endArray()
            if (s.rotation != 0.0) j.name("angle").value(s.rotation)
            // A spline's points are not the line its stand-in draws, so they are always written.
            s.path?.takeIf { s.isFree && (own || s.shape == ShapeKind.SPLINE || !FreePath.isVertexList(it)) }?.let { j.name("path").value(FreePath.toSvg(it)) }
        }
        if (s.n != s.shape.defaultN) j.name("n").value(s.n)
        if (s.headStart != s.shape.defaultHeadStart) j.name("head_start").value(s.headStart.id)
        if (s.headEnd != s.shape.defaultHeadEnd) j.name("head_end").value(s.headEnd.id)
        if (!s.adj.contentEquals(s.shape.defaultAdj)) {
            j.name("adj").beginArray()
            for (v in s.adj) j.value(v)
            j.endArray()
        }
        // Glow is additive: a plain shape serializes exactly as before.
        if (s.neon) {
            j.name("neon").value(true)
            j.name("neon_strength").value(s.neonStrength)
        }
        // Dash is additive too: written only on dashed shapes.
        if (s.dashed) {
            j.name("dashed").value(true)
            j.name("dash_length").value(s.dashLength)
            j.name("dash_gap").value(s.dashGap)
        }
        // A label is additive too: written only on a labelled shape.
        s.label?.takeIf { it.text.isNotEmpty() }?.let { l ->
            j.name("label").beginObject()
            j.name("text").value(l.text)
            j.name("rgba")
            writeRgba(j, l.style.rgba)
            j.name("point_size").value(l.style.pointSize)
            if (l.style.face != TextItem.DEFAULT_FACE) j.name("font_face").value(l.style.face.id)
            if (s.labelAt != 0.5) j.name("at").value(s.labelAt)
            j.endObject()
        }
        s.function?.let {
            j.name("function").value(it.expr)
            j.name("function_from").value(it.from)
            j.name("function_to").value(it.to)
            if (it.yMin != null && it.yMax != null) {
                j.name("function_ymin").value(it.yMin)
                j.name("function_ymax").value(it.yMax)
            }
        }
        s.sync?.let { writeSync(j, it) }
        if (s.locked) j.name("locked").value(true)
        s.link?.let { j.name("link").value(it) }
        s.group?.let { j.name("group").value(it) }
        more()
        j.endObject()
    }

    /** A table goes down as the grid it draws, a polyline older readers keep, with the table itself under "table". */
    private fun writeTable(j: JsonWrite, t: TableItem) {
        val r = t.rect
        val grid = listOf(FreePath.lines(listOf(r.topLeft, Pt(r.right, r.top), Pt(r.right, r.bottom), Pt(r.left, r.bottom), r.topLeft), closed = false)) +
            (1 until t.cols).map { FreePath.lines(listOf(Pt(t.colX(it), r.top), Pt(t.colX(it), r.bottom)), closed = false) } +
            (1 until t.rows).map { FreePath.lines(listOf(Pt(r.left, t.rowY(it)), Pt(r.right, t.rowY(it))), closed = false) }
        val standIn = ShapeItem.free(ShapeKind.POLYLINE, grid, t.strokeRgba, t.strokeWidth).also {
            it.neon = t.lines.neon
            it.neonStrength = t.lines.neonStrength
            it.dashed = t.lines.dashed
            it.dashLength = t.lines.dashLength
            it.dashGap = t.lines.dashGap
            it.locked = t.locked
            it.link = t.link
            it.group = t.group
        }
        writeShape(j, standIn, null) {
            j.name("table")
            writeTableFields(j, t)
        }
    }

    private fun writeTableFields(j: JsonWrite, t: TableItem) {
        j.beginObject()
        j.name("rect").beginArray().value(t.rect.x).value(t.rect.y).value(t.rect.w).value(t.rect.h).endArray()
        j.name("cols").beginArray(); t.colFractions.forEach { j.value(it) }; j.endArray()
        j.name("rows").beginArray(); t.rowFractions.forEach { j.value(it) }; j.endArray()
        j.name("stroke_rgba")
        writeRgba(j, t.strokeRgba)
        j.name("stroke_width").value(t.strokeWidth)
        t.box.fill?.let {
            j.name("box_fill")
            writeRgba(j, it)
        }
        t.box.border?.let {
            j.name("box_border")
            writeRgba(j, it)
        }
        if (t.box.borderWidth != 0.0) j.name("box_border_width").value(t.box.borderWidth)
        if (t.box.corner != 0.0) j.name("box_corner").value(t.box.corner)
        if (t.lines.neon) {
            j.name("neon").value(true)
            j.name("neon_strength").value(t.lines.neonStrength)
        }
        if (t.lines.dashed) {
            j.name("dashed").value(true)
            j.name("dash_length").value(t.lines.dashLength)
            j.name("dash_gap").value(t.lines.dashGap)
        }
        if (t.cells.isNotEmpty()) {
            j.name("cells").beginArray()
            t.cells.forEach { (at, c) ->
                j.beginObject()
                j.name("row").value(at.first)
                j.name("col").value(at.second)
                c.fill?.let { j.name("fill"); writeRgba(j, it) }
                c.border?.let { j.name("border"); writeRgba(j, it) }
                if (c.borderWidth != 0.0) j.name("border_width").value(c.borderWidth)
                j.endObject()
            }
            j.endArray()
        }
        j.endObject()
    }

    /**
     * A connector goes down as the plain polyline it draws, which older readers show as it is, and
     * then as itself: its routing, its two ends (glued ones naming their item's id and point) and its
     * route. Its style and label are a shape's.
     */
    /** A tape: its mode, the points it runs along and its width, colour and pattern. Peeling is never saved. */
    private fun writeTape(j: JsonWrite, t: TapeItem) {
        val s = t.shape
        j.beginObject()
        j.name("kind").value(TapeItem.KIND)
        j.name("mode").value(s.mode.id)
        j.name("points").beginArray()
        for (p in s.points) j.beginArray().value(p.x).value(p.y).endArray()
        j.endArray()
        j.name("width").value(s.width)
        j.name("rgba")
        writeRgba(j, t.rgba)
        if (t.pattern != TapePattern.SOLID) j.name("pattern").value(t.pattern.id)
        if (t.locked) j.name("locked").value(true)
        t.group?.let { j.name("group").value(it) }
        j.endObject()
    }

    private fun writeConnector(j: JsonWrite, c: ConnectorItem, ids: Map<CanvasItem, Int>) {
        val line = PathFlattener.flatten(c.body(), STAND_IN_FLATTEN)
        val drawn = Rect.bounding(line)
        j.beginObject()
        j.name("kind").value(ShapeItem.KIND)
        ids[c]?.let { j.name("id").value(it) }
        j.name("shape").value(ShapeKind.POLYLINE.id)
        j.name("start").beginArray().value(drawn.left).value(drawn.top).endArray()
        j.name("end").beginArray().value(drawn.right).value(drawn.bottom).endArray()
        j.name("stroke_rgba")
        writeRgba(j, c.strokeRgba)
        j.name("stroke_width").value(c.strokeWidth)
        j.name("fill_rgba").nullValue()
        j.name("points").beginArray()
        for (p in line) j.beginArray().value(p.x).value(p.y).endArray()
        j.endArray()
        if (c.headStart != Head.NONE) j.name("head_start").value(c.headStart.id)
        if (c.headEnd != Head.NONE) j.name("head_end").value(c.headEnd.id)
        if (c.neon) {
            j.name("neon").value(true)
            j.name("neon_strength").value(c.neonStrength)
        }
        if (c.dashed) {
            j.name("dashed").value(true)
            j.name("dash_length").value(c.dashLength)
            j.name("dash_gap").value(c.dashGap)
        }
        j.name("connector").beginObject()
        j.name("routing").value(c.routing.id)
        j.name("from")
        writeEnd(j, c.start, ids)
        j.name("to")
        writeEnd(j, c.end, ids)
        if (c.routing.orthogonal) {
            j.name("axis").value(if (c.elbow.first == Axis.H) "h" else "v")
            j.name("coords").beginArray()
            for (v in c.elbow.coords) j.value(v)
            j.endArray()
        } else if (c.waypoints.isNotEmpty()) {
            j.name("waypoints").beginArray()
            for (p in c.waypoints) j.beginArray().value(p.x).value(p.y).endArray()
            j.endArray()
        }
        j.endObject()
        c.label?.takeIf { it.text.isNotEmpty() }?.let { l ->
            j.name("label").beginObject()
            j.name("text").value(l.text)
            j.name("rgba")
            writeRgba(j, l.style.rgba)
            j.name("point_size").value(l.style.pointSize)
            if (l.style.face != TextItem.DEFAULT_FACE) j.name("font_face").value(l.style.face.id)
            if (c.labelAt != 0.5) j.name("at").value(c.labelAt)
            j.endObject()
        }
        c.sync?.let { writeSync(j, it) }
        if (c.locked) j.name("locked").value(true)
        c.group?.let { j.name("group").value(it) }
        j.endObject()
    }

    /** Where a connector end sits, and what it is glued to when that is on the page too. */
    private fun writeEnd(j: JsonWrite, e: ConnectorEnd, ids: Map<CanvasItem, Int>) {
        j.beginObject()
        j.name("at").beginArray().value(e.at.x).value(e.at.y).endArray()
        e.target?.let { ids[it] }?.let { id ->
            j.name("item").value(id)
            j.name("point").value(e.point)
        }
        j.endObject()
    }

    private fun writeRgba(j: JsonWrite, c: Rgba) {
        j.beginArray().value(c.r).value(c.g).value(c.b).value(c.a).endArray()
    }

    /** A page/document style, written only when something is overridden (forgiving: fields are optional). */
    private fun writeStyle(j: JsonWrite, s: PageStyle) {
        if (s.isEmpty) return
        j.name("style").beginObject()
        s.pageColor?.let {
            j.name("page_color")
            writeRgba(j, it)
        }
        s.template?.let { t ->
            // Built-in rulings keep the old "pattern" name, so older builds still draw them.
            if (t == PageTemplates.NONE || PageTemplates.isBuiltIn(t)) j.name("pattern").value(t) else j.name("template").value(t)
        }
        s.patternColor?.let {
            j.name("pattern_color")
            writeRgba(j, it)
        }
        s.spacing?.let { j.name("spacing").value(it) }
        s.textColor?.let {
            j.name("text_color")
            writeRgba(j, it)
        }
        s.accentColor?.let {
            j.name("accent_color")
            writeRgba(j, it)
        }
        s.params?.takeIf { it.isNotEmpty() }?.let { params ->
            j.name("params").beginObject()
            for ((k, v) in params.toSortedMap()) j.name(k).value(v)
            j.endObject()
        }
        s.colors?.takeIf { it.isNotEmpty() }?.let { colors ->
            j.name("colors").beginObject()
            for ((k, v) in colors.toSortedMap()) {
                j.name(k)
                writeRgba(j, v)
            }
            j.endObject()
        }
        j.endObject()
    }

    /** A page/document margin override, written only when an edge is set (fractions 0..1). */
    private fun writeMargins(j: JsonWrite, m: PageMargins) {
        if (m.isEmpty) return
        j.name("margins").beginObject()
        m.left?.let { j.name("left").value(it) }
        m.top?.let { j.name("top").value(it) }
        m.right?.let { j.name("right").value(it) }
        m.bottom?.let { j.name("bottom").value(it) }
        m.color?.let {
            j.name("color")
            writeRgba(j, it)
        }
        j.endObject()
    }

    /** A page's own text margins in mm, written only when it has them. */
    private fun writeTextMargins(j: JsonWrite, m: FlowMargins) {
        j.name("text_margins").beginObject()
        j.name("left").value(m.leftMm)
        j.name("top").value(m.topMm)
        j.name("right").value(m.rightMm)
        j.name("bottom").value(m.bottomMm)
        j.endObject()
    }

    /** How many shapes the last [read] took from the fork's own kinds onto upstream's. */
    var forkShapesRead = 0
        private set

    /** The size of pages added to the note, written only when it sets one (else they copy the page before). */
    private fun writeNewPageSize(j: JsonWrite, c: PageSizeChoice) {
        j.name("new_page_size").beginObject()
        j.name("size").value(c.size.name.lowercase())
        j.name("orientation").value(c.orientation.toName())
        j.name("custom_width_mm").value(c.customWidthMm)
        j.name("custom_height_mm").value(c.customHeightMm)
        j.endObject()
    }

    /**
     * Read a `.xnote` from [input]. When [pdfDir] is non-null an embedded source PDF, and when
     * [imageDir] is non-null the inserted images, are streamed out to fresh temp files in those dirs
     * (so neither is ever held in RAM) and the caller owns those files' lifetime. When a dir is null
     * that asset is skipped, which is what validation-only reads want.
     */
    fun read(
        input: InputStream,
        pdfDir: File? = null,
        imageDir: File? = null,
        timing: ReadTiming? = null,
    ): Document {
        forkShapesRead = 0
        var manifest: ParsedManifest? = null
        var flowBytes: ByteArray? = null
        var markupBytes: ByteArray? = null
        val templates = HashMap<String, String>()
        val packages = HashMap<String, File>()
        val imageFiles = HashMap<String, File>()
        val audioFiles = HashMap<String, File>()
        var pdfFile: File? = null
        ZipInputStream(input.buffered(COPY_BUFFER)).use { zis ->
            var entry: ZipEntry? = zis.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) {
                    val name = entry.name
                    if (name == "manifest.json") {
                        // Parsed straight off the zip stream: a dense note's manifest is never
                        // materialized as bytes, a String, or an org.json DOM (which held a boxed
                        // wrapper per number and made big notes cost minutes and ~3x their heap).
                        if (manifest == null) {
                            val probe = InflateProbe(zis)
                            val started = System.nanoTime()
                            manifest = try {
                                parseManifest(JsonPull(InputStreamReader(probe, Charsets.UTF_8)))
                            } catch (_: JsonPullException) {
                                throw XNoteFormatException(NOT_XNOTE)
                            }
                            timing?.inflateMs = probe.nanos / 1_000_000L
                            timing?.parseMs = (System.nanoTime() - started - probe.nanos) / 1_000_000L
                        }
                    } else if (name == "assets/source.pdf") {
                        // Never slurp the PDF into memory: stream it to disk (or skip it).
                        if (pdfDir != null) {
                            val started = System.nanoTime()
                            val f = File.createTempFile("src", ".pdf", pdfDir)
                            FileOutputStream(f).use { zis.copyTo(it, COPY_BUFFER) }
                            pdfFile = f
                            timing?.assetsMs += (System.nanoTime() - started) / 1_000_000L
                        }
                    } else if (name.startsWith("assets/image-")) {
                        // Stream images to disk too (or skip): a note full of large images must never
                        // load all their encoded bytes into the heap at once.
                        if (imageDir != null) {
                            val started = System.nanoTime()
                            val f = File.createTempFile("img", null, imageDir)
                            FileOutputStream(f).use { zis.copyTo(it) }
                            imageFiles[name] = f
                            timing?.assetsMs += (System.nanoTime() - started) / 1_000_000L
                        }
                    } else if (name.startsWith(AUDIO_ASSET)) {
                        // A recording streams to disk beside the images; it is played from the file.
                        if (imageDir != null) {
                            val started = System.nanoTime()
                            val f = File.createTempFile("aud", null, imageDir)
                            FileOutputStream(f).use { zis.copyTo(it) }
                            audioFiles[name] = f
                            timing?.assetsMs += (System.nanoTime() - started) / 1_000_000L
                        }
                    } else if (name.startsWith(TEMPLATE_ASSET) && name.endsWith(TEMPLATE_EXT)) {
                        // A packaged template goes to disk like an image, so its pictures never sit in the heap.
                        val key = name.substring(TEMPLATE_ASSET.length, name.length - TEMPLATE_EXT.length)
                        if (imageDir != null && TEMPLATE_KEY.matches(key)) {
                            val f = File.createTempFile("tpl", TEMPLATE_EXT, imageDir)
                            FileOutputStream(f).use { zis.copyTo(it) }
                            packages[key] = f
                        }
                    } else if (name == FlowXml.ENTRY_NAME) {
                        flowBytes = zis.readBytes()
                    } else if (name == MarkupsXfdf.ENTRY_NAME) {
                        markupBytes = readAtMost(zis, MarkupsXfdf.MAX_BYTES)
                    } else if (name.startsWith(TEMPLATE_DIR) && name.endsWith(TEMPLATE_EXT)) {
                        val key = name.substring(TEMPLATE_DIR.length, name.length - TEMPLATE_EXT.length)
                        val bytes = readAtMost(zis, TemplateReader.MAX_BYTES)
                        if (TEMPLATE_KEY.matches(key) && bytes != null) templates[key] = String(bytes, Charsets.UTF_8)
                    }
                    // Anything else is an asset from a newer version: skipped, never buffered.
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }

        val m = manifest ?: throw XNoteFormatException(NOT_XNOTE)
        if (!m.formatOk) throw XNoteFormatException(NOT_XNOTE)

        val doc = Document(dpi = m.dpi)
        doc.created = m.created
        doc.templates = templates
        doc.templatePackages = packages
        doc.style = m.style
        doc.margins = m.margins
        doc.newPageSize = m.newPageSize

        if (m.hasPdf) {
            doc.pdfFile = pdfFile
        } else {
            pdfFile?.delete() // a stray PDF with no manifest flag: don't leak the temp file
        }

        doc.bookmarks.addAll(m.bookmarks)
        flowBytes?.let { FlowXml.readInto(doc.flow, it) }

        if (m.pages.isEmpty()) {
            doc.pages.add(Page.blank(PageSize.A4, Orientation.PORTRAIT, m.dpi))
            return doc
        }
        doc.pages.addAll(m.pages)
        if (m.writer < OWN_TEMPLATE_SETTINGS_SINCE) doc.keepBorrowedTemplateSettings()
        markupBytes?.let { MarkupsXfdf.readInto(doc.pages, it) }

        // Image entries stream out of the zip after the manifest, so image items materialize only
        // now that their files exist; the recorded index restores each one's z-order slot.
        for ((page, specs, glue) in m.pageImages) {
            var dropped = 0
            for (spec in specs) {
                val item = when (spec) {
                    is PendingImage -> materializeImage(spec, imageFiles)
                    is PendingAudio -> materializeAudio(spec, audioFiles, m.dpi)
                }
                if (item == null) {
                    dropped++
                } else {
                    page.items.add(spec.index - dropped, item)
                    if (spec is PendingImage) glue.named(item, spec.id)
                }
            }
            // Notes from before the paper flag: an image imported as the page sits under any colour, filling it exactly.
            (page.items.firstOrNull { (it as? ShapeItem)?.isFill != true } as? ImageItem)?.let {
                if (it.angle == 0.0 && it.orientation == 0 && it.part == null &&
                    it.rect.x == 0.0 && it.rect.y == 0.0 && it.rect.w == page.width && it.rect.h == page.height
                ) it.paper = true
            }
        }
        // A recording whose item did not survive leaves its file behind; nothing else will delete it.
        val used = m.pageImages.flatMap { it.second }.filterIsInstance<PendingAudio>().map { it.asset }.toSet()
        for ((name, f) in audioFiles) if (name !in used) f.delete()
        // Every page's items are in, so connectors can glue to whatever their ends name.
        for (glue in m.pageGlue) glue.resolve()

        // Ink written before pen-up sample reduction shipped (writer < 43, or no writer field at
        // all) carries far more samples than the ribbon needs; compact it once at load. In-memory
        // only — the file shrinks whenever the user next edits and saves.
        if (m.writer < SIMPLIFIED_SINCE && StrokeSimplify.enabled) {
            val compactStart = System.nanoTime()
            doc.compactedOnLoad = true
            for (page in doc.pages) {
                for (item in page.items) {
                    if (item !is Stroke || item.straight) continue
                    val slim = StrokeSimplify.simplify(
                        item.samples, item.geometry().halfWidths, StrokeSimplify.LEGACY_EPS,
                        item.smoothScale, item.config.directionStrength,
                    )
                    if (slim.size != item.samples.size) {
                        item.setSamples(slim)
                    }
                    item.invalidate() // also frees the geometry built for the width channel
                }
            }
            timing?.compactMs = (System.nanoTime() - compactStart) / 1_000_000L
        }
        return doc
    }

    // --- streaming json -> model ---

    private class ParsedManifest {
        var formatOk = false
        var writer = 0
        var created: Long? = null
        var dpi = PageSize.DEFAULT_DPI
        var hasPdf = false
        var style = PageStyle()
        var margins = PageMargins()
        var newPageSize: PageSizeChoice? = null
        val bookmarks = ArrayList<Bookmark>()
        val pages = ArrayList<Page>()
        val pageImages = ArrayList<Triple<Page, List<Pending>, GlueRead>>()
        val pageGlue = ArrayList<GlueRead>()
    }

    /** An item parsed before its asset entry has streamed out of the zip, and the slot it goes back to. */
    private sealed class Pending(val index: Int, val asset: String)

    private class PendingImage(
        index: Int,
        asset: String,
        val rect: Rect?,
        val srcW: Int,
        val srcH: Int,
        val orientation: Int,
        val angle: Double,
        val flip: Flip,
        val locked: Boolean,
        val id: Int?,
        val link: String?,
        val sync: SyncMark?,
        val group: Int? = null,
        val part: Rect? = null,
        val paper: Boolean = false,
    ) : Pending(index, asset)

    private class PendingAudio(
        index: Int,
        asset: String,
        val rect: Rect?,
        val rid: Int,
        val name: String,
        val durationMs: Int,
        val peaks: ByteArray,
        val locked: Boolean,
        val group: Int? = null,
    ) : Pending(index, asset)

    /**
     * A note's page count, PDF flag and created time, read from [ch] through the zip's central directory
     * straight to the manifest, so neither the embedded PDF nor any image is read. Null when [ch] is not a
     * note it can read that way (a pipe from a cloud provider, say), for [peek] from a stream instead.
     */
    fun peek(ch: java.nio.channels.FileChannel): NotePeek? =
        runCatching { ZipTail.readEntry(ch, "manifest.json") { peekManifest(it) } }.getOrNull()

    /** [peek] for a note that only comes as a stream: reads through to the manifest, skipping what comes before it. */
    fun peek(input: InputStream): NotePeek? = runCatching {
        ZipInputStream(input).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (entry.name == "manifest.json") return@runCatching peekManifest(zis)
                entry = zis.nextEntry
            }
            null
        }
    }.getOrNull()

    /** The header fields and the page count of manifest [json], skipping every page's contents; null when it isn't a note's. */
    fun peekManifest(json: InputStream): NotePeek? {
        val p = JsonPull(InputStreamReader(json, Charsets.UTF_8))
        var isNote = false
        var hasPdf = false
        var created: Long? = null
        var pages = 0
        p.beginObject()
        while (p.hasNext()) {
            when (p.nextName()) {
                "format" -> isNote = stringOr(p, "") == FORMAT
                "created" -> created = stringOrNull(p)?.let { runCatching { java.time.Instant.parse(it).toEpochMilli() }.getOrNull() }
                "has_pdf" -> hasPdf = boolOr(p, false)
                "pages" -> {
                    if (p.peek() != JsonPull.Token.BEGIN_ARRAY) { p.skipValue(); continue }
                    p.beginArray()
                    while (p.hasNext()) { p.skipValue(); pages++ }
                    p.endArray()
                    // The writer puts every field the peek wants ahead of the pages, so the rest can go unread.
                    if (isNote) break
                }
                else -> p.skipValue()
            }
        }
        return if (isNote) NotePeek(pages, hasPdf, created) else null
    }

    private fun parseManifest(p: JsonPull): ParsedManifest {
        val m = ParsedManifest()
        p.beginObject()
        while (p.hasNext()) {
            when (p.nextName()) {
                "format" -> {
                    if (stringOr(p, "") != FORMAT) throw XNoteFormatException(NOT_XNOTE)
                    m.formatOk = true
                }
                "writer" -> m.writer = intOr(p, 0)
                "created" -> m.created = stringOrNull(p)?.let { runCatching { java.time.Instant.parse(it).toEpochMilli() }.getOrNull() }
                "dpi" -> m.dpi = intOr(p, PageSize.DEFAULT_DPI)
                "has_pdf" -> m.hasPdf = boolOr(p, false)
                "style" -> m.style = parseStyle(p)
                "margins" -> m.margins = parseMargins(p)
                "new_page_size" -> m.newPageSize = parseNewPageSize(p)
                "bookmarks" -> parseBookmarks(p, m.bookmarks)
                "pages" -> parsePages(p, m)
                else -> p.skipValue()
            }
        }
        p.endObject()
        return m
    }

    private fun parseBookmarks(p: JsonPull, out: MutableList<Bookmark>) {
        if (p.peek() != JsonPull.Token.BEGIN_ARRAY) return p.skipValue()
        p.beginArray()
        while (p.hasNext()) {
            if (p.peek() != JsonPull.Token.BEGIN_OBJECT) {
                p.skipValue()
                continue
            }
            var page = 0
            var label = ""
            p.beginObject()
            while (p.hasNext()) {
                when (p.nextName()) {
                    "page" -> page = intOr(p, 0)
                    "label" -> label = stringOr(p, "")
                    else -> p.skipValue()
                }
            }
            p.endObject()
            out.add(Bookmark(page, label))
        }
        p.endArray()
    }

    private fun parsePages(p: JsonPull, m: ParsedManifest) {
        if (p.peek() != JsonPull.Token.BEGIN_ARRAY) return p.skipValue()
        val (fallbackW, fallbackH) = PageSize.A4.pixels(Orientation.PORTRAIT, m.dpi)
        p.beginArray()
        while (p.hasNext()) {
            if (p.peek() != JsonPull.Token.BEGIN_OBJECT) {
                p.skipValue()
                continue
            }
            var width = fallbackW
            var height = fallbackH
            var pdfPage: Int? = null
            var pdfTurn = 0
            var cover = false
            var style = PageStyle()
            var margins = PageMargins()
            var textMargins: FlowMargins? = null
            var rooms = emptyList<Room>()
            val items = mutableListOf<CanvasItem>()
            val pending = ArrayList<Pending>()
            val glue = GlueRead()
            p.beginObject()
            while (p.hasNext()) {
                when (p.nextName()) {
                    "width" -> width = doubleOr(p, fallbackW)
                    "height" -> height = doubleOr(p, fallbackH)
                    "pdf_page" -> pdfPage = intOrNull(p)
                    "pdf_turn" -> pdfTurn = intOrNull(p) ?: 0
                    "cover" -> cover = boolOr(p, false)
                    "style" -> style = parseStyle(p)
                    "margins" -> margins = parseMargins(p)
                    "text_margins" -> textMargins = parseTextMargins(p)
                    "rooms" -> rooms = parseRooms(p)
                    "items" -> parseItems(p, items, pending, glue)
                    else -> p.skipValue()
                }
            }
            p.endObject()
            if (!(width > 0.0 && width.isFinite() && height > 0.0 && height.isFinite())) {
                // a page with no area (a broken PDF page from an older import) takes its neighbour's size
                val prev = m.pages.lastOrNull()
                width = prev?.width ?: fallbackW
                height = prev?.height ?: fallbackH
                pdfPage = null
            }
            val page = Page(
                width = width, height = height, items = items, pdfPage = pdfPage, style = style, margins = margins,
                pdfTurn = if (pdfPage == null) 0 else PageTurn.normalize(pdfTurn),
                rooms = roomsWithin(rooms, width, height), textMargins = textMargins,
            )
            // Only the first page can be the cover; a flag anywhere else is dropped.
            page.cover = cover && m.pages.isEmpty()
            m.pages.add(page)
            m.pageGlue.add(glue)
            if (pending.isNotEmpty()) m.pageImages.add(Triple(page, pending, glue))
        }
        p.endArray()
    }

    private fun parseItems(p: JsonPull, items: MutableList<CanvasItem>, pending: MutableList<Pending>, glue: GlueRead) {
        if (p.peek() != JsonPull.Token.BEGIN_ARRAY) return p.skipValue()
        p.beginArray()
        while (p.hasNext()) parseItem(p, items, pending, glue)
        p.endArray()
    }

    /** Union of every kind's fields, so an item parses in one pass whatever its key order. */
    private class ItemScratch {
        var locked = false
        var paper = false
        var link: String? = null
        var group: Int? = null
        var kind: String? = null
        var id: Int? = null
        var connector: ConnectorScratch? = null
        var tool: String? = null
        var config: ConfigScratch? = null
        var samples: RawSamples? = null
        var speedScale = 1.0
        var smoothScale = 1.0
        var straight = false
        var asset: String? = null
        var rect: Rect? = null
        var srcW = 0
        var srcH = 0
        var orientation = 0
        var angle = 0.0
        var pos: Pt? = null
        var width = TextItem.DEFAULT_WIDTH
        var height = 0.0
        var text = ""
        var rgba: Rgba? = null
        var pointSize = TextItem.DEFAULT_POINT_SIZE
        var fontFace = ""
        var autoColor = false
        var autoWidth = false
        var flowXml: String? = null
        var boxFill: Rgba? = null
        var boxBorder: Rgba? = null
        var boxBorderWidth = 0.0
        var boxCorner = 0.0
        var textBold = false
        var textItalic = false
        var textMath = false
        var ocrModel: String? = null
        var ocrRaw: String? = null
        var textUnderline = false
        var textStrike = false
        var textAlign = "left"
        var shape: String? = null
        var geom: String? = null
        var flipGeom: String? = null
        var flip: String? = null
        var path: String? = null
        var adj: DoubleArray? = null
        var n = 0
        var headStart: String? = null
        var headEnd: String? = null
        var label: LabelScratch? = null
        var start: Pt? = null
        var end: Pt? = null
        var strokeRgba: Rgba? = null
        var strokeWidth = 3.0
        var fillRgba: Rgba? = null
        var points: List<Pt>? = null
        var neon = false
        var neonStrength = 0.6
        var dashed = false
        var dashLength = 10.0
        var dashGap = 8.0
        var function: String? = null
        var functionFrom = 0.0
        var functionTo = 0.0
        var functionYMin: Double? = null
        var functionYMax: Double? = null
        var tableCols: List<Double>? = null
        var tableRows: List<Double>? = null
        var tableCells: Map<Pair<Int, Int>, com.xnotes.core.model.CellStyle>? = null
        var table: ItemScratch? = null
        var rid = 0
        var name = ""
        var durationMs = 0
        var peaks: ByteArray? = null
        var rec: Int? = null
        var recMs = 0
        var mode: String? = null
        var pattern: String? = null
        var tapeWidth: Double? = null
        var cuts: List<CutEdge> = emptyList()
        var part: Rect? = null
    }

    /** Stroke config fields as written; null = absent, so defaults resolve exactly as before. */
    private class ConfigScratch {
        var baseWidth: Double? = null
        var pressureEnabled: Boolean? = null
        var pressureMinFactor: Double? = null
        var directionStrength: Double? = null
        var rgba: Rgba? = null
        var speedStrength: Double? = null
        var speedSmoothing: Double? = null
        var speedTop: Double? = null
        var taperEnabled: Boolean? = null
        var taperLength: Double? = null
        var taperMinFactor: Double? = null
        var neon: Boolean? = null
        var neonStrength: Double? = null
        var dashLength: Double? = null
        var dashGap: Double? = null
        var highlighterAlpha: Double? = null
        var highlighterInverse: Boolean? = null
        var opacity: Double? = null
    }

    private fun parseItem(p: JsonPull, items: MutableList<CanvasItem>, pending: MutableList<Pending>, glue: GlueRead) {
        if (p.peek() != JsonPull.Token.BEGIN_OBJECT) return p.skipValue()
        val s = ItemScratch()
        p.beginObject()
        parseFields(p, s)
        p.endObject()
        val before = items.size
        val sync = s.rec?.let { SyncMark(it, s.recMs) }
        when (s.kind) {
            Stroke.KIND -> items.add(buildStroke(s))
            ImageItem.KIND -> {
                val asset = s.asset
                if (!asset.isNullOrEmpty()) {
                    pending.add(
                        PendingImage(
                            items.size + pending.size, asset, s.rect, s.srcW, s.srcH,
                            s.orientation, s.angle, Flip.fromId(s.flip), s.locked, s.id, s.link, sync, s.group, s.part, s.paper,
                        ),
                    )
                }
            }
            AudioItem.KIND -> {
                val asset = s.asset
                if (!asset.isNullOrEmpty()) {
                    pending.add(PendingAudio(items.size + pending.size, asset, s.rect, s.rid, s.name, s.durationMs, s.peaks ?: ByteArray(0), s.locked, s.group))
                }
            }
            // A box is dropped when left empty; one saved mid-typing with no words yet goes the same way.
            TextItem.KIND -> buildText(s).takeIf { it.text.isNotBlank() }?.let { items.add(it) }
            ShapeItem.KIND, ShapeItem.GLYPHS_KIND, ShapeItem.FILL_KIND -> {
                val c = s.connector
                val table = s.table?.takeIf { s.kind == ShapeItem.KIND }?.let { buildTable(it) }
                items.add(table ?: if (c != null && s.kind == ShapeItem.KIND) buildConnector(s, c, glue) else buildShape(s))
            }
            TableItem.KIND -> buildTable(s)?.let { items.add(it) }
            TapeItem.KIND -> buildTape(s)?.let { items.add(it) }
            else -> {} // unrecognized kind: skipped (forgiving)
        }
        if (items.size > before) glue.named(items[before], s.id)
        // Absent on every note written before locking existed, which reads back as unlocked.
        if (s.locked && items.size > before) items[before].locked = true
        // Links are additive too; images carry theirs on the PendingImage since they materialize later.
        if (s.link != null && items.size > before) items[before].link = s.link
        if (s.group != null && items.size > before) items[before].group = s.group
        if (sync != null && items.size > before) items[before].sync = sync
    }

    private fun parseFields(p: JsonPull, s: ItemScratch) {
        while (p.hasNext()) {
            when (p.nextName()) {
                "kind" -> s.kind = stringOr(p, "")
                "table" -> s.table = if (p.peek() == JsonPull.Token.BEGIN_OBJECT) {
                    ItemScratch().also { p.beginObject(); parseFields(p, it); p.endObject() }
                } else {
                    p.skipValue()
                    null
                }
                "id" -> s.id = intOrNull(p)
                "connector" -> s.connector = parseConnector(p)
                "tool" -> s.tool = stringOr(p, "")
                "config" -> s.config = parseConfig(p)
                "samples" -> s.samples = parseSamples(p)
                "speed_scale" -> s.speedScale = doubleOr(p, 1.0)
                "smooth_scale" -> s.smoothScale = doubleOr(p, 1.0)
                "straight" -> s.straight = boolOr(p, false)
                "asset" -> s.asset = stringOr(p, "")
                "rect" -> s.rect = rectOrNull(p)
                "src_w" -> s.srcW = intOr(p, 0)
                "src_h" -> s.srcH = intOr(p, 0)
                "orientation" -> s.orientation = intOr(p, 0)
                "angle" -> s.angle = doubleOr(p, 0.0)
                "pos" -> s.pos = ptOrNull(p)
                "width" -> s.width = doubleOr(p, TextItem.DEFAULT_WIDTH).also { s.tapeWidth = it }
                "height" -> s.height = doubleOr(p, 0.0)
                "text" -> s.text = stringOr(p, "")
                "rgba" -> s.rgba = rgbaOrNull(p)
                "point_size" -> s.pointSize = doubleOr(p, TextItem.DEFAULT_POINT_SIZE)
                "font_face" -> s.fontFace = stringOr(p, "")
                "auto_color" -> s.autoColor = boolOr(p, false)
                "auto_width" -> s.autoWidth = boolOr(p, false)
                "flow" -> s.flowXml = stringOrNull(p)
                "box_fill" -> s.boxFill = rgbaOrNull(p)
                "box_border" -> s.boxBorder = rgbaOrNull(p)
                "box_border_width" -> s.boxBorderWidth = doubleOr(p, 0.0)
                "box_corner" -> s.boxCorner = doubleOr(p, 0.0)
                "bold" -> s.textBold = boolOr(p, false)
                "italic" -> s.textItalic = boolOr(p, false)
                "math" -> s.textMath = boolOr(p, false)
                "math_ocr_model" -> s.ocrModel = stringOrNull(p)
                "math_ocr_raw" -> s.ocrRaw = stringOrNull(p)
                "underline" -> s.textUnderline = boolOr(p, false)
                "strike" -> s.textStrike = boolOr(p, false)
                "align" -> s.textAlign = stringOr(p, "left")
                "shape" -> s.shape = stringOr(p, "")
                "geom" -> s.geom = stringOrNull(p)
                "flip_geom" -> s.flipGeom = stringOrNull(p)
                "flip" -> s.flip = stringOrNull(p)
                "path" -> s.path = stringOrNull(p)
                "adj" -> s.adj = doublesOrNull(p)
                "n" -> s.n = intOr(p, 0)
                "head_start" -> s.headStart = stringOrNull(p)
                "head_end" -> s.headEnd = stringOrNull(p)
                "label" -> s.label = parseLabel(p)
                "start" -> s.start = ptOrNull(p)
                "end" -> s.end = ptOrNull(p)
                "stroke_rgba" -> s.strokeRgba = rgbaOrNull(p)
                "stroke_width" -> s.strokeWidth = doubleOr(p, 3.0)
                "fill_rgba" -> s.fillRgba = rgbaOrNull(p)
                "points" -> s.points = pointsOrNull(p)
                "neon" -> s.neon = boolOr(p, false)
                "neon_strength" -> s.neonStrength = doubleOr(p, 0.6)
                "dashed" -> s.dashed = boolOr(p, false)
                "dash_length" -> s.dashLength = doubleOr(p, 10.0)
                "dash_gap" -> s.dashGap = doubleOr(p, 8.0)
                "function" -> s.function = stringOr(p, "")
                "function_from" -> s.functionFrom = doubleOr(p, 0.0)
                "function_to" -> s.functionTo = doubleOr(p, 0.0)
                "function_ymin" -> s.functionYMin = doubleOr(p, 0.0)
                "function_ymax" -> s.functionYMax = doubleOr(p, 0.0)
                "cols" -> s.tableCols = doubleListOrNull(p)
                "rows" -> s.tableRows = doubleListOrNull(p)
                "cells" -> s.tableCells = cellsOrNull(p)
                "locked" -> s.locked = boolOr(p, false)
                "paper" -> s.paper = boolOr(p, false)
                "link" -> s.link = stringOr(p, "").ifEmpty { null }
                "group" -> s.group = intOrNull(p)
                "rid" -> s.rid = intOr(p, 0)
                "name" -> s.name = stringOr(p, "")
                "duration_ms" -> s.durationMs = intOr(p, 0)
                "peaks" -> s.peaks = stringOrNull(p)?.let { runCatching { java.util.Base64.getDecoder().decode(it) }.getOrNull() }
                "rec" -> s.rec = intOrNull(p)
                "rec_ms" -> s.recMs = intOr(p, 0)
                "mode" -> s.mode = stringOrNull(p)
                "pattern" -> s.pattern = stringOrNull(p)
                "cuts" -> s.cuts = parseCuts(p)
                "part" -> s.part = rectOrNull(p)?.let { partWithin(it) }
                else -> p.skipValue()
            }
        }
    }

    /** A tape, or null without the points it runs along. A strip or a rectangle keeps its axis's two ends. */
    private fun buildTape(s: ItemScratch): TapeItem? {
        val mode = TapeMode.fromId(s.mode)
        val points = s.points?.solid() ?: return null
        val width = s.tapeWidth?.takeIf { it.isFinite() && it > 0.0 } ?: TapeItem.DEFAULT_WIDTH
        return TapeItem(
            TapeShape(mode, if (mode == TapeMode.FREEHAND) points else points.take(2), width),
            s.rgba ?: InkPalette.LEGACY,
            TapePattern.fromId(s.pattern),
        )
    }

    private fun buildStroke(s: ItemScratch): Stroke {
        val tool = Tool.fromId(s.tool) ?: Tool.PEN
        val c = s.config
        val def = ToolConfig()
        val config = ToolConfig(
            baseWidth = c?.baseWidth ?: def.baseWidth,
            pressureEnabled = c?.pressureEnabled ?: def.pressureEnabled,
            pressureMinFactor = c?.pressureMinFactor ?: def.pressureMinFactor,
            directionStrength = c?.directionStrength ?: def.directionStrength,
            rgba = c?.rgba ?: InkPalette.LEGACY,
            speedStrength = c?.speedStrength ?: def.speedStrength,
            speedSmoothing = c?.speedSmoothing ?: def.speedSmoothing,
            speedTop = c?.speedTop ?: def.speedTop,
            taperEnabled = c?.let { it.taperEnabled ?: ((it.taperLength ?: 0.0) > 0.0) } ?: def.taperEnabled,
            // Absent on legacy taper strokes -> the legacy tip, so old tapers reload tapered.
            taperMinFactor = c?.taperMinFactor ?: ToolDefaults.LEGACY_TAPER_TIP,
            neon = c?.neon ?: def.neon,
            neonStrength = c?.neonStrength ?: def.neonStrength,
            dashLength = c?.dashLength ?: def.dashLength,
            dashGap = c?.dashGap ?: def.dashGap,
            // Absent on legacy highlighter strokes -> the historical 0.35, so they reload unchanged.
            highlighterAlpha = c?.highlighterAlpha ?: def.highlighterAlpha,
            highlighterInverse = c?.highlighterInverse ?: def.highlighterInverse,
            opacityEnabled = c?.opacity != null,
            opacity = (c?.opacity ?: def.opacity).coerceIn(ToolConfig.OPACITY_MIN, 1.0),
        )
        val stroke = Stroke(tool, config, emptyList(), s.speedScale, s.straight, s.smoothScale)
        s.samples?.let { stroke.setSamples(it.xs, it.ys, it.ps, it.ts, it.n, it.ws) }
        // Speed ink saved before its widths were kept works them out once, as it is drawn now.
        stroke.freezeSpeedWidths()
        stroke.cuts = s.cuts
        return stroke
    }

    private fun buildShape(s: ItemScratch): ShapeItem {
        val shape = buildDrawnShape(s)
        // The real geometry behind a stand-in polygon; or else an old file's baked turn.
        val frame = s.rect
        val geom = s.geom ?: s.flipGeom
        if (frame != null && (geom != null || s.angle != 0.0 || s.path != null)) {
            shape.restoreFrame(ShapeKind.fromIdOrNull(geom), frame, s.angle, FreePath.fromSvg(s.path))
        } else {
            shape.unbake()
        }
        if (!shape.isFree && !shape.shape.isEndpointShape) shape.flip = Flip.fromId(s.flip)
        if (s.n > 0) shape.n = s.n
        s.adj?.let { shape.adj = it }
        s.headStart?.let { shape.headStart = Head.fromId(it) }
        s.headEnd?.let { shape.headEnd = Head.fromId(it) }
        s.label?.takeIf { it.text.isNotEmpty() }?.let { l ->
            shape.label = ShapeLabel(l.text, TextStyle(l.rgba ?: shape.strokeRgba, l.pointSize, FontFace.fromId(l.fontFace)), textMeasurer)
            l.at?.takeIf { it.isFinite() }?.let { shape.labelAt = it.coerceIn(0.0, 1.0) }
        }
        return shape
    }

    private class LabelScratch {
        var text = ""
        var rgba: Rgba? = null
        var pointSize = TextItem.DEFAULT_POINT_SIZE
        var fontFace = ""
        var at: Double? = null
    }

    private fun parseLabel(p: JsonPull): LabelScratch? {
        if (p.peek() != JsonPull.Token.BEGIN_OBJECT) {
            p.skipValue()
            return null
        }
        val l = LabelScratch()
        p.beginObject()
        while (p.hasNext()) {
            when (p.nextName()) {
                "text" -> l.text = stringOr(p, "")
                "rgba" -> l.rgba = rgbaOrNull(p)
                "point_size" -> l.pointSize = doubleOr(p, TextItem.DEFAULT_POINT_SIZE)
                "font_face" -> l.fontFace = stringOr(p, "")
                "at" -> l.at = doubleOrNull(p)
                else -> p.skipValue()
            }
        }
        p.endObject()
        return l
    }

    private class ConnectorScratch {
        var routing: String? = null
        var from: EndRead? = null
        var to: EndRead? = null
        var axis: String? = null
        var coords: DoubleArray? = null
        var waypoints: List<Pt>? = null
    }

    private fun parseConnector(p: JsonPull): ConnectorScratch? {
        if (p.peek() != JsonPull.Token.BEGIN_OBJECT) {
            p.skipValue()
            return null
        }
        val c = ConnectorScratch()
        p.beginObject()
        while (p.hasNext()) {
            when (p.nextName()) {
                "routing" -> c.routing = stringOrNull(p)
                "from" -> c.from = parseEnd(p)
                "to" -> c.to = parseEnd(p)
                "axis" -> c.axis = stringOrNull(p)
                "coords" -> c.coords = doublesOrNull(p)
                "waypoints" -> c.waypoints = anyPoints(p)
                else -> p.skipValue()
            }
        }
        p.endObject()
        return c
    }

    /** Every point of an array, however few: a straight connector may bend just once. */
    private fun anyPoints(p: JsonPull): List<Pt>? {
        if (p.peek() != JsonPull.Token.BEGIN_ARRAY) {
            p.skipValue()
            return null
        }
        val out = ArrayList<Pt>()
        p.beginArray()
        while (p.hasNext()) ptOrNull(p)?.let { out.add(it) }
        p.endArray()
        return out
    }

    private fun parseEnd(p: JsonPull): EndRead? {
        if (p.peek() != JsonPull.Token.BEGIN_OBJECT) {
            p.skipValue()
            return null
        }
        var at: Pt? = null
        var id: Int? = null
        var point = -1
        p.beginObject()
        while (p.hasNext()) {
            when (p.nextName()) {
                "at" -> at = ptOrNull(p)
                "item" -> id = intOrNull(p)
                "point" -> point = intOr(p, -1)
                else -> p.skipValue()
            }
        }
        p.endObject()
        return EndRead(at, id, point)
    }

    /**
     * A connector from its stand-in polyline's fields and its own. Its ends stay loose until the
     * page's items are all read and [glue] can find what they name; a routing this version does not
     * know draws as the line the stand-in runs along.
     */
    private fun buildConnector(s: ItemScratch, cs: ConnectorScratch, glue: GlueRead): ConnectorItem {
        val pts = s.points?.solid().orEmpty()
        val from = cs.from?.at ?: pts.firstOrNull() ?: s.start ?: Pt.ZERO
        val to = cs.to?.at ?: pts.lastOrNull() ?: s.end ?: Pt.ZERO
        val known = Routing.fromId(cs.routing)
        val c = ConnectorItem(
            known ?: Routing.STRAIGHT, ConnectorEnd(from), ConnectorEnd(to), s.strokeRgba ?: Rgba(0, 230, 118, 255), s.strokeWidth,
            Head.fromId(s.headStart), Head.fromId(s.headEnd), s.dashed, s.dashLength, s.dashGap, s.neon, s.neonStrength,
        )
        val coords = cs.coords?.takeIf { v -> v.all { it.isFinite() } }
        when {
            known == null -> c.waypoints = pts.drop(1).dropLast(1)
            known.orthogonal -> c.elbow = coords?.let { Elbow(if (cs.axis == "v") Axis.V else Axis.H, it) } ?: Elbow.of(pts.ifEmpty { listOf(from, to) })
            else -> c.waypoints = cs.waypoints.orEmpty()
        }
        s.label?.takeIf { it.text.isNotEmpty() }?.let { l ->
            c.label = ShapeLabel(l.text, TextStyle(l.rgba ?: c.strokeRgba, l.pointSize, FontFace.fromId(l.fontFace)), textMeasurer)
            l.at?.takeIf { it.isFinite() }?.let { c.labelAt = it.coerceIn(0.0, 1.0) }
        }
        glue.waiting(c, cs.from, cs.to)
        return c
    }

    private fun buildDrawnShape(s: ItemScratch): ShapeItem {
        val kind = ShapeKind.fromId(s.shape)
        val strokeRgba = s.strokeRgba ?: Rgba(0, 230, 118, 255)
        val spec = s.function?.let { FunctionSpec(it, s.functionFrom, s.functionTo, s.functionYMin, s.functionYMax) }
        ForkShapes.build(
            s.shape, s.start, s.end, s.points, s.angle, spec, s.rect, strokeRgba, s.strokeWidth,
            s.fillRgba, s.neon, s.neonStrength, s.dashed, s.dashLength, s.dashGap,
        )?.let { shape ->
            forkShapesRead++
            return shape
        }
        s.points?.solid()?.let { verts ->
            return ShapeItem.poly(
                kind, verts, strokeRgba, s.strokeWidth, s.fillRgba, s.neon, s.neonStrength,
                s.dashed, s.dashLength, s.dashGap,
            ).also { shape -> shape.function = spec }
        }
        return ShapeItem(
            shape = kind,
            start = s.start ?: Pt.ZERO,
            end = s.end ?: Pt.ZERO,
            strokeRgba = strokeRgba,
            strokeWidth = s.strokeWidth,
            fillRgba = s.fillRgba,
            neon = s.neon,
            neonStrength = s.neonStrength,
            dashed = s.dashed,
            dashLength = s.dashLength,
            dashGap = s.dashGap,
        )
    }

    /** Up to [TableItem.MAX_LINES] usable sizes scaled to sum to 1, or null when none is usable. */
    private fun fractions(raw: List<Double>): List<Double>? =
        raw.take(TableItem.MAX_LINES).filter { it.isFinite() && it > 0.0 }.takeIf { it.isNotEmpty() }?.toMutableList()?.also { TableItem.renormalize(it) }

    private fun buildTable(s: ItemScratch): TableItem? {
        val rect = s.rect ?: return null
        val cols = s.tableCols?.let { fractions(it) } ?: return null
        val rows = s.tableRows?.let { fractions(it) } ?: return null
        return TableItem(rect, cols, rows, s.strokeRgba ?: Rgba(0, 0, 0, 255), s.strokeWidth).also {
            it.box = BoxStyle(s.boxFill, s.boxBorder, s.boxBorderWidth.coerceIn(0.0, BoxStyle.MAX_BORDER), s.boxCorner.coerceIn(0.0, BoxStyle.MAX_CORNER))
            it.lines = com.xnotes.core.model.TableLines(s.dashed, s.dashLength, s.dashGap, s.neon, s.neonStrength)
            s.tableCells?.let { c -> it.cells.putAll(c) }
        }
    }

    private fun parseConfig(p: JsonPull): ConfigScratch? {
        if (p.peek() != JsonPull.Token.BEGIN_OBJECT) {
            p.skipValue()
            return null
        }
        val c = ConfigScratch()
        p.beginObject()
        while (p.hasNext()) {
            when (p.nextName()) {
                "base_width" -> c.baseWidth = doubleOrNull(p)
                "pressure_enabled" -> c.pressureEnabled = boolOrNull(p)
                "pressure_min_factor" -> c.pressureMinFactor = doubleOrNull(p)
                "direction_strength" -> c.directionStrength = doubleOrNull(p)
                "rgba" -> c.rgba = rgbaOrNull(p)
                "speed_strength" -> c.speedStrength = doubleOrNull(p)
                "speed_smoothing" -> c.speedSmoothing = doubleOrNull(p)
                "speed_top" -> c.speedTop = doubleOrNull(p)
                "taper_enabled" -> c.taperEnabled = boolOrNull(p)
                "taper_length" -> c.taperLength = doubleOrNull(p)
                "taper_min_factor" -> c.taperMinFactor = doubleOrNull(p)
                "neon" -> c.neon = boolOrNull(p)
                "neon_strength" -> c.neonStrength = doubleOrNull(p)
                "dash_length" -> c.dashLength = doubleOrNull(p)
                "dash_gap" -> c.dashGap = doubleOrNull(p)
                "highlighter_alpha" -> c.highlighterAlpha = doubleOrNull(p)
                "highlighter_inverse" -> c.highlighterInverse = boolOrNull(p)
                "opacity" -> c.opacity = doubleOrNull(p)
                else -> p.skipValue()
            }
        }
        p.endObject()
        return c
    }

    private fun parseSamples(p: JsonPull): RawSamples? {
        if (p.peek() != JsonPull.Token.BEGIN_ARRAY) {
            p.skipValue()
            return null
        }
        val out = RawSamples()
        val tuple = DoubleArray(5)
        p.beginArray()
        while (p.hasNext()) {
            if (p.peek() != JsonPull.Token.BEGIN_ARRAY) {
                p.skipValue()
                continue
            }
            // NaN back from [JsonPull.nextSample] means the slot held nothing readable, which is
            // not the same as a zero: pressure then defaults to full, and the 4th and 5th elements
            // (relative ms and kept width, only speed-pen strokes carry them) to none.
            p.nextSample(tuple)
            out.add(
                if (tuple[0].isNaN()) 0.0 else tuple[0],
                if (tuple[1].isNaN()) 0.0 else tuple[1],
                if (tuple[2].isNaN()) 1.0 else tuple[2],
                if (tuple[3].isNaN()) 0.0 else tuple[3],
                if (tuple[4].isNaN()) 0.0 else tuple[4],
            )
        }
        p.endArray()
        return out
    }

    private fun parseStyle(p: JsonPull): PageStyle {
        if (p.peek() != JsonPull.Token.BEGIN_OBJECT) {
            p.skipValue()
            return PageStyle()
        }
        var pageColor: Rgba? = null
        var pattern: String? = null
        var template: String? = null
        var patternColor: Rgba? = null
        var spacing: Double? = null
        var accent: Rgba? = null
        var params: Map<String, Double>? = null
        var colors: Map<String, Rgba>? = null
        var textColor: Rgba? = null
        p.beginObject()
        while (p.hasNext()) {
            when (p.nextName()) {
                "page_color" -> pageColor = rgbaOrNull(p)
                "pattern" -> pattern = PagePattern.fromId(stringOrNull(p))?.id
                "template" -> template = stringOrNull(p)?.takeIf { TEMPLATE_KEY.matches(it) }
                "pattern_color" -> patternColor = rgbaOrNull(p)
                "spacing" -> spacing = doubleOrNull(p)
                "accent_color" -> accent = rgbaOrNull(p)
                "params" -> params = namedValues(p) { doubleOrNull(it) }
                "colors" -> colors = namedValues(p) { rgbaOrNull(it) }
                "text_color" -> textColor = rgbaOrNull(p)
                else -> p.skipValue()
            }
        }
        p.endObject()
        return PageStyle(
            pageColor = pageColor,
            template = template ?: pattern,
            patternColor = patternColor,
            spacing = spacing,
            accentColor = accent,
            params = params,
            colors = colors,
            textColor = textColor,
        )
    }

    private fun <T> namedValues(p: JsonPull, value: (JsonPull) -> T?): Map<String, T>? {
        if (p.peek() != JsonPull.Token.BEGIN_OBJECT) {
            p.skipValue()
            return null
        }
        val out = LinkedHashMap<String, T>()
        p.beginObject()
        while (p.hasNext()) {
            val k = p.nextName()
            value(p)?.let { out[k] = it }
        }
        p.endObject()
        return out.takeIf { it.isNotEmpty() }
    }

    private fun parseTextMargins(p: JsonPull): FlowMargins? {
        if (p.peek() != JsonPull.Token.BEGIN_OBJECT) {
            p.skipValue()
            return null
        }
        var m = FlowMargins()
        fun mm(): Double = (doubleOrNull(p) ?: FlowMargins.DEFAULT_MM).coerceIn(FlowMargins.MIN_MM, FlowMargins.MAX_MM)
        p.beginObject()
        while (p.hasNext()) {
            when (p.nextName()) {
                "left" -> m = m.copy(leftMm = mm())
                "top" -> m = m.copy(topMm = mm())
                "right" -> m = m.copy(rightMm = mm())
                "bottom" -> m = m.copy(bottomMm = mm())
                else -> p.skipValue()
            }
        }
        p.endObject()
        return m
    }

    private fun parseMargins(p: JsonPull): PageMargins {
        if (p.peek() != JsonPull.Token.BEGIN_OBJECT) {
            p.skipValue()
            return PageMargins()
        }
        var left: Double? = null
        var top: Double? = null
        var right: Double? = null
        var bottom: Double? = null
        var color: Rgba? = null
        p.beginObject()
        while (p.hasNext()) {
            when (p.nextName()) {
                "left" -> left = doubleOrNull(p)
                "top" -> top = doubleOrNull(p)
                "right" -> right = doubleOrNull(p)
                "bottom" -> bottom = doubleOrNull(p)
                "color" -> color = rgbaOrNull(p)
                else -> p.skipValue()
            }
        }
        p.endObject()
        // A file from a newer/looser writer can carry anything; clamp to the range the UI offers.
        fun clamp(v: Double?) = v?.coerceIn(0.0, PageMargins.MAX)
        return PageMargins(clamp(left), clamp(top), clamp(right), clamp(bottom), color)
    }

    /** The note's size for added pages; null (copy the page before) when absent or naming a size this build lacks. */
    private fun parseNewPageSize(p: JsonPull): PageSizeChoice? {
        if (p.peek() != JsonPull.Token.BEGIN_OBJECT) {
            p.skipValue()
            return null
        }
        var size: PageSize? = null
        var orientation = Orientation.PORTRAIT
        var width = PageSize.A4.shortMm
        var height = PageSize.A4.longMm
        p.beginObject()
        while (p.hasNext()) {
            when (p.nextName()) {
                "size" -> size = stringOrNull(p)?.let { name -> PageSize.entries.firstOrNull { it.name.equals(name, ignoreCase = true) } }
                "orientation" -> orientation = Orientation.fromName(stringOrNull(p))
                "custom_width_mm" -> width = doubleOrNull(p)?.takeIf { it.isFinite() } ?: width
                "custom_height_mm" -> height = doubleOrNull(p)?.takeIf { it.isFinite() } ?: height
                else -> p.skipValue()
            }
        }
        p.endObject()
        fun clamp(mm: Double) = mm.coerceIn(PageSize.CUSTOM_MIN_MM, PageSize.CUSTOM_MAX_MM)
        return size?.let { PageSizeChoice(it, orientation, clamp(width), clamp(height)) }
    }

    private fun materializeImage(spec: PendingImage, imageFiles: Map<String, File>): ImageItem? {
        val file = imageFiles[spec.asset] ?: return null
        var w = spec.srcW
        var h = spec.srcH
        if (w <= 0 || h <= 0) {
            // Legacy notes (and any without stored dims): read the native size without decoding pixels.
            val probed = imageCodec.probeFile(file.path) ?: return null
            w = probed.width
            h = probed.height
        }
        val rect = spec.rect ?: Rect(0.0, 0.0, w.toDouble(), h.toDouble())
        return ImageItem(ImageData(file, w, h), rect, spec.orientation, spec.angle, spec.flip, spec.part)
            .also {
                it.locked = spec.locked
                it.link = spec.link
                it.sync = spec.sync
                it.group = spec.group
                it.paper = spec.paper
            }
    }

    private fun materializeAudio(spec: PendingAudio, audioFiles: Map<String, File>, dpi: Int): AudioItem? {
        val file = audioFiles[spec.asset] ?: return null
        val rect = spec.rect?.takeIf { it.w > 0.0 && it.h > 0.0 } ?: AudioItem.boxAt(Pt.ZERO, dpi).let { it.translate(-it.x, -it.y) }
        val ext = audioExt(spec.asset.substringAfterLast('.', ""))
        return AudioItem(AudioData(file, ext, spec.durationMs, spec.peaks), rect, spec.name, spec.rid, textMeasurer)
            .also {
                it.locked = spec.locked
                it.group = spec.group
            }
    }

    // --- streaming value helpers (mirroring org.json's forgiving opt* coercions) ---

    private fun doubleOr(p: JsonPull, def: Double): Double = doubleOrNull(p) ?: def

    private fun doubleOrNull(p: JsonPull): Double? = when (p.peek()) {
        JsonPull.Token.NUMBER -> p.nextDouble()
        JsonPull.Token.STRING -> p.nextString().toDoubleOrNull()
        else -> {
            p.skipValue()
            null
        }
    }

    private fun intOr(p: JsonPull, def: Int): Int = intOrNull(p) ?: def

    private fun intOrNull(p: JsonPull): Int? = when (p.peek()) {
        JsonPull.Token.NUMBER -> p.nextInt()
        JsonPull.Token.STRING -> p.nextString().let { it.toIntOrNull() ?: it.toDoubleOrNull()?.toInt() }
        else -> {
            p.skipValue()
            null
        }
    }

    /**
     * A box's own fields say its place, base style and frame; its rich text, when it has any, is
     * the flow beside them, read for its paragraphs alone. Without one, or with one that will not
     * parse, the plain words stand.
     */
    private fun buildText(s: ItemScratch): TextItem {
        val color = if (s.autoColor) null else s.rgba ?: TextItem.DEFAULT_COLOR
        val face = FontFace.fromId(s.fontFace)
        val rich = s.flowXml?.let { xml ->
            TextItem.boxFlow(color, s.pointSize, face).also { flow ->
                FlowXml.readInto(flow, xml.toByteArray(Charsets.UTF_8))
                TextItem.boxFlow(color, s.pointSize, face).let {
                    flow.margins = it.margins
                    flow.defaultColor = it.defaultColor
                    flow.defaultSizePt = it.defaultSizePt
                    flow.defaultFace = it.defaultFace
                }
            }.takeIf { it.paragraphs.isNotEmpty() }
        }
        val item = if (rich != null) {
            TextItem(s.pos ?: Pt.ZERO, s.width, s.autoWidth, rich, textMeasurer)
        } else {
            TextItem(s.pos ?: Pt.ZERO, s.width, s.text, color, s.pointSize, face, textMeasurer, s.autoWidth)
        }
        item.math = s.textMath
        val model = s.ocrModel
        val raw = s.ocrRaw
        if (model != null && raw != null) item.ocr = MathOrigin(model, raw)
        if (rich == null) applyOldBoxStyle(item, s)
        if (s.boxFill != null || s.boxBorder != null || s.boxBorderWidth != 0.0 || s.boxCorner != 0.0) {
            item.box = BoxStyle(
                s.boxFill, s.boxBorder,
                s.boxBorderWidth.coerceIn(0.0, BoxStyle.MAX_BORDER), s.boxCorner.coerceIn(0.0, BoxStyle.MAX_CORNER),
            )
        }
        return item
    }

    /** Older fork notes styled a whole box with flags; carry them onto every run and paragraph of its flow. */
    private fun applyOldBoxStyle(item: TextItem, s: ItemScratch) {
        val align = when (s.textAlign) {
            "center" -> com.xnotes.core.text.ParaAlign.CENTER
            "right" -> com.xnotes.core.text.ParaAlign.RIGHT
            else -> null
        }
        if (!s.textBold && !s.textItalic && !s.textUnderline && !s.textStrike && align == null) return
        for (para in item.flow.paragraphs) {
            for (run in para.runs) {
                run.style = run.style.copy(
                    bold = run.style.bold || s.textBold,
                    italic = run.style.italic || s.textItalic,
                    underline = run.style.underline || s.textUnderline,
                    strike = run.style.strike || s.textStrike,
                )
            }
            if (align != null) para.align = align
            para.touch()
        }
        item.reflow()
    }

    private fun boolOr(p: JsonPull, def: Boolean): Boolean = boolOrNull(p) ?: def

    private fun boolOrNull(p: JsonPull): Boolean? = when (p.peek()) {
        JsonPull.Token.BOOLEAN -> p.nextBoolean()
        JsonPull.Token.STRING -> when (p.nextString().lowercase()) {
            "true" -> true
            "false" -> false
            else -> null
        }
        else -> {
            p.skipValue()
            null
        }
    }

    private fun stringOr(p: JsonPull, def: String): String = stringOrNull(p) ?: def

    private fun stringOrNull(p: JsonPull): String? = when (p.peek()) {
        JsonPull.Token.STRING -> p.nextString()
        else -> {
            p.skipValue()
            null
        }
    }

    private fun rgbaOrNull(p: JsonPull): Rgba? {
        if (p.peek() != JsonPull.Token.BEGIN_ARRAY) {
            p.skipValue()
            return null
        }
        val channels = ArrayList<Int>(4)
        p.beginArray()
        while (p.hasNext()) channels.add(intOr(p, 0))
        p.endArray()
        return Rgba.fromList(channels)
    }

    private fun ptOrNull(p: JsonPull): Pt? {
        if (p.peek() != JsonPull.Token.BEGIN_ARRAY) {
            p.skipValue()
            return null
        }
        var count = 0
        var x = 0.0
        var y = 0.0
        p.beginArray()
        while (p.hasNext()) {
            when (count) {
                0 -> x = doubleOr(p, 0.0)
                1 -> y = doubleOr(p, 0.0)
                else -> p.skipValue()
            }
            count++
        }
        p.endArray()
        return if (count >= 2) Pt(x, y) else null
    }

    /** A page's room as written, the broken rooms left out and the rest within the page and apart. */
    private fun parseRooms(p: JsonPull): List<Room> {
        if (p.peek() != JsonPull.Token.BEGIN_ARRAY) {
            p.skipValue()
            return emptyList()
        }
        val out = ArrayList<Room>()
        p.beginArray()
        while (p.hasNext()) {
            if (p.peek() != JsonPull.Token.BEGIN_OBJECT) {
                p.skipValue()
                continue
            }
            var at: Double? = null
            var size: Double? = null
            var sideways = false
            var color: Rgba? = null
            p.beginObject()
            while (p.hasNext()) {
                when (p.nextName()) {
                    "at" -> at = doubleOrNull(p)
                    "size" -> size = doubleOrNull(p)
                    "sideways" -> sideways = boolOr(p, false)
                    "color" -> color = rgbaOrNull(p)
                    else -> p.skipValue()
                }
            }
            p.endObject()
            if (at != null && size != null && at.isFinite() && size.isFinite() && size > 0.0) out += Room(at, size, sideways, color)
        }
        p.endArray()
        return out
    }

    /** [rooms] a [width] by [height] page can hold: in order, apart, and leaving the page some size of its own. */
    private fun roomsWithin(rooms: List<Room>, width: Double, height: Double): List<Room> {
        if (rooms.isEmpty()) return rooms
        val out = ArrayList<Room>()
        for (sideways in listOf(false, true)) {
            var total = 0.0
            var end = Double.NEGATIVE_INFINITY
            val room = if (sideways) width else height
            for (r in rooms.filter { it.sideways == sideways }.sortedBy { it.at }) {
                if (r.at <= end || total + r.size >= room) continue
                out += r
                total += r.size
                end = r.end
            }
        }
        return out.sortedWith(compareBy<Room>({ it.sideways }, { it.at }))
    }

    /** The edges an item was cut along, the broken ones left out. */
    private fun parseCuts(p: JsonPull): List<CutEdge> {
        if (p.peek() != JsonPull.Token.BEGIN_ARRAY) {
            p.skipValue()
            return emptyList()
        }
        val out = ArrayList<CutEdge>()
        p.beginArray()
        while (p.hasNext()) {
            val v = doublesOrNull(p) ?: continue
            if (v.size < 4) continue
            val len = kotlin.math.hypot(v[2], v[3])
            if (len > 1e-9) out += CutEdge(v[0], v[1], v[2] / len, v[3] / len)
        }
        p.endArray()
        return out
    }

    /** A picture's part as written, kept to the picture; null when there is nothing of it left, or all of it. */
    private fun partWithin(r: Rect): Rect? {
        val l = r.left.coerceIn(0.0, 1.0)
        val t = r.top.coerceIn(0.0, 1.0)
        val rr = r.right.coerceIn(0.0, 1.0)
        val b = r.bottom.coerceIn(0.0, 1.0)
        if (rr - l <= 1e-9 || b - t <= 1e-9) return null
        val part = Rect.ltrb(l, t, rr, b)
        return if (ImageCrop.isWhole(part)) null else part
    }

    private fun rectOrNull(p: JsonPull): Rect? {
        if (p.peek() != JsonPull.Token.BEGIN_ARRAY) {
            p.skipValue()
            return null
        }
        val v = DoubleArray(4)
        var count = 0
        p.beginArray()
        while (p.hasNext()) {
            if (count < 4) v[count] = doubleOr(p, 0.0) else p.skipValue()
            count++
        }
        p.endArray()
        return if (count >= 4) Rect(v[0], v[1], v[2], v[3]) else null
    }

    private fun doublesOrNull(p: JsonPull): DoubleArray? {
        if (p.peek() != JsonPull.Token.BEGIN_ARRAY) {
            p.skipValue()
            return null
        }
        val out = ArrayList<Double>()
        p.beginArray()
        while (p.hasNext()) doubleOrNull(p)?.takeIf { it.isFinite() }?.let { out.add(it) }
        p.endArray()
        return out.toDoubleArray()
    }

    private fun pointsOrNull(p: JsonPull): List<Pt>? {
        if (p.peek() != JsonPull.Token.BEGIN_ARRAY) {
            p.skipValue()
            return null
        }
        val out = ArrayList<Pt>()
        p.beginArray()
        while (p.hasNext()) out.add(ptOrNull(p) ?: FunctionSpec.BREAK)
        p.endArray()
        while (out.isNotEmpty() && out.last().x.isNaN()) out.removeAt(out.size - 1)
        while (out.isNotEmpty() && out.first().x.isNaN()) out.removeAt(0)
        return if (out.count { !it.x.isNaN() } >= 2) out else null
    }

    private fun cellsOrNull(p: JsonPull): Map<Pair<Int, Int>, com.xnotes.core.model.CellStyle>? {
        if (p.peek() != JsonPull.Token.BEGIN_ARRAY) {
            p.skipValue()
            return null
        }
        val out = HashMap<Pair<Int, Int>, com.xnotes.core.model.CellStyle>()
        p.beginArray()
        while (p.hasNext()) {
            if (p.peek() != JsonPull.Token.BEGIN_OBJECT) { p.skipValue(); continue }
            var row = -1; var col = -1
            var fill: Rgba? = null; var border: Rgba? = null; var width = 0.0
            p.beginObject()
            while (p.hasNext()) {
                when (p.nextName()) {
                    "row" -> row = intOr(p, -1)
                    "col" -> col = intOr(p, -1)
                    "fill" -> fill = rgbaOrNull(p)
                    "border" -> border = rgbaOrNull(p)
                    "border_width" -> width = doubleOr(p, 0.0).coerceIn(0.0, BoxStyle.MAX_BORDER)
                    else -> p.skipValue()
                }
            }
            p.endObject()
            val style = com.xnotes.core.model.CellStyle(fill, border, width)
            if (row >= 0 && col >= 0 && !style.isEmpty) out[row to col] = style
        }
        p.endArray()
        return out.ifEmpty { null }
    }

    private fun doubleListOrNull(p: JsonPull): List<Double>? {
        if (p.peek() != JsonPull.Token.BEGIN_ARRAY) {
            p.skipValue()
            return null
        }
        val out = ArrayList<Double>()
        p.beginArray()
        while (p.hasNext()) doubleOrNull(p)?.let { out.add(it) }
        p.endArray()
        return out.ifEmpty { null }
    }

    companion object {
        /** Big reads for the multi-gigabyte PDF a note can carry; SAF streams are slow in small chunks. */
        private const val COPY_BUFFER = 1 shl 20

        const val FORMAT = "xnote"
        const val VERSION = 1

        /** The com.xnotes versionCode stamped into manifests this build writes ("writer"), kept
         *  in step with the release that carries it. Old readers ignore the unknown key. */
        const val WRITER = 67

        /** Writers at/after this versionCode reduce ink samples at pen-up; ink from older
         *  writers (or files with no "writer" at all) is compacted once at load instead. */
        private const val SIMPLIFIED_SINCE = 43

        /** Pages in notes from writers before this versionCode borrowed template settings; they are copied in at load. */
        private const val OWN_TEMPLATE_SETTINGS_SINCE = 67

        private const val NOT_XNOTE = "Not an xnotes document"

        /** How closely a curved connector's stand-in polyline follows it, in content px. */
        private const val STAND_IN_FLATTEN = 0.25

        private const val TEMPLATE_DIR = "templates/"

        /** A recording is a STORED asset too, its format's extension after the number. */
        private const val AUDIO_ASSET = "assets/audio-"

        /** [ext] as an entry may carry it: short and plain, or the generic "m4a". */
        internal fun audioExt(ext: String): String = ext.lowercase().takeIf { Regex("[a-z0-9]{1,5}").matches(it) } ?: "m4a"

        /** A packaged template is a STORED asset, a name older readers skip rather than misread as text. */
        private const val TEMPLATE_ASSET = "assets/template-"
        private const val TEMPLATE_EXT = ".xtemplate"

        /** What a template key may look like: it becomes part of a zip entry name. */
        val TEMPLATE_KEY = Regex("[A-Za-z0-9._-]{1,64}")
    }
}

/** What the explorer shows about a note without loading it. */
class NotePeek(val pages: Int, val hasPdf: Boolean, val created: Long?)

/** Up to [limit] bytes of [input], or null when it holds more (the rest is left unread). */
private fun readAtMost(input: InputStream, limit: Int): ByteArray? {
    val out = java.io.ByteArrayOutputStream()
    val buf = ByteArray(16 * 1024)
    while (true) {
        val n = input.read(buf)
        if (n < 0) return out.toByteArray()
        if (out.size() + n > limit) return null
        out.write(buf, 0, n)
    }
}

private fun ZipOutputStream.putDeflated(name: String, data: ByteArray) {
    val entry = ZipEntry(name).apply { method = ZipEntry.DEFLATED }
    putNextEntry(entry)
    write(data)
    closeEntry()
}

/**
 * Stream [file] into a STORED (uncompressed) zip entry without ever holding it whole in memory.
 * STORED entries need size+CRC up front, so the checksum has to be known before the copy starts;
 * it comes from [AssetCrc], which remembers it rather than re-reading the file for it. [isCancelled]
 * is polled per buffer so a long copy can abort by throwing [DocumentCodec.WriteCancelled] (the
 * entry is left unfinished for the caller to discard).
 */
private fun ZipOutputStream.putStored(name: String, file: File, isCancelled: () -> Boolean) {
    val buf = ByteArray(64 * 1024)
    val size = file.length()
    val entry = ZipEntry(name).apply {
        method = ZipEntry.STORED
        this.size = size
        compressedSize = size
        this.crc = AssetCrc.of(file)
    }
    putNextEntry(entry)
    FileInputStream(file).use { input ->
        while (true) {
            if (isCancelled()) throw DocumentCodec.WriteCancelled()
            val n = input.read(buf)
            if (n < 0) break
            write(buf, 0, n)
        }
    }
    closeEntry()
}
