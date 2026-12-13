package com.xnotes.core.pal

import com.xnotes.core.geometry.Flip
import com.xnotes.core.geometry.Geometry
import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect
import com.xnotes.core.model.ImageData
import com.xnotes.core.model.Rgba
import com.xnotes.core.vector.PathFlattener
import com.xnotes.core.vector.VectorContour

enum class FillRule { NONZERO, EVEN_ODD }

enum class BlendMode { SRC_OVER, MULTIPLY, SCREEN }

data class Pen(
    val color: Rgba,
    val width: Double = 1.0,
    val cosmetic: Boolean = true,
    val dashed: Boolean = false,
    val dashOn: Double = 6.0,
    val dashGap: Double = 4.0,
    val dashPhase: Double = 0.0,
    val glowRadius: Double = 0.0,
)

sealed class Mark {
    object Decoration : Mark()

    class FlowText(val para: Int, val start: Int, val end: Int) : Mark()

    class FlowMarker(val para: Int) : Mark()

    class FlowTitle(val para: Int) : Mark()

    object Drawing : Mark()

    class Image : Mark()

    class TextBox(val bounds: Rect) : Mark()
}

interface Renderer {
    fun inkColor(color: Rgba): Rgba = color

    fun save()
    fun restore()

    fun rotate(degrees: Double) {}

    fun saveLayerAlpha(bounds: Rect, alpha: Double)

    fun saveLayerBlended(bounds: Rect, alpha: Double, blend: BlendMode) = saveLayerAlpha(bounds, alpha)

    fun translate(dx: Double, dy: Double)
    fun scale(sx: Double, sy: Double)

    fun clipRect(rect: Rect)

    fun clipPolygon(points: List<Pt>) {
        if (points.size >= 3) clipRect(Rect.bounding(points))
    }

    fun clear()

    fun fillBackground(rect: Rect, color: Rgba)
    fun fillRect(rect: Rect, color: Rgba)
    fun fillPolygon(points: List<Pt>, color: Rgba, rule: FillRule = FillRule.NONZERO)
    fun fillCircle(center: Pt, radius: Double, color: Rgba)
    fun fillEllipse(center: Pt, rx: Double, ry: Double, color: Rgba)

    fun fillPolygonGlow(pts: FloatArray, color: Rgba, rule: FillRule, blurRadius: Double, inner: Boolean = false) =
        fillPolygon(unpackPts(pts), color, rule)

    fun fillCircleGlow(center: Pt, radius: Double, color: Rgba, blurRadius: Double, inner: Boolean = false) =
        fillCircle(center, radius, color)

    fun fillDiskRibbon(centers: FloatArray, radii: FloatArray, color: Rgba) =
        fillDiskRibbon(centers, radii, 0, minOf(centers.size / 2, radii.size), color)

    fun fillDiskRibbon(centers: FloatArray, radii: FloatArray, from: Int, count: Int, color: Rgba) {
        if (count <= 0) return
        val n = DoubleArray(4)
        for (i in from until from + count - 1) {
            val x0 = centers[2 * i].toDouble()
            val y0 = centers[2 * i + 1].toDouble()
            val x1 = centers[2 * i + 2].toDouble()
            val y1 = centers[2 * i + 3].toDouble()
            val r0 = radii[i].toDouble()
            val r1 = radii[i + 1].toDouble()
            if (Geometry.capsule(x0, y0, r0, x1, y1, r1, n) == Geometry.SWALLOWED) continue
            val band = listOf(
                Pt(x0 + r0 * n[0], y0 + r0 * n[1]),
                Pt(x1 + r1 * n[0], y1 + r1 * n[1]),
                Pt(x1 + r1 * n[2], y1 + r1 * n[3]),
                Pt(x0 + r0 * n[2], y0 + r0 * n[3]),
            )
            fillPolygon(band, color, FillRule.NONZERO)
        }
        for (i in from until from + count) {
            if (radii[i] > 0f) fillCircle(Pt(centers[2 * i].toDouble(), centers[2 * i + 1].toDouble()), radii[i].toDouble(), color)
        }
    }

    fun strokeRect(rect: Rect, pen: Pen)
    fun strokePolyline(points: List<Pt>, pen: Pen)

    fun strokePolyline(pts: FloatArray, pen: Pen) = strokePolyline(pts, 0, pts.size / 2, pen)

    fun strokePolyline(pts: FloatArray, from: Int, count: Int, pen: Pen) =
        strokePolyline(List(count) { Pt(pts[2 * (from + it)].toDouble(), pts[2 * (from + it) + 1].toDouble()) }, pen)

    fun strokePolygon(points: List<Pt>, pen: Pen)
    fun strokeEllipse(center: Pt, rx: Double, ry: Double, pen: Pen)

    fun fillPath(contours: List<VectorContour>, color: Rgba, rule: FillRule = FillRule.NONZERO) {
        for (c in contours) {
            val pts = PathFlattener.flatten(c, PATH_FALLBACK_TOLERANCE)
            if (pts.size >= 3) fillPolygon(pts, color, rule)
        }
    }

    fun strokePath(contours: List<VectorContour>, pen: Pen) {
        for (c in contours) {
            val pts = PathFlattener.flatten(c, PATH_FALLBACK_TOLERANCE)
            if (c.closed) strokePolygon(pts, pen) else strokePolyline(pts, pen)
        }
    }

    fun drawRaster(raster: RasterSurface, dest: Rect, src: Rect? = null)

    fun drawRasterBlended(raster: RasterSurface, dest: Rect, alpha: Double, blend: BlendMode, src: Rect? = null) =
        drawRaster(raster, dest, src)

    fun drawImage(image: ImageData, dest: Rect, orientation: Int = 0, angle: Double = 0.0, flip: Flip = Flip.NONE, part: Rect? = null) {}

    fun drawText(text: String, rect: Rect, font: FontSpec, color: Rgba, flags: TextFlags = TextFlags())

    fun drawTextTurned(text: String, rect: Rect, font: FontSpec, color: Rgba, flags: TextFlags, angle: Double) =
        drawText(text, rect, font, color, flags)

    fun drawTextRun(text: String, x: Double, baseline: Double, font: FontSpec, color: Rgba) {}

    val writesText: Boolean get() = false

    fun linkArea(index: Int, rect: Rect, uri: String) {}

    fun beginMark(mark: Mark) {}

    fun endMark() {}

    fun drawBullet(center: Pt, radius: Double, baseline: Double, font: FontSpec, color: Rgba) =
        fillCircle(center, radius, color)

    fun drawCheckbox(box: Rect, stroke: Double, checked: Boolean, baseline: Double, font: FontSpec, color: Rgba) {
        strokeRect(box, Pen(color, width = stroke, cosmetic = false))
        // Checked state is a solid inner fill: legible on any paper without knowing it.
        if (checked) fillRect(box.outset(-box.w * 0.25), color)
    }

    fun drawMath(
        latex: String,
        x: Double,
        baseline: Double,
        sizePt: Double,
        color: Rgba,
        display: Boolean = false,
    ): Boolean = true

    fun drawMathPending(latex: String, sizePt: Double, display: Boolean, box: Rect, color: Rgba) {}

    fun withSave(block: () -> Unit) {
        save()
        try {
            block()
        } finally {
            restore()
        }
    }
}

private const val PATH_FALLBACK_TOLERANCE = 0.1

private fun unpackPts(pts: FloatArray): List<Pt> =
    List(pts.size / 2) { Pt(pts[2 * it].toDouble(), pts[2 * it + 1].toDouble()) }
