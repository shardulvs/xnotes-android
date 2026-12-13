package com.xnotes.canvas

import com.xnotes.core.util.nearestLong
import com.xnotes.core.util.degrees
import com.xnotes.core.util.radians
import com.xnotes.core.geometry.Affine
import com.xnotes.core.geometry.Obb
import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect
import com.xnotes.core.model.CanvasItem
import com.xnotes.core.model.ImageItem
import com.xnotes.core.model.ShapeItem
import com.xnotes.core.model.TextItem
import com.xnotes.core.shapes.ShapeKind
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

enum class HandleId { TL, TR, BL, BR, L, R, T, B, START, END }

data class ResizeHandle(val id: HandleId, val content: Pt)

object ResizeMath {
    const val SHAPE_AXIS_SNAP_DEG = 4.0
    const val SHAPE_PERFECT_STEP_DEG = 15.0
    const val MIN_SIZE = 24.0

    const val MIN_SCALE = 0.05

    fun handles(item: CanvasItem, pageTopLeft: Pt): List<ResizeHandle> = when (item) {
        is ImageItem -> rectCorners(item.rect, pageTopLeft)
        is TextItem -> {
            val b = item.bounds()
            val l = b.left + pageTopLeft.x
            val r = b.right + pageTopLeft.x
            val t = b.top + pageTopLeft.y
            val bot = b.bottom + pageTopLeft.y
            val cy = b.centerY + pageTopLeft.y
            // Six handles: the corners scale it, the two sides set its width. Its text sets its height.
            listOf(
                ResizeHandle(HandleId.TL, Pt(l, t)),
                ResizeHandle(HandleId.TR, Pt(r, t)),
                ResizeHandle(HandleId.R, Pt(r, cy)),
                ResizeHandle(HandleId.BR, Pt(r, bot)),
                ResizeHandle(HandleId.BL, Pt(l, bot)),
                ResizeHandle(HandleId.L, Pt(l, cy)),
            )
        }
        is ShapeItem ->
            if (item.shape.isEndpointShape) {
                listOf(
                    ResizeHandle(HandleId.START, Pt(item.start.x + pageTopLeft.x, item.start.y + pageTopLeft.y)),
                    ResizeHandle(HandleId.END, Pt(item.end.x + pageTopLeft.x, item.end.y + pageTopLeft.y)),
                )
            } else {
                rectCorners(item.box, pageTopLeft)
            }
        else -> emptyList()
    }

    private fun rectCorners(rect: Rect, ptl: Pt) = listOf(
        ResizeHandle(HandleId.TL, Pt(rect.left + ptl.x, rect.top + ptl.y)),
        ResizeHandle(HandleId.TR, Pt(rect.right + ptl.x, rect.top + ptl.y)),
        ResizeHandle(HandleId.BL, Pt(rect.left + ptl.x, rect.bottom + ptl.y)),
        ResizeHandle(HandleId.BR, Pt(rect.right + ptl.x, rect.bottom + ptl.y)),
    )

    fun hitHandle(handles: List<ResizeHandle>, content: Pt, tolerance: Double): HandleId? =
        handles.firstOrNull { it.content.distanceTo(content) <= tolerance }?.id

    fun boxHandles(box: Rect): List<ResizeHandle> = listOf(
        ResizeHandle(HandleId.TL, box.topLeft),
        ResizeHandle(HandleId.T, Pt(box.centerX, box.top)),
        ResizeHandle(HandleId.TR, Pt(box.right, box.top)),
        ResizeHandle(HandleId.R, Pt(box.right, box.centerY)),
        ResizeHandle(HandleId.BR, Pt(box.right, box.bottom)),
        ResizeHandle(HandleId.B, Pt(box.centerX, box.bottom)),
        ResizeHandle(HandleId.BL, Pt(box.left, box.bottom)),
        ResizeHandle(HandleId.L, Pt(box.left, box.centerY)),
    )

    data class ScaleSpec(val anchor: Pt, val sx: Double, val sy: Double)

    fun obbHandles(obb: Obb): List<ResizeHandle> = listOf(
        ResizeHandle(HandleId.TL, obb.localToWorld(Pt(-obb.halfW, -obb.halfH))),
        ResizeHandle(HandleId.T, obb.localToWorld(Pt(0.0, -obb.halfH))),
        ResizeHandle(HandleId.TR, obb.localToWorld(Pt(obb.halfW, -obb.halfH))),
        ResizeHandle(HandleId.R, obb.localToWorld(Pt(obb.halfW, 0.0))),
        ResizeHandle(HandleId.BR, obb.localToWorld(Pt(obb.halfW, obb.halfH))),
        ResizeHandle(HandleId.B, obb.localToWorld(Pt(0.0, obb.halfH))),
        ResizeHandle(HandleId.BL, obb.localToWorld(Pt(-obb.halfW, obb.halfH))),
        ResizeHandle(HandleId.L, obb.localToWorld(Pt(-obb.halfW, 0.0))),
    )

    fun obbTopMid(obb: Obb): Pt = obb.localToWorld(Pt(0.0, -obb.halfH))

    fun obbRotateGrip(obb: Obb, arm: Double): Pt = obb.localToWorld(Pt(0.0, -obb.halfH - arm))

    data class ObbResize(val transform: Affine, val obb: Obb)

    fun obbResize(obb: Obb, handle: HandleId, pointer: Pt): ObbResize {
        val local = obb.worldToLocal(pointer)
        val localBox = Rect(-obb.halfW, -obb.halfH, obb.halfW * 2.0, obb.halfH * 2.0)
        val sc = scaleForHandle(localBox, handle, local)
        val transform = Affine.scaleAlongAxes(obb.localToWorld(sc.anchor), obb.angle, sc.sx, sc.sy)
        // The local box was centred at the origin; scaling about sc.anchor moves that centre.
        val newCenterLocal = Pt(sc.anchor.x * (1.0 - sc.sx), sc.anchor.y * (1.0 - sc.sy))
        val newObb = Obb(obb.localToWorld(newCenterLocal), obb.halfW * sc.sx, obb.halfH * sc.sy, obb.angle)
        return ObbResize(transform, newObb)
    }

    fun obbResizeFree(obb: Obb, handle: HandleId, pointer: Pt): ObbResize {
        val local = obb.worldToLocal(pointer)
        val box = Rect(-obb.halfW, -obb.halfH, obb.halfW * 2.0, obb.halfH * 2.0)
        val anchor = cornerAnchor(box, handle)
        val grab = grabbedCorner(box, handle)
        val sx = axisScale(local.x, anchor.x, grab.x)
        val sy = axisScale(local.y, anchor.y, grab.y)
        val transform = Affine.scaleAlongAxes(obb.localToWorld(anchor), obb.angle, sx, sy)
        val newCenterLocal = Pt(anchor.x * (1.0 - sx), anchor.y * (1.0 - sy))
        return ObbResize(transform, Obb(obb.localToWorld(newCenterLocal), obb.halfW * sx, obb.halfH * sy, obb.angle))
    }

    fun obbResize(obb: Obb, handle: HandleId, pointer: Pt, margin: Double): ObbResize {
        if (margin <= 0.0) return obbResize(obb, handle, pointer)
        val local = obb.worldToLocal(pointer)
        val dir = handleDirection(handle)
        return obbResize(obb, handle, obb.localToWorld(Pt(local.x - dir.x * margin, local.y - dir.y * margin)))
    }

    fun handleDirection(handle: HandleId): Pt = when (handle) {
        HandleId.TL -> Pt(-1.0, -1.0)
        HandleId.TR -> Pt(1.0, -1.0)
        HandleId.BL -> Pt(-1.0, 1.0)
        HandleId.BR -> Pt(1.0, 1.0)
        HandleId.L -> Pt(-1.0, 0.0)
        HandleId.R -> Pt(1.0, 0.0)
        HandleId.T -> Pt(0.0, -1.0)
        HandleId.B -> Pt(0.0, 1.0)
        else -> Pt.ZERO
    }

    fun scaleForHandle(box: Rect, handle: HandleId, pointer: Pt): ScaleSpec = when (handle) {
        HandleId.L, HandleId.R -> {
            val anchorX = if (handle == HandleId.L) box.right else box.left
            val grabX = if (handle == HandleId.L) box.left else box.right
            ScaleSpec(Pt(anchorX, box.top), axisScale(pointer.x, anchorX, grabX), 1.0)
        }
        HandleId.T, HandleId.B -> {
            val anchorY = if (handle == HandleId.T) box.bottom else box.top
            val grabY = if (handle == HandleId.T) box.top else box.bottom
            ScaleSpec(Pt(box.left, anchorY), 1.0, axisScale(pointer.y, anchorY, grabY))
        }
        else -> {
            // A corner is aspect-locked: project the pointer onto the box diagonal from the opposite
            // (anchored) corner, so the one factor follows the drag and shrinks as well as grows.
            val anchor = cornerAnchor(box, handle)
            val s = diagonalScale(anchor, grabbedCorner(box, handle), pointer)
            ScaleSpec(anchor, s, s)
        }
    }

    private fun grabbedCorner(box: Rect, handle: HandleId): Pt = when (handle) {
        HandleId.TL -> box.topLeft
        HandleId.TR -> Pt(box.right, box.top)
        HandleId.BL -> Pt(box.left, box.bottom)
        else -> Pt(box.right, box.bottom) // BR
    }

    private fun axisScale(pointer: Double, anchor: Double, grab: Double): Double {
        val denom = grab - anchor
        if (abs(denom) < 1e-9) return 1.0
        return max((pointer - anchor) / denom, MIN_SCALE)
    }

    private fun diagonalScale(anchor: Pt, grab: Pt, pointer: Pt): Double {
        val dx = grab.x - anchor.x
        val dy = grab.y - anchor.y
        val denom = dx * dx + dy * dy
        if (denom < 1e-9) return 1.0
        return max(((pointer.x - anchor.x) * dx + (pointer.y - anchor.y) * dy) / denom, MIN_SCALE)
    }

    private fun cornerAnchor(box: Rect, handle: HandleId): Pt = when (handle) {
        HandleId.TL -> Pt(box.right, box.bottom)
        HandleId.TR -> Pt(box.left, box.bottom)
        HandleId.BL -> Pt(box.right, box.top)
        else -> Pt(box.left, box.top) // BR
    }

    fun resizeImage(old: Rect, handle: HandleId, pointer: Pt): Rect {
        val anchor = cornerAnchor(old, handle)
        val rawW = abs(pointer.x - anchor.x)
        val rawH = abs(pointer.y - anchor.y)
        var scale = max(rawW / old.w, rawH / old.h)
        scale = max(scale, max(MIN_SIZE / old.w, MIN_SIZE / old.h))
        val newW = old.w * scale
        val newH = old.h * scale
        val left = if (handle == HandleId.TL || handle == HandleId.BL) anchor.x - newW else anchor.x
        val top = if (handle == HandleId.TL || handle == HandleId.TR) anchor.y - newH else anchor.y
        return Rect(left, top, newW, newH)
    }

    fun resizeClosedShape(start: Pt, end: Pt, handle: HandleId, pointer: Pt): Pair<Pt, Pt> {
        val anchor = cornerAnchor(Rect.fromPoints(start, end), handle)
        var px = pointer.x
        var py = pointer.y
        if (abs(px - anchor.x) < MIN_SIZE) px = anchor.x + if (px >= anchor.x) MIN_SIZE else -MIN_SIZE
        if (abs(py - anchor.y) < MIN_SIZE) py = anchor.y + if (py >= anchor.y) MIN_SIZE else -MIN_SIZE
        return anchor to Pt(px, py)
    }

    fun resizeOpenShape(start: Pt, end: Pt, handle: HandleId, pointer: Pt): Pair<Pt, Pt> =
        if (handle == HandleId.START) pointer to end else start to pointer

    fun resizeSquareShape(start: Pt, end: Pt, handle: HandleId, pointer: Pt): Pair<Pt, Pt> {
        val anchor = cornerAnchor(Rect.fromPoints(start, end), handle)
        val side = max(max(abs(pointer.x - anchor.x), abs(pointer.y - anchor.y)), MIN_SIZE)
        val sx = if (pointer.x >= anchor.x) 1.0 else -1.0
        val sy = if (pointer.y >= anchor.y) 1.0 else -1.0
        return anchor to Pt(anchor.x + sx * side, anchor.y + sy * side)
    }

    fun drawnEnd(shape: ShapeItem, pen: Pt, perfect: Boolean): Pt {
        val kind = shape.shape
        return when {
            kind.isEndpointShape && perfect -> stepAngle(shape.start, pen, SHAPE_PERFECT_STEP_DEG)
            kind.isEndpointShape -> snapAxis(shape.start, pen)
            perfect -> aspectCorner(shape.start, pen, kind.perfectAspect(shape.n))
            kind.keepsAspect -> aspectCorner(shape.start, pen, 1.0)
            else -> pen
        }
    }

    fun drawnFrame(shape: ShapeItem, anchor: Pt, pen: Pt, perfect: Boolean, fromCentre: Boolean): Pair<Pt, Pt> {
        val kind = shape.shape
        if (!fromCentre || kind.isEndpointShape) return anchor to drawnEnd(shape, pen, perfect)
        val aspect = when {
            perfect -> kind.perfectAspect(shape.n)
            kind.keepsAspect -> 1.0
            else -> null
        }
        val dx = pen.x - anchor.x
        val dy = pen.y - anchor.y
        val corner = when {
            aspect == null -> pen
            kind == ShapeKind.ELLIPSE -> {
                val ry = hypot(dx / aspect, dy)
                Pt(anchor.x + (if (dx < 0) -1 else 1) * ry * aspect, anchor.y + (if (dy < 0) -1 else 1) * ry)
            }
            else -> aspectCorner(anchor, pen, aspect)
        }
        return Pt(2 * anchor.x - corner.x, 2 * anchor.y - corner.y) to corner
    }

    fun snapAxis(anchor: Pt, p: Pt): Pt {
        val dx = p.x - anchor.x
        val dy = p.y - anchor.y
        if (dx == 0.0 && dy == 0.0) return p
        val snap = radians(SHAPE_AXIS_SNAP_DEG)
        val fromHoriz = atan2(abs(dy), abs(dx)) // 0 = horizontal, PI/2 = vertical
        return when {
            fromHoriz <= snap -> Pt(p.x, anchor.y)
            fromHoriz >= kotlin.math.PI / 2.0 - snap -> Pt(anchor.x, p.y)
            else -> p
        }
    }

    fun stepAngle(anchor: Pt, p: Pt, stepDeg: Double): Pt {
        val dx = p.x - anchor.x
        val dy = p.y - anchor.y
        if (dx == 0.0 && dy == 0.0) return p
        val a = radians(nearestLong(degrees(atan2(dy, dx)) / stepDeg) * stepDeg)
        // Rounded, so a quarter turn comes out exact and a flat line stays exactly flat.
        val ux = cos(a).let { if (abs(it) < 1e-12) 0.0 else it }
        val uy = sin(a).let { if (abs(it) < 1e-12) 0.0 else it }
        val along = dx * ux + dy * uy
        return Pt(anchor.x + ux * along, anchor.y + uy * along)
    }

    fun aspectCorner(anchor: Pt, p: Pt, aspect: Double): Pt {
        val h = max(abs(p.x - anchor.x) / aspect, abs(p.y - anchor.y))
        val sx = if (p.x >= anchor.x) 1.0 else -1.0
        val sy = if (p.y >= anchor.y) 1.0 else -1.0
        return Pt(anchor.x + sx * h * aspect, anchor.y + sy * h)
    }
}
