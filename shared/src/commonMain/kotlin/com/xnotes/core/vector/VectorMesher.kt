package com.xnotes.core.vector

import com.xnotes.core.geometry.Flip
import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect
import com.xnotes.core.infinite.InkPass
import com.xnotes.core.infinite.MeshBuilder
import com.xnotes.core.infinite.MeshPart
import com.xnotes.core.model.Rgba
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

object VectorMesher {

    fun mesh(
        scene: VectorScene,
        rect: Rect,
        orientation: Int = 0,
        angle: Double = 0.0,
        tolerance: Double,
        flip: Flip = Flip.NONE,
    ): List<MeshPart> {
        if (scene.isEmpty || rect.w <= 0.0 || rect.h <= 0.0) return emptyList()
        val place = placement(scene, rect, orientation, angle, flip)
        val scale = place.lengthScale()
        val parts = ArrayList<MeshPart>()
        var vertices = 0
        for (path in scene.paths) {
            val clip = path.clip?.let { clipQuad(it, place) }
            if (clip != null && clip.isEmpty()) continue // a clip that hides everything
            val rings = ArrayList<List<Pt>>(path.contours.size)
            val lines = ArrayList<Flat>(path.contours.size)
            for (contour in path.contours) {
                val moved = transform(contour, place)
                val pts = PathFlattener.flatten(moved, tolerance)
                if (pts.size < 2) continue
                if (clip == null) {
                    lines.add(Flat(pts, moved.closed))
                    // An open subpath still fills as if closed, which is what the spec says.
                    if (pts.size >= 3) rings.add(pts)
                } else {
                    // A clipped stroke is cut down its centreline, so it can overhang the clip by
                    // up to half its own width. A clipped fill is exact.
                    for (run in PolygonClip.polyline(pts, moved.closed, clip)) lines.add(Flat(run, false))
                    if (pts.size >= 3) PolygonClip.polygon(pts, clip).takeIf { it.size >= 3 }?.let(rings::add)
                }
            }
            if (lines.isEmpty() && rings.isEmpty()) continue
            path.fill?.let { fillPart(rings, it, path) }?.let {
                parts.add(it)
                vertices += it.mesh.vertexCount
            }
            path.stroke?.let { strokePart(lines, it, path, scale, tolerance) }?.let {
                parts.add(it)
                vertices += it.mesh.vertexCount
            }
            if (vertices >= MAX_VERTICES) break
        }
        return parts
    }

    private class Flat(val points: List<Pt>, val closed: Boolean)

    private fun clipQuad(clip: Rect, place: Affine): List<Pt> {
        if (clip.w <= 0.0 || clip.h <= 0.0) return emptyList()
        return PolygonClip.wound(
            listOf(
                place.map(Pt(clip.left, clip.top)),
                place.map(Pt(clip.right, clip.top)),
                place.map(Pt(clip.right, clip.bottom)),
                place.map(Pt(clip.left, clip.bottom)),
            ),
        )
    }

    private fun placement(scene: VectorScene, rect: Rect, orientation: Int, angle: Double, flip: Flip): Affine {
        val turns = ((orientation % 360) + 360) % 360
        val turned = turns == 90 || turns == 270
        val boxW = if (turned) rect.h else rect.w
        val boxH = if (turned) rect.w else rect.h
        fun turn(theta: Double) = Affine(cos(theta), sin(theta), -sin(theta), cos(theta))
        return Affine.translate(rect.centerX, rect.centerY)
            .times(turn(angle))
            .times(Affine.scale(if (flip.x) -1.0 else 1.0, if (flip.y) -1.0 else 1.0))
            .times(turn(turns * PI / 180.0))
            .times(Affine.translate(-boxW / 2.0, -boxH / 2.0))
            .times(Affine.scale(boxW / scene.width, boxH / scene.height))
    }

    private fun transform(c: VectorContour, m: Affine): VectorContour = VectorContour(
        m.map(c.start),
        c.segments.map { seg ->
            when (seg) {
                is VectorSeg.Line -> VectorSeg.Line(m.map(seg.end))
                is VectorSeg.Cubic -> VectorSeg.Cubic(m.map(seg.c1), m.map(seg.c2), m.map(seg.end))
            }
        },
        c.closed,
    )

    private fun fillPart(rings: List<List<Pt>>, paint: VectorPaint, path: VectorPath): MeshPart? {
        if (rings.isEmpty()) return null
        val ramp = GradientRamp.of(paint)
        val color = ramp?.average() ?: solid(paint) ?: return null
        if (color.a <= 0) return null
        val mesh = Triangulator.triangulate(rings, path.fillRule)
        if (mesh != null) {
            val data = if (ramp != null) {
                GradientFill.refine(mesh, ramp)
            } else {
                val mb = MeshBuilder(mesh.points.size, mesh.indices.size)
                for (p in mesh.points) mb.vertex(p.x, p.y)
                var i = 0
                while (i < mesh.indices.size) {
                    mb.triangle(mesh.indices[i], mesh.indices[i + 1], mesh.indices[i + 2])
                    i += 3
                }
                if (mb.isEmpty) return null
                mb.build()
            }
            if (data.isEmpty) return null
            // Ear clipping tiles the fill rather than overlapping it, so even a translucent one can
            // go straight into the batched draw with its alpha in the vertices. That is worth
            // having: a diagram full of soft fills would otherwise cost two calls apiece.
            return MeshPart(data, color, InkPass.OPAQUE)
        }
        // The stencil cover is one flat colour, so an outline too tangled to triangulate loses its
        // ramp and takes the average. Nothing real hits both at once.
        val mb = MeshBuilder(64, 96)
        val pivot = mb.vertex(rings[0][0].x, rings[0][0].y)
        for (ring in rings) {
            var prev = mb.vertex(ring[0].x, ring[0].y)
            val first = prev
            for (k in 1 until ring.size) {
                val v = mb.vertex(ring[k].x, ring[k].y)
                mb.triangle(pivot, prev, v)
                prev = v
            }
            mb.triangle(pivot, prev, first)
        }
        if (mb.isEmpty) return null
        return MeshPart(mb.build(), color, InkPass.EVEN_ODD)
    }

    private fun strokePart(
        lines: List<Flat>,
        paint: VectorPaint,
        path: VectorPath,
        scale: Double,
        tolerance: Double,
    ): MeshPart? {
        val ramp = GradientRamp.of(paint)
        val color = ramp?.average() ?: solid(paint) ?: return null
        if (color.a <= 0) return null
        val halfWidth = path.strokeWidth * scale / 2.0
        if (halfWidth <= 0.0) return null
        val mb = MeshBuilder(128, 192)
        val dash = path.dash?.map { it * scale }?.toDoubleArray()?.takeIf { it.sum() > 1e-9 }
        for (line in lines) {
            if (dash == null) {
                StrokeOutliner.outline(
                    mb, line.points, line.closed, halfWidth,
                    path.cap, path.join, path.miterLimit, tolerance,
                )
                continue
            }
            for (run in StrokeOutliner.dash(line.points, line.closed, dash, path.dashOffset * scale)) {
                StrokeOutliner.outline(
                    mb, run, false, halfWidth,
                    path.cap, path.join, path.miterLimit, tolerance,
                )
            }
        }
        if (mb.isEmpty) return null
        val data = mb.build()
        // A gradient has to be per-vertex colour, which rules out the single-colour cover. The
        // ribbon's vertices already track the path closely, so the ramp resolves without refining.
        if (ramp != null) return MeshPart(GradientFill.color(data, ramp), color, InkPass.OPAQUE)
        // A stroke overlaps itself at every join and cap, so a translucent one has to accumulate
        // opaquely and take its alpha back once, the way translucent ink already does.
        return MeshPart(data, color, if (color.a >= 255) InkPass.OPAQUE else InkPass.TRANSLUCENT)
    }

    private fun solid(paint: VectorPaint): Rgba? = (paint as? VectorPaint.Solid)?.color?.takeIf { it.a > 0 }

    const val MAX_VERTICES = 800_000
}
