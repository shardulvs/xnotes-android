package com.xnotes.ui

import com.xnotes.ui.theme.TextSize
import com.xnotes.ui.theme.Space
import android.os.BatteryManager
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xnotes.R
import com.xnotes.core.tray.Countdown
import com.xnotes.core.tray.MINUTE_MS
import com.xnotes.core.tray.Phase
import com.xnotes.core.tray.Pomodoro
import com.xnotes.core.tray.Run
import com.xnotes.core.tray.TrayItem
import com.xnotes.core.tray.TrayTime
import com.xnotes.ui.icons.XnotesIcons
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor
import kotlinx.coroutines.delay

/** A cell fills the strip down to its hairline, as a tab does. */
private val CELL_H = STRIP_H - 1.dp

/** A cell holding only its icon. */
private val ICON_CELL = 36.dp

private val DIGITS = TextStyle(fontSize = TextSize.body, fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum")

private val READOUT = TextStyle(fontSize = TextSize.readout, fontWeight = FontWeight.Normal, fontFeatureSettings = "tnum")

private val POPOVER_W = 300.dp

/** The toolbar is put away: asked for in the tray, and only while the bar is up to bring it back. */
internal fun toolbarAway(editor: Editor): Boolean {
    val tray = editor.tray
    return tray.toolbarHidden && tray.has(TrayItem.HIDE_TOOLBAR) && stripShown(editor.tabs, tray)
}

/** The tray at the right of the top bar: the items ticked in its + menu, newest furthest from the +, then the +. */
@Composable
internal fun TrayCells(editor: Editor) {
    val tray = editor.tray
    // Each second while something on show counts or blinks, else on the minute for the clock.
    val busy = tray.busy
    LaunchedEffect(tray, busy) {
        while (true) {
            tray.tick()
            val now = tray.now
            delay(if (busy) 1000L - now % 1000L else 60_000L - now % 60_000L)
        }
    }
    var open by remember { mutableStateOf<TrayItem?>(null) }
    var adding by remember { mutableStateOf(false) }
    Row(horizontalArrangement = Arrangement.spacedBy(Space.s2)) {
        for (item in tray.items) {
            key(item) {
                when (item) {
                    TrayItem.TIMER -> TimerCell(tray, open == item, { open = item }, { open = null })
                    TrayItem.POMODORO -> PomodoroCell(tray, open == item, { open = item }, { open = null })
                    TrayItem.STOPWATCH -> StopwatchCell(tray, open == item, { open = item }, { open = null })
                    TrayItem.CLOCK -> ClockCell(tray, open == item, { open = item }, { open = null })
                    TrayItem.HIDE_TOOLBAR -> Cell(stringResource(R.string.tray_hide_toolbar), lit = tray.toolbarHidden, onClick = tray::toggleToolbar) {
                        CellIcon(XnotesIcons.toolbarHide, lit = tray.toolbarHidden)
                    }
                    TrayItem.PREFERENCES -> Cell(stringResource(R.string.preferences), lit = tray.preferencesOpen, onClick = { tray.preferencesOpen = true }) {
                        CellIcon(XnotesIcons.tune, lit = tray.preferencesOpen)
                    }
                }
            }
        }
        PlusCell(tray, adding, { adding = !adding }, { adding = false })
    }
}

/** One cell: an icon alone, or an icon and what it reads; [lit] fills it as the current tab is. */
@Composable
private fun Cell(
    label: String,
    lit: Boolean = false,
    held: Boolean = false,
    onClick: () -> Unit,
    popup: @Composable () -> Unit = {},
    content: @Composable RowScope.() -> Unit,
) {
    val palette = LocalPalette.current
    val bg = when {
        lit -> palette.selectionBackground.toComposeColor()
        held -> selDim()
        else -> Color.Transparent
    }
    Box {
        Row(
            Modifier
                .height(CELL_H)
                .widthIn(min = ICON_CELL)
                .background(bg)
                .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button, onClick = onClick)
                .semantics { contentDescription = label }
                .padding(horizontal = Space.s8),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.s6, Alignment.CenterHorizontally),
            content = content,
        )
        popup()
    }
}

/** The strip's paler selection, as on a pair that is on screen. */
@Composable
private fun selDim(): Color {
    val palette = LocalPalette.current
    return if (palette.isDark) palette.selectionBackground.toComposeColor().copy(alpha = 0.55f) else palette.accent.toComposeColor().copy(alpha = 0.16f)
}

@Composable
private fun CellIcon(icon: ImageVector, lit: Boolean = false, small: Boolean = false, dim: Boolean = false) {
    val palette = LocalPalette.current
    val tint = when {
        lit -> palette.selectionForeground
        dim -> palette.textDim
        else -> palette.accent
    }.toComposeColor()
    Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(if (small) 15.dp else 18.dp))
}

/** What a counting cell reads: bright while it runs, dim while paused, accent and blinking once it has run out. */
@Composable
private fun CellTime(text: String, run: Run, blinking: Boolean) {
    val palette = LocalPalette.current
    val color = when (run) {
        Run.RUNNING -> palette.text
        Run.DONE -> palette.accent
        else -> palette.textDim
    }.toComposeColor()
    Text(text, style = DIGITS, color = color, maxLines = 1, softWrap = false, modifier = Modifier.alpha(blink(blinking)))
}

@Composable
private fun blink(on: Boolean): Float {
    if (!on) return 1f
    val t = rememberInfiniteTransition(label = "blink")
    val a by t.animateFloat(
        initialValue = 1f,
        targetValue = 0.2f,
        animationSpec = infiniteRepeatable(
            keyframes {
                durationMillis = 1000
                1f at 0
                1f at 499
                0.2f at 500
                0.2f at 1000
            },
        ),
        label = "blinkAlpha",
    )
    return a
}

@Composable
private fun TimerCell(tray: Tray, open: Boolean, onOpen: () -> Unit, onDismiss: () -> Unit) {
    val c = tray.timer
    val now = tray.now
    val name = stringResource(R.string.tray_timer)
    val time = TrayTime.countdown(c.span.left(now))
    val label = when (c.run) {
        Run.IDLE -> name
        Run.DONE -> stringResource(R.string.tray_went_off, name)
        else -> stringResource(R.string.tray_cell, name, time)
    }
    Cell(
        label,
        held = open,
        onClick = { if (c.run == Run.DONE) tray.resetTimer() else onOpen() },
        popup = { Popover(open, onDismiss) { TimerPopover(tray, onDismiss) } },
    ) {
        when (c.run) {
            Run.IDLE -> CellIcon(XnotesIcons.hourglass)
            Run.PAUSED -> CellIcon(XnotesIcons.pause, small = true, dim = true)
            else -> CellIcon(XnotesIcons.hourglass, small = true)
        }
        if (c.run != Run.IDLE) CellTime(time, c.run, c.span.blinking(now))
    }
}

@Composable
private fun PomodoroCell(tray: Tray, open: Boolean, onOpen: () -> Unit, onDismiss: () -> Unit) {
    val p = tray.pomodoro
    val now = tray.now
    val name = stringResource(R.string.tray_pomodoro)
    val left = TrayTime.countdown(p.span.left(now))
    val time = if (p.phase == Phase.FOCUS) left else stringResource(R.string.tray_break_time, left)
    val label = when (p.run) {
        Run.IDLE -> name
        Run.DONE -> stringResource(R.string.tray_went_off, name)
        else -> stringResource(R.string.tray_cell, name, time)
    }
    Cell(
        label,
        held = open,
        onClick = { if (p.run == Run.DONE) tray.acknowledgePomodoro() else onOpen() },
        popup = { Popover(open, onDismiss) { PomodoroPopover(tray) } },
    ) {
        when (p.run) {
            Run.IDLE -> CellIcon(XnotesIcons.pomodoro)
            Run.PAUSED -> CellIcon(XnotesIcons.pause, small = true, dim = true)
            else -> CellIcon(XnotesIcons.pomodoro, small = true)
        }
        if (p.run != Run.IDLE) CellTime(time, p.run, p.span.blinking(now))
    }
}

@Composable
private fun StopwatchCell(tray: Tray, open: Boolean, onOpen: () -> Unit, onDismiss: () -> Unit) {
    val w = tray.stopwatch
    val name = stringResource(R.string.tray_stopwatch)
    val time = TrayTime.elapsed(w.elapsed(tray.now))
    Cell(
        if (w.run == Run.IDLE) name else stringResource(R.string.tray_cell, name, time),
        held = open,
        onClick = onOpen,
        popup = { Popover(open, onDismiss) { StopwatchPopover(tray) } },
    ) {
        when (w.run) {
            Run.IDLE -> CellIcon(XnotesIcons.stopwatch)
            Run.PAUSED -> CellIcon(XnotesIcons.pause, small = true, dim = true)
            else -> CellIcon(XnotesIcons.stopwatch, small = true)
        }
        if (w.run != Run.IDLE) CellTime(time, w.run, blinking = false)
    }
}

@Composable
private fun ClockCell(tray: Tray, open: Boolean, onOpen: () -> Unit, onDismiss: () -> Unit) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    val is24 = remember { android.text.format.DateFormat.is24HourFormat(context) }
    val format = remember(is24) { java.time.format.DateTimeFormatter.ofPattern(if (is24) "HH:mm" else "h:mm") }
    val time = java.time.Instant.ofEpochMilli(tray.now).atZone(java.time.ZoneId.systemDefault()).format(format)
    val level = if (tray.showBattery) batteryLevel() else null
    val dim = palette.textDim.toComposeColor()
    val label = if (level != null) stringResource(R.string.tray_cell, time, stringResource(R.string.tray_battery, level)) else time
    Cell(label, held = open, onClick = onOpen, popup = {
        Popover(open, onDismiss, width = null) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.tray_show_battery)) },
                onClick = tray::toggleBattery,
                trailingIcon = { RowCheck(tray.showBattery) },
            )
        }
    }) {
        Text(time, style = DIGITS, color = dim, maxLines = 1, softWrap = false)
        if (level != null) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.s2)) {
                BatteryGlyph(level, dim)
                Text("$level%", style = DIGITS, color = dim, maxLines = 1, softWrap = false)
            }
        }
    }
}

/** The battery's charge, read again every half minute. */
@Composable
private fun batteryLevel(): Int? {
    val context = LocalContext.current
    val level by produceState<Int?>(null) {
        val battery = context.getSystemService(BatteryManager::class.java)
        while (true) {
            value = battery?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)?.takeIf { it in 0..100 }
            delay(30_000L)
        }
    }
    return level
}

@Composable
private fun BatteryGlyph(level: Int, color: Color) {
    Canvas(Modifier.size(20.dp)) {
        val u = size.width / 24f
        drawRoundRect(color, Offset(2.5f * u, 7.5f * u), Size(16.5f * u, 9f * u), CornerRadius(2f * u), style = Stroke(1.6f * u))
        drawRoundRect(color, Offset(4.3f * u, 9.3f * u), Size(12.9f * u * level / 100f, 5.4f * u), CornerRadius(0.8f * u))
        drawLine(color, Offset(21f * u, 10.5f * u), Offset(21f * u, 13.5f * u), strokeWidth = 1.8f * u, cap = androidx.compose.ui.graphics.StrokeCap.Round)
    }
}

/** The +: a check per item, ticked to put it in the tray. It stays open so several can be ticked in a row. */
@Composable
private fun PlusCell(tray: Tray, open: Boolean, onToggle: () -> Unit, onDismiss: () -> Unit) {
    val palette = LocalPalette.current
    Cell(stringResource(R.string.tray_add), held = open, onClick = onToggle, popup = {
        DropdownMenu(expanded = open, onDismissRequest = onDismiss) {
            for (item in TrayItem.entries) {
                if (item == TrayItem.HIDE_TOOLBAR) MenuDivider()
                DropdownMenuItem(
                    text = { Text(trayLabel(item)) },
                    onClick = { tray.toggle(item) },
                    leadingIcon = { Icon(trayIcon(item), contentDescription = null, modifier = Modifier.size(18.dp)) },
                    trailingIcon = { RowCheck(tray.has(item)) },
                )
            }
        }
    }) {
        Icon(XnotesIcons.plus, contentDescription = null, tint = (if (open) palette.text else palette.textDim).toComposeColor(), modifier = Modifier.size(16.dp))
    }
}

@Composable
private fun trayLabel(item: TrayItem): String = stringResource(
    when (item) {
        TrayItem.TIMER -> R.string.tray_timer
        TrayItem.POMODORO -> R.string.tray_pomodoro
        TrayItem.STOPWATCH -> R.string.tray_stopwatch
        TrayItem.CLOCK -> R.string.tray_clock
        TrayItem.HIDE_TOOLBAR -> R.string.tray_hide_toolbar
        TrayItem.PREFERENCES -> R.string.preferences
    },
)

private fun trayIcon(item: TrayItem): ImageVector = when (item) {
    TrayItem.TIMER -> XnotesIcons.hourglass
    TrayItem.POMODORO -> XnotesIcons.pomodoro
    TrayItem.STOPWATCH -> XnotesIcons.stopwatch
    TrayItem.CLOCK -> XnotesIcons.clock
    TrayItem.HIDE_TOOLBAR -> XnotesIcons.toolbarHide
    TrayItem.PREFERENCES -> XnotesIcons.tune
}

// --- the popovers under the cells ---

@Composable
private fun Popover(open: Boolean, onDismiss: () -> Unit, width: androidx.compose.ui.unit.Dp? = POPOVER_W, content: @Composable () -> Unit) {
    DropdownMenu(expanded = open, onDismissRequest = onDismiss) {
        if (width == null) {
            content()
        } else {
            Column(
                Modifier.width(width).padding(horizontal = Space.s16, vertical = Space.s8),
                verticalArrangement = Arrangement.spacedBy(Space.s12),
            ) { content() }
        }
    }
}

@Composable
private fun Caption(text: String, modifier: Modifier = Modifier) {
    Text(text, color = LocalPalette.current.textDim.toComposeColor(), fontSize = TextSize.label, maxLines = 1, modifier = modifier)
}

@Composable
private fun Readout(text: String, modifier: Modifier = Modifier) {
    Text(text, style = READOUT, color = LocalPalette.current.text.toComposeColor(), textAlign = TextAlign.Center, maxLines = 1, modifier = modifier)
}

/** A tall button: the main action, filled as a selection is, or a plain one on the card colour. */
@Composable
private fun TallButton(label: String, modifier: Modifier = Modifier, main: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val palette = LocalPalette.current
    val bg = if (main) palette.selectionBackground.toComposeColor() else panelColors().card
    val fg = when {
        !enabled -> palette.disabled
        main -> palette.selectionForeground
        else -> palette.text
    }.toComposeColor()
    Box(
        modifier
            .height(44.dp)
            .clip(MaterialTheme.shapes.medium)
            .background(bg)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = Space.s12),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = fg, fontSize = TextSize.bodyLarge, fontWeight = FontWeight.Medium, maxLines = 1) }
}

@Composable
private fun ResetButton(onClick: () -> Unit) {
    val palette = LocalPalette.current
    val label = stringResource(R.string.reset)
    Box(
        Modifier
            .size(44.dp)
            .clip(MaterialTheme.shapes.medium)
            .background(panelColors().card)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { Icon(XnotesIcons.restore, contentDescription = null, tint = palette.text.toComposeColor(), modifier = Modifier.size(18.dp)) }
}

@Composable
private fun RoundButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    val palette = LocalPalette.current
    Box(
        Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(panelColors().card)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription = null, tint = palette.text.toComposeColor(), modifier = Modifier.size(18.dp)) }
}

@Composable
private fun TimerPopover(tray: Tray, onDismiss: () -> Unit) {
    val c = tray.timer
    val palette = LocalPalette.current
    if (c.run == Run.IDLE) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            RoundButton(XnotesIcons.minus, stringResource(R.string.tray_minute_less)) { tray.setTimer(c.setMs - MINUTE_MS) }
            Readout(TrayTime.countdown(c.setMs))
            RoundButton(XnotesIcons.plus, stringResource(R.string.tray_minute_more)) { tray.setTimer(c.setMs + MINUTE_MS) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Space.s6), verticalAlignment = Alignment.CenterVertically) {
            for (m in Countdown.PRESETS) {
                val on = c.setMs == m * MINUTE_MS
                Box(
                    Modifier
                        .weight(1f)
                        .height(32.dp)
                        .clip(MaterialTheme.shapes.small)
                        .background(if (on) palette.selectionBackground.toComposeColor() else panelColors().card)
                        .clickable(role = Role.Button) { tray.setTimer(m * MINUTE_MS) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text("$m", style = DIGITS, color = (if (on) palette.selectionForeground else palette.text).toComposeColor())
                }
            }
            Caption(stringResource(R.string.tray_min))
        }
        TallButton(stringResource(R.string.tray_start), Modifier.fillMaxWidth(), main = true) {
            tray.startTimer()
            onDismiss()
        }
    } else {
        Caption(stringResource(R.string.tray_timer_caption, (c.span.lengthMs / MINUTE_MS).toInt()))
        Readout(TrayTime.countdown(c.span.left(tray.now)), Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(Space.s8)) {
            val running = c.run == Run.RUNNING
            TallButton(stringResource(if (running) R.string.tray_pause else R.string.tray_resume), Modifier.weight(1f), main = true, enabled = c.run != Run.DONE) { tray.toggleTimer() }
            TallButton(stringResource(R.string.tray_add_minute), enabled = c.run != Run.DONE) { tray.addMinute() }
            ResetButton {
                tray.resetTimer()
                onDismiss()
            }
        }
    }
}

@Composable
private fun PomodoroPopover(tray: Tray) {
    val p = tray.pomodoro
    val palette = LocalPalette.current
    val phase = stringResource(
        when {
            p.run == Run.IDLE -> R.string.tray_ready
            p.phase == Phase.FOCUS -> R.string.tray_focus
            p.phase == Phase.BREAK -> R.string.tray_break
            else -> R.string.tray_long_break
        },
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Caption(stringResource(R.string.tray_round, phase, p.round, Pomodoro.ROUNDS))
        Row(horizontalArrangement = Arrangement.spacedBy(Space.s4)) {
            val accent = palette.accent.toComposeColor()
            repeat(Pomodoro.ROUNDS) { i ->
                val filled = p.run != Run.IDLE && i < p.round
                Box(Modifier.size(6.dp).clip(CircleShape).background(if (filled) accent else Color.Transparent).border(1.5.dp, accent, CircleShape))
            }
        }
    }
    Readout(TrayTime.countdown(p.span.left(tray.now)), Modifier.fillMaxWidth())
    Row(horizontalArrangement = Arrangement.spacedBy(Space.s8)) {
        val main = when (p.run) {
            Run.IDLE -> R.string.tray_start
            Run.RUNNING -> R.string.tray_pause
            Run.PAUSED -> R.string.tray_resume
            Run.DONE -> R.string.tray_skip
        }
        TallButton(stringResource(main), Modifier.weight(1f), main = true) { tray.togglePomodoro() }
        TallButton(stringResource(R.string.tray_skip), enabled = p.run != Run.IDLE) { tray.skipPomodoro() }
        ResetButton { tray.resetPomodoro() }
    }
    Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(panelColors().card).padding(vertical = Space.s4)) {
        StepperRow(stringResource(R.string.tray_focus), p.focusMin, 5) { tray.setPomodoro(focus = it) }
        StepperRow(stringResource(R.string.tray_break), p.breakMin, 1) { tray.setPomodoro(brk = it) }
        StepperRow(stringResource(R.string.tray_long_break), p.longMin, 5) { tray.setPomodoro(long = it) }
    }
    Caption(stringResource(R.string.tray_long_after, Pomodoro.ROUNDS), Modifier.padding(horizontal = Space.s4))
}

@Composable
private fun StepperRow(label: String, minutes: Int, step: Int, onChange: (Int) -> Unit) {
    val palette = LocalPalette.current
    Row(Modifier.fillMaxWidth().height(44.dp).padding(start = Space.s12, end = Space.s8), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = palette.text.toComposeColor(), fontSize = TextSize.bodyLarge, modifier = Modifier.weight(1f))
        Row(Modifier.height(32.dp).clip(MaterialTheme.shapes.small).background(panelColors().raised), verticalAlignment = Alignment.CenterVertically) {
            StepButton(XnotesIcons.minus, stringResource(R.string.tray_shorter, label)) { onChange(minutes - step) }
            Text(
                stringResource(R.string.tray_minutes, minutes),
                style = DIGITS,
                color = palette.text.toComposeColor(),
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(min = 52.dp),
            )
            StepButton(XnotesIcons.plus, stringResource(R.string.tray_longer, label)) { onChange(minutes + step) }
        }
    }
}

@Composable
private fun StepButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(
        Modifier.size(32.dp).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription = null, tint = LocalPalette.current.text.toComposeColor(), modifier = Modifier.size(14.dp)) }
}

@Composable
private fun StopwatchPopover(tray: Tray) {
    val w = tray.stopwatch
    // Tenths move faster than the tray's clock, so the open popover reads the time itself.
    val elapsed by produceState(w.elapsed(System.currentTimeMillis()), w) {
        while (true) {
            value = w.elapsed(System.currentTimeMillis())
            if (w.run != Run.RUNNING) break
            delay(100L)
        }
    }
    Caption(stringResource(R.string.tray_stopwatch))
    Readout(TrayTime.elapsed(elapsed, tenths = true), Modifier.fillMaxWidth())
    Row(horizontalArrangement = Arrangement.spacedBy(Space.s8)) {
        val main = when (w.run) {
            Run.RUNNING -> R.string.tray_pause
            Run.PAUSED -> R.string.tray_resume
            else -> R.string.tray_start
        }
        TallButton(stringResource(main), Modifier.weight(1f), main = true) { tray.toggleStopwatch() }
        ResetButton { tray.resetStopwatch() }
    }
}
