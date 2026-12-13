package com.xnotes.map

import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect

fun interface TitleMeasure {
    fun measure(text: String, textSize: Double, bold: Boolean, maxWidth: Double): Size
}

data class NodeFrame(
    val rect: Rect,
    val title: Rect?,
    val ink: Rect?,
    val sources: Rect?,
)

class NodeMetrics(private val titles: TitleMeasure) : NodeMeasure {

    override fun size(node: MapNode, isRoot: Boolean): Size {
        val r = frame(node, isRoot, Pt(0.0, 0.0)).rect
        return Size(r.w, r.h)
    }

    fun frame(node: MapNode, isRoot: Boolean, at: Pt): NodeFrame {
        val minWidth = if (isRoot) ROOT_MIN_W else MIN_W
        val wrapWidth = titleWrap(node, isRoot)
        val reach = inkReach(node)
        val x = at.x + PAD_X
        var y = PAD_Y
        val title = if (node.title.isNotEmpty() || node.ink.isEmpty) {
            val size = titles.measure(node.title, node.style.textSize, node.style.bold, wrapWidth)
            Rect(x, at.y + y, size.w, size.h).also { y += size.h }
        } else null
        val width = maxOf(
            minWidth, node.width ?: (node.ink.width + 2 * PAD_X), (title?.w ?: 0.0) + 2 * PAD_X,
            (reach?.right ?: 0.0) + PAD_X,
        )
        var inkBottom = 0.0
        val ink = if (!node.ink.isEmpty) {
            if (title != null) y += GAP
            if (reach != null) y = maxOf(y, -reach.top)
            inkBottom = y + (reach?.bottom ?: 0.0)
            Rect(x, at.y + y, width - 2 * PAD_X, node.ink.height).also { y += it.h }
        } else null
        val sources = if (node.sources.isNotEmpty()) {
            y += GAP
            Rect(x, at.y + y, width - 2 * PAD_X, CHIP_H).also { y += CHIP_H }
        } else null
        return NodeFrame(Rect(at.x, at.y, width, maxOf(y + PAD_Y, inkBottom)), title, ink, sources)
    }

    private fun inkReach(node: MapNode): Rect? {
        var out: Rect? = null
        for (stroke in node.ink.strokes) stroke.bounds().let { b -> out = out?.union(b) ?: b }
        return out
    }

    fun titleWrap(node: MapNode, isRoot: Boolean): Double =
        node.width?.let { maxOf(it, if (isRoot) ROOT_MIN_W else MIN_W) - 2 * PAD_X } ?: MAX_TITLE_W

    fun resized(node: MapNode, isRoot: Boolean, target: Size): MapNode {
        if (!target.w.isFinite() || !target.h.isFinite()) return node
        val strokes = node.ink.strokes
        val reach = inkReach(node)
        val width = maxOf(target.w, if (isRoot) ROOT_MIN_W else MIN_W, (reach?.right ?: 0.0) + PAD_X)
        // Measured with an empty area, so an empty title consumes no line or gap.
        val bare = frame(node.copy(width = width, ink = NodeInk(width - 2 * PAD_X, 0.0, emptyList())), isRoot, Pt(0.0, 0.0))
        val area = checkNotNull(bare.ink)
        val below = bare.rect.bottom - area.bottom
        val height = maxOf(target.h - bare.rect.h, (reach?.bottom ?: 0.0) - below, 0.0)
        val ink = if (strokes.isEmpty() && height < RESIZE_MIN_INK_H) NodeInk.NONE
            else NodeInk(area.w, height, strokes)
        return node.copy(width = width, ink = ink)
    }

    companion object {
        const val RESIZE_MIN_INK_H = 24.0
        const val PAD_X = 16.0
        const val PAD_Y = 10.0
        const val GAP = 8.0
        const val CHIP_H = 22.0
        const val MIN_W = 80.0
        const val ROOT_MIN_W = 120.0
        const val MAX_TITLE_W = 320.0
    }
}
