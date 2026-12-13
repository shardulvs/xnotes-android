package com.xnotes.core.model

import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect
import com.xnotes.core.pal.RasterSurface
import com.xnotes.core.pal.Renderer

data class Room(val at: Double, val size: Double, val sideways: Boolean = false, val color: Rgba? = null) {
    val end: Double get() = at + size
}

object Rooms {

    const val EPS = 1e-6

    fun on(rooms: List<Room>, sideways: Boolean): List<Room> = rooms.filter { it.sideways == sideways }

    fun total(rooms: List<Room>, sideways: Boolean): Double = rooms.sumOf { if (it.sideways == sideways) it.size else 0.0 }

    fun at(rooms: List<Room>, along: Double, sideways: Boolean, slop: Double = 0.0): Room? =
        rooms.firstOrNull { it.sideways == sideways && along >= it.at - slop && along <= it.end + slop }

    fun opened(rooms: List<Room>, at: Double, size: Double, sideways: Boolean = false, color: Rgba? = null): List<Room> {
        if (size <= EPS) return rooms
        val grown = at(rooms, at, sideways)
        val out = ArrayList<Room>(rooms.size + 1)
        for (r in rooms) {
            out += when {
                r.sideways != sideways -> r
                r === grown -> r.copy(size = r.size + size)
                r.at > at -> r.copy(at = r.at + size)
                else -> r
            }
        }
        if (grown == null) out += Room(at, size, sideways, color)
        return sorted(out)
    }

    fun closed(rooms: List<Room>, room: Room, from: Double, to: Double): List<Room> {
        val a = maxOf(from, room.at)
        val b = minOf(to, room.end)
        val shut = b - a
        if (shut <= EPS) return rooms
        val out = ArrayList<Room>(rooms.size)
        for (r in rooms) {
            when {
                r == room -> if (r.size - shut > EPS) out += r.copy(size = r.size - shut)
                r.sideways == room.sideways && r.at > room.at -> out += r.copy(at = r.at - shut)
                else -> out += r
            }
        }
        return out
    }

    fun toSource(rooms: List<Room>, along: Double, sideways: Boolean): Double {
        var shift = 0.0
        for (r in rooms) {
            if (r.sideways != sideways) continue
            if (along >= r.end) shift += r.size else if (along > r.at) return r.at - shift else break
        }
        return along - shift
    }

    fun toDisplay(rooms: List<Room>, along: Double, sideways: Boolean): Double {
        var shift = 0.0
        for (r in rooms) {
            if (r.sideways != sideways) continue
            if (along > r.at - shift) shift += r.size else break
        }
        return along + shift
    }

    class Band(val from: Double, val to: Double, val shift: Double)

    fun bands(rooms: List<Room>, length: Double, sideways: Boolean): List<Band> {
        val out = ArrayList<Band>()
        var from = 0.0
        var shift = 0.0
        for (r in rooms) {
            if (r.sideways != sideways) continue
            val cut = r.at - shift
            if (cut - from > EPS && cut > 0.0) out += Band(maxOf(from, 0.0), minOf(cut, length), shift)
            from = maxOf(from, cut)
            shift += r.size
        }
        if (length - from > EPS) out += Band(maxOf(from, 0.0), length, shift)
        return out.filter { it.to - it.from > EPS }
    }

    fun pieces(rooms: List<Room>, from: Double, to: Double, sideways: Boolean): List<Band> {
        val out = ArrayList<Band>()
        var a = from
        var shift = 0.0
        for (r in rooms) {
            if (r.sideways != sideways) continue
            val cut = r.at - shift
            if (cut >= to) break
            if (cut > a) {
                out += Band(a, cut, shift)
                a = cut
            }
            shift += r.size
        }
        if (to > a) out += Band(a, to, shift)
        return out
    }

    class Tile(val source: Rect, val dx: Double, val dy: Double) {
        val display: Rect get() = source.translate(dx, dy)
    }

    fun tiles(rooms: List<Room>, sourceW: Double, sourceH: Double): List<Tile> {
        val xs = bands(rooms, sourceW, true)
        val ys = bands(rooms, sourceH, false)
        val out = ArrayList<Tile>(xs.size * ys.size)
        for (y in ys) for (x in xs) out += Tile(Rect(x.from, y.from, x.to - x.from, y.to - y.from), x.shift, y.shift)
        return out
    }

    fun paper(cover: Rect, rooms: List<Room>, sourceW: Double, sourceH: Double): List<Rect> {
        val xs = shown(bands(rooms, sourceW, true))
        val ys = shown(bands(rooms, sourceH, false))
        val out = ArrayList<Rect>()
        for ((a, b) in gaps(cover.top, cover.bottom, ys)) out += Rect(cover.left, a, cover.w, b - a)
        for ((a, b) in gaps(cover.left, cover.right, xs)) {
            for ((t, u) in ys) {
                val top = maxOf(t, cover.top)
                val bottom = minOf(u, cover.bottom)
                if (bottom - top > EPS) out += Rect(a, top, b - a, bottom - top)
            }
        }
        return out
    }

    private fun shown(bands: List<Band>): List<Pair<Double, Double>> = bands.map { it.from + it.shift to it.to + it.shift }

    private fun gaps(from: Double, to: Double, taken: List<Pair<Double, Double>>): List<Pair<Double, Double>> {
        val out = ArrayList<Pair<Double, Double>>()
        var at = from
        for ((a, b) in taken) {
            if (a - at > EPS) out += at to minOf(a, to)
            at = maxOf(at, b)
        }
        if (to - at > EPS) out += at to to
        return out.filter { it.second - it.first > EPS }
    }

    fun sourceOf(region: Rect, rooms: List<Room>, sourceW: Double, sourceH: Double): Rect? {
        var out: Rect? = null
        for (t in tiles(rooms, sourceW, sourceH)) {
            val d = t.display
            val l = maxOf(d.left, region.left)
            val top = maxOf(d.top, region.top)
            val r = minOf(d.right, region.right)
            val b = minOf(d.bottom, region.bottom)
            if (r <= l || b <= top) continue
            val s = Rect(l - t.dx, top - t.dy, r - l, b - top)
            out = out?.union(s) ?: s
        }
        return out
    }

    fun drawBanded(r: Renderer, raster: RasterSurface, at: Rect, rooms: List<Room>, sourceW: Double, sourceH: Double) {
        for (t in tiles(rooms, sourceW, sourceH)) {
            if (!t.source.intersects(at)) continue
            r.save()
            r.clipRect(t.display)
            r.translate(t.dx, t.dy)
            r.drawRaster(raster, at)
            r.restore()
        }
    }

    fun turned(rooms: List<Room>, w: Double, h: Double, turns: Int): List<Room> {
        val q = PageTurn.normalize(turns)
        if (q == 0 || rooms.isEmpty()) return rooms
        return sorted(
            rooms.map { r ->
                when (q) {
                    1 -> if (r.sideways) r.copy(sideways = false) else r.copy(at = h - r.end, sideways = true)
                    2 -> if (r.sideways) r.copy(at = w - r.end) else r.copy(at = h - r.end)
                    else -> if (r.sideways) r.copy(at = w - r.end, sideways = false) else r.copy(sideways = true)
                }
            },
        )
    }

    fun scaled(rooms: List<Room>, k: Double): List<Room> = if (k == 1.0) rooms else rooms.map { it.copy(at = it.at * k, size = it.size * k) }

    private fun sorted(rooms: List<Room>): List<Room> = rooms.sortedWith(compareBy<Room>({ it.sideways }, { it.at }))
}

fun Page.sourcePoint(p: Pt, clamp: Boolean = false): Pt? {
    if (rooms.isEmpty()) return p
    if (!clamp && rooms.any { r -> val v = if (r.sideways) p.x else p.y; v > r.at && v < r.end }) return null
    return Pt(Rooms.toSource(rooms, p.x, true), Rooms.toSource(rooms, p.y, false))
}

fun Page.displayPoint(p: Pt): Pt = if (rooms.isEmpty()) p else Pt(Rooms.toDisplay(rooms, p.x, true), Rooms.toDisplay(rooms, p.y, false))

fun Page.displayRects(r: Rect): List<Rect> {
    if (rooms.isEmpty()) return listOf(r)
    val xs = Rooms.pieces(rooms, r.left, r.right, true)
    val ys = Rooms.pieces(rooms, r.top, r.bottom, false)
    val out = ArrayList<Rect>(xs.size * ys.size)
    for (y in ys) for (x in xs) out += Rect(x.from + x.shift, y.from + y.shift, x.to - x.from, y.to - y.from)
    return out
}

fun Page.displayMarkup(m: TextMarkup, pxPerPt: Double): TextMarkup {
    if (rooms.isEmpty()) return m
    val quads = m.quads.flatMap { q ->
        displayRects(Rect.ltrb(q.left * pxPerPt, q.top * pxPerPt, q.right * pxPerPt, q.bottom * pxPerPt)).map { r ->
            com.xnotes.core.pdf.TextQuad((r.left / pxPerPt).toFloat(), (r.top / pxPerPt).toFloat(), (r.right / pxPerPt).toFloat(), (r.bottom / pxPerPt).toFloat(), q.quarter)
        }
    }
    return TextMarkup(m.id, m.type, m.color, m.intensity, quads, m.text, m.note, m.created, m.modified)
}

inline fun Page.paintInBands(r: Renderer, paint: () -> Unit) {
    if (rooms.isEmpty()) return paint()
    for (t in Rooms.tiles(rooms, sourceWidth, sourceHeight)) {
        r.save()
        r.clipRect(t.display)
        r.translate(t.dx, t.dy)
        paint()
        r.restore()
    }
}

val Page.sourceWidth: Double get() = width - Rooms.total(rooms, true)

val Page.sourceHeight: Double get() = height - Rooms.total(rooms, false)
