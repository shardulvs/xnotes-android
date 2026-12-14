package com.xnotes.core.tabs

class StripLayout(
    val start: Float,
    val gap: Float,
    val minW: Float,
    val maxW: Float,
) {
    class Placed(val ids: List<Long>, val x: Float, val w: Float)

    class Tab(val id: Long, val x: Float, val w: Float, val half: Boolean)

    class Result(
        val units: List<Placed>,
        val tabs: List<Tab>,
        val widths: Map<Long, Float>,
        val trackW: Float,
    )

    fun widths(units: List<List<Long>>, width: Float): Map<Long, Float> {
        val ids = units.flatten()
        if (ids.isEmpty()) return emptyMap()
        val available = width - 2 * start - (ids.size - 1) * gap
        val slot = kotlin.math.floor(available / ids.size).coerceIn(minW, maxW)
        return ids.associateWith { slot }
    }

    fun unitWidth(unit: List<Long>, widths: Map<Long, Float>): Float =
        if (unit.size == 2) widths.getValue(unit[0]) + widths.getValue(unit[1]) + gap else widths.getValue(unit[0])

    fun place(units: List<List<Long>>, widths: Map<Long, Float>, holeAt: Int = -1, hole: Float = 0f): Result {
        val placed = ArrayList<Placed>()
        val tabs = ArrayList<Tab>()
        var x = start
        units.forEachIndexed { i, u ->
            if (i == holeAt) x += hole + gap
            val w = unitWidth(u, widths)
            if (u.size == 2) {
                val wl = widths.getValue(u[0])
                tabs += Tab(u[0], x, wl, half = true)
                tabs += Tab(u[1], x + gap + wl, widths.getValue(u[1]), half = true)
            } else {
                tabs += Tab(u[0], x, w, half = false)
            }
            placed += Placed(u, x, w)
            x += w + gap
        }
        if (holeAt >= units.size) x += hole + gap
        return Result(placed, tabs, widths, x - gap + start)
    }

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
