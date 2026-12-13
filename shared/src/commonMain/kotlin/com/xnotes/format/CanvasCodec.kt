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
import com.xnotes.core.infinite.CanvasBackground
import com.xnotes.core.infinite.InfiniteDocument
import com.xnotes.core.infinite.Waypoint
import com.xnotes.core.model.AudioData
import com.xnotes.core.model.AudioItem
import com.xnotes.core.model.CanvasItem
import com.xnotes.core.model.ConnectorEnd
import com.xnotes.core.model.ConnectorItem
import com.xnotes.core.model.CutEdge
import com.xnotes.core.model.ImageCrop
import com.xnotes.core.model.ImageData
import com.xnotes.core.model.ImageItem
import com.xnotes.core.model.PagePattern
import com.xnotes.core.model.PageSize
import com.xnotes.core.model.PageStyle
import com.xnotes.core.model.Rgba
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
import com.xnotes.core.pal.FontFace
import com.xnotes.core.pal.ImageCodec
import com.xnotes.core.pal.TextMeasurer
import com.xnotes.core.stroke.Sample
import com.xnotes.core.stroke.StrokeEngine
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
import com.xnotes.map.MapModel

class XCanvasFormatException(message: String) : Exception(message)

class CanvasCodec(private val imageCodec: ImageCodec, private val textMeasurer: TextMeasurer) : CanvasStreamAdapters() {

    class WriteCancelled : Exception()

    fun write(doc: InfiniteDocument, out: Sink, isCancelled: () -> Boolean = { false }) {
        // Named up front by the same walk the manifest makes, so the entries can go in before it.
        val assets = imageAssets(doc)
        val audio = audioAssets(doc)
        bundleWriter(out).use { zos ->
            // ALWAYS LEVEL 1, for the reasons spelled out at the same line in [DocumentCodec.write].
            // Do not put it back to the default 6 to save disk. Speed wins here, always.
            // Assets first and the manifest LAST, matching [DocumentCodec.write]: nothing behind
            // the manifest means it can be replaced in place later without moving the assets.
            // Each image streams straight from its temp file into the bundle, never as a byte[].
            for ((name, file) in assets + audio) zos.stored(name, file) { if (isCancelled()) throw WriteCancelled() }
            zos.putDeflated(BundleIdentity.ENTRY, encodeIdentity(doc.identity))
            val map = doc.map
            val format = if (map.state.isEmpty) FORMAT else FORMAT_WITH_MAP
            if (format == FORMAT_WITH_MAP) {
                MapJson.checkLayers(map.state, doc.layers)
                zos.deflated(MapJson.ENTRY) { sink -> writeJson(sink) { json ->
                    MapJson.write(json, map) { writer, stroke -> writeStroke(writer, stroke, null) }
                } }
            }
            // The manifest streams straight into the deflater, so a dense canvas's JSON is never
            // materialized as a DOM, a String, or a byte[].
            zos.deflated("manifest.json") { sink -> writeJson(sink) { writeManifest(it, doc, assets, audio, format) } }
        }
    }

    private fun imageAssets(doc: InfiniteDocument): List<Pair<String, File>> {
        val out = ArrayList<Pair<String, File>>()
        for (item in doc.items) {
            if (item !is ImageItem) continue
            // Readers match assets by manifest name (any extension); .svg keeps the bundle honest
            // and older readers skip the item they can't decode.
            val ext = if (Svg.isSvgFile(item.image.file)) "svg" else "png"
            out.add("assets/image-${out.size.toString().padStart(3, '0')}.$ext" to item.image.file)
        }
        return out
    }

    private fun audioAssets(doc: InfiniteDocument): List<Pair<String, File>> {
        val out = ArrayList<Pair<String, File>>()
        for (item in doc.items) {
            if (item !is AudioItem) continue
            out.add("$AUDIO_ASSET${out.size.toString().padStart(3, '0')}.${audioExt(item.audio.ext)}" to item.audio.file)
        }
        return out
    }

    private fun writeManifest(j: JsonWrite, doc: InfiniteDocument, assets: List<Pair<String, File>>, audio: List<Pair<String, File>>, format: String) {
        j.beginObject()
        j.name("format").value(format)
        j.name("version").value(VERSION)
        j.name("writer").value(WRITER)
        doc.created?.let { j.name("created").value(Instant.fromEpochMilliseconds(it).toString()) }
        j.name("dpi").value(doc.dpi)
        writeBackground(j, doc.background)
        // The last view and the waypoints are written only when there is something to say.
        doc.lastView?.let {
            j.name("view")
            writeView(j, it)
        }
        if (doc.waypoints.isNotEmpty()) {
            j.name("waypoints").beginArray()
            for (wp in doc.waypoints) writeWaypoint(j, wp)
            j.endArray()
        }
        LayerJson.write(j, doc.layers)
        j.name("items").beginArray()
        val nextAsset = intArrayOf(0)
        val nextAudio = intArrayOf(0)
        val ids = GlueIds.of(doc.items)
        for (item in doc.items) writeItem(j, item, assets, nextAsset, audio, nextAudio, ids, doc.layerIdForWrite(item))
        j.endArray()
        j.endObject()
    }

    private fun writeItem(
        j: JsonWrite,
        item: CanvasItem,
        assets: List<Pair<String, File>>,
        nextAsset: IntArray,
        audio: List<Pair<String, File>>,
        nextAudio: IntArray,
        ids: Map<CanvasItem, Int>,
        layerId: String?,
    ) {
        when (item) {
            is Stroke -> writeStroke(j, item, layerId = layerId)
            is ImageItem -> {
                // The name was decided by [imageAssets]' walk of these same items; taking it from
                // there keeps the entry and the manifest agreeing by construction.
                assets.getOrNull(nextAsset[0]++)?.let { writeImage(j, item, it.first, ids[item], layerId = layerId) }
            }
            is AudioItem -> audio.getOrNull(nextAudio[0]++)?.let { writeAudio(j, item, it.first, layerId = layerId) }
            is ShapeItem -> writeShape(j, item, ids[item], layerId = layerId)
            is ConnectorItem -> writeConnector(j, item, ids, layerId = layerId)
            is TapeItem -> writeTape(j, item, layerId = layerId)
            else -> {} // text and any unrecognized kind: not written, the canvas has none
        }
    }

    private fun writeBackground(j: JsonWrite, bg: CanvasBackground) {
        j.name("background").beginObject()
        j.name("pattern").value(bg.pattern.id)
        j.name("pattern_color")
        writeRgba(j, bg.patternColor)
        j.name("spacing").value(bg.spacing)
        // Additive: written only when the canvas overrides the theme paper.
        bg.paperColor?.let {
            j.name("paper_color")
            writeRgba(j, it)
        }
        j.endObject()
    }

    private fun writeView(j: JsonWrite, v: Waypoint) {
        j.beginObject()
        j.name("cx").value(v.cx)
        j.name("cy").value(v.cy)
        j.name("zoom").value(v.zoom)
        j.endObject()
    }

    private fun writeWaypoint(j: JsonWrite, w: Waypoint) {
        j.beginObject()
        j.name("name").value(w.name)
        j.name("cx").value(w.cx)
        j.name("cy").value(w.cy)
        j.name("zoom").value(w.zoom)
        j.endObject()
    }

    private fun writeStroke(j: JsonWrite, s: Stroke, layerId: String?) {
        // Per-sample time and kept width are only meaningful to the speed pen, so they're written as
        // optional 4th and 5th elements only then; every other stroke serializes without them.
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
        // New style fields are written only when set, so a plain pen stroke's config stays minimal.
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
        if (s.tool == Tool.DASHED) {
            j.name("dash_length").value(s.config.dashLength)
            j.name("dash_gap").value(s.config.dashGap)
        }
        if (s.tool == Tool.HIGHLIGHTER) {
            j.name("highlighter_alpha").value(s.config.highlighterAlpha)
            if (s.config.highlighterInverse) j.name("highlighter_inverse").value(true)
        }
        if (s.config.opacityEnabled) j.name("opacity").value(s.config.opacity)
        j.endObject()
        // Samples are almost all of a dense manifest's bytes, so they go out through [JsonWrite.samplePoint], which rounds them: 0.01
        // content px and 0.001 pressure are far below anything visible. Rounding is idempotent,
        // so re-saving an untouched canvas stays byte-stable.
        j.name("samples").beginArray()
        for (sm in s.samples) j.samplePoint(sm.x, sm.y, sm.pressure, if (withTime) sm.t else null, sm.widthFactor.takeIf { withTime && it > 0.0 })
        j.endArray()
        if (withTime) j.name("speed_scale").value(s.speedScale)
        // The zoom the stroke was drawn at, as the scale on the ink low-pass lengths, so it
        // re-smooths on load exactly as it did under the pen.
        if (s.smoothScale != 1.0) j.name("smooth_scale").value(s.smoothScale)
        // Straight-line strokes must reload un-smoothed, else the EMA pulls their far end inward.
        if (s.straight) j.name("straight").value(true)
        // Ink room cut on a note keeps its edges when pasted here.
        if (s.cuts.isNotEmpty()) {
            j.name("cuts").beginArray()
            for (c in s.cuts) j.beginArray().value(c.x).value(c.y).value(c.nx).value(c.ny).endArray()
            j.endArray()
        }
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
        if (s.neon) {
            j.name("neon").value(true)
            j.name("neon_strength").value(s.neonStrength)
        }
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

    fun read(input: Source, imageDir: File? = null): InfiniteDocument = readDocument(input,imageDir,false).document

    fun readObserved(input: Source, imageDir: File) = readDocument(input, imageDir, false)
    class ObservedRead internal constructor(val document:InfiniteDocument,val complete:Boolean)

    fun readComplete(input: Source, imageDir: File) = readDocument(input, imageDir, true).also { require(it.complete) }
    private fun readDocument(input:Source,imageDir:File?,requireCompleteItems:Boolean):ObservedRead {
        val created=ArrayList<File>()
        try {
            var manifest: ParsedManifest? = null
            var map: MapModel? = null
            var identity: BundleIdentity? = null
            val imageFiles = HashMap<String, File>()
            val audioFiles = HashMap<String, File>()
            bundleReader(input).use { archive ->
                var entry = archive.next()
                while (entry != null) {
                    if (!entry.isDirectory) {
                        val name = entry.name
                        val zis = entry.data
                        if(name==AnchorMetadata.ENTRY) {
                            throw IllegalArgumentException("Page anchor metadata does not belong to a canvas")
                        } else if (name == BundleIdentity.ENTRY) {
                            require(identity == null) { "Duplicate document identity" }
                            identity = decodeIdentity(zis)
                        } else if (name == MapJson.ENTRY) {
                            if (map != null) throw XCanvasFormatException("Duplicate map entry")
                            map = readMapEntry(zis)
                        } else if (name == "manifest.json") {
                            // Parsed straight off the zip stream, so a dense canvas's manifest is never
                            // materialized as bytes, a String, or a DOM.
                            if (manifest != null) throw XCanvasFormatException("Duplicate canvas manifest")
                            manifest = try {
                                parseManifest(JsonPull(jsonChars(zis)),requireCompleteItems)
                            } catch (_: JsonPullException) {
                                throw XCanvasFormatException(NOT_XCANVAS)
                            }
                        } else if (name.startsWith("assets/image-")) {
                            if (imageDir != null) {
                                val f = temporaryAsset("img", null, imageDir).also {created+=it}
                                f.receive(zis)
                                imageFiles[name] = f
                            }
                        } else if (name.startsWith(AUDIO_ASSET)) {
                            // A recording streams to disk beside the images; it is played from the file.
                            if (imageDir != null) {
                                val f = temporaryAsset("aud", null, imageDir).also {created+=it}
                                f.receive(zis)
                                audioFiles[name] = f
                            }
                        }
                        // Anything else is an asset from a newer version: skipped, never buffered.
                    }

                    entry = archive.next()
                }
            }

            val m = manifest ?: throw XCanvasFormatException(NOT_XCANVAS)
            MapJson.checkEntry(m.format ?: throw XCanvasFormatException(NOT_XCANVAS), map != null)

            val doc = InfiniteDocument(dpi = m.dpi)
            identity?.let { doc.identity = it }
            doc.created = m.created
            doc.background = m.background
            doc.lastView = m.view
            doc.waypoints.addAll(m.waypoints)

            // Image entries stream out of the zip after the manifest, so image items materialize only
            // now that their files exist; the recorded slot restores each one's z-order position.
            val items = ArrayList<CanvasItem>(m.items.size + m.images.size)
            items.addAll(m.items)
            var dropped = 0
            for (spec in m.images) {
                val item = when (spec) {
                    is PendingImage -> materializeImage(spec, imageFiles)
                    is PendingAudio -> materializeAudio(spec, audioFiles, m.dpi)
                }
                if (item == null) {
                    if(requireCompleteItems) throw XCanvasFormatException("A canvas item asset could not be decoded")
                    dropped++
                } else {
                    items.add(spec.index - dropped, item)
                    if (spec is PendingImage) m.glue.named(item, spec.id)
                }
            }
            // A recording whose item did not survive leaves its file behind; nothing else will delete it.
            val used = m.images.filterIsInstance<PendingAudio>().map { it.asset }.toSet()
            for ((name, f) in audioFiles) if (name !in used) f.remove()
            // Every item is in, so connectors can glue to whatever their ends name.
            m.glue.resolve()
            doc.layers.restore(m.layers.entries, m.layers.activeId)
            require(items.all { item -> doc.layers.entries.any { it.id == item.layerId } })
            map?.let {
                MapJson.checkLayers(it.state, doc.layers)
                doc.map = it
            }
            doc.addAll(items)
            return ObservedRead(doc, m.completeItems && dropped == 0)
        } catch(error:Throwable) {
            // Only files allocated by this call are ours; shared/borrowed PDFs never enter this list.
            created.forEach {runCatching {it.remove()}}
            throw error
        }

    }

    fun peek(file: com.xnotes.kio.PositionedFile): CanvasPeek? = runCatching { ZipTail.readEntry(file, "manifest.json", ::peekManifest) }.getOrNull()

    fun peek(input: Source): CanvasPeek? = runCatching {
        bundleReader(input).use { archive ->
            var entry = archive.next()
            while (entry != null) {
                if (entry.name == "manifest.json") return@runCatching peekManifest(entry.data)
                entry = archive.next()
            }
            null
        }
    }.getOrNull()

    fun peekManifest(json: Source): CanvasPeek? {
        val p = JsonPull(jsonChars(json))
        var isCanvas = false
        var created: Long? = null
        p.beginObject()
        while (p.hasNext()) {
            when (p.nextName()) {
                "format" -> isCanvas = isCanvasFormat(stringOrNull(p))
                "created" -> created = stringOrNull(p)?.let { runCatching { Instant.parse(it).toEpochMilliseconds() }.getOrNull() }
                // The writer puts every field the peek wants ahead of the items, so the rest can go unread.
                "items" -> break
                else -> p.skipValue()
            }
        }
        return if (isCanvas) CanvasPeek(created) else null
    }

    private class ParsedManifest {
        var format: String? = null
        var completeItems = true
        var writer = 0
        var created: Long? = null
        var dpi = PageSize.DEFAULT_DPI
        var background = CanvasBackground()
        var layers = com.xnotes.core.model.DrawingLayers()
        var view: Waypoint? = null
        val waypoints = ArrayList<Waypoint>()
        val items = ArrayList<CanvasItem>()
        val images = ArrayList<Pending>()
        val glue = GlueRead()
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

    private fun parseManifest(p:JsonPull,requireCompleteItems:Boolean):ParsedManifest {
        val m = ParsedManifest()
        p.beginObject()
        while (p.hasNext()) {
            val key=p.nextName()
            when (key) {
                "format" -> {
                    if (m.format != null) throw XCanvasFormatException("Duplicate canvas format")
                    m.format = stringOrNull(p)
                    if (!isCanvasFormat(m.format)) throw XCanvasFormatException(NOT_XCANVAS)
                }
                "writer" -> m.writer = intOr(p, 0)
                "created" -> m.created = stringOrNull(p)?.let { runCatching { Instant.parse(it).toEpochMilliseconds() }.getOrNull() }
                "dpi" -> m.dpi = intOr(p, PageSize.DEFAULT_DPI)
                "background" -> m.background = parseBackground(p)
                "layers" -> m.layers = LayerJson.read(p)
                "view" -> m.view = parseWaypoint(p, named = false)
                "waypoints" -> parseWaypoints(p, m.waypoints)
                "items" -> m.completeItems = parseItems(p,m.items,m.images,m.glue,requireCompleteItems) && m.completeItems
                else -> p.skipValue()
            }
        }
        p.endObject()
        return m
    }

    private fun parseBackground(p: JsonPull): CanvasBackground {
        if (p.peek() != JsonPull.Token.BEGIN_OBJECT) {
            p.skipValue()
            return CanvasBackground()
        }
        val def = CanvasBackground()
        var pattern = def.pattern
        var patternColor = def.patternColor
        var spacing = def.spacing
        var paperColor: Rgba? = null
        p.beginObject()
        while (p.hasNext()) {
            when (p.nextName()) {
                "pattern" -> pattern = PagePattern.fromId(stringOrNull(p)) ?: def.pattern
                "pattern_color" -> patternColor = rgbaOrNull(p) ?: def.patternColor
                "spacing" -> spacing = doubleOr(p, def.spacing)
                "paper_color" -> paperColor = rgbaOrNull(p)
                else -> p.skipValue()
            }
        }
        p.endObject()
        return CanvasBackground(pattern, patternColor, spacing, paperColor)
    }

    private fun parseWaypoints(p: JsonPull, out: MutableList<Waypoint>) {
        if (p.peek() != JsonPull.Token.BEGIN_ARRAY) return p.skipValue()
        p.beginArray()
        while (p.hasNext()) parseWaypoint(p, named = true)?.let { out.add(it) }
        p.endArray()
    }

    private fun parseWaypoint(p: JsonPull, named: Boolean): Waypoint? {
        if (p.peek() != JsonPull.Token.BEGIN_OBJECT) {
            p.skipValue()
            return null
        }
        var name = ""
        var cx = 0.0
        var cy = 0.0
        var zoom = 1.0
        p.beginObject()
        while (p.hasNext()) {
            when (p.nextName()) {
                "name" -> name = stringOr(p, "")
                "cx" -> cx = doubleOr(p, 0.0)
                "cy" -> cy = doubleOr(p, 0.0)
                "zoom" -> zoom = doubleOr(p, 1.0)
                else -> p.skipValue()
            }
        }
        p.endObject()
        if (!cx.isFinite() || !cy.isFinite() || !zoom.isFinite() || zoom <= 0.0) return null
        return Waypoint(if (named) Waypoint.sanitizeName(name) else "", cx, cy, zoom)
    }

    private sealed interface ParsedItem {
        class Actual(val item:CanvasItem):ParsedItem
        class Deferred(val pending:Pending):ParsedItem
    }
    private fun parseItems(p:JsonPull,items:MutableList<CanvasItem>,pending:MutableList<Pending>,glue:GlueRead,
        requireCompleteItems:Boolean):Boolean {
        if(p.peek()!=JsonPull.Token.BEGIN_ARRAY) {
            if(requireCompleteItems) throw XCanvasFormatException("A canvas item list could not be decoded")
            p.skipValue();return false
        }
        var complete=true
        p.beginArray()
        while(p.hasNext()) {
            when(val read=parseItem(p,items.size+pending.size,glue,requireCompleteItems)) {
                is ParsedItem.Actual->items.add(read.item)
                is ParsedItem.Deferred->pending.add(read.pending)
                null->complete=false
            }
        }
        p.endArray()
        return complete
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
        var rgba: Rgba? = null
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
        var taperMinFactor: Double? = null
        var neon: Boolean? = null
        var neonStrength: Double? = null
        var dashLength: Double? = null
        var dashGap: Double? = null
        var highlighterAlpha: Double? = null
        var highlighterInverse: Boolean? = null
        var opacity: Double? = null
    }

    private fun parseItem(p:JsonPull,index:Int,glue:GlueRead,requireCompleteItems:Boolean):ParsedItem? {
        if(p.peek()!=JsonPull.Token.BEGIN_OBJECT) {
            if(requireCompleteItems) throw XCanvasFormatException("A canvas item is not an object")
            p.skipValue();return null
        }
        val s = ItemScratch()
        p.beginObject()
        while (p.hasNext()) {
            when (val key = p.nextName()) {
                "id" -> s.id = intOrNull(p)
                "connector" -> s.connector = parseConnector(p)
                "asset" -> s.asset = stringOr(p, "")
                "rect" -> s.rect = rectOrNull(p)
                "src_w" -> s.srcW = intOr(p, 0)
                "src_h" -> s.srcH = intOr(p, 0)
                "orientation" -> s.orientation = intOr(p, 0)
                "angle" -> s.angle = doubleOr(p, 0.0)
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
                "layer" -> s.layerId = stringOr(p, com.xnotes.core.model.DrawingLayers.DEFAULT)
                "rid" -> s.rid = intOr(p, 0)
                "name" -> s.name = stringOr(p, "")
                "duration_ms" -> s.durationMs = intOr(p, 0)
                "peaks" -> s.peaks = stringOrNull(p)?.let { runCatching { Base64.decode(it) }.getOrNull() }
                "mode" -> s.mode = stringOrNull(p)
                "pattern" -> s.pattern = stringOrNull(p)
                "width" -> s.tapeWidth = doubleOrNull(p)
                "rgba" -> s.rgba = rgbaOrNull(p)
                "part" -> s.part = rectOrNull(p)?.let { partWithin(it) }
                else -> readStrokeField(p, key, s)
            }
        }
        p.endObject()
        val sync = s.rec?.let { SyncMark(it, s.recMs) }
        val read=when(s.kind) {
            Stroke.KIND->ParsedItem.Actual(buildStroke(s))
            ImageItem.KIND->s.asset?.takeIf {it.isNotEmpty()}?.let {asset->
                ParsedItem.Deferred(PendingImage(index,asset,s.rect,s.srcW,s.srcH,s.orientation,s.angle,
                    Flip.fromId(s.flip),s.locked,s.id,sync,s.group,s.layerId,s.part))
            }
            AudioItem.KIND->s.asset?.takeIf {it.isNotEmpty()}?.let {asset->
                ParsedItem.Deferred(PendingAudio(index,asset,s.rect,s.rid,s.name,s.durationMs,
                    s.peaks ?: ByteArray(0),s.locked,s.group,s.layerId))
            }
            ShapeItem.KIND,ShapeItem.GLYPHS_KIND,ShapeItem.FILL_KIND->{
                val c=s.connector
                ParsedItem.Actual(if(c!=null && s.kind==ShapeItem.KIND) buildConnector(s,c,glue) else buildShape(s))
            }
            TapeItem.KIND->buildTape(s)?.let {ParsedItem.Actual(it)}
            else->null // The default reader retains its forgiving behavior.
        }
        if(read==null) {
            if(requireCompleteItems) throw XCanvasFormatException("A canvas item could not be decoded")
            return null
        }
        if(read is ParsedItem.Actual) {
            val item=read.item
            item.layerId=s.layerId;glue.named(item,s.id)
            applyItemMetadata(item, s, sync)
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
            known ?: Routing.STRAIGHT, ConnectorEnd(from), ConnectorEnd(to), s.strokeRgba ?: DEFAULT_SHAPE_STROKE, s.strokeWidth,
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
        val strokeRgba = s.strokeRgba ?: DEFAULT_SHAPE_STROKE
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

    private fun materializeImage(spec: PendingImage, imageFiles: Map<String, File>): ImageItem? {
        val file = imageFiles[spec.asset] ?: return null
        var w = spec.srcW
        var h = spec.srcH
        if (w <= 0 || h <= 0) {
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
        val rect = spec.rect?.takeIf { it.w > 0.0 && it.h > 0.0 } ?: AudioItem.boxAt(Pt.ZERO, dpi)
        val ext = audioExt(spec.asset.substringAfterLast('.', ""))
        return AudioItem(AudioData(file, ext, spec.durationMs, spec.peaks), rect, spec.name, spec.rid, textMeasurer)
            .also {
                it.locked = spec.locked
                it.group = spec.group
                it.layerId = spec.layerId
            }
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
        const val FORMAT = "xcanvas"

        const val FORMAT_WITH_MAP = "xcanvas-map"

        fun isCanvasFormat(format: String?): Boolean = format == FORMAT || format == FORMAT_WITH_MAP
        const val VERSION = 1

        const val EXTENSION = InfiniteDocument.EXTENSION

        const val WRITER = 47

        private val DEFAULT_SHAPE_STROKE = Rgba(0, 230, 118, 255)

        private const val STAND_IN_FLATTEN = 0.25

        private const val NOT_XCANVAS = "Not an xnotes canvas"

        private const val AUDIO_ASSET = "assets/audio-"

        fun readMapEntry(input: Source): MapModel {
            val reader = jsonChars(input, strict = true)
            return try {
                MapJson.read(JsonPull(reader, strict = true, tokenLimit = Int.MAX_VALUE), ::readMapStroke)
            } catch (_: okio.EOFException) {
                throw XCanvasFormatException("Truncated map entry")
            } catch (_: okio.IOException) {
                throw XCanvasFormatException("Damaged map entry")
            }
        }

        private fun applyItemMetadata(item: CanvasItem, s: ItemScratch, sync: SyncMark? = s.rec?.let { SyncMark(it, s.recMs) }) {
            if (s.locked) item.locked = true
            s.group?.let { item.group = it }
            if (sync != null) item.sync = sync
        }

        private fun readMapStroke(p: JsonPull): Stroke {
            val s = ItemScratch()
            MapJson.run { p.fields { key -> readStrokeField(p, key, s) } }
            if (s.kind != Stroke.KIND || Tool.fromId(s.tool) == null || s.config == null || s.samples == null)
                throw XCanvasFormatException("Incomplete or unknown node stroke")
            return buildStroke(s).also { applyItemMetadata(it, s) }
        }

        private fun readStrokeField(p: JsonPull, key: String, s: ItemScratch) {
            when (key) {
                "kind" -> s.kind = stringOr(p, "")
                "tool" -> s.tool = stringOr(p, "")
                "config" -> s.config = parseConfig(p)
                "samples" -> s.samples = parseSamples(p)
                "speed_scale" -> s.speedScale = doubleOr(p, 1.0)
                "smooth_scale" -> s.smoothScale = doubleOr(p, 1.0)
                "straight" -> s.straight = boolOr(p, false)
                "locked" -> s.locked = boolOr(p, false)
                "group" -> s.group = intOrNull(p)
                "rec" -> s.rec = intOrNull(p)
                "rec_ms" -> s.recMs = intOr(p, 0)
                "cuts" -> s.cuts = parseCuts(p)
                else -> p.skipValue()
            }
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
                taperEnabled = c?.taperEnabled ?: def.taperEnabled,
                taperMinFactor = c?.taperMinFactor ?: ToolDefaults.LEGACY_TAPER_TIP,
                neon = c?.neon ?: def.neon,
                neonStrength = c?.neonStrength ?: def.neonStrength,
                dashLength = c?.dashLength ?: def.dashLength,
                dashGap = c?.dashGap ?: def.dashGap,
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

        private fun parseConfig(p: JsonPull): ConfigScratch? {
            if (p.peek() != JsonPull.Token.BEGIN_OBJECT) {
                p.skipValue()
                return null
            }
            val c = ConfigScratch()
            val keys = if (p.strict) HashSet<String>() else null
            p.beginObject()
            while (p.hasNext()) {
                val key = p.nextName()
                if (keys?.add(key) == false) throw XCanvasFormatException("Duplicate stroke config field")
                when (key) {
                    "base_width" -> c.baseWidth = doubleOrNull(p)
                    "pressure_enabled" -> c.pressureEnabled = boolOrNull(p)
                    "pressure_min_factor" -> c.pressureMinFactor = doubleOrNull(p)
                    "direction_strength" -> c.directionStrength = doubleOrNull(p)
                    "rgba" -> c.rgba = rgbaOrNull(p)
                    "speed_strength" -> c.speedStrength = doubleOrNull(p)
                    "speed_smoothing" -> c.speedSmoothing = doubleOrNull(p)
                    "speed_top" -> c.speedTop = doubleOrNull(p)
                    "taper_enabled" -> c.taperEnabled = boolOrNull(p)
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
            if (p.strict && (c.baseWidth == null || c.pressureEnabled == null || c.pressureMinFactor == null ||
                    c.directionStrength == null || c.rgba == null)) throw XCanvasFormatException("Incomplete node stroke config")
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
                    if (p.strict) throw XCanvasFormatException("Malformed node ink sample")
                    p.skipValue()
                    continue
                }
                // NaN back from [JsonPull.nextSample] means the slot held nothing readable, which is
                // not the same as a zero: pressure then defaults to full, and the 4th and 5th elements
                // (relative ms and kept width, only speed-pen strokes carry them) to none.
                val count = p.nextSample(tuple)
                if (p.strict && (count < 3 || (0 until count).any { !tuple[it].isFinite() }))
                    throw XCanvasFormatException("Invalid node ink sample")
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

        private fun doubleOr(p: JsonPull, def: Double): Double = doubleOrNull(p) ?: def

        private fun doubleOrNull(p: JsonPull): Double? = if (p.strict) MapJson.number(p) else when (p.peek()) {
            JsonPull.Token.NUMBER -> p.nextDouble()
            JsonPull.Token.STRING -> p.nextString().toDoubleOrNull()
            else -> {
                p.skipValue()
                null
            }
        }

        private fun intOr(p: JsonPull, def: Int): Int = intOrNull(p) ?: def

        private fun intOrNull(p: JsonPull): Int? = if (p.strict) p.nextInt() else when (p.peek()) {
            JsonPull.Token.NUMBER -> p.nextInt()
            JsonPull.Token.STRING -> p.nextString().let { it.toIntOrNull() ?: it.toDoubleOrNull()?.toInt() }
            else -> {
                p.skipValue()
                null
            }
        }

        private fun boolOr(p: JsonPull, def: Boolean): Boolean = boolOrNull(p) ?: def

        private fun boolOrNull(p: JsonPull): Boolean? = if (p.strict) p.nextBoolean() else when (p.peek()) {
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

        private fun stringOrNull(p: JsonPull): String? = if (p.strict) p.nextString() else when (p.peek()) {
            JsonPull.Token.STRING -> p.nextString()
            else -> {
                p.skipValue()
                null
            }
        }

        private fun rgbaOrNull(p: JsonPull): Rgba? {
            if (p.strict) return MapJson.color(p)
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

        private fun parseCuts(p: JsonPull): List<CutEdge> {
            if (p.strict && p.peek() != JsonPull.Token.BEGIN_ARRAY) throw XCanvasFormatException("Invalid stroke cuts")
            if (p.peek() != JsonPull.Token.BEGIN_ARRAY) {
                p.skipValue()
                return emptyList()
            }
            val out = ArrayList<CutEdge>()
            p.beginArray()
            while (p.hasNext()) {
                val v = doublesOrNull(p)
                if (p.strict && v?.size != 4) throw XCanvasFormatException("Invalid stroke cut")
                if (v == null) continue
                if (v.size < 4) continue
                val len = kotlin.math.hypot(v[2], v[3])
                if (p.strict && (!len.isFinite() || len <= 1e-9)) throw XCanvasFormatException("Invalid stroke cut normal")
                if (len > 1e-9) out += CutEdge(v[0], v[1], v[2] / len, v[3] / len)
            }
            p.endArray()
            return out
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

        private fun audioExt(ext: String): String = ext.lowercase().takeIf { Regex("[a-z0-9]{1,5}").matches(it) } ?: "m4a"
    }
}

class CanvasPeek(val created: Long?)
