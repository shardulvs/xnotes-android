package com.xnotes.core.vector

import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect
import com.xnotes.core.model.Rgba
import com.xnotes.core.pal.FillRule

enum class LineCap { BUTT, ROUND, SQUARE }

enum class LineJoin { MITER, ROUND, BEVEL }

enum class SpreadMethod { PAD, REFLECT, REPEAT }

sealed interface VectorSeg {
    val end: Pt

    class Line(override val end: Pt) : VectorSeg
    class Cubic(val c1: Pt, val c2: Pt, override val end: Pt) : VectorSeg
}

class VectorContour(val start: Pt, val segments: List<VectorSeg>, val closed: Boolean)

class GradientStop(val offset: Double, val color: Rgba)

sealed interface VectorPaint {

    class Solid(val color: Rgba) : VectorPaint

    class Linear(
        val x0: Double,
        val y0: Double,
        val x1: Double,
        val y1: Double,
        val stops: List<GradientStop>,
        val spread: SpreadMethod,
    ) : VectorPaint

    class Radial(
        val cx: Double,
        val cy: Double,
        val r: Double,
        val fx: Double,
        val fy: Double,
        val stops: List<GradientStop>,
        val spread: SpreadMethod,
    ) : VectorPaint
}

class VectorPath(
    val contours: List<VectorContour>,
    val fill: VectorPaint? = null,
    val fillRule: FillRule = FillRule.NONZERO,
    val stroke: VectorPaint? = null,
    val strokeWidth: Double = 1.0,
    val cap: LineCap = LineCap.BUTT,
    val join: LineJoin = LineJoin.MITER,
    val miterLimit: Double = 4.0,
    val dash: DoubleArray? = null,
    val dashOffset: Double = 0.0,
    val clip: Rect? = null,
)

class VectorScene(
    val width: Double,
    val height: Double,
    val paths: List<VectorPath>,
    val skipped: Set<String> = emptySet(),
) {
    val isEmpty: Boolean get() = paths.isEmpty()

    companion object {
        val EMPTY = VectorScene(1.0, 1.0, emptyList())
    }
}

class Affine(
    val a: Double = 1.0,
    val b: Double = 0.0,
    val c: Double = 0.0,
    val d: Double = 1.0,
    val e: Double = 0.0,
    val f: Double = 0.0,
) {
    fun map(p: Pt): Pt = Pt(a * p.x + c * p.y + e, b * p.x + d * p.y + f)

    fun times(other: Affine): Affine = Affine(
        a * other.a + c * other.b,
        b * other.a + d * other.b,
        a * other.c + c * other.d,
        b * other.c + d * other.d,
        a * other.e + c * other.f + e,
        b * other.e + d * other.f + f,
    )

    fun lengthScale(): Double {
        val det = kotlin.math.abs(a * d - b * c)
        return if (det <= 0.0) 0.0 else kotlin.math.sqrt(det)
    }

    val isIdentity: Boolean
        get() = a == 1.0 && b == 0.0 && c == 0.0 && d == 1.0 && e == 0.0 && f == 0.0

    companion object {
        val IDENTITY = Affine()

        fun translate(tx: Double, ty: Double) = Affine(e = tx, f = ty)

        fun scale(sx: Double, sy: Double) = Affine(a = sx, d = sy)
    }
}
