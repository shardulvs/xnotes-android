package com.xnotes.core.model

import kotlin.concurrent.Volatile
import com.xnotes.core.geometry.Affine
import com.xnotes.core.geometry.Flip
import com.xnotes.core.geometry.Obb
import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect
import com.xnotes.core.pal.Mark
import com.xnotes.core.pal.Pen
import com.xnotes.core.pal.Renderer
import com.xnotes.core.shapes.ConnectionPoint
import com.xnotes.core.shapes.ConnectorPaths
import com.xnotes.core.shapes.EditDot
import com.xnotes.core.shapes.FreePath
import com.xnotes.core.shapes.Head
import com.xnotes.core.shapes.PathRole
import com.xnotes.core.shapes.PathSpot
import com.xnotes.core.shapes.ShapeGeometry
import com.xnotes.core.shapes.ShapeKind
import com.xnotes.core.shapes.ShapePainter
import com.xnotes.core.shapes.ShapeParams
import com.xnotes.core.shapes.ShapePath
import com.xnotes.core.shapes.VertexEdit
import com.xnotes.core.vector.PathFlattener
import com.xnotes.core.vector.VectorContour
import com.xnotes.core.vector.VectorSeg
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.round
import kotlin.math.sin
import kotlin.math.sqrt

class ShapeItem(
    var shape: ShapeKind,
    var start: Pt,
    var end: Pt,
    var strokeRgba: Rgba,
    var strokeWidth: Double = 3.0,
    var fillRgba: Rgba? = null,
    var neon: Boolean = false,
    var neonStrength: Double = 0.6,
    var path: List<VectorContour>? = null,
    var dashed: Boolean = false,
    var dashLength: Double = 10.0,
    var dashGap: Double = 8.0,
    var rotation: Double = 0.0,
    var adj: DoubleArray = shape.defaultAdj.copyOf(),
    var n: Int = shape.defaultN,
    var headStart: Head = shape.defaultHeadStart,
    var headEnd: Head = shape.defaultHeadEnd,
) : CanvasItem, Resizable, Labelled {

    override val kind = KIND
    override val resizable = true
    override var layerId: String? = null
    override var locked = false
    override var group: Int? = null
    override var sync: SyncMark? = null

    override val mirrorable: Boolean get() = shape != ShapeKind.GLYPHS

    var flip: Flip = Flip.NONE

    override var label: ShapeLabel? = null

    @Volatile
    override var labelHidden = false

    var labelAt: Double = 0.5

    val box: Rect get() = Rect.fromPoints(start, end)

    val isFree: Boolean get() = shape.isFree

    val isFill: Boolean get() = shape == ShapeKind.FILL

    fun toPage(p: Pt): Pt {
        if (rotation == 0.0) return p
        val c = box.center
        val cs = cos(rotation)
        val sn = sin(rotation)
        val dx = p.x - c.x
        val dy = p.y - c.y
        return Pt(c.x + dx * cs - dy * sn, c.y + dx * sn + dy * cs)
    }

    fun toLocal(p: Pt): Pt {
        if (rotation == 0.0) return p
        val c = box.center
        val cs = cos(rotation)
        val sn = sin(rotation)
        val dx = p.x - c.x
        val dy = p.y - c.y
        return Pt(c.x + dx * cs + dy * sn, c.y - dx * sn + dy * cs)
    }

    fun vertices(): List<Pt>? {
        if (!isFree) return null
        val contours = path ?: return null
        return FreePath.place(contours, box).flatMap { FreePath.vertices(it) }.map(::toPage)
    }

    internal fun pen() =
        Pen(color = strokeRgba, width = strokeWidth, cosmetic = false, dashed = dashed, dashOn = dashLength, dashGap = dashGap)

    fun localGeometry(): ShapeGeometry {
        val g = if (shape.isEndpointShape) {
            ShapeGeometry(listOf(ShapePath.polyline(listOf(start, end))), textRect = Rect.fromPoints(start, end))
        } else {
            kindGeometry()
        }
        if (shape.isClosed || !hasHeads()) return g
        return ShapeGeometry(Head.attach(g.paths, headStart, headEnd, strokeWidth), g.corners, g.connections, g.textRect)
    }

    private fun kindGeometry(): ShapeGeometry = shape.build(box, ShapeParams(adj, n, path, strokeWidth)).flipped(flip, box)

    fun hasHeads(): Boolean = shape.isOpen && (headStart != Head.NONE || headEnd != Head.NONE)

    fun ellipsePolygon(segments: Int = 48): List<Pt> {
        val b = box
        val cx = b.centerX
        val cy = b.centerY
        val rx = b.w / 2.0
        val ry = b.h / 2.0
        return (0 until segments).map {
            val a = 2.0 * PI * it / segments
            Pt(cx + rx * cos(a), cy + ry * sin(a))
        }
    }

    fun paths(): List<ShapePath> {
        val local = localPaths()
        return if (rotation == 0.0) local else local.map { it.mapped(::toPage) }
    }

    private fun localPaths(): List<ShapePath> {
        val paths = localGeometry().paths
        if (shape.isClosed) return paths
        val l = label ?: return paths
        val r = (if (labelHidden) labelFrame() else labelRect()) ?: return paths
        val gap = r.outset(l.lineHeight * LABEL_GAP_LINES)
        return paths.map { p ->
            if (p.role != PathRole.STROKE_ONLY) p
            else ShapePath(p.contours.flatMap { if (it.closed) listOf(it) else ConnectorPaths.clipOut(it, gap) }, p.role, p.fillRule)
        }
    }

    private fun labelLine(): VectorContour? =
        localGeometry().paths.firstOrNull { it.role == PathRole.STROKE_ONLY }?.contours?.firstOrNull { it.segments.isNotEmpty() }

    override fun paint(r: Renderer) {
        paintBody(r)
        paintLabel(r)
    }

    fun paintBody(r: Renderer) {
        val paths = paths()
        if (neon) return Outline.paintNeon(r, paths, fillRgba, pen(), neonStrength, paintBounds())
        ShapePainter.fill(r, paths, fillRgba, strokeRgba)
        ShapePainter.stroke(r, paths, pen())
    }

    fun paintLabel(r: Renderer) {
        if (labelHidden) return
        val l = label ?: return
        val rect = labelRect() ?: return
        val c = toPage(rect.center)
        val placed = Rect(c.x - rect.w / 2.0, c.y - rect.h / 2.0, rect.w, rect.h)
        if (r.writesText) r.beginMark(Mark.TextBox(Rect.bounding(labelCorners())))
        r.drawTextTurned(l.text, placed, l.font, l.style.rgba, ShapeLabel.FLAGS, rotation)
        if (r.writesText) r.endMark()
    }

    override fun labelRect(): Rect? = label?.takeIf { it.text.isNotEmpty() }?.let(::frameOf)

    override fun labelFrame(): Rect? = label?.let(::frameOf)

    private fun frameOf(l: ShapeLabel): Rect {
        // An open shape's label sits on its line, as wide as its longest line, as a connector's does.
        if (shape.isOpen) {
            labelLine()?.let { line ->
                val w = (ceil(l.naturalWidth) + LABEL_SLACK).coerceIn(l.lineHeight * ShapeLabel.MIN_WIDTH_LINES, l.lineHeight * ConnectorItem.MAX_WIDTH_LINES)
                val h = l.height(w)
                val c = ConnectorPaths.pointAt(line, labelAt)
                return Rect(c.x - w / 2.0, c.y - h / 2.0, w, h)
            }
        }
        val t = localGeometry().textRect
        val w = max(t.w, l.lineHeight * ShapeLabel.MIN_WIDTH_LINES)
        val h = l.height(w)
        return Rect(t.centerX - w / 2.0, t.centerY - h / 2.0, w, h)
    }

    fun connectionPoints(): List<ConnectionPoint> {
        if (shape.isEndpointShape) return emptyList()
        val local = localGeometry().connections
        if (rotation == 0.0) return local
        val cs = cos(rotation)
        val sn = sin(rotation)
        return local.map { cp -> ConnectionPoint(toPage(cp.at), cp.normals.map { n -> Pt(n.x * cs - n.y * sn, n.x * sn + n.y * cs) }) }
    }

    override val takesLabel: Boolean get() = shape.takesLabel

    override fun labelToPage(p: Pt): Pt = toPage(p)

    override val labelTurn: Double get() = rotation

    override val labelSlides: Boolean get() = shape.isOpen

    override fun slideLabel(p: Pt) {
        val line = labelLine() ?: return
        labelAt = ConnectorPaths.shareNear(line, toLocal(p))
    }

    override val labelInk: Rgba get() = strokeRgba

    override val labelBackdrop: Rgba? get() = fillRgba

    fun labelAsTextBox(): TextItem? = labelRect()?.let { r -> label?.asTextBox(r, ::toPage) }

    fun labelAsGlyphs(): ShapeItem? = labelRect()?.let { r -> label?.asGlyphs(r, ::toPage, rotation) }

    fun labelCorners(): List<Pt> {
        val r = labelRect() ?: return emptyList()
        return listOf(r.topLeft, Pt(r.right, r.top), Pt(r.right, r.bottom), Pt(r.left, r.bottom)).map(::toPage)
    }

    override fun labelContains(p: Pt): Boolean = labelRect()?.contains(toLocal(p)) == true

    override fun paintBounds(): Rect =
        if (neon) bounds().outset(Outline.glowRadius(strokeWidth, neonStrength) * 2.0 + 4.0)
        else bounds()

    override fun bounds(): Rect {
        val pad = strokeWidth / 2.0 + 1.0
        val own = if (shape.isEndpointShape && !hasHeads()) Rect.fromPoints(start, end).outset(pad) else outlineBounds().outset(pad)
        val corners = labelCorners()
        return if (corners.isEmpty()) own else own.union(Rect.bounding(corners))
    }

    fun frameObb(): Obb? {
        if (shape.isEndpointShape) return null
        val b = box
        return Obb(b.center, b.w / 2.0, b.h / 2.0, rotation)
    }

    val framePad: Double get() = strokeWidth / 2.0 + 1.0

    private fun hasDefaultParams(): Boolean = n == shape.defaultN &&
        shape.defaultAdj.indices.all { abs(shape.adjOf(adj, it) - shape.defaultAdj[it]) < 1e-12 }

    fun knobDots(): List<Pt> =
        if (shape.isEndpointShape) emptyList() else shape.knobs.map { toPage(flip.map(it.position(box, adj, n), box)) }

    fun dotNear(p: Pt, reach: Double): Boolean =
        knobDots().any { it.distanceTo(p) <= reach } ||
            vertexDots().any { it.at.distanceTo(p) <= reach } ||
            edgeDots().any { it.at.distanceTo(p) <= reach }

    fun dragKnob(index: Int, to: Pt) {
        val knob = shape.knobs.getOrNull(index) ?: return
        val reframe = knob.reframe
        // Knobs work in the kind's own drawing, so the pointer is mirrored back into it first.
        val at = flip.map(toLocal(to), box)
        if (reframe == null) {
            adj = knob.drag(at, box, adj, n)
            return
        }
        // The new box shares the old one's centre, so the turn about it carries on unchanged.
        val b = flip.map(reframe(at, box), box)
        val ltr = start.x <= end.x
        val down = start.y <= end.y
        start = Pt(if (ltr) b.left else b.right, if (down) b.top else b.bottom)
        end = Pt(if (ltr) b.right else b.left, if (down) b.bottom else b.top)
    }

    private fun editOutline(): List<VectorContour> {
        val contours = when {
            shape.isEndpointShape -> listOf(FreePath.lines(listOf(start, end), closed = false))
            isFree -> FreePath.place(path.orEmpty(), box)
            else -> kindGeometry().paths
                .filter { it.role == PathRole.OUTLINE || it.role == PathRole.STROKE_ONLY }.flatMap { it.contours }
        }
        return contours.map(VertexEdit::canonical)
    }

    private fun editable(): Boolean =
        shape.pointEditable && (shape.isEndpointShape || isFree || localGeometry().corners.isNotEmpty())

    fun vertexDots(): List<EditDot> {
        if (!editable() || shape.isEndpointShape) return emptyList()
        return editOutline().flatMapIndexed { ci, c ->
            VertexEdit.vertices(c).mapIndexed { vi, v -> EditDot(toPage(v), PathSpot(ci, vi)) }
        }
    }

    fun edgeDots(minLength: Double = 0.0): List<EditDot> {
        if (!editable()) return emptyList()
        // An open shape's label sits on its line; a dot it covers moves to where the line shows.
        val gap = if (shape.isOpen) label?.let { l -> labelRect()?.outset(l.lineHeight * LABEL_GAP_LINES) } else null
        return editOutline().flatMapIndexed { ci, c ->
            c.segments.indices.mapNotNull { si ->
                val from = VertexEdit.vertexAt(c, si)
                val seg = c.segments[si]
                if (from.distanceTo(seg.end) < minLength) return@mapNotNull null
                val mid = VertexEdit.midpoint(c, si)
                val at = if (gap != null && seg is VectorSeg.Line) ConnectorPaths.clearOf(from, seg.end, mid, gap) else mid
                EditDot(toPage(at), PathSpot(ci, si))
            }
        }
    }

    fun toFree(): Boolean {
        if (isFree) return false
        val outline = editOutline()
        shape = if (shape.isClosed) ShapeKind.POLYGON else ShapeKind.POLYLINE
        adj = shape.defaultAdj.copyOf()
        n = shape.defaultN
        edited(outline)
        return true
    }

    fun moveVertex(spot: PathSpot, to: Pt) {
        if (!isFree) return
        edited(VertexEdit.moveVertex(editOutline(), spot, toLocal(to)))
    }

    fun splitEdge(spot: PathSpot): PathSpot? {
        if (!isFree) return null
        val (contours, added) = VertexEdit.split(editOutline(), spot)
        edited(contours)
        return added
    }

    fun deleteVertex(spot: PathSpot): Boolean {
        if (!isFree) return false
        edited(VertexEdit.delete(editOutline(), spot) ?: return false)
        return true
    }

    private fun edited(contours: List<VectorContour>) = refit(FreePath.map(contours, ::toPage), rotation)

    private fun outlineBounds(): Rect {
        if (rotation == 0.0 && shape.staysInBox && !hasHeads()) return box
        if (shape == ShapeKind.ELLIPSE || shape == ShapeKind.CIRCLE) {
            val b = box
            val cs = cos(rotation)
            val sn = sin(rotation)
            val ex = hypot(b.w / 2.0 * cs, b.h / 2.0 * sn)
            val ey = hypot(b.w / 2.0 * sn, b.h / 2.0 * cs)
            return Rect(b.centerX - ex, b.centerY - ey, 2.0 * ex, 2.0 * ey)
        }
        val pts = localGeometry().paths.flatMap { p -> p.contours.flatMap { PathFlattener.flatten(it, BOUNDS_FLATTEN) } }
        return if (pts.isEmpty()) box else Rect.bounding(pts.map(::toPage))
    }

    override fun translate(dx: Double, dy: Double) {
        start = Pt(start.x + dx, start.y + dy)
        end = Pt(end.x + dx, end.y + dy)
    }

    override fun contains(p: Pt): Boolean = hits(toLocal(p), max(strokeWidth / 2.0, HIT_TOLERANCE)) || labelContains(p)

    override fun centroid(): Pt = bounds().center

    fun touches(p: Pt, tolerance: Double): Boolean = hits(toLocal(p), max(strokeWidth / 2.0, tolerance)) || labelContains(p)

    override fun intersectsCircle(cx: Double, cy: Double, radius: Double): Boolean {
        if (bounds().distanceTo(Pt(cx, cy)) > radius) return false // cheap AABB reject
        if (isFill) return fillMeets(cx, cy, radius)
        // A circle turns into itself, so the test runs in the unturned frame.
        return hits(toLocal(Pt(cx, cy)), radius + strokeWidth / 2.0)
    }

    fun onOutline(p: Pt, tolerance: Double): Boolean =
        Outline.hits(localPaths(), toLocal(p), max(strokeWidth / 2.0, tolerance), filled = false)

    fun fillRings(tolerance: Double): List<List<Pt>> = paths()
        .filter { it.role == PathRole.OUTLINE || it.role == PathRole.FILL_ONLY }
        .flatMap { path -> path.contours.map { PathFlattener.flatten(it, tolerance) } }
        .filter { it.size >= 3 }

    fun encloses(p: Pt): Boolean {
        val q = toLocal(p)
        return localGeometry().paths.any { path ->
            (path.role == PathRole.OUTLINE || path.role == PathRole.FILL_ONLY) &&
                Outline.inRings(path.contours.map { PathFlattener.flatten(it, Outline.HIT_FLATTEN) }, q)
        }
    }

    private fun hits(p: Pt, tol: Double): Boolean = Outline.hits(localPaths(), p, tol, fillRgba != null)

    fun erasedBy(cx: Double, cy: Double, radius: Double): List<CanvasItem>? {
        val c = Pt(cx, cy)
        if (bounds().distanceTo(c) > radius) return null
        if (isFill || shape == ShapeKind.GLYPHS) return if (intersectsCircle(cx, cy, radius)) emptyList() else null
        val (hit, ink) = Outline.cut(paths(), pen(), neon, neonStrength, c, radius)
            ?: return if (outlineMeets(cx, cy, radius)) emptyList() else null
        return if (hit) ink else null
    }

    fun outlineMeets(cx: Double, cy: Double, radius: Double): Boolean {
        if (bounds().distanceTo(Pt(cx, cy)) > radius) return false
        return Outline.hits(localPaths(), toLocal(Pt(cx, cy)), radius + strokeWidth / 2.0, filled = false)
    }

    fun fillMeets(cx: Double, cy: Double, radius: Double): Boolean {
        if (fillRgba == null) return false
        val c = Pt(cx, cy)
        if (bounds().distanceTo(c) > radius) return false
        val q = toLocal(c)
        val rings = localGeometry().paths
            .filter { it.role == PathRole.OUTLINE || it.role == PathRole.FILL_ONLY }
            .flatMap { path -> path.contours.map { PathFlattener.flatten(it, Outline.HIT_FLATTEN) } }
        return Outline.inRings(rings, q) || rings.any { Outline.nearPolyline(it, q, radius, closed = true) }
    }

    override fun geometry(): GeoHandle = ShapeHandle(start, end)

    override fun setGeometry(handle: GeoHandle) {
        if (handle is ShapeHandle) {
            start = handle.start
            end = handle.end
        }
    }

    override fun snapshotGeometry(): GeometrySnapshot = ShapeSnapshot(shape, start, end, path, rotation, adj.copyOf(), n, labelAt, flip)

    override fun restoreGeometry(snap: GeometrySnapshot) {
        if (snap !is ShapeSnapshot) return
        shape = snap.shape
        start = snap.start
        end = snap.end
        path = snap.path
        rotation = snap.rotation
        adj = snap.adj.copyOf()
        n = snap.n
        labelAt = snap.labelAt
        flip = snap.flip
    }

    override fun applyTransform(t: Affine) {
        if (shape.isEndpointShape) {
            start = t.apply(start)
            end = t.apply(end)
            return
        }
        val b = box
        val cs = cos(rotation)
        val sn = sin(rotation)
        // Where the frame's unit axes land: the transform's linear part after the shape's own turn.
        val ux = Pt(t.a * cs + t.c * sn, t.b * cs + t.d * sn)
        val uy = Pt(-t.a * sn + t.c * cs, -t.b * sn + t.d * cs)
        val square = abs(ux.x * uy.x + ux.y * uy.y) <= 1e-9 * ux.length() * uy.length()
        val mirrors = t.determinant < 0.0
        when {
            isFree -> refit(FreePath.map(FreePath.place(path.orEmpty(), b)) { t.apply(toPage(it)) }, uprightTurn(ux, mirrors))
            square -> {
                val (turn, across) = if (mirrors) Flip.across(t, rotation) else atan2(uy.y, uy.x) - PI / 2.0 to Flip.NONE
                // A kind symmetric along that axis looks the same either way, so it carries no flip.
                flip = flip.toggled(across.and(shape.flips))
                setFrame(t.apply(b.center), ux.length() * b.w, uy.length() * b.h, turn)
            }
            !square && (shape == ShapeKind.ELLIPSE || shape == ShapeKind.CIRCLE) -> {
                // The ellipse is the unit circle under A = M diag(rx, ry); its axes are A's singular pairs.
                val rx = b.w / 2.0
                val ry = b.h / 2.0
                val p = ux.x * ux.x * rx * rx + uy.x * uy.x * ry * ry
                val q = ux.x * ux.y * rx * rx + uy.x * uy.y * ry * ry
                val r = ux.y * ux.y * rx * rx + uy.y * uy.y * ry * ry
                val mid = (p + r) / 2.0
                val spread = hypot((p - r) / 2.0, q)
                val major = sqrt(mid + spread)
                val minor = sqrt((mid - spread).coerceAtLeast(0.0))
                setFrame(t.apply(b.center), 2.0 * major, 2.0 * minor, 0.5 * atan2(2.0 * q, p - r))
            }
            else -> {
                val outline = localGeometry().paths
                    .filter { it.role == PathRole.OUTLINE || it.role == PathRole.STROKE_ONLY }
                    .flatMap { it.contours }
                shape = if (shape.isClosed) ShapeKind.POLYGON else ShapeKind.POLYLINE
                adj = shape.defaultAdj.copyOf()
                n = shape.defaultN
                refit(FreePath.map(outline) { t.apply(toPage(it)) }, uprightTurn(ux, mirrors))
            }
        }
        if (shape == ShapeKind.CIRCLE && abs(box.w - box.h) > 1e-9 * max(box.w, box.h)) shape = ShapeKind.ELLIPSE
    }

    private fun uprightTurn(ux: Pt, mirrored: Boolean): Double {
        val a = atan2(ux.y, ux.x)
        return if (mirrored && abs(normalizeTurn(a)) > PI / 2.0 + TURN_SNAP) a - PI else a
    }

    private fun setFrame(centre: Pt, w: Double, h: Double, turn: Double) {
        var ww = w
        var hh = h
        var a = normalizeTurn(turn)
        val quarters = round(a / (PI / 2.0))
        // A rectangle or ellipse turned a whole number of quarters is just an upright one, unless its label turns too.
        val symmetric = label == null && (shape == ShapeKind.RECTANGLE || shape == ShapeKind.ELLIPSE || shape == ShapeKind.CIRCLE)
        if (symmetric && abs(a - quarters * PI / 2.0) < TURN_SNAP) {
            if (quarters.toInt() % 2 != 0) {
                ww = h
                hh = w
            }
            a = 0.0
        }
        if (abs(a) < TURN_SNAP) a = 0.0
        start = Pt(centre.x - ww / 2.0, centre.y - hh / 2.0)
        end = Pt(centre.x + ww / 2.0, centre.y + hh / 2.0)
        rotation = a
    }

    private fun refit(contours: List<VectorContour>, turn: Double) {
        if (contours.isEmpty()) return
        flip = Flip.NONE
        var a = normalizeTurn(turn)
        val quarters = round(a / (PI / 2.0))
        // The bounds read the same either way, but a label turns with its frame.
        if (abs(a - quarters * PI / 2.0) < TURN_SNAP && (label == null || quarters == 0.0)) a = 0.0
        val cs = cos(a)
        val sn = sin(a)
        val unturned = FreePath.map(contours) { Pt(it.x * cs + it.y * sn, -it.x * sn + it.y * cs) }
        val lb = FreePath.bounds(unturned) ?: return
        val c = Pt(lb.centerX * cs - lb.centerY * sn, lb.centerX * sn + lb.centerY * cs)
        start = Pt(c.x - lb.w / 2.0, c.y - lb.h / 2.0)
        end = Pt(c.x + lb.w / 2.0, c.y + lb.h / 2.0)
        rotation = a
        path = FreePath.normalize(unturned, lb)
    }

    fun legacyOutline(): List<Pt>? {
        if (shape.isEndpointShape) return null
        val plain = shape.isLegacy && rotation == 0.0 && flip == Flip.NONE && hasDefaultParams() &&
            (!isFree || path?.let(FreePath::isVertexList) != false)
        if (plain) return null
        if (shape == ShapeKind.ELLIPSE || shape == ShapeKind.CIRCLE) return ellipsePolygon(LEGACY_ELLIPSE_POINTS).map(::toPage)
        val outer = localGeometry().paths
            .firstOrNull { it.role == PathRole.OUTLINE || it.role == PathRole.STROKE_ONLY }
            ?.contours?.firstOrNull() ?: return null
        val pts = if (outer.segments.all { it is VectorSeg.Line }) FreePath.vertices(outer) else PathFlattener.flatten(outer, LEGACY_FLATTEN)
        return pts.map(::toPage)
    }

    fun legacyId(): String = when {
        legacyOutline() == null || isFree -> shape.id
        shape.isClosed -> ShapeKind.POLYGON.id
        else -> ShapeKind.POLYLINE.id
    }

    fun restoreFrame(kind: ShapeKind?, frame: Rect, turn: Double, freePath: List<VectorContour>? = null) {
        val target = kind ?: shape
        val finite = frame.x.isFinite() && frame.y.isFinite() && frame.w.isFinite() && frame.h.isFinite()
        if (target.isEndpointShape || !finite || !turn.isFinite()) return
        val pagePoints = vertices()
        if (target != shape) {
            // The stand-in's own parameters mean nothing to the real kind; the file's come after.
            adj = target.defaultAdj.copyOf()
            n = target.defaultN
            headStart = target.defaultHeadStart
            headEnd = target.defaultHeadEnd
        }
        shape = target
        start = frame.topLeft
        end = Pt(frame.right, frame.bottom)
        rotation = turn
        path = when {
            !isFree -> null
            freePath != null -> freePath
            else -> pagePoints?.let { pts -> FreePath.normalize(listOf(FreePath.lines(pts.map(::toLocal), target.isClosed)), box) }
        }
    }

    fun unbake() {
        if (shape != ShapeKind.POLYGON || rotation != 0.0) return
        if (path?.let(FreePath::isVertexList) != true) return
        val p = vertices() ?: return
        if (p.size == 4) unbakeRect(p) else if (p.size == BAKED_ELLIPSE_POINTS) unbakeEllipse(p)
    }

    private fun unbakeRect(p: List<Pt>) {
        val e1 = p[1] - p[0]
        val e2 = p[2] - p[1]
        val e3 = p[3] - p[2]
        val e4 = p[0] - p[3]
        val size = max(e1.length(), e2.length())
        if (size < 1e-9) return
        val tol = 1e-9 * size
        if ((e1 + e3).length() > tol || (e2 + e4).length() > tol) return
        if (abs(e1.x * e2.x + e1.y * e2.y) > tol * size) return
        shape = ShapeKind.RECTANGLE
        path = null
        setFrame((p[0] + p[2]) * 0.5, e1.length(), e2.length(), atan2(e1.y, e1.x))
    }

    private fun unbakeEllipse(p: List<Pt>) {
        var cx = 0.0
        var cy = 0.0
        for (q in p) {
            cx += q.x
            cy += q.y
        }
        val c = Pt(cx / p.size, cy / p.size)
        // The bake sampled angle 2 pi k / 48, so point 0 and point 12 are the images of the two axes.
        val a1 = p[0] - c
        val a2 = p[BAKED_ELLIPSE_POINTS / 4] - c
        val size = max(a1.length(), a2.length())
        if (size < 1e-9) return
        for (k in p.indices) {
            val a = 2.0 * PI * k / BAKED_ELLIPSE_POINTS
            val want = c + a1 * cos(a) + a2 * sin(a)
            if (want.distanceTo(p[k]) > 1e-7 * size) return
        }
        val pp = a1.x * a1.x + a2.x * a2.x
        val q = a1.x * a1.y + a2.x * a2.y
        val r = a1.y * a1.y + a2.y * a2.y
        val mid = (pp + r) / 2.0
        val spread = hypot((pp - r) / 2.0, q)
        val major = sqrt(mid + spread)
        val minor = sqrt((mid - spread).coerceAtLeast(0.0))
        shape = if (major - minor <= 1e-9 * major) ShapeKind.CIRCLE else ShapeKind.ELLIPSE
        path = null
        setFrame(c, 2.0 * major, 2.0 * minor, 0.5 * atan2(2.0 * q, pp - r))
    }

    companion object {
        const val KIND = "shape"
        const val HIT_TOLERANCE = 6.0

        private const val TURN_SNAP = 1e-9

        private const val LEGACY_ELLIPSE_POINTS = 64

        private const val BAKED_ELLIPSE_POINTS = 48

        private const val BOUNDS_FLATTEN = 0.05

        private const val LABEL_GAP_LINES = 0.2

        private const val LABEL_SLACK = 2.0

        const val GLYPHS_KIND = "glyphs"

        const val FILL_KIND = "fill"

        private const val LEGACY_FLATTEN = 0.25

        private fun normalizeTurn(a: Double): Double {
            var r = a % (2.0 * PI)
            if (r <= -PI) r += 2.0 * PI
            if (r > PI) r -= 2.0 * PI
            return r
        }

        fun poly(
            shape: ShapeKind,
            vertices: List<Pt>,
            strokeRgba: Rgba,
            strokeWidth: Double = 3.0,
            fillRgba: Rgba? = null,
            neon: Boolean = false,
            neonStrength: Double = 0.6,
            dashed: Boolean = false,
            dashLength: Double = 10.0,
            dashGap: Double = 8.0,
        ): ShapeItem {
            val box = Rect.bounding(vertices)
            val outline = FreePath.normalize(listOf(FreePath.lines(vertices, shape.isClosed)), box)
            return ShapeItem(
                shape, box.topLeft, Pt(box.right, box.bottom), strokeRgba, strokeWidth,
                fillRgba, neon, neonStrength, outline, dashed, dashLength, dashGap,
            )
        }

        fun fill(rings: List<List<Pt>>, color: Rgba): ShapeItem {
            val contours = rings.filter { it.size >= 3 }.map { FreePath.lines(it, closed = true) }
            val box = FreePath.bounds(contours) ?: Rect(0.0, 0.0, 0.0, 0.0)
            return ShapeItem(
                ShapeKind.FILL, box.topLeft, Pt(box.right, box.bottom), color, 0.0, color,
                path = FreePath.normalize(contours, box),
            )
        }

        fun free(shape: ShapeKind, contours: List<VectorContour>, strokeRgba: Rgba, strokeWidth: Double = 3.0): ShapeItem {
            val box = FreePath.bounds(contours) ?: Rect(0.0, 0.0, 0.0, 0.0)
            return ShapeItem(
                shape, box.topLeft, Pt(box.right, box.bottom), strokeRgba, strokeWidth,
                path = FreePath.normalize(contours, box),
            )
        }
    }
}

private class ShapeSnapshot(
    val shape: ShapeKind,
    val start: Pt,
    val end: Pt,
    val path: List<VectorContour>?,
    val rotation: Double,
    val adj: DoubleArray,
    val n: Int,
    val labelAt: Double,
    val flip: Flip,
) : GeometrySnapshot {
    // Value equality, so a drag that changed nothing records nothing.
    override fun equals(other: Any?): Boolean = other is ShapeSnapshot && shape == other.shape &&
        start == other.start && end == other.end && path === other.path && rotation == other.rotation &&
        adj.contentEquals(other.adj) && n == other.n && labelAt == other.labelAt && flip == other.flip

    override fun hashCode(): Int = start.hashCode() * 31 + end.hashCode()
}
