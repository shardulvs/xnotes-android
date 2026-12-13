package com.xnotes.core.pdf

import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect
import com.xnotes.core.model.MarkupType
import com.xnotes.core.model.TextMarkup

class MarkupAnnotation(
    val quadPoints: FloatArray,
    val rect: Rect,
    val content: String,
) {
    companion object {
        const val GS = "GS0"

        fun of(m: TextMarkup, toUser: (Double, Double) -> Pt): MarkupAnnotation? {
            if (m.quads.isEmpty()) return null
            val user = { p: Pt -> toUser(p.x, p.y) }
            val quadPoints = FloatArray(8 * m.quads.size)
            var k = 0
            for (q in m.quads) {
                for (p in MarkupPainter.corners(q).map(user)) {
                    quadPoints[k++] = p.x.toFloat()
                    quadPoints[k++] = p.y.toFloat()
                }
            }
            val sb = StringBuilder()
            fun point(p: Pt, op: String) {
                PdfNumbers.append(sb, p.x)
                sb.append(' ')
                PdfNumbers.append(sb, p.y)
                sb.append(' ').append(op).append('\n')
            }
            fun color(op: String) {
                for (v in intArrayOf(m.color.r, m.color.g, m.color.b)) {
                    PdfNumbers.append(sb, v / 255.0)
                    sb.append(' ')
                }
                sb.append(op).append('\n')
            }
            var shown: Rect? = null
            fun shows(r: Rect) {
                shown = shown?.union(r) ?: r
            }
            if (m.type == MarkupType.HIGHLIGHT) {
                sb.append("q\n/").append(GS).append(" gs\n")
                color("rg")
                for (q in m.quads) {
                    val (ul, ur, ll, lr) = MarkupPainter.corners(q).map(user)
                    point(ul, "m")
                    point(ur, "l")
                    point(lr, "l")
                    point(ll, "l")
                    sb.append("h\n")
                    shows(quadRect(q))
                }
                sb.append("f\nQ\n")
            } else {
                color("RG")
                sb.append("1 J\n1 j\n")
                for (q in m.quads) {
                    val line = MarkupPainter.lineOf(m.type, q)
                    if (line.size < 2) continue
                    val w = MarkupPainter.thickness(q)
                    PdfNumbers.append(sb, w)
                    sb.append(" w\n")
                    point(user(line[0]), "m")
                    for (i in 1 until line.size) point(user(line[i]), "l")
                    sb.append("S\n")
                    // Round caps reach half the width past the line's ends.
                    shows(quadRect(q).outset(w / 2))
                }
            }
            val d = shown ?: return null
            val rect = Rect.bounding(listOf(Pt(d.left, d.top), Pt(d.right, d.top), Pt(d.left, d.bottom), Pt(d.right, d.bottom)).map(user))
            return MarkupAnnotation(quadPoints, rect, sb.toString())
        }

        private fun quadRect(q: TextQuad): Rect =
            Rect.ltrb(q.left.toDouble(), q.top.toDouble(), q.right.toDouble(), q.bottom.toDouble())
    }
}
