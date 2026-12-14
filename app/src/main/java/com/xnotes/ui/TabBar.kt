package com.xnotes.ui

import com.xnotes.ui.theme.TextSize
import com.xnotes.ui.theme.Space
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import com.xnotes.R
import com.xnotes.core.tabs.StripLayout
import com.xnotes.core.tabs.TabStrip
import com.xnotes.core.util.DocumentKind
import com.xnotes.ui.icons.XnotesIcons
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.nested
import com.xnotes.ui.theme.toComposeColor

internal val STRIP_H = 40.dp

private val TAB_H = STRIP_H

private val TAB_TOP = 6.dp

private val TAB_CORNER = 10.dp
private val TAB_FOOT = 8.dp

private val RULE_TOP = 17.dp
private val RULE_H = 12.dp

private val CLOSE_W = 22.dp

private val STRIP_SLACK = 24.dp

private const val LONG_PRESS_MS = 450L
private val GLIDE = CubicBezierEasing(0.2f, 0.8f, 0.2f, 1f)

private val LAYOUT = StripLayout(start = 8f, gap = 4f, minW = 96f, maxW = 200f)

private val TITLE = TextStyle(fontSize = TextSize.body, fontWeight = FontWeight.Medium)

internal enum class DragKind { TAB, PAIR, HALF }

internal data class StripDrag(val id: Long, val kind: DragKind, val grab: Float, val x: Float, val y: Float)

internal class Landing(val x: Float, val y: Float, val w: Float, val h: Float, val label: Int, val icon: ImageVector, val drop: () -> Unit)

@Stable
internal class TabBarState {
    var drag by mutableStateOf<StripDrag?>(null)
    var menuFor by mutableStateOf<Long?>(null)

    var areaW by mutableStateOf(0f)
    var areaH by mutableStateOf(0f)

    var draggedW by mutableStateOf(0f)

    var sideBySide by mutableStateOf(true)
}

internal fun stripShown(tabs: OpenTabs, tray: Tray): Boolean {
    if (tabs.home || tabs.hidden || tabs.strip.order.isEmpty()) return false
    val manyTabs = tabs.strip.order.size >= 2 && (tabs.enabled || tabs.strip.order.size > tabs.strip.shown.size)
    return manyTabs || tray.items.isNotEmpty()
}

private class StripFrame(
    val strip: TabStrip,
    val units: List<List<Long>>,
    val widths: Map<Long, Float>,
    val placed: StripLayout.Result,
    val closable: Boolean,
    val scroll: Float,
    val width: Float,
    val overflow: Boolean,
)

@Composable
internal fun TabBar(editor: Editor, bar: TabBarState, onClose: (List<Long>) -> Unit) {
    val tabs = editor.tabs
    val strip = tabs.strip
    val palette = LocalPalette.current
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    var renaming by remember { mutableStateOf<Editor?>(null) }
    var scroll by remember { mutableStateOf(0f) }
    // As in a browser: the strip is a step darker (or lighter, at night) than the toolbar, and the
    // tab on screen takes the toolbar's own colour and runs down into it.
    val panel = palette.panel.toComposeColor()
    val stripBg = palette.surface.toComposeColor()

    Row(
        Modifier
            .fillMaxWidth()
            .height(STRIP_H)
            .background(stripBg),
    ) {
    BoxWithConstraints(Modifier.weight(1f).fillMaxHeight()) {
        val width = maxWidth.value
        val drag = bar.drag
        val cur = strip.current
        val shown = strip.shown
        val closable = drag == null
        val titles = strip.order.associateWith { tabs.titleOf(it) }
        val unsaved = strip.order.filter { tabs.needsSaving(it) }.toSet()
        val recording = strip.order.filter { tabs.recording(it) }.toSet()
        val all = strip.units()
        val widths = LAYOUT.widths(all, width)

        // While a drag is on, its unit (or half) leaves the row and a gap opens where it would land.
        var units = all
        var holeAt = -1
        var holeW = 0f
        if (drag != null) {
            val unit = all.firstOrNull { drag.id in it } ?: listOf(drag.id)
            if (drag.kind == DragKind.HALF && unit.size == 2) {
                val (rest, from) = strip.withoutHalf(drag.id)
                units = rest
                holeW = widths[drag.id] ?: 0f
                holeAt = from
            } else {
                units = all.filter { it != unit }
                holeW = LAYOUT.unitWidth(unit, widths)
                holeAt = all.indexOf(unit)
            }
            if (drag.y <= STRIP_H.value + STRIP_SLACK.value) {
                holeAt = LAYOUT.insertionIndex(units, widths, drag.x - drag.grab + holeW / 2 + scroll)
            }
        }
        val placed = LAYOUT.place(units, widths, holeAt, holeW)
        val overflow = placed.trackW > width
        val maxScroll = (placed.trackW - width).coerceAtLeast(0f)
        val curTab = placed.tabs.firstOrNull { it.id == cur }
        var previousShown by remember(width, strip.order) { mutableStateOf(emptyList<Long>()) }
        LaunchedEffect(shown, strip.order, width) {
            val leavingPair = previousShown.size == 2 && !strip.split && cur in previousShown
            previousShown = shown
            scroll = scroll.coerceIn(0f, maxScroll)
            if (leavingPair || !overflow || drag != null) return@LaunchedEffect
            if (curTab == null) return@LaunchedEffect
            val pair = placed.units.firstOrNull { it.ids.size == 2 && cur in it.ids && it.w <= width }
            val left = pair?.x ?: curTab.x
            val right = left + (pair?.w ?: curTab.w)
            if (right > scroll + width) scroll = (right - width).coerceIn(0f, maxScroll)
            if (left < scroll) scroll = left.coerceIn(0f, maxScroll)
        }
        bar.draggedW = holeW
        val frame = StripFrame(strip, units, widths, placed, closable, scroll, width, overflow)
        val frameNow = rememberUpdatedState(frame)

        val curPair = if (strip.split) placed.units.firstOrNull { it.ids.size == 2 && it.ids[0] == strip.a && it.ids[1] == strip.b } else null
        val anyShown = placed.tabs.firstOrNull { it.id in shown }

        // The pair on screen, or the tab, sits in a pill that glides to each new pick.
        val indX: Float
        val indW: Float
        val indFill: Color
        val indOn: Boolean
        when {
            curPair != null && curTab != null -> { indX = curPair.x; indW = curPair.w; indFill = panel; indOn = true }
            curTab != null -> { indX = curTab.x; indW = curTab.w; indFill = panel; indOn = true }
            anyShown != null -> { indX = anyShown.x; indW = anyShown.w; indFill = panel; indOn = true }
            else -> { indX = 0f; indW = 0f; indFill = panel; indOn = false }
        }
        // Nothing on the strip moves on its own: a switch, a close or a drop lands at once. Only while
        // a drag is on do the tabs slide, parting where the dragged one would go.
        val move: AnimationSpec<Float> = if (drag != null) tween(200, easing = GLIDE) else snap()
        val ix by animateFloatAsState(indX, move, label = "indX")
        val iw by animateFloatAsState(indW, move, label = "indW")
        val ifill = indFill

        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val f = frameNow.value
                        val px = density.density
                        val x0 = down.position.x / px + f.scroll
                        val hit = f.placed.tabs.firstOrNull { x0 >= it.x && x0 < it.x + it.w } ?: return@awaitEachGesture
                        down.consume()
                        val onCross = f.closable && x0 >= hit.x + hit.w - CLOSE_W.value - 2f
                        val slop = viewConfiguration.touchSlop
                        val first = withTimeoutOrNull(LONG_PRESS_MS) { pressOutcome(down.id, down.position, slop) }
                        var longed = false
                        var outcome = first
                        if (first == null) {
                            longed = true
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            bar.menuFor = hit.id
                            outcome = pressOutcome(down.id, down.position, slop)
                        }
                        when (outcome) {
                            PRESS_UP -> if (!longed) {
                                if (onCross) onClose(listOf(hit.id)) else tabs.select(hit.id)
                            }
                            PRESS_MOVED -> {
                                bar.menuFor = null
                                val paired = f.strip.mateOf(hit.id) != null
                                val kind = when {
                                    !paired -> DragKind.TAB
                                    longed -> DragKind.HALF
                                    else -> DragKind.PAIR
                                }
                                // A strip wider than the window scrolls under a plain sideways drag; a long-press picks up.
                                if (f.overflow && !longed) {
                                    var last = down.position.x
                                    trackUntilUp(down.id) { p ->
                                        scroll = (scroll - (p.x - last) / px).coerceIn(0f, (frameNow.value.placed.trackW - frameNow.value.width).coerceAtLeast(0f))
                                        last = p.x
                                    }
                                    return@awaitEachGesture
                                }
                                val box = f.placed.units.firstOrNull { hit.id in it.ids }
                                val grab = if (kind == DragKind.PAIR && box != null) x0 - box.x else x0 - hit.x
                                bar.drag = StripDrag(hit.id, kind, grab, down.position.x / px, down.position.y / px)
                                var lastX = down.position.x / px
                                var lastY = down.position.y / px
                                val ended = trackUntilUp(down.id) { p ->
                                    lastX = p.x / px
                                    lastY = p.y / px
                                    bar.drag = bar.drag?.copy(x = lastX, y = lastY)
                                }
                                val d = bar.drag
                                bar.drag = null
                                if (ended && d != null) drop(tabs, bar, d.copy(x = lastX, y = lastY), frameNow.value, editor)
                            }
                            else -> Unit
                        }
                    }
                },
        ) {
            // Hairlines part lone tabs off screen from each other; a pair has a box of its own.
            placed.units.forEachIndexed { i, u ->
                if (i == 0) return@forEachIndexed
                val prev = placed.units[i - 1]
                val lit = u.ids.any { it in shown } || prev.ids.any { it in shown }
                if (u.ids.size > 1 || prev.ids.size > 1 || lit || u.x - (prev.x + prev.w) > LAYOUT.gap + 1f) return@forEachIndexed
                Box(Modifier.offset((u.x - 2f - scroll).dp, RULE_TOP).size(1.dp, RULE_H).background(palette.border.toComposeColor()))
            }
            if (indOn) {
                // The tab, or the pair, on screen: rounded at the top, flaring into the toolbar at the foot.
                Box(Modifier.offset((ix - scroll).dp - TAB_FOOT, 0.dp).size(iw.dp + TAB_FOOT * 2, TAB_H).drawBehind { drawActiveTab(ifill) })
            }
            for (u in placed.units) {
                if (u.ids.size != 2) continue
                key("pair", u.ids[0]) {
                    val on = curPair != null && u.ids[0] == curPair.ids[0]
                    // Off screen a pair is one faint rounded block, its halves parted by a hairline; on screen the
                    // tab shape takes over, with the hairline still between its halves.
                    val line = palette.border.toComposeColor()
                    val wash = if (on) Color.Transparent else palette.border.toComposeColor().copy(alpha = 0.45f)
                    val bx by animateFloatAsState(u.x, move, label = "pairX")
                    val bw by animateFloatAsState(u.w, move, label = "pairW")
                    val mid = (u.x + LAYOUT.gap / 2 + (widths[u.ids[0]] ?: 0f))
                    val mx by animateFloatAsState(mid, move, label = "pairMid")
                    Box(Modifier.offset((bx - scroll).dp, TAB_TOP + Space.s4).size(bw.dp, TAB_H - TAB_TOP - Space.s8).background(wash, RoundedCornerShape(TAB_CORNER)))
                    Box(Modifier.offset((mx - scroll).dp, RULE_TOP).size(1.dp, RULE_H).background(line))
                }
            }
            for (t in placed.tabs) {
                key(t.id) {
                    val tx by animateFloatAsState(t.x, move, label = "tabX")
                    val tw by animateFloatAsState(t.w, move, label = "tabW")
                    StripTab(
                        title = titles[t.id].orEmpty(),
                        kind = tabs[t.id]?.kind ?: DocumentKind.NOTE,
                        current = t.id == cur,
                        lit = t.id in shown,
                        half = t.half,
                        unsaved = t.id in unsaved,
                        recording = t.id in recording,
                        closable = closable,
                        description = describe(tabs, t.id, cur, shown, titles),
                        closeLabel = stringResource(R.string.tab_close_named, titles[t.id].orEmpty()),
                        modifier = Modifier.offset((tx - scroll).dp, 0.dp).size(tw.dp, TAB_H),
                    )
                }
            }
            if (overflow && scroll > 0f) {
                Box(Modifier.size(32.dp, STRIP_H).background(Brush.horizontalGradient(listOf(stripBg, stripBg.copy(alpha = 0f)))))
            }
            if (overflow && scroll < maxScroll) {
                Box(Modifier.align(Alignment.TopEnd).size(32.dp, STRIP_H).background(Brush.horizontalGradient(listOf(stripBg.copy(alpha = 0f), stripBg))))
            }
            bar.menuFor?.let { id ->
                val at = placed.tabs.firstOrNull { it.id == id }?.x ?: LAYOUT.start
                Box(Modifier.offset((at - scroll).dp, STRIP_H)) {
                    TabMenu(tabs, strip, id, onDismiss = { bar.menuFor = null }, onClose = onClose, onRename = { pane -> renaming = pane })
                }
            }
        }
    }
    TrayCells(editor)
    }

    renaming?.let { pane ->
        val failed = stringResource(R.string.err_rename_note)
        RenameDialog(
            initial = pane.title,
            onConfirm = { name ->
                renaming = null
                if (pane.canvasOpen || !pane.renameCurrentDocument(name)) editor.message = failed else tabs.renamed(pane)
            },
            onDismiss = { renaming = null },
        )
    }
}

@Composable
private fun describe(tabs: OpenTabs, id: Long, cur: Long?, shown: List<Long>, titles: Map<Long, String>): String {
    val title = titles[id].orEmpty()
    val mate = tabs.strip.mateOf(id)
    return when {
        id == cur -> stringResource(R.string.tab_current, title)
        id in shown -> stringResource(R.string.tab_other_pane, title)
        mate != null -> stringResource(R.string.tab_paired, title, titles[mate].orEmpty())
        else -> title
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawActiveTab(fill: Color) {
    val f = TAB_FOOT.toPx()
    val r = TAB_CORNER.toPx()
    val t = TAB_TOP.toPx()
    val w = size.width
    val h = size.height
    val path = androidx.compose.ui.graphics.Path().apply {
        moveTo(0f, h)
        quadraticTo(f, h, f, h - f)
        lineTo(f, t + r)
        quadraticTo(f, t, f + r, t)
        lineTo(w - f - r, t)
        quadraticTo(w - f, t, w - f, t + r)
        lineTo(w - f, h - f)
        quadraticTo(w - f, h, w, h)
        close()
    }
    drawPath(path, fill)
}

@Composable
private fun StripTab(
    title: String,
    kind: DocumentKind,
    current: Boolean,
    lit: Boolean,
    half: Boolean,
    unsaved: Boolean,
    recording: Boolean,
    closable: Boolean,
    description: String,
    closeLabel: String,
    modifier: Modifier,
) {
    val palette = LocalPalette.current
    val fg = (if (current || lit) palette.text else palette.textDim).toComposeColor()
    val iconTint = fg
    BoxWithConstraints(modifier.semantics { contentDescription = description }.padding(top = TAB_TOP)) {
        // The ✕ sits at the tab's end, outside the row, so the title never shares its room with a spacer.
        Row(
            Modifier
                .fillMaxSize()
                .padding(start = if (half) Space.s6 else Space.s8, end = if (closable) CLOSE_W + Space.s6 else Space.s8),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.s6),
        ) {
            Icon(kindIcon(kind), contentDescription = null, tint = iconTint, modifier = Modifier.size(15.dp))
            Text(
                title,
                style = TITLE,
                color = fg,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (unsaved) Box(Modifier.size(5.dp).background(fg, CircleShape))
            if (recording) {
                Box(
                    Modifier
                        .size(11.dp)
                        .background(palette.danger.toComposeColor().copy(alpha = 0.22f), CircleShape)
                        .padding(Space.s2)
                        .background(palette.danger.toComposeColor(), CircleShape),
                )
            }
        }
        if (closable) {
            Box(
                Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = Space.s2)
                    .size(CLOSE_W)
                    .clip(CircleShape)
                    .semantics { contentDescription = closeLabel },
                contentAlignment = Alignment.Center,
            ) {
                Icon(XnotesIcons.close, contentDescription = null, tint = fg, modifier = Modifier.size(13.dp))
            }
        }
    }
}

private fun kindIcon(kind: DocumentKind): ImageVector = when (kind) {
    DocumentKind.CANVAS -> XnotesIcons.canvas
    DocumentKind.PDF -> XnotesIcons.pdf
    else -> XnotesIcons.file
}

@Composable
private fun TabMenu(
    tabs: OpenTabs,
    strip: TabStrip,
    id: Long,
    onDismiss: () -> Unit,
    onClose: (List<Long>) -> Unit,
    onRename: (Editor) -> Unit,
) {
    val paired = strip.mateOf(id) != null
    val inFolder = tabs.inFolder(id)
    DropdownMenu(expanded = true, onDismissRequest = onDismiss) {
        MenuItem(stringResource(R.string.tab_close), XnotesIcons.close) { onDismiss(); onClose(listOf(id)) }
        MenuItem(stringResource(R.string.tab_close_others), XnotesIcons.closeOthers, enabled = strip.othersThan(id).isNotEmpty()) {
            onDismiss(); onClose(strip.othersThan(id))
        }
        MenuItem(stringResource(R.string.tab_close_right), XnotesIcons.closeRight, enabled = strip.rightOf(id).isNotEmpty()) {
            onDismiss(); onClose(strip.rightOf(id))
        }
        MenuDivider()
        // A lone tab opens beside another by being dragged onto a half of the window, not from here.
        if (paired) MenuItem(stringResource(R.string.tab_separate), XnotesIcons.separate) { onDismiss(); tabs.separate(id) }
        MenuItem(stringResource(R.string.tab_show_in_folder), XnotesIcons.folder, enabled = inFolder) { onDismiss(); tabs.showInFolder(id) }
        MenuItem(stringResource(R.string.rename), XnotesIcons.edit) { onDismiss(); tabs.reveal(id) { pane -> onRename(pane) } }
    }
}

private const val PRESS_UP = 1
private const val PRESS_MOVED = 2
private const val PRESS_GONE = 3

private suspend fun AwaitPointerEventScope.pressOutcome(id: PointerId, start: Offset, slop: Float): Int {
    while (true) {
        val e = awaitPointerEvent()
        val c = e.changes.firstOrNull { it.id == id } ?: return PRESS_GONE
        if (!c.pressed) {
            c.consume()
            return PRESS_UP
        }
        if ((c.position - start).getDistance() > slop) return PRESS_MOVED
    }
}

private suspend fun AwaitPointerEventScope.trackUntilUp(id: PointerId, onMove: (Offset) -> Unit): Boolean {
    while (true) {
        val e = awaitPointerEvent()
        val c = e.changes.firstOrNull { it.id == id } ?: return false
        c.consume()
        if (!c.pressed) return true
        onMove(c.position)
    }
}

private fun drop(tabs: OpenTabs, bar: TabBarState, d: StripDrag, f: StripFrame, editor: Editor) {
    if (d.y <= STRIP_H.value + STRIP_SLACK.value) {
        val slot = LAYOUT.insertionIndex(f.units, f.widths, d.x - d.grab + bar.draggedW / 2 + f.scroll)
        when (d.kind) {
            DragKind.HALF -> tabs.detach(d.id, slot)
            else -> tabs.moveUnit(d.id, slot)
        }
        return
    }
    landing(tabs, d, bar.areaW, bar.areaH, bar.sideBySide, editor)?.drop?.invoke()
}

internal fun landing(tabs: OpenTabs, d: StripDrag, w: Float, h: Float, sideBySide: Boolean, editor: Editor): Landing? {
    val strip = tabs.strip
    if (d.y <= STRIP_H.value + STRIP_SLACK.value || d.kind == DragKind.PAIR || w <= 0f) return null
    val top = STRIP_H.value
    val full = if (sideBySide) w else h - top
    val firstExtent = if (strip.split) full * editor.splitRatio.coerceIn(0.18f, 0.82f) else full / 2f
    val along = if (sideBySide) d.x else d.y - top
    val second = along > firstExtent
    fun box(inSecond: Boolean, label: Int, icon: ImageVector, act: () -> Unit): Landing {
        val start = if (inSecond) firstExtent else 0f
        val extent = if (inSecond) full - firstExtent else firstExtent
        val m = 8f
        return if (sideBySide) Landing(start + m, top + m, extent - 2 * m, h - top - 2 * m, label, icon, act)
        else Landing(m, top + start + m, w - 2 * m, extent - 2 * m, label, icon, act)
    }
    return when (d.kind) {
        DragKind.HALF -> {
            val inSplit = strip.split && (strip.a == d.id || strip.b == d.id)
            if (!inSplit || (strip.b == d.id) == second) null
            else box(second, R.string.tab_swap_sides, XnotesIcons.swapSides) { tabs.swapSides(d.id) }
        }
        // Only where letting go would change something: a lone tab on screen needs a lone tab to pair with.
        else -> when {
            strip.join(d.id, right = second) == strip -> null
            strip.split -> box(second, R.string.tab_show_here, XnotesIcons.split) { tabs.join(d.id, right = second) }
            // The halves lit are halves, so the split they open is too.
            else -> box(second, R.string.tab_open_beside, XnotesIcons.split) { editor.splitRatio = 0.5f; tabs.join(d.id, right = second) }
        }
    }
}

@Composable
internal fun TabDragLayer(editor: Editor, bar: TabBarState) {
    val tabs = editor.tabs
    val palette = LocalPalette.current
    val small = MaterialTheme.shapes.small
    val large = MaterialTheme.shapes.large
    val density = LocalDensity.current
    val halfShape = remember(small, density) { small.nested(2.dp, density) }
    bar.sideBySide = LocalConfiguration.current.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    BoxWithConstraints(Modifier.fillMaxSize()) {
        bar.areaW = maxWidth.value
        bar.areaH = maxHeight.value
        val d = bar.drag ?: return@BoxWithConstraints
        landing(tabs, d, maxWidth.value, maxHeight.value, bar.sideBySide, editor)?.let { land ->
            Box(
                Modifier
                    .offset(land.x.dp, land.y.dp)
                    .size(land.w.dp, land.h.dp)
                    .background(palette.accent.toComposeColor().copy(alpha = 0.10f), large)
                    .border(2.dp, palette.accent.toComposeColor(), large),
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    Modifier
                        .height(36.dp)
                        .background(palette.accent.toComposeColor(), large)
                        .padding(horizontal = Space.s16),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Space.s8),
                ) {
                    Icon(land.icon, contentDescription = null, tint = palette.onAccent.toComposeColor(), modifier = Modifier.size(18.dp))
                    Text(stringResource(land.label), color = palette.onAccent.toComposeColor(), fontSize = TextSize.bodyLarge, fontWeight = FontWeight.Medium)
                }
            }
        }
        val inStrip = d.y <= STRIP_H.value + STRIP_SLACK.value
        val ids = if (d.kind == DragKind.PAIR) tabs.strip.unitOf(d.id) else listOf(d.id)
        val w = bar.draggedW
        Row(
            Modifier
                .offset((d.x - d.grab).dp, if (inStrip) 0.dp else (d.y - TAB_H.value / 2).dp)
                .size(w.dp, TAB_H)
                .scale(1.04f)
                .background(palette.surfaceHi.toComposeColor(), small)
                .border(1.dp, palette.border.toComposeColor(), small)
                .padding(horizontal = 1.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.s2),
        ) {
            for (id in ids) {
                Row(
                    Modifier
                        .then(if (ids.size == 2) Modifier.weight(1f) else Modifier.fillMaxWidth())
                        .fillMaxHeight()
                        .clip(halfShape)
                        .padding(start = Space.s6, end = Space.s8),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Space.s6),
                ) {
                    Icon(kindIcon(tabs[id]?.kind ?: DocumentKind.NOTE), contentDescription = null, tint = palette.accent.toComposeColor(), modifier = Modifier.size(15.dp))
                    Text(tabs.titleOf(id), style = TITLE, color = palette.text.toComposeColor(), maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
