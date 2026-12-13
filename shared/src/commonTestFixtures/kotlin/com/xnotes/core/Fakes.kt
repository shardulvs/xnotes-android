package com.xnotes.core

import com.xnotes.core.geometry.Flip
import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect
import com.xnotes.core.model.ImageData
import com.xnotes.core.model.Rgba
import com.xnotes.core.pal.FillRule
import com.xnotes.core.pal.FontSpec
import com.xnotes.core.pal.ImageCodec
import com.xnotes.core.pal.ImageSize
import com.xnotes.core.pal.LineMetrics
import com.xnotes.core.pal.MathBox
import com.xnotes.core.pal.MathSize
import com.xnotes.core.pal.MathTypesetter
import com.xnotes.core.pal.Pen
import com.xnotes.core.pal.RasterSurface
import com.xnotes.core.pal.Renderer
import com.xnotes.core.pal.SurfaceFactory
import com.xnotes.core.pal.TextFlags
import com.xnotes.core.pal.TextMeasurer
import com.xnotes.core.vector.VectorContour
import com.xnotes.core.vector.VectorSeg

class FakeRenderer : Renderer {
    val ops = mutableListOf<String>()

    val ribbonRuns = mutableListOf<Pair<Int, Int>>()

    val images = mutableListOf<Rect>()
    val clips = mutableListOf<Rect>()

    val dashRuns = mutableListOf<Triple<Int, Int, Double>>()

    val rasterDests = mutableListOf<Rect>()

    val segments = mutableListOf<Pair<Pt, Pt>>()

    val circles = mutableListOf<Pt>()

    val pathFills = mutableListOf<Rgba>()
    val pathPens = mutableListOf<Pen>()

    override fun fillDiskRibbon(centers: FloatArray, radii: FloatArray, from: Int, count: Int, color: Rgba) {
        ribbonRuns += from to count
        super.fillDiskRibbon(centers, radii, from, count, color)
    }

    override fun strokePolyline(pts: FloatArray, from: Int, count: Int, pen: Pen) {
        dashRuns += Triple(from, count, pen.dashPhase)
        super.strokePolyline(pts, from, count, pen)
    }

    override fun save() { ops += "save" }
    override fun restore() { ops += "restore" }
    override fun saveLayerAlpha(bounds: Rect, alpha: Double) { ops += "saveLayerAlpha" }
    override fun translate(dx: Double, dy: Double) { ops += "translate" }
    override fun scale(sx: Double, sy: Double) { ops += "scale" }
    override fun clipRect(rect: Rect) { ops += "clipRect"; clips += rect }
    override fun clear() { ops += "clear" }
    override fun fillBackground(rect: Rect, color: Rgba) { ops += "fillBackground" }
    override fun fillRect(rect: Rect, color: Rgba) { ops += "fillRect" }
    override fun fillPolygon(points: List<Pt>, color: Rgba, rule: FillRule) { ops += "fillPolygon" }
    override fun fillCircle(center: Pt, radius: Double, color: Rgba) {
        ops += "fillCircle"
        circles += center
    }
    override fun fillEllipse(center: Pt, rx: Double, ry: Double, color: Rgba) { ops += "fillEllipse" }
    override fun strokeRect(rect: Rect, pen: Pen) { ops += "strokeRect" }
    override fun strokePolyline(points: List<Pt>, pen: Pen) {
        ops += "strokePolyline"
        for (i in 0 until points.size - 1) segments += points[i] to points[i + 1]
    }
    override fun strokePolygon(points: List<Pt>, pen: Pen) { ops += "strokePolygon" }
    override fun strokeEllipse(center: Pt, rx: Double, ry: Double, pen: Pen) { ops += "strokeEllipse" }
    override fun fillPath(contours: List<VectorContour>, color: Rgba, rule: FillRule) {
        ops += "fillPath"
        pathFills += color
    }
    override fun strokePath(contours: List<VectorContour>, pen: Pen) {
        ops += "strokePath"
        pathPens += pen
    }
    override fun drawRaster(raster: RasterSurface, dest: Rect, src: Rect?) {
        ops += "drawRaster"
        rasterDests += dest
    }
    override fun drawImage(image: ImageData, dest: Rect, orientation: Int, angle: Double, flip: Flip, part: Rect?) { ops += "drawImage"; images += dest; parts += part }

    val parts = mutableListOf<Rect?>()

    val polygonClips = mutableListOf<List<Pt>>()
    override fun clipPolygon(points: List<Pt>) { ops += "clipPolygon"; polygonClips += points }
    override fun drawText(text: String, rect: Rect, font: FontSpec, color: Rgba, flags: TextFlags) { ops += "drawText" }
    override fun drawTextTurned(text: String, rect: Rect, font: FontSpec, color: Rgba, flags: TextFlags, angle: Double) {
        ops += "drawTextTurned:$text@$angle"
        textRects += rect
    }

    val textRects = mutableListOf<Rect>()
    override fun drawTextRun(text: String, x: Double, baseline: Double, font: FontSpec, color: Rgba) {
        ops += "drawTextRun:$text@$x,$baseline"
    }
    override fun drawMath(
        latex: String,
        x: Double,
        baseline: Double,
        sizePt: Double,
        color: Rgba,
        display: Boolean,
    ): Boolean {
        ops += "drawMath${if (display) "Display" else ""}:$latex@$x,$baseline"
        return mathReady
    }

    var mathReady = true

    override fun drawMathPending(latex: String, sizePt: Double, display: Boolean, box: Rect, color: Rgba) {
        ops += "mathPending:$latex@${box.left},${box.top},${box.w},${box.h}"
    }
}

class FakeRasterSurface(
    override val width: Int,
    override val height: Int,
    override val devicePixelRatio: Double = 1.0,
) : RasterSurface {
    val painter = FakeRenderer()
    var fills = 0
    var recycled = false

    override fun fill(color: Rgba) { fills++ }
    override fun renderer(): Renderer = painter
    override fun recycle() { recycled = true }
}

class FakeSurfaceFactory : SurfaceFactory {
    val created = mutableListOf<FakeRasterSurface>()

    override fun create(widthPx: Int, heightPx: Int, devicePixelRatio: Double) =
        FakeRasterSurface(widthPx, heightPx, devicePixelRatio).also { created += it }
}

class FakeTextMeasurer(private val perPointLineHeight: Double = 1.3) : TextMeasurer {
    override fun measure(text: String, font: FontSpec, wrapWidth: Double, flags: TextFlags): Rect {
        val lines = maxOf(1, text.split('\n').size)
        return Rect(0.0, 0.0, wrapWidth, lines * lineHeight(font))
    }

    override fun lineHeight(font: FontSpec): Double = font.pointSize * perPointLineHeight

    override fun metrics(font: FontSpec): LineMetrics =
        LineMetrics(ascent = font.pointSize * (perPointLineHeight - 0.3), descent = font.pointSize * 0.3)

    override fun advances(text: String, font: FontSpec): DoubleArray =
        DoubleArray(text.length) { font.pointSize * ADVANCE_PER_POINT }

    override fun outline(text: String, font: FontSpec, wrapWidth: Double, flags: TextFlags): List<VectorContour> {
        val adv = font.pointSize * ADVANCE_PER_POINT
        val out = ArrayList<VectorContour>()
        for ((row, line) in text.split('\n').withIndex()) {
            val top = row * lineHeight(font)
            for ((col, ch) in line.withIndex()) {
                if (ch.isWhitespace()) continue
                val x = col * adv
                out += VectorContour(
                    Pt(x, top),
                    listOf(VectorSeg.Line(Pt(x + adv, top)), VectorSeg.Line(Pt(x + adv, top + adv)), VectorSeg.Line(Pt(x, top + adv))),
                    closed = true,
                )
            }
        }
        return out
    }

    companion object {
        const val ADVANCE_PER_POINT = 0.6
    }
}

class FakeMathTypesetter(
    private val scale: Double = 2.0,
    private val tall: Double = 3.0,
    private val rejects: Set<String> = emptySet(),
    private val ready: Boolean = true,
) : MathTypesetter {
    override fun ready(): Boolean = ready

    override fun measure(latex: String, sizePt: Double, display: Boolean): MathBox? {
        if (latex.isEmpty() || latex in rejects) return null
        val grow = if (display) 1.5 else 1.0
        return MathBox(
            width = latex.length * sizePt * FakeTextMeasurer.ADVANCE_PER_POINT * scale * grow,
            ascent = sizePt * tall * grow,
            descent = sizePt * 0.3,
        )
    }
}

class FakeAsyncTypesetter : MathTypesetter {
    private val landed = HashMap<String, MathBox?>()
    val asked = ArrayList<String>()
    var passes = 0

    fun land(latex: String, box: MathBox?) {
        landed[latex] = box
    }

    override fun measure(latex: String, sizePt: Double, display: Boolean): MathBox? = landed[latex]

    override fun size(latex: String, sizePt: Double, display: Boolean): MathSize {
        asked += latex
        if (!landed.containsKey(latex)) return MathSize.Pending
        return landed[latex] ?: MathSize.Refused
    }

    override fun beginLayout() {
        passes++
    }
}

class FakeImageCodec : ImageCodec {
    var probeWidth = 64
    var probeHeight = 48
    override fun probeFile(path: String): ImageSize = ImageSize(probeWidth, probeHeight)
}
