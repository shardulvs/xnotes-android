package com.xnotes.core.infinite

import com.xnotes.core.audio.AudioPill
import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect
import com.xnotes.core.model.AudioItem
import com.xnotes.core.model.AudioLook
import com.xnotes.core.model.CanvasItem
import com.xnotes.core.model.ConnectorItem
import com.xnotes.core.model.Rgba
import com.xnotes.core.model.ShapeItem
import com.xnotes.core.model.Stroke
import com.xnotes.core.model.TapeItem
import com.xnotes.core.model.TapePattern
import com.xnotes.core.pal.FontSpec
import com.xnotes.core.stroke.RibbonPoints
import com.xnotes.core.tape.TapeGeometry
import com.xnotes.core.tools.Tool

enum class InkPass {
    OPAQUE,

    TRANSLUCENT,

    EVEN_ODD,

    MULTIPLY,

    SCREEN,

    GLOW,
}

class GlowSpec(
    val wideRadius: Double,
    val wideAlpha: Double,
    val tightRadius: Double,
    val tightAlpha: Double,
    val bodyColor: Rgba,
    val coreColor: Rgba,
    val coreScale: Double,
)

class MeshPart(
    val mesh: MeshData,
    val color: Rgba,
    val pass: InkPass,
    val glow: GlowSpec? = null,
    val covers: Boolean = false,
)

class MeshedItem(
    val parts: List<MeshPart>,
    val bounds: Rect,
    val minHalfWidth: Double = 0.0,
) {
    val isEmpty: Boolean get() = parts.isEmpty()
}

object ItemMesher {

    fun mesh(item: CanvasItem, tolerance: Double = StrokeTessellator.DEFAULT_TOLERANCE): MeshedItem? =
        when (item) {
            is Stroke -> meshStroke(item, tolerance)
            is ShapeItem -> meshShape(item, tolerance)
            is ConnectorItem -> meshConnector(item, tolerance)
            is AudioItem -> meshAudio(item, tolerance)
            is TapeItem -> meshTape(item, tolerance)
            else -> null // images carry a texture rather than a colour, and take their own path
        }

    private fun meshTape(item: TapeItem, tolerance: Double): MeshedItem? {
        val s = item.shape
        val parts = ArrayList<MeshPart>(2)
        if (item.peeled) {
            val b = MeshBuilder()
            for (line in s.outline) {
                for (run in MeshBuilder.dashRuns(line.pts, TapeGeometry.DASH_ON, TapeGeometry.DASH_GAP, line.closed)) {
                    b.polylineRibbon(run, TapeGeometry.OUTLINE_WIDTH / 2.0, false, tolerance)
                }
            }
            if (!b.isEmpty) parts.add(MeshPart(b.build(), item.coverColor, InkPass.OPAQUE))
            return if (parts.isEmpty()) null else MeshedItem(parts, item.paintBounds(), TapeGeometry.OUTLINE_WIDTH / 2.0)
        }
        val body = MeshBuilder()
        for (piece in s.body) body.polygon(piece)
        if (!body.isEmpty) parts.add(MeshPart(body.build(), item.coverColor, InkPass.OPAQUE, covers = true))
        if (item.pattern != TapePattern.SOLID) {
            val print = MeshBuilder()
            for (mark in s.pattern(item.pattern)) print.polygon(mark)
            if (!print.isEmpty) parts.add(MeshPart(print.build(), item.printColor, InkPass.OPAQUE))
        }
        return if (parts.isEmpty()) null else MeshedItem(parts, item.paintBounds())
    }

    private fun meshAudio(item: AudioItem, tolerance: Double): MeshedItem {
        val l = AudioPill.layout(item)
        val look = AudioLook.current
        val parts = ArrayList<MeshPart>()
        fun fill(polys: List<List<Pt>>, color: Rgba) {
            val b = MeshBuilder()
            for (p in polys) b.polygon(p)
            if (!b.isEmpty) parts.add(MeshPart(b.build(), color, InkPass.OPAQUE))
        }
        fun text(s: String, font: FontSpec, at: Pt, color: Rgba) {
            if (s.isEmpty()) return
            val width = item.measurer.advances(s, font).sum() + font.pointSize
            val top = at.y - item.measurer.metrics(font).ascent
            ShapeTessellator.textPart(item.measurer.outline(s, font, width), color) { Pt(at.x + it.x, top + it.y) }?.let { parts.add(it) }
        }
        fill(listOf(l.body), look.body)
        MeshBuilder().also {
            it.circle(l.discCenter.x, l.discCenter.y, l.discRadius, tolerance)
            parts.add(MeshPart(it.build(), look.disc, InkPass.OPAQUE))
        }
        fill(l.glyph, look.glyph)
        for ((color, bars) in l.bars.indices.groupBy { AudioPill.barColor(look, l, it) }) fill(bars.map { l.bars[it] }, color)
        text(l.name, l.nameFont, l.nameAt, look.name)
        text(l.time, l.timeFont, l.timeAt, if (l.active) look.timeActive else look.time)
        return MeshedItem(parts, item.paintBounds())
    }

    private fun meshStroke(stroke: Stroke, tolerance: Double): MeshedItem? {
        if (stroke.isEmpty) return null
        if (stroke.tool == Tool.DASHED) return meshDashed(stroke, tolerance)
        val mesh = MeshClip.clip(StrokeTessellator.tessellate(stroke.geometry(), tolerance), stroke.cuts)
        if (mesh.isEmpty) return null
        if (stroke.config.neon && stroke.tool != Tool.HIGHLIGHTER) {
            return neonStroke(stroke, mesh, tolerance)
        }
        val part = MeshPart(mesh, stroke.renderColor, passFor(stroke))
        return MeshedItem(listOf(part), stroke.paintBounds(), narrowestHalfWidth(stroke))
    }

    fun meshRun(
        stroke: Stroke,
        ribbon: RibbonPoints,
        from: Int,
        count: Int,
        dashPhase: Double,
        tolerance: Double = StrokeTessellator.DEFAULT_TOLERANCE,
    ): MeshPart? {
        if (count <= 0) return null
        val mesh = if (stroke.tool == Tool.DASHED) {
            StrokeTessellator.tessellateDashed(
                ribbon, from, count,
                stroke.config.dashLength, stroke.config.dashGap, stroke.config.baseWidth / 2.0,
                dashPhase, tolerance,
            )
        } else {
            StrokeTessellator.tessellate(ribbon, from, count, tolerance)
        }.let { MeshClip.clip(it, stroke.cuts) }
        if (mesh.isEmpty) return null
        return MeshPart(mesh, stroke.renderColor, passFor(stroke))
    }

    private fun meshDashed(stroke: Stroke, tolerance: Double): MeshedItem? {
        val half = stroke.config.baseWidth / 2.0
        val mesh = MeshClip.clip(
            StrokeTessellator.tessellateDashed(
                stroke.geometry(),
                stroke.config.dashLength,
                stroke.config.dashGap,
                half,
                tolerance,
            ),
            stroke.cuts,
        )
        if (mesh.isEmpty) return null
        return MeshedItem(listOf(MeshPart(mesh, stroke.renderColor, passFor(stroke))), stroke.bounds(), half)
    }

    private fun neonStroke(stroke: Stroke, ribbon: MeshData, tolerance: Double): MeshedItem {
        val strength = stroke.config.neonStrength.coerceIn(0.0, 1.0)
        val body = stroke.renderColor.withAlpha(255)
        val wideRadius = stroke.neonGlowRadius()
        val tightRadius = (
            stroke.config.baseWidth *
                (Stroke.NEON_BLOOM_TIGHT_FACTOR_MIN + Stroke.NEON_BLOOM_TIGHT_FACTOR_SPAN * strength)
            ).coerceAtLeast(Stroke.NEON_BLOOM_TIGHT_MIN)
        val glow = GlowSpec(
            wideRadius = wideRadius,
            wideAlpha = Stroke.NEON_BLOOM_WIDE_ALPHA_MIN + Stroke.NEON_BLOOM_WIDE_ALPHA_SPAN * strength,
            tightRadius = tightRadius,
            tightAlpha = Stroke.NEON_BLOOM_TIGHT_ALPHA_MIN + Stroke.NEON_BLOOM_TIGHT_ALPHA_SPAN * strength,
            bodyColor = Stroke.lighten(body, Stroke.NEON_BODY_LIGHTEN),
            coreColor = Rgba(255, 255, 255, 255),
            coreScale = Stroke.NEON_CORE_FRAC,
        )
        return MeshedItem(
            listOf(MeshPart(ribbon, body, InkPass.GLOW, glow)),
            stroke.paintBounds(),
            narrowestHalfWidth(stroke) * Stroke.NEON_CORE_FRAC,
        )
    }

    private fun narrowestHalfWidth(stroke: Stroke): Double {
        val widths = stroke.geometry().halfWidths
        if (widths.isEmpty()) return 0.0
        var min = Double.MAX_VALUE
        for (w in widths) if (w > 0f && w < min) min = w.toDouble()
        return if (min == Double.MAX_VALUE) 0.0 else min
    }

    private fun meshShape(shape: ShapeItem, tolerance: Double): MeshedItem? {
        val parts = ShapeTessellator.tessellate(shape, tolerance) + listOfNotNull(ShapeTessellator.labelPart(shape))
        if (parts.isEmpty()) return null
        // Drawn text has no line to fade when it thins out on screen.
        val half = if (shape.shape == com.xnotes.core.shapes.ShapeKind.GLYPHS) 0.0 else shape.strokeWidth / 2.0
        return MeshedItem(parts, shape.paintBounds(), half)
    }

    private fun meshConnector(connector: ConnectorItem, tolerance: Double): MeshedItem? {
        val parts = ShapeTessellator.tessellate(connector, tolerance) + listOfNotNull(ShapeTessellator.labelPart(connector))
        if (parts.isEmpty()) return null
        return MeshedItem(parts, connector.paintBounds(), connector.strokeWidth / 2.0)
    }

    fun passFor(stroke: Stroke): InkPass = when {
        stroke.tool == Tool.HIGHLIGHTER ->
            if (stroke.config.highlighterInverse) InkPass.SCREEN else InkPass.MULTIPLY
        stroke.renderColor.a >= 255 -> InkPass.OPAQUE
        else -> InkPass.TRANSLUCENT
    }

    fun multiplyColor(c: Rgba, alpha: Double): Rgba {
        val f = alpha.coerceIn(0.0, 1.0)
        return Rgba(
            (255 - (255 - c.r) * f).toInt().coerceIn(0, 255),
            (255 - (255 - c.g) * f).toInt().coerceIn(0, 255),
            (255 - (255 - c.b) * f).toInt().coerceIn(0, 255),
            255,
        )
    }

    fun screenColor(c: Rgba, alpha: Double): Rgba {
        val f = alpha.coerceIn(0.0, 1.0)
        return Rgba(
            (c.r * f).toInt().coerceIn(0, 255),
            (c.g * f).toInt().coerceIn(0, 255),
            (c.b * f).toInt().coerceIn(0, 255),
            255,
        )
    }
}
