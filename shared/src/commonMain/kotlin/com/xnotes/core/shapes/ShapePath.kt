package com.xnotes.core.shapes

import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect
import com.xnotes.core.pal.FillRule
import com.xnotes.core.vector.VectorContour
import com.xnotes.core.vector.VectorSeg

enum class PathRole {
    OUTLINE,

    STROKE_ONLY,

    FILL_ONLY,

    HIDDEN,

    SHADE_DARK,

    SHADE_LIGHT,

    HEAD,

    HEAD_FILLED;

    val fills: Boolean get() = this == OUTLINE || this == FILL_ONLY || this == SHADE_DARK || this == SHADE_LIGHT || this == HEAD_FILLED
    val strokes: Boolean get() = this == OUTLINE || this == STROKE_ONLY || this == HIDDEN || this == HEAD || this == HEAD_FILLED
}

class ShapePath(
    val contours: List<VectorContour>,
    val role: PathRole = PathRole.OUTLINE,
    val fillRule: FillRule = FillRule.NONZERO,
) {
    fun mapped(f: (Pt) -> Pt): ShapePath = ShapePath(
        contours.map { c ->
            VectorContour(
                f(c.start),
                c.segments.map { seg ->
                    when (seg) {
                        is VectorSeg.Line -> VectorSeg.Line(f(seg.end))
                        is VectorSeg.Cubic -> VectorSeg.Cubic(f(seg.c1), f(seg.c2), f(seg.end))
                    }
                },
                c.closed,
            )
        },
        role,
        fillRule,
    )

    companion object {
        fun polygon(points: List<Pt>, role: PathRole = PathRole.OUTLINE): ShapePath =
            ShapePath(listOf(lines(points, closed = true)), role)

        fun polyline(points: List<Pt>, role: PathRole = PathRole.STROKE_ONLY): ShapePath =
            ShapePath(listOf(lines(points, closed = false)), role)

        fun rect(r: Rect, role: PathRole = PathRole.OUTLINE): ShapePath = polygon(
            listOf(Pt(r.left, r.top), Pt(r.right, r.top), Pt(r.right, r.bottom), Pt(r.left, r.bottom)),
            role,
        )

        fun ellipse(cx: Double, cy: Double, rx: Double, ry: Double, role: PathRole = PathRole.OUTLINE): ShapePath =
            ShapePath(listOf(ellipseContour(cx, cy, rx, ry)), role)

        fun lines(points: List<Pt>, closed: Boolean): VectorContour {
            if (points.isEmpty()) return VectorContour(Pt.ZERO, emptyList(), closed)
            return VectorContour(points[0], points.drop(1).map { VectorSeg.Line(it) }, closed)
        }

        fun ellipseContour(cx: Double, cy: Double, rx: Double, ry: Double): VectorContour {
            val kx = rx * KAPPA
            val ky = ry * KAPPA
            return VectorContour(
                Pt(cx + rx, cy),
                listOf(
                    VectorSeg.Cubic(Pt(cx + rx, cy + ky), Pt(cx + kx, cy + ry), Pt(cx, cy + ry)),
                    VectorSeg.Cubic(Pt(cx - kx, cy + ry), Pt(cx - rx, cy + ky), Pt(cx - rx, cy)),
                    VectorSeg.Cubic(Pt(cx - rx, cy - ky), Pt(cx - kx, cy - ry), Pt(cx, cy - ry)),
                    VectorSeg.Cubic(Pt(cx + kx, cy - ry), Pt(cx + rx, cy - ky), Pt(cx + rx, cy)),
                ),
                closed = true,
            )
        }

        const val KAPPA = 0.5522847498307936
    }
}
