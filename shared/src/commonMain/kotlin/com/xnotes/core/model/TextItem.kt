package com.xnotes.core.model

import kotlin.concurrent.Volatile
import com.xnotes.core.geometry.Affine
import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect
import com.xnotes.core.pal.BoxTextHost
import com.xnotes.core.pal.FontFace
import com.xnotes.core.pal.FontSpec
import com.xnotes.core.pal.Pen
import com.xnotes.core.pal.Renderer
import com.xnotes.core.pal.TextMeasurer
import com.xnotes.core.pdf.FlowLinks
import com.xnotes.core.text.FlowFrame
import com.xnotes.core.text.FlowLayout
import com.xnotes.core.text.FlowMargins
import com.xnotes.core.text.FlowPainter
import com.xnotes.core.text.PageBox
import com.xnotes.core.text.ParaAlign
import com.xnotes.core.text.Paragraph
import com.xnotes.core.text.Run
import com.xnotes.core.text.TextFlow
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin

data class BoxStyle(
    val fill: Rgba? = null,
    val border: Rgba? = null,
    val borderWidth: Double = 0.0,
    val corner: Double = 0.0,
) {
    val outlined: Boolean get() = border != null && borderWidth > 0.0

    val visible: Boolean get() = fill != null || outlined

    companion object {
        val NONE = BoxStyle()
        const val MAX_BORDER = 12.0
        const val MAX_CORNER = 48.0
    }
}

data class BoxDefaults(
    val face: FontFace = FontFace.SANS,
    val sizePt: Double = TextFlow.DEFAULT_SIZE_PT,
    val color: Rgba? = null,
    val box: BoxStyle = BoxStyle.NONE,
)

class BoxContent(
    val frame: FlowFrame,
    val w: Double,
    val h: Double,
    val frozen: TextFlow,
    val plain: String,
)

class TextItem(
    var pos: Pt,
    width: Double,
    autoWidth: Boolean,
    val flow: TextFlow,
    private val measurer: TextMeasurer,
) : CanvasItem, Resizable {

    constructor(
        pos: Pt,
        width: Double = DEFAULT_WIDTH,
        text: String = "",
        rgba: Rgba? = DEFAULT_COLOR,
        pointSize: Double = DEFAULT_POINT_SIZE,
        face: FontFace = DEFAULT_FACE,
        measurer: TextMeasurer,
        autoWidth: Boolean = false,
    ) : this(pos, width, autoWidth, plainFlow(text, rgba, pointSize, face), measurer)

    override val kind = KIND
    override val mirrorable = false
    override val resizable = true
    override var layerId: String? = null
    override var locked = false
    override var group: Int? = null
    override var sync: SyncMark? = null

    private val host = measurer as? BoxTextHost
    private val layout = FlowLayout(measurer, host?.math).also { l -> l.autoColor = { host?.autoColor() } }

    var revealedMath: (Paragraph) -> Int
        get() = layout.revealedMath
        set(value) {
            layout.revealedMath = value
        }

    private var wrapWidth = width
    private var hugs = autoWidth

    var width: Double
        get() = wrapWidth
        set(value) = wrap(value, hugs)

    var autoWidth: Boolean
        get() = hugs
        set(value) = wrap(wrapWidth, value)

    var box: BoxStyle = BoxStyle.NONE

    @Volatile
    var content: BoxContent = typeset()
        private set

    var color: Rgba?
        get() = flow.defaultColor
        set(value) {
            flow.defaultColor = value
            reflow()
        }

    var rgba: Rgba
        get() = content.frame.defaultColor
        set(value) {
            color = value
        }

    var pointSize: Double
        get() = flow.defaultSizePt
        set(value) {
            flow.defaultSizePt = value
            reflow()
        }

    var face: FontFace
        get() = flow.defaultFace
        set(value) {
            flow.defaultFace = value
            reflow()
        }

    var text: String
        get() = content.plain
        set(value) {
            flow.paragraphs.clear()
            flow.paragraphs.addAll(plainParagraphs(value))
            reflow()
        }

    val font get() = FontSpec(pointSize, face)
    internal fun copyForWrite(): TextItem = copy()

    fun reflow() {
        content = typeset()
    }

    fun retype() {
        val before = content.w
        reflow()
        if (!hugs) return
        val grown = content.w - before
        when (flow.paragraphs.firstOrNull()?.align) {
            ParaAlign.CENTER -> pos = Pt(pos.x - grown / 2.0, pos.y)
            ParaAlign.RIGHT -> pos = Pt(pos.x - grown, pos.y)
            else -> Unit
        }
    }

    fun wrap(width: Double, autoWidth: Boolean) {
        if (width == wrapWidth && autoWidth == hugs) return
        wrapWidth = width
        hugs = autoWidth
        reflow()
    }

    private fun typeset(): BoxContent {
        if (flow.paragraphs.isEmpty()) flow.paragraphs.add(Paragraph())
        val w = if (hugs) {
            maxOf(ceil(layout.naturalWidth(flow)) + HUG_SLACK, MIN_TEXT_WIDTH)
        } else {
            wrapWidth.coerceAtLeast(MIN_TEXT_WIDTH)
        }
        val frame = layout.layout(flow, listOf(PageBox(w, TALL)), LAYOUT_DPI)
        val h = frame.lastLineEnd()?.second ?: layout.defaultSlotHeight(flow)
        return BoxContent(frame, w, h, flow.deepCopy(), flow.plainText())
    }

    fun textRect(): Rect = content.let { Rect(pos.x, pos.y, it.w, it.h) }

    override fun bounds(): Rect = content.let { Rect(pos.x - PAD_X, pos.y - PAD_Y, it.w + 2 * PAD_X, it.h + 2 * PAD_Y) }

    override fun paintBounds(): Rect = if (box.outlined) bounds().outset(box.borderWidth / 2.0) else bounds()

    override fun paint(r: Renderer) {
        val c = content
        paintFrame(r)
        r.save()
        r.translate(pos.x, pos.y)
        FlowPainter.paintPage(r, c.frame, 0, Rect(0.0, 0.0, c.w, c.h), marks = false)
        r.restore()
        // A backend writing real text also gets the box's links, each a piece per line it runs over.
        if (!r.writesText) return
        val links = FlowLinks.find(c.frozen)
        if (links.isEmpty()) return
        val order = links.values.flatten()
        for (placed in FlowLinks.place(c.frozen, c.frame, links)) {
            r.linkArea(order.indexOfFirst { it === placed.link }, placed.rect.translate(pos.x, pos.y), placed.uri)
        }
    }

    private fun paintFrame(r: Renderer) {
        val s = box
        if (!s.visible) return
        val b = bounds()
        val corner = s.corner.coerceIn(0.0, minOf(b.w, b.h) / 2.0)
        if (corner <= 0.0) {
            s.fill?.let { r.fillRect(b, it) }
            if (s.outlined) r.strokeRect(b, Pen(s.border!!, s.borderWidth, cosmetic = false))
            return
        }
        val ring = roundedRect(b, corner)
        s.fill?.let { r.fillPolygon(ring, it) }
        if (s.outlined) r.strokePolygon(ring, Pen(s.border!!, s.borderWidth, cosmetic = false))
    }

    override fun translate(dx: Double, dy: Double) {
        pos = Pt(pos.x + dx, pos.y + dy)
    }

    override fun contains(p: Pt): Boolean = bounds().contains(p)

    override fun centroid(): Pt = bounds().center

    override fun intersectsCircle(cx: Double, cy: Double, radius: Double): Boolean =
        bounds().distanceTo(Pt(cx, cy)) <= radius

    override fun geometry(): GeoHandle = TextHandle(pos, content.w, autoWidth)

    override fun setGeometry(handle: GeoHandle) {
        if (handle !is TextHandle) return
        pos = handle.pos
        wrap(if (handle.autoWidth) wrapWidth else handle.width, handle.autoWidth)
    }

    override fun snapshotGeometry(): GeometrySnapshot =
        TextSnapshot(pos, width, autoWidth, flow.defaultSizePt, flow.paragraphs.flatMap { p -> p.runs.map { it.style.sizePt } })

    override fun restoreGeometry(snap: GeometrySnapshot) {
        if (snap !is TextSnapshot) return
        pos = snap.pos
        flow.defaultSizePt = snap.baseSize
        val runs = flow.paragraphs.flatMap { p -> p.runs.map { p to it } }
        if (runs.size == snap.runSizes.size) {
            for ((i, pr) in runs.withIndex()) {
                val (para, run) = pr
                if (run.style.sizePt != snap.runSizes[i]) {
                    run.style = run.style.copy(sizePt = snap.runSizes[i])
                    para.touch()
                }
            }
        }
        wrapWidth = snap.width
        hugs = snap.autoWidth
        reflow()
    }

    override fun applyTransform(t: Affine) {
        val b = bounds()
        if (!t.isAxisAligned || t.a <= 0.0 || t.d <= 0.0) {
            // A turn carries the box's corner round with it and leaves the box upright.
            val corner = t.apply(Pt(b.left, b.top))
            pos = Pt(corner.x + PAD_X, corner.y + PAD_Y)
            return
        }
        // Where in the box the still point lies, held to the box for one outside it (a group's).
        val u = if (t.a == 1.0) 0.0 else ((t.e / (1.0 - t.a) - b.left) / b.w).coerceIn(0.0, 1.0)
        val v = if (t.d == 1.0) 0.0 else ((t.f / (1.0 - t.d) - b.top) / b.h).coerceIn(0.0, 1.0)
        val held = t.apply(Pt(b.left + u * b.w, b.top + v * b.h))
        if (t.isUniformScale) {
            if (t.a != 1.0) {
                scaleText(t.a)
                if (!hugs) wrapWidth = (b.w * t.a - 2 * PAD_X).coerceAtLeast(MIN_TEXT_WIDTH)
                reflow()
            }
        } else if (t.a != 1.0) {
            wrap((b.w * t.a - 2 * PAD_X).coerceAtLeast(MIN_TEXT_WIDTH), false)
        }
        val now = content
        pos = Pt(held.x - u * (now.w + 2 * PAD_X) + PAD_X, held.y - v * (now.h + 2 * PAD_Y) + PAD_Y)
    }

    private fun scaleText(s: Double) {
        flow.defaultSizePt *= s
        for (para in flow.paragraphs) {
            var any = false
            for (run in para.runs) {
                val size = run.style.sizePt ?: continue
                run.style = run.style.copy(sizePt = size * s)
                any = true
            }
            if (any) para.touch()
        }
    }

    fun copy(): TextItem = TextItem(pos, width, autoWidth, flow.deepCopy(), measurer).also { it.box = box }

    companion object {
        const val KIND = "text"
        const val DEFAULT_WIDTH = 300.0
        const val DEFAULT_POINT_SIZE = 13.0
        val DEFAULT_FACE = FontFace.MONO
        val DEFAULT_COLOR = Rgba(236, 236, 236, 255)

        const val PAD_X = 12.0
        const val PAD_Y = 8.0

        const val MIN_TEXT_WIDTH = FlowLayout.MIN_LINE_WIDTH

        private const val HUG_SLACK = 1.0

        private const val TALL = 1.0e7

        private const val LAYOUT_DPI = 150

        private const val CORNER_STEPS = 6

        private fun plainParagraphs(text: String): List<Paragraph> =
            text.split('\n').map { line -> if (line.isEmpty()) Paragraph() else Paragraph(mutableListOf(Run(line))) }

        private fun plainFlow(text: String, rgba: Rgba?, pointSize: Double, face: FontFace): TextFlow = boxFlow(rgba, pointSize, face).also {
            it.paragraphs.addAll(plainParagraphs(text))
        }

        fun boxFlow(rgba: Rgba?, pointSize: Double, face: FontFace): TextFlow = TextFlow().also {
            it.margins = FlowMargins(0.0, 0.0, 0.0, 0.0)
            it.defaultColor = rgba
            it.defaultSizePt = pointSize
            it.defaultFace = face
        }

        fun roundedRect(b: Rect, radius: Double): List<Pt> {
            val out = ArrayList<Pt>(4 * (CORNER_STEPS + 1))
            fun arc(cx: Double, cy: Double, from: Double) {
                for (k in 0..CORNER_STEPS) {
                    val a = from + (PI / 2.0) * k / CORNER_STEPS
                    out += Pt(cx + radius * cos(a), cy + radius * sin(a))
                }
            }
            arc(b.right - radius, b.top + radius, -PI / 2.0)
            arc(b.right - radius, b.bottom - radius, 0.0)
            arc(b.left + radius, b.bottom - radius, PI / 2.0)
            arc(b.left + radius, b.top + radius, PI)
            return out
        }
    }
}

data class TextStyle(val rgba: Rgba, val pointSize: Double, val face: FontFace) {
    fun applyTo(t: TextItem) {
        // A box following the theme stays following it unless the colour really changed.
        if (t.rgba != rgba) t.rgba = rgba
        if (t.pointSize != pointSize) t.pointSize = pointSize
        if (t.face != face) t.face = face
    }

    companion object {
        fun of(t: TextItem) = TextStyle(t.rgba, t.pointSize, t.face)
    }
}

private data class TextSnapshot(
    val pos: Pt,
    val width: Double,
    val autoWidth: Boolean,
    val baseSize: Double,
    val runSizes: List<Double?>,
) : GeometrySnapshot
