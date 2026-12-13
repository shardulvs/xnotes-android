package com.xnotes.core.infinite

import com.xnotes.canvas.HandleId
import com.xnotes.canvas.ResizeHandle
import com.xnotes.canvas.ResizeMath
import com.xnotes.core.geometry.Affine
import com.xnotes.core.geometry.Obb
import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect
import com.xnotes.core.history.Command
import com.xnotes.core.history.CompositeCommand
import com.xnotes.core.history.MoveItems
import com.xnotes.core.history.TransformItems
import com.xnotes.core.model.AudioItem
import com.xnotes.core.model.CanvasItem
import com.xnotes.core.model.ConnectorItem
import com.xnotes.core.model.GeometrySnapshot
import com.xnotes.core.model.GlueFollow
import com.xnotes.core.model.ShapeHandle
import com.xnotes.core.model.ShapeItem
import com.xnotes.core.model.TapeItem
import com.xnotes.core.model.TapeMode
import com.xnotes.core.tape.TapeGeometry

class CanvasSelection(private val doc: InfiniteDocument) {

    var items: List<CanvasItem> = emptyList()
        private set

    var box: Obb? = null
        private set

    val isEmpty: Boolean get() = items.isEmpty()

    private var startSnapshots: List<GeometrySnapshot> = emptyList()
    private var startBox: Obb? = null

    private var startGrabAngle: Double? = null

    var follow: GlueFollow = GlueFollow.NONE
        private set

    val loneConnector: ConnectorItem? get() = items.singleOrNull() as? ConnectorItem

    fun select(next: List<CanvasItem>) {
        items = com.xnotes.core.model.Groups.withMembers(next.filter(doc.layers::editable), doc.editableItems) { it }
        box = boxOf(items)
    }

    fun clear() {
        items = emptyList()
        box = null
        follow = GlueFollow.NONE
        startSnapshots = emptyList()
        startBox = null
        startGrabAngle = null
    }

    fun refreshBox() {
        box = boxOf(items)
    }

    val isFramedShape: Boolean get() = (items.singleOrNull() as? ShapeItem)?.frameObb() != null || loneTapeBox != null

    private val loneTapeBox: TapeItem? get() = (items.singleOrNull() as? TapeItem)?.takeIf { it.mode == TapeMode.RECTANGLE }

    private val loneTapeStrip: TapeItem? get() = (items.singleOrNull() as? TapeItem)?.takeIf { it.mode == TapeMode.STRAIGHT }

    private val loneEndpointShape: ShapeItem? get() = (items.singleOrNull() as? ShapeItem)?.takeIf { it.shape.isEndpointShape }

    private val CORNERS = setOf(HandleId.TL, HandleId.TR, HandleId.BL, HandleId.BR)

    private fun boxOf(of: List<CanvasItem>): Obb? =
        (of.singleOrNull() as? ShapeItem)?.frameObb()
            ?: (of.singleOrNull() as? TapeItem)?.takeIf { it.mode == TapeMode.RECTANGLE }?.shape?.frame()
            ?: boundsOf(of)?.let { Obb.fromAabb(it) }

    fun chromeMargin(screenMargin: Double): Double =
        (items.singleOrNull() as? ShapeItem)?.takeIf { it.frameObb() != null }?.let { it.framePad + screenMargin } ?: 0.0

    fun chromeBox(screenMargin: Double = 0.0): Obb? = if (loneConnector != null) null else box?.grow(chromeMargin(screenMargin))

    fun contains(p: Pt, screenMargin: Double = 0.0): Boolean = chromeBox(screenMargin)?.contains(p) == true

    fun handles(screenMargin: Double = 0.0): List<ResizeHandle> {
        loneTapeStrip?.let { t -> return listOf(ResizeHandle(HandleId.START, t.shape.points[0]), ResizeHandle(HandleId.END, t.shape.points[1])) }
        loneEndpointShape?.let { s -> return listOf(ResizeHandle(HandleId.START, s.start), ResizeHandle(HandleId.END, s.end)) }
        val all = chromeBox(screenMargin)?.let { ResizeMath.obbHandles(it) } ?: return emptyList()
        // A pill scales by its corners and lengthens by its sides; nothing stretches it upright.
        if (items.all { it is AudioItem }) return all.filter { it.id != HandleId.T && it.id != HandleId.B }
        val square = (items.singleOrNull() as? ShapeItem)?.shape?.keepsAspect == true
        return if (square || loneTapeBox != null) all.filter { it.id in CORNERS } else all
    }

    val turns: Boolean get() = items.none { it is AudioItem } && loneTapeStrip == null && loneEndpointShape == null

    fun rotateGrip(arm: Double, screenMargin: Double = 0.0): Pt? =
        if (!turns) null else chromeBox(screenMargin)?.let { ResizeMath.obbRotateGrip(it, arm) }

    fun hitHandle(p: Pt, tolerance: Double, screenMargin: Double = 0.0): HandleId? =
        ResizeMath.hitHandle(handles(screenMargin), p, tolerance)

    fun beginTransform(grabAt: Pt? = null, rigid: Boolean = false, pin: Boolean = true) {
        startSnapshots = items.map { it.snapshotGeometry() }
        // A move, turn or resize moves everything by one map; a point edit reshapes what it edits.
        follow = followOf(items, rigid = rigid, pin = pin)
        startBox = box
        val centre = box?.center
        startGrabAngle = if (grabAt == null || centre == null) null
        else kotlin.math.atan2(grabAt.y - centre.y, grabAt.x - centre.x)
    }

    fun applyLive(transform: Affine) {
        for (i in items.indices) items[i].restoreGeometry(startSnapshots[i])
        for (item in items) item.applyTransform(transform)
        follow.follow(transform)
        doc.itemsChanged(items)
        doc.itemsChanged(follow.items)
    }

    fun applyLiveTo(only: Set<CanvasItem>, transform: Affine) {
        val changed = ArrayList<CanvasItem>(only.size)
        for (i in items.indices) {
            val item = items[i]
            if (item !in only) continue
            item.restoreGeometry(startSnapshots[i])
            item.applyTransform(transform)
            changed.add(item)
        }
        // The rest the renderer is scaling, so connectors glued to them follow where they are drawn.
        follow.follow(transform) { if (it in only) null else transform }
        doc.itemsChanged(changed)
        doc.itemsChanged(follow.items)
    }

    fun followShown(moved: Affine, shown: Affine) {
        if (follow.isEmpty) return
        follow.follow(moved) { shown }
        doc.itemsChanged(follow.items)
    }

    fun followEdit() {
        if (follow.isEmpty) return
        follow.follow(Affine.IDENTITY)
        doc.itemsChanged(follow.items)
    }

    fun unfollow() {
        if (follow.isEmpty) return
        follow.restore()
        doc.itemsChanged(follow.items)
    }

    fun previewMove(dx: Double, dy: Double) {
        startBox?.let { box = it.translate(dx, dy) }
    }

    fun moveLive(dx: Double, dy: Double) {
        for (i in items.indices) items[i].restoreGeometry(startSnapshots[i])
        for (item in items) item.translate(dx, dy)
        follow.follow(Affine.translateBy(dx, dy))
        startBox?.let { box = it.translate(dx, dy) }
        doc.itemsChanged(items)
        doc.itemsChanged(follow.items)
    }

    fun resizeLive(handle: HandleId, pointer: Pt, margin: Double = 0.0) {
        if (handle == HandleId.START || handle == HandleId.END) return dragEnd(handle, pointer)
        val from = startBox ?: return
        val result = boxResize(from, handle, pointer, margin)
        box = result.obb
        applyLive(result.transform)
        // A pill stops at its smallest by itself, so its box is read back from it.
        if (items.all { it is AudioItem }) box = boxOf(items)
    }

    fun previewResize(handle: HandleId, pointer: Pt, margin: Double = 0.0): Affine? {
        val from = startBox ?: return null
        val result = boxResize(from, handle, pointer, margin)
        box = result.obb
        return result.transform
    }

    private fun boxResize(from: Obb, handle: HandleId, pointer: Pt, margin: Double): ResizeMath.ObbResize =
        if (loneTapeBox != null && handle in CORNERS) ResizeMath.obbResizeFree(from, handle, pointer) else ResizeMath.obbResize(from, handle, pointer, margin)

    private fun dragEnd(handle: HandleId, pointer: Pt) {
        val item = items.singleOrNull() ?: return
        item.restoreGeometry(startSnapshots.singleOrNull() ?: return)
        val tape = loneTapeStrip
        val line = loneEndpointShape
        when {
            tape != null -> {
                val (a, b) = tape.shape.points
                val ends = if (handle == HandleId.START) listOf(TapeGeometry.snap(b, pointer), b) else listOf(a, TapeGeometry.snap(a, pointer))
                tape.shape = tape.shape.copy(points = ends)
            }
            line != null -> {
                val (s, e) = ResizeMath.resizeOpenShape(line.start, line.end, handle, pointer)
                line.setGeometry(ShapeHandle(s, e))
            }
            else -> return
        }
        box = boxOf(items)
        doc.itemsChanged(items)
    }

    fun rotateLive(pointer: Pt) {
        val from = startBox ?: return
        val swept = sweptAngle(from, pointer)
        box = from.copy(angle = from.angle + swept)
        applyLive(Affine.rotateAbout(from.center, swept))
    }

    fun previewRotate(pointer: Pt): Double {
        val from = startBox ?: return 0.0
        val swept = sweptAngle(from, pointer)
        box = from.copy(angle = from.angle + swept)
        return swept
    }

    fun itemChanged(item: CanvasItem) {
        doc.itemsChanged(listOf(item))
        refreshBox()
    }

    fun previewBack() {
        startBox?.let { box = it }
    }

    fun cancelTransform() {
        if (startSnapshots.isEmpty()) return
        for (i in items.indices) items[i].restoreGeometry(startSnapshots[i])
        follow.restore()
        box = startBox
        doc.itemsChanged(items)
        doc.itemsChanged(follow.items)
        follow = GlueFollow.NONE
        startSnapshots = emptyList()
        startBox = null
        startGrabAngle = null
    }

    val transformPivot: Pt? get() = startBox?.center

    private fun sweptAngle(from: Obb, pointer: Pt): Double {
        val centre = from.center
        // Without a recorded grab, fall back to the grip's own direction, which is the box's local
        // up: that reduces to pointing up at the pointer.
        val grab = startGrabAngle ?: (from.angle - kotlin.math.PI / 2.0)
        return kotlin.math.atan2(pointer.y - centre.y, pointer.x - centre.x) - grab
    }

    fun buildCommand(movedOnly: Boolean, dx: Double = 0.0, dy: Double = 0.0): Command? {
        if (items.isEmpty() || startSnapshots.isEmpty()) return null
        follow.settle()
        // Connectors are recorded whole, glue and all; a plain move of anything else stays a move.
        val moved = ArrayList<CanvasItem>()
        val shaped = ArrayList<CanvasItem>()
        val before = ArrayList<GeometrySnapshot>()
        for (i in items.indices) {
            val item = items[i]
            if (follow.places(item)) continue
            if (movedOnly && item !is ConnectorItem) {
                moved += item
            } else {
                shaped += item
                before += startSnapshots[i]
            }
        }
        shaped += follow.items
        before += follow.startSnapshots
        val after = shaped.map { it.snapshotGeometry() }
        val cmds = listOfNotNull(
            if (moved.isNotEmpty() && (dx != 0.0 || dy != 0.0)) MoveItems(moved, dx, dy) else null,
            if (shaped.isNotEmpty() && (!movedOnly || before != after)) TransformItems(shaped, before, after) else null,
        )
        if (cmds.isEmpty()) return null
        return OnCanvas(doc, cmds.singleOrNull() ?: CompositeCommand(cmds), moved + shaped)
    }

    fun mirror(upsideDown: Boolean): Command? {
        val b = box ?: return null
        val c = b.center
        beginTransform(rigid = true)
        applyLive(if (upsideDown) Affine.scaleAbout(c, 1.0, -1.0) else Affine.scaleAbout(c, -1.0, 1.0))
        val command = buildCommand(movedOnly = false)
        box = if (isFramedShape) boxOf(items) else b.copy(angle = -b.angle)
        return command
    }

    fun holds(item: CanvasItem): Boolean = doc.holds(item)

    fun followOf(moving: List<CanvasItem>, rigid: Boolean, pin: Boolean): GlueFollow =
        GlueFollow.of(moving, doc.items.filter { it is ConnectorItem }, doc::holds, rigid, pin)

    fun commandFor(items: List<CanvasItem>, before: List<GeometrySnapshot>): Command =
        OnCanvas(doc, TransformItems(items, before, items.map { it.snapshotGeometry() }), items)

    private fun boundsOf(of: List<CanvasItem>): Rect? {
        var acc: Rect? = null
        for (item in of) {
            val b = item.bounds()
            acc = acc?.union(b) ?: b
        }
        return acc
    }
}
