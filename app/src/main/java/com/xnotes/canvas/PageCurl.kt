package com.xnotes.canvas

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A page turning over like paper: the sheet rolls round a cylinder that runs from its free edge to its
 * binding, lit and shadowed, with its back showing. Drawn with bitmap meshes, so plain Canvas does it on
 * any API level. Notes and PDFs feed it from [CanvasView], read-only files from the reader's WebView.
 */
class PageCurl {
    /** What the screen shows on one side of the turn: a [bitmap] of the viewport and where its [pages] sit on it, left to right. */
    class View(val bitmap: Bitmap, val pages: List<RectF>)

    private val vertsFront = FloatArray(COUNT * 2)
    private val vertsBack = FloatArray(COUNT * 2)
    private val shadeFront = IntArray(COUNT)
    private val shadeBack = IntArray(COUNT)
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val shadowPaint = Paint()
    private val pixel = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
    private val crops = HashMap<Any, Pair<Int, Bitmap>>()

    /**
     * Draw [old] turning into [new] at [progress] (0 = [old] at rest, 1 = [new] at rest). [forward] turns to
     * the next spread. [grab] is where along the free edge the sheet is held (0 top, 1 bottom) and [lift]
     * how far the finger moved up or down since, as a share of the sheet's height. [paper] backs a sheet
     * whose back is not another page. Until [new] is caught, [old] lies still: a stand-in would flash.
     */
    fun draw(
        canvas: Canvas,
        old: View,
        new: View?,
        forward: Boolean,
        progress: Float,
        grab: Float,
        lift: Float,
        paper: Int,
    ) {
        val p = progress.coerceIn(0f, 1f)
        if (new == null) return canvas.drawBitmap(old.bitmap, 0f, 0f, null)
        if (p >= 0.999f) return canvas.drawBitmap(new.bitmap, 0f, 0f, null)
        // A book turn needs both spreads the same size and place; any other pair curls as one sheet.
        val spine = old.pages.size == 2 && new.pages.size == 2 && (0..1).all { same(old.pages[it], new.pages[it]) }
        if (spine) {
            canvas.drawBitmap(new.bitmap, 0f, 0f, null)
            val stays = if (forward) old.pages[0] else old.pages[1]
            drawPart(canvas, old.bitmap, stays)
            val sheet = if (forward) old.pages[1] else old.pages[0]
            val back = if (forward) new.pages[0] else new.pages[1]
            val under = if (forward) new.pages[1] else new.pages[0]
            curl(canvas, crop(old.bitmap, sheet), sheet, crop(new.bitmap, back), true, !forward, p, grab, lift, paper, null, under)
            return
        }
        val oldSheet = union(old.pages) ?: RectF(0f, 0f, old.bitmap.width.toFloat(), old.bitmap.height.toFloat())
        if (forward) {
            canvas.drawBitmap(new.bitmap, 0f, 0f, null)
            curl(canvas, crop(old.bitmap, oldSheet), oldSheet, null, false, false, p, grab, lift, paper, oldSheet, union(new.pages) ?: oldSheet)
        } else {
            // Back a spread: the page before comes down over this one from the left.
            canvas.drawBitmap(old.bitmap, 0f, 0f, null)
            val sheet = union(new.pages) ?: RectF(0f, 0f, new.bitmap.width.toFloat(), new.bitmap.height.toFloat())
            curl(canvas, crop(new.bitmap, sheet), sheet, null, false, false, 1f - p, grab, lift, paper, sheet, oldSheet)
        }
    }

    /** Drop the copies of page areas kept between frames. */
    fun release() = crops.clear()

    private fun drawPart(canvas: Canvas, bitmap: Bitmap, area: RectF) {
        val src = Rect(area.left.toInt(), area.top.toInt(), area.right.toInt(), area.bottom.toInt())
        canvas.drawBitmap(bitmap, src, RectF(src), null)
    }

    /** [area] of [bitmap] as a bitmap of its own, kept while [bitmap] does not change. */
    private fun crop(bitmap: Bitmap, area: RectF): Bitmap {
        val l = area.left.toInt().coerceIn(0, bitmap.width - 1)
        val t = area.top.toInt().coerceIn(0, bitmap.height - 1)
        val r = area.right.toInt().coerceIn(l + 1, bitmap.width)
        val b = area.bottom.toInt().coerceIn(t + 1, bitmap.height)
        val key = listOf(System.identityHashCode(bitmap), l, t, r, b)
        crops[key]?.let { (gen, bmp) -> if (gen == bitmap.generationId) return bmp }
        if (crops.size > 8) crops.clear()
        val bmp = Bitmap.createBitmap(bitmap, l, t, r - l, b - t)
        crops[key] = bitmap.generationId to bmp
        return bmp
    }

    /**
     * Roll [front] (drawn at [sheet]) at [p]: 0 flat, 1 laid over onto the binding side. The binding is the
     * sheet's left edge, or its right with [mirror]. [back] is the page on its reverse, mirrored as it is
     * read once turned with [backReads]; null shows [front] faintly through [paper]. [clip] keeps the sheet
     * from passing its binding; [under] is the page its shadow falls on.
     */
    private fun curl(
        canvas: Canvas,
        front: Bitmap,
        sheet: RectF,
        back: Bitmap?,
        backReads: Boolean,
        mirror: Boolean,
        p: Float,
        grab: Float,
        lift: Float,
        paper: Int,
        clip: RectF?,
        under: RectF?,
    ) {
        if (p >= 0.999f) return
        val w = sheet.width().toDouble()
        val h = sheet.height().toDouble()
        if (w < 2 || h < 2) return
        val g = Geometry(w, h, p.toDouble(), grab.toDouble(), lift.toDouble())
        val light = if (mirror) LIGHT_X_MIRRORED else LIGHT_X
        for (j in 0..ROWS) for (i in 0..COLS) {
            val k = j * (COLS + 1) + i
            val v = h * j / ROWS
            val uFront = w * i / COLS
            g.place(if (mirror) w - uFront else uFront, v, front = true, light)
            put(vertsFront, shadeFront, k, sheet, mirror, g)
            val uBack = w * (if (backReads) COLS - i else i) / COLS
            g.place(if (mirror) w - uBack else uBack, v, front = false, light)
            put(vertsBack, shadeBack, k, sheet, mirror, g)
        }
        canvas.save()
        clip?.let { canvas.clipRect(it.left, 0f, it.right, canvas.height.toFloat()) }
        under?.let { drawUnderShadow(canvas, g, sheet, mirror, it) }
        paint.alpha = 255
        canvas.drawBitmapMesh(front, COLS, ROWS, vertsFront, 0, shadeFront, 0, paint)
        // The rolled-over part floats a little above the page: a soft shadow just beside it.
        val fall = (g.r * 0.5).toFloat().coerceAtMost(14f)
        if (fall > 0.5f) {
            pixel.eraseColor(Color.BLACK)
            for (step in 1..2) {
                canvas.save()
                canvas.translate((if (mirror) -1 else 1) * fall * step * 0.5f, fall * step * 0.35f)
                paint.alpha = (34 * sqrt(sin(PI * p))).toInt()
                canvas.drawBitmapMesh(pixel, COLS, ROWS, vertsBack, 0, null, 0, paint)
                canvas.restore()
            }
        }
        if (back != null) {
            paint.alpha = 255
            canvas.drawBitmapMesh(back, COLS, ROWS, vertsBack, 0, shadeBack, 0, paint)
        } else {
            pixel.eraseColor(paper or 0xff000000.toInt())
            paint.alpha = 255
            canvas.drawBitmapMesh(pixel, COLS, ROWS, vertsBack, 0, shadeBack, 0, paint)
            paint.alpha = SHOW_THROUGH
            canvas.drawBitmapMesh(front, COLS, ROWS, vertsBack, 0, null, 0, paint)
        }
        canvas.restore()
    }

    private fun put(verts: FloatArray, shades: IntArray, k: Int, sheet: RectF, mirror: Boolean, g: Geometry) {
        verts[k * 2] = (if (mirror) sheet.right - g.x else sheet.left + g.x).toFloat()
        verts[k * 2 + 1] = (sheet.top + g.y).toFloat()
        val s = (g.shade * 255).toInt().coerceIn(0, 255)
        shades[k] = Color.rgb(s, s, s)
    }

    /** The shadow the rolling sheet throws on the page it uncovers, fading out from the roll's outer edge. */
    private fun drawUnderShadow(canvas: Canvas, g: Geometry, sheet: RectF, mirror: Boolean, under: RectF) {
        val strength = sqrt(sin(PI * g.p)).toFloat()
        if (strength < 0.01f || g.r < 0.5) return
        val m = Matrix().apply {
            if (mirror) { setScale(-1f, 1f); postTranslate(sheet.right, sheet.top) } else setTranslate(sheet.left, sheet.top)
        }
        // A clear first stop a pixel before the roll, so CLAMP never darkens the side the sheet still covers.
        val start = g.r - 1
        val reach = g.r * 2.2 + g.w * 0.04
        val from = floatArrayOf((g.ax + g.nx * start).toFloat(), (g.ay + g.ny * start).toFloat())
        val to = floatArrayOf((g.ax + g.nx * (g.r + reach)).toFloat(), (g.ay + g.ny * (g.r + reach)).toFloat())
        m.mapPoints(from)
        m.mapPoints(to)
        val edge = (1 / (reach + 1)).toFloat()
        shadowPaint.shader = LinearGradient(
            from[0], from[1], to[0], to[1],
            intArrayOf(0, Color.argb((110 * strength).toInt(), 0, 0, 0), Color.argb((30 * strength).toInt(), 0, 0, 0), 0),
            floatArrayOf(0f, edge, edge + 0.3f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.save()
        canvas.clipRect(under)
        canvas.drawRect(under, shadowPaint)
        canvas.restore()
        shadowPaint.shader = null
    }

    /**
     * The roll for a sheet [w] by [h] at [p], in the sheet's own frame: binding at u = 0, free edge at u = w.
     * The roll's axis lies across the sheet at [ax], [ay] with its normal [nx], [ny] pointing to the free edge.
     */
    internal class Geometry(val w: Double, val h: Double, val p: Double, grab: Double, lift: Double) {
        val r = w * max(0.004, 0.11 * sin(PI * p))
        val nx: Double
        val ny: Double
        val ax: Double
        val ay = grab.coerceIn(0.0, 1.0) * h
        private val eye = 3.5 * max(w, h)
        var x = 0.0
        var y = 0.0
        var shade = 1.0

        init {
            // The free edge travels from u = w to u = -w; the axis sits where the sheet past it, laid
            // over, puts that edge.
            val edge = w - 2 * w * p
            val a = (edge + w - PI * r) / 2
            ax = a
            var phi = ((grab - 0.5) * 0.8 + lift * 1.1).coerceIn(-0.6, 0.6) * sqrt(sin(PI * p))
            // The binding never lifts: the axis may not cross it inside the sheet.
            val reach = max(ay, h - ay)
            val most = if (a <= 0) 0.0 else atan(a / reach)
            phi = phi.coerceIn(-most, most)
            nx = cos(phi)
            ny = sin(phi)
        }

        /** Put the sheet's point ([u], [v]) where the roll carries it, seen from above, with its [shade]. */
        fun place(u: Double, v: Double, front: Boolean, lightX: Double) {
            val ru = u - ax
            val rv = v - ay
            val t = -ru * ny + rv * nx
            val quarter = PI * r / 2
            // The front shows up to the top of the roll, the back from there on; each mesh pins what the
            // other shows to that line, so it folds away to nothing.
            val d = (ru * nx + rv * ny).let { if (front) min(it, quarter) else max(it, quarter) }
            val along: Double
            val z: Double
            val theta: Double
            when {
                d <= 0 -> { along = d; z = 0.0; theta = 0.0 }
                d < PI * r -> { theta = d / r; along = r * sin(theta); z = r * (1 - cos(theta)) }
                else -> { theta = PI; along = PI * r - d; z = 2 * r }
            }
            val px = ax + along * nx - t * ny
            val py = ay + along * ny + t * nx
            val k = eye / (eye - z)
            x = w / 2 + (px - w / 2) * k
            y = h / 2 + (py - h / 2) * k
            // Lit from the upper left; the back faces the other way.
            val sign = if (front) 1.0 else -1.0
            val nxy = -sin(theta) * sign
            val nz = cos(theta) * sign
            val dot = nxy * (nx * lightX + ny * LIGHT_Y) + nz * LIGHT_Z
            val flat = AMBIENT + DIFFUSE * LIGHT_Z
            shade = ((AMBIENT + DIFFUSE * max(0.0, dot)) / flat).coerceIn(0.45, 1.0) * if (front) 1.0 else 0.94
        }
    }

    private companion object {
        const val COLS = 24
        const val ROWS = 32
        const val COUNT = (COLS + 1) * (ROWS + 1)
        const val SHOW_THROUGH = 46
        const val AMBIENT = 0.55
        const val DIFFUSE = 0.45
        const val LIGHT_X = -0.34
        const val LIGHT_X_MIRRORED = 0.34
        const val LIGHT_Y = -0.42
        val LIGHT_Z = sqrt(1 - LIGHT_X * LIGHT_X - LIGHT_Y * LIGHT_Y)

        fun same(a: RectF, b: RectF) =
            abs(a.left - b.left) < 3 && abs(a.top - b.top) < 3 && abs(a.right - b.right) < 3 && abs(a.bottom - b.bottom) < 3

        fun union(rects: List<RectF>): RectF? = rects.fold(null as RectF?) { acc, r -> acc?.apply { union(r) } ?: RectF(r) }
    }
}
