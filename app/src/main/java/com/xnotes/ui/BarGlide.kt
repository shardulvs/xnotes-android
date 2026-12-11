package com.xnotes.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.tween
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import kotlinx.coroutines.launch

/**
 * Where each button of one bar last stood, kept across the bar being rebuilt: switching between a
 * note and a canvas swaps the whole toolbar, and a button both bars have glides from its old place
 * to its new one instead of the bar jumping, while one the new bar adds fades in.
 */
internal class BarGlide {
    val last = HashMap<String, Offset>()
}

/** The glide memory of the bar being drawn; none, and buttons just stand where they are placed. */
internal val LocalBarGlide = staticCompositionLocalOf<BarGlide?> { null }

private const val GLIDE_MS = 240
private const val APPEAR_MS = 200
private const val APPEAR_DELAY_MS = 60
private val GLIDE_EASING = CubicBezierEasing(0.2f, 0.8f, 0.2f, 1f)

/** This button of the bar, known by [key] (its toolbar item id) to the bar's [BarGlide]. */
internal fun Modifier.glide(key: String): Modifier = composed {
    val memory = LocalBarGlide.current ?: return@composed this
    val from = remember { memory.last[key] }
    val appears = remember { from == null && memory.last.isNotEmpty() }
    val shift = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    var jump by remember { mutableStateOf(Offset.Zero) }
    var placed by remember { mutableStateOf(false) }
    val shown = remember { Animatable(if (appears) 0f else 1f) }
    val scope = rememberCoroutineScope()
    if (appears) LaunchedEffect(Unit) { shown.animateTo(1f, tween(APPEAR_MS, APPEAR_DELAY_MS)) }
    onPlaced { c ->
        val at = c.positionInParent()
        if (!placed) {
            placed = true
            if (from != null && from != at) {
                // Drawn at the old place from the first frame; the glide then carries it home.
                jump = from - at
                scope.launch {
                    shift.snapTo(jump)
                    jump = Offset.Zero
                    shift.animateTo(Offset.Zero, tween(GLIDE_MS, easing = GLIDE_EASING))
                }
            }
        }
        memory.last[key] = at
    }.graphicsLayer {
        val o = shift.value + jump
        translationX = o.x
        translationY = o.y
        val s = shown.value
        alpha = s
        scaleX = 0.6f + 0.4f * s
        scaleY = 0.6f + 0.4f * s
    }
}

/** One toolbar item, gliding as a unit; the colours glide swatch by swatch, so they place themselves. */
@androidx.compose.runtime.Composable
internal fun GlideSlot(item: com.xnotes.core.tools.ToolbarItem, content: @androidx.compose.runtime.Composable () -> Unit) {
    if (item == com.xnotes.core.tools.ToolbarItem.COLORS) content()
    else androidx.compose.foundation.layout.Box(Modifier.glide(item.id)) { content() }
}

/** A bar's separator or other fixed piece, gliding under [key]. */
@androidx.compose.runtime.Composable
internal fun GlidePiece(key: String, content: @androidx.compose.runtime.Composable () -> Unit) {
    androidx.compose.foundation.layout.Box(Modifier.glide(key)) { content() }
}
