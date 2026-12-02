package com.xnotes.ui.glass

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalContext
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.currentCompositionLocalContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/**
 * The menus a pane shows inside its own window instead of as popups, glass or not, so there is one
 * way they open: a popup is a window of its own, which glass could not see the page from. Each is
 * drawn by [GlassMenuLayer] over the pane, in the order opened.
 */
@Stable
class GlassMenus(internal val window: android.view.View) {
    internal val open = mutableStateListOf<GlassMenuEntry>()
}

/** The pane's in-window menus if a menu here can join them: not from a dialog or popup, which are windows of their own. */
@Composable
internal fun reachableMenus(): GlassMenus? = LocalGlassMenus.current?.takeIf { it.window === androidx.compose.ui.platform.LocalView.current }

/** The pane's in-window menus, or null where menus stay popups (the infinite canvas). */
val LocalGlassMenus = staticCompositionLocalOf<GlassMenus?> { null }

/** Whether this is drawn on a glass menu, where cards are faint plates instead of solid fills. */
val LocalOnGlass = staticCompositionLocalOf { false }

/** One open menu: what opened it, where, and what it holds, all as its caller last composed them. */
@Stable
internal class GlassMenuEntry {
    var anchor by mutableStateOf<Rect?>(null)
    var offset by mutableStateOf(DpOffset.Zero)
    var locals by mutableStateOf<CompositionLocalContext?>(null)
    var onDismiss by mutableStateOf({})
    var container by mutableStateOf(Color.Unspecified)
    var content by mutableStateOf<@Composable ColumnScope.() -> Unit>({})
    var pinned by mutableStateOf(false)
}

/**
 * A menu over the pane's page, opened from the layout it is called in, as material's dropdown is.
 * The caller's composition locals come along, so the content reads its theme and settings as it
 * would in a popup.
 */
@Composable
internal fun GlassMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    offset: DpOffset,
    menus: GlassMenus,
    container: Color,
    pinned: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val entry = remember { GlassMenuEntry() }
    // A box of no size beside the content reads the bounds of the layout the menu hangs off.
    Box(Modifier.onGloballyPositioned { c -> entry.anchor = (c.parentLayoutCoordinates ?: c).boundsInWindow() })
    if (!expanded) return
    val locals = currentCompositionLocalContext
    SideEffect {
        entry.offset = offset
        entry.locals = locals
        entry.onDismiss = onDismissRequest
        entry.container = container
        entry.content = content
        entry.pinned = pinned
    }
    DisposableEffect(menus, entry) {
        menus.open.add(entry)
        onDispose { menus.open.remove(entry) }
    }
}

/** How far a menu keeps in from the pane's edges. */
private val EDGE = 8.dp

/** Draws [menus] over the pane, each beside what opened it, closed by a touch outside it or Back. */
@Composable
fun GlassMenuLayer(menus: GlassMenus) {
    val open = menus.open
    if (open.isEmpty()) return
    var host by remember { mutableStateOf<LayoutCoordinates?>(null) }
    BackHandler(enabled = open.lastOrNull()?.pinned != true) { open.lastOrNull()?.onDismiss?.invoke() }
    Box(Modifier.fillMaxSize().onGloballyPositioned { host = it }) {
        for (entry in open) key(entry) {
            // A touch anywhere off the menu closes it and goes no further, as it would off a popup.
            if (!entry.pinned) Box(
                Modifier.fillMaxSize().pointerInput(entry) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false).consume()
                        entry.onDismiss()
                    }
                },
            )
            GlassMenuSheet(entry, host)
        }
    }
}

@Composable
private fun GlassMenuSheet(entry: GlassMenuEntry, host: LayoutCoordinates?) {
    val locals = entry.locals ?: return
    val shape = MaterialTheme.shapes.large
    val density = LocalDensity.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val rise = remember { Animatable(0f) }
    LaunchedEffect(Unit) { rise.animateTo(1f, spring(dampingRatio = 0.72f, stiffness = 520f)) }
    val glassy = glassHere()
    val edge = LocalPalette.current.border.toComposeColor()
    // Glass where the page passes under it; otherwise the solid sheet a popup menu had.
    val sheet = if (glassy) Modifier.glass(shape, sheet = true) else Modifier.shadow(6.dp, shape).background(entry.container, shape).border(1.dp, edge, shape)
    CompositionLocalProvider(locals) {
        CompositionLocalProvider(LocalOnGlass provides glassy) {
            Column(
                Modifier
                    .placeBy(entry, host, density.run { EDGE.roundToPx() }, rtl)
                    .graphicsLayer {
                        alpha = rise.value.coerceIn(0f, 1f)
                        translationY = (1f - rise.value) * -10.dp.toPx()
                    }
                    .then(sheet)
                    .clip(shape)
                    .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } }
                    // As material's dropdown does: as wide as the widest row, so rows that fill the width stop there.
                    .width(IntrinsicSize.Max)
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = 8.dp),
                content = entry.content,
            )
        }
    }
}

/**
 * Places the sheet as material places a dropdown: under its anchor's start edge, moved by the
 * entry's offset, above the anchor when there is no room below, and kept inside the pane.
 */
private fun Modifier.placeBy(entry: GlassMenuEntry, host: LayoutCoordinates?, edge: Int, rtl: Boolean): Modifier = layout { measurable, constraints ->
    val area = host?.takeIf { it.isAttached }
    val w = area?.size?.width ?: constraints.maxWidth
    val h = area?.size?.height ?: constraints.maxHeight
    val p = measurable.measure(Constraints(maxWidth = (w - 2 * edge).coerceAtLeast(0), maxHeight = (h - 2 * edge).coerceAtLeast(0)))
    val a = entry.anchor?.let { r -> area?.let { Rect(it.windowToLocal(r.topLeft), it.windowToLocal(r.bottomRight)) } }
    val dx = entry.offset.x.roundToPx() * (if (rtl) -1 else 1)
    val dy = entry.offset.y.roundToPx()
    var x = if (a == null) edge else if (rtl) a.right.roundToInt() - p.width + dx else a.left.roundToInt() + dx
    if (x + p.width > w - edge) x = w - edge - p.width
    x = x.coerceAtLeast(edge)
    var y = if (a == null) edge else a.bottom.roundToInt() + dy
    if (a != null && y + p.height > h - edge) {
        val above = a.top.roundToInt() - dy - p.height
        y = if (above >= edge) above else h - edge - p.height
    }
    y = y.coerceAtLeast(edge)
    layout(constraints.maxWidth, constraints.maxHeight) { p.place(x, y) }
}
