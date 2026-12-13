package com.xnotes.core.pdf

import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect
import com.xnotes.core.model.Rgba
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

object NoteIcon {

    class Colors(val fill: Rgba, val edge: Rgba, val lines: Rgba)

    fun tipFor(corner: Pt, dp: Double): Pt = Pt(corner.x + TIP_DX * dp, corner.y - TIP_GAP * dp)

    fun outline(tip: Pt, dp: Double): List<Pt> {
        val pts = ArrayList<Pt>()
        fun at(x: Double, y: Double) {
            pts += Pt(tip.x + x * dp, tip.y + y * dp)
        }
        // A quarter turn about (cx, cy) from angle [from]; y runs down, so the angle grows clockwise.
        fun corner(cx: Double, cy: Double, from: Double) {
            for (i in 0..ARC_STEPS) {
                val a = from + PI / 2 * i / ARC_STEPS
                at(cx + RADIUS * cos(a), cy + RADIUS * sin(a))
            }
        }
        corner(RIGHT - RADIUS, TOP + RADIUS, -PI / 2)
        corner(RIGHT - RADIUS, BOTTOM - RADIUS, 0.0)
        at(TAIL_TO, BOTTOM)
        at(0.0, 0.0)
        at(TAIL_FROM, BOTTOM)
        corner(LEFT + RADIUS, BOTTOM - RADIUS, PI / 2)
        corner(LEFT + RADIUS, TOP + RADIUS, PI)
        return pts
    }

    fun lines(tip: Pt, dp: Double): List<Pair<Pt, Pt>> = LINE_YS.map { y ->
        Pt(tip.x + LINE_FROM * dp, tip.y + y * dp) to Pt(tip.x + LINE_TO * dp, tip.y + y * dp)
    }

    fun bounds(tip: Pt, dp: Double): Rect =
        Rect.ltrb(tip.x + LEFT * dp, tip.y + TOP * dp, tip.x + RIGHT * dp, tip.y)

    fun target(tip: Pt, dp: Double): Rect {
        val b = bounds(tip, dp)
        val w = max(b.w, TARGET_DP * dp)
        val h = max(b.h, TARGET_DP * dp)
        return Rect(b.centerX - w / 2, b.centerY - h / 2, w, h)
    }

    fun colorsOf(c: Rgba): Colors {
        val fill = c.withAlpha(255)
        val edge = mix(fill, 0, EDGE_SHADE)
        // Rec. 601 luma: how light the colour reads.
        val light = (0.299 * c.r + 0.587 * c.g + 0.114 * c.b) / 255 >= LIGHT
        return Colors(fill, edge, if (light) edge else mix(fill, 255, LINE_TINT))
    }

    private fun mix(c: Rgba, to: Int, t: Double): Rgba {
        fun ch(v: Int) = (v + (to - v) * t).roundToInt()
        return Rgba(ch(c.r), ch(c.g), ch(c.b))
    }

    const val EDGE_DP = 1.2

    const val LINE_DP = 1.5

    const val TARGET_DP = 32.0

    // The bubble, in dp from the tail's tip.
    private const val LEFT = -3.0
    private const val RIGHT = 18.0
    private const val TOP = -18.0
    private const val BOTTOM = -5.0
    private const val RADIUS = 3.5
    private const val ARC_STEPS = 4
    private const val TAIL_FROM = 1.0
    private const val TAIL_TO = 6.5
    private const val LINE_FROM = 2.0
    private const val LINE_TO = 13.0
    private val LINE_YS = doubleArrayOf(-13.6, -9.4)

    private const val TIP_DX = 1.5
    private const val TIP_GAP = 1.0

    private const val EDGE_SHADE = 0.55
    private const val LINE_TINT = 0.8
    private const val LIGHT = 0.5

    const val REACH_DP = -TOP + TIP_GAP
}
