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
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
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
 * The glows do not drift politely. Five of them — blue, violet and rose along the top,
 * cyan and fuchsia racing twice as fast along the bottom — sweep wide ellipses across the
 * whole desk in [PERIOD_MS], passing through each other while their colour pulses between
 * the seat tone and a vivid one and their radius breathes. That is the owner's call, made
 * twice: visible was not enough, it should be lavish.
 *
 * Lavish, but on a leash. The surfaces that show the desk tick at [TICK_MS] rather than
 * riding vsync, and the clock is held while a pointer is on the canvas — so a stroke never
 * shares a frame with the scenery, and the light resumes where it stopped instead of
 * jumping. Battery saver and a zero animator scale still it altogether, as does the
 * preference. The pills' rim flows with the same clock; the paper never moves at all.
 *
 * The canvas side renders its desk at a sixth of the size and lets the blit scale it back up.
 * Five radial gradients have no detail to lose at that size, so a tick costs a small bitmap
 * rather than a full-screen one, and a stroke frame — which never ticks — pays the blit alone.
 */
object Aurora {
    /** One full lap of the drift. */
    const val PERIOD_MS = 8_000L

    /** How often a surface showing the desk looks at the clock: twenty frames a second.
     *  Enough that an eight-second sweep reads as motion rather than steps, still a third
     *  of vsync — the tick, not the gradients, is what a lecture's battery pays for. */
    const val TICK_MS = 50L

    /** The shared clock, so home and editor are the same room at the same hour. */
    val clock = AuroraClock(PERIOD_MS)

    /** The accent rim: Gemini's blue, violet and rose in one sweep, the same in dark and light. */
    val accentStops = listOf(Rgba(0x42, 0x85, 0xF4, 255), Rgba(0x9B, 0x72, 0xCB, 255), Rgba(0xD9, 0x65, 0x70, 255))

    /** The ink HUD's selection ring, the middle of the sweep. */
    val ring = accentStops[1]

    /** One glow: centre as a fraction of the desk, radius as a fraction of its width. */
    internal data class Glow(val colour: Rgba, val x: Float, val y: Float, val radius: Float)

    /**
     * A glow's seat and its orbit: an ellipse [x] by [y] around the seat, [laps] times per
     * period, the radius breathing by [breathe] and the colour pulsing toward [vivid] —
     * or thinning out — by [pulse]. The bottom pair laps twice, so the desk never settles
     * into one predictable sway, and every orbit is centred, so a glow crosses its seat
     * instead of loitering on one side of it.
     */
    private data class Orbit(
        val colour: Rgba, val vivid: Rgba, val seatX: Float, val seatY: Float, val radius: Float,
        val x: Float, val y: Float, val breathe: Float, val offset: Double, val laps: Int, val pulse: Float,
    )

    private fun rgba(rgb: Int) = Rgba((rgb shr 16) and 0xFF, (rgb shr 8) and 0xFF, rgb and 0xFF, 255)

    private val darkOrbits by lazy { buildOrbits(true) }
    private val lightOrbits by lazy { buildOrbits(false) }

    private fun orbits(dark: Boolean) = if (dark) darkOrbits else lightOrbits

    private fun buildOrbits(dark: Boolean): List<Orbit> {
        // Geometry is shared; only the tones change. Light's vivid end is a saturated
        // version of its pastel rather than a brighter one — on a near-white desk,
        // brighter is just whiter, and the pulse would vanish exactly at its peak.
        val tones = if (dark) listOf(
            0x1D3FAE to 0x2F6BFF, 0x6D28A8 to 0x9D4DFF, 0xB83A5E to 0xFF4D7E,
            0x0E5F7A to 0x00B4E6, 0x7A1E6E to 0xE93DFF,
        ) else listOf(
            0xBFD6FC to 0x6FA3F7, 0xDCCBFA to 0xA87FE8, 0xF8C6CE to 0xF27D92,
            0xBDEBF2 to 0x4FC3D9, 0xF2C9EE to 0xD97BD2,
        )
        val shape = listOf(
            // seatX, seatY, radius, orbit x, orbit y, breathe
            listOf(0.12f, 0.02f, 0.75f, 0.18f, 0.13f, 0.18f),
            listOf(0.52f, -0.05f, 0.70f, 0.20f, 0.12f, 0.22f),
            listOf(0.94f, 0.06f, 0.72f, 0.18f, 0.13f, 0.18f),
            listOf(0.18f, 1.00f, 0.58f, 0.22f, 0.14f, 0.26f),
            listOf(0.85f, 1.02f, 0.58f, 0.20f, 0.14f, 0.26f),
        )
        val offsets = listOf(0.0, 2.1, 4.2, 1.0, 3.6)
        return tones.mapIndexed { i, (seat, vivid) ->
            val g = shape[i]
            val bottom = i >= 3
            Orbit(rgba(seat), rgba(vivid), g[0], g[1], g[2], g[3], g[4], g[5],
                offsets[i], laps = if (bottom) 2 else 1, pulse = if (bottom) 0.85f else 0.80f)
        }
    }

    private fun mix(a: Rgba, b: Rgba, t: Float) = Rgba(
        (a.r + (b.r - a.r) * t).toInt().coerceIn(0, 255),
        (a.g + (b.g - a.g) * t).toInt().coerceIn(0, 255),
        (a.b + (b.b - a.b) * t).toInt().coerceIn(0, 255),
        a.a,
    )

    /**
     * The glows at [phase] of the lap (0..1). Phase 0 is a composed desk in its own right —
     * the still one, for animation off, battery saver or a stroke in progress — and a full
     * lap returns to it exactly, the double-speed pair included.
     */
    internal fun glowsAt(dark: Boolean, phase: Float): List<Glow> = orbits(dark).map { o ->
        val angle = 2 * PI * phase * o.laps + o.offset
        // The colour pulse runs a third of a lap ahead of the orbit, so a glow flares as
        // it arrives somewhere new rather than at the same extreme every time. One way it
        // saturates toward the vivid tone, the other it thins to three fifths — the desk
        // is lit by turns, which is what makes the crossings read.
        val pulse = sin(angle + 2.0).toFloat()
        val colour = if (pulse >= 0f) mix(o.colour, o.vivid, pulse * o.pulse)
            else o.colour.withAlpha((255 * (1f + pulse * 0.40f)).toInt())
        Glow(
            colour = colour,
            x = o.seatX + o.x * sin(angle).toFloat(),
            y = o.seatY + o.y * cos(angle).toFloat(),
            radius = o.radius * (1f + o.breathe * sin(angle + 1.0).toFloat()),
        )
    }

    // -1000, not a Long.MIN_VALUE sentinel: uptime minus MIN_VALUE overflows back
    // negative, which reads as "checked just now" forever and freezes the light.
    private var motionCheckedAt = -1_000L
    private var motionHeld = false

    /** Whether the light may move at all: not in battery saver, not when the device has
     *  animations turned off. Both answers are binder calls, and a screenful of surfaces
     *  asks on every tick, so the answer is kept for a second — power saver and the
     *  animation scale do not change faster than that matters. */
    fun motionAllowed(context: Context): Boolean {
        val now = android.os.SystemClock.uptimeMillis()
        if (now - motionCheckedAt < 1_000L) return motionHeld
        motionCheckedAt = now
        motionHeld = run {
            if (context.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true) return@run false
            val scale = Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
            scale > 0f
        }
        return motionHeld
    }

    // A few recent desks, not one slot: split view holds two canvases of different sizes,
    // and a single slot would have each pane evict and re-render the other's desk on
    // every frame. Old ones are recycled as they fall out of the small cache.
    private val cached = LinkedHashMap<String, Bitmap>(4, 0.75f, true)
    private const val DESK_CACHE_ENTRIES = 4

    /**
     * The desk as a bitmap for the Android canvas, a sixth of the surface each way and
     * rebuilt only when the size, the variant or the tick changes. The caller scales it back.
     */
    fun deskBitmap(width: Int, height: Int, palette: Palette, phase: Float): Bitmap? {
        if (width <= 0 || height <= 0) return null
        val key = "$width/$height/${palette.isDark}/$phase"
        cached[key]?.let { return it }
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
        cached[key] = bitmap
        while (cached.size > DESK_CACHE_ENTRIES) {
            // Evicted, not recycled: a bitmap handed to a canvas can still be referenced
            // by a recorded display list in another pane, and recycling it from under
            // that draw is a crash. The garbage collector takes it safely instead.
            cached.remove(cached.entries.first().key)
        }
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
 * The shared clock as Compose state, ticked only while [moving] and the app is started.
 * Read it in a draw phase: a tick then repaints what asked, without recomposing the screen
 * around it. Several surfaces may hold one each — the clock counts the time once, and a
 * held clock hands every one of them the same unmoving phase, so nothing redraws mid-stroke.
 */
@Composable
internal fun rememberAuroraPhase(moving: Boolean, dark: Boolean): State<Float> {
    val phase = remember { mutableFloatStateOf(0f) }
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(moving, dark) {
        if (!moving) {
            phase.floatValue = 0f
            return@LaunchedEffect
        }
        // Started only: a backgrounded app neither ticks nor lets the clock run on without it.
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                phase.floatValue =
                    Aurora.clock.phase(SystemClock.uptimeMillis(), Aurora.motionAllowed(context))
                delay(Aurora.TICK_MS)
            }
        }
    }
    return phase
}

/**
 * A pill's rim under Aurora: the blue-violet-rose sweep, flowing around the edge on the
 * desk's own clock. The gradient repeats and ends where it begins, and one lap shifts it
 * by exactly its own length, so the flow has no seam and no jump at the turn. Drawn over
 * the content and read in the draw phase, so the toolbar itself never recomposes for it;
 * still — the plain sweep — when the preference or the device says no.
 */
@Composable
fun Modifier.auroraRim(shape: Shape, palette: Palette): Modifier {
    val phase = rememberAuroraPhase(palette.auroraAnimated, palette.isDark)
    val stops = remember { (Aurora.accentStops + Aurora.accentStops.first()).map { it.toComposeColor() } }
    return drawWithContent {
        drawContent()
        val at = phase.value
        // Three, of which the pill's own clip keeps the inner half: a 1.5dp rim.
        val rim = 3.dp.toPx()
        val brush = Brush.linearGradient(
            colors = stops,
            start = Offset(-at * size.width, -at * size.height),
            end = Offset((1f - at) * size.width, (1f - at) * size.height),
            tileMode = TileMode.Repeated,
        )
        when (val outline = shape.createOutline(size, layoutDirection, this)) {
            is Outline.Rectangle -> drawRect(brush, outline.rect.topLeft, outline.rect.size, style = Stroke(rim))
            is Outline.Rounded -> with(outline.roundRect) {
                drawRoundRect(brush, Offset(left, top), Size(width, height),
                    bottomRightCornerRadius, style = Stroke(rim))
            }
            is Outline.Generic -> drawPath(outline.path, brush, style = Stroke(rim))
        }
    }
}

/**
 * What lies behind the pages and the home screen: the palette's flat desk, or under Aurora
 * the desk lit by its five glows. One place, so home and editor are the same room.
 *
 * [animate] is for surfaces that actually show the desk. The editor's column sits behind a
 * canvas that draws (and ticks) its own, so it stays still rather than redrawing a covered
 * gradient twenty times a second.
 */
@Composable
fun Modifier.deskBackground(palette: Palette, animate: Boolean = true): Modifier {
    if (!palette.aurora) return background(palette.desk.toComposeColor())
    val phase = rememberAuroraPhase(animate && palette.auroraAnimated, palette.isDark)
    return drawBehind {
        val at = phase.value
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
