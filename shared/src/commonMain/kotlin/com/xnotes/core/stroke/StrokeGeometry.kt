package com.xnotes.core.stroke

import kotlin.concurrent.Volatile
import com.xnotes.core.geometry.Pt

data class Sample(
    val x: Double,
    val y: Double,
    val pressure: Double,
    val t: Double = 0.0,
    val widthFactor: Double = 0.0,
) {
    val pos: Pt get() = Pt(x, y)
}

interface RibbonPoints {
    val pointCount: Int

    fun cx(i: Int): Double
    fun cy(i: Int): Double
    fun hw(i: Int): Double

    val hasRails: Boolean

    fun leftX(i: Int): Double
    fun leftY(i: Int): Double
    fun rightX(i: Int): Double
    fun rightY(i: Int): Double
}

class StrokeGeometry(
    val centerline: FloatArray,
    val halfWidths: FloatArray,
    val leftRail: FloatArray = EMPTY_F,
    val rightRail: FloatArray = EMPTY_F,
) : RibbonPoints {
    override val pointCount get() = halfWidths.size

    val outlineCount get() = (leftRail.size + rightRail.size) / 2

    override fun cx(i: Int): Double = centerline[2 * i].toDouble()
    override fun cy(i: Int): Double = centerline[2 * i + 1].toDouble()
    override fun hw(i: Int): Double = halfWidths[i].toDouble()

    override fun leftX(i: Int): Double = leftRail[2 * i].toDouble()
    override fun leftY(i: Int): Double = leftRail[2 * i + 1].toDouble()
    override fun rightX(i: Int): Double = rightRail[2 * i].toDouble()
    override fun rightY(i: Int): Double = rightRail[2 * i + 1].toDouble()

    override val hasRails get() = leftRail.size == 2 * pointCount && rightRail.size == 2 * pointCount

    @Volatile
    private var packedOutline: FloatArray? = null

    val outline: FloatArray
        get() {
            packedOutline?.let { return it }
            val n = pointCount
            if (!hasRails) return EMPTY_F.also { packedOutline = it }
            val out = FloatArray(4 * n)
            for (i in 0 until n) {
                out[2 * i] = leftRail[2 * i]
                out[2 * i + 1] = leftRail[2 * i + 1]
                val j = 2 * n - 1 - i
                out[2 * j] = rightRail[2 * i]
                out[2 * j + 1] = rightRail[2 * i + 1]
            }
            return out.also { packedOutline = it }
        }

    fun bodyContains(p: Pt): Boolean {
        val n = pointCount
        if (!hasRails || n < 2) return false
        val m = 2 * n
        var inside = false
        var j = m - 1
        for (i in 0 until m) {
            val ax = ringX(i, n)
            val ay = ringY(i, n)
            val bx = ringX(j, n)
            val by = ringY(j, n)
            val crosses = (ay > p.y) != (by > p.y) &&
                p.x < (bx - ax) * (p.y - ay) / (by - ay) + ax
            if (crosses) inside = !inside
            j = i
        }
        return inside
    }

    private fun ringX(i: Int, n: Int): Double =
        if (i < n) leftRail[2 * i].toDouble() else rightRail[2 * (2 * n - 1 - i)].toDouble()

    private fun ringY(i: Int, n: Int): Double =
        if (i < n) leftRail[2 * i + 1].toDouble() else rightRail[2 * (2 * n - 1 - i) + 1].toDouble()

    companion object {
        private val EMPTY_F = FloatArray(0)

        val EMPTY = StrokeGeometry(EMPTY_F, EMPTY_F)
    }
}
