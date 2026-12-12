package com.xnotes.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.zIndex
import com.xnotes.core.tools.ToolbarItem

/**
 * Remembers one bar across its being rebuilt: switching between a note and a canvas swaps the whole
 * toolbar, and a button both bars have glides from its old place to its new one, one only the new
 * bar has fades in, and one only the old bar had fades out where it stood.
 */
internal class BarGlide {
    private var bar: BarTurn? = null

    /** The bar that takes over from the last one; a bar turned the other way starts afresh. */
    fun next(vertical: Boolean): BarTurn {
        val old = bar?.takeIf { it.vertical == vertical }
        return BarTurn(vertical, old?.standing().orEmpty()).also { bar = it }
    }
}

/** One piece as the bar before left it: where it was seen, and how to draw it again while it fades. */
internal class BarPiece(val at: Offset, val content: @Composable () -> Unit)

/** One bar's time on screen, from taking over from the pieces [before] it until the next takes over. */
internal class BarTurn(val vertical: Boolean, before: Map<String, BarPiece>) {
    /** What the last bar left; let go once the change is over. */
    var before: Map<String, BarPiece> = before
        private set

    /** 0 while the last bar still stands, 1 once this one does. One clock, so every button keeps step. */
    val progress = Animatable(if (before.isEmpty()) 1f else 0f)

    private val places = HashMap<String, Offset>()
    private val contents = HashMap<String, @Composable () -> Unit>()
    private val gone = HashSet<String>()

    fun has(key: String) = key in contents

    fun enter(key: String, content: @Composable () -> Unit) {
        contents[key] = content
        gone -= key
    }

    fun leave(key: String) {
        gone += key
    }

    fun place(key: String, at: Offset) {
        places[key] = at
    }

    /** How far from [at] the piece is drawn at [t]. */
    fun shift(key: String, at: Offset, t: Float): Offset =
        before[key]?.let { (it.at - at) * (1f - GLIDE_EASING.transform(t)) } ?: Offset.Zero

    /** Pieces where they are seen now, mid-glide included. One taken off a bar that stayed is not among them. */
    fun standing(): Map<String, BarPiece> {
        val whole = gone.containsAll(contents.keys)
        return contents.filterKeys { it in places && (whole || it !in gone) }.mapValues { (key, content) ->
            val at = places.getValue(key)
            BarPiece(at + shift(key, at, progress.value), content)
        }
    }

    suspend fun run() {
        if (progress.value == 1f) return
        steadyFrames()
        progress.animateTo(1f, tween(GLIDE_MS, easing = LinearEasing))
        before = emptyMap()
    }
}

/** The glide memory of the bar being drawn; none, and buttons just stand where they are placed. */
internal val LocalBarGlide = staticCompositionLocalOf<BarGlide?> { null }

private val LocalBarTurn = staticCompositionLocalOf<BarTurn?> { null }

private const val GLIDE_MS = 280
private val GLIDE_EASING = CubicBezierEasing(0.2f, 0.8f, 0.2f, 1f)
private const val FADED_SCALE = 0.8f

/** Old buttons are gone by here and new ones come from here on, so the two hardly show through each other. */
private const val OUT_BY = 0.6f
private const val IN_FROM = 0.2f

internal fun barFadeOut(t: Float): Float = (1f - t / OUT_BY).coerceIn(0f, 1f)
internal fun barFadeIn(t: Float): Float = ((t - IN_FROM) / (1f - IN_FROM)).coerceIn(0f, 1f)

/** A frame this soon after the last counts as the screen running smoothly again. */
private const val STEADY_GAP_NS = 24_000_000L
private const val STEADY_FRAMES = 2
private const val SETTLE_MAX_NS = 400_000_000L

/**
 * Returns once frames come steadily again. A tab switched to builds its document in the same
 * moment as its bar, and a glide started then loses its first part to those slow frames; held at
 * the old places until they pass, the buttons glide the whole way.
 */
private suspend fun steadyFrames() {
    var last = withFrameNanos { it }
    var steady = 0
    var waited = 0L
    while (steady < STEADY_FRAMES && waited < SETTLE_MAX_NS) {
        val now = withFrameNanos { it }
        val gap = now - last
        waited += gap
        last = now
        steady = if (gap < STEADY_GAP_NS) steady + 1 else 0
    }
}

/** Runs the change of bars over [content], the pieces of a bar laid out in the caller's row or column. */
@Composable
internal fun BarGlideHost(vertical: Boolean, content: @Composable () -> Unit) {
    val glide = LocalBarGlide.current
    val turn = remember(glide, vertical) { glide?.next(vertical) }
    if (turn == null) {
        content()
        return
    }
    LaunchedEffect(turn) { turn.run() }
    // Read through derived state, so the bar recomposes when the change ends and not on every frame of it.
    val running by remember(turn) { derivedStateOf { turn.progress.value < 1f } }
    androidx.compose.runtime.CompositionLocalProvider(LocalBarTurn provides turn) {
        content()
        // After the content, which has by then said which pieces this bar has.
        if (running) LeavingPieces(turn)
    }
}

/** The last bar's pieces this one lacks, fading where they stood. Takes no room, touch or semantics. */
@Composable
private fun LeavingPieces(turn: BarTurn) {
    val leaving = remember(turn) { turn.before.filterKeys { !turn.has(it) }.toList() }
    if (leaving.isEmpty()) return
    Layout(
        modifier = Modifier.zIndex(-1f).clearAndSetSemantics {}.pointerInput(Unit) {
            awaitPointerEventScope { while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() } }
        },
        content = { leaving.forEach { (id, piece) -> key(id) { Box { piece.content() } } } },
    ) { measurables, _ ->
        val placeables = measurables.map { it.measure(androidx.compose.ui.unit.Constraints()) }
        layout(0, 0) {
            val origin = coordinates?.positionInParent() ?: Offset.Zero
            placeables.forEachIndexed { i, p ->
                val at = leaving[i].second.at - origin
                p.placeWithLayer(at.x.toInt(), at.y.toInt()) { fade(barFadeOut(turn.progress.value)) }
            }
        }
    }
}

private fun androidx.compose.ui.graphics.GraphicsLayerScope.fade(shown: Float) {
    alpha = shown
    scaleX = FADED_SCALE + (1f - FADED_SCALE) * shown
    scaleY = scaleX
}

/** One toolbar item, gliding as a unit; the colours glide swatch by swatch, so they place themselves. */
@Composable
internal fun GlideSlot(item: ToolbarItem, content: @Composable () -> Unit) {
    if (item == ToolbarItem.COLORS) content() else GlidePiece(item.id, content)
}

/** A piece of the bar, known by [key] from one bar to the next. */
@Composable
internal fun GlidePiece(key: String, content: @Composable () -> Unit) {
    val turn = LocalBarTurn.current
    if (turn == null) {
        Box { content() }
        return
    }
    turn.enter(key, content)
    DisposableEffect(turn, key) { onDispose { turn.leave(key) } }
    Box(
        Modifier.layout { measurable, constraints ->
            val p = measurable.measure(constraints)
            layout(p.width, p.height) {
                val at = coordinates?.positionInParent()
                if (at != null) turn.place(key, at)
                p.placeWithLayer(0, 0) {
                    val t = turn.progress.value
                    if (t < 1f && at != null) {
                        val shift = turn.shift(key, at, t)
                        translationX = shift.x
                        translationY = shift.y
                        if (key !in turn.before) fade(barFadeIn(t))
                    }
                }
            }
        },
    ) { content() }
}
