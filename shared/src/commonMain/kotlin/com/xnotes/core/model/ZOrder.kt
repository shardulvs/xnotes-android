package com.xnotes.core.model

import com.xnotes.core.geometry.Rect

enum class Arrange { FRONT, FORWARD, BACKWARD, BACK }

fun <T> arrangeOrder(all: List<T>, selected: (T) -> Boolean, how: Arrange, bounds: (T) -> Rect): List<T> {
    val moving = all.filter(selected)
    if (moving.isEmpty()) return all
    val rest = all.filterNot(selected)
    return when (how) {
        Arrange.FRONT -> rest + moving
        Arrange.BACK -> moving + rest
        Arrange.FORWARD -> {
            val pass = nearestOverlap(all, selected, bounds, all.indices) ?: return all
            all.subList(0, pass).filterNot(selected) + all[pass] + all.subList(0, pass).filter(selected) +
                all.subList(pass + 1, all.size)
        }
        Arrange.BACKWARD -> {
            val pass = nearestOverlap(all, selected, bounds, all.indices.reversed()) ?: return all
            all.subList(0, pass) + all.subList(pass + 1, all.size).filter(selected) + all[pass] +
                all.subList(pass + 1, all.size).filterNot(selected)
        }
    }
}

private fun <T> nearestOverlap(all: List<T>, selected: (T) -> Boolean, bounds: (T) -> Rect, order: IntProgression): Int? {
    val seen = ArrayList<Rect>()
    var reach: Rect? = null
    for (i in order) {
        val item = all[i]
        val box = bounds(item)
        if (selected(item)) {
            seen.add(box)
            reach = reach?.union(box) ?: box
            continue
        }
        if (reach?.intersects(box) != true) continue
        if (seen.any { it.intersects(box) }) return i
    }
    return null
}
