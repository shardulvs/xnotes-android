package com.xnotes.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xnotes.R
import com.xnotes.core.tools.ToolbarItem
import com.xnotes.core.tools.ToolbarLayout
import com.xnotes.core.tools.ToolbarSection
import com.xnotes.ui.icons.XnotesIcons
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor
import kotlinx.coroutines.delay

/**
 * One bar's arranger, a Preferences page of its own: a row per section, its tools as chips. A tap
 * shows or hides a tool and a long press drags it, within or across sections; a section moves by
 * its grip. The lifted chip or section floats at the page's root, over the scroll, so nothing clips it.
 */
@Composable
internal fun ToolbarArrangePage(editor: Editor, canvas: Boolean, onBack: () -> Unit) {
    val palette = LocalPalette.current
    val layout = if (canvas) editor.canvasToolbarLayout else editor.toolbarLayout
    fun current(): ToolbarLayout = if (canvas) editor.canvasToolbarLayout else editor.toolbarLayout
    fun apply(next: ToolbarLayout) {
        if (canvas) editor.applyCanvasToolbarLayout(next) else editor.applyToolbarLayout(next)
    }
    val scroll = rememberScrollState()
    // Bounds are plain maps read only at drag time; what is observed is the lifted thing, the finger and the slot.
    var dragItem by remember { mutableStateOf<ToolbarItem?>(null) }
    var dragSection by remember { mutableStateOf<Int?>(null) }
    var dragFinger by remember { mutableStateOf(Offset.Zero) }
    var dragGrab by remember { mutableStateOf(Offset.Zero) }
    var dropTarget by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var sectionDropTarget by remember { mutableStateOf<Int?>(null) }
    val chipBounds = remember { mutableMapOf<ToolbarItem, Rect>() }
    val sectionBounds = remember { mutableMapOf<Int, Rect>() }
    val gripBounds = remember { mutableMapOf<Int, Rect>() }
    var pageTopLeft by remember { mutableStateOf(Offset.Zero) }
    var viewport by remember { mutableStateOf(Rect.Zero) }
    fun retarget() {
        if (dragItem != null) dropTarget = toolbarDropTarget(current(), dragFinger, chipBounds, sectionBounds)
        if (dragSection != null) sectionDropTarget = sectionDropTarget(current(), dragFinger, sectionBounds)
    }

    Box(Modifier.fillMaxSize().onGloballyPositioned { pageTopLeft = it.boundsInRoot().topLeft }) {
        Column(
            Modifier.fillMaxSize().onGloballyPositioned { viewport = it.boundsInRoot() }.verticalScroll(scroll),
        ) {
            Column(Modifier.widthIn(max = 680.dp).fillMaxWidth().padding(bottom = 48.dp)) {
                PrefPageTitle(
                    stringResource(if (canvas) R.string.pref_canvas_toolbar else R.string.pref_note_toolbar),
                    onBack,
                    stringResource(R.string.pref_arrange_info),
                )
                PanelCard(padding = PaddingValues(0.dp)) {
                    layout.sections.forEachIndexed { sec, section ->
                        if (dragSection != null && sectionDropTarget == sec) SectionCaret() else if (sec > 0) CardDivider()
                        SectionRow(
                            index = sec,
                            section = section,
                            canDelete = layout.sections.size > 1,
                            dimmed = dragSection == sec,
                            dragItem = dragItem,
                            dropTarget = dropTarget,
                            onBounds = { sectionBounds[sec] = it },
                            onGripBounds = { gripBounds[sec] = it },
                            onChipBounds = { item, r -> chipBounds[item] = r },
                            onToggle = { i -> apply(current().toggleVisible(sec, i)) },
                            onDelete = { apply(current().removeSection(sec)) },
                            onChipDragStart = { item, local ->
                                dragItem = item
                                dragGrab = local
                                dragFinger = (chipBounds[item]?.topLeft ?: Offset.Zero) + local
                                retarget()
                            },
                            onChipDrop = {
                                val target = dropTarget
                                val moving = dragItem
                                if (target != null && moving != null) {
                                    val cur = current()
                                    val from = cur.sections.indexOfFirst { s -> s.entries.any { it.item == moving } }
                                    val at = if (from >= 0) cur.sections[from].entries.indexOfFirst { it.item == moving } else -1
                                    if (from >= 0 && at >= 0) apply(cur.moveItem(from, at, target.first, target.second))
                                }
                                dragItem = null
                                dropTarget = null
                            },
                            onSectionDragStart = { local ->
                                dragSection = sec
                                val grip = gripBounds[sec]?.topLeft ?: Offset.Zero
                                dragFinger = grip + local
                                dragGrab = dragFinger - (sectionBounds[sec]?.topLeft ?: Offset.Zero)
                                retarget()
                            },
                            onSectionDrop = {
                                val from = dragSection
                                val insertAt = sectionDropTarget
                                if (from != null && insertAt != null) {
                                    val cur = current()
                                    val to = (if (insertAt > from) insertAt - 1 else insertAt).coerceIn(0, cur.sections.lastIndex)
                                    if (to != from) apply(cur.moveSection(from, to))
                                }
                                dragSection = null
                                sectionDropTarget = null
                            },
                            onDrag = { delta -> dragFinger += delta; retarget() },
                            onCancel = {
                                dragItem = null
                                dropTarget = null
                                dragSection = null
                                sectionDropTarget = null
                            },
                        )
                    }
                    if (dragSection != null && sectionDropTarget == layout.sections.size) SectionCaret() else CardDivider()
                    AddSectionRow { apply(current().addSection()) }
                }
                Text(
                    stringResource(R.string.pref_arrange_hint),
                    color = palette.textDim.toComposeColor(),
                    fontSize = 12.5.sp,
                    lineHeight = 17.sp,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp),
                )
                PrefResetPage(stringResource(R.string.pref_reset_toolbar)) { apply(if (canvas) ToolbarLayout.CANVAS_DEFAULT else ToolbarLayout.DEFAULT) }
            }
        }
        val gx = (dragFinger.x - dragGrab.x - pageTopLeft.x).toInt()
        val gy = (dragFinger.y - dragGrab.y - pageTopLeft.y).toInt()
        val chip = dragItem
        val lifted = dragSection?.let { layout.sections.getOrNull(it) }
        val liftedWidth = dragSection?.let { sectionBounds[it]?.width }
        if (chip != null) {
            Box(Modifier.offset { IntOffset(gx, gy) }) { ChipFace(chip, visible = true, lifted = true) }
        } else if (lifted != null && liftedWidth != null) {
            Box(Modifier.offset { IntOffset(gx, gy) }) { SectionGhost(lifted, liftedWidth) }
        }
    }

    // Near the top or bottom of the page while dragging, ease the page along so every slot can be reached.
    LaunchedEffect(dragItem != null || dragSection != null) {
        while (dragItem != null || dragSection != null) {
            val band = 90f
            val y = dragFinger.y
            val delta = when {
                y < viewport.top + band -> -((viewport.top + band - y) / band) * 14f
                y > viewport.bottom - band -> ((y - (viewport.bottom - band)) / band) * 14f
                else -> 0f
            }
            if (delta != 0f) {
                scroll.scrollBy(delta)
                retarget()
            }
            delay(16L)
        }
    }
}

/** "26 tools in 9 sections": what [layout] puts on its bar. */
@Composable
internal fun toolbarSummary(layout: ToolbarLayout): String {
    val tools = layout.sections.sumOf { it.visibleEntries.size }
    val sections = layout.visibleSections.size
    return stringResource(
        R.string.pref_tools_in,
        androidx.compose.ui.res.pluralStringResource(R.plurals.pref_tools, tools, tools),
        androidx.compose.ui.res.pluralStringResource(R.plurals.pref_sections, sections, sections),
    )
}

/**
 * Resolve the drop slot (sectionIndex, entryIndex) for a finger position in root coordinates. The
 * section is the row the finger is inside, else the nearest row. Within it, the first chip the
 * finger sits "before" (an earlier line, or left of its centre on the same line) wins; an empty row
 * takes slot 0. Returns null only when no row has been measured yet.
 */
internal fun toolbarDropTarget(
    layout: ToolbarLayout,
    finger: Offset,
    chipBounds: Map<ToolbarItem, Rect>,
    sectionBounds: Map<Int, Rect>,
): Pair<Int, Int>? {
    var sec = layout.sections.indices.firstOrNull { sectionBounds[it]?.contains(finger) == true } ?: -1
    if (sec < 0) {
        var best = Float.MAX_VALUE
        for (i in layout.sections.indices) {
            val r = sectionBounds[i] ?: continue
            val dx = maxOf(r.left - finger.x, 0f, finger.x - r.right)
            val dy = maxOf(r.top - finger.y, 0f, finger.y - r.bottom)
            val d = dx * dx + dy * dy
            if (d < best) { best = d; sec = i }
        }
    }
    if (sec < 0) return null
    val entries = layout.sections[sec].entries
    if (entries.isEmpty()) return sec to 0
    fun before(r: Rect): Boolean = finger.y < r.top || (finger.y <= r.bottom && finger.x < r.center.x)
    for (idx in entries.indices) {
        val r = chipBounds[entries[idx].item] ?: continue
        if (before(r)) return sec to idx
    }
    return sec to entries.size
}

/** The section insertion index (0..size) for a finger position in root coordinates: before the first row whose middle is below it. */
private fun sectionDropTarget(layout: ToolbarLayout, finger: Offset, sectionBounds: Map<Int, Rect>): Int {
    for (sec in layout.sections.indices) {
        val r = sectionBounds[sec] ?: continue
        if (finger.y < r.center.y) return sec
    }
    return layout.sections.size
}

/** One section: its grip, its tools, and a way to remove it while others are left. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SectionRow(
    index: Int,
    section: ToolbarSection,
    canDelete: Boolean,
    dimmed: Boolean,
    dragItem: ToolbarItem?,
    dropTarget: Pair<Int, Int>?,
    onBounds: (Rect) -> Unit,
    onGripBounds: (Rect) -> Unit,
    onChipBounds: (ToolbarItem, Rect) -> Unit,
    onToggle: (Int) -> Unit,
    onDelete: () -> Unit,
    onChipDragStart: (ToolbarItem, Offset) -> Unit,
    onChipDrop: () -> Unit,
    onSectionDragStart: (Offset) -> Unit,
    onSectionDrop: () -> Unit,
    onDrag: (Offset) -> Unit,
    onCancel: () -> Unit,
) {
    val palette = LocalPalette.current
    val dragging = dragItem != null
    val targeted = dragging && dropTarget?.first == index
    Row(
        Modifier
            .fillMaxWidth()
            .alpha(if (dimmed) 0.35f else 1f)
            .onGloballyPositioned { onBounds(it.boundsInRoot()) }
            .background(if (targeted) panelColors().raised.copy(alpha = 0.5f) else androidx.compose.ui.graphics.Color.Transparent)
            .heightIn(min = 60.dp)
            .padding(start = 6.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Grip(index, onGripBounds, onSectionDragStart, onDrag, onSectionDrop, onCancel)
        Spacer(Modifier.width(6.dp))
        if (section.entries.isEmpty()) {
            Text(
                stringResource(R.string.drop_here),
                color = (if (dragging && dropTarget == index to 0) palette.accent else palette.textDim).toComposeColor(),
                fontSize = 13.sp,
                modifier = Modifier.weight(1f).padding(horizontal = 6.dp),
            )
        } else {
            FlowRow(
                Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                section.entries.forEachIndexed { i, entry ->
                    if (dragging && dropTarget == index to i) InsertionCaret()
                    ChipCell(
                        item = entry.item,
                        visible = entry.visible,
                        dragging = dragItem == entry.item,
                        onTap = { onToggle(i) },
                        onDragStart = { local -> onChipDragStart(entry.item, local) },
                        onDrag = onDrag,
                        onDrop = onChipDrop,
                        onCancel = onCancel,
                        onBounds = { onChipBounds(entry.item, it) },
                    )
                }
                if (dragging && dropTarget == index to section.entries.size) InsertionCaret()
            }
        }
        if (canDelete) {
            val delete = stringResource(R.string.delete_section)
            Tooltip(delete) {
                Box(
                    Modifier.size(40.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onDelete),
                    contentAlignment = Alignment.Center,
                ) { Icon(XnotesIcons.close, delete, tint = palette.textDim.toComposeColor(), modifier = Modifier.size(16.dp)) }
            }
        }
    }
}

/** The handle a section moves by: a drag on it starts at once, with no long press. */
@Composable
private fun Grip(
    index: Int,
    onBounds: (Rect) -> Unit,
    onDragStart: (Offset) -> Unit,
    onDrag: (Offset) -> Unit,
    onDrop: () -> Unit,
    onCancel: () -> Unit,
) {
    val dStart by rememberUpdatedState(onDragStart)
    val dMove by rememberUpdatedState(onDrag)
    val dEnd by rememberUpdatedState(onDrop)
    val dCancel by rememberUpdatedState(onCancel)
    val label = stringResource(R.string.pref_move_section, index + 1)
    Box(
        Modifier
            .size(32.dp, 40.dp)
            .onGloballyPositioned { onBounds(it.boundsInRoot()) }
            .semantics { contentDescription = label }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { dStart(it) },
                    onDrag = { change, delta -> change.consume(); dMove(delta) },
                    onDragEnd = { dEnd() },
                    onDragCancel = { dCancel() },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(XnotesIcons.grip, null, tint = LocalPalette.current.textDim.toComposeColor(), modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun ChipCell(
    item: ToolbarItem,
    visible: Boolean,
    dragging: Boolean,
    onTap: () -> Unit,
    onDragStart: (Offset) -> Unit,
    onDrag: (Offset) -> Unit,
    onDrop: () -> Unit,
    onCancel: () -> Unit,
    onBounds: (Rect) -> Unit,
) {
    // The pointerInput blocks key on the stable item, so they capture the first-composition
    // lambdas; rememberUpdatedState keeps the gestures calling the latest callbacks instead.
    val tap by rememberUpdatedState(onTap)
    val dStart by rememberUpdatedState(onDragStart)
    val dMove by rememberUpdatedState(onDrag)
    val dEnd by rememberUpdatedState(onDrop)
    val dCancel by rememberUpdatedState(onCancel)
    ChipFace(
        item = item,
        visible = visible,
        modifier = Modifier
            .alpha(if (dragging) 0.15f else 1f)
            .onGloballyPositioned { onBounds(it.boundsInRoot()) }
            .pointerInput(item) { detectTapGestures(onTap = { tap() }) }
            .pointerInput(item) {
                detectDragGesturesAfterLongPress(
                    onDragStart = { dStart(it) },
                    onDrag = { _, delta -> dMove(delta) },
                    onDragEnd = { dEnd() },
                    onDragCancel = { dCancel() },
                )
            },
    )
}

/** A tool's chip: raised while it is on the bar, an outline while it is hidden, ringed in the accent while lifted. */
@Composable
private fun ChipFace(item: ToolbarItem, visible: Boolean, modifier: Modifier = Modifier, lifted: Boolean = false) {
    val palette = LocalPalette.current
    val shape = MaterialTheme.shapes.small
    Box(
        modifier
            .height(36.dp)
            .then(if (lifted) Modifier.shadow(8.dp, shape) else Modifier)
            .clip(shape)
            .then(
                when {
                    lifted -> Modifier.background(panelColors().raised).border(1.dp, palette.accent.toComposeColor(), shape)
                    visible -> Modifier.background(panelColors().raised)
                    else -> Modifier.border(1.dp, palette.border.toComposeColor(), shape)
                },
            )
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            stringResource(item.labelRes),
            color = (if (visible) palette.text else palette.textDim).toComposeColor(),
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
    }
}

/** A lifted section, as wide as its row was so its chips wrap the same way. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SectionGhost(section: ToolbarSection, widthPx: Float) {
    val palette = LocalPalette.current
    val shape = MaterialTheme.shapes.medium
    val width = with(LocalDensity.current) { widthPx.toDp() }
    Row(
        Modifier
            .width(width)
            .shadow(8.dp, shape)
            .clip(shape)
            .background(panelColors().card)
            .border(1.dp, palette.accent.toComposeColor(), shape)
            .heightIn(min = 60.dp)
            .padding(start = 6.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(32.dp, 40.dp), contentAlignment = Alignment.Center) {
            Icon(XnotesIcons.grip, null, tint = palette.accent.toComposeColor(), modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(6.dp))
        FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            section.entries.forEach { e -> ChipFace(e.item, e.visible) }
        }
    }
}

/** The card's last row: a new, empty section at the end. */
@Composable
private fun AddSectionRow(onClick: () -> Unit) {
    val accent = LocalPalette.current.accent.toComposeColor()
    Row(
        Modifier
            .fillMaxWidth()
            .height(56.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(start = 12.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.size(32.dp, 40.dp), contentAlignment = Alignment.Center) {
            Icon(XnotesIcons.plus, null, tint = accent, modifier = Modifier.size(20.dp))
        }
        Text(stringResource(R.string.add_section), color = accent, fontSize = 15.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun InsertionCaret() {
    Box(Modifier.width(2.dp).height(36.dp).background(LocalPalette.current.accent.toComposeColor()))
}

/** Where a lifted section will land, in place of the hairline between two rows. */
@Composable
private fun SectionCaret() {
    Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp).height(3.dp).clip(CircleShape).background(LocalPalette.current.accent.toComposeColor()))
}
