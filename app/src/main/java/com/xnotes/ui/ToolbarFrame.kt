package com.xnotes.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.animation.core.Ease
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import com.xnotes.settings.ToolbarLanding
import com.xnotes.settings.toolbarLanding
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.zIndex
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import com.xnotes.settings.ToolbarLook
import com.xnotes.settings.ToolbarPosition
import com.xnotes.settings.ToolbarSize
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.TextSize
import com.xnotes.ui.theme.MinTouchTarget
import com.xnotes.ui.theme.toComposeColor
import com.xnotes.ui.theme.Space

val LocalToolbarLook = staticCompositionLocalOf { ToolbarLook() }

internal data class BarMetrics(
    val button: Dp,
    val circle: Dp,
    val icon: Dp,
    val swatch: Dp,
    val rule: Dp,
    val label: TextUnit,
    val vertical: Boolean = false,
) {
    val thickness: Dp get() = button + 8.dp
}

internal fun barMetrics(size: ToolbarSize): BarMetrics = when (size) {
    ToolbarSize.COMPACT -> BarMetrics(MinTouchTarget, 32.dp, 20.dp, 24.dp, 22.dp, TextSize.caption)
    ToolbarSize.REGULAR -> BarMetrics(52.dp, 38.dp, 22.dp, 28.dp, 26.dp, TextSize.label)
    ToolbarSize.COMFORTABLE -> BarMetrics(56.dp, 42.dp, 26.dp, 34.dp, 30.dp, TextSize.body)
}

internal val LocalBar = staticCompositionLocalOf { barMetrics(ToolbarSize.REGULAR) }

internal val LocalMenuOffset = compositionLocalOf { DpOffset.Zero }

internal val LocalToolbarCover = compositionLocalOf { PaddingValues(0.dp) }

@Composable
internal fun ColumnScope.ToolbarAround(
    bar: @Composable () -> Unit,
    onCover: (Double, Double, Double, Double) -> Unit,
    showToolbar: Boolean = true,
    onPlace: (ToolbarPosition, floating: Boolean) -> Unit,
    strip: @Composable () -> Unit = {},
    reading: Boolean = false,
    islands: @Composable BoxScope.() -> Unit = {},
    hidden: Boolean = false,
    content: @Composable (floatingBar: @Composable BoxScope.() -> Unit) -> Unit,
) {
    PaneChromeLayout(
        look = LocalToolbarLook.current,
        showToolbar = showToolbar && !hidden,
        bar = bar,
        onCover = onCover,
        onPlace = onPlace,
        strip = strip,
        reading = reading,
        islands = islands,
        modifier = Modifier.weight(1f).fillMaxWidth(),
        content = content,
    )
}

internal val FLOAT_MARGIN = Space.s8

internal const val BAR_FADE_MS = 200
internal const val BAR_DRIFT_MS = 260
internal val BAR_DRIFT = 10.dp

internal fun Modifier.yieldsRoom(yielding: Boolean, position: ToolbarPosition): Modifier = layout { measurable, constraints ->
    val p = measurable.measure(constraints)
    val across = position.vertical
    layout(if (yielding && across) 0 else p.width, if (yielding && !across) 0 else p.height) {
        p.place(
            if (yielding && position == ToolbarPosition.RIGHT) -p.width else 0,
            if (yielding && position == ToolbarPosition.BOTTOM) -p.height else 0,
        )
    }
}

@Composable
internal fun BoxScope.TouchSink() {
    Box(Modifier.matchParentSize().pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } } })
}

private fun edgeCover(position: ToolbarPosition, depth: Dp, strip: Dp): PaddingValues = when (position) {
    ToolbarPosition.TOP -> PaddingValues.Absolute(top = depth, bottom = strip)
    ToolbarPosition.BOTTOM -> PaddingValues.Absolute(bottom = depth + strip)
    ToolbarPosition.LEFT -> PaddingValues.Absolute(left = depth, bottom = strip)
    ToolbarPosition.RIGHT -> PaddingValues.Absolute(right = depth, bottom = strip)
}

internal fun edgeOf(position: ToolbarPosition): Alignment = when (position) {
    ToolbarPosition.TOP -> Alignment.TopCenter
    ToolbarPosition.BOTTOM -> Alignment.BottomCenter
    ToolbarPosition.LEFT -> AbsoluteAlignment.CenterLeft
    ToolbarPosition.RIGHT -> AbsoluteAlignment.CenterRight
}

internal class ToolbarMove {
    var area: LayoutCoordinates? = null
    var onPlace: (ToolbarPosition, Boolean) -> Unit = { _, _ -> }

    var hug by mutableFloatStateOf(0f)

    var strip by mutableIntStateOf(0)

    var landing by mutableStateOf<ToolbarLanding?>(null)
        private set
    private var from: ToolbarLanding? = null

    fun lift(look: ToolbarLook) {
        from = ToolbarLanding(look.position, look.floating)
        landing = from
    }

    fun carry(at: Offset, thickness: Float, density: Float) {
        val home = from ?: return
        val size = area?.size ?: return
        landing = toolbarLanding(
            at.x, at.y, size.width.toFloat(), size.height.toFloat(), home,
            pull = thickness + PULL_CLEAR_DP * density, push = PUSH_IN_DP * density, other = OTHER_EDGE_DP * density,
        )
    }

    fun drop() {
        val to = landing
        val home = from
        rest()
        if (to != null && to != home) onPlace(to.position, to.floating)
    }

    fun rest() {
        from = null
        landing = null
    }

    private companion object {
        const val PULL_CLEAR_DP = 24f

        const val PUSH_IN_DP = 12f

        const val OTHER_EDGE_DP = 32f
    }
}

internal val LocalToolbarMove = staticCompositionLocalOf<ToolbarMove?> { null }

@Composable
internal fun BoxScope.ToolbarLandingMark(move: ToolbarMove, size: ToolbarSize) {
    val landing = move.landing ?: return
    val accent = LocalPalette.current.accent.toComposeColor()
    val thickness = barMetrics(size).thickness
    val vertical = landing.position.vertical
    val length = with(LocalDensity.current) { move.hug.toDp() }
    val shape = if (landing.floating) MaterialTheme.shapes.large else RectangleShape
    val frame = when {
        !landing.floating && vertical -> Modifier.fillMaxHeight().width(thickness)
        !landing.floating -> Modifier.fillMaxWidth().height(thickness)
        vertical -> Modifier.padding(FLOAT_MARGIN).height(length).width(thickness)
        else -> Modifier.padding(FLOAT_MARGIN).width(length).height(thickness)
    }
    // A bar docked on another edge stops at the strip docked along the bottom; any other landing has the strip over it.
    val strip = if (landing.floating || landing.position == ToolbarPosition.BOTTOM) 0.dp else with(LocalDensity.current) { move.strip.toDp() }
    Box(Modifier.align(edgeOf(landing.position)).padding(bottom = strip).then(frame).background(accent.copy(alpha = 0.22f), shape).border(2.dp, accent, shape))
}

@Composable
internal fun Modifier.barPill(): Modifier {
    val palette = LocalPalette.current
    val shape = MaterialTheme.shapes.large
    return clip(shape).background(palette.panel.toComposeColor()).border(1.dp, palette.border.toComposeColor(), shape)
}

@Composable
internal fun Modifier.dockedEdge(side: ToolbarPosition): Modifier {
    val palette = LocalPalette.current
    if (palette.isDark) return this
    val line = palette.border.toComposeColor()
    return drawBehind {
        val w = 1.dp.toPx()
        when (side) {
            ToolbarPosition.TOP -> drawRect(line, Offset.Zero, Size(size.width, w))
            ToolbarPosition.BOTTOM -> drawRect(line, Offset(0f, size.height - w), Size(size.width, w))
            ToolbarPosition.LEFT -> drawRect(line, Offset.Zero, Size(w, size.height))
            ToolbarPosition.RIGHT -> drawRect(line, Offset(size.width - w, 0f), Size(w, size.height))
        }
    }
}

private fun Modifier.carriesToolbar(move: ToolbarMove, look: ToolbarLook, thickness: Dp): Modifier {
    val where = arrayOfNulls<LayoutCoordinates>(1)
    return this
        .onGloballyPositioned { where[0] = it }
        .pointerInput(move, look) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                val slop = viewConfiguration.touchSlop
                val moved = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.firstOrNull { it.id == down.id }
                        if (change == null || !change.pressed || event.changes.size > 1) break
                        if ((change.position - down.position).getDistance() > slop) break
                    }
                }
                // The loop ended before the wait did: the press let go, or went somewhere.
                if (moved != null) return@awaitEachGesture
                fun inArea(p: Offset): Offset? {
                    val bar = where[0]?.takeIf { it.isAttached } ?: return null
                    val area = move.area?.takeIf { it.isAttached } ?: return null
                    return area.localPositionOf(bar, p)
                }
                move.lift(look)
                try {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        // Nothing under the finger may take this press for its own tap or scroll.
                        event.changes.forEach { it.consume() }
                        if (!change.pressed) {
                            move.drop()
                            break
                        }
                        inArea(change.position)?.let { move.carry(it, thickness.toPx(), density) }
                    }
                } finally {
                    move.rest()
                }
            }
        }
}
@Composable
internal fun ToolbarFrame(
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val look = LocalToolbarLook.current
    val bar = barMetrics(look.size).copy(vertical = look.position.vertical)
    val palette = LocalPalette.current
    // Docked, the strip fills its edge; floating, a pill only as long as its tools, up to that edge.
    val inner = when (look.position) {
        ToolbarPosition.TOP -> ToolbarPosition.BOTTOM
        ToolbarPosition.BOTTOM -> ToolbarPosition.TOP
        ToolbarPosition.LEFT -> ToolbarPosition.RIGHT
        ToolbarPosition.RIGHT -> ToolbarPosition.LEFT
    }
    val surface = if (look.floating) Modifier.barPill()
    else Modifier.background(palette.panel.toComposeColor()).dockedEdge(inner)
    val stretch = when {
        look.floating -> Modifier
        bar.vertical -> Modifier.fillMaxHeight()
        else -> Modifier.fillMaxWidth()
    }
    // Material places a menu below its anchor; shifting it one bar across and one button up puts it
    // beside the rail, and on a right rail material mirrors it to the left side on its own.
    val menuOffset = if (bar.vertical) DpOffset(bar.thickness, -bar.button) else DpOffset.Zero
    val tipSide = when (look.position) {
        ToolbarPosition.TOP -> TipSide.BELOW
        ToolbarPosition.BOTTOM -> TipSide.ABOVE
        ToolbarPosition.LEFT -> TipSide.RIGHT
        ToolbarPosition.RIGHT -> TipSide.LEFT
    }
    val move = LocalToolbarMove.current
    // A carried bar fades where it stands, so the mark of where it will land reads over it.
    val carried by animateFloatAsState(if (move?.landing != null) 0.45f else 1f, tween(150), label = "toolbarCarried")
    val carry = if (move != null) Modifier.carriesToolbar(move, look, bar.thickness).graphicsLayer { alpha = carried } else Modifier
    var tools by remember { mutableIntStateOf(0) }
    var pinned by remember { mutableIntStateOf(0) }
    if (move != null) SideEffect { move.hug = (tools + pinned).toFloat() }
    CompositionLocalProvider(LocalBar provides bar, LocalMenuOffset provides menuOffset, LocalTipSide provides tipSide) {
        if (bar.vertical) {
            Column(
                stretch.width(bar.thickness).then(carry).then(surface),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(
                    Modifier
                        .weight(1f, fill = !look.floating)
                        .verticalScroll(rememberScrollState())
                        .onSizeChanged { tools = it.height }
                        .padding(vertical = Space.s4),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) { BarGlideHost(bar.vertical, content) }
                if (trailing != null) Column(Modifier.onSizeChanged { pinned = it.height }, horizontalAlignment = Alignment.CenterHorizontally) { trailing() }
            }
        } else {
            Row(
                stretch.height(bar.thickness).then(carry).then(surface),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    Modifier
                        .weight(1f, fill = !look.floating)
                        .horizontalScroll(rememberScrollState())
                        .onSizeChanged { tools = it.width }
                        .padding(horizontal = Space.s4),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) { BarGlideHost(bar.vertical, content) }
                if (trailing != null) Row(Modifier.onSizeChanged { pinned = it.width }, verticalAlignment = Alignment.CenterVertically) { trailing() }
            }
        }
    }
}
