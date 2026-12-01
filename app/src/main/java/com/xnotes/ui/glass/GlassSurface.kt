package com.xnotes.ui.glass

import android.graphics.BlurMaskFilter
import android.graphics.Shader
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.xnotes.core.glass.GlassTuning
import com.xnotes.ui.theme.LocalPalette
import kotlin.math.ceil
import kotlin.math.min

/** Which sides of a glass surface have a rim: a band docked on an edge has one only toward the page. */
@Immutable
data class GlassSides(val left: Boolean = true, val top: Boolean = true, val right: Boolean = true, val bottom: Boolean = true) {
    companion object {
        val ALL = GlassSides()

        /** A rim on [side] alone, the side of a docked band that faces the page. */
        fun only(side: com.xnotes.settings.ToolbarPosition) = GlassSides(
            left = side == com.xnotes.settings.ToolbarPosition.LEFT,
            top = side == com.xnotes.settings.ToolbarPosition.TOP,
            right = side == com.xnotes.settings.ToolbarPosition.RIGHT,
            bottom = side == com.xnotes.settings.ToolbarPosition.BOTTOM,
        )
    }
}

/** The tint dark glass lays over what it shows. */
private val DARK_TINT = Color(0xFF1A1820)

/** How far a side without a rim is pushed out of the shader's box. */
private const val FAR = 100_000f

/**
 * Draws this as glass in [shape]: the pane's backdrop under it blurred, bent along its rim and
 * tinted, its rim lit, a soft shadow outside it when [lifted], then the content. [sheet] is the
 * frostier glass of menus and panels, which hold text. With no backdrop to show (glass over the
 * desk) it is the tint and rim alone. Only call it where [GlassLook.shown].
 */
@Composable
internal fun Modifier.glass(
    shape: Shape,
    sheet: Boolean = false,
    sides: GlassSides = GlassSides.ALL,
    lifted: Boolean = true,
): Modifier {
    val look = LocalGlassLook.current
    val backdrop = reachableBackdrop()
    val dark = LocalPalette.current.isDark
    val tuning = remember(look.intensity, dark) { GlassTuning.at(look.level.toDouble(), dark) }
    val layer = rememberGraphicsLayer()
    val place = remember { GlassPlace() }
    val shadow = remember(dark) {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.Black.copy(alpha = if (dark) 0.55f else 0.16f).toArgb()
        }
    }
    val tint = if (dark) DARK_TINT else Color.White
    val hairline = if (dark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.08f)
    return this
        .then(if (lifted) Modifier.drawBehind { drawGlassShadow(shape, shadow) } else Modifier)
        .onGloballyPositioned {
            place.coords = it
            place.moved++
        }
        .drawWithContent {
            // Read so the glass redraws aligned whenever it or its backdrop moves.
            @Suppress("UNUSED_VARIABLE") val moves = place.moved + (backdrop?.moved ?: 0)
            val outline = shape.createOutline(size, layoutDirection, this)
            val path = Path().apply { addOutline(outline) }
            val src = backdrop?.coords?.takeIf { it.isAttached }
            val me = place.coords?.takeIf { it.isAttached }
            val matching = if (sheet) tuning.sheetTintMatching else tuning.tintMatching
            val contrasting = if (sheet) tuning.sheetTintContrasting else tuning.tintContrasting
            val seen = backdrop != null && src != null && me != null && size.width >= 1f && size.height >= 1f
            if (seen) {
                val at = src!!.localPositionOf(me!!, Offset.Zero)
                layer.renderEffect = place.effect(size, outline, sides, sheet, tuning, dark, this)
                layer.record(IntSize(ceil(size.width).toInt(), ceil(size.height).toInt())) {
                    translate(-at.x, -at.y) { drawLayer(backdrop!!.layer) }
                }
                clipPath(path) { drawLayer(layer) }
                // Without the shader the tint cannot follow what is under it, so it takes the middle.
                if (!glassShaded) drawPath(path, tint.copy(alpha = (matching + contrasting) / 2))
            } else {
                drawPath(path, tint.copy(alpha = matching))
            }
            if (!seen || !glassShaded) drawRim(path, dark, tuning.rim)
            drawEdges(path, sides, hairline)
            drawContent()
        }
}

/** A hairline round the glass, or along only the sides with a rim, so a band's screen edges stay bare. */
private fun DrawScope.drawEdges(path: Path, sides: GlassSides, color: Color) {
    val w = 1.dp.toPx()
    if (sides == GlassSides.ALL) {
        drawPath(path, color, style = Stroke(w))
        return
    }
    if (sides.left) drawRect(color, Offset.Zero, Size(w, size.height))
    if (sides.top) drawRect(color, Offset.Zero, Size(size.width, w))
    if (sides.right) drawRect(color, Offset(size.width - w, 0f), Size(w, size.height))
    if (sides.bottom) drawRect(color, Offset(0f, size.height - w), Size(size.width, w))
}

/** A soft shadow outside [shape] only, so none of it darkens what shows through the glass. */
private fun DrawScope.drawGlassShadow(shape: Shape, paint: android.graphics.Paint) {
    val path = Path().apply { addOutline(shape.createOutline(size, layoutDirection, this@drawGlassShadow)) }.asAndroidPath()
    val blur = 12.dp.toPx()
    if (paint.maskFilter == null) paint.maskFilter = BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL)
    drawIntoCanvas { c ->
        val n = c.nativeCanvas
        n.save()
        n.clipOutPath(path)
        n.translate(0f, 4.dp.toPx())
        n.drawPath(path, paint)
        n.restore()
    }
}

/** The rim light where the shader cannot draw it: bright along the top, a weaker kick along the bottom. */
private fun DrawScope.drawRim(path: Path, dark: Boolean, strength: Float) {
    val hi = Color.White.copy(alpha = (if (dark) 0.45f else 0.95f) * strength)
    val lo = Color.White.copy(alpha = (if (dark) 0.18f else 0.6f) * strength)
    val brush = Brush.verticalGradient(0f to hi, 0.45f to Color.Transparent, 0.55f to Color.Transparent, 1f to lo)
    clipPath(path) { drawPath(path, brush, style = Stroke(3.dp.toPx())) }
}

/**
 * The bead a bar's chosen tool sits in: [fill] with a lit rim, so it reads as a drop of glass
 * sliding along the bar rather than a flat dot.
 */
internal fun DrawScope.drawGlassBead(topLeft: Offset, size: Size, fill: Color, dark: Boolean) {
    val r = CornerRadius(min(size.width, size.height) / 2)
    drawRoundRect(fill.copy(alpha = fill.alpha * (if (dark) 0.85f else 0.92f)), topLeft, size, r)
    val path = Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(topLeft.x, topLeft.y, topLeft.x + size.width, topLeft.y + size.height, r)) }
    val rim = Brush.verticalGradient(
        0f to Color.White.copy(alpha = if (dark) 0.55f else 0.75f),
        0.4f to Color.Transparent,
        0.7f to Color.Transparent,
        1f to Color.White.copy(alpha = if (dark) 0.22f else 0.35f),
        startY = topLeft.y,
        endY = topLeft.y + size.height,
    )
    clipPath(path) { drawPath(path, rim, style = Stroke(2.5.dp.toPx())) }
}

/** Where a glass surface is and the effect it last built, kept across draws. */
private class GlassPlace {
    var coords: LayoutCoordinates? = null
    var moved by mutableIntStateOf(0)
    private var key: Any? = null
    private var made: RenderEffect? = null

    private data class Key(
        val size: Size, val radius: Float, val sides: GlassSides, val sheet: Boolean,
        val tuning: GlassTuning, val dark: Boolean, val density: Float,
    )

    fun effect(size: Size, outline: Outline, sides: GlassSides, sheet: Boolean, t: GlassTuning, dark: Boolean, d: Density): RenderEffect {
        val radius = (outline as? Outline.Rounded)?.roundRect?.topLeftCornerRadius?.x ?: 0f
        val k = Key(size, radius, sides, sheet, t, dark, d.density)
        made?.let { if (k == key) return it }
        val blurPx = (if (sheet) t.sheetBlurDp else t.blurDp) * d.density
        val blur = android.graphics.RenderEffect.createBlurEffect(blurPx, blurPx, Shader.TileMode.CLAMP)
        val effect = if (glassShaded && Build.VERSION.SDK_INT >= 33) {
            // A sheet's rim is wider, so it still reads as a curved edge on a shape ten times a bar's size.
            val bezel = min((if (sheet) 24f else 16f) * d.density, min(size.width, size.height) / 2f - 1f).coerceAtLeast(1f)
            val tint = if (dark) floatArrayOf(DARK_TINT.red, DARK_TINT.green, DARK_TINT.blue) else floatArrayOf(1f, 1f, 1f)
            val u = GlassUniforms(
                left = if (sides.left) 0f else -FAR,
                top = if (sides.top) 0f else -FAR,
                right = if (sides.right) size.width else size.width + FAR,
                bottom = if (sides.bottom) size.height else size.height + FAR,
                radius = radius, bezel = bezel, thickness = bezel * 0.875f,
                bend = t.bend, saturation = t.saturation, tint = tint,
                tintMatching = if (sheet) t.sheetTintMatching else t.tintMatching,
                tintContrasting = if (sheet) t.sheetTintContrasting else t.tintContrasting,
                dark = dark, rim = t.rim,
            )
            android.graphics.RenderEffect.createChainEffect(
                android.graphics.RenderEffect.createRuntimeShaderEffect(glassShader(u), "content"),
                blur,
            )
        } else {
            val saturate = android.graphics.ColorMatrix().apply { setSaturation(t.saturation) }
            android.graphics.RenderEffect.createChainEffect(
                android.graphics.RenderEffect.createColorFilterEffect(android.graphics.ColorMatrixColorFilter(saturate)),
                blur,
            )
        }
        return effect.asComposeRenderEffect().also {
            key = k
            made = it
        }
    }
}
