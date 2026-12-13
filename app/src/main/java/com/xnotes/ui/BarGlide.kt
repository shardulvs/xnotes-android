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

internal class BarGlide {
    private var bar: BarTurn? = null

    fun next(vertical: Boolean): BarTurn {
        val old = bar?.takeIf { it.vertical == vertical }
        return BarTurn(vertical, old?.standing().orEmpty()).also { bar = it }
    }
}

internal class BarPiece(val at: Offset, val content: @Composable () -> Unit)

internal class BarTurn(val vertical: Boolean, before: Map<String, BarPiece>) {
    var before: Map<String, BarPiece> = before
        private set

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

    fun shift(key: String, at: Offset, t: Float): Offset =
        before[key]?.let { (it.at - at) * (1f - GLIDE_EASING.transform(t)) } ?: Offset.Zero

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

internal val LocalBarGlide = staticCompositionLocalOf<BarGlide?> { null }

private val LocalBarTurn = staticCompositionLocalOf<BarTurn?> { null }

private const val GLIDE_MS = 280
private val GLIDE_EASING = CubicBezierEasing(0.2f, 0.8f, 0.2f, 1f)
private const val FADED_SCALE = 0.8f

private const val OUT_BY = 0.6f
private const val IN_FROM = 0.2f

internal fun barFadeOut(t: Float): Float = (1f - t / OUT_BY).coerceIn(0f, 1f)
internal fun barFadeIn(t: Float): Float = ((t - IN_FROM) / (1f - IN_FROM)).coerceIn(0f, 1f)

private const val STEADY_GAP_NS = 24_000_000L
private const val STEADY_FRAMES = 2
private const val SETTLE_MAX_NS = 400_000_000L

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

@Composable
internal fun GlideSlot(item: ToolbarItem, content: @Composable () -> Unit) {
    if (item == ToolbarItem.COLORS) content() else GlidePiece(item.id, content)
}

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
