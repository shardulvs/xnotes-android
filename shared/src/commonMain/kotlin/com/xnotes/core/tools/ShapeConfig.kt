package com.xnotes.core.tools

import com.xnotes.core.geometry.Flip
import com.xnotes.core.geometry.Pt
import com.xnotes.core.model.ConnectorEnd
import com.xnotes.core.model.ConnectorItem
import com.xnotes.core.model.Rgba
import com.xnotes.core.model.ShapeItem
import com.xnotes.core.shapes.ConnectorPreset
import com.xnotes.core.shapes.ConnectorPresets
import com.xnotes.core.shapes.Head
import com.xnotes.core.shapes.ShapeKind
import com.xnotes.core.shapes.ShapePreset
import com.xnotes.core.shapes.ShapePresets

data class ShapeConfig(
    val preset: String = "rectangle",
    val strokeWidth: Double = 3.0,
    val fill: Boolean = false,
    val fillAlpha: Double = FILL_ALPHA,
    val fillColor: Rgba? = null,
    val neon: Boolean = false,
    val neonStrength: Double = 0.6,
    val dashed: Boolean = false,
    val dashLength: Double = 10.0,
    val dashGap: Double = 8.0,
    val perfect: Boolean = false,
    val fromCentre: Boolean = false,
    val n: Int = 0,
    val headStart: Head = Head.NONE,
    val headEnd: Head = Head.NONE,
    val shapePage: Int = 0,
    val connectorPage: Int = 0,
) {
    val connector: ConnectorPreset? get() = ConnectorPresets.byKey(preset)

    val chip: ShapePreset get() = ShapePresets.byKey(preset) ?: ShapePresets.forKind(ShapeKind.RECTANGLE)

    val shape: ShapeKind get() = chip.kind

    val count: Int get() = if (n > 0 && chip.counted) n else chip.n

    fun choose(chip: ShapePreset): ShapeConfig =
        copy(preset = chip.key, n = 0, headStart = chip.headStart, headEnd = chip.headEnd)

    fun choose(chip: ConnectorPreset): ShapeConfig =
        copy(preset = chip.key, n = 0, headStart = chip.headStart, headEnd = chip.headEnd, dashed = chip.dashed ?: dashed)

    fun startConnector(from: ConnectorEnd, outline: Rgba, width: Double): ConnectorItem? {
        val chip = connector ?: return null
        return ConnectorItem(chip.routing, from, ConnectorEnd(from.at), outline, width, headStart, headEnd, dashed, dashLength, dashGap, neon, neonStrength)
    }

    fun fillFor(kind: ShapeKind, outline: Rgba): Rgba? =
        if (fill && kind.isClosed) (fillColor ?: outline).scaleAlpha(fillAlpha) else null

    fun startShape(at: Pt, outline: Rgba, width: Double): ShapeItem {
        val kind = chip.kind
        return ShapeItem(
            kind, at, at, outline, width, fillFor(kind, outline), neon, neonStrength,
            dashed = dashed, dashLength = dashLength, dashGap = dashGap,
            adj = chip.adj.copyOf(), n = count,
            headStart = if (kind.isOpen) headStart else Head.NONE,
            headEnd = if (kind.isOpen) headEnd else Head.NONE,
        )
    }

    fun followDrag(shape: ShapeItem) {
        shape.flip = chip.dragFlips.and(Flip.of(shape.end.x < shape.start.x, shape.end.y < shape.start.y))
    }

    val placesCorners: Boolean get() = preset == ShapePresets.FREE_POLYGON

    fun placedShape(points: List<Pt>, closed: Boolean, outline: Rgba, width: Double): ShapeItem {
        val kind = if (closed) ShapeKind.POLYGON else ShapeKind.POLYLINE
        return ShapeItem.poly(kind, points, outline, width, fillFor(kind, outline), neon, neonStrength, dashed, dashLength, dashGap)
            .also {
                if (!closed) {
                    it.headStart = headStart
                    it.headEnd = headEnd
                }
            }
    }

    companion object {
        const val FILL_ALPHA = 0.25

        const val FILL_ALPHA_MIN = 0.05
        const val FILL_ALPHA_MAX = 1.0
    }
}
