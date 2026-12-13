package com.xnotes.format

import com.xnotes.core.pal.AssetFile as File
import com.xnotes.core.pal.assetPath
import com.xnotes.core.search.monotonicNanos
import okio.*
import kotlin.io.encoding.Base64
import kotlin.time.Instant
import com.xnotes.core.geometry.Flip
import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect
import com.xnotes.core.model.AudioData
import com.xnotes.core.model.AudioItem
import com.xnotes.core.model.Bookmark
import com.xnotes.core.model.CanvasItem
import com.xnotes.core.model.ConnectorEnd
import com.xnotes.core.model.ConnectorItem
import com.xnotes.core.model.CutEdge
import com.xnotes.core.model.Document
import com.xnotes.core.model.bindLoadedReferenceScope
import com.xnotes.core.model.enableReferenceAnchors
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
import com.xnotes.core.model.PageStyle
import com.xnotes.core.model.PageTurn
import com.xnotes.core.model.Rgba
import com.xnotes.core.model.Room
import com.xnotes.core.model.Routing
import com.xnotes.core.model.ShapeItem
import com.xnotes.core.model.ShapeLabel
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
import com.xnotes.core.model.BoxStyle
import com.xnotes.core.text.CharStyle
import com.xnotes.core.text.TextFlow

class XNoteFormatException(message: String) : Exception(message)

class DocumentCodec(
    private val imageCodec: ImageCodec,
    private val textMeasurer: TextMeasurer,
    private val pdfGeometry: (Document, Int) -> PdfPageGeometry? = { _, _ -> null },
) : DocumentStreamAdapters() {

    var resolvePdf: ((String) -> File)? = null

    class WriteCancelled : Exception()

    class WriteTiming {
        var manifestMs = 0L
        var assetsMs = 0L

        var deflateMs = 0L
        var manifestBytes = 0L
    }

    class ReadTiming {
        var inflateMs = 0L

        var parseMs = 0L

        var assetsMs = 0L

        var compactMs = 0L
    }

    fun write(
        doc: Document,
        out: Sink,
        timing: WriteTiming? = null,
        embedPdf: Boolean = true,
        isCancelled: () -> Boolean = { false },
    ) {
        com.xnotes.core.model.ReferenceAnchors.validateForWrite(doc)
        require(embedPdf || doc.pdfFile == null || doc.identity.pdfResource != null)
        val started = monotonicNanos()
        // Named up front by the same walk the manifest makes, so the entries can go in before it.
        val assets = imageAssets(doc)
        // Walked once for the whole save: a recording's file can be swapped for its .m4a meanwhile.
        val audio = audioAssets(doc)
        bundleWriter(out).use { zos ->
            // ALWAYS LEVEL 1. Do not put this back to the default 6, ever, however tempting the
            // file size looks. A manifest is nearly all sample digits and they compress about as
            // well either way: measured on a 17 page handwriting note, level 6 spent 1649 ms
            // deflating against level 1's 315 ms, for a file ~18% bigger. Saving is time the user
            // waits through; disk is cheap. Never trade their seconds for a few megabytes.
            // Assets first and the manifest LAST, which is what lets a later save replace the
            // manifest in place: nothing sits behind it, so it can grow or shrink without moving a
            // byte of the (possibly enormous) PDF ahead of it. See [ZipTail]. Entry order means
            // nothing to a reader, which matches entries by name, so old builds read this fine.
            // Each image, packaged template and the source PDF streams straight from its file, never
            // as a byte[], so a note full of large assets doesn't materialize them in the heap on
            // every save. [isCancelled] lets a long copy abort (e.g. import cancel).
            for ((name, file) in storedEntries(doc, assets, audio)) {
                if (embedPdf || name != "assets/source.pdf") zos.stored(name, file) { if (isCancelled()) throw WriteCancelled() }
            }
            val assetsDone = monotonicNanos()
            writeTail(zos, doc, assets, timing, audio, externalPdf = !embedPdf && doc.pdfFile != null)
            timing?.assetsMs = (assetsDone - started) / 1_000_000L
            timing?.manifestMs = (monotonicNanos() - assetsDone) / 1_000_000L
        }
    }

    internal fun writeTail(
        zos: BundleWriter,
        doc: Document,
        assets: List<Pair<String, File>>,
        timing: WriteTiming? = null,
        audio: List<Pair<String, File>> = audioAssets(doc),
        externalPdf: Boolean = false,
    ) {
        com.xnotes.core.model.ReferenceAnchors.validateForWrite(doc)
        zos.putDeflated(BundleIdentity.ENTRY, encodeIdentity(BundleIdentity(doc.identity.documentId, doc.identity.pdfResource, externalPdf)))
        if(doc.hasReferenceAnchors) zos.putDeflated(AnchorMetadata.ENTRY, AnchorMetadata(doc.identity.documentId).bytes())
        // The flow lives in its own ODF entry, written only when non-empty (or carrying
        // custom defaults) so untouched notes stay byte-identical to old readers.
        if (!doc.flow.isEmpty || !com.xnotes.core.text.FlowDefaults.of(doc.flow).isEmpty) {
            zos.putDeflated(FlowXml.ENTRY_NAME, FlowXml.write(doc.flow))
        }
        // The templates the styles name ride along, so the note draws the same without them installed.
        for ((key, text) in usedTemplates(doc)) {
            zos.putDeflated("$TEMPLATE_DIR$key$TEMPLATE_EXT", text.encodeToByteArray())
        }
        // Text markups, in their own XFDF entry written only when there are any, like the flow.
        if (doc.pages.any { it.markups.isNotEmpty() }) {
            zos.putDeflated(MarkupsXfdf.ENTRY_NAME, MarkupsXfdf.write(doc.pages) { geometryOf(doc, doc.pages[it]) })
        }
        // The manifest streams straight into the deflater: a dense note's JSON is never
        // materialized as an org.json DOM, a String, or a byte[] (three copies per save).
        zos.deflated("manifest.json") { sink ->
            val probe = object : Sink by sink {
                override fun write(source: Buffer, byteCount: Long) {
                    val started = monotonicNanos()
                    sink.write(source, byteCount)
                    nanos += monotonicNanos() - started
                    bytes += byteCount
                }
                var nanos = 0L
                var bytes = 0L
            }
            writeJson(probe) { writeManifest(it, doc, assets, audio) }
            timing?.deflateMs = probe.nanos / 1_000_000L
            timing?.manifestBytes = probe.bytes
        }
    }

    private fun geometryOf(doc: Document, page: Page): PdfPageGeometry =
        page.pdfKey?.let { pdfGeometry(doc, it) } ?: PdfPageGeometry.flipped(page.height * 72.0 / doc.dpi)

    fun usedTemplates(doc: Document): List<Pair<String, String>> =
        usedTemplateKeys(doc).mapNotNull { k -> doc.templates[k]?.let { k to it } }

    private fun usedTemplateKeys(doc: Document): Set<String> {
        val keys = mutableSetOf<String>()
        doc.style.template?.let { keys.add(it) }
        for (page in doc.pages) page.style.template?.let { keys.add(it) }
        return keys.sorted().toSet()
    }

    fun storedEntries(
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

    fun imageAssets(doc: Document): List<Pair<String, File>> {
        val out = ArrayList<Pair<String, File>>()
        for (page in doc.pages) {
            for (item in page.items) {
                if (item !is ImageItem) continue
                // Readers match assets by manifest name (any extension); .svg keeps the bundle
                // honest and older readers skip the item they can't decode.
                val ext = if (Svg.isSvgFile(item.image.file)) "svg" else "png"
                out.add("assets/image-${out.size.toString().padStart(3, '0')}.$ext" to item.image.file)
            }
        }
        return out
    }

    fun audioAssets(doc: Document): List<Pair<String, File>> {
        val out = ArrayList<Pair<String, File>>()
        for (page in doc.pages) {
            for (item in page.items) {
                if (item !is AudioItem) continue
                out.add("$AUDIO_ASSET${out.size.toString().padStart(3, '0')}.${audioExt(item.audio.ext)}" to item.audio.file)
            }
        }
        return out
    }

    private fun writeManifest(j: JsonWrite, doc: Document, assets: List<Pair<String, File>>, audio: List<Pair<String, File>>) {
        j.beginObject()
        j.name("format").value(FORMAT)
        j.name("version").value(VERSION)
        j.name("writer").value(WRITER)
        doc.bodyStartPage?.let { j.name("body_start_page").value(it) }
        doc.created?.let { j.name("created").value(Instant.fromEpochMilliseconds(it).toString()) }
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
        for (page in doc.pages) writePage(j, page, assets, nextAsset, audio, nextAudio, doc.hasReferenceAnchors)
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
        withReferences: Boolean,
    ) {
        j.beginObject()
        j.name("width").value(page.width)
        j.name("height").value(page.height)
        j.name("pdf_page")
        page.pdfPage?.let { j.value(it) } ?: j.nullValue()
        if (page.pdfPage != null && page.pdfTurn != 0) j.name("pdf_turn").value(page.pdfTurn)
        if (page.cover) j.name("cover").value(true)
        LayerJson.write(j, page.layers)
        j.name("items").beginArray()
        // Ids only for what a connector on this page glues to; a page without connectors writes none.
        val ids = GlueIds.of(page.items)
        for (item in page.items) {
            when (item) {
                is Stroke -> writeStroke(j, item, layerId = page.layerIdForWrite(item))
                is ImageItem -> {
                    // The name was decided by [imageAssets]' walk of these same items; taking it
                    // from there keeps the entry and the manifest agreeing by construction.
                    val name = assets.getOrNull(nextAsset[0]++)?.first ?: continue
                    writeImage(j, item, name, ids[item], layerId = page.layerIdForWrite(item))
                }
                is AudioItem -> {
                    val name = audio.getOrNull(nextAudio[0]++)?.first ?: continue
                    writeAudio(j, item, name, layerId = page.layerIdForWrite(item))
                }
                is TextItem -> writeText(j, item, ids[item], layerId = page.layerIdForWrite(item))
                is ShapeItem -> writeShape(j, item, ids[item], layerId = page.layerIdForWrite(item))
                is ConnectorItem -> writeConnector(j, item, ids, layerId = page.layerIdForWrite(item))
                is TapeItem -> writeTape(j, item, layerId = page.layerIdForWrite(item))
                else -> {} // unrecognized kind: not written
            }
        }
        j.endArray()
        writeStyle(j, page.style)
        writeMargins(j, page.margins)
        writeRooms(j, page.rooms)
        if(withReferences) j.name("reference_id").value(requireNotNull(page.referenceIdentity.id))
        j.endObject()
    }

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

    private fun writeCuts(j: JsonWrite, cuts: List<CutEdge>) {
        if (cuts.isEmpty()) return
        j.name("cuts").beginArray()
        for (c in cuts) j.beginArray().value(c.x).value(c.y).value(c.nx).value(c.ny).endArray()
        j.endArray()
    }

    private fun writeStroke(j: JsonWrite, s: Stroke, layerId: String? = s.layerId) {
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
        s.group?.let { j.name("group").value(it) }
        layerId?.takeUnless { it == com.xnotes.core.model.DrawingLayers.DEFAULT }?.let { j.name("layer").value(it) }
        j.endObject()
    }

    private fun writeImage(j: JsonWrite, item: ImageItem, assetName: String, id: Int?, layerId: String? = item.layerId) {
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
        item.group?.let { j.name("group").value(it) }
        layerId?.takeUnless { it == com.xnotes.core.model.DrawingLayers.DEFAULT }?.let { j.name("layer").value(it) }
        j.endObject()
    }

    private fun writeAudio(j: JsonWrite, a: AudioItem, assetName: String, layerId: String? = a.layerId) {
        j.beginObject()
        j.name("kind").value(AudioItem.KIND)
        j.name("asset").value(assetName)
        j.name("rect").beginArray().value(a.rect.x).value(a.rect.y).value(a.rect.w).value(a.rect.h).endArray()
        j.name("rid").value(a.rid)
        j.name("name").value(a.name)
        j.name("duration_ms").value(a.audio.durationMs)
        if (a.audio.peaks.isNotEmpty()) j.name("peaks").value(Base64.encode(a.audio.peaks))
        if (a.locked) j.name("locked").value(true)
        a.group?.let { j.name("group").value(it) }
        layerId?.takeUnless { it == com.xnotes.core.model.DrawingLayers.DEFAULT }?.let { j.name("layer").value(it) }
        j.endObject()
    }

    private fun writeSync(j: JsonWrite, m: SyncMark) {
        j.name("rec").value(m.rid)
        j.name("rec_ms").value(m.ms)
    }

    private fun writeText(j: JsonWrite, t: TextItem, id: Int?, layerId: String? = t.layerId) {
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
        if (isRich(flow)) j.name("flow").value(FlowXml.write(flow).decodeToString())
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
        t.sync?.let { writeSync(j, it) }
        if (t.locked) j.name("locked").value(true)
        t.group?.let { j.name("group").value(it) }
        layerId?.takeUnless { it == com.xnotes.core.model.DrawingLayers.DEFAULT }?.let { j.name("layer").value(it) }
        j.endObject()
    }

    private fun isRich(flow: TextFlow): Boolean =
        flow.paragraphs.any { p -> !p.isDefaultStyle() || p.runs.any { it.style != CharStyle.DEFAULT } }

    private fun writeShape(j: JsonWrite, s: ShapeItem, id: Int?, layerId: String? = s.layerId) {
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
            if (!s.isFree) j.name(if (s.flip == Flip.NONE) "geom" else "flip_geom").value(s.shape.id)
            if (s.flip != Flip.NONE) j.name("flip").value(s.flip.id)
            val f = s.box
            j.name("rect").beginArray().value(f.x).value(f.y).value(f.w).value(f.h).endArray()
            if (s.rotation != 0.0) j.name("angle").value(s.rotation)
            s.path?.takeIf { s.isFree && (own || !FreePath.isVertexList(it)) }?.let { j.name("path").value(FreePath.toSvg(it)) }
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
        s.sync?.let { writeSync(j, it) }
        if (s.locked) j.name("locked").value(true)
        s.group?.let { j.name("group").value(it) }
        layerId?.takeUnless { it == com.xnotes.core.model.DrawingLayers.DEFAULT }?.let { j.name("layer").value(it) }
        j.endObject()
    }

    private fun writeTape(j: JsonWrite, t: TapeItem, layerId: String? = t.layerId) {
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
        layerId?.takeUnless { it == com.xnotes.core.model.DrawingLayers.DEFAULT }?.let { j.name("layer").value(it) }
        j.endObject()
    }

    private fun writeConnector(j: JsonWrite, c: ConnectorItem, ids: Map<CanvasItem, Int>, layerId: String? = c.layerId) {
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
        layerId?.takeUnless { it == com.xnotes.core.model.DrawingLayers.DEFAULT }?.let { j.name("layer").value(it) }
        j.endObject()
    }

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
        s.accentColor?.let {
            j.name("accent_color")
            writeRgba(j, it)
        }
        s.params?.takeIf { it.isNotEmpty() }?.let { params ->
            j.name("params").beginObject()
            for ((k, v) in params.entries.sortedBy { it.key }) j.name(k).value(v)
            j.endObject()
        }
        s.colors?.takeIf { it.isNotEmpty() }?.let { colors ->
            j.name("colors").beginObject()
            for ((k, v) in colors.entries.sortedBy { it.key }) {
                j.name(k)
                writeRgba(j, v)
            }
            j.endObject()
        }
        j.endObject()
    }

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

    private fun writeNewPageSize(j: JsonWrite, c: PageSizeChoice) {
        j.name("new_page_size").beginObject()
        j.name("size").value(c.size.name.lowercase())
        j.name("orientation").value(c.orientation.toName())
        j.name("custom_width_mm").value(c.customWidthMm)
        j.name("custom_height_mm").value(c.customHeightMm)
        j.endObject()
    }

    fun read(input:Source,pdfDir:File?=null,imageDir:File?=null,timing:ReadTiming?=null,pdfStore:((Source)->File)?=null):Document =
        readDocument(input,pdfDir,imageDir,timing,pdfStore,false)

    fun readObserved(input:Source,pdfDir:File,imageDir:File,timing:ReadTiming?=null,
        pdfStore:((Source)->File)?=null):ObservedRead {
        var complete = false
        val document = readDocument(input, pdfDir, imageDir, timing, pdfStore, false,
            onRead = { _, survived -> complete = survived })
        return ObservedRead(document, complete)
    }
    fun readComplete(input: Source, pdfDir: File, imageDir: File, timing: ReadTiming? = null,
                     pdfStore: ((Source) -> File)? = null, preserveInkSamples: Boolean = false): ObservedRead {
        var complete = false
        val document = readDocument(input, pdfDir, imageDir, timing, pdfStore, false,
            requireCompleteItems = true, simplifyOnLoad = !preserveInkSamples,
            onRead = { _, survived -> complete = survived })
        require(complete)
        return ObservedRead(document, complete)
    }

    class ObservedRead internal constructor(val document:Document,val complete:Boolean)

    fun readInkCopy(input:Source,imageDir:File?=null):Document = readDocument(input,null,imageDir,null,null,true)

    internal fun readNote(directory: BundleDirectory, assets: File, pdfStore: (Source) -> File): Document {
        var complete = false
        val note = readDocument(null, assets, assets, null, pdfStore, false, requireCompleteItems = true,
            simplifyOnLoad = false, directory = directory, onRead = { _, survived -> complete = survived })
        require(complete)
        return note
    }

    private fun readDocument(
        input: Source?,
        pdfDir: File? = null,
        imageDir: File? = null,
        timing: ReadTiming? = null,
        pdfStore: ((Source) -> File)? = null,
        independentCopy:Boolean,
        requireCompleteItems:Boolean=false,
        simplifyOnLoad:Boolean=true,
        onRead:((Document,Boolean)->Unit)?=null,
        directory: BundleDirectory? = null,
    ): Document {
        val created=ArrayList<File>()
        try {
            var manifest: ParsedManifest? = null
            var identity: BundleIdentity? = null
            var anchorMarker:AnchorMetadata?=null
            val entryNames=hashSetOf<String>();var duplicateEntry=false
            var flowBytes: ByteArray? = null
            var markupBytes: ByteArray? = null
            var unreadableMarkup=false
            val templates = HashMap<String, String>()
            val packages = HashMap<String, File>()
            val imageFiles = HashMap<String, File>()
            val audioFiles = HashMap<String, File>()
            var pdfFile: File? = null
            var embeddedPdfSeen=false
            (directory?.reader() ?: bundleReader(requireNotNull(input))).use { archive ->
                var entry = archive.next()
                while (entry != null) {
                    if(!entryNames.add(entry.name)) duplicateEntry=true
                    if (!entry.isDirectory) {
                        val name = entry.name
                        val zis = entry.data
                        if(name==AnchorMetadata.ENTRY) {
                            require(anchorMarker==null) {"Duplicate anchor metadata"};anchorMarker=AnchorMetadata.decode(requireNotNull(readAtMost(zis, AnchorMetadata.MAX_BYTES.toInt())) { "Anchor marker too large" })
                        } else if (name == BundleIdentity.ENTRY) {
                            require(identity == null) { "Duplicate document identity" }
                            identity = decodeIdentity(zis)
                        } else if (name == "manifest.json") {
                            // Parsed straight off the zip stream: a dense note's manifest is never
                            // materialized as bytes, a String, or an org.json DOM (which held a boxed
                            // wrapper per number and made big notes cost minutes and ~3x their heap).
                            if (manifest == null) {
                                val probe = object : ForwardingSource(zis) {
                                    var nanos = 0L
                                    override fun read(sink: Buffer, byteCount: Long): Long {
                                        val started = monotonicNanos()
                                        return super.read(sink, byteCount).also { nanos += monotonicNanos() - started }
                                    }
                                }
                                val started = monotonicNanos()
                                manifest = try {
                                    parseManifest(JsonPull(jsonChars(probe)),independentCopy,requireCompleteItems)
                                } catch (_: JsonPullException) {
                                    throw XNoteFormatException(NOT_XNOTE)
                                }
                                timing?.inflateMs = probe.nanos / 1_000_000L
                                timing?.parseMs = (monotonicNanos() - started - probe.nanos) / 1_000_000L
                            }
                        } else if (name == "assets/source.pdf") {
                            embeddedPdfSeen=true
                            // Never slurp the PDF into memory: stream it to disk (or skip it).
                            if (pdfDir != null) {
                                val started = monotonicNanos()
                                pdfFile = if (pdfStore != null) {
                                    // The codec owns the ZIP. A sink may consume/close its entry view
                                    // without closing the following manifest, identity or assets.
                                    pdfStore(zis)
                                } else {
                                    val f = temporaryAsset("src", ".pdf", pdfDir).also {created+=it}
                                    f.receive(zis)
                                    f
                                }
                                timing?.assetsMs += (monotonicNanos() - started) / 1_000_000L
                            }
                        } else if (name.startsWith("assets/image-")) {
                            // Stream images to disk too (or skip): a note full of large images must never
                            // load all their encoded bytes into the heap at once.
                            if (imageDir != null) {
                                val started = monotonicNanos()
                                val f = temporaryAsset("img", null, imageDir).also {created+=it}
                                f.receive(zis)
                                imageFiles[name] = f
                                timing?.assetsMs += (monotonicNanos() - started) / 1_000_000L
                            }
                        } else if (name.startsWith(AUDIO_ASSET)) {
                            // A recording streams to disk beside the images; it is played from the file.
                            if (imageDir != null) {
                                val started = monotonicNanos()
                                val f = temporaryAsset("aud", null, imageDir).also {created+=it}
                                f.receive(zis)
                                audioFiles[name] = f
                                timing?.assetsMs += (monotonicNanos() - started) / 1_000_000L
                            }
                        } else if (name.startsWith(TEMPLATE_ASSET) && name.endsWith(TEMPLATE_EXT)) {
                            // A packaged template goes to disk like an image, so its pictures never sit in the heap.
                            val key = name.substring(TEMPLATE_ASSET.length, name.length - TEMPLATE_EXT.length)
                            if (imageDir != null && TEMPLATE_KEY.matches(key)) {
                                val f = temporaryAsset("tpl", TEMPLATE_EXT, imageDir).also {created+=it}
                                f.receive(zis)
                                packages[key] = f
                            }
                        } else if (name == FlowXml.ENTRY_NAME) {
                            flowBytes = zis.readByteArray()
                        } else if (name == MarkupsXfdf.ENTRY_NAME) {
                            markupBytes=readAtMost(zis,MarkupsXfdf.MAX_BYTES)
                            unreadableMarkup=markupBytes==null
                        } else if (name.startsWith(TEMPLATE_DIR) && name.endsWith(TEMPLATE_EXT)) {
                            val key = name.substring(TEMPLATE_DIR.length, name.length - TEMPLATE_EXT.length)
                            val bytes = readAtMost(zis, TemplateReader.MAX_BYTES)
                            if (TEMPLATE_KEY.matches(key) && bytes != null) templates[key] = bytes.decodeToString()
                        }
                        // Anything else is an asset from a newer version: skipped, never buffered.
                    }

                    entry = archive.next()
                }
            }

            val m = manifest ?: throw XNoteFormatException(NOT_XNOTE)
            if (!m.formatOk) throw XNoteFormatException(NOT_XNOTE)

            val doc = Document(dpi = m.dpi)
            identity?.let { doc.identity = it }
            doc.bodyStartPage = m.bodyStartPage?.takeIf { it >= 0 }
            doc.created = m.created
            doc.templates = templates
            doc.templatePackages = packages
            doc.style = m.style
            doc.margins = m.margins
            doc.newPageSize = m.newPageSize

            require(identity?.externalPdf != true || m.hasPdf) { com.xnotes.storage.StorageText.t(com.xnotes.storage.StorageMsg.PDF_RESOURCE_CORRUPT) }
            if (requireCompleteItems && identity?.externalPdf != true) {
                require(m.hasPdf == embeddedPdfSeen) { "Embedded PDF and manifest disagree" }
            }
            if (m.hasPdf) {
                if (identity?.externalPdf == true && pdfFile == null && pdfDir != null) {
                    val id = requireNotNull(identity?.pdfResource)
                    pdfFile = requireNotNull(resolvePdf) { com.xnotes.storage.StorageText.t(com.xnotes.storage.StorageMsg.PDF_RESOURCE_CORRUPT) }(id)
                }
                doc.pdfFile = pdfFile
            } else {
                if (pdfStore == null) pdfFile?.remove() // a stray PDF with no manifest flag: don't leak the temp file
            }

            doc.bookmarks.addAll(m.bookmarks)
            flowBytes?.let {if(!FlowXml.readObservedInto(doc.flow,it)) m.lost()}

            if (m.pages.isEmpty()) {
                m.lost()
                require(anchorMarker==null && !independentCopy) {"Cannot substitute a new blank page for a reference or recovery document"}
                m.anchors.complete(null,identity,emptySequence())
                doc.pages.add(Page.blank(PageSize.A4, Orientation.PORTRAIT, m.dpi))
                onRead?.invoke(doc,false);return doc
            }
            doc.pages.addAll(m.pages)
            if (m.writer < OWN_TEMPLATE_SETTINGS_SINCE) doc.keepBorrowedTemplateSettings()
            if(unreadableMarkup) m.lost()
            markupBytes?.let {if(!MarkupsXfdf.readObservedInto(doc.pages,it)) m.lost()}

            // Image entries stream out of the zip after the manifest, so image items materialize only
            // now that their files exist; the recorded index restores each one's z-order slot.
            for ((page, specs, glue) in m.pageImages) {
                var dropped = 0
                for (spec in specs) {
                    val item = when (spec) {
                        is PendingImage -> materializeImage(spec, imageFiles, anchorMarker!=null || independentCopy)
                        is PendingAudio -> materializeAudio(spec, audioFiles, m.dpi)
                    }
                    if (item == null || (independentCopy && page.layers.entries.none { it.id == item.layerId })) {
                        m.lost();dropped++
                    } else {
                        require(page.layers.entries.any { it.id == item.layerId })
                        page.items.add(spec.index - dropped, item)
                        if (spec is PendingImage) glue.named(item, spec.id)
                    }
                }
            }
            if(independentCopy) {
                // Pending indices refer to the original immediate members: filter only after all
                // assets have been inserted, otherwise a prior omission shifts their z-order.
                for(page in doc.pages) page.items.removeAll {item -> page.layers.entries.none {it.id == item.layerId}}
            }
            // A recording whose item did not survive leaves its file behind; nothing else will delete it.
            val used = m.pageImages.flatMap { it.second }.filterIsInstance<PendingAudio>().map { it.asset }.toSet()
            for ((name, f) in audioFiles) if (name !in used) f.remove()
            // Every page's items are in, so connectors can glue to whatever their ends name.
            for ((index,glue) in m.pageGlue.withIndex()) glue.resolve(doc.pages[index].items)

            if(anchorMarker!=null && !independentCopy) {
                require(identity?.externalPdf!=true || !embeddedPdfSeen) {"Reference-only PDF identity cannot be overridden by embedded data"}
                require(!m.hasPdf || doc.pdfFile?.let {it.readableFile()}==true) {"Cannot expose an anchored note without its PDF original"}
                require(m.hasPdf || (!embeddedPdfSeen && doc.pages.none {it.pdfPage!=null})) {"Inconsistent anchored PDF background"}
            }
            require(anchorMarker==null || !duplicateEntry) {"Duplicate anchored ZIP entries"}
            doc.hasReferenceAnchors=m.anchors.complete(anchorMarker,identity,doc.pages.asSequence().map {it.referenceIdentity})

            // Ink written before pen-up sample reduction shipped (writer < 43, or no writer field at
            // all) carries far more samples than the ribbon needs; compact it once at load. In-memory
            // only — the file shrinks whenever the user next edits and saves.
            if (simplifyOnLoad && m.writer < SIMPLIFIED_SINCE && StrokeSimplify.enabled) {
                val compactStart = monotonicNanos()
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
                timing?.compactMs = (monotonicNanos() - compactStart) / 1_000_000L
            }
            if(independentCopy) {
                doc.omittedOnCopy=(m.rawItems-doc.pages.sumOf {it.items.size}).coerceAtLeast(0)
                doc.identity=BundleIdentity()
                doc.pdfFile=null
                for(page in doc.pages) {page.pdfPage=null;page.pdfTurn=0}
                if(doc.hasReferenceAnchors) doc.enableReferenceAnchors()
                doc.dirty=true
            }
            if(doc.hasReferenceAnchors && !independentCopy) doc.bindLoadedReferenceScope()
            onRead?.invoke(doc,m.complete)
            return doc
        } catch(error:Throwable) {
            // Only files allocated by this call are ours; shared/borrowed PDFs never enter this list.
            created.forEach {runCatching {it.remove()}}
            throw error
        }

    }

    private class ParsedManifest(val independentCopy:Boolean,val requireCompleteItems:Boolean=false) {
        var complete=true
        fun lost() {complete=false;if(requireCompleteItems) throw XNoteFormatException("A note body element could not be decoded")}
        val anchors=AnchorReadState(independentCopy)
        var rawItems=0
        var formatOk = false
        var writer = 0
        var bodyStartPage: Int? = null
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
        val sync: SyncMark?,
        val group: Int? = null,
        val layerId: String? = com.xnotes.core.model.DrawingLayers.DEFAULT,
        val part: Rect? = null,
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
        val layerId: String? = com.xnotes.core.model.DrawingLayers.DEFAULT,
    ) : Pending(index, asset)

    fun peek(file: com.xnotes.kio.PositionedFile): NotePeek? = runCatching { ZipTail.readEntry(file, "manifest.json", ::peekManifest) }.getOrNull()

    fun peek(input: Source): NotePeek? = runCatching {
        bundleReader(input).use { archive ->
            var entry = archive.next()
            while (entry != null) {
                if (entry.name == "manifest.json") return@runCatching peekManifest(entry.data)
                entry = archive.next()
            }
            null
        }
    }.getOrNull()

    fun peekManifest(json: Source): NotePeek? {
        val p = JsonPull(jsonChars(json))
        var isNote = false
        var hasPdf = false
        var created: Long? = null
        var pages = 0
        p.beginObject()
        while (p.hasNext()) {
            when (p.nextName()) {
                "format" -> isNote = stringOr(p, "") == FORMAT
                "created" -> created = stringOrNull(p)?.let { runCatching { Instant.parse(it).toEpochMilliseconds() }.getOrNull() }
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

    private fun parseManifest(p:JsonPull,independentCopy:Boolean=false,requireCompleteItems:Boolean=false):ParsedManifest {
        val m=ParsedManifest(independentCopy,requireCompleteItems)
        p.beginObject();val anchorKeys=hashSetOf<String>()
        while (p.hasNext()) {
            val key=p.nextName();m.anchors.key(anchorKeys,key)
            when (key) {
                "version" -> m.anchors.version(p)
                "format" -> {
                    if (stringOr(p, "") != FORMAT) throw XNoteFormatException(NOT_XNOTE)
                    m.formatOk = true
                }
                "writer" -> m.writer = intOr(p, 0)
                "created" -> m.created = stringOrNull(p)?.let { runCatching { Instant.parse(it).toEpochMilliseconds() }.getOrNull() }
                "dpi" -> m.dpi = intOr(p, PageSize.DEFAULT_DPI)
                "has_pdf" -> m.hasPdf = boolOr(p, false)
                "style" -> m.style = parseStyle(p)
                "margins" -> m.margins = parseMargins(p)
                "body_start_page" -> m.bodyStartPage = intOr(p, -1).takeIf { it >= 0 }
                "new_page_size" -> m.newPageSize = parseNewPageSize(p)
                "bookmarks" -> parseBookmarks(p, m.bookmarks)
                "pages" -> parsePages(p, m)
                else -> p.skipValue()
            }
        }
        p.endObject()
        m.anchors.root(anchorKeys,"pages")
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
        if (p.peek() != JsonPull.Token.BEGIN_ARRAY) {m.lost();m.anchors.invalid();return p.skipValue()}
        val (fallbackW, fallbackH) = PageSize.A4.pixels(Orientation.PORTRAIT, m.dpi)
        p.beginArray()
        while (p.hasNext()) {
            if (p.peek() != JsonPull.Token.BEGIN_OBJECT) {
                m.lost();m.anchors.invalid();m.anchors.observe(null);p.skipValue()
                continue
            }
            var referenceId:String?=null;var referenceSeen=false
            val anchorKeys=hashSetOf<String>()
            var width = fallbackW
            var height = fallbackH
            var pdfPage: Int? = null
            var pdfTurn = 0
            var cover = false
            var style = PageStyle()
            var margins = PageMargins()
            var rooms = emptyList<Room>()
            var layers = com.xnotes.core.model.DrawingLayers()
            val items = mutableListOf<CanvasItem>()
            val pending = ArrayList<Pending>()
            val glue = GlueRead()
            p.beginObject()
            while (p.hasNext()) {
                val key=p.nextName();m.anchors.key(anchorKeys,key)
                when (key) {
                    "reference_id" -> {require(!referenceSeen);referenceSeen=true;referenceId=p.nextString().also {com.xnotes.core.model.ReferenceIdentity.requireUuid(it)}}
                    "width" -> width = doubleOr(p, fallbackW)
                    "height" -> height = doubleOr(p, fallbackH)
                    "pdf_page" -> pdfPage = intOrNull(p)
                    "pdf_turn" -> pdfTurn = intOrNull(p) ?: 0
                    "cover" -> cover = boolOr(p, false)
                    "style" -> style = parseStyle(p)
                    "margins" -> margins = parseMargins(p)
                    "rooms" -> rooms = parseRooms(p)
                    "layers" -> layers = LayerJson.read(p)
                    "items" -> parseItems(p, items, pending, glue, m)
                    else -> p.skipValue()
                }
            }
            p.endObject()
            if (!(width > 0.0 && width.isFinite() && height > 0.0 && height.isFinite())) {
                m.lost()
                // a page with no area (a broken PDF page from an older import) takes its neighbour's size
                val prev = m.pages.lastOrNull()
                width = prev?.width ?: fallbackW
                height = prev?.height ?: fallbackH
                pdfPage = null
            }
            m.anchors.observe(referenceId)
            val page = Page(
                width = width, height = height, items = items, pdfPage = pdfPage, style = style, margins = margins,
                pdfTurn = if (pdfPage == null) 0 else PageTurn.normalize(pdfTurn),
                rooms = roomsWithin(rooms, width, height),
            )
            m.anchors.bind(page.referenceIdentity,referenceId)
            page.layers.restore(layers.entries, layers.activeId)
            if(!m.independentCopy) require(page.items.all { item -> layers.entries.any { it.id == item.layerId } })
            // Only the first page can be the cover; a flag anywhere else is dropped.
            page.cover = cover && m.pages.isEmpty()
            m.pages.add(page)
            m.pageGlue.add(glue)
            if (pending.isNotEmpty()) m.pageImages.add(Triple(page, pending, glue))
        }
        p.endArray()
    }

    private sealed interface ParsedItem {
        class Actual(val item:CanvasItem):ParsedItem
        class Deferred(val pending:Pending):ParsedItem
    }
    private fun parseItems(p:JsonPull,items:MutableList<CanvasItem>,pending:MutableList<Pending>,glue:GlueRead,m:ParsedManifest) {
        if(p.peek()!=JsonPull.Token.BEGIN_ARRAY) {m.lost();return p.skipValue()}
        p.beginArray()
        while(p.hasNext()) {
            m.rawItems++
            when(val read=parseItem(p,items.size+pending.size,glue)) {
                is ParsedItem.Actual->items.add(read.item)
                is ParsedItem.Deferred->pending.add(read.pending)
                null->m.lost()
            }
        }
        p.endArray()
    }

    private class ItemScratch {
        var locked = false
        var group: Int? = null
        var layerId: String? = com.xnotes.core.model.DrawingLayers.DEFAULT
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

    private fun parseItem(p:JsonPull,index:Int,glue:GlueRead):ParsedItem? {
        if(p.peek()!=JsonPull.Token.BEGIN_OBJECT) {p.skipValue();return null}
        val s = ItemScratch()
        p.beginObject()
        while (p.hasNext()) {
            when (p.nextName()) {
                "kind" -> s.kind = stringOr(p, "")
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
                "locked" -> s.locked = boolOr(p, false)
                "group" -> s.group = intOrNull(p)
                "layer" -> s.layerId = stringOr(p, com.xnotes.core.model.DrawingLayers.DEFAULT)
                "rid" -> s.rid = intOr(p, 0)
                "name" -> s.name = stringOr(p, "")
                "duration_ms" -> s.durationMs = intOr(p, 0)
                "peaks" -> s.peaks = stringOrNull(p)?.let { runCatching { Base64.decode(it) }.getOrNull() }
                "rec" -> s.rec = intOrNull(p)
                "rec_ms" -> s.recMs = intOr(p, 0)
                "mode" -> s.mode = stringOrNull(p)
                "pattern" -> s.pattern = stringOrNull(p)
                "cuts" -> s.cuts = parseCuts(p)
                "part" -> s.part = rectOrNull(p)?.let { partWithin(it) }
                else -> p.skipValue()
            }
        }
        p.endObject()
        val sync=s.rec?.let {SyncMark(it,s.recMs)}
        val read=when(s.kind) {
            Stroke.KIND->ParsedItem.Actual(buildStroke(s))
            ImageItem.KIND->s.asset?.takeIf {it.isNotEmpty()}?.let {asset->
                ParsedItem.Deferred(PendingImage(index,asset,s.rect,s.srcW,s.srcH,s.orientation,s.angle,
                    Flip.fromId(s.flip),s.locked,s.id,sync,s.group,s.layerId,s.part))
            }
            AudioItem.KIND->s.asset?.takeIf {it.isNotEmpty()}?.let {asset->
                ParsedItem.Deferred(PendingAudio(index,asset,s.rect,s.rid,s.name,s.durationMs,s.peaks ?: ByteArray(0),s.locked,s.group,s.layerId))
            }
            // A box is dropped when left empty; one saved mid-typing with no words yet goes the same way.
            TextItem.KIND->buildText(s).takeIf { it.text.isNotBlank() }?.let { ParsedItem.Actual(it) }
            ShapeItem.KIND,ShapeItem.GLYPHS_KIND,ShapeItem.FILL_KIND->{
                val c=s.connector
                ParsedItem.Actual(if(c!=null && s.kind==ShapeItem.KIND) buildConnector(s,c,glue) else buildShape(s))
            }
            TapeItem.KIND->buildTape(s)?.let {ParsedItem.Actual(it)}
            else->null
        }
        if(read is ParsedItem.Actual) {
            val item=read.item;item.layerId=s.layerId;glue.named(item,s.id)
            if(s.locked) item.locked=true
            if(s.group!=null) item.group=s.group
            if(sync!=null) item.sync=sync
        }
        return read
    }

    private fun buildTape(s: ItemScratch): TapeItem? {
        val mode = TapeMode.fromId(s.mode)
        val points = s.points ?: return null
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

    private fun buildConnector(s: ItemScratch, cs: ConnectorScratch, glue: GlueRead): ConnectorItem {
        val pts = s.points.orEmpty()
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
        s.points?.let { verts ->
            return ShapeItem.poly(
                kind, verts, strokeRgba, s.strokeWidth, s.fillRgba, s.neon, s.neonStrength,
                s.dashed, s.dashLength, s.dashGap,
            )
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

    private fun materializeImage(spec: PendingImage, imageFiles: Map<String, File>, anchored:Boolean=false): ImageItem? {
        val file = imageFiles[spec.asset] ?: return null
        if(anchored && imageCodec.probeFile(file.assetPath().toString())==null) return null
        var w = spec.srcW
        var h = spec.srcH
        if (w <= 0 || h <= 0) {
            // Legacy notes (and any without stored dims): read the native size without decoding pixels.
            val probed = imageCodec.probeFile(file.assetPath().toString()) ?: return null
            w = probed.width
            h = probed.height
        }
        val rect = spec.rect ?: Rect(0.0, 0.0, w.toDouble(), h.toDouble())
        return ImageItem(ImageData(file, w, h), rect, spec.orientation, spec.angle, spec.flip, spec.part)
            .also {
                it.locked = spec.locked
                it.sync = spec.sync
                it.group = spec.group
                it.layerId = spec.layerId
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
                it.layerId = spec.layerId
            }
    }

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

    private fun buildText(s: ItemScratch): TextItem {
        val color = if (s.autoColor) null else s.rgba ?: TextItem.DEFAULT_COLOR
        val face = FontFace.fromId(s.fontFace)
        val rich = s.flowXml?.let { xml ->
            TextItem.boxFlow(color, s.pointSize, face).also { flow ->
                FlowXml.readInto(flow, xml.encodeToByteArray())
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
        if (s.boxFill != null || s.boxBorder != null || s.boxBorderWidth != 0.0 || s.boxCorner != 0.0) {
            item.box = BoxStyle(
                s.boxFill, s.boxBorder,
                s.boxBorderWidth.coerceIn(0.0, BoxStyle.MAX_BORDER), s.boxCorner.coerceIn(0.0, BoxStyle.MAX_CORNER),
            )
        }
        return item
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
        while (p.hasNext()) ptOrNull(p)?.let { out.add(it) }
        p.endArray()
        return if (out.size >= 2) out else null
    }

    companion object {
        const val FORMAT = "xnote"
        const val VERSION = 1

        const val WRITER = 67

        private const val SIMPLIFIED_SINCE = 43

        private const val OWN_TEMPLATE_SETTINGS_SINCE = 67

        private const val NOT_XNOTE = "Not an xnotes document"

        private const val STAND_IN_FLATTEN = 0.25

        private const val TEMPLATE_DIR = "templates/"

        private const val AUDIO_ASSET = "assets/audio-"

        fun audioExt(ext: String): String = ext.lowercase().takeIf { Regex("[a-z0-9]{1,5}").matches(it) } ?: "m4a"

        private const val TEMPLATE_ASSET = "assets/template-"
        private const val TEMPLATE_EXT = ".xtemplate"

        val TEMPLATE_KEY = Regex("[A-Za-z0-9._-]{1,64}")
    }
}

class NotePeek(val pages: Int, val hasPdf: Boolean, val created: Long?)
