package com.xnotes.core.shapes

import com.xnotes.core.geometry.Affine
import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

enum class Axis {
    H, V;

    val other: Axis get() = if (this == H) V else H

    fun along(p: Pt): Double = if (this == H) p.x else p.y

    fun across(p: Pt): Double = if (this == H) p.y else p.x

    fun unit(sign: Double): Pt = if (this == H) Pt(if (sign < 0.0) -1.0 else 1.0, 0.0) else Pt(0.0, if (sign < 0.0) -1.0 else 1.0)

    companion object {
        fun of(d: Pt): Axis = if (abs(d.x) >= abs(d.y)) H else V
    }
}

class Elbow(val first: Axis, val coords: DoubleArray) {

    val segments: Int get() = coords.size + 2

    fun axisOf(i: Int): Axis = if (i % 2 == 0) first else first.other

    val last: Axis get() = axisOf(coords.size + 1)

    fun points(from: Pt, to: Pt): List<Pt> {
        val out = ArrayList<Pt>(coords.size + 3)
        out += from
        var axis = first
        var at = axis.across(from)
        for (i in 0..coords.size) {
            val next = axis.other
            val nextAt = if (i < coords.size) coords[i] else next.across(to)
            out += if (axis == Axis.H) Pt(nextAt, at) else Pt(at, nextAt)
            axis = next
            at = nextAt
        }
        out += to
        return out
    }

    fun reversed(): Elbow = Elbow(last, coords.reversedArray())

    fun withCoord(segment: Int, at: Double): Elbow {
        if (segment < 1 || segment > coords.size) return this
        return Elbow(first, coords.copyOf().also { it[segment - 1] = at })
    }

    fun translated(dx: Double, dy: Double): Elbow =
        Elbow(first, DoubleArray(coords.size) { coords[it] + if (axisOf(it + 1) == Axis.H) dy else dx })

    fun transformed(t: Affine, from: Pt, to: Pt): Elbow {
        val pts = points(from, to)
        val swap = abs(t.b) > abs(t.a)
        val turned = if (swap) first.other else first
        val out = DoubleArray(coords.size) { j ->
            val i = j + 1
            val mid = t.apply((pts[i] + pts[i + 1]) * 0.5)
            (if (i % 2 == 0) turned else turned.other).across(mid)
        }
        return Elbow(turned, out)
    }

    fun fitStart(from: Pt, to: Pt, ways: List<Pt>, stub: Double, box: Rect?): Elbow {
        if (ways.isEmpty() || leaves(from, to, ways)) return this
        val onAxis = ways.firstOrNull { Axis.of(it) == first }
        if (onAxis == null) {
            if (coords.isNotEmpty()) {
                val dropped = Elbow(first.other, coords.copyOfRange(1, coords.size))
                if (dropped.leaves(from, to, ways)) return dropped
            }
            val axis = Axis.of(ways[0])
            return Elbow(axis, doubleArrayOf(axis.along(from) + stub * sign(axis.along(ways[0]))) + coords)
        }
        val out = first.along(from) + stub * sign(first.along(onAxis))
        val k0 = first.across(from)
        val toward = if (coords.size >= 2) coords[1] else first.across(to)
        val side = if (toward >= k0) 1.0 else -1.0
        val clear = when {
            box == null -> k0
            side > 0.0 -> max(first.across(Pt(box.right, box.bottom)), k0)
            else -> min(first.across(box.topLeft), k0)
        }
        return Elbow(first, doubleArrayOf(out, clear + side * stub) + coords)
    }

    fun fitEnd(from: Pt, to: Pt, ways: List<Pt>, stub: Double, box: Rect?): Elbow =
        reversed().fitStart(to, from, ways, stub, box).reversed()

    private fun leaves(from: Pt, to: Pt, ways: List<Pt>): Boolean {
        val pts = points(from, to)
        val run = first.along(pts[1]) - first.along(pts[0])
        return ways.any { Axis.of(it) == first && run * first.along(it) > LEAVE_EPS }
    }

    private fun sign(v: Double): Double = if (v < 0.0) -1.0 else 1.0

    override fun equals(other: Any?): Boolean = other is Elbow && other.first == first && other.coords.contentEquals(coords)

    override fun hashCode(): Int = first.hashCode() * 31 + coords.contentHashCode()

    companion object {
        val PLAIN = Elbow(Axis.H, DoubleArray(0))

        fun of(path: List<Pt>): Elbow {
            val pts = corners(path)
            if (pts.size < 3) {
                val a = pts.firstOrNull() ?: Pt.ZERO
                val b = pts.lastOrNull() ?: a
                val axis = Axis.of(b - a)
                return Elbow(axis, doubleArrayOf((axis.along(a) + axis.along(b)) / 2.0))
            }
            val first = Axis.of(pts[1] - pts[0])
            return Elbow(first, DoubleArray(pts.size - 3) { j -> (if ((j + 1) % 2 == 0) first else first.other).across(pts[j + 1]) })
        }

        fun corners(path: List<Pt>): List<Pt> {
            val out = ArrayList<Pt>(path.size)
            for (p in path) {
                if (out.isNotEmpty() && out.last().distanceTo(p) < EPS) continue
                if (out.size >= 2 && Axis.of(out.last() - out[out.size - 2]) == Axis.of(p - out.last())) {
                    out[out.size - 1] = p
                    if (out.last().distanceTo(out[out.size - 2]) < EPS) out.removeAt(out.size - 1)
                    continue
                }
                out += p
            }
            return out
        }

        private const val EPS = 1e-9

        private const val LEAVE_EPS = 1e-6
    }
}
