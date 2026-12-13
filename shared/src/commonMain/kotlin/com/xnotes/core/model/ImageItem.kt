package com.xnotes.core.model

import com.xnotes.core.geometry.Affine
import com.xnotes.core.geometry.Flip
import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect
import com.xnotes.core.pal.Renderer
import kotlin.math.cos
import kotlin.math.sin

class ImageItem(
    var image: ImageData,
    var rect: Rect,
    var orientation: Int = 0,
    var angle: Double = 0.0,
    var flip: Flip = Flip.NONE,
    var part: Rect? = null,
) : CanvasItem, Resizable {

    override val kind = KIND
    override val resizable = true
    override var layerId: String? = null
    override var locked = false
    override var group: Int? = null
    override var sync: SyncMark? = null

    override fun paint(r: Renderer) = r.drawImage(image, rect, orientation, angle, flip, part)

    override fun bounds(): Rect = if (angle == 0.0) rect else Rect.bounding(corners())

    fun corners(): List<Pt> {
        val cs = cos(angle)
        val sn = sin(angle)
        val c = rect.center
        return listOf(
            Pt(rect.left, rect.top), Pt(rect.right, rect.top),
            Pt(rect.right, rect.bottom), Pt(rect.left, rect.bottom),
        ).map {
            val dx = it.x - c.x
            val dy = it.y - c.y
            Pt(c.x + dx * cs - dy * sn, c.y + dx * sn + dy * cs)
        }
    }

    private fun unturn(p: Pt): Pt {
        if (angle == 0.0) return p
        val cs = cos(angle)
        val sn = sin(angle)
        val c = rect.center
        val dx = p.x - c.x
        val dy = p.y - c.y
        return Pt(c.x + dx * cs + dy * sn, c.y - dx * sn + dy * cs)
    }

    override fun translate(dx: Double, dy: Double) {
        rect = rect.translate(dx, dy)
    }

    override fun contains(p: Pt): Boolean = rect.contains(unturn(p))

    override fun centroid(): Pt = rect.center

    override fun intersectsCircle(cx: Double, cy: Double, radius: Double): Boolean =
        rect.distanceTo(unturn(Pt(cx, cy))) <= radius

    override fun geometry(): GeoHandle = RectHandle(rect)

    override fun setGeometry(handle: GeoHandle) {
        if (handle is RectHandle) rect = handle.rect
    }

    override fun snapshotGeometry(): GeometrySnapshot = ImageSnapshot(rect, angle, flip, part)

    override fun restoreGeometry(snap: GeometrySnapshot) {
        if (snap is ImageSnapshot) {
            rect = snap.rect
            angle = snap.angle
            flip = snap.flip
            part = snap.part
        }
    }

    override fun applyTransform(t: Affine) {
        val c = t.apply(rect.center)
        val w = rect.w * t.scaleX
        val h = rect.h * t.scaleY
        rect = Rect(c.x - w / 2.0, c.y - h / 2.0, w, h)
        if (t.determinant >= 0.0) {
            angle += t.rotationAngle
            return
        }
        val (turn, across) = Flip.across(t, angle)
        angle = turn
        flip = flip.toggled(across)
    }

    companion object {
        const val KIND = "image"
    }
}

private data class ImageSnapshot(val rect: Rect, val angle: Double, val flip: Flip, val part: Rect?) : GeometrySnapshot
