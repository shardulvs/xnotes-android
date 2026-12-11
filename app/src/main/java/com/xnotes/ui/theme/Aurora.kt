package com.xnotes.ui.theme

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.xnotes.core.model.Rgba
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.delay

/**
 * Aurora's gradients, dark and light: the desk a note lies on, lit from the top by blue,
 * violet and rose, and the one linear accent (blue to violet to rose) that rims pills and
 * selections in either.
 *
 * The glows drift, slowly and cheaply. One lap takes [PERIOD_MS], the surfaces that show the
 * desk tick at [TICK_MS] rather than riding vsync, and the clock is held while a pointer is
 * on the canvas — so a stroke never shares a frame with the scenery, and the light resumes
 * where it stopped instead of jumping. Battery saver and a zero animator scale still it
 * altogether, as does the preference. Only the desk moves: pills and rings keep their static
 * rim, which is where the eye rests anyway.
 *
 * The canvas side renders its desk at a sixth of the size and lets the blit scale it back up.
 * Three radial gradients have no detail to lose at that size, so a tick costs a small bitmap
 * rather than a full-screen one, and a stroke frame — which never ticks — pays the blit alone.
 */
object Aurora {
    /** One full lap of the drift. */
    const val PERIOD_MS = 14_000L

    /** How often a surface showing the desk looks at the clock: about fifteen frames a
     *  second, smooth for a drift meant to be seen without riding vsync. */
    const val TICK_MS = 66L

    /** The shared clock, so home and editor are the same room at the same hour. */
    val clock = AuroraClock(PERIOD_MS)

    /** The accent rim: Gemini's blue, violet and rose in one sweep, the same in dark and light. */
    val accentStops = listOf(Rgba(0x42, 0x85, 0xF4, 255), Rgba(0x9B, 0x72, 0xCB, 255), Rgba(0xD9, 0x65, 0x70, 255))

    /** The ink HUD's selection ring, the middle of the sweep. */
    val ring = accentStops[1]

    fun accentBrush(): Brush = Brush.linearGradient(accentStops.map { it.toComposeColor() })

    /** One glow: centre as a fraction of the desk, radius as a fraction of its width. */
    internal data class Glow(val colour: Rgba, val x: Float, val y: Float, val radius: Float)

    /** How far a glow wanders from its seat, and where in the lap it starts. */
    private data class Drift(val x: Float, val y: Float, val breathe: Float, val offset: Double)

    private val drifts = listOf(
        Drift(0.11f, 0.09f, 0.14f, 0.0),
        Drift(-0.12f, 0.10f, 0.17f, 2.1),
        Drift(0.10f, -0.09f, 0.14f, 4.2),
    )

    private fun seats(dark: Boolean) = if (dark) listOf(
        Glow(Rgba(0x1D, 0x3F, 0xAE, 255), 0.08f, 0.0f, 0.75f),
        Glow(Rgba(0x6D, 0x28, 0xA8, 255), 0.55f, -0.10f, 0.70f),
        Glow(Rgba(0xB8, 0x3A, 0x5E, 255), 1.0f, 0.08f, 0.72f),
    ) else listOf(
        // The light mock's pastels, deepened a step: at the mock's own values the drift
        // was there but nobody could see it move on a white desk.
        Glow(Rgba(0xBF, 0xD6, 0xFC, 255), 0.08f, 0.0f, 0.75f),
        Glow(Rgba(0xDC, 0xCB, 0xFA, 255), 0.55f, -0.10f, 0.70f),
        Glow(Rgba(0xF8, 0xC6, 0xCE, 255), 1.0f, 0.08f, 0.72f),
    )

    /**
     * The glows at [phase] of the lap (0..1). Phase 0 is the seats themselves, so the still
     * desk — animation off, battery saver, a stroke in progress — is the one that shipped.
     */
    internal fun glowsAt(dark: Boolean, phase: Float): List<Glow> {
        val angle = 2 * PI * phase
        return seats(dark).mapIndexed { i, glow ->
            val d = drifts[i]
            glow.copy(
                x = glow.x + d.x * (sin(angle + d.offset) - sin(d.offset)).toFloat(),
                y = glow.y + d.y * (cos(angle + d.offset) - cos(d.offset)).toFloat(),
                radius = glow.radius * (1f + d.breathe * sin(angle + d.offset * 2).toFloat() -
                    d.breathe * sin(d.offset * 2).toFloat()),
            )
        }
    }

    /** Whether the light may move at all: not in battery saver, not when the device has
     *  animations turned off. */
    fun motionAllowed(context: Context): Boolean {
        if (context.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true) return false
        val scale = Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        return scale > 0f
    }

    private var cached: Bitmap? = null
    private var cachedKey: String? = null

    /**
     * The desk as a bitmap for the Android canvas, a sixth of the surface each way and
     * rebuilt only when the size, the variant or the tick changes. The caller scales it back.
     */
    fun deskBitmap(width: Int, height: Int, palette: Palette, phase: Float): Bitmap? {
        if (width <= 0 || height <= 0) return null
        val key = "$width/$height/${palette.isDark}/$phase"
        cached?.let { if (cachedKey == key) return it }
        val w = (width / 6).coerceAtLeast(1)
        val h = (height / 6).coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(palette.bg.toArgb())
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        for (glow in glowsAt(palette.isDark, phase)) {
            paint.shader = RadialGradient(
                glow.x * w, glow.y * h, (glow.radius * w).coerceAtLeast(1f),
                glow.colour.toArgb(), glow.colour.withAlpha(0).toArgb(), Shader.TileMode.CLAMP,
            )
            canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
        }
        cached = bitmap
        cachedKey = key
        return bitmap
    }
}

/**
 * The drift's clock: phase accumulates only while somebody is watching and nothing holds it,
 * so a stroke, a backgrounded app or a locked screen leaves the light where it was rather
 * than teleporting it. Elapsed time is capped per look for the same reason. Several surfaces
 * may look — time is counted once, between looks, whoever looks.
 */
class AuroraClock(private val periodMs: Long) {
    private var phase = 0f
    private var lastMs: Long? = null
    private var holds = 0

    @Synchronized fun hold() { holds++ }

    @Synchronized fun release() { if (holds > 0) holds-- }

    /** The phase now, advancing first if [running] and unheld. */
    @Synchronized fun phase(nowMs: Long, running: Boolean = true): Float {
        // A surface that is not watching must not touch the timestamp: a hidden
        // canvas ticking beside the home screen would otherwise swallow most of
        // the elapsed time between the visible surface's looks, and the drift
        // would crawl or stall depending on how the two loops happened to align.
        if (!running) return phase
        val last = lastMs
        lastMs = nowMs
        if (last != null && holds == 0) {
            val elapsed = (nowMs - last).coerceIn(0L, MAX_STEP_MS)
            phase = (phase + elapsed.toFloat() / periodMs) % 1f
        }
        return phase
    }

    private companion object {
        /** The most one look may advance the light, however long nobody looked. */
        const val MAX_STEP_MS = 250L
    }
}

/**
 * What lies behind the pages and the home screen: the palette's flat desk, or under Aurora
 * the desk lit by its three glows. One place, so home and editor are the same room.
 *
 * [animate] is for surfaces that actually show the desk. The editor's column sits behind a
 * canvas that draws (and ticks) its own, so it stays still rather than redrawing a covered
 * gradient fifteen times a second.
 */
@Composable
fun Modifier.deskBackground(palette: Palette, animate: Boolean = true): Modifier {
    if (!palette.aurora) return background(palette.desk.toComposeColor())
    var phase by remember { mutableFloatStateOf(0f) }
    val moving = animate && palette.auroraAnimated
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(moving, palette.isDark) {
        if (!moving) {
            phase = 0f
            return@LaunchedEffect
        }
        // Started only: a backgrounded app neither ticks nor lets the clock run on without it.
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                phase = Aurora.clock.phase(SystemClock.uptimeMillis(), Aurora.motionAllowed(context))
                delay(Aurora.TICK_MS)
            }
        }
    }
    return drawBehind {
        // Read in the draw phase, so a tick repaints the desk without recomposing the screen.
        val at = phase
        drawRect(palette.bg.toComposeColor())
        for (glow in Aurora.glowsAt(palette.isDark, at)) {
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
