package com.xnotes.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xnotes.R
import com.xnotes.core.tools.Tool
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.MinTouchTarget
import com.xnotes.ui.theme.Space
import com.xnotes.ui.theme.TextSize
import com.xnotes.ui.theme.toComposeColor

// One instance per workspace: the note, its canvas and the other pane all return to the same pen.
internal class PenMemory {
    var last by mutableStateOf(Tool.PEN)
        private set

    fun selected(tool: Tool) {
        if (tool.isPen) last = tool
    }
}

@Composable
internal fun penIcon(pen: Tool): ImageVector = ImageVector.vectorResource(
    when (pen) {
        Tool.DASHED -> R.drawable.ic_stroke_dashed
        Tool.CALLIGRAPHY -> R.drawable.ic_stroke_calligraphy
        Tool.SPEED -> R.drawable.ic_stroke_speed
        Tool.TAPER -> R.drawable.ic_stroke_taper
        else -> R.drawable.ic_stroke_regular
    },
)

@Composable
internal fun PenGroupButton(
    host: ToolPopupHost,
    selected: Tool,
    memory: PenMemory,
    shortcuts: Map<Tool, String> = emptyMap(),
    onSelect: (Tool) -> Unit,
) {
    val armed = selected.isPen
    val pen = if (armed) selected else memory.last
    var open by remember(host) { mutableStateOf(false) }
    LaunchedEffect(armed) { if (!armed) open = false }
    var anchor by remember { mutableStateOf(Rect.Zero) }
    Box(Modifier.onGloballyPositioned { anchor = it.boundsInWindow() }) {
        ToolbarIcon(
            penIcon(pen),
            stringResource(pen.labelRes),
            active = armed,
            hint = if (armed) stringResource(R.string.tip_tap_for_pens) else null,
            shortcut = shortcuts[pen],
        ) {
            if (armed) open = true else onSelect(pen)
        }
        if (open && armed) PenMenu(host, pen, anchor, onSelect) { open = false }
    }
}

// The pens keep their place beside the button whatever the length of a pen's settings, which scroll
// on their own: a menu taller than its side of the button would move, and the next pen with it.
@Composable
private fun PenMenu(host: ToolPopupHost, pen: Tool, anchor: Rect, onSelect: (Tool) -> Unit, onDismiss: () -> Unit) {
    val density = LocalDensity.current
    val view = LocalView.current
    // Popups are placed by the height left between the system bars.
    val frame = remember(view, anchor) { android.graphics.Rect().also(view::getWindowVisibleDisplayFrame) }
    val below = with(density) { (frame.height() - anchor.bottom).toDp() }
    val above = with(density) { (anchor.top - frame.top).toDp() }
    val upwards = below < PEN_MENU_MIN_ROOM && above > below
    ToolMenu(stringResource(R.string.toolbar_pens), onDismiss, width = PEN_MENU_WIDTH) {
        Column(
            Modifier.heightIn(max = ((if (upwards) above else below) - PEN_MENU_FRAME).coerceAtLeast(PEN_MENU_MIN_ROOM / 2)),
            verticalArrangement = Arrangement.spacedBy(Space.s8),
        ) {
            if (!upwards) PenRow(pen, onSelect)
            key(pen) {
                Column(
                    Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(Space.s8),
                ) { ToolSettings(host, pen) }
            }
            if (upwards) PenRow(pen, onSelect)
        }
    }
}

private val PEN_MENU_MIN_ROOM = 320.dp

// The menu's own title and padding (64 dp), and the 48 dp material keeps clear at the window's edge
// before it moves a menu off its button.
private val PEN_MENU_FRAME = 116.dp
private val PEN_MENU_WIDTH = 340.dp

@Composable
private fun PenRow(current: Tool, onSelect: (Tool) -> Unit) {
    val palette = LocalPalette.current
    Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(Space.s2)) {
        for (pen in Tool.pens) {
            val on = pen == current
            val tint = (if (on) palette.selectionForeground else palette.text).toComposeColor()
            Column(
                Modifier
                    .weight(1f)
                    .heightIn(min = MinTouchTarget)
                    .clip(MaterialTheme.shapes.medium)
                    .background(if (on) palette.selectionBackground.toComposeColor() else Color.Transparent)
                    .selectable(on, role = Role.RadioButton) { onSelect(pen) }
                    .padding(vertical = Space.s8),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(Space.s4),
            ) {
                Icon(penIcon(pen), null, tint = tint, modifier = Modifier.size(22.dp))
                Text(stringResource(pen.labelRes), color = tint, fontSize = TextSize.caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
