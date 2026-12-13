package com.xnotes.core.fill

import com.xnotes.core.geometry.Pt
import com.xnotes.core.history.RefillShapes
import com.xnotes.core.infinite.MeshClip
import com.xnotes.core.infinite.ShapeTessellator
import com.xnotes.core.infinite.StrokeTessellator
import com.xnotes.core.model.AudioItem
import com.xnotes.core.model.CanvasItem
import com.xnotes.core.model.ConnectorItem
import com.xnotes.core.model.ImageItem
import com.xnotes.core.model.Rgba
import com.xnotes.core.model.ShapeItem
import com.xnotes.core.model.Stroke
import com.xnotes.core.model.TapeItem
import com.xnotes.core.model.TextItem
import com.xnotes.core.shapes.ShapeKind
import com.xnotes.core.tools.Tool

sealed interface DropAction {
    class Recolour(val item: CanvasItem) : DropAction

    class FillShape(val shape: ShapeItem) : DropAction

    class Refill(val fill: ShapeItem) : DropAction

    class AddFill(val fill: ShapeItem, val above: CanvasItem?, val replaced: List<ShapeItem>) : DropAction

    data object NotClosed : DropAction

    data object None : DropAction
}

object ColorDrop {

    private const val TOLERANCE_CELLS = 0.25

    fun closes(item: CanvasItem): Boolean = when (item) {
        is Stroke -> item.tool != Tool.HIGHLIGHTER && !item.isEmpty
        is ShapeItem -> !item.isFill && item.shape != ShapeKind.GLYPHS && item.strokeWidth > 0.0
        is ConnectorItem -> true
        else -> false
    }

    fun map(items: List<CanvasItem>, grid: FillGrid, cancelled: () -> Boolean = { false }): FillMap? {
        val m = FillMap(grid)
        val tol = TOLERANCE_CELLS / grid.scale
        for (item in items) {
            if (cancelled()) return null
            if (!item.paintBounds().intersects(grid.window)) continue
            if (item is ShapeItem && item.isFill) {
                m.addPaint(item.fillRings(tol))
                continue
            }
            if (!closes(item)) continue
            when (item) {
                is Stroke -> {
                    val g = item.geometry()
                    var half = 0.0
                    for (k in 0 until g.pointCount) half = maxOf(half, g.hw(k))
                    m.addLine(MeshClip.clip(StrokeTessellator.tessellate(g, tol), item.cuts), half)
                }
                is ShapeItem -> m.addLine(ShapeTessellator.solidOutlineMesh(item, tol), item.strokeWidth / 2.0)
                is ConnectorItem -> for (part in ShapeTessellator.tessellate(item, tol)) m.addLine(part.mesh, item.strokeWidth / 2.0)
                else -> Unit
            }
        }
        m.seal()
        return m
    }

    fun decide(items: List<CanvasItem>, map: FillMap, at: Pt, color: Rgba, reach: Double, smallHole: Int): DropAction {
        lineAt(items, at, reach)?.let { return DropAction.Recolour(it) }
        return when (val probe = map.probe(at)) {
            Probe.Open -> fillAt(items, at)?.let { DropAction.Refill(it) } ?: DropAction.NotClosed
            Probe.Blocked -> DropAction.None
            is Probe.Enclosed -> enclosed(items, map, probe, at, color, smallHole)
        }
    }

    fun refill(shape: ShapeItem, color: Rgba): RefillShapes.Entry {
        val before = shape.fillRgba
        return RefillShapes.Entry(shape, before, before?.let { color.copy(a = it.a) } ?: color.withAlpha(255))
    }

    fun lineAt(items: List<CanvasItem>, at: Pt, reach: Double): CanvasItem? {
        // A highlighter takes the colour only where no ink shows, so a drop on highlighted words recolours the words.
        var marker: CanvasItem? = null
        for (i in items.indices.reversed()) {
            val item = items[i]
            if (!item.bounds().outset(reach).contains(at)) continue
            if (isLine(item) && onLine(item, at, reach)) return item.takeUnless { it.locked }
            if (marker == null && isMarker(item) && onLine(item, at, reach)) marker = item
            if (hides(item, at)) break
        }
        return marker?.takeUnless { it.locked }
    }

    private fun enclosed(items: List<CanvasItem>, map: FillMap, probe: Probe.Enclosed, at: Pt, color: Rgba, smallHole: Int): DropAction {
        var area = map.finish(probe, smallHole = smallHole)
        if (area.isEmpty) return DropAction.None
        val tol = TOLERANCE_CELLS / map.grid.scale
        // A shape whose inside is just this area takes the colour itself, so it moves with the shape.
        for (i in items.indices.reversed()) {
            val s = items[i] as? ShapeItem ?: continue
            if (s.locked || !fillable(s) || !s.encloses(at)) continue
            if (area.compare(s.fillRings(tol)).same) return DropAction.FillShape(s)
        }
        // Lying in a filled shape, it goes just above it, where that fill cannot hide it, and keeps off its outline.
        var above: ShapeItem? = null
        for (i in items.indices.reversed()) {
            val s = items[i] as? ShapeItem ?: continue
            if (!fillable(s) || s.fillRgba == null || !s.bounds().intersects(area.bounds)) continue
            if (area.compare(s.fillRings(tol)).within) {
                above = s
                break
            }
        }
        if (above != null) area = map.finish(probe, keepOut = listOf(ShapeTessellator.outlineMesh(above, tol)), smallHole = smallHole)
        if (area.isEmpty) return DropAction.None
        val replaced = ArrayList<ShapeItem>()
        for (item in items) {
            val f = item as? ShapeItem ?: continue
            if (!f.isFill || f.locked || !f.bounds().intersects(area.bounds)) continue
            val o = area.compare(f.fillRings(tol))
            if (o.same) return DropAction.Refill(f)
            if (o.covers) replaced.add(f)
        }
        return DropAction.AddFill(ShapeItem.fill(area.rings, color.withAlpha(255)), above, replaced)
    }

    private fun fillable(s: ShapeItem) = s.shape.isClosed && !s.isFill && s.shape != ShapeKind.GLYPHS

    private fun fillAt(items: List<CanvasItem>, at: Pt): ShapeItem? {
        for (i in items.indices.reversed()) {
            val f = items[i] as? ShapeItem ?: continue
            if (f.isFill && !f.locked && f.contains(at)) return f
        }
        return null
    }

    private fun isMarker(item: CanvasItem) = item is Stroke && item.tool == Tool.HIGHLIGHTER && !item.isEmpty

    private fun isLine(item: CanvasItem) = when (item) {
        is Stroke -> item.tool != Tool.HIGHLIGHTER && !item.isEmpty
        is ShapeItem -> !item.isFill
        is ConnectorItem, is TextItem -> true
        // A peeled tape shows what is under it, so the drop goes through it.
        is TapeItem -> !item.peeled
        else -> false
    }

    private fun onLine(item: CanvasItem, at: Pt, reach: Double) = when (item) {
        is Stroke -> item.contains(at) || item.intersectsCircle(at.x, at.y, reach)
        is ShapeItem -> if (item.shape == ShapeKind.GLYPHS) item.contains(at) else item.onOutline(at, reach)
        is ConnectorItem -> item.touches(at, reach)
        is TextItem, is TapeItem -> item.contains(at)
        else -> false
    }

    private fun hides(item: CanvasItem, at: Pt) = when (item) {
        is ImageItem, is AudioItem -> item.contains(at)
        is ShapeItem -> item.fillRgba != null && item.encloses(at)
        else -> false
    }
}
