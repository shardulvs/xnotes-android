package com.xnotes.core.tabs

/**
 * Where the strip's tabs go across [width], in dp. Tabs take their natural width up to [maxW]; when they run
 * out of room the ones off screen shrink evenly, down to [minW], while the tabs on screen keep their
 * full width. A pair is drawn as one box around its two halves, [pairPad] wide on each side and
 * between them.
 */
class StripLayout(
    val start: Float,
    val gap: Float,
    val pairPad: Float,
    val minW: Float,
    val maxW: Float,
) {
    /** A unit placed: a lone tab or a pair, at [x], [w] wide. */
    class Placed(val ids: List<Long>, val x: Float, val w: Float)

    /** One tab placed at [x], [w] wide; [half] when it is half of a pair. */
    class Tab(val id: Long, val x: Float, val w: Float, val half: Boolean)

    class Result(
        val units: List<Placed>,
        val tabs: List<Tab>,
        val widths: Map<Long, Float>,
        /** Where the strip's content ends, its trailing margin included. */
        val trackW: Float,
    )

    /** The widths each tab gets from its [natural] one, sharing [width] among [units]. */
    fun widths(units: List<List<Long>>, natural: (Long) -> Float, shown: Collection<Long>, width: Float): Map<Long, Float> {
        val ids = units.flatten()
        val nat = ids.associateWith { natural(it).coerceIn(minW, maxW) }
        val pairs = units.count { it.size == 2 }
        val avail = width - 2 * start - (units.size - 1).coerceAtLeast(0) * gap - pairs * 3 * pairPad
        val flex = ids.filter { it !in shown }.map { nat.getValue(it) }
        val rest = avail - ids.filter { it in shown }.sumOf { nat.getValue(it).toDouble() }.toFloat()
        val cap = capFor(flex, rest)
        return ids.associateWith { id -> kotlin.math.floor(if (id in shown) nat.getValue(id) else minOf(nat.getValue(id), cap)) }
    }

    /** The widest a flexible tab may be so they all fit in [rest], never under [minW]. */
    private fun capFor(flex: List<Float>, rest: Float): Float {
        fun sumAt(c: Float) = flex.sumOf { minOf(it, c).toDouble() }
        if (sumAt(maxW) <= rest) return maxW
        var lo = minW
        var hi = maxW
        repeat(24) {
            val mid = (lo + hi) / 2
            if (sumAt(mid) > rest) hi = mid else lo = mid
        }
        return lo
    }

    /** A unit's width on the strip. */
    fun unitWidth(unit: List<Long>, widths: Map<Long, Float>): Float =
        if (unit.size == 2) widths.getValue(unit[0]) + widths.getValue(unit[1]) + 3 * pairPad else widths.getValue(unit[0])

    /** [units] laid out from [start], a [hole] wide gap left open at unit index [holeAt] when it is not negative. */
    fun place(units: List<List<Long>>, widths: Map<Long, Float>, holeAt: Int = -1, hole: Float = 0f): Result {
        val placed = ArrayList<Placed>()
        val tabs = ArrayList<Tab>()
        var x = start
        units.forEachIndexed { i, u ->
            if (i == holeAt) x += hole + gap
            val w = unitWidth(u, widths)
            if (u.size == 2) {
                val wl = widths.getValue(u[0])
                tabs += Tab(u[0], x + pairPad, wl, half = true)
                tabs += Tab(u[1], x + 2 * pairPad + wl, widths.getValue(u[1]), half = true)
            } else {
                tabs += Tab(u[0], x, w, half = false)
            }
            placed += Placed(u, x, w)
            x += w + gap
        }
        if (holeAt >= units.size) x += hole + gap
        return Result(placed, tabs, widths, x - gap + start)
    }

    /** The unit index a dragged unit whose centre is at [center] lands at, among [units]. */
    fun insertionIndex(units: List<List<Long>>, widths: Map<Long, Float>, center: Float): Int {
        var x = start
        units.forEachIndexed { i, u ->
            val w = unitWidth(u, widths)
            if (center < x + w / 2) return i
            x += w + gap
        }
        return units.size
    }
}
