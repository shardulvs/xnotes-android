package com.xnotes.ui.theme

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import androidx.compose.foundation.background
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import com.xnotes.core.model.Rgba

/**
 * Aurora Dark's gradients: the desk a note lies on, lit from the top by blue, violet and
 * rose, and the one linear accent (blue to violet to rose) that rims pills and selections.
 *
 * Static on purpose. A slowly drifting aurora would redraw the full screen forever beside a
 * pen whose whole job is latency, and cost battery through a lecture; the light is in the
 * colours, not the motion. The canvas side caches its desk as one bitmap per size, so a
 * stroke frame pays a single blit rather than three radial shaders.
 */
object Aurora {
    val base = Rgba(0x0B, 0x0E, 0x1A, 255)
    val blue = Rgba(0x1D, 0x3F, 0xAE, 255)
    val violet = Rgba(0x6D, 0x28, 0xA8, 255)
    val rose = Rgba(0xB8, 0x3A, 0x5E, 255)

    /** The accent rim: Gemini's blue, violet and rose in one sweep. */
    val accentStops = listOf(Rgba(0x42, 0x85, 0xF4, 255), Rgba(0x9B, 0x72, 0xCB, 255), Rgba(0xD9, 0x65, 0x70, 255))

    /** The ink HUD's selection ring, the middle of the sweep. */
    val ring = accentStops[1]

    fun accentBrush(): Brush = Brush.linearGradient(accentStops.map { it.toComposeColor() })

    /** One glow: centre as a fraction of the desk, radius as a fraction of its width. */
    internal data class Glow(val colour: Rgba, val x: Float, val y: Float, val radius: Float)

    internal val glows = listOf(
        Glow(blue, 0.08f, 0.0f, 0.75f),
        Glow(violet, 0.55f, -0.10f, 0.70f),
        Glow(rose, 1.0f, 0.08f, 0.72f),
    )

    private var cached: Bitmap? = null

    /** The desk as a bitmap for the Android canvas, rebuilt only when the size changes. */
    fun deskBitmap(width: Int, height: Int): Bitmap? {
        if (width <= 0 || height <= 0) return null
        cached?.let { if (it.width == width && it.height == height) return it }
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(base.toArgb())
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        for (glow in glows) {
            paint.shader = RadialGradient(
                glow.x * width, glow.y * height, (glow.radius * width).coerceAtLeast(1f),
                glow.colour.toArgb(), glow.colour.withAlpha(0).toArgb(), Shader.TileMode.CLAMP,
            )
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        }
        cached = bitmap
        return bitmap
    }
}

/**
 * What lies behind the pages and the home screen: the palette's flat desk, or under Aurora
 * the navy lit by its three glows. One place, so home and editor are the same room.
 */
fun Modifier.deskBackground(palette: Palette): Modifier {
    if (!palette.aurora) return background(palette.desk.toComposeColor())
    return drawBehind {
        drawRect(Aurora.base.toComposeColor())
        for (glow in Aurora.glows) {
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(glow.colour.toComposeColor(), Color.Transparent),
                    center = Offset(glow.x * size.width, glow.y * size.height),
                    radius = (glow.radius * size.width).coerceAtLeast(1f),
                ),
            )
        }
    }
}
